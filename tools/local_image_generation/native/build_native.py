"""Build the isolated Anima target-canvas profile from pinned public inputs."""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile
import urllib.request
import zipfile


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def run(command, **kwargs):
    return subprocess.run([str(c) for c in command], check=True, **kwargs)


def checked_file(path: Path, record: dict) -> bool:
    if not path.exists():
        return False
    if path.is_symlink() or not path.is_file() or path.stat().st_size != record['bytes'] or sha(path.read_bytes()) != record['sha256']:
        raise ValueError('Pinned build input changed: ' + str(path))
    return True


def download(path: Path, record: dict) -> None:
    if checked_file(path, record):
        return
    if not record['url'].startswith('https://codeload.github.com/'):
        raise ValueError('Unexpected source origin')
    path.parent.mkdir(parents=True, exist_ok=True)
    pending = path.with_suffix('.part')
    owned = False
    # 只清理由当前调用独占创建的暂存文件，不覆盖未知缓存。
    try:
        with pending.open('xb') as output:
            owned = True
            with urllib.request.urlopen(record['url'], timeout=60) as response:
                total = 0
                while data := response.read(256 * 1024):
                    total += len(data)
                    if total > record['bytes']:
                        raise ValueError('Source archive exceeds pinned size')
                    output.write(data)
            output.flush()
        if not checked_file(pending, record):
            raise ValueError('Missing downloaded source')
        pending.replace(path)
    finally:
        if owned and pending.exists():
            pending.unlink()


class SdkZip(io.RawIOBase):
    def __init__(self, sdk: dict):
        self.sdk, self.pos, self.cache = sdk, 0, {}
    def seekable(self): return True
    def tell(self): return self.pos
    def seek(self, offset, whence=0):
        self.pos = offset if whence == 0 else self.pos + offset if whence == 1 else self.sdk['archiveBytes'] + offset
        if self.pos < 0: raise ValueError('Negative SDK offset')
        return self.pos
    def read(self, count=-1):
        size = self.sdk['archiveBytes']
        if count < 0: count = size - self.pos
        if count > 16 * 1024 * 1024: raise ValueError('SDK ZIP read exceeds bound')
        result = bytearray()
        while count and self.pos < size:
            start = self.pos // 262144 * 262144
            end = min(size - 1, start + 262143)
            if start not in self.cache:
                request = urllib.request.Request(self.sdk['url'], headers={'Range': f'bytes={start}-{end}', 'User-Agent': 'Mozilla/5.0'})
                with urllib.request.urlopen(request, timeout=60) as response:
                    if response.status != 206 or response.headers.get('Content-Range') != f'bytes {start}-{end}/{size}':
                        raise ValueError('SDK Range response differs from fixed archive')
                    data = response.read(end - start + 2)
                    if len(data) != end - start + 1: raise ValueError('Truncated SDK range')
                    self.cache[start] = data
            chunk = self.cache[start][self.pos - start:self.pos - start + count]
            result.extend(chunk); self.pos += len(chunk); count -= len(chunk)
        return bytes(result)


def relative(name: str) -> Path:
    path = Path(name)
    if path.is_absolute() or name.startswith('/') or '..' in path.parts or '\\' in name or ':' in name:
        raise ValueError('Unsafe source path')
    return path


def sdk_inputs(root: Path, sdk: dict) -> None:
    if not sdk['url'].startswith('https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/2.51.0.260929/'):
        raise ValueError('Unexpected SDK origin')
    missing = [row for row in sdk['files'] if not checked_file(root / relative(row['path']), row)]
    if not missing: return
    with zipfile.ZipFile(SdkZip(sdk)) as package:
        for row in missing:
            name = 'qairt/2.51.0.260929/' + row['path']
            entry = package.getinfo(name)
            if entry.is_dir() or entry.file_size != row['bytes'] or row['bytes'] > 8 * 1024 * 1024:
                raise ValueError('Unexpected SDK entry')
            data = package.read(entry)
            if sha(data) != row['sha256']: raise ValueError('SDK source SHA-256 mismatch')
            path = root / relative(row['path']); path.parent.mkdir(parents=True, exist_ok=True)
            with path.open('xb') as output: output.write(data)


