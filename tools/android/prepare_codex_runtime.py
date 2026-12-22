"""Prepare the pinned Codex app-server executable for the separate debug companion APK."""
import argparse
import base64
import hashlib
import json
from pathlib import Path
import shutil
import struct
import tarfile
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[2]


def check_elf(header: bytes) -> None:
    if header[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<HH", header, 16) != (2, 183):
        raise ValueError("Expected a static AArch64 executable")
    offset = struct.unpack_from("<Q", header, 32)[0]
    size, count = struct.unpack_from("<HH", header, 54)
    loads = 0
    for i in range(count):
        kind, flags, pos, address, _, _, _, align = struct.unpack_from("<II6Q", header, offset + i * size)
        if kind in (2, 3):
            raise ValueError("Dynamic loader not allowed")
        if kind == 1:
            loads += 1
            if align < 16384 or (pos - address) % 16384 or flags & 3 == 3:
                raise ValueError("Unsupported load segment")
    if not loads:
        raise ValueError("Missing load segment")


def digest(path: Path, algorithm: str) -> bytes:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, algorithm).digest()


def prepare(archive: Path | None) -> None:
    lock = json.loads((ROOT / "config/agent-runtimes/codex.lock.json").read_text("utf-8"))["android_target"]
    dest = ROOT / "build/agent-runtimes/codex/arm64-v8a" / lock["packaged_executable_name"]
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
        if archive is None:
            archive = Path(tmp) / "codex.tgz"
            urllib.request.urlretrieve(lock["source"], archive)
        if digest(archive, "sha512") != base64.b64decode(lock["archive_sha512_base64"]):
            raise ValueError("Codex archive digest mismatch")
        host = lock["code_host"]
        if host["name"] != "libcodexcode_host.so":
            raise ValueError("Unexpected Android helper name")
        candidate, helper = Path(tmp) / "codex", Path(tmp) / "host"
        with tarfile.open(archive, "r:gz") as tar:
            for output_file, member_name, expected in (
                (candidate, lock["member"], lock["upstream_binary_sha256"]),
                (helper, host["member"], host["sha256"]),
            ):
                member = tar.getmember(member_name)
                if not member.isfile():
                    raise ValueError("Expected a regular file")
                with tar.extractfile(member) as stream, output_file.open("wb") as output:
                    shutil.copyfileobj(stream, output)
                if digest(output_file, "sha256").hex() != expected:
                    raise ValueError("Codex executable digest mismatch")
                with output_file.open("rb") as stream:
                    check_elf(stream.read(4096))

        # Android adaptation of Codex 0.178.0 (Apache-2.0). PackageManager only extracts
        # lib*.so. The CLI looks up its sibling by basename. Change only the two pinned
        # equal-length path constants, leaving ELF layout and the help text intact.
        old, new = b"codex-code-mode-host", host["name"].encode("ascii")
        with candidate.open("r+b") as stream:
            for offset in host["cli_basename_offsets"]:
                stream.seek(offset)
                if len(new) != len(old) or stream.read(len(old)) != old:
                    raise ValueError("CLI host path layout changed")
                stream.seek(offset)
                stream.write(new)
        if digest(candidate, "sha256").hex() != lock["binary_sha256"]:
            raise ValueError("Android Codex digest mismatch")
        helper.replace(dest.with_name(host["name"]))
        candidate.replace(dest)
    print(dest, lock["binary_sha256"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--archive", type=Path, help="Previously downloaded official .tgz")
    prepare(parser.parse_args().archive)
