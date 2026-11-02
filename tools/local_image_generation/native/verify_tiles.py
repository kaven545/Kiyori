"""Compile and run full-canvas numerical oracles; does not execute QNN or prove device quality."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--compiler', default='g++')
    parser.add_argument('--wsl-distribution')
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=False)
    here = Path(__file__).resolve().parent
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec'] if args.wsl_distribution else []
    if os.name == 'nt' and not prefix:
        raise ValueError('Windows host tests require an explicit WSL distribution')

    def native(path: Path) -> str:
        if prefix:
            return subprocess.check_output(prefix + ['wslpath', '-a', str(path.resolve())], text=True).strip()
        return str(path.resolve())

    commands = {}

    def run(name: str, command: list[str]) -> None:
        commands[name] = command
        result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
        (args.output / (name + '.log')).write_bytes(result.stdout)
        result.check_returncode()

    run('compiler', prefix + [args.compiler, '--version'])
    for variant, flags in [('optimized', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])]:
        for suite, source in (('tiles', 'anima_native_tiles_test.cpp'), ('mapping', 'anima_native_mapping_test.cpp'),
                              ('cache', 'anima_flexible_cache_test.cpp')):
            executable = args.output / (suite + '-' + variant)
            run('build-' + suite + '-' + variant, prefix + [args.compiler, '-std=c++17', '-pthread', *flags,
                native(here / source), '-o', native(executable)])
            run('test-' + suite + '-' + variant, prefix + [native(executable)])
    sources = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in here.iterdir() if p.name in
        ('anima_native_tiles.hpp', 'anima_native_tiles_test.cpp', 'anima_native_mapping.hpp',
         'anima_native_mapping_test.cpp', 'anima_native_diagnostics.hpp', 'anima_flexible_cache.hpp',
         'anima_flexible_cache_test.cpp', 'anima_flexible_engine.hpp', 'verify_tiles.py')}
    report = {'sources': sources, 'commands': commands, 'canvases': [[1024, 1024], [1920, 1080], [2048, 2048], [2560, 1440], [1152, 2048]],
        'optimized': 'passed', 'addressSanitizer': 'passed', 'undefinedBehaviorSanitizer': 'passed',
        'largeReadOnlyMapping': 'passed', 'diagnosticScope': 'passed', 'phaseGraphCache': 'passed', 'deviceVerified': False}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({key: value for key, value in report.items() if key != 'commands'}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
