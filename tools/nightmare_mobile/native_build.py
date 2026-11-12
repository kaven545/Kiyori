"""准备原版 JNI 的固定输入；只在缓存和生成目录写入，原版桥接源码不改写。"""
from __future__ import annotations

import json
from pathlib import Path
import sys
import tarfile
import urllib.request
import zipfile

from integration import ROOT, CACHE, MODULE, digest, write

sys.path.insert(0, str(ROOT / "tools/local_image_generation/native"))
from build_native import SdkZip

INPUTS = CACHE.parent / "jni-inputs"
LOCK = Path(__file__).with_name("native-inputs.json")


def checked(path: Path, meta: dict) -> bool:
    if not path.exists():
        return False
    if path.is_symlink() or not path.is_file() or path.stat().st_size != meta["bytes"] or digest(path.read_bytes()) != meta["sha256"]:
        raise ValueError(f"JNI build input changed: {path}")
    return True


def prepare() -> None:
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    INPUTS.mkdir(parents=True, exist_ok=True)
    archive = INPUTS / "quickjs-v0.16.2.tar.gz"
    if not archive.exists():
        with urllib.request.urlopen(lock["quickjs"]["url"], timeout=60) as response:
            write(archive, response.read())
    if digest(archive.read_bytes()) != lock["quickjs"]["sha256"]:
        raise ValueError("Original QuickJS archive digest differs")
    sdk = lock["qairt"]
    missing = [name for name, meta in sdk["files"].items() if not checked(INPUTS / "qairt" / name, meta)]
    if missing:
        with zipfile.ZipFile(SdkZip(sdk)) as package:
            for name in missing:
                data = package.read("qairt/2.49.0.260730/" + name)
                meta = sdk["files"][name]
                if len(data) != meta["bytes"] or digest(data) != meta["sha256"]:
                    raise ValueError(f"QAIRT header digest differs: {name}")
                write(INPUTS / "qairt" / name, data)
    print(f"Prepared original QuickJS v0.16.2 and {len(sdk['files'])} QAIRT 2.49 build inputs")


def stage(destination: Path) -> None:
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    if not destination.resolve().is_relative_to(ROOT / "build"):
        raise ValueError("JNI source output must stay inside repository build")
    archive = INPUTS / "quickjs-v0.16.2.tar.gz"
    if digest(archive.read_bytes()) != lock["quickjs"]["sha256"]:
        raise ValueError("Run integration.py prepare: original QuickJS required")
    for name, meta in lock["qairt"]["files"].items():
        if not checked(INPUTS / "qairt" / name, meta):
            raise ValueError("Run integration.py prepare: original QAIRT headers required")
    original = MODULE / "upstream/app/src/main/cpp"
    for source in original.rglob("*"):
        if source.is_file():
            write(destination / source.relative_to(original), source.read_bytes())
    # 归档摘要已经核对；不执行归档脚本，不接受链接或越界路径。
    with tarfile.open(archive) as package:
        for member in package.getmembers():
            relative = Path(*Path(member.name).parts[1:])
            if relative.is_absolute() or ".." in relative.parts:
                raise ValueError("Unsafe QuickJS archive path")
            if member.isfile():
                write(destination / "third_party/quickjs" / relative, package.extractfile(member).read())
    for name in lock["qairt"]["files"]:
        source = INPUTS / "qairt" / name
        if name.startswith("include/"):
            write(destination / name, source.read_bytes())
    write(destination.parent / "main/assets/nightmare-origin/quickjs-LICENSE", (destination / "third_party/quickjs/LICENSE").read_bytes())
    write(destination.parent / "main/assets/nightmare-origin/qairt-LICENSE.pdf", (INPUTS / "qairt/LICENSE.pdf").read_bytes())
