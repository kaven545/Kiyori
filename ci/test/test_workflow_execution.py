"""Contracts for the terminal input in a cold CI checkout. No network or Gradle."""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ci" / "script"))
import prepare_terminal as terminal  # noqa: E402


class TerminalPreparationTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        (self.root / ".gitmodules").touch()
        self.sha = "1" * 40
        self.pin = "2" * 40
        self.entry = f"160000 commit {self.pin}\tlibraries/terminal\n"
        self.settings = ("submodule.terminal.path\nlibraries/terminal\0"
                         "submodule.terminal.url\nhttps://github.com/Kiyori-CN/KiyoriTerminalCore.git\0")
        self.checked = [self.sha, self.entry, "", "", self.settings, ".git/modules/terminal"]
        self.prepared = [*self.checked, "", terminal.EXPECTED_TERMINAL_URL]

    def test_checkout_is_nonrecursive_and_verified_before_consumption(self):
        with patch.object(terminal, "git", side_effect=[
            *self.prepared, "", terminal.EXPECTED_TERMINAL_URL, self.pin, "",
        ]) as git:
            terminal.prepare(self.root, self.sha)
        self.assertEqual(git.call_args_list[len(self.prepared)].args, (
            self.root, "submodule", "update", "--init", "--checkout", "--depth", "1", "--", "libraries/terminal",
        ))
        self.assertEqual(git.call_args_list[-2].args, (self.root / "libraries/terminal", "rev-parse", "HEAD"))

    def test_rejects_untrusted_inputs_before_update(self):
        for responses in (
            [self.pin],
            [self.sha, ""],
            [self.sha, self.entry.replace("160000 commit", "100644 blob")],
            [self.sha, self.entry, "", "", self.settings.replace("libraries/terminal", "terminal")],
            [self.sha, self.entry, "", "", self.settings.replace("Kiyori-CN", "other")],
            [self.sha, self.entry, "", "", self.settings + self.settings],
            [*self.checked, "submodule.terminal.url", "other"],
            [*self.checked, "", "rewritten"],
            [*self.checked[:-1], "."],
        ):
            with self.subTest(responses=responses), patch.object(terminal, "git", side_effect=responses) as git:
                with self.assertRaises(RuntimeError):
                    terminal.prepare(self.root, self.sha)
                self.assertFalse(any(call.args[1] == "submodule" for call in git.call_args_list))

    def test_failed_update_wrong_object_and_dirty_checkout_stop_the_gate(self):
        for tail in (
            [subprocess.CalledProcessError(1, "git")],
            ["", "unexpected-origin"],
            ["", terminal.EXPECTED_TERMINAL_URL, self.sha],
            ["", terminal.EXPECTED_TERMINAL_URL, self.pin, " M TerminalManager.kt"],
        ):
            answers = [*self.prepared, *tail]
            with self.subTest(tail=tail), patch.object(terminal, "git", side_effect=answers):
                with self.assertRaises((RuntimeError, subprocess.CalledProcessError)):
                    terminal.prepare(self.root, self.sha)

    def test_both_workflows_prepare_in_the_original_tree_before_full_readiness(self):
        for name in ("pr-check.yml", "android-build.yml"):
            text = (ROOT / ".github/workflows" / name).read_text(encoding="utf-8")
            prepare = text.index('ci/script/prepare_terminal.py --candidate "$GITHUB_SHA"')
            readiness = text.index('ci/script/check_formal_readiness.py --repository "$GITHUB_WORKSPACE"')
            with self.subTest(workflow=name):
                self.assertLess(text.index("submodules: false"), prepare)
                self.assertLess(prepare, readiness)
                self.assertLess(readiness, text.index("ci/script/check_fresh_clone.py"))
                self.assertNotIn("git submodule update", text[:readiness])
                if name == "pr-check.yml":
                    self.assertLess(text.index('"$BASE_SHA" "$GITHUB_SHA" -- .gitmodules libraries/terminal'), prepare)
                    self.assertIn('check_stage terminal true "$TERMINAL_OUTCOME"', text)
                    self.assertIn('check_stage readiness true "$READINESS_OUTCOME"', text)
