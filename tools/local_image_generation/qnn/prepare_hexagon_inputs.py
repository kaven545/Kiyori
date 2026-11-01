"""按公开文件摘要获取固定Hexagon编译输入，保留本地缓存；不安装系统软件。"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import shutil
import stat
import tarfile
import urllib.request
import zipfile

from compile_hmx_probe import SDK_AUDIT_SHA256, digest

HERE = Path(__file__).resolve().parent
BLOCK = 65536
INPUT_LOCK_SHA256 = '045c27183d542772aad27b7b2b49d5c894a7365a83c2ead212f7f046f3ddcd0f'


def audit_bytes(lock):
    data = lock.read_bytes()
    if hashlib.sha256(data).hexdigest() != INPUT_LOCK_SHA256:
        raise ValueError('fixed public Hexagon input lock changed')
    # 首次Windows来源记录使用CRLF，其摘要已被设备证据引用；公共JSON遵守仓库LF，
    # 输出时恢复该确定编码，保留既有证据身份，而不是修改所有下游记录的摘要。
    original = data.replace(b'\n', b'\r\n')
    if hashlib.sha256(original).hexdigest() != SDK_AUDIT_SHA256:
        raise ValueError('original Hexagon audit encoding identity changed')
    return original


def relative(name):
    path = PurePosixPath(name)
    if path.is_absolute() or '..' in path.parts or ':' in name or '\\' in name:
        raise ValueError('unsafe Hexagon input path')
    return path


def safe_file(root, name):
    path = root.joinpath(*relative(name).parts)
    if not path.resolve().is_relative_to(root.resolve()):
        raise ValueError('Hexagon input escapes cache')
    for parent in (path, *path.parents):
        if parent == root:
            break
        if parent.is_symlink() or parent.is_junction():
            raise ValueError('Hexagon host cache cannot contain reparse points')
    return path


def verify_host(root, audit):
    for row in audit['files']:
        if stat.S_ISLNK(row['mode']):
            path = safe_file(root, row['path'])
            if path.exists():
                raise ValueError('Windows SDK links must remain audited metadata')
            continue  # Windows保留链接元数据；Linux在独立目录重建并核验链接。
        path = safe_file(root, row['path'])
        if not path.is_file() or path.stat().st_size != row['bytes'] or digest(path) != row['sha256']:
            raise ValueError('Hexagon input identity changed: ' + row['path'])


class Archive(io.RawIOBase):
    def __init__(self, root, audit):
        self.root, self.audit, self.position = root, audit, 0
        self.cache = root / 'ranges'
        self.cache.mkdir(exist_ok=True)
        if self.cache.is_symlink() or self.cache.is_junction():
            raise ValueError('range cache cannot be redirected')

    def seekable(self):
        return True

    def tell(self):
        return self.position

    def seek(self, offset, whence=0):
        self.position = offset if whence == 0 else self.position + offset if whence == 1 else self.audit['archive_bytes'] + offset
        if not 0 <= self.position <= self.audit['archive_bytes']:
            raise ValueError('invalid SDK archive offset')
        return self.position

    def block(self, start):
        end = min(self.audit['archive_bytes'] - 1, start + BLOCK - 1)
        path, record = self.cache / f'{start:010d}.bin', self.cache / f'{start:010d}.json'
        if path.exists():
            metadata = json.loads(record.read_text(encoding='utf8'))
            if (path.is_symlink() or path.is_junction() or path.stat().st_size != end - start + 1 or
                    metadata != dict(start=start, end=end, sha256=digest(path))):
                raise ValueError('checked SDK range changed')
            return path.read_bytes()
        if record.exists():
            raise ValueError('incomplete prior SDK range; inspect before removing')
        request = urllib.request.Request(self.audit['url'], headers={'Range': f'bytes={start}-{end}',
                                         'Accept-Encoding': 'identity', 'User-Agent': 'Kiyori-build-inputs'})
        with urllib.request.urlopen(request, timeout=60) as response:
            if response.status != 206 or response.headers.get('Content-Range') != f"bytes {start}-{end}/{self.audit['archive_bytes']}":
                raise ValueError('official SDK range identity changed')
            data = response.read(end - start + 2)
        if len(data) != end - start + 1:
            raise ValueError('truncated SDK range')
        with path.open('xb') as stream:
            stream.write(data)
        with record.open('x', encoding='utf8', newline='\n') as stream:
            json.dump(dict(start=start, end=end, sha256=hashlib.sha256(data).hexdigest()), stream)
        return data

    def read(self, count=-1):
        if count < 0:
            count = self.audit['archive_bytes'] - self.position
        count = min(count, self.audit['archive_bytes'] - self.position)
        if count > 128 * 1024**2:
            raise ValueError('SDK ZIP read exceeds bound')
        result = bytearray()
        while count:
            start = self.position // BLOCK * BLOCK
            data = self.block(start)
            part = data[self.position - start:self.position - start + count]
            if not part:
                raise ValueError('empty SDK range')
            result.extend(part); self.position += len(part); count -= len(part)
        return bytes(result)


def acquire(root, audit, lock):
    if (root / 'source-audit.json').exists():
        if digest(root / 'source-audit.json') != SDK_AUDIT_SHA256:
            raise ValueError('existing SDK audit changed')
        verify_host(root, audit)
        return
    root.mkdir(parents=True, exist_ok=True)
    if root.is_symlink() or root.is_junction() or shutil.disk_usage(root).free < 24 * 1024**3:
        raise ValueError('requires an owned SDK directory and 24GiB free space')
    with zipfile.ZipFile(Archive(root, audit)) as package:
        if len(package.infolist()) != 18754:
            raise ValueError('fixed SDK ZIP inventory changed')
        for index, row in enumerate(audit['files']):
            entry = package.getinfo(row['path'])
            if entry.is_dir() or entry.file_size != row['bytes'] or entry.external_attr >> 16 != row['mode']:
                raise ValueError('fixed SDK entry metadata changed')
            data = package.read(entry)  # ZIP CRC及锁定SHA-256均须成立。
            if hashlib.sha256(data).hexdigest() != row['sha256']:
                raise ValueError('fixed SDK entry checksum changed')
            if stat.S_ISLNK(row['mode']):
                continue
            path = safe_file(root, row['path'])
            path.parent.mkdir(parents=True, exist_ok=True)
            if path.exists():
                if digest(path) != row['sha256']:
                    raise ValueError('existing SDK input changed')
            else:
                with path.open('xb') as stream:
                    stream.write(data)
            if index % 100 == 0:
                print(json.dumps(dict(stage='sdk_acquisition', completed=index + 1, total=len(audit['files']))), flush=True)
    verify_host(root, audit)
    with (root / 'source-audit.json').open('xb') as stream:
        stream.write(audit_bytes(lock))


def seed_inputs(root, source, audit, lock):
    if root.exists():
        raise ValueError('SDK seed destination must be new')
    if digest(source / 'source-audit.json') != SDK_AUDIT_SHA256:
        raise ValueError('SDK seed audit changed')
    verify_host(source, audit)
    if shutil.disk_usage(root.parent).free < 24 * 1024**3:
        raise ValueError('requires seed size plus protected build space')
    root.mkdir()
    for row in audit['files']:
        if stat.S_ISLNK(row['mode']):
            continue
        target = safe_file(root, row['path'])
        target.parent.mkdir(parents=True, exist_ok=True)
        with safe_file(source, row['path']).open('rb') as reader, target.open('xb') as writer:
            shutil.copyfileobj(reader, writer)
    verify_host(root, audit)
    with (root / 'source-audit.json').open('xb') as stream:
        stream.write(audit_bytes(lock))


def bundle(root, audit):
    archive = safe_file(root, 'wsl-' + SDK_AUDIT_SHA256[:12] + '.tar')
    links = {row['path']: row['target'] for row in audit['symlinks']}
    if not archive.exists():
        with tarfile.open(archive, 'x') as package:
            for row in audit['files']:
                relative(row['path'])
                info = tarfile.TarInfo(row['path']); info.mode = row['mode'] & 0o777
                if stat.S_ISLNK(row['mode']):
                    target = links[row['path']]
                    if PurePosixPath(target).is_absolute() or hashlib.sha256(target.encode()).hexdigest() != row['sha256']:
                        raise ValueError('SDK symlink identity changed')
                    info.type = tarfile.SYMTYPE; info.linkname = target; package.addfile(info)
                else:
                    info.size = row['bytes']
                    with safe_file(root, row['path']).open('rb') as stream:
                        package.addfile(info, stream)
            data = (root / 'source-audit.json').read_bytes()
            info = tarfile.TarInfo('source-audit.json'); info.size = len(data); info.mode = 0o600
            package.addfile(info, io.BytesIO(data))
    result = dict(tar=archive.name, sha256=digest(archive), audit_sha256=SDK_AUDIT_SHA256,
                  wsl_root='/tmp/kiyori-hexagon-' + SDK_AUDIT_SHA256[:12])
    record = root / 'wsl-transfer.json'
    if record.exists():
        if json.loads(record.read_text(encoding='utf8')) != result:
            raise ValueError('existing SDK transfer changed')
    else:
        record.write_text(json.dumps(result, indent=2)+'\n', encoding='utf8')
    return record


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--verify-only', action='store_true')
    parser.add_argument('--make-wsl-bundle', action='store_true')
    parser.add_argument('--seed', type=Path, help='Copy only previously verified fixed SDK inputs into a new build cache')
    args = parser.parse_args()
    lock = HERE / 'hexagon-sdk-inputs.json'
    audit_bytes(lock)
    audit, root = json.loads(lock.read_text(encoding='utf8')), args.output.resolve()
    if args.seed:
        if args.verify_only:
            raise ValueError('--seed and --verify-only are mutually exclusive')
        seed_inputs(root, args.seed.resolve(), audit, lock)
    elif args.verify_only:
        if digest(root / 'source-audit.json') != SDK_AUDIT_SHA256:
            raise ValueError('SDK audit changed')
        verify_host(root, audit)
    else:
        acquire(root, audit, lock)
    transfer = bundle(root, audit) if args.make_wsl_bundle else None
    print(json.dumps(dict(status='fixed_hexagon_inputs_verified', files=len(audit['files']),
                          audit_sha256=SDK_AUDIT_SHA256, transfer=str(transfer) if transfer else None)), flush=True)


if __name__ == '__main__':
    main()
