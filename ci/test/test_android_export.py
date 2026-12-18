"""Current APK identity, mode validation and sidecar replacement regressions."""
from __future__ import annotations

import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

TOOLS = Path(__file__).resolve().parents[2] / "tools/android"
sys.path.insert(0, str(TOOLS))
SPEC = importlib.util.spec_from_file_location("export_android", TOOLS / "export_android.py")
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)
sys.path.remove(str(TOOLS))


class AndroidExportTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.source = self.root / "build/android/app/outputs/apk/debug/app-debug.apk"
        self.source.parent.mkdir(parents=True)
        self.identity = {"applicationId": "com.kiyori", "versionCode": 1, "versionName": "0.1.0", "abi": "arm64-v8a"}
        self.source.with_name("output-metadata.json").write_text(json.dumps({
            "variantName": "debug", "artifactType": {"type": "APK"}, "applicationId": "com.kiyori",
            "elements": [{"outputFile": "app-debug.apk", "filters": [], "versionCode": 1, "versionName": "0.1.0"}],
        }), encoding="utf-8")
        self.addCleanup(patch.stopall)
        patch.object(MODULE, "inspect_identity", side_effect=lambda *args: self.identity).start()
        patch.object(MODULE, "git_state", return_value={"head": "a" * 40, "branch": "main", "dirty": True}).start()
        patch.object(MODULE.subprocess, "check_output", side_effect=lambda args, **kwargs:
            f"package: name='com.ai.assistance.operit.{('provider' if Path(args[-1]).stem == 'accessibility' else 'desktop')}' versionCode='1' versionName='0.1.0'\n"
        ).start()
        self.write()

    def write(self, *, hybrid=False, content="first"):
        with zipfile.ZipFile(self.source, "w") as package:
            package.writestr("classes.dex", content)
            for name in ("desktop",):
                package.writestr(f"assets/{name}.apk", name)
                package.writestr(f"assets/{name}_version.txt", "0.1.0\n")
            if hybrid:
                package.writestr("lib/arm64-v8a/libflutter.so", "engine")
                package.writestr("lib/arm64-v8a/libkiyori_ffi.so", "ffi")
                package.writestr("assets/flutter_assets/kernel_blob.bin", "kernel")
                package.writestr("assets/flutter_assets/isolate_snapshot_data", "snapshot")
                package.writestr("assets/flutter_assets/NativeAssetsManifest.json", json.dumps({
                    "format-version": [1, 0, 0], "native-assets": {"android_arm64": {
                        "package:kiyori_bridge/src/generated/frb_generated.io.dart": ["absolute", "libkiyori_ffi.so"],
                    }},
                }))

    def export(self):
        return MODULE.export_apk(self.root, aapt=Path("aapt"))

    def test_bundled_manifest_rejects_old_version_despite_current_marker(self):
        with patch.object(MODULE.subprocess, "check_output", return_value=
                          "package: name='com.ai.assistance.operit.desktop' versionCode='6' versionName='1.7'\n"):
            with self.assertRaisesRegex(ValueError, "Bundled desktop APK"):
                self.export()
        self.assertFalse((self.root / "build/artifacts").exists())

    def test_marker_cannot_claim_another_version_than_apk(self):
        with zipfile.ZipFile(self.source, "w") as package:
            package.writestr("assets/desktop.apk", "fixture")
            package.writestr("assets/desktop_version.txt", "1.7")
        with self.assertRaisesRegex(ValueError, "marker differs"):
            MODULE.inspect_companions(self.source, Path("aapt"))

    def test_retired_accessibility_apk_cannot_be_exported(self):
        with zipfile.ZipFile(self.source, "a") as package:
            package.writestr("assets/accessibility.apk", "old companion")
        with self.assertRaisesRegex(ValueError, "Retired accessibility companion"):
            self.export()

    def test_retired_accessibility_version_marker_cannot_be_exported(self):
        with zipfile.ZipFile(self.source, "a") as package:
            package.writestr("assets/accessibility_version.txt", "0.1.0")
        with self.assertRaisesRegex(ValueError, "Retired accessibility companion"):
            self.export()

    def test_development_version_cannot_increment_even_with_matching_metadata(self):
        self.identity["versionCode"] = 2
        path = self.source.with_name("output-metadata.json")
        metadata = json.loads(path.read_text())
        metadata["elements"][0]["versionCode"] = 2
        path.write_text(json.dumps(metadata))
        with self.assertRaisesRegex(ValueError, "must retain version"):
            self.export()

    def test_current_apk_keeps_its_path_and_records_dirty_metadata(self):
        report = self.export()
        apk = Path(report["apk"])
        self.assertEqual(apk, self.source)
        self.assertEqual(apk.read_bytes(), self.source.read_bytes())
        self.assertFalse((self.root / "build/artifacts").exists())
        self.assertTrue(report["git"]["dirty"])
        self.assertEqual(apk.with_name(apk.name + ".sha256").read_text(), f'{report["sha256"]}  {apk.name}\n')

    def test_new_build_overwrites_same_path_without_retaining_history(self):
        first = self.export()
        self.write(content="second")
        second = self.export()
        self.assertEqual(first["apk"], second["apk"])
        self.assertNotEqual(first["sha256"], second["sha256"])
        self.assertEqual(list(self.root.rglob("*.apk")), [self.source])
        self.assertEqual(second["apk"], self.export()["apk"])
        latest = Path(second["buildInfo"])
        self.assertEqual(json.loads(latest.read_text())["sha256"], second["sha256"])

    def test_modes_share_path_and_wrong_mode_cannot_update_metadata(self):
        native = self.export()
        self.write(hybrid=True)
        with self.assertRaisesRegex(ValueError, "Native APK contains"):
            self.export()
        self.assertEqual(json.loads(Path(native["buildInfo"]).read_text())["sha256"], native["sha256"])

    def test_actual_identity_mismatch_and_unsafe_version_rejected(self):
        self.identity["versionCode"] = 2
        with self.assertRaisesRegex(ValueError, "identity differs"):
            self.export()
        self.identity["versionCode"] = 1
        self.identity["versionName"] = "../outside"
        metadata = json.loads(self.source.with_name("output-metadata.json").read_text())
        metadata["elements"][0]["versionName"] = "../outside"
        self.source.with_name("output-metadata.json").write_text(json.dumps(metadata))
        with self.assertRaisesRegex(ValueError, "Invalid version"):
            self.export()

    def test_corrupt_apk_cannot_update_metadata(self):
        report = self.export()
        Path(report["apk"]).write_bytes(b"corrupt")
        with self.assertRaises(zipfile.BadZipFile):
            self.export()
        self.assertEqual(Path(report["apk"]).read_bytes(), b"corrupt")
        self.assertEqual(json.loads(Path(report["buildInfo"]).read_text())["sha256"], report["sha256"])

    def test_concurrent_rebuild_cannot_publish_mixed_identity_and_digest(self):
        report = self.export()
        verify = MODULE.verify_android_mode
        def rebuild(apk):
            result = verify(apk)
            self.write(content="concurrent-build")
            return result
        with patch.object(MODULE, "verify_android_mode", side_effect=rebuild):
            with self.assertRaisesRegex(ValueError, "Source APK changed"):
                self.export()
        self.assertEqual(json.loads(Path(report["buildInfo"]).read_text())["sha256"], report["sha256"])

    def test_inplace_overwrite_without_reexport_rejects_stale_sidecars_without_deleting_apk(self):
        first = self.export()
        verified_first = MODULE.verify_exported_sidecars(self.source)
        self.assertEqual(verified_first["sha256"], first["sha256"])
        # 模拟普通 assembleDebug 原位写出 B 且未重跑导出器：旧旁车必须被读者拒绝，且不得删包或复制第二份包
        self.write(content="second-unexported")
        b_bytes = self.source.read_bytes()
        with self.assertRaisesRegex(ValueError, "安装包已更新，请重新核验"):
            MODULE.verify_exported_sidecars(self.source)
        self.assertEqual(self.source.read_bytes(), b_bytes)
        self.assertEqual(list(self.root.rglob("*.apk")), [self.source])

        # 模拟 .sha256 替换后、build-info.json 替换前中断：同样不得返回旧描述
        self.source.with_name(self.source.name + ".sha256").write_text(
            f"{MODULE.sha256(self.source)}  {self.source.name}\n", encoding="utf-8"
        )
        with self.assertRaisesRegex(ValueError, "安装包已更新，请重新核验"):
            MODULE.verify_exported_sidecars(self.source)

        # 重新核验 B 后两个旁车一致且读者放行
        second = self.export()
        verified_second = MODULE.verify_exported_sidecars(self.source)
        self.assertEqual(verified_second["sha256"], second["sha256"])
        self.assertEqual(verified_second["bytes"], self.source.stat().st_size)


if __name__ == "__main__":
    unittest.main()
