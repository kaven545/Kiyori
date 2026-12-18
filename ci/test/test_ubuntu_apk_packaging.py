"""Offline fixture regressions for Ubuntu rootfs APK packaging audit (APK-05)."""
from __future__ import annotations

import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import warnings
import zipfile

SCRIPT_PATH = Path(__file__).resolve().parents[1] / "script/check_ubuntu_apk_packaging.py"
SPEC = importlib.util.spec_from_file_location("check_ubuntu_apk_packaging", SCRIPT_PATH)
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class UbuntuApkPackagingTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.assets_dir = self.root / "libraries/terminal/src/main/assets"
        self.assets_dir.mkdir(parents=True)
        self.apk = self.root / "build/android/app/outputs/apk/debug/app-debug.apk"
        self.apk.parent.mkdir(parents=True)

        self.archive_payload = b"synthetic-resolute-tar-xz-payload" * 16
        self.archive_sha256 = hashlib.sha256(self.archive_payload).hexdigest()
        (self.assets_dir / MODULE.CURRENT_NAME).write_bytes(self.archive_payload)

        self.manifest_obj = {
            "schema": "kiyori.rootfs.manifest.v1",
            "distribution": "ubuntu",
            "release": "26.04.1",
            "codename": "resolute",
            "architecture": "arm64",
            "asset": {
                "filename": MODULE.CURRENT_NAME,
                "sha256": self.archive_sha256,
                "compressedBytes": len(self.archive_payload),
            },
        }
        self.manifest_bytes = (json.dumps(self.manifest_obj, indent=2) + "\n").encode("utf-8")
        (self.assets_dir / MODULE.MANIFEST_NAME).write_bytes(self.manifest_bytes)

    def _build_apk(
        self,
        *,
        manifest_bytes: bytes | None = None,
        archive_payload: bytes | None = None,
        duplicate_manifest: bool = False,
        include_legacy: bool = False,
    ) -> None:
        m_bytes = self.manifest_bytes if manifest_bytes is None else manifest_bytes
        a_bytes = self.archive_payload if archive_payload is None else archive_payload
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(self.apk, "w") as zf:
                zf.writestr(f"assets/{MODULE.CURRENT_NAME}", a_bytes)
                zf.writestr(f"assets/{MODULE.MANIFEST_NAME}", m_bytes)
                if duplicate_manifest:
                    zf.writestr(f"assets/{MODULE.MANIFEST_NAME}", m_bytes)
                if include_legacy:
                    zf.writestr(f"assets/{MODULE.LEGACY_NAME}", b"retired-noble")

    def test_valid_apk_passes(self):
        self._build_apk()
        report = MODULE.audit_ubuntu_apk(self.root, self.apk)
        self.assertEqual(report["resoluteMembers"], 1)
        self.assertEqual(report["resoluteBytes"], len(self.archive_payload))
        self.assertEqual(report["resoluteSha256"], self.archive_sha256)
        self.assertEqual(report["nobleMembers"], 0)
        self.assertEqual(report["manifestMembers"], 1)
        self.assertEqual(report["manifestSha256"], hashlib.sha256(self.manifest_bytes).hexdigest())

    def test_tampered_packaged_manifest_fails_with_source_manifest_error(self):
        tampered = json.loads(self.manifest_bytes.decode("utf-8"))
        tampered["release"] = "24.04.1"
        self._build_apk(manifest_bytes=(json.dumps(tampered, indent=2) + "\n").encode("utf-8"))
        with self.assertRaisesRegex(ValueError, "源清单不符"):
            MODULE.audit_ubuntu_apk(self.root, self.apk)

    def test_duplicate_manifest_entry_fails(self):
        self._build_apk(duplicate_manifest=True)
        with self.assertRaisesRegex(ValueError, "源清单不符"):
            MODULE.audit_ubuntu_apk(self.root, self.apk)

    def test_legacy_noble_archive_present_fails(self):
        self._build_apk(include_legacy=True)
        with self.assertRaisesRegex(ValueError, "归档不符"):
            MODULE.audit_ubuntu_apk(self.root, self.apk)

    def test_tampered_resolute_archive_fails_with_archive_error(self):
        self._build_apk(archive_payload=self.archive_payload + b"tampered")
        with self.assertRaisesRegex(ValueError, "归档不符"):
            MODULE.audit_ubuntu_apk(self.root, self.apk)


if __name__ == "__main__":
    unittest.main()
