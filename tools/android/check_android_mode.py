"""Reject retired Flutter runtime assets in the native Android APK."""
from __future__ import annotations
import argparse
import json
from pathlib import Path
import zipfile


def verify_android_mode(apk: Path) -> dict[str, object]:
    """Inspect actual entries; user development templates are not an embedded runtime."""
    with zipfile.ZipFile(apk) as package:
        names = package.namelist()
        if len(names) != len(set(names)):
            raise ValueError("APK has duplicate ZIP entries")
        assets = any(name.startswith("assets/flutter_assets/") for name in names)
        libraries = any(name.startswith("lib/") and name.rsplit("/", 1)[-1] in
                        {"libflutter.so", "libkiyori_ffi.so", "libapp.so"} for name in names)
        if assets or libraries:
            raise ValueError("Native APK contains retired Flutter runtime assets or libraries")
        # ZIP writers may retain gaps; payload size and file size are different evidence.
        return {"apk": str(apk.resolve()), "mode": "native", "bytes": apk.stat().st_size,
                "compressedEntryBytes": sum(info.compress_size for info in package.infolist()),
                "flutterRuntimeAssets": False}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    print(json.dumps(verify_android_mode(args.apk), indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
