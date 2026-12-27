"""Materialize only the reviewed terminal gitlink in the original CI checkout."""
from __future__ import annotations

import argparse
from pathlib import Path
import re

from check_formal_readiness import EXPECTED_TERMINAL_URL, git


TERMINAL = "libraries/terminal"


def prepare(root: Path, candidate: str) -> None:
    if not re.fullmatch(r"[0-9a-f]{40}", candidate) or git(root, "rev-parse", "HEAD").strip() != candidate:
        raise RuntimeError("checkout does not match the event candidate")
    entry = git(root, "ls-tree", candidate, "--", TERMINAL)
    link = re.fullmatch(r"160000 commit ([0-9a-f]{40})\tlibraries/terminal\n", entry)
    if not link:
        raise RuntimeError("missing candidate terminal gitlink")
    # The checked-in declaration and index must still describe the inspected tree.
    git(root, "diff", "--cached", "--exit-code", "--quiet", "--ignore-submodules=none", candidate,
        "--", ".gitmodules", TERMINAL)
    git(root, "diff", "--exit-code", "--quiet", "--ignore-submodules=none", candidate, "--",
        ".gitmodules", TERMINAL)
    declaration = root / ".gitmodules"
    if declaration.is_symlink() or not declaration.is_file():
        raise RuntimeError("missing regular .gitmodules")
    settings = git(root, "config", "--no-includes", "--file", ".gitmodules", "--null", "--list")
    expected = [f"submodule.terminal.path\n{TERMINAL}", f"submodule.terminal.url\n{EXPECTED_TERMINAL_URL}"]
    if sorted(settings.split("\0")) != sorted([*expected, ""]):
        raise RuntimeError("unexpected terminal declaration")
    # A fresh runner must not reuse another checkout or follow nested submodules here.
    terminal = root / TERMINAL
    if terminal.parent.is_symlink() or terminal.is_symlink() or (terminal.exists() and any(terminal.iterdir())):
        raise RuntimeError("expected an empty terminal checkout")
    gitdir = root / git(root, "rev-parse", "--git-path", "modules/terminal").strip()
    if gitdir.exists() or gitdir.is_symlink():
        raise RuntimeError("unexpected cached terminal repository")
    if "submodule.terminal.url" in git(root, "config", "--name-only", "--list").splitlines():
        urls = git(root, "config", "--get-all", "submodule.terminal.url").splitlines()
        if urls != [EXPECTED_TERMINAL_URL]:
            raise RuntimeError("unexpected configured terminal URL")
    # --get-url expands insteadOf locally, without contacting the remote.
    if git(root, "ls-remote", "--get-url", EXPECTED_TERMINAL_URL).splitlines() != [EXPECTED_TERMINAL_URL]:
        raise RuntimeError("unexpected terminal URL rewrite")
    git(root, "submodule", "update", "--init", "--checkout", "--depth", "1", "--", TERMINAL)
    if git(terminal, "remote", "get-url", "origin").strip() != EXPECTED_TERMINAL_URL:
        raise RuntimeError("unexpected terminal origin")
    if git(terminal, "rev-parse", "HEAD").strip() != link[1] or git(terminal, "status", "--porcelain"):
        raise RuntimeError("terminal checkout does not match the candidate gitlink")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", required=True)
    prepare(Path.cwd(), parser.parse_args().candidate)
