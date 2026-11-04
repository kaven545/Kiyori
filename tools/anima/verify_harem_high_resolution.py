"""真实文本和AMOD、mock四图/VAE的2K/4K原生接线验证；不操作手机。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import shutil
import struct
import sys

import numpy as np
import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, run_checked, sha256
from harem_1mp_contract import SOURCE
from harem_containers import read_npug
from harem_host_reference import continuous_sigmas, input_patches, quantize
from harem_modulation_contract import identity
from mnn_host_provenance import MnnHost
from sampling_reference import euler_flow_step, model_to_vae_latent
from verify_harem_tiled_sampling import resized
from verify_harem_tiling import best


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('mock-assets', 'host-build', 'sdk', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--wsl-distribution', required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError('high resolution verification requires new output/pinned Torch')
    torch.set_num_threads(4)
    manifest = json.loads(SOURCE.read_bytes())
    real, fake = [], []
    for row in manifest['files']:
        path = args.mock_assets / row['path']
        if path.suffix == '.dla':
            with path.open('rb') as stream:
                header = stream.read(8)
            if path.stat().st_size != row['size'] or header[:4] != b'ANIM':
                raise ContractError('explicit mock DLA fixture missing')
            fake.append((path, row, header))
        elif path.name != 'ctx.bin':
            identity(path, row); real.append((path, row))
    sources = ('harem_generation_pipeline.cpp', 'harem_assets.cpp', 'harem_graph_metadata.cpp', 'harem_text_weights.cpp',
        'harem_text_encoder.cpp', 'harem_sampler.cpp', 'harem_modulations.cpp', 'harem_host_kernels.cpp', 'flow_host_kernels.cpp',
        'neuron_runtime.cpp', 'neuron_compiled_source.cpp', 'neuron_harem_backend.cpp', 'neuron_harem_vae.cpp',
        'harem_tiling.cpp', 'harem_tiled_sampler.cpp', 'harem_tiled_decode.cpp', 'harem_high_resolution_probe.cpp')
    tracked = {path.name: path for path in HERE.glob('*.h')}
    tracked.update({name: HERE / name for name in sources + ('neuron_runtime_mock.cpp', 'source_lock.json', 'harem_1mp_source.json')})
    for module in tuple(sys.modules.values()):
        path = getattr(module, '__file__', None)
        if path and Path(path).resolve().parent == HERE.resolve() and Path(path).suffix == '.py':
            tracked[Path(path).name] = Path(path)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / 'libraries/mnn/anima.cmake'; cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    sdk = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, json.loads((HERE / 'source_lock.json').read_bytes()))
    commands, artifacts, fixtures, records = {}, {}, [], []

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {'bytes': path.stat().st_size, 'sha256': sha256(path)}

    graph0 = read_npug(args.mock_assets / 'aot/stub' / (manifest['graphs'][0] + '.npug'), stub_only=True)
    graph3 = read_npug(args.mock_assets / 'aot/stub' / (manifest['graphs'][3] + '.npug'), stub_only=True)
    patch_scale, velocity_scale = graph0.operands[graph0.inputs[0]].scale, graph3.operands[graph3.outputs[0]].scale
    sigmas = continuous_sigmas(8)
    for h, w in ((256, 192), (270, 480)):
        directory = args.output / f'fixture-{h}x{w}'; directory.mkdir()
        (directory / 'grid.u32').write_bytes(struct.pack('<4I', h, w, 8, 6))
        rng = np.random.default_rng(3791 + h)
        base = rng.standard_normal((16, 144, 112)).astype(np.float32)
        noise = rng.standard_normal((16, h, w)).astype(np.float32)
        (directory / 'base-noise.f32').write_bytes(base.astype('<f4').tobytes())
        (directory / 'noise.f32').write_bytes(noise.astype('<f4').tobytes())
        value = torch.from_numpy(base).unsqueeze(0)
        velocity = torch.full_like(value, 3341.) * velocity_scale
        index = 0
        for step in range(8):
            (directory / f'expected-patch-{index}.i16').write_bytes(quantize(input_patches(value), patch_scale).numpy().astype('<i2').tobytes()); index += 1
            value = euler_flow_step(value, velocity, sigmas[step], sigmas[step+1])
        sigma = np.float32(sigmas[6])
        current = resized(value.squeeze(0).numpy(), h, w) * (np.float32(1) - sigma) + noise * sigma
        tiles = best(h, w)
        for step in range(6, 8):
            for top, left, th, tw in tiles:
                local = torch.from_numpy(current[:, top:top+th, left:left+tw].copy()).unsqueeze(0)
                (directory / f'expected-patch-{index}.i16').write_bytes(quantize(input_patches(local), patch_scale).numpy().astype('<i2').tobytes()); index += 1
            current = euler_flow_step(torch.from_numpy(current).unsqueeze(0), torch.full((1, 16, h, w), 3341.) * velocity_scale,
                                      sigmas[step], sigmas[step+1]).squeeze(0).numpy()
        th, tw = tiles[0][2:]
        canvas = next(c for c in manifest['canvases'] if (c['latent_height'], c['latent_width']) == (th, tw))
        vae = read_npug(args.mock_assets / 'aot/stub' / (canvas['vae'] + '.npug'), stub_only=True)
        ins, outs = [vae.operands[indices[0]].scale for indices in (vae.inputs, vae.outputs)]
        decoded = ((torch.arange(th*tw*64*3, dtype=torch.int64) * 347) % 65536 - 32768).to(torch.int16)
        rgb = torch.floor((((decoded.float() * outs).clamp(-1, 1) + 1) * 127.5).double() + .5).to(torch.uint8).numpy().reshape(th*8, tw*8, 3)
        sums, weights = np.zeros((h*8, w*8, 3), dtype=np.uint64), np.zeros((h*8, w*8), dtype=np.uint64)
        wy, wx = [np.minimum(np.minimum(np.arange(n) + 1, n - np.arange(n)), 128) for n in (th*8, tw*8)]
        factor = (wy[:, None] * wx[None, :]).astype(np.uint64)
        for index, (top, left, th, tw) in enumerate(tiles):
            local = torch.from_numpy(current[:, top:top+th, left:left+tw].copy()).unsqueeze(0)
            value = model_to_vae_latent(local).squeeze(2).permute(0, 2, 3, 1).contiguous()
            (directory / f'expected-vae-{index}.i16').write_bytes(quantize(value, ins).numpy().astype('<i2').tobytes())
            sums[top*8:(top+th)*8, left*8:(left+tw)*8] += rgb.astype(np.uint64) * factor[:, :, None]
            weights[top*8:(top+th)*8, left*8:(left+tw)*8] += factor
        if not np.all(weights):
            raise ContractError('high resolution reference uncovered pixels')
        (directory / 'expected.rgb').write_bytes(((sums + weights[:, :, None] // 2) // weights[:, :, None]).astype(np.uint8).tobytes())
        for path in directory.iterdir(): artifact(path)
        fixtures.append((directory, h, w, len(tiles)))
        del sums, weights

    def run(name, tail):
        commands[name] = host.prefix + tail
        run_checked(commands[name], args.output / (name + '.log'))

    for variant, flags in (('O2', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])):
        binary, mock = args.output / ('highres-' + variant), args.output / ('libhighres-' + variant + '.so')
        build = ['g++', '-std=c++17', '-Wall', '-Wextra', '-Werror', '-fno-rtti', '-fno-fast-math', '-ffp-contract=off', *flags,
                 '-I' + host.linux(host.source / 'include'), '-I' + sdk.include]
        run('build-mock-' + variant, build + ['-shared', '-fPIC', host.linux(HERE / 'neuron_runtime_mock.cpp'), '-o', host.linux(mock)])
        run('build-' + variant, build + [host.linux(HERE / name) for name in sources] + ['-Wl,--whole-archive', host.linux(host.library),
            '-Wl,--no-whole-archive', '-pthread', '-ldl', '-o', host.linux(binary)])
        artifact(binary); artifact(mock)
        launch = (['env', 'ASAN_OPTIONS=halt_on_error=1:detect_leaks=1', 'UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1'] if variant == 'sanitized' else []) + [host.linux(binary), host.linux(mock), host.linux(args.mock_assets)]
        cases = []
        for fixture, h, w, tiles in fixtures:
            name = f'case-{variant}-{h}x{w}'; directory = args.output / name; shutil.copytree(fixture, directory)
            run(name, launch + [host.linux(directory), 'normal'])
            if (directory / 'decoded.rgb').read_bytes() != (fixture / 'expected.rgb').read_bytes():
                raise ContractError('high resolution full RGB differs from independent reference')
            artifact(directory / 'decoded.rgb')
            cases.append({'pixels': [w*8, h*8], 'tiles': tiles, 'restores': 5, 'releases': 5,
                          'compute_calls': 32 + 8*tiles + tiles, 'all_patch_vae_rgb_bytes_exact': True})
        failures = []
        for mode in ('reject', 'pre', 'refine', 'vae0', 'vae1', 'throw', 'fault'):
            fixture = fixtures[0][0]; name = f'test-{variant}-{mode}'; directory = args.output / name; shutil.copytree(fixture, directory)
            run(name, launch + [host.linux(directory), mode])
            text = (args.output / (name + '.log')).read_text(encoding='utf-8', errors='replace')
            match = re.search(r'(\{"verified":[^\n]+\})', text)
            if not match or json.loads(match[1]) != {'verified': True, 'mode': mode, 'rejected': 7 if mode == 'reject' else 0, 'device_executed': False} or (directory / 'decoded.rgb').exists():
                raise ContractError('high resolution error coverage mismatch')
            failures.append(mode)
        records.append({'variant': variant, 'cases': cases, 'failure_modes': failures})
        print(json.dumps({'variant': variant, 'cases': len(cases), 'failure_modes': len(failures)}), flush=True)
    host.verify_unchanged()
    for path, row in real: identity(path, row)
    for path, row, header in fake:
        with path.open('rb') as stream: actual = stream.read(8)
        if path.stat().st_size != row['size'] or actual != header: raise ContractError('mock identity changed')
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or sha256(cmake) != cmake_hash or
        any(sha256(args.output / name) != row['sha256'] for name, row in artifacts.items())):
        raise ContractError('high resolution producer/artifact changed')
    report = {'schema_version': 1, 'status': 'harem_high_resolution_mock_pipeline_verified', 'source_sha256': hashes,
        'android_cmake_sha256': cmake_hash, 'records': records, 'artifacts': artifacts, 'commands': commands, 'mnn_inputs': host.inputs,
        'real_sources': [row for _, row in real], 'torch_version': torch.__version__, 'numpy_version': np.__version__,
        'device_executed': False, 'model_denoiser_executed': False,
        'limits': ['Real CPU text, AMOD/metadata; deliberately synthetic sparse ANIM DiT/VAE.',
            'No Android high-resolution request/UI, real model output, seam quality or phone performance acceptance.',
            'Upstream MNN static library is not sanitizer-instrumented; wrappers and mocks are.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8', newline='\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
