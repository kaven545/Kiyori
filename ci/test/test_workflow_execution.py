"""Contracts for the terminal input in a cold CI checkout. No network or Gradle."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ci" / "script"))
import prepare_terminal as terminal  # noqa: E402


class ColdCheckoutTest(unittest.TestCase):
    """Exercise Git's real index, config serialization and submodule layout offline."""

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        # Restoring all of os.environ on Windows may drop empty Git config values.
        for key, value in {
            "GIT_ALLOW_PROTOCOL": "file", "GIT_CONFIG_NOSYSTEM": "1",
            "GIT_CONFIG_GLOBAL": str(self.root / "no-global"), "GIT_TERMINAL_PROMPT": "0",
        }.items():
            if key in os.environ:
                self.addCleanup(os.environ.__setitem__, key, os.environ[key])
            else:
                self.addCleanup(os.environ.pop, key, None)
            os.environ[key] = value
        self.source = self.root / "source"
        self.candidate = self.root / "candidate"
        for repo in (self.source, self.candidate):
            repo.mkdir()
            terminal.git(repo, "init", "-q")
            terminal.git(repo, "config", "user.name", "Fixture")
            terminal.git(repo, "config", "user.email", "fixture@example.invalid")
        url = self.source.as_uri()
        expected = patch.object(terminal, "EXPECTED_TERMINAL_URL", url)
        expected.start()
        self.addCleanup(expected.stop)
        (self.source / "fixture").write_text("pin", encoding="utf-8")
        terminal.git(self.source, "add", "fixture")
        terminal.git(self.source, "commit", "-qm", "pin")
        self.pin = terminal.git(self.source, "rev-parse", "HEAD").strip()
        # The default branch has moved. A shallow checkout must still fetch the older pin.
        terminal.git(self.source, "commit", "--allow-empty", "-qm", "later")
        terminal.git(self.candidate, "config", "-f", ".gitmodules", "submodule.terminal.path", terminal.TERMINAL)
        terminal.git(self.candidate, "config", "-f", ".gitmodules", "submodule.terminal.url", url)
        terminal.git(self.candidate, "add", ".gitmodules")
        terminal.git(self.candidate, "update-index", "--add", "--cacheinfo", "160000", self.pin, terminal.TERMINAL)
        terminal.git(self.candidate, "commit", "-qm", "candidate")
        (self.candidate / terminal.TERMINAL).mkdir(parents=True)
        self.sha = terminal.git(self.candidate, "rev-parse", "HEAD").strip()

    def test_empty_checkout_materializes_only_the_pin(self):
        terminal.prepare(self.candidate, self.sha)
        checkout = self.candidate / terminal.TERMINAL
        self.assertEqual((checkout / "fixture").read_text(encoding="utf-8"), "pin")
        self.assertEqual(terminal.git(checkout, "rev-parse", "HEAD").strip(), self.pin)
        self.assertEqual(terminal.git(self.candidate, "status", "--porcelain"), "")

    def test_config_drift_is_rejected_before_checkout(self):
        terminal.git(self.candidate, "config", "submodule.terminal.url", self.root.as_uri())
        with self.assertRaisesRegex(RuntimeError, "unexpected configured terminal URL"):
            terminal.prepare(self.candidate, self.sha)
        self.assertFalse((self.candidate / terminal.TERMINAL / ".git").exists())

    def test_missing_source_cannot_pass_the_gate(self):
        self.source.rename(self.root / "unavailable")
        with self.assertRaises(subprocess.CalledProcessError):
            terminal.prepare(self.candidate, self.sha)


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
