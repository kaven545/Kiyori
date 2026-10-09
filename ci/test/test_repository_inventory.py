"""Inventory must account for files accurately without traversing linked trees."""
from __future__ import annotations

import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[2] / "tools/environment/repository_inventory.py"
SPEC = importlib.util.spec_from_file_location("repository_inventory", SCRIPT)
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class RepositoryInventoryTest(unittest.TestCase):
    def test_initialized_submodule_sources_are_tracked(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "libraries/terminal/src").mkdir(parents=True)
            (root / "libraries/terminal/src/Entry.kt").write_bytes(b"source")
            with patch.object(MODULE.subprocess, "check_output",
                              return_value=b"libraries/terminal/src/Entry.kt\0") as git:
                report = MODULE.inventory(root)
            self.assertIn("--recurse-submodules", git.call_args.args[0])
            self.assertEqual(report["directories"]["libraries/terminal"]["trackedBytes"], 6)

    def test_directory_totals_empty_folders_and_tracked_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "src/empty").mkdir(parents=True)
            (root / "src/input.txt").write_bytes(b"input")
            (root / "src/output.bin").write_bytes(b"output")
            (root / ".git/objects").mkdir(parents=True)
            (root / ".git/objects/ignored").write_bytes(b"git-data")
            with patch.object(MODULE.subprocess, "check_output", return_value=b"src/input.txt\0"):
                report = MODULE.inventory(root)
            self.assertEqual(report["directories"]["."],
                             {"bytes": 11, "files": 2, "trackedBytes": 5, "trackedFiles": 1})
            self.assertEqual(report["directories"]["src"]["bytes"], 11)
            self.assertEqual(report["directories"]["src/empty"]["files"], 0)
            self.assertNotIn(".git", report["directories"])
            self.assertEqual(report["errors"], [])

    def test_linked_directory_is_reported_without_counting_external_data(self):
        with tempfile.TemporaryDirectory() as directory, tempfile.TemporaryDirectory() as external:
            root = Path(directory)
            (Path(external) / "private.bin").write_bytes(b"external-data")
            link = root / "linked"
            try:
                link.symlink_to(external, target_is_directory=True)
            except OSError as error:
                self.skipTest(f"Symlink creation unavailable: {error}")
            with patch.object(MODULE.subprocess, "check_output", return_value=b""):
                report = MODULE.inventory(root)
            self.assertEqual(report["directories"]["."]["bytes"], 0)
            self.assertEqual(report["links"], ["linked"])

    def test_unreadable_tree_is_reported(self):
        with tempfile.TemporaryDirectory() as directory:
            def walk(*args, **kwargs):
                kwargs["onerror"](PermissionError("test unreadable directory"))
                return iter(())
            with patch.object(MODULE.subprocess, "check_output", return_value=b""), \
                 patch.object(MODULE.os, "walk", side_effect=walk):
                report = MODULE.inventory(Path(directory))
            self.assertEqual(report["errors"], ["test unreadable directory"])


if __name__ == "__main__":
    unittest.main()
