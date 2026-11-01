"""以独立Torch布局与坐标夹具检验原生调度边界，不将宿主调度通过视为模型执行。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import sys

import torch
from torch.nn import functional as F

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / 'tools/anima'))
from dit_reference import image_rope, unpatchify


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--wsl-distribution', required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True)
    here = Path(__file__).resolve().parent
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec']
    def native(path):
        return subprocess.check_output([*prefix, 'wslpath', '-a', str(path.resolve())], text=True).strip()
    def run(name, command):
        result = subprocess.run([str(x) for x in command], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
        (args.output / (name + '.log')).write_bytes(result.stdout)
        result.check_returncode()
    cases = [(8, 8), (8, 2048), (2048, 8), (24, 40), (512, 2048), (2048, 512), (1024, 1024),
             (1920, 1080), (1080, 1920), (1536, 2048), (2048, 1536), (2048, 2048)]
    torch.set_num_threads(4)
    fixtures = []
    for width, height in cases:
        lh, lw = height // 8, width // 8
        gh, gw = (height + 15) // 16, (width + 15) // 16
        latent = torch.arange(16 * lh * lw).reshape(1, 16, lh, lw).float()
        padded = F.pad(latent, (0, lw % 2, 0, lh % 2), mode='circular')
        padded = torch.cat((padded, torch.zeros_like(padded[:, :1])), 1)
        patches = padded.reshape(1, 17, gh, 2, gw, 2).permute(0, 2, 4, 1, 3, 5).reshape(1, gh * gw, 68)
        cosine, sine = image_rope(gh, gw)
        prediction = torch.arange(gh * gw * 64).reshape(1, gh * gw, 64).float()
        result = unpatchify(prediction, gh, gw)[..., :lh, :lw].contiguous()
        root = args.output / f'{width}x{height}'
        for name, tensor in [('latent', latent), ('patches', patches), ('cos', cosine), ('sin', sine),
                             ('prediction', prediction), ('output', result)]:
            path = Path(str(root) + '-' + name + '.raw')
            tensor.numpy().astype('<f4').tofile(path)
            fixtures.append(dict(file=path.name, sha256=hashlib.sha256(path.read_bytes()).hexdigest()))
    for variant, flags in [('optimized', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined',
                                                                  '-fno-omit-frame-pointer'])]:
        executable = args.output / ('flexible-' + variant)
        run('build-' + variant, [*prefix, 'g++', '-std=c++17', *flags,
                                native(here / 'anima_flexible_engine_test.cpp'), '-o', native(executable)])
        for width, height in cases:
            run(f'{variant}-{width}x{height}', [*prefix, native(executable), width, height,
                                              native(args.output / f'{width}x{height}')])
        vae = args.output / ('flexible-vae-' + variant)
        run('build-vae-' + variant, [*prefix, 'g++', '-std=c++17', *flags,
                                    native(here / 'anima_flexible_vae_test.cpp'), '-o', native(vae)])
        run('vae-' + variant, [*prefix, native(vae)])
        request = args.output / ('flexible-request-' + variant)
        run('build-request-' + variant, [*prefix, 'g++', '-std=c++17', *flags,
                                       native(here / 'anima_flexible_request_test.cpp'), '-o', native(request)])
        run('request-' + variant, [*prefix, native(request)])
    report = dict(status='host_geometry_and_lifetime_verified', cases=cases,
                  optimized='passed', address_sanitizer='passed', undefined_behavior_sanitizer='passed',
                  vae_geometry_cases=[[8, 8], [8, 520], [520, 8], [312, 280]],
                  vae_cancellation='all checkpoints passed', vae_nonfinite_and_half_overflow='rejected',
                  request_cache_identity_and_invalid_tokens='passed',
                  fixtures=fixtures, source_sha256={name: hashlib.sha256((here / name).read_bytes()).hexdigest()
                  for name in ('anima_flexible_engine.hpp', 'anima_flexible_engine_test.cpp',
                               'anima_flexible_vae.hpp', 'anima_flexible_vae_test.cpp',
                               'anima_flexible_request.hpp', 'anima_flexible_request_test.cpp', 'verify_flexible_engine.py')},
                  device_executed=False, limits=['Mock graph execution only; no learned VAE/DiT, mobile resource or quality proof.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')
    print(json.dumps({key: value for key, value in report.items() if key != 'fixtures'}))


if __name__ == '__main__':
    main()
