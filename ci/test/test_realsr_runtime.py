"""真实 ZIP 字节夹具验证超分打包边界，不联网或执行原生程序。"""
from pathlib import Path
import hashlib
import importlib.util
import sys
import tempfile
import unittest
import zipfile
import gzip

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ci/test"))
from test_android_audit import elf

spec = importlib.util.spec_from_file_location("kiyori_realsr_apk_audit", ROOT / "tools/realsr_runtime/audit_apk.py")
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)


class RealSrRuntimeAuditTest(unittest.TestCase):
    def package(self, path, extra=None, omit=None, corrupt=None):
        payload = elf()
        with zipfile.ZipFile(path, "w") as archive:
            for name in audit.PROGRAMS:
                archive.writestr(name, payload)
            rows = []
            for name in sorted(audit.DEPENDENCIES):
                target = "assets/image_processing/runtime/" + name
                if target != omit:
                    archive.writestr(target + ".gzip", gzip.compress(payload if name != corrupt else payload + b"changed", mtime=0))
                rows.append(hashlib.sha256(payload).hexdigest() + " " + name)
            archive.writestr("assets/image_processing/runtime/SHA256SUMS", "\n".join(rows))
            archive.writestr("assets/image_processing/models.json", (ROOT / "apps/android/src/main/assets/image_processing/models.json").read_bytes())
            for index in range(8):
                archive.writestr(f"assets/image_processing/licenses/notice{index}.txt", "notice")
            if extra:
                archive.writestr(extra, "unexpected")

    def test_isolated_closure_model_metadata_and_weight_exclusion(self):
        with tempfile.TemporaryDirectory() as folder:
            package = Path(folder) / "fixture.apk"
            self.package(package)
            result = audit.inspect(package)
            self.assertEqual(result["modelPresets"], 30)
            self.assertEqual(result["isolatedElfCount"], 13)
            self.assertFalse(result["modelWeightsBundled"])
            self.assertFalse(result["deviceVerified"])
            for suffix in ("bin", "mnn", "param", "apk", "part"):
                self.package(package, extra="assets/image_processing/model." + suffix)
                with self.assertRaises(ValueError):
                    audit.inspect(package)
            self.package(package, extra="assets/image_processing/runtime/libunreviewed.so.gz")
            with self.assertRaises(ValueError):
                audit.inspect(package)
            self.package(package, extra="assets/image_processing/runtime/libMNN.so")
            with self.assertRaises(ValueError):
                audit.inspect(package)

    def test_missing_or_modified_dependency_is_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            package = Path(folder) / "fixture.apk"
            self.package(package, omit="assets/image_processing/runtime/libncnn.so")
            with self.assertRaisesRegex(ValueError, "Unexpected private runtime asset"):
                audit.inspect(package)
            self.package(package, corrupt="libMNN.so")
            with self.assertRaises(ValueError):
                audit.inspect(package)


if __name__ == "__main__":
    unittest.main()
