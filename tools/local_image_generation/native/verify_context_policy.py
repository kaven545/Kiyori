"""Validate graph-switch configuration against the pinned real SDK headers; never executes HTP."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk-headers', type=Path, required=True, help='Pinned SDK include/QNN directory')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--compiler', default='g++')
    parser.add_argument('--wsl-distribution')
    args = parser.parse_args()
    here = Path(__file__).resolve().parent
    lock = json.loads((here / 'source-lock.json').read_text(encoding='utf-8'))
    headers = []
    for row in lock['sdk']['files']:
        if row['path'].startswith('include/QNN/'):
            file = args.sdk_headers / Path(row['path']).relative_to('include/QNN')
            if file.is_symlink() or not file.is_file() or hashlib.sha256(file.read_bytes()).hexdigest() != row['sha256']:
                raise ValueError('Pinned SDK header mismatch: ' + row['path'])
            headers.append({'path': row['path'], 'sha256': row['sha256']})
    if not headers:
        raise ValueError('Pinned SDK header list is empty')
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec'] if args.wsl_distribution else []
    if os.name == 'nt' and not prefix:
        raise ValueError('Windows policy verification requires an explicit WSL distribution')
    args.output.mkdir(parents=True, exist_ok=False)

    def native(file: Path) -> str:
        return subprocess.check_output(prefix + ['wslpath', '-a', str(file.resolve())], text=True).strip() if prefix else str(file.resolve())

    commands = {}
    def run(name: str, command: list[str]) -> None:
        commands[name] = command
        result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
        (args.output / (name + '.log')).write_bytes(result.stdout)
        result.check_returncode()

    for variant, flags in [('optimized', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])]:
        executable = args.output / ('context-policy-' + variant)
        run('build-' + variant, prefix + [args.compiler, '-std=c++17', *flags, '-I', native(args.sdk_headers),
            native(here / 'anima_native_context_policy_test.cpp'), '-o', native(executable)])
        run('test-' + variant, prefix + [native(executable)])
    sources = {name: hashlib.sha256((here / name).read_bytes()).hexdigest() for name in
        ('anima_native_context_policy.hpp', 'anima_native_context_policy_test.cpp', 'verify_context_policy.py')}
    report = {'sdk_headers': headers, 'sources': sources, 'commands': commands,
        'optimized': 'passed', 'addressSanitizer': 'passed', 'undefinedBehaviorSanitizer': 'passed', 'device_executed': False}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({name: value for name, value in report.items() if name not in ('commands', 'sdk_headers')}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
