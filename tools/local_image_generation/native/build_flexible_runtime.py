"""构建固定Anima灵活画布注意力运行时；SDK留在私有缓存，模型权重不进入APK。"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
QNN = HERE.parent / 'qnn'
sys.path.insert(0, str(QNN))
from compile_hmx_probe import SDK_AUDIT_SHA256, digest, source_hashes


def run(command, log):
    with log.open('wb') as stream:
        subprocess.run([str(value) for value in command], cwd=ROOT, stdout=stream,
                       stderr=subprocess.STDOUT, check=True, timeout=3600)


def host_toolchain(ndk, platform):
    if platform == 'win32':
        return ndk / 'toolchains/llvm/prebuilt/windows-x86_64', 'clang.exe'
    if platform == 'linux':
        return ndk / 'toolchains/llvm/prebuilt/linux-x86_64', 'clang'
    raise ValueError('the fixed attention toolchain supports Windows+WSL and Linux x86_64 only')


def build_linux_dsp(hmx, sdk, sources):
    # 直接Linux与WSL执行同一份冻结编译器入口；不能为了CI另建数学实现或改变内核摘要。
    from materialize_hexagon_inputs import materialize
    materialized = materialize(sdk)
    hmx.mkdir()
    job = dict(audit=str(sdk / 'source-audit.json'), output=str(hmx), source=str(QNN / 'native_attention_probe'),
               sdk_bundle=materialized['root'], source_sha256=sources)
    path = hmx / 'linux-job.json'
    path.write_text(json.dumps(job, indent=2)+'\n', encoding='utf8')
    run([sys.executable, '-B', QNN / 'compile_hmx_probe.py', '--wsl-job', path], hmx / 'linux.log')
    report = dict(status='flexible_runtime_dsp_compiled', source_sha256=sources,
                  compiler_source_sha256=digest(QNN / 'compile_hmx_probe.py'), sdk_audit_sha256=SDK_AUDIT_SHA256,
                  device_executed=False)
    (hmx / 'report.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('repository', 'ndk', 'jni-output', 'assets-output'):
        parser.add_argument('--' + name, required=True, type=Path)
    parser.add_argument('--distribution', default='Ubuntu-26.04')
    args = parser.parse_args()
    root = args.repository.resolve(strict=True)
    if root != ROOT:
        raise ValueError('runtime builder requires its owning project')
    toolchain, compiler_name = host_toolchain(args.ndk.resolve(), sys.platform)
    for path in (args.jni_output, args.assets_output):
        if not path.resolve().is_relative_to(root / 'build'):
            raise ValueError('APK runtime outputs must stay inside repository build')
    lock = json.loads((HERE / 'flexible-runtime-lock.json').read_text(encoding='utf8'))
    toolchains = json.loads((root / 'toolchains.json').read_text(encoding='utf8'))
    if ('Pkg.Revision = ' + toolchains['android']['ndk'] not in (args.ndk / 'source.properties').read_text(encoding='utf8') or
            lock['schema'] != 1 or lock['profile'] != 'kiyori.anima.flexible.v1' or
            lock['hexagon_sdk_audit_sha256'] != SDK_AUDIT_SHA256 or
            digest(QNN / 'compile_hmx_probe.py') != lock['compiler_source_sha256']):
        raise ValueError('runtime source or selected toolchain differs from accepted profile')
    inputs = {str(path.relative_to(root)).replace('\\', '/'): digest(path) for path in
              [HERE / 'build_flexible_runtime.py', HERE / 'flexible-runtime-lock.json',
               HERE / 'anima_flexible_hmx_client.c', QNN / 'compile_hmx_probe.py',
               QNN / 'prepare_hexagon_inputs.py', QNN / 'materialize_hexagon_inputs.py', QNN / 'hexagon-sdk-inputs.json']}
    sources = source_hashes(QNN / 'native_attention_probe')
    key = hashlib.sha256(json.dumps(dict(inputs=inputs, sources=sources, ndk=toolchains['android']['ndk'], host=sys.platform),
                                   sort_keys=True).encode()).hexdigest()
    sdk = root / '.cxx/android/app/sources' / ('hexagon-sdk-' + SDK_AUDIT_SHA256[:12])
    cache = root / '.cxx/android/app/anima-flexible-runtime' / key[:20]
    cache.mkdir(parents=True, exist_ok=True)
    run([sys.executable, '-B', QNN / 'prepare_hexagon_inputs.py', '--output', sdk, '--make-wsl-bundle'], cache / 'sdk.log')
    if sys.platform == 'win32':
        run([sys.executable, '-B', QNN / 'materialize_hexagon_inputs.py', '--source', sdk,
             '--distribution', args.distribution], cache / 'wsl-sdk.log')
    hmx = cache / 'hmx'
    if not (hmx / 'report.json').exists():
        if hmx.exists():
            raise ValueError('incomplete HMX build preserved for inspection: ' + str(hmx))
        if sys.platform == 'win32':
            run([sys.executable, '-B', QNN / 'compile_hmx_probe.py', '--sdk', sdk / 'Hexagon_SDK/6.4.0.2',
                 '--sdk-audit', sdk / 'source-audit.json', '--wsl-transfer', sdk / 'wsl-transfer.json',
                 '--ndk', args.ndk.resolve(), '--distribution', args.distribution, '--output', hmx], cache / 'hmx.log')
        else:
            build_linux_dsp(hmx, sdk, sources)
    report = json.loads((hmx / 'report.json').read_text(encoding='utf8'))
    dsp = json.loads((hmx / 'dsp-report.json').read_text(encoding='utf8'))
    expected_status = 'hmx_attention_probe_compiled' if sys.platform == 'win32' else 'flexible_runtime_dsp_compiled'
    if (report['status'] != expected_status or report['source_sha256'] != sources or
            report['compiler_source_sha256'] != lock['compiler_source_sha256'] or
            report['sdk_audit_sha256'] != SDK_AUDIT_SHA256 or
            dsp['status'] != 'hmx_probe_dsp_compiled' or dsp['source_sha256'] != sources or
            dsp['sdk_audit_sha256'] != SDK_AUDIT_SHA256 or
            any(digest(hmx / name) != checksum for name, checksum in dsp['artifacts'].items()) or
            digest(hmx / 'libkiyori_hmx_skel.so') != lock['dsp_sha256']):
        raise ValueError('rebuilt HMX kernel does not match the accepted deterministic profile')
    sdk_root = sdk / 'Hexagon_SDK/6.4.0.2'
    client = cache / 'libkiyori_attention_client.so'
    command = [toolchain / 'bin' / compiler_name, '--target=aarch64-linux-android' + str(lock['android_api']),
               '--sysroot=' + str(toolchain / 'sysroot'), '-O3', '-Wall', '-Wextra', '-shared', '-fPIC',
               '-I', hmx, '-I', sdk_root / 'incs', '-I', sdk_root / 'incs/stddef',
               '-I', sdk_root / 'ipc/fastrpc/remote/inc', HERE / 'anima_flexible_hmx_client.c', hmx / 'kiyori_hmx_stub.c',
               '-L', sdk_root / 'ipc/fastrpc/remote/ship/android_aarch64', '-lcdsprpc', '-llog', '-ldl',
               '-Wl,-z,max-page-size=16384', '-o', client]
    run(command, cache / 'client.log')
    data = client.read_bytes()
    if len(data) < 64 or data[:6] != b'\x7fELF\x02\x01' or int.from_bytes(data[18:20], 'little') != 183:
        raise ValueError('requires the actual Android arm64 client ELF')
    if inputs != {name: digest(root / name) for name in inputs} or sources != source_hashes(QNN / 'native_attention_probe'):
        raise ValueError('runtime sources changed during build')
    jni = args.jni_output / 'arm64-v8a'
    jni.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(client, jni / client.name)
    assets = args.assets_output / 'local_image/anima_flexible'
    assets.mkdir(parents=True, exist_ok=True)
    # AGP会特殊处理.gz；使用.gzip并固定mtime，避免自动展开与native basename冲突。
    packed = assets / 'libkiyori_hmx_skel.so.gzip'
    with packed.open('wb') as destination, gzip.GzipFile(filename='', mode='wb', fileobj=destination, mtime=0) as archive:
        with (hmx / 'libkiyori_hmx_skel.so').open('rb') as source:
            shutil.copyfileobj(source, archive)
    with gzip.open(packed, 'rb') as source:
        if hashlib.file_digest(source, 'sha256').hexdigest() != lock['dsp_sha256']:
            raise ValueError('packed DSP runtime checksum mismatch')
    notices = assets / 'licenses'
    notices.mkdir(exist_ok=True)
    readme = sdk_root / 'Readme File for Hexagon SDK-Community Version (06-11-2025).pdf'
    shutil.copyfile(readme, notices / 'Hexagon-SDK-Community-Readme.pdf')
    metadata = dict(lock, sourceKey=key, client_sha256=digest(client), dsp_bytes=(hmx / 'libkiyori_hmx_skel.so').stat().st_size,
                    packed_dsp_sha256=digest(packed), source_sha256=inputs, attention_source_sha256=sources,
                    ndk=toolchains['android']['ndk'], licenses=['licenses/Hexagon-SDK-Community-Readme.pdf'])
    (assets / 'source.json').write_text(json.dumps(metadata, indent=2)+'\n', encoding='utf8', newline='\n')
    print(json.dumps(dict(status='flexible_attention_runtime_built', profile=lock['profile'], dsp_sha256=lock['dsp_sha256'],
                         client_sha256=metadata['client_sha256'], sourceKey=key)), flush=True)


if __name__ == '__main__':
    main()