def replace(path: Path, old: str, new: str) -> None:
    text = path.read_text(encoding='utf-8')
    if text.count(old) != 1: raise ValueError('Pinned compatibility patch context changed: ' + path.name)
    path.write_text(text.replace(old, new), encoding='utf-8', newline='\n')


def publish_source(staging: Path, prepared: Path, key: str) -> None:
    # Windows下刚解压/打补丁的目录整树rename已多次返回WinError 5。
    # 使用唯一目标的新副本，完整逐文件核对后才发布ready标记；中途失败的目录不能被复用。
    # copytree拒绝已有目标，因而并发调用不会合并或覆盖另一制作队列的目录。
    shutil.copytree(staging, prepared, symlinks=True)
    for original in staging.rglob('*'):
        copied = prepared / original.relative_to(staging)
        if original.is_symlink():
            if not copied.is_symlink() or os.readlink(original) != os.readlink(copied):
                raise ValueError('Prepared source link differs')
        elif original.is_file():
            if copied.is_symlink() or not copied.is_file() or sha(original.read_bytes()) != sha(copied.read_bytes()):
                raise ValueError('Prepared source copy differs')
    marker = prepared / '.kiyori-prepared.json'
    with marker.open('x', encoding='utf-8', newline='\n') as output:
        output.write(json.dumps({'key': key}))


def configure_dit_storage(cpp: Path) -> None:
    # ABI可在整个context生命周期借用该指针；在构造期选择原有const成员，不能借用initialize的局部字符串。
    replace(cpp / 'src/PipelineDit.hpp', 'params_backend_(std::move(params_backend))',
        'params_backend_([&] {\n'
        '          const char *resident = std::getenv("KIYORI_DIT_RESIDENT");\n'
        '          return resident && std::string(resident) == "1" ? std::string("diffusion=CPU,te=disk,vae=disk") : std::move(params_backend);\n'
        '        }())')
    replace(cpp / 'src/PipelineDit.hpp', '#include <dlfcn.h>', '#include <dlfcn.h>\n#include <cstdlib>')


