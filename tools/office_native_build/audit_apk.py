"""核验最终 APK 的办公库、资源摘要及 LOK 直接读取的 ZIP STORE 要求。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import zipfile

try:
    from . import prepare, resources
except ImportError:
    import prepare
    import resources


def audit(apk: Path, runtime: Path, lock: dict) -> dict:
    asset_root = runtime / "assets"
    native_path = asset_root / "office/native-manifest.json"
    native = json.loads(native_path.read_text(encoding="utf-8"))
    resource_path = asset_root / "office/manifest.json"
    manifest = json.loads(resource_path.read_text(encoding="utf-8"))
    if (native["source_commit"] != lock["commit"] or manifest["source_commit"] != lock["commit"] or
            resources.digest(resource_path) != native["resource_manifest_sha256"] or
            {row["path"] for row in native["libraries"]} != set(lock["native_outputs"])):
        raise ValueError("Office APK audit input identity mismatch")
    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        expected_assets = {f"assets/{row['path']}" for row in manifest["files"]} | {
            "assets/office/manifest.json", "assets/office/native-manifest.json"}
        office_assets = {name for name in names if not name.endswith("/") and name.startswith(
            ("assets/program/", "assets/share/", "assets/unpack/", "assets/office/"))}
        if office_assets != expected_assets:
            raise ValueError("APK office asset namespace differs from the manifest")
        def verify(name, size, sha256, stored=False):
            if names.count(name) != 1:
                raise ValueError(f"Missing or duplicate APK member: {name}")
            entry = archive.getinfo(name)
            if entry.file_size != size or (stored and entry.compress_type != zipfile.ZIP_STORED):
                raise ValueError(f"Wrong APK member size/compression: {name}")
            with archive.open(entry) as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != sha256:
                    raise ValueError(f"Wrong APK member digest: {name}")
        for row in manifest["files"]:
            verify(f"assets/{row['path']}", row["size"], row["sha256"], stored=not row["unpack"])
        for path in (native_path, resource_path):
            verify(f"assets/office/{path.name}", path.stat().st_size, resources.digest(path))
        for row in native["libraries"]:
            verify(f"lib/{lock['abi']}/{row['path']}", row["size"], row["sha256"])
        if [name for name in names if name.startswith("lib/") and name.endswith("/libc++_shared.so")] != [
                "lib/arm64-v8a/libc++_shared.so"]:
            raise ValueError("APK C++ runtime owner is not unique")
    return {"apk": str(apk.absolute()), "size": apk.stat().st_size, "sha256": resources.digest(apk),
            "office_libraries": len(native["libraries"]), "office_resources": len(manifest["files"]),
            "source_commit": lock["commit"], "device_verified": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--runtime", type=Path, required=True)
    args = parser.parse_args()
    result = audit(args.apk, args.runtime, prepare.load_lock(Path(__file__).with_name("source_lock.json")))
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
