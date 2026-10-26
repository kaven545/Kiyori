"""独立NumPy融合与真实RoPE对照；只验证高分辨率算法边界，不执行模型或开放生成入口。"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import re
import shutil
import struct
import subprocess

import numpy as np

from anima_toolchain import ContractError, HERE, run_checked, sha256
from harem_1mp_contract import SOURCE
from harem_containers import read_npug
from harem_modulation_contract import identity

CANVASES = ((144, 112), (112, 144), (168, 96), (96, 168), (126, 128))


def plan(height, width, tile_height, tile_width, overlap=16):
    def origins(extent, tile):
        intervals = math.ceil((extent - tile) / (tile - overlap))
        return [int((extent - tile) * i // intervals) // 2 * 2 for i in range(intervals + 1)] if intervals else [0]
    return [(y, x, tile_height, tile_width) for y in origins(height, tile_height) for x in origins(width, tile_width)]


def best(height, width):
    candidates = [plan(height, width, h, w) for h, w in CANVASES if height >= h and width >= w]
    return min(candidates, key=len)


def positions(tile, scales):
    top, left, height, width = tile
    frequencies = 1 / (10000 * 4 ** (42 / 40)) ** (np.arange(21, dtype=np.float64) / 21)
    y = (np.arange(height // 2) + top // 2)[:, None] * frequencies
    x = (np.arange(width // 2) + left // 2)[:, None] * frequencies
    angles = np.concatenate((np.zeros((height // 2, width // 2, 22)),
        np.broadcast_to(y[:, None, :], (height // 2, width // 2, 21)),
        np.broadcast_to(x[None, :, :], (height // 2, width // 2, 21))), axis=2)
    return [np.concatenate((np.clip(np.rint(fn(angles) / scale), -32768, 32767),) * 2, axis=2).astype('<i2')
            for fn, scale in zip((np.cos, np.sin), scales)]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--assets', type=Path, required=True)
    parser.add_argument('--wsl-distribution', required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError('tiling validation requires new output')
    tracked = {name: HERE / name for name in ('harem_tiling.h', 'harem_tiling.cpp', 'harem_tiling_probe.cpp',
        'verify_harem_tiling.py', 'flow_host_kernels.cpp', 'flow_host_kernels.h', 'harem_1mp_source.json',
        'harem_containers.py', 'harem_1mp_contract.py', 'harem_modulation_contract.py', 'anima_toolchain.py')}
    hashes = {name: sha256(path) for name, path in tracked.items()}
    source = json.loads(SOURCE.read_bytes())
    stub_row = next(r for r in source['files'] if r['path'] == 'aot/stub/' + source['graphs'][0] + '.npug')
    stub = args.assets / Path(stub_row['path']).name
    identity(stub, stub_row)
    graph = read_npug(stub, stub_only=True)
    scales = [graph.operands[i].scale for i in graph.inputs[-2:]]
    args.output.mkdir(parents=True)
    fixtures, sources, artifacts, commands, records = [], [(stub, stub_row)], {}, {}, []

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {'bytes': path.stat().st_size, 'sha256': sha256(path)}

    for h, w in CANVASES + ((256, 192), (192, 256), (270, 480), (480, 270), (512, 512)):
        tiles = best(h, w)
        directory = args.output / f'fixture-{h}x{w}'
        directory.mkdir()
        th, tw = tiles[0][2:]
        (directory / 'grid.u32').write_bytes(struct.pack('<5I', h, w, th, tw, 16))
        (directory / 'scales.f32').write_bytes(struct.pack('<2f', *scales))
        latent = (((np.arange(16 * h * w, dtype=np.int64) * 919) % 65536 - 32768).astype(np.float32) / np.float32(4096)).reshape(16, h, w)
        (directory / 'latent.f32').write_bytes(latent.astype('<f4').tobytes())
        accumulator, weights = np.zeros((16, h, w), dtype=np.float64), np.zeros((h, w), dtype=np.float64)
        for index, (top, left, height, width) in enumerate(tiles):
            input_value = latent[:, top:top+height, left:left+width].copy()
            yy, xx = np.indices((height, width))
            # 显式合成的块边缘误差，确保检验真实重叠加权，不靠所有块输出相同来通过。
            velocity = input_value * np.float32(.25) + (((yy * 13 + xx * 7) % 17).astype(np.float32) * np.float32(.001))
            velocity += np.float32((top + left) / 1024)
            (directory / f'input-{index}.f32').write_bytes(input_value.astype('<f4').tobytes())
            (directory / f'velocity-{index}.f32').write_bytes(velocity.astype('<f4').tobytes())
            wy = np.minimum(np.minimum(np.arange(height) + 1, height - np.arange(height)), 16)
            wx = np.minimum(np.minimum(np.arange(width) + 1, width - np.arange(width)), 16)
            factor = wy[:, None] * wx[None, :]
            accumulator[:, top:top+height, left:left+width] += velocity.astype(np.float64) * factor
            weights[top:top+height, left:left+width] += factor
        if not np.all(weights > 0):
            raise ContractError('reference tiling has uncovered pixels')
        expected = (accumulator / weights).astype('<f4')
        (directory / 'expected.f32').write_bytes(expected.tobytes())
        public = None
        if len(tiles) == 1:
            canvas = next(c for c in source['canvases'] if c['latent_height'] == h and c['latent_width'] == w)
            row = next(r for r in source['files'] if r['path'].endswith('/' + canvas['rope']))
            path = args.assets / canvas['rope']; identity(path, row); sources.append((path, row))
            public = np.frombuffer(path.read_bytes(), dtype='<i2').reshape(2, h // 2, w // 2, 128)
        for path in directory.iterdir():
            artifact(path)
        fixtures.append((directory, tiles, public))
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec']

    def linux(path):
        result = subprocess.run(prefix + ['wslpath', '-a', path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError('tiling WSL path translation failed')
        return result.stdout.decode('utf-8').strip()

    def run(name, tail):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + '.log'))

    for variant, flags in (('O2', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])):
        binary = args.output / ('tiling-' + variant)
        run('build-' + variant, ['g++', '-std=c++17', '-Wall', '-Wextra', '-Werror', '-fno-fast-math', '-ffp-contract=off',
            *flags, *[linux(HERE / name) for name in ('harem_tiling.cpp', 'flow_host_kernels.cpp', 'harem_tiling_probe.cpp')], '-o', linux(binary)])
        artifact(binary)
        launch = (['env', 'ASAN_OPTIONS=halt_on_error=1:detect_leaks=1', 'UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1'] if variant == 'sanitized' else []) + [linux(binary)]
        run('test-' + variant, launch)
        match = re.search(r'(\{"rejected":[^\n]+\})', (args.output / ('test-' + variant + '.log')).read_text(encoding='utf-8', errors='replace'))
        if not match:
            raise ContractError('tiling native test report missing')
        tests = json.loads(match[1])
        if tests != {'rejected': 30, 'cancelled_without_prediction': 7, 'identity_byte_exact': True}:
            raise ContractError('tiling native rejection/cancellation coverage mismatch: ' + json.dumps(tests))
        cases = []
        for fixture, tiles, public in fixtures:
            name = f'case-{variant}-{fixture.name.removeprefix("fixture-")}'
            directory = args.output / name
            shutil.copytree(fixture, directory)
            run(name, launch + [linux(directory)])
            if (directory / 'blended.f32').read_bytes() != (fixture / 'expected.f32').read_bytes():
                raise ContractError('native tile fusion differs from independent NumPy FP64 accumulation')
            if list(np.fromfile(directory / 'tiles.u32', dtype='<u4').reshape(-1, 4).tolist()) != [list(t) for t in tiles]:
                raise ContractError('native tile origins differ from independent plan')
            if np.fromfile(directory / 'best.u32', dtype='<u4').tolist() != [*tiles[0][2:], len(tiles)]:
                raise ContractError('native best tile selection differs from independent plan')
            maximum = 0
            for index in (0, len(tiles) - 1) if len(tiles) > 1 else (0,):
                label = 'first' if index == 0 else 'last'
                for plane, (suffix, wanted) in enumerate(zip(('cos', 'sin'), positions(tiles[index], scales))):
                    actual = np.fromfile(directory / f'{label}-{suffix}.i16', dtype='<i2').reshape(wanted.shape)
                    error = int(np.abs(actual.astype(np.int32) - wanted.astype(np.int32)).max())
                    if error > 1 or (public is not None and int(np.abs(actual.astype(np.int32) - public[plane].astype(np.int32)).max()) > 1):
                        raise ContractError('global tile RoPE differs by more than 1 INT16 LSB')
                    maximum = max(maximum, error)
            for path in directory.iterdir():
                artifact(path)
            cases.append({'latent_grid': fixture.name.removeprefix('fixture-'), 'tiles': len(tiles),
                          'blend_byte_exact': True, 'rope_max_lsb': maximum, 'public_rope_compared': public is not None})
        records.append({'variant': variant, 'tests': tests, 'cases': cases})
        print(json.dumps(records[-1]), flush=True)
    for path, row in sources:
        identity(path, row)
    if hashes != {name: sha256(path) for name, path in tracked.items()} or any(sha256(args.output / name) != row['sha256'] for name, row in artifacts.items()):
        raise ContractError('tiling verification producer/artifact changed')
    report = {'schema_version': 1, 'status': 'harem_tiling_math_verified', 'numpy_version': np.__version__, 'source_sha256': hashes, 'records': records,
        'artifacts': artifacts, 'commands': commands, 'device_executed': False, 'model_executed': False,
        'limits': ['Synthetic velocity only; this is not a generated image or NPU math acceptance.',
                   'Global tiled Euler integration, noise injection, VAE overlap, seams and subject consistency remain separate.',
                   'No UI high resolution switch, phone quality, time, memory or temperature acceptance.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8', newline='\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
