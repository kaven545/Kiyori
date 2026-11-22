"""Reject embedded Flutter while allowing user development templates."""
from pathlib import Path
import tempfile
import unittest
import warnings
import zipfile
from tools.android.check_android_mode import verify_android_mode


class AndroidBuildModeTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.apk = Path(directory.name) / "app.apk"

    def test_product_flutter_template_is_not_an_embedded_runtime(self):
        with zipfile.ZipFile(self.apk, "w") as package:
            package.writestr("assets/templates/flutter/pubspec.yaml", "name: user_project")
            package.writestr("lib/arm64-v8a/libkiyori_runtime_jni.so", b"runtime")
        report = verify_android_mode(self.apk)
        self.assertEqual(report["mode"], "native")
        self.assertFalse(report["flutterRuntimeAssets"])

    def test_each_retired_runtime_entry_is_rejected_independently(self):
        for name in ("assets/flutter_assets/kernel_blob.bin", "lib/arm64-v8a/libflutter.so",
                     "lib/arm64-v8a/libkiyori_ffi.so", "lib/arm64-v8a/libapp.so"):
            with self.subTest(name=name):
                with zipfile.ZipFile(self.apk, "w") as package:
                    package.writestr(name, b"stale runtime")
                with self.assertRaisesRegex(ValueError, "Native APK contains"):
                    verify_android_mode(self.apk)

    def test_duplicate_entries_are_rejected(self):
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(self.apk, "w") as package:
                package.writestr("classes.dex", b"first")
                package.writestr("classes.dex", b"second")
        with self.assertRaisesRegex(ValueError, "duplicate"):
            verify_android_mode(self.apk)


if __name__ == "__main__":
    unittest.main()
