import sys
import tempfile
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "script"))
from check_builtin_accessibility import check_builtin_accessibility, SERVICE_SOURCE, CONFIG, RETIRED


class BuiltinAccessibilityTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        repository = Path(__file__).resolve().parents[2]
        for relative in (SERVICE_SOURCE, CONFIG, "apps/android/src/main/AndroidManifest.xml"):
            target = self.root / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes((repository / relative).read_bytes())

    def errors(self):
        errors = []
        check_builtin_accessibility(self.root, errors)
        return errors

    def test_current_service_is_system_protected_and_has_declared_capabilities(self):
        self.assertEqual([], self.errors())

    def test_permission_downgrade_is_rejected(self):
        manifest = self.root / "apps/android/src/main/AndroidManifest.xml"
        manifest.write_text(manifest.read_text(encoding="utf-8").replace(
            'android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"', ''), encoding="utf-8")
        self.assertTrue(any("system bind permission" in error for error in self.errors()))

    def test_general_agent_cannot_claim_accessibility_tool_status(self):
        config = self.root / CONFIG
        config.write_text(config.read_text(encoding="utf-8").replace(
            'android:isAccessibilityTool="false"', 'android:isAccessibilityTool="true"'), encoding="utf-8")
        self.assertTrue(any("disability-tool" in error for error in self.errors()))

    def test_each_retired_companion_input_is_rejected(self):
        for relative in RETIRED:
            with self.subTest(relative=relative):
                path = self.root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("old", encoding="utf-8")
                self.assertTrue(any(relative in error for error in self.errors()))
                path.unlink()


if __name__ == "__main__":
    unittest.main()