def prepare(root: Path, here: Path, cache: Path, lock: dict, rust: str) -> tuple[Path, Path, str]:
    sdk = cache / 'qairt-2.51.0.260929-build-inputs'
    sdk_inputs(sdk, lock['sdk'])
    key = sha((here / 'source-lock.json').read_bytes() + (here / 'localdream_anima_native.patch').read_bytes() +
        (here / 'localdream_anima_flexible.patch').read_bytes() + (here / 'flexible-runtime-lock.json').read_bytes() +
        Path(__file__).read_bytes() + rust.encode() + (here / 'CMakeLists.txt').read_bytes() +
        b''.join(path.name.encode() + b'\0' + path.read_bytes() for path in sorted(here.glob('anima_*.hpp'))))
    prepared = cache / ('anima-native-source-' + key[:20])
    marker = prepared / '.kiyori-prepared.json'
    if marker.is_file():
        if json.loads(marker.read_text())['key'] != key: raise ValueError('Prepared source identity changed')
        return prepared, sdk, key
    if prepared.exists(): raise ValueError('Unknown source preparation directory')
    # 缓存仅使用固定归档。源树变更生成新目录，不删除或覆盖其他已有源树。
    with tempfile.TemporaryDirectory(prefix='anima-prepare-', dir=cache) as temporary:
        staging = Path(temporary) / 'source'; staging.mkdir()
        for row in lock['sources']:
            archive = cache / 'anima-native-archives' / (row['revision'] + '.tar.gz')
            download(archive, row)
            target = staging / relative(row['path']); target.mkdir(parents=True, exist_ok=True)
            with tarfile.open(archive, 'r:gz') as package:
                for entry in package.getmembers():
                    parts = Path(entry.name).parts
                    if len(parts) <= 1: continue
                    entry.name = Path(*parts[1:]).as_posix()
                    relative(entry.name)
                    package.extract(entry, target, filter='data')
        cpp = staging / 'app/src/main/cpp'
        shutil.copytree(sdk / 'examples/QNN/SampleApp/SampleApp', cpp / '3rdparty/SampleApp')
        for name in ('src/Pipeline.hpp', 'src/RequestParser.hpp', 'src/main.cpp', 'SampleApp.patch'):
            path = cpp / name
            path.write_bytes(path.read_bytes().replace(b'\r\n', b'\n'))
        def patch(directory: Path, patch_file: Path):
            arguments = ['git', '-C', root, 'apply', '--directory=' + directory.relative_to(root).as_posix()]
            run([*arguments, '--check', patch_file]); run([*arguments, patch_file])
        patch(cpp, cpp / 'SampleApp.patch')
        patch(staging, here / 'localdream_anima_native.patch')
        patch(staging, here / 'localdream_anima_flexible.patch')
        # 固定上游ABI已经支持CPU常驻权重，但CLI未暴露params_backend。只修改既有字段，
        # 不改变引擎ABI/计算后端；默认保持磁盘流式，显式16GB模式只常驻diffusion权重。
        configure_dit_storage(cpp)
        cmake = cpp / 'CMakeLists.txt'
        text = cmake.read_text(encoding='utf-8')
        start, end = text.index('file(COPY'), text.index('if(WIN32)')
        text = text[:start] + text[end:]
        text = text.replace('project(libstable_diffusion_core.so C CXX)', 'project(libkiyori_anima_core.so C CXX)')
        text = text.replace('set(SAMPLE_APP_DIR "${CMAKE_CURRENT_BINARY_DIR}/3rdparty/SampleApp")',
            'set(SAMPLE_APP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/3rdparty/SampleApp")')
        text = text.replace('if(WIN32)', 'if(CMAKE_HOST_WIN32)', 1)
        cmake.write_text(text, encoding='utf-8', newline='\n')
        tokenizer = cpp / '3rdparty/tokenizers-cpp'
        with (tokenizer / 'rust/Cargo.toml').open('a', encoding='utf-8', newline='\n') as output:
            output.write('\n[workspace]\n')
        for field in ('decode_str', 'id_to_token_result'):
            replace(tokenizer / 'rust/src/lib.rs', f'(*handle).{field}.len()', f'(&(*handle).{field}).len()')
        replace(tokenizer / 'CMakeLists.txt', 'cargo build ${TOKENIZERS_CPP_CARGO_FLAGS}',
            f'cargo +{rust} build --locked ${{TOKENIZERS_CPP_CARGO_FLAGS}}')
        if os.name == 'nt':
            replace(tokenizer / 'CMakeLists.txt', '/bin/llvm-ar\n', '/bin/llvm-ar.exe\n')
            replace(tokenizer / 'CMakeLists.txt', '${ANDROID_NATIVE_API_LEVEL}-clang\n', '${ANDROID_NATIVE_API_LEVEL}-clang.cmd\n')
            replace(tokenizer / 'CMakeLists.txt', '${ANDROID_NATIVE_API_LEVEL}-clang++\n', '${ANDROID_NATIVE_API_LEVEL}-clang++.cmd\n')
        publish_source(staging, prepared, key)
    return prepared, sdk, key


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('repository', 'sdk', 'ndk', 'cmake', 'jni-output', 'assets-output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--ninja', type=Path)
    args = parser.parse_args()
    root = args.repository.resolve(strict=True); here = Path(__file__).resolve().parent
    for output in (args.jni_output, args.assets_output):
        if not output.resolve().is_relative_to(root / 'build'):
            raise ValueError('Native output must stay in repository build directory')
    contract = json.loads((root / 'toolchains.json').read_text())
    lock = json.loads((here / 'source-lock.json').read_text())
    if lock['schema'] != 1 or lock['profile'] != 'kiyori.anima.native_global.v1': raise ValueError('Unknown native profile')
    version = subprocess.check_output([str(args.cmake), '--version'], text=True)
    if not version.startswith('cmake version ' + contract['cmake']['version'] + '\n'): raise ValueError('CMake version differs from toolchains.json')
    ndk = (args.ndk / 'source.properties').read_text()
    if not re.search(r'Pkg.Revision\s*=\s*' + re.escape(contract['android']['ndk']) + r'\s*$', ndk, re.M): raise ValueError('NDK version differs from toolchains.json')
    suffix = '.exe' if os.name == 'nt' else ''
    ninjas = list((args.sdk / 'cmake').glob('*/bin/ninja' + suffix))
    if args.ninja: ninjas.append(args.ninja)
    if path := shutil.which('ninja'): ninjas.append(Path(path))
    if not ninjas: raise ValueError('An installed Ninja executable is required')
    def ninja_version(path): return tuple(map(int, subprocess.check_output([str(path), '--version'], text=True).strip().split('.')))
    ninja = max(ninjas, key=ninja_version)
    if ninja_version(ninja) != tuple(map(int, contract['ninja']['version'].split('.'))): raise ValueError('Ninja version differs from toolchains.json')
    cache = root / '.cxx/android/app/sources'; cache.mkdir(parents=True, exist_ok=True)
    if not cache.resolve().is_relative_to(root): raise ValueError('Native source cache escapes repository')
    source, sdk, key = prepare(root, here, cache, lock, contract['rust']['version'])
    build = root / '.cxx/android/app/anima-native-build' / key[:20]
    run([args.cmake, '-S', here, '-B', build, '-G', 'Ninja', '-DCMAKE_BUILD_TYPE=Release',
        '-DCMAKE_TOOLCHAIN_FILE=' + str(args.ndk / 'build/cmake/android.toolchain.cmake'),
        '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_static',
        '-DKIYORI_ANIMA_SOURCE=' + str(source), '-DQNN_SDK_ROOT=' + str(sdk), '-DCMAKE_MAKE_PROGRAM=' + str(ninja)])
    run([args.cmake, '--build', build, '--target', 'libkiyori_anima_core.so', '--parallel', '8'])
    binary = build / 'bin/arm64-v8a/libkiyori_anima_core.so'
    if not binary.is_file(): raise ValueError('Native profile binary missing')
    destination = args.jni_output / 'arm64-v8a/libkiyori_anima_core.so'; destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(binary, destination)
    assets = args.assets_output / 'local_image/anima_native'; assets.mkdir(parents=True, exist_ok=True)
    notices = assets / 'licenses'; notices.mkdir(exist_ok=True)
    # 只复制公开依赖中的许可/归属原文，不打包 SDK 头文件、模型、缓存或宿主路径。
    license_rows = []
    ndk_notices = {}
    for name in ('NOTICE', 'NOTICE.toolchain'):
        original = args.ndk / name
        if original.is_symlink() or not original.is_file() or not 0 < original.stat().st_size <= 2 * 1024 * 1024:
            raise ValueError('NDK static C++ notice is missing or invalid')
        data = original.read_bytes()
        target = notices / 'ndk' / name; target.parent.mkdir(exist_ok=True)
        target.write_bytes(data)
        license_rows.append('ndk/' + name); ndk_notices[name] = sha(data)
    # Cargo metadata 还需读取锁文件中未参与本目标编译的包许可，允许下载固定锁版本。
    cargo = subprocess.check_output(['cargo', '+' + contract['rust']['version'], 'metadata', '--locked', '--format-version', '1',
        '--manifest-path', str(source / 'app/src/main/cpp/3rdparty/tokenizers-cpp/rust/Cargo.toml')], text=True)
    packages = json.loads(cargo)['packages']
    license_roots = [(source, 'source'), (sdk, 'sdk')] + [(Path(p['manifest_path']).parent, 'rust/' + p['name'] + '-' + p['version']) for p in packages]
    for base, label in license_roots:
        for pattern in ('LICENSE*', 'COPYING*', 'NOTICE*'):
            for path in base.rglob(pattern):
                # 上游 zstd/build/LICENSE 是空占位；不能把空文件计为有效许可。
                if path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= 2 * 1024 * 1024:
                    name = label + '/' + path.relative_to(base).as_posix()
                    target = notices / name; target.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, target)
                    license_rows.append(name)
    metadata = {'profile': lock['profile'], 'sourceKey': key, 'upstreamCommit': lock['upstreamCommit'],
        'binarySha256': sha(binary.read_bytes()), 'sdkVersion': '2.51.0.260929', 'licenses': sorted(set(license_rows)),
        'cppRuntime': 'static', 'ndkVersion': contract['android']['ndk'], 'ndkNotices': ndk_notices,
        'rustPackages': [{key: p[key] for key in ('name', 'version', 'license')} for p in packages]}
    (assets / 'source.json').write_text(json.dumps(metadata, indent=2) + '\n', encoding='utf-8')
    print('Built verified Anima native profile:', metadata['binarySha256'], flush=True)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
