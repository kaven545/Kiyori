"""Verify production HMX client against audited SDK headers with a simulated RPC transport."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    root = Path(__file__).resolve().parents[3]
    parser.add_argument('--sdk-inputs', type=Path, default=root / '.cxx/android/app/sources/hexagon-sdk-f7a3c395d520')
    parser.add_argument('--generated', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--wsl-distribution')
    args = parser.parse_args()
    prefix = ['wsl.exe', '-d', args.wsl_distribution, '--exec'] if args.wsl_distribution else []
    if os.name == 'nt' and not prefix:
        raise ValueError('Windows host tests require an explicit WSL distribution')
    here = Path(__file__).resolve().parent
    lock = json.loads((here / 'flexible-runtime-lock.json').read_text(encoding='utf8'))
    audit = args.sdk_inputs / 'source-audit.json'
    if hashlib.sha256(audit.read_bytes()).hexdigest() != lock['hexagon_sdk_audit_sha256']:
        raise ValueError('SDK headers require the fixed source audit')
    sdk = args.sdk_inputs / 'Hexagon_SDK/6.4.0.2'
    if args.generated is None:
        assets = root / 'build/android/app/generated/animaQnnNative/assets/local_image/anima_flexible/source.json'
        key = json.loads(assets.read_text(encoding='utf8'))['sourceKey']
        if len(key) != 64 or any(c not in '0123456789abcdef' for c in key):
            raise ValueError('runtime source identity is invalid')
        args.generated = root / '.cxx/android/app/anima-flexible-runtime' / key[:20] / 'hmx'
    # QAIC生成头来自已验证DSP构建，拒绝随意手写ABI夹具。
    report = json.loads((args.generated / 'dsp-report.json').read_text(encoding='utf8'))
    header = args.generated / 'kiyori_hmx.h'
    if (report['artifacts']['kiyori_hmx.h'] != hashlib.sha256(header.read_bytes()).hexdigest() or
            report['sdk_audit_sha256'] != lock['hexagon_sdk_audit_sha256']):
        raise ValueError('generated QAIC header identity differs')
    args.output.mkdir(parents=True, exist_ok=False)
    def native(path):
        if prefix:
            # WSL启动提示的stderr可能为UTF-16；路径stdout单独解码，避免读取线程解码失败。
            return subprocess.check_output(prefix + ['wslpath', '-a', str(path.resolve())], stderr=subprocess.PIPE).decode('utf8').strip()
        return str(path.resolve())

    commands = []
    for variant, flags in [('optimized', ['-O2']), ('sanitized', ['-O1', '-g', '-fsanitize=address,undefined', '-fno-omit-frame-pointer'])]:
        executable = args.output / ('hmx-client-' + variant)
        build = prefix + ['gcc', '-std=c11', '-Wall', '-Wextra', '-Werror', *flags,
            '-I', native(sdk / 'incs'), '-I', native(sdk / 'incs/stddef'), '-I', native(args.generated),
            native(here / 'anima_flexible_hmx_client_test.c'), '-o', native(executable)]
        for name, command in [('build', build), ('test', prefix + [native(executable)])]:
            commands.append(command)
            result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=120)
            (args.output / (variant + '-' + name + '.log')).write_bytes(result.stdout)
            result.check_returncode()
    output = dict(status='production_client_host_verified', device_executed=False,
        optimized='passed', address_sanitizer='passed', undefined_behavior_sanitizer='passed',
        sdk_audit_sha256=lock['hexagon_sdk_audit_sha256'], qaic_header_sha256=report['artifacts']['kiyori_hmx.h'],
        source_sha256={p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in
            [here / 'anima_flexible_hmx_client.c', here / 'anima_flexible_hmx_client_test.c', Path(__file__)]},
        commands=commands, limits=['Mock RPC transport; does not prove target driver busy recovery or device speed.'])
    (args.output / 'report.json').write_text(json.dumps(output, indent=2) + '\n', encoding='utf8')
    print(json.dumps({key: value for key, value in output.items() if key != 'commands'}))


if __name__ == '__main__':
    main()
