"""Prepare or verify the original Android ARM64 CLI for a private local build."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
LOCK = json.loads((ROOT / "config/agent-runtimes/antigravity.lock.json").read_text("utf-8"))
WORK = ROOT / "build/agent-runtimes/antigravity"
ENTRY = "arm64-v8a/libantigravity_cli.so"
BINARY = WORK / "jniLibs" / ENTRY


def verify(stream, algorithm="sha256"):
    actual = hashlib.file_digest(stream, algorithm).hexdigest()
    expected = LOCK["binary_sha256" if algorithm == "sha256" else "archive_sha512"]
    if actual != expected:
        raise ValueError(f"Antigravity {algorithm} mismatch: {actual}")
    print(algorithm, actual)


def prepare(archive):
    WORK.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=WORK) as temp:
        if archive is None:
            archive = Path(temp) / "android.tar.gz"
            if not LOCK["url"].startswith("https://storage.googleapis.com/antigravity-public/antigravity-cli/"):
                raise ValueError("Unexpected download location")
            with urllib.request.urlopen(LOCK["url"], timeout=120) as src, archive.open("wb") as dst:
                shutil.copyfileobj(src, dst)
        with archive.open("rb") as src:
            verify(src, "sha512")
            src.seek(0)
            with tarfile.open(fileobj=src, mode="r:gz") as tar:
                member = tar.getmember("antigravity")
                if not member.isfile():
                    raise ValueError("Expected a regular executable")
                output = Path(temp) / "antigravity"
                with tar.extractfile(member) as binary, output.open("wb") as dst:
                    shutil.copyfileobj(binary, dst)
        with output.open("rb") as src:
            verify(src)
        BINARY.parent.mkdir(parents=True, exist_ok=True)
        if BINARY.exists():
            with BINARY.open("rb") as existing:
                verify(existing)
        else:
            output.replace(BINARY)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    options = parser.add_mutually_exclusive_group(required=True)
    options.add_argument("--download", action="store_true")
    options.add_argument("--archive", type=Path)
    options.add_argument("--verify", action="store_true")
    options.add_argument("--apk", type=Path)
    args = parser.parse_args()
    if args.apk:
        with zipfile.ZipFile(args.apk) as apk:
            if apk.namelist().count("lib/" + ENTRY) != 1:
                raise ValueError("Expected exactly one bundled CLI")
            with apk.open("lib/" + ENTRY) as src:
                verify(src)
    elif args.verify:
        if not BINARY.is_file():
            parser.error("Prepare the local CLI first with --archive or --download")
        with BINARY.open("rb") as src:
            verify(src)
    else:
        prepare(args.archive)
