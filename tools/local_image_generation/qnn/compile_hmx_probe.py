"""用已审计的官方 Hexagon SDK 编译独立注意力样本，不改变生产能力。"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import stat
import subprocess
import sys
import tempfile
import time
from contextlib import contextmanager


SDK_AUDIT_SHA256 = 'f7a3c395d52081cadf8be6f585f2dcd2535dfd4990ee26397052fd5378924668'
SOURCES = ('attention.c', 'vector_math.c', 'kernel.c', 'attention_host.c', 'kiyori_hmx.idl')
VECTOR_FLAGS = ['-O3', '-mhvx', '-mhvx-length=128B', '-mno-hvx-ieee-fp',
                '-mhvx-qfloat=strict-ieee', '-fvectorize-loops', '-fvectorize',
                '-fno-math-errno', '-ffp-contract=fast']


def digest(path):
    with Path(path).open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def source_hashes(source):
    return {name: digest(source / name) for name in SOURCES}


def wsl_path(path):
    path = Path(path).resolve()
    if len(path.drive) != 2 or path.drive[1] != ':':
        raise ValueError('WSL input requires a local Windows drive')
    return '/mnt/' + path.drive[0].lower() + '/' + '/'.join(path.parts[1:])


def run_logged(command, log, *, cwd=None, timeout=300):
    with log.open('xb') as stream:
        result = subprocess.run([str(value) for value in command], cwd=cwd, stdout=stream,
                                stderr=subprocess.STDOUT, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f'command failed ({result.returncode}); log: {log}')


@contextmanager
def deterministic_stage(identity):
    import fcntl
    encoded = json.dumps(identity, sort_keys=True, separators=(',', ':')).encode()
    checksum = hashlib.sha256(encoded).hexdigest()
    stage = Path('/tmp') / ('kiyori-anima-hmx-' + checksum[:24])
    if stage.is_symlink():
        raise ValueError('deterministic HMX stage cannot be redirected')
    stage.mkdir(exist_ok=True)
    lock = stage / '.build.lock'
    if lock.is_symlink():
        raise ValueError('HMX build lock cannot be redirected')
    with lock.open('a+b') as stream:
        fcntl.flock(stream.fileno(), fcntl.LOCK_EX)
        marker = stage / '.kiyori-owner.json'
        if marker.exists():
            if marker.is_symlink() or marker.read_bytes() != encoded:
                raise ValueError('deterministic HMX stage owner changed')
        else:
            if set(path.name for path in stage.iterdir()) != {'.build.lock'}:
                raise ValueError('unowned deterministic HMX stage is not empty')
            with marker.open('xb') as writer:
                writer.write(encoded)
        allowed = set(SOURCES) | {'.build.lock', '.kiyori-owner.json', 'kiyori_hmx.h', 'kiyori_hmx_stub.c',
                                  'kiyori_hmx_skel.c', 'libkiyori_hmx_skel.so', 'kernel.o', 'attention.o',
                                  'vector_math.o', 'kiyori_hmx_skel.o'}
        if any(path.name not in allowed or path.is_symlink() or not path.is_file() for path in stage.iterdir()):
            raise ValueError('unexpected file in deterministic HMX stage')
        try:
            yield stage
        finally:
            fcntl.flock(stream.fileno(), fcntl.LOCK_UN)


def build_dsp(job_path):
    job = json.loads(Path(job_path).read_text(encoding='utf8'))
    audit_path, output, source = (Path(job[key]) for key in ('audit', 'output', 'source'))
    if digest(audit_path) != SDK_AUDIT_SHA256:
        raise ValueError('fixed Hexagon SDK audit mismatch')
    audit = json.loads(audit_path.read_text(encoding='utf8'))
    sdk_bundle = Path(job['sdk_bundle'])
    for item in audit['files']:
        relative = PurePosixPath(item['path'])
        if relative.is_absolute() or '..' in relative.parts:
            raise ValueError('unsafe SDK audit path')
        path = sdk_bundle / str(relative)
        if stat.S_ISLNK(item['mode']):
            if not path.is_symlink() or not path.resolve().is_relative_to(sdk_bundle.resolve()):
                raise ValueError('unsafe SDK symlink: ' + str(relative))
            checksum = hashlib.sha256(os.readlink(path).encode('utf8')).hexdigest()
        else:
            if path.is_symlink():
                raise ValueError('SDK regular file became a symlink: ' + str(relative))
            checksum = digest(path)
        if checksum != item['sha256']:
            raise ValueError('WSL SDK file changed: ' + str(relative))
    if source_hashes(source) != job['source_sha256']:
        raise ValueError('source changed before DSP build')
    sdk = sdk_bundle / 'Hexagon_SDK/6.4.0.2'
    compiler = sdk / 'tools/HEXAGON_Tools/19.0.04/Tools/bin/hexagon-clang'
    # FARF及编译器记录会嵌入绝对路径；随机tmp目录导致同源内核摘要漂移，
    # 无法让模型包绑定可复现的APK内核。唯一来源目录加文件锁跨主机保持确定路径。
    identity = dict(source_sha256=job['source_sha256'], sdk_audit_sha256=SDK_AUDIT_SHA256,
                    vector_flags=VECTOR_FLAGS, compiler_sha256=digest(Path(__file__)))
    with deterministic_stage(identity) as stage:
        build_dsp_stage(stage, job, output, source, sdk, compiler)


def build_dsp_stage(stage, job, output, source, sdk, compiler):
    # 仅复制自有源码；SDK 头文件和运行库留在私有工具链，不进入源码交付。
    for name in SOURCES:
        if (stage / name).exists() and digest(stage / name) != job['source_sha256'][name]:
            raise ValueError('owned HMX stage source changed')
        shutil.copyfile(source / name, stage / name)
    includes = [sdk / 'incs', sdk / 'incs/stddef', sdk / 'ipc/fastrpc/remote/inc',
                sdk / 'rtos/qurt/computev81/include', sdk / 'rtos/qurt/computev81/include/qurt']
    include_flags = [value for path in includes for value in ('-I', path)]
    commands = [
        ('qaic', [sdk / 'ipc/fastrpc/qaic/Ubuntu/qaic', '-m', 'dll', *include_flags,
                  '-o', stage, stage / 'kiyori_hmx.idl'])]
    scalar_flags = ['-mv81', '-G0', '-O2', '-fPIC', '-mhmx', '-fno-vectorize',
                    '-fno-slp-vectorize', '-I', stage, *include_flags]
    # 控制面在 HVX 加电、锁定之前执行，禁止编译器在此自动插入向量指令。
    for name in ('kernel', 'attention', 'kiyori_hmx_skel'):
        commands.append((name, [compiler, *scalar_flags, '-c', stage / (name + '.c'),
                                '-o', stage / (name + '.o')]))
    vector_flags = ['-mv81', '-G0', '-fPIC', '-mhmx', '-I', stage, *include_flags, *VECTOR_FLAGS]
    commands.append(('vector_math', [compiler, *vector_flags, '-c', stage / 'vector_math.c',
                                     '-o', stage / 'vector_math.o']))
    commands.append(('link', [compiler, '-mv81', '-G0', '-fPIC', '-shared', '-Wl,-Bsymbolic',
                              '-Wl,--no-threads',
                              *[f'-Wl,--wrap={name}' for name in ('malloc', 'calloc', 'free', 'realloc', 'memalign')],
                              '-Wl,-soname,libkiyori_hmx_skel.so',
                              *[stage / (name + '.o') for name in ('kernel', 'attention', 'vector_math', 'kiyori_hmx_skel')],
                              '-o', stage / 'libkiyori_hmx_skel.so', '-lc', '-lm']))
    for name, command in commands:
        run_logged(command, output / (name + '.log'), cwd=stage)
    if source_hashes(source) != job['source_sha256']:
        raise ValueError('source changed during DSP build')
    artifacts = ['libkiyori_hmx_skel.so', 'kiyori_hmx.h', 'kiyori_hmx_stub.c', 'kiyori_hmx_skel.c']
    for name in artifacts:
        shutil.copyfile(stage / name, output / name)
    report = dict(status='hmx_probe_dsp_compiled', sdk_audit_sha256=SDK_AUDIT_SHA256,
                  source_sha256=job['source_sha256'], vector_flags=VECTOR_FLAGS,
                  commands=[[str(value) for value in command] for _, command in commands],
                  artifacts={name: digest(output / name) for name in artifacts}, device_executed=False)
    (output / 'dsp-report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--wsl-job', type=Path, help=argparse.SUPPRESS)
    for name in ('sdk', 'sdk-audit', 'wsl-transfer', 'ndk', 'output'):
        parser.add_argument('--' + name, type=Path)
    parser.add_argument('--distribution', default='Ubuntu-26.04')
    args = parser.parse_args()
    if args.wsl_job:
        build_dsp(args.wsl_job)
        return
    if any(getattr(args, name.replace('-', '_')) is None
           for name in ('sdk', 'sdk-audit', 'wsl-transfer', 'ndk', 'output')):
        parser.error('--sdk --sdk-audit --wsl-transfer --ndk --output are required')
    sdk, audit_path, transfer_path, ndk, output = (
        path.resolve() for path in (args.sdk, args.sdk_audit, args.wsl_transfer, args.ndk, args.output))
    if output.exists() or digest(audit_path) != SDK_AUDIT_SHA256:
        raise ValueError('requires new output and the fixed official SDK audit')
    transfer = json.loads(transfer_path.read_text(encoding='utf8'))
    if transfer['audit_sha256'] != SDK_AUDIT_SHA256:
        raise ValueError('WSL SDK transfer identity mismatch')
    bundle = PurePosixPath(transfer['wsl_root'])
    if not bundle.is_absolute() or '..' in bundle.parts:
        raise ValueError('invalid WSL SDK root')
    audit = json.loads(audit_path.read_text(encoding='utf8'))
    sdk_files = {item['path']: item['sha256'] for item in audit['files']}
    for relative in ('incs/stddef/AEEStdDef.h', 'ipc/fastrpc/remote/ship/android_aarch64/libcdsprpc.so'):
        if digest(sdk / relative) != sdk_files['Hexagon_SDK/6.4.0.2/' + relative]:
            raise ValueError('Android host SDK input changed: ' + relative)
    source = Path(__file__).resolve().parent / 'native_attention_probe'
    hashes = source_hashes(source)
    script_hash = digest(__file__)
    output.mkdir(parents=True)
    job = dict(audit=wsl_path(audit_path), output=wsl_path(output), source=wsl_path(source),
               sdk_bundle=str(bundle), source_sha256=hashes)
    (output / 'wsl-job.json').write_text(json.dumps(job, indent=2) + '\n', encoding='utf8')
    started = time.perf_counter()
    run_logged(['wsl', '-d', args.distribution, '--', 'python3', wsl_path(__file__),
                '--wsl-job', wsl_path(output / 'wsl-job.json')], output / 'wsl.log')
    dsp = json.loads((output / 'dsp-report.json').read_text(encoding='utf8'))
    if (dsp['source_sha256'] != hashes or dsp['status'] != 'hmx_probe_dsp_compiled' or
            any(digest(output / name) != checksum for name, checksum in dsp['artifacts'].items())):
        raise ValueError('DSP output identity mismatch')
    toolchain = ndk / 'toolchains/llvm/prebuilt/windows-x86_64'
    command = [toolchain / 'bin/clang.exe', '--target=aarch64-linux-android37',
               '--sysroot=' + str(toolchain / 'sysroot'), '-O2', '-fPIE', '-pie', '-I', output,
               '-I', sdk / 'incs', '-I', sdk / 'incs/stddef', '-I', sdk / 'ipc/fastrpc/remote/inc',
               source / 'attention_host.c', output / 'kiyori_hmx_stub.c',
               '-L', sdk / 'ipc/fastrpc/remote/ship/android_aarch64', '-lcdsprpc', '-llog', '-ldl',
               '-o', output / 'kiyori_attention_probe']
    run_logged(command, output / 'host.log')
    if source_hashes(source) != hashes or digest(__file__) != script_hash:
        raise ValueError('source changed during build')
    artifacts = {name: dict(bytes=(output / name).stat().st_size, sha256=digest(output / name))
                 for name in ('libkiyori_hmx_skel.so', 'kiyori_attention_probe')}
    report = dict(status='hmx_attention_probe_compiled', device_executed=False,
                  soc_model=87, dsp_arch=81, android_api=37, source_sha256=hashes,
                  compiler_source_sha256=script_hash, sdk_audit_sha256=SDK_AUDIT_SHA256,
                  seconds=time.perf_counter() - started, artifacts=artifacts,
                  limits=['Independent attention sample only; no complete model, import or image acceptance.'])
    (output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')
    print(json.dumps(report, ensure_ascii=False))


if __name__ == '__main__':
    main()
