"""Reject embedded Flutter while allowing user development templates."""
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile
from tools.android.check_android_mode import main, verify_android_mode


def _inject_gap_and_signing_block(apk: Path, *, gap_bytes: int, sig_payload_len: int) -> None:
    """Create a valid ZIP with a trailing gap and synthetic APK Signing Block."""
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

    def test_reports_exact_offsets_and_enforces_optional_total_without_rewriting_apk(self):
        with zipfile.ZipFile(self.apk, "w") as package:
            package.writestr("a", b"data")
            first_end = package.fp.tell()
            package.fp.write(b"\0" * 25)
            package.start_dir = package.fp.tell()
            package.writestr("b", b"more")
            second_end = package.fp.tell()
        _inject_gap_and_signing_block(self.apk, gap_bytes=100, sig_payload_len=16)
        original = self.apk.read_bytes()
        self.assertNotIn("gaps", verify_android_mode(self.apk))
        for limit, status in [(124, 1), (125, 0)]:
            out = io.StringIO()
            with patch("sys.argv", ["check", str(self.apk), "--show-gaps", "--max-gap-bytes", str(limit)]), \
                    redirect_stdout(out):
                self.assertEqual(main(), status)
            self.assertEqual(json.loads(out.getvalue())["gaps"], [
                {"offset": first_end, "bytes": 25, "before": "b"},
                {"offset": second_end, "bytes": 100, "before": "APK Signing Block"},
            ])
        self.assertEqual(self.apk.read_bytes(), original)

    def test_streaming_data_descriptors_are_not_gaps_even_for_forced_zip64(self):
        class Stream(io.BytesIO):
            def seek(self, *args):
                raise io.UnsupportedOperation()

        stream = Stream()
        with zipfile.ZipFile(stream, "w") as package:
            for force in [True, False]:
                with package.open(str(force), "w", force_zip64=force) as entry:
                    entry.write(b"payload")
        self.apk.write_bytes(stream.getvalue())
        self.assertEqual(verify_android_mode(self.apk, show_gaps=True)["gaps"], [])
        self.apk.write_bytes(stream.getvalue().replace(b"PK\x07\x08", b"junk", 1))
        with self.assertRaisesRegex(ValueError, "descriptor"):
            verify_android_mode(self.apk)

    def test_alignment_extra_field_and_unsigned_descriptor_do_not_consume_a_real_gap(self):
        class Stream(io.BytesIO):
            def seek(self, *args):
                raise io.UnsupportedOperation()

        stream = Stream()
        with zipfile.ZipFile(stream, "w") as package:
            info = zipfile.ZipInfo("aligned")
            info.extra = struct.pack("<HH", 0xD935, 4) + b"\x04\0\0\0"
            package.writestr(info, b"data")
        # Drop the optional descriptor signature, keeping the directory at its
        # original offset by moving those four bytes into an explicit gap.
        raw = stream.getvalue()
        descriptor = raw.index(b"PK\x07\x08")
        end = descriptor + 16
        self.apk.write_bytes(raw[:descriptor] + raw[descriptor + 4:end] + b"\0" * 4 + raw[end:])
        report = verify_android_mode(self.apk, show_gaps=True)
        self.assertEqual(report["gaps"], [{"offset": end - 4, "bytes": 4, "before": "Central Directory"}])
        self.assertEqual(report["headerBytes"], 30 + len(info.filename) + len(info.extra) + 12)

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
