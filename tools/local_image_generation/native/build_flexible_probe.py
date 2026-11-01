"""固定来源构建连续DiT/VAE链路验证入口；不安装或打包生产应用。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import sys
import tarfile

ROOT = Path(__file__).resolve().parents[3]
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / 'tools/local_image_generation/qnn'))
from compile_hmx_probe import SDK_AUDIT_SHA256
from prepare_sdk import ARCHIVE_SHA256

SOURCES = ('anima_flexible_engine.hpp', 'anima_flexible_qnn.hpp', 'anima_flexible_hmx.hpp',
           'anima_flexible_vae.hpp', 'anima_flexible_text.hpp', 'anima_native_mapping.hpp', 'anima_flexible_hmx_client.c',
           'anima_flexible_qnn_probe.cpp', 'anima_flexible_pipeline_probe.cpp', 'build_flexible_probe.py')


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('ndk', 'sdk', 'hexagon-sdk', 'hexagon-audit', 'hmx-build', 'output'):
        parser.add_argument('--' + name, required=True, type=Path)
    args = parser.parse_args()
    output = args.output.resolve()
    if output.exists() or shutil.disk_usage(output.parent).free < 21 * 1024**3:
        raise ValueError('requires new output and 20GiB protected space plus 1GiB allowance')
    hashes = {name: digest(HERE / name) for name in SOURCES}
    contract = json.loads((ROOT / 'toolchains.json').read_text(encoding='utf8'))
    if 'Pkg.Revision = ' + contract['android']['ndk'] not in (args.ndk / 'source.properties').read_text(encoding='utf8'):
        raise ValueError('pinned NDK revision required')
    audit = json.loads((args.sdk / 'source-audit.json').read_text(encoding='utf8'))
    if audit['archive_sha256'] != ARCHIVE_SHA256:
        raise ValueError('fixed QAIRT SDK required')
    for row in audit['files']:
        if row['path'].startswith('include/QNN/') and digest(args.sdk / row['path']) != row['sha256']:
            raise ValueError('QAIRT header changed')
    if digest(args.hexagon_audit) != SDK_AUDIT_SHA256:
        raise ValueError('fixed Hexagon SDK audit required')
    hexagon = json.loads(args.hexagon_audit.read_text(encoding='utf8'))
    for row in hexagon['files']:
        path = PurePosixPath(row['path'])
        prefix = 'Hexagon_SDK/6.4.0.2/'
        name = str(path).removeprefix(prefix)
        if name.startswith(('incs/', 'ipc/fastrpc/remote/inc/')) or name == 'ipc/fastrpc/remote/ship/android_aarch64/libcdsprpc.so':
            if digest(args.hexagon_sdk / name) != row['sha256']:
                raise ValueError('Hexagon client input changed')
    dsp = json.loads((args.hmx_build / 'dsp-report.json').read_text(encoding='utf8'))
    if dsp['status'] != 'hmx_probe_dsp_compiled':
        raise ValueError('requires the verified HMX component build')
    for name, checksum in dsp['artifacts'].items():
        if digest(args.hmx_build / name) != checksum:
            raise ValueError('HMX generated input changed')
    for name, checksum in dsp['source_sha256'].items():
        if digest(ROOT / 'tools/local_image_generation/qnn/native_attention_probe' / name) != checksum:
            raise ValueError('HMX build source changed')
    lock = json.loads((HERE / 'source-lock.json').read_text(encoding='utf8'))
    json_source = next(row for row in lock['sources'] if row['path'].endswith('/json'))
    archive = ROOT / '.cxx/android/app/sources/anima-native-archives' / (json_source['revision'] + '.tar.gz')
    if archive.stat().st_size != json_source['bytes'] or digest(archive) != json_source['sha256']:
        raise ValueError('fixed JSON source archive required')
    output.mkdir()
    includes = output / 'json-includes'
    json_headers = {}
    with tarfile.open(archive, 'r:gz') as package:
        for entry in package:
            parts = PurePosixPath(entry.name).parts[1:]
            if len(parts) >= 3 and parts[:2] == ('include', 'nlohmann') and entry.isfile():
                if '..' in parts or entry.size > 2 * 1024**2:
                    raise ValueError('invalid JSON header entry')
                path = includes / Path(*parts[1:])
                path.parent.mkdir(parents=True, exist_ok=True)
                with package.extractfile(entry) as source, path.open('xb') as destination:
                    shutil.copyfileobj(source, destination)
                json_headers[str(path.relative_to(includes))] = digest(path)
    toolchain = args.ndk.resolve() / 'toolchains/llvm/prebuilt/windows-x86_64'
    common = ['--target=aarch64-linux-android37', '--sysroot=' + str(toolchain / 'sysroot'), '-O3', '-Wall', '-Wextra']
    commands = []
    for source, destination in [('anima_flexible_qnn_probe.cpp', 'kiyori_flexible_qnn_probe'),
                                ('anima_flexible_pipeline_probe.cpp', 'kiyori_flexible_pipeline_probe')]:
        commands.append((destination, [toolchain / 'bin/clang++.exe', *common, '-std=c++17', '-static-libstdc++',
                         '-I', args.sdk.resolve() / 'include/QNN', '-I', includes,
                         HERE / source, '-ldl', '-Wl,-z,max-page-size=16384', '-o', output / destination]))
    commands.append(('client', [toolchain / 'bin/clang.exe', *common, '-shared', '-fPIC',
                     '-I', args.hmx_build.resolve(), '-I', args.hexagon_sdk.resolve() / 'incs',
                     '-I', args.hexagon_sdk.resolve() / 'incs/stddef',
                     '-I', args.hexagon_sdk.resolve() / 'ipc/fastrpc/remote/inc',
                     HERE / 'anima_flexible_hmx_client.c', args.hmx_build.resolve() / 'kiyori_hmx_stub.c',
                     '-L', args.hexagon_sdk.resolve() / 'ipc/fastrpc/remote/ship/android_aarch64',
                     '-lcdsprpc', '-llog', '-ldl', '-Wl,-z,max-page-size=16384',
                     '-o', output / 'libkiyori_attention_client.so']))
    for label, command in commands:
        print('build ' + label, flush=True)
        with (output / (label + '.log')).open('xb') as stream:
            subprocess.run([str(x) for x in command], cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT, check=True, timeout=180)
    if hashes != {name: digest(HERE / name) for name in SOURCES}:
        raise ValueError('native sources changed during build')
    names = ('kiyori_flexible_qnn_probe', 'kiyori_flexible_pipeline_probe', 'libkiyori_attention_client.so')
    result = dict(status='flexible_native_probe_compiled', android_api=37, source_sha256=hashes,
                  sdk_audit_sha256=digest(args.sdk / 'source-audit.json'), hexagon_audit_sha256=SDK_AUDIT_SHA256,
                  hmx_report_sha256=digest(args.hmx_build / 'dsp-report.json'), json_archive_sha256=json_source['sha256'],
                  json_headers=json_headers, compiler_sha256=digest(toolchain / 'bin/clang++.exe'),
                  artifacts={name: dict(bytes=(output / name).stat().st_size, sha256=digest(output / name)) for name in names},
                  device_executed=False, production_worker_connected=False)
    (output / 'report.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print(json.dumps({key: value for key, value in result.items() if key != 'json_headers'}), flush=True)


if __name__ == '__main__':
    main()
