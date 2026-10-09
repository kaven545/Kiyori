"""Regression coverage for mode switches and cross-platform Native Assets pollution."""
from __future__ import annotations

import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

SPEC = importlib.util.spec_from_file_location("check_android_mode", Path(__file__).resolve().parents[2] / "tools/cross_platform/check_android_mode.py")
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class AndroidBuildModeTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.apk = Path(self.directory.name) / "app.apk"

    def write(self, *, target="android_arm64", assets=True, foundation=True):
        with zipfile.ZipFile(self.apk, "w") as package:
            package.writestr("assets/templates/flutter/README.md", "Product template is not an embedded Flutter runtime")
            if not foundation:
                return
            package.writestr("lib/arm64-v8a/libflutter.so", b"engine")
            package.writestr("lib/arm64-v8a/libkiyori_ffi.so", b"ffi")
            if assets:
                package.writestr("assets/flutter_assets/kernel_blob.bin", b"kernel")
                package.writestr("assets/flutter_assets/isolate_snapshot_data", b"isolate")
                package.writestr("assets/flutter_assets/NativeAssetsManifest.json", json.dumps({"format-version":[1,0,0],"native-assets":{target:{"package:kiyori_bridge/src/generated/frb_generated.io.dart":["absolute","libkiyori_ffi.so"]}}}))

    def test_product_flutter_templates_do_not_imply_foundation_runtime(self):
        self.write(foundation=False)
        self.assertFalse(MODULE.verify_android_mode(self.apk, foundation=False)["flutterRuntimeAssets"])

    def test_native_mode_rejects_stale_flutter_assets_after_mode_switch(self):
        self.write()
        with self.assertRaisesRegex(ValueError, "Native APK contains"):
            MODULE.verify_android_mode(self.apk, foundation=False)

    def test_foundation_libraries_alone_do_not_prove_valid_runtime(self):
        self.write(assets=False)
        with self.assertRaisesRegex(ValueError, "missing runtime"):
            MODULE.verify_android_mode(self.apk, foundation=True)

    def test_cross_platform_manifest_is_rejected_and_arm64_is_accepted(self):
        self.write(target="windows_x64")
        with self.assertRaisesRegex(ValueError, "manifest differs"):
            MODULE.verify_android_mode(self.apk, foundation=True)
        self.write()
        self.assertTrue(MODULE.verify_android_mode(self.apk, foundation=True)["nativeAssetsContractVerified"])


if __name__ == "__main__":
    unittest.main()
