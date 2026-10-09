"""Verify that an Android APK matches its explicit native/foundation build mode."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import zipfile


def verify_android_mode(apk: Path, *, foundation: bool) -> dict[str, object]:
    """Check actual ZIP assets, not just Gradle configuration or native library count."""
    with zipfile.ZipFile(apk) as package:
        names = package.namelist()
        if len(names) != len(set(names)):
            raise ValueError("APK has duplicate ZIP entries")
        flutter_assets = [name for name in names if name.startswith("assets/flutter_assets/")]
        flutter_libraries = [name for name in names if name.startswith("lib/") and name.rsplit("/", 1)[-1] in ("libflutter.so", "libkiyori_ffi.so")]
        if not foundation:
            if flutter_assets or flutter_libraries:
                raise ValueError("Native APK contains foundation runtime assets or libraries")
        else:
            expected_libraries = {"lib/arm64-v8a/libflutter.so", "lib/arm64-v8a/libkiyori_ffi.so"}
            if set(flutter_libraries) != expected_libraries:
                raise ValueError("Foundation APK requires exactly the ARM64 Flutter and Kiyori FFI libraries")
            required = {"assets/flutter_assets/kernel_blob.bin", "assets/flutter_assets/isolate_snapshot_data", "assets/flutter_assets/NativeAssetsManifest.json"}
            if not required.issubset(names):
                raise ValueError("Foundation APK is missing runtime assets")
            if any(package.getinfo(name).file_size == 0 for name in required):
                raise ValueError("Foundation APK runtime assets must not be empty")
            manifest_info = package.getinfo("assets/flutter_assets/NativeAssetsManifest.json")
            if manifest_info.file_size > 64 * 1024:
                raise ValueError("Native Assets manifest exceeds the foundation bound")
            manifest = json.loads(package.read(manifest_info).decode("utf-8"))
            expected = {
                "format-version": [1, 0, 0],
                "native-assets": {
                    "android_arm64": {
                        "package:kiyori_bridge/src/generated/frb_generated.io.dart": ["absolute", "libkiyori_ffi.so"],
                    },
                },
            }
            if manifest != expected:
                raise ValueError("Foundation Native Assets manifest differs from the pinned ARM64 contract")
            if any(name.lower().endswith(".dll") for name in flutter_assets):
                raise ValueError("Foundation APK contains Windows native assets")
        # Incremental APK writers can retain unreferenced ZIP gaps. Report size separately
        # from entry payload size; it must not be mistaken for extra runtime assets.
        return {
            "apk": str(apk.resolve()),
            "mode": "foundation" if foundation else "native",
            "bytes": apk.stat().st_size,
            "compressedEntryBytes": sum(info.compress_size for info in package.infolist()),
            "flutterRuntimeAssets": bool(flutter_assets),
            "nativeAssetsContractVerified": foundation,
        }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--foundation", action="store_true")
    args = parser.parse_args()
    print(json.dumps(verify_android_mode(args.apk, foundation=args.foundation), indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
