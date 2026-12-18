"""Reject embedded Flutter while allowing user development templates."""
from pathlib import Path
import struct
import tempfile
import unittest
import warnings
import zipfile
from tools.android.check_android_mode import verify_android_mode


def _inject_gap_and_signing_block(apk: Path, *, gap_bytes: int, sig_payload_len: int) -> None:
    """Create a valid ZIP with an explicit inter-entry gap and synthetic APK Signing Block."""
    raw = bytearray(apk.read_bytes())
    eocd_pos = raw.rfind(b"PK\x05\x06")
    assert eocd_pos > 0
    cd_size, cd_offset = struct.unpack_from("<II", raw, eocd_pos + 12)

    # Synthetic APK Signing Block: [uint64 size_of_block][payload][uint64 size_of_block]["APK Sig Block 42"]
    size_of_block = sig_payload_len + 8 + 16
    sig_block = (
        struct.pack("<Q", size_of_block)
        + (b"\x00" * sig_payload_len)
        + struct.pack("<Q", size_of_block)
        + b"APK Sig Block 42"
    )
    inserted = (b"\x00" * gap_bytes) + sig_block
    new_cd_offset = cd_offset + len(inserted)

    updated = bytearray()
    updated += raw[:cd_offset]
    updated += inserted
    updated += raw[cd_offset:eocd_pos + 16]
    updated += struct.pack("<I", new_cd_offset)
    updated += raw[eocd_pos + 20:]
    apk.write_bytes(bytes(updated))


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
        self.assertEqual(report["gapBytes"], 0)
        self.assertEqual(report["signingBlockBytes"], 0)
        self.assertEqual(
            report["compressedEntryBytes"]
            + report["headerBytes"]
            + report["gapBytes"]
            + report["signingBlockBytes"]
            + report["centralDirBytes"],
            report["bytes"],
        )

    def test_zip_layout_accounts_for_gap_and_apk_signing_block_strictly(self):
        with zipfile.ZipFile(self.apk, "w", compression=zipfile.ZIP_STORED) as package:
            package.writestr("classes.dex", b"dex-payload")
            package.writestr("lib/arm64-v8a/libkiyori_runtime_jni.so", b"elf-payload")
        _inject_gap_and_signing_block(self.apk, gap_bytes=1024, sig_payload_len=64)
        report = verify_android_mode(self.apk)
        self.assertEqual(report["gapBytes"], 1024)
        self.assertEqual(report["signingBlockBytes"], 8 + 64 + 8 + 16)
        self.assertGreater(report["headerBytes"], 0)
        self.assertGreater(report["centralDirBytes"], 0)
        self.assertEqual(
            report["compressedEntryBytes"]
            + report["headerBytes"]
            + report["gapBytes"]
            + report["signingBlockBytes"]
            + report["centralDirBytes"],
            report["bytes"],
        )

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
