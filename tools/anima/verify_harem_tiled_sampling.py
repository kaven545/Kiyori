"""真实AMOD尾段与独立全局轨迹验证；合成base/context/图，不执行NPU或发布图片。"""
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
import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, run_checked, sha256
from harem_1mp_contract import SOURCE
from harem_containers import read_npug
from harem_host_reference import continuous_sigmas, input_patches, quantize
from harem_modulation_contract import audit, identity, source_rows
from sampling_reference import euler_flow_step
from verify_harem_tiling import best, positions


def resized(base, height, width):
    _, bh, bw = base.shape
    yy = np.clip((np.arange(height, dtype=np.float64) + .5) * bh / height - .5, 0, bh - 1)
    xx = np.clip((np.arange(width, dtype=np.float64) + .5) * bw / width - .5, 0, bw - 1)
    y0, x0 = yy.astype(np.int64), xx.astype(np.int64)
    y1, x1 = np.minimum(y0 + 1, bh - 1), np.minimum(x0 + 1, bw - 1)
    wy, wx = (yy - y0)[None, :, None], (xx - x0)[None, None, :]
    data = base.astype(np.float64)
    top = data[:, y0[:, None], x0[None, :]] * (1 - wx) + data[:, y0[:, None], x1[None, :]] * wx
    bottom = data[:, y1[:, None], x0[None, :]] * (1 - wx) + data[:, y1[:, None], x1[None, :]] * wx
    return (top * (1 - wy) + bottom * wy).astype(np.float32)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--assets', type=Path, required=True)
    parser.add_argument('--extra-assets', type=Path, required=True)
    parser.add_argument('--wsl-distribution', required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError('tiled sampler requires pinned Torch and new output')
    torch.set_num_threads(4)
    contract = audit(args.assets, args.extra_assets)
    amods = source_rows(args.assets, args.extra_assets)
    manifest = json.loads(SOURCE.read_bytes())
    graphs = [read_npug(args.assets / (name + '.npug'), stub_only=True) for name in manifest['graphs']]
    scales = [graphs[0].operands[graphs[0].inputs[0]].scale, graphs[0].operands[graphs[0].inputs[1]].scale,
              graphs[3].operands[graphs[3].outputs[0]].scale, *[graphs[0].operands[i].scale for i in graphs[0].inputs[-2:]]]
    tracked = {name: HERE / name for name in ('verify_harem_tiled_sampling.py', 'harem_tiled_sampler.h', 'harem_tiled_sampler.cpp',
        'harem_tiled_sampler_probe.cpp', 'harem_tiling.h', 'harem_tiling.cpp', 'flow_host_kernels.h', 'flow_host_kernels.cpp',
        'harem_host_kernels.h', 'harem_host_kernels.cpp', 'harem_sampler.h', 'harem_modulations.h', 'harem_modulations.cpp',
        'neuron_runtime.h', 'neuron_compiled_source.h', 'performance_counters.h', 'host_parallel.h',
        'harem_1mp_source.json', 'harem_extra_steps_source.json')}
    for module in tuple(sys.modules.values()):
        path = getattr(module, '__file__', None)
        if path and Path(path).resolve().parent == HERE.resolve() and Path(path).suffix == '.py':
            tracked[Path(path).name] = Path(path)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / 'libraries/mnn/anima.cmake'; cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    artifacts, fixtures, commands, records = {}, [], {}, []

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {'bytes': path.stat().st_size, 'sha256': sha256(path)}

    for steps in amods:
        for h, w in ((144, 112), (256, 192), (270, 480)):
            tiles = best(h, w); first = steps - 2
            bh, bw = 144, 112
            directory = args.output / f'fixture-{h}x{w}-{steps}'
            directory.mkdir()
            (directory / 'grid.u32').write_bytes(struct.pack('<6I', h, w, steps, first, bh, bw))
            (directory / 'scales.f32').write_bytes(struct.pack('<5f', *scales))
            rng = np.random.default_rng(3107 + h + steps)
            base = rng.standard_normal((16, bh, bw)).astype(np.float32)
            noise = rng.standard_normal((16, h, w)).astype(np.float32)
            context = torch.from_numpy(rng.standard_normal((1, 256, 1024)).astype(np.float32)) * .2
            context[:, 71:] = 0
            (directory / 'base.f32').write_bytes(base.astype('<f4').tobytes())
            (directory / 'noise.f32').write_bytes(noise.astype('<f4').tobytes())
            (directory / 'context.f32').write_bytes(context.numpy().astype('<f4').tobytes())
            (directory / 'condition.i16').write_bytes(quantize(context, scales[1]).numpy().astype('<i2').tobytes())
            sigmas = continuous_sigmas(steps)
            sigma = np.float32(sigmas[first])
            current = resized(base, h, w) * (np.float32(1) - sigma) + noise * sigma
            (directory / 'expected-prepared.f32').write_bytes(current.astype('<f4').tobytes())
            for index, tile in enumerate(tiles):
                for suffix, values in zip(('cos', 'sin'), positions(tile, scales[3:])):
                    (directory / f'rope-{index}-{suffix}.i16').write_bytes(values.tobytes())
            for step in range(first, steps):
                accumulated, weight = np.zeros((16, h, w), dtype=np.float64), np.zeros((h, w), dtype=np.float64)
                for index, (top, left, th, tw) in enumerate(tiles):
                    local = torch.from_numpy(current[:, top:top+th, left:left+tw].copy()).unsqueeze(0)
                    patch = quantize(input_patches(local), scales[0])
                    (directory / f'patch-{step}-{index}.i16').write_bytes(patch.numpy().astype('<i2').tobytes())
                    prediction = ((torch.arange(4032 * 64, dtype=torch.int64) * 919 + index * 17 + step * 3) % 65536 - 32768).to(torch.int16)
                    (directory / f'prediction-{step}-{index}.i16').write_bytes(prediction.numpy().astype('<i2').tobytes())
                    velocity = (prediction.float() * scales[2]).reshape(th // 2, tw // 2, 2, 2, 16).permute(4, 0, 2, 1, 3).reshape(16, th, tw).numpy()
                    wy = np.minimum(np.minimum(np.arange(th) + 1, th - np.arange(th)), 16)
                    wx = np.minimum(np.minimum(np.arange(tw) + 1, tw - np.arange(tw)), 16)
                    factors = wy[:, None] * wx[None, :]
                    accumulated[:, top:top+th, left:left+tw] += velocity.astype(np.float64) * factors
                    weight[top:top+th, left:left+tw] += factors
                if not np.all(weight > 0):
                    raise ContractError('tiled trajectory has uncovered pixels')
                merged = torch.from_numpy((accumulated / weight).astype(np.float32)).unsqueeze(0)
                current = euler_flow_step(torch.from_numpy(current).unsqueeze(0), merged, sigmas[step], sigmas[step + 1]).squeeze(0).numpy()
            (directory / 'expected.f32').write_bytes(current.astype('<f4').tobytes())
            for path in directory.iterdir():
                artifact(path)
            fixtures.append((directory, steps, h, w, len(tiles)))
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec']

    def linux(path):
        result = subprocess.run(prefix + ['wslpath', '-a', path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError('tiled sampler WSL path translation failed')
        return result.stdout.decode('utf-8').strip()

    def run(name, tail):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + '.log'))

    for variant, flags in (('O2', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])):
        binary = args.output / ('tiled-sampler-' + variant)
        run('build-' + variant, ['g++', '-std=c++17', '-Wall', '-Wextra', '-Werror', '-fno-fast-math', '-ffp-contract=off',
            *flags, *[linux(HERE / name) for name in ('harem_tiled_sampler.cpp', 'harem_tiling.cpp', 'harem_modulations.cpp',
                'harem_host_kernels.cpp', 'flow_host_kernels.cpp', 'harem_tiled_sampler_probe.cpp')], '-o', linux(binary)])
        artifact(binary)
        launch = (['env', 'ASAN_OPTIONS=halt_on_error=1:detect_leaks=1', 'UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1'] if variant == 'sanitized' else []) + [linux(binary)]
        cases = []
        for fixture, steps, h, w, tiles in fixtures:
            name = f'case-{variant}-{h}x{w}-{steps}'
            directory = args.output / name; shutil.copytree(fixture, directory)
            source_directory, row = amods[steps]
            run(name, launch + [linux(directory), linux(source_directory / Path(row['path']).name)])
            for actual, expected in (('prepared.f32', 'expected-prepared.f32'), ('sampled.f32', 'expected.f32')):
                if (directory / actual).read_bytes() != (fixture / expected).read_bytes():
                    raise ContractError(f'tiled sampling {actual} differs from independent full global trajectory')
                artifact(directory / actual)
            text = (args.output / (name + '.log')).read_text(encoding='utf-8', errors='replace')
            match = re.search(r'(\{"graphs":[^\n]+\})', text)
            wanted = {'graphs': 8 * tiles, 'events': 8 * tiles + 1, 'rejected': 23 if tiles == 1 else 0,
                      'cancelled_without_latent': 9 if tiles == 1 else 0, 'synthetic_backend': True, 'device_executed': False}
            if not match or json.loads(match[1]) != wanted:
                raise ContractError('tiled sampler phase/boundary coverage mismatch')
            cases.append({'latent_grid': [h, w], 'recipe_steps': steps, 'first_step': steps - 2, 'tiles': tiles,
                          'prepared_byte_exact': True, 'trajectory_byte_exact': True, 'tests': wanted})
        records.append({'variant': variant, 'cases': cases})
        print(json.dumps({'variant': variant, 'cases': len(cases), 'global_trajectory_byte_exact': True}), flush=True)
    for directory, row in amods.values():
        identity(directory / Path(row['path']).name, row)
    for row in contract['graph_sources']:
        identity(args.assets / Path(row['path']).name, row)
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or sha256(cmake) != cmake_hash or
        any(sha256(args.output / name) != row['sha256'] for name, row in artifacts.items())):
        raise ContractError('tiled sampler producer/artifact changed')
    report = {'schema_version': 1, 'status': 'harem_tiled_sampling_math_verified', 'source_sha256': hashes,
        'android_cmake_sha256': cmake_hash, 'modulation_contract': contract, 'records': records, 'artifacts': artifacts,
        'commands': commands, 'torch_version': torch.__version__, 'numpy_version': np.__version__,
        'device_executed': False, 'model_executed': False,
        'limits': ['Real AMOD, synthetic base/context and graph predictions; no generated images or NPU model execution.',
                   'Global noise mixture and all tile inputs/positions/AMOD indices match the independently updated global state.',
                   'VAE overlap, actual seams/subject consistency, phone quality, latency and memory remain unaccepted.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8', newline='\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
