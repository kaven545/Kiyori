"""独立uint64像素融合对照；合成VAE输出，不代表真实模型画质验收。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys

import numpy as np

from anima_toolchain import ContractError, HERE, run_checked, sha256
from verify_harem_tiling import CANVASES, best


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--wsl-distribution', required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError('tiled decode requires new output')
    tracked = {name: HERE / name for name in ('harem_tiled_decode.h', 'harem_tiled_decode.cpp', 'harem_tiled_decode_probe.cpp',
        'harem_tiling.h', 'harem_tiling.cpp', 'flow_host_kernels.h', 'flow_host_kernels.cpp', 'host_parallel.h', 'performance_counters.h')}
    for module in tuple(sys.modules.values()):
        path = getattr(module, '__file__', None)
        if path and Path(path).resolve().parent == HERE.resolve() and Path(path).suffix == '.py':
            tracked[Path(path).name] = Path(path)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / 'libraries/mnn/anima.cmake'; cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    commands, artifacts, fixtures, records = {}, {}, [], []

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {'bytes': path.stat().st_size, 'sha256': sha256(path)}

    for h, w in CANVASES + ((256, 192), (192, 256), (270, 480), (480, 270), (512, 512)):
        directory = args.output / f'fixture-{h}x{w}'; directory.mkdir()
        (directory / 'grid.u32').write_bytes(struct.pack('<2I', h, w))
        latent = ((np.arange(16 * h * w, dtype=np.int64) % 17001 - 8500).astype(np.float32) / np.float32(4096)).reshape(16, h, w)
        (directory / 'latent.f32').write_bytes(latent.astype('<f4').tobytes())
        tiles = best(h, w)
        sums, weights = np.zeros((h * 8, w * 8, 3), dtype=np.uint64), np.zeros((h * 8, w * 8), dtype=np.uint64)
        for index, (top, left, th, tw) in enumerate(tiles):
            (directory / f'input-{index}.f32').write_bytes(latent[:, top:top+th, left:left+tw].astype('<f4').tobytes())
            # 块相关色差和极值确保测试不退化成相同颜色/恒定拼合。
            yy, xx, cc = np.ogrid[:th*8, :tw*8, :3]
            rgb = ((yy * 13 + xx * 7 + cc * 83 + index * 51) % 256).astype(np.uint8)
            (directory / f'tile-{index}.rgb').write_bytes(rgb.tobytes())
            wy = np.minimum(np.minimum(np.arange(th * 8) + 1, th * 8 - np.arange(th * 8)), 128)
            wx = np.minimum(np.minimum(np.arange(tw * 8) + 1, tw * 8 - np.arange(tw * 8)), 128)
            factor = (wy[:, None] * wx[None, :]).astype(np.uint64)
            sums[top*8:(top+th)*8, left*8:(left+tw)*8] += rgb.astype(np.uint64) * factor[:, :, None]
            weights[top*8:(top+th)*8, left*8:(left+tw)*8] += factor
        if not np.all(weights):
            raise ContractError('tiled decode reference uncovered pixels')
        (directory / 'expected.rgb').write_bytes(((sums + weights[:, :, None] // 2) // weights[:, :, None]).astype(np.uint8).tobytes())
        for path in directory.iterdir():
            artifact(path)
        fixtures.append((directory, h, w, len(tiles)))
        del sums, weights
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec']

    def linux(path):
        result = subprocess.run(prefix + ['wslpath', '-a', path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError('tiled decode WSL path failed')
        return result.stdout.decode('utf-8').strip()

    def run(name, tail):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + '.log'))

    for variant, flags in (('O2', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])):
        binary = args.output / ('tiled-decode-' + variant)
        run('build-' + variant, ['g++', '-std=c++17', '-Wall', '-Wextra', '-Werror', '-fno-fast-math', '-ffp-contract=off', *flags,
            *[linux(HERE / name) for name in ('harem_tiled_decode.cpp', 'harem_tiling.cpp', 'flow_host_kernels.cpp', 'harem_tiled_decode_probe.cpp')], '-o', linux(binary)])
        artifact(binary)
        launch = (['env', 'ASAN_OPTIONS=halt_on_error=1:detect_leaks=1', 'UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1'] if variant == 'sanitized' else []) + [linux(binary)]
        cases = []
        for fixture, h, w, tiles in fixtures:
            name = f'case-{variant}-{h}x{w}'; directory = args.output / name; shutil.copytree(fixture, directory)
            run(name, launch + [linux(directory)])
            if (directory / 'decoded.rgb').read_bytes() != (fixture / 'expected.rgb').read_bytes():
                raise ContractError('tiled decode differs from independent uint64 reference')
            text = (args.output / (name + '.log')).read_text(encoding='utf-8', errors='replace')
            match = re.search(r'(\{"tiles":[^\n]+\})', text)
            wanted = {'tiles': tiles, 'rejected': 7, 'cancelled_without_rgb': tiles + 4}
            if not match or json.loads(match[1]) != wanted:
                raise ContractError('tiled decode coverage mismatch')
            artifact(directory / 'decoded.rgb')
            cases.append({'pixels': [w * 8, h * 8], 'byte_exact': True, 'tests': wanted})
        records.append({'variant': variant, 'cases': cases})
        print(json.dumps({'variant': variant, 'cases': len(cases), 'pixel_fusion_byte_exact': True}), flush=True)
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or sha256(cmake) != cmake_hash or
        any(sha256(args.output / name) != row['sha256'] for name, row in artifacts.items())):
        raise ContractError('tiled decode producer/artifact changed')
    report = {'schema_version': 1, 'status': 'harem_tiled_decode_math_verified', 'source_sha256': hashes,
        'android_cmake_sha256': cmake_hash, 'records': records, 'artifacts': artifacts, 'commands': commands,
        'numpy_version': np.__version__, 'model_executed': False, 'device_executed': False,
        'limits': ['Synthetic per-tile RGB; no real VAE/NPU image, seams, quality or device performance acceptance.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8', newline='\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
