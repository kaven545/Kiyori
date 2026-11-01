"""检验BF16文本调度、掩码、图生命周期与取消；不替代实际QNN数学对照。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--wsl-distribution', required=True)
    args = parser.parse_args()
    args.output.mkdir()
    here = Path(__file__).resolve().parent
    sources = ('anima_flexible_text.hpp', 'anima_flexible_engine.hpp',
               'anima_flexible_text_test.cpp', 'verify_flexible_text.py')
    hashes = {name: hashlib.sha256((here / name).read_bytes()).hexdigest() for name in sources}
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec']

    def native(path):
        return subprocess.check_output([*prefix, 'wslpath', '-a', str(path.resolve())], text=True).strip()

    def run(name, command):
        with (args.output / (name + '.log')).open('xb') as stream:
            subprocess.run(command, stdout=stream, stderr=subprocess.STDOUT, timeout=180, check=True)

    for variant, flags in [('optimized', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined',
                                                               '-fno-omit-frame-pointer'])]:
        binary = native(args.output / ('text-' + variant))
        run('build-' + variant, [*prefix, 'g++', '-std=c++17', *flags,
                                native(here / 'anima_flexible_text_test.cpp'), '-o', binary])
        run(variant, [*prefix, binary])
    if hashes != {name: hashlib.sha256((here / name).read_bytes()).hexdigest() for name in sources}:
        raise ValueError('text sources changed during host validation')
    report = dict(status='flexible_text_host_dispatch_verified', optimized='passed',
                  address_sanitizer='passed', undefined_behavior_sanitizer='passed', source_sha256=hashes,
                  checks=['BF16 lookup and residual scale', '36 nonoverlapping graph owners',
                          'prefix masks and zero padding', 'weights after adapter',
                          'cancellation at every graph boundary and output', 'invalid IDs/weights/nonfinite rejected'],
                  device_executed=False, limits=['Synthetic graph execution; numerical model parity remains separate.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')
    print(json.dumps(report), flush=True)


if __name__ == '__main__':
    main()
