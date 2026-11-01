"""在独立WSL目录重建固定SDK权限/安全链接；已有目录只核验，不覆盖。"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import stat
import subprocess
import tarfile

from compile_hmx_probe import SDK_AUDIT_SHA256, digest, wsl_path
from prepare_hexagon_inputs import audit_bytes, relative, verify_host


def materialize(source):
    manifest = json.loads((source / 'wsl-transfer.json').read_text(encoding='utf8'))
    destination = Path(manifest['wsl_root'])
    if (manifest['audit_sha256'] != SDK_AUDIT_SHA256 or destination.parent != Path('/tmp') or
            destination.name != 'kiyori-hexagon-' + SDK_AUDIT_SHA256[:12] or destination.is_symlink()):
        raise ValueError('fixed WSL SDK owner identity changed')
    archive = source.joinpath(*relative(manifest['tar']).parts)
    audit = json.loads((source / 'source-audit.json').read_text(encoding='utf8'))
    if digest(source / 'source-audit.json') != SDK_AUDIT_SHA256:
        raise ValueError('SDK audit changed')
    if not destination.exists():
        if digest(archive) != manifest['sha256']:
            raise ValueError('SDK transfer changed')
        destination.mkdir()
        links, names = [], set()
        allowed = {row['path'] for row in audit['files']} | {'source-audit.json'}
        with tarfile.open(archive) as package:
            for item in package:
                relative(item.name)
                if item.name not in allowed or item.name in names or not (item.isfile() or item.issym()):
                    raise ValueError('SDK transfer inventory changed')
                names.add(item.name)
                path = destination / item.name
                if not path.resolve().is_relative_to(destination) or item.size > 256 * 1024**2:
                    raise ValueError('unsafe SDK transfer path/size')
                path.parent.mkdir(parents=True, exist_ok=True)
                if item.issym():
                    if PurePosixPath(item.linkname).is_absolute() or not (path.parent / item.linkname).resolve().is_relative_to(destination):
                        raise ValueError('SDK link escapes owner')
                    links.append((path, item.linkname))
                else:
                    with package.extractfile(item) as reader, path.open('xb') as writer:
                        while data := reader.read(1024 * 1024):
                            writer.write(data)
                    os.chmod(path, item.mode & 0o777)
        if names != allowed:
            raise ValueError('incomplete SDK transfer')
        for path, target in links:
            path.symlink_to(target)
    if digest(destination / 'source-audit.json') != SDK_AUDIT_SHA256:
        raise ValueError('materialized SDK source identity changed')
    for row in audit['files']:
        path = destination.joinpath(*relative(row['path']).parts)
        if not path.resolve().is_relative_to(destination):
            raise ValueError('SDK materialized path escapes owner')
        if stat.S_ISLNK(row['mode']):
            if not path.is_symlink() or not path.exists():
                raise ValueError('SDK symbolic link changed')
            data = os.readlink(path).encode()
            checksum, size = hashlib.sha256(data).hexdigest(), len(data)
        else:
            if path.is_symlink() or not path.is_file() or stat.S_IMODE(path.stat().st_mode) != row['mode'] & 0o777:
                raise ValueError('SDK regular file or permissions changed')
            checksum, size = digest(path), path.stat().st_size
        if checksum != row['sha256'] or size != row['bytes']:
            raise ValueError('SDK materialized checksum changed: ' + row['path'])
    return dict(status='wsl_private_sdk_verified', root=str(destination), files=len(audit['files']))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', required=True, type=Path)
    parser.add_argument('--distribution', default='Ubuntu-26.04')
    parser.add_argument('--wsl-job', action='store_true', help=argparse.SUPPRESS)
    args = parser.parse_args()
    if args.wsl_job:
        print(json.dumps(materialize(args.source.resolve())), flush=True)
        return
    lock = Path(__file__).with_name('hexagon-sdk-inputs.json')
    audit_bytes(lock)
    source = args.source.resolve()
    if digest(source / 'source-audit.json') != SDK_AUDIT_SHA256:
        raise ValueError('fixed source audit required')
    verify_host(source, json.loads(lock.read_text(encoding='utf8')))
    command = ['wsl.exe', '-d', args.distribution, '--exec', 'python3', wsl_path(__file__),
               '--source', wsl_path(source), '--wsl-job']
    process = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=180, check=True)
    result = json.loads(process.stdout)
    if result['status'] != 'wsl_private_sdk_verified' or result['files'] != 2073:
        raise ValueError('WSL materialization did not complete')
    print(json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
