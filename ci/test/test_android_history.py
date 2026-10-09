"""Exercise the Windows cleanup against disposable history and protected baselines."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[2] / "tools/cross_platform/prune_android_history.ps1"


@unittest.skipUnless(os.name == "nt" and shutil.which("pwsh"), "Windows PowerShell cleanup entry")
class AndroidHistoryTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name).resolve()
        self.history = self.root / "work/cross_platform"
        self.history.mkdir(parents=True)
        self.manifest = self.root / "plan.json"
        self.entries = []
        for name, action in (("baseline.apk", "keep"), ("obsolete.apk", "delete")):
            path = self.history / name
            path.write_bytes(name.encode())
            self.entries.append({"path": f"work/cross_platform/{name}", "bytes": path.stat().st_size,
                                 "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
                                 "action": action, "reason": "test reviewed baseline or generated intermediate"})

    def run_plan(self, apply=False):
        self.manifest.write_text(json.dumps({"schemaVersion": 1, "repository": str(self.root),
                                             "entries": self.entries}), encoding="utf-8")
        return subprocess.run([shutil.which("pwsh"), "-NoProfile", "-File", str(SCRIPT),
                               "-Repository", str(self.root), "-Manifest", str(self.manifest),
                               *(["-Apply"] if apply else [])], capture_output=True, text=True, encoding="utf-8")

    def test_dry_run_retains_all_and_apply_is_repeatable(self):
        self.assertEqual(self.run_plan().returncode, 0)
        self.assertTrue((self.history / "obsolete.apk").exists())
        applied = self.run_plan(True)
        self.assertEqual(applied.returncode, 0, applied.stderr)
        self.assertEqual(json.loads(applied.stdout)["RemovedCount"], 1)
        self.assertTrue((self.history / "baseline.apk").exists())
        repeated = self.run_plan(True)
        self.assertEqual(repeated.returncode, 0, repeated.stderr)
        self.assertEqual(json.loads(repeated.stdout)["RemovedBytes"], 0)

    def test_changed_or_missing_protected_baseline_prevents_any_delete(self):
        for change in ("corrupt", "missing"):
            (self.history / "baseline.apk").write_bytes(b"changed")
            if change == "missing":
                (self.history / "baseline.apk").unlink()
            result = self.run_plan(True)
            self.assertNotEqual(result.returncode, 0)
            self.assertTrue((self.history / "obsolete.apk").exists())

    def test_outside_path_and_duplicate_entries_are_rejected(self):
        for path in ("../../outside.apk", "build/artifacts/android/other.apk", "work/cross_platform/sub/other.apk"):
            original = self.entries[1]["path"]
            self.entries[1]["path"] = path
            self.assertNotEqual(self.run_plan(True).returncode, 0)
            self.assertTrue((self.history / "obsolete.apk").exists())
            self.entries[1]["path"] = original
        self.entries.append(self.entries[0])
        self.assertNotEqual(self.run_plan(True).returncode, 0)


if __name__ == "__main__":
    unittest.main()
