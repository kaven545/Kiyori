"""Exercise the actual packaging script with a bounded, fake Gradle boundary."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest


@unittest.skipUnless(os.name == "nt", "Shower packaging entrypoint is a Windows batch script")
class ShowerBuildServerTest(unittest.TestCase):
    def run_script(self, exit_code: int, apk: bytes | None) -> tuple[int, bytes]:
        source = Path(__file__).resolve().parents[2] / "tools/shower/build_server.bat"
        with tempfile.TemporaryDirectory(prefix="kiyori-shower-build-") as directory:
            root = Path(directory)
            script = root / "tools/shower/build_server.bat"
            script.parent.mkdir(parents=True)
            script.write_bytes(source.read_bytes())
            (root / "gradlew.bat").write_text(f"@echo off\nexit /b {exit_code}\n", encoding="ascii")
            release = script.parent / "app/build/outputs/apk/release"
            release.mkdir(parents=True)
            if apk is not None:
                (release / "app-release-unsigned.apk").write_bytes(apk)
            asset = root / "libraries/shower/src/main/assets/shower-server.jar"
            asset.parent.mkdir(parents=True)
            asset.write_bytes(b"keep-reviewed-runtime")
            result = subprocess.run(["cmd.exe", "/d", "/c", str(script)], cwd=root,
                                    capture_output=True, timeout=15)
            return result.returncode, asset.read_bytes()

    def test_negative_build_exit_does_not_copy_stale_apk(self):
        code, asset = self.run_script(-1, b"stale-apk")
        self.assertNotEqual(0, code)
        self.assertEqual(b"keep-reviewed-runtime", asset)

    def test_success_copies_into_current_library_layout(self):
        code, asset = self.run_script(0, b"fresh-apk")
        self.assertEqual(0, code)
        self.assertEqual(b"fresh-apk", asset)

    def test_missing_output_is_failure_and_preserves_asset(self):
        code, asset = self.run_script(0, None)
        self.assertNotEqual(0, code)
        self.assertEqual(b"keep-reviewed-runtime", asset)
