"""Print local regression commands for changed paths, without executing tests."""
from __future__ import annotations

import argparse
from collections import defaultdict
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
MODULES = {
    "app": ("apps/android", "apps/android"),
    "reader": ("libraries/reader", "libraries/reader/app"),
    "webtoapp": ("libraries/webtoapp", "libraries/webtoapp"),
}
CI_TESTS = {
    "tools/android/check_android_mode.py": "test_android_build_mode",
    "tools/android/audit_android.py": "test_android_audit",
    "tools/android/export_android.py": "test_android_export",
    "ci/script/prepare_android_dependencies.py": "test_android_dependencies",
    "ci/script/prepare_mpv_player_dependency.py": "test_android_dependencies",
    "ci/script/check_documentation.py": "test_documentation",
}
# Integration suites whose names describe the scenario instead of the source file.
RELATED = {
    "com/kiyori/feature/knowledge/screens/dialogs/MemoryLibrarySettingsSheet.kt": {"MemorySettingsInteractionTest"},
    "com/kiyori/feature/settings/screens/appearance/KiyoriLiquidGlassSettingsPage.kt": {"KiyoriDshControlsTest"},
    "com/kiyori/ui/components/KiyoriMediaHubChrome.kt": {"AnimeScreenTest", "BiliAnimeAndQuestionBankRefactorTest"},
    "io/legado/app/ui/theme/AppTheme.kt": {"ReaderPresentationTest"},
    "io/legado/app/ui/config/ConfigNavScreen.kt": {"ReaderPresentationTest"},
    "io/legado/app/embedded/ReaderDesign.kt": {"ReaderPresentationTest", "ReaderMistTokensTest"},
}
PACKAGE = re.compile(r"^\s*package\s+([A-Za-z_][\w.]*)", re.MULTILINE)
CLASS = re.compile(r"^(?:(?:public|internal|open|final)\s+)*class\s+([A-Za-z_]\w*)", re.MULTILINE)
TEST = re.compile(r"@(?:org\.junit\.)?Test\b")


def git_paths(root: Path, base: str) -> list[str]:
    # Treat renames as deletion + addition so moves between modules cover both owners.
    def names(*args: str) -> list[str]:
        raw = subprocess.check_output(["git", *args], cwd=root)
        return [p for p in raw.decode("utf-8", "surrogateescape").split("\0") if p]

    return names("diff", "--name-only", "-z", "--no-renames", "--end-of-options", base, "--") + names(
        "ls-files", "-z", "--others", "--exclude-standard"
    )


def test_classes(source: Path) -> list[str]:
    if not source.is_file():
        return []
    text = source.read_text(encoding="utf-8")
    package = PACKAGE.search(text)
    classes = list(CLASS.finditer(text))
    if not package or not classes:
        return []
    # Runner and probe classes can precede or follow the suite in the same file.
    return [
        f"{package[1]}.{match[1]}"
        for i, match in enumerate(classes)
        if TEST.search(text, match.end(), classes[i + 1].start() if i + 1 < len(classes) else len(text))
    ]


def android_tests(module: Path, path: Path, sources: dict[Path, list[Path]]) -> set[str]:
    if path.suffix not in {".kt", ".java"}:
        return set()
    roots = [module / "src" / kind for kind in ("test", "testComic")]
    if any(path.is_relative_to(directory) for directory in roots):
        return set(test_classes(path))
    if not any(path.is_relative_to(module / "src" / kind) for kind in ("main", "comic", "compatibility", "debug")):
        return set()
    # Index filenames once per changed module. Only read matching source files.
    if module not in sources:
        sources[module] = [
            candidate for directory in roots for candidate in directory.rglob("*Test.*")
            if candidate.suffix in {".kt", ".java"}
        ]
    # Include domain-specific variants, e.g. MultiServiceManagerConfigRefreshTest.
    relative = path.relative_to(module / "src")
    related = RELATED.get("/".join(relative.parts[2:]), set())
    return {
        name
        for candidate in sources[module]
        if candidate.stem.startswith(path.stem) or candidate.stem in related
        for name in test_classes(candidate)
    }


def select(root: Path, paths: list[str]) -> list[str]:
    sources: dict[Path, list[Path]] = {}
    filters: dict[str, set[str]] = defaultdict(set)
    full = set()
    python = set()
    discover = False
    for value in paths:
        path = Path(value.replace("\\", "/"))
        if path.is_absolute():
            path = path.relative_to(root)
        if ".." in path.parts:
            raise ValueError(f"Expected repository path: {value}")
        key = path.as_posix()
        if key in {"build.gradle.kts", "gradle.properties", "settings.gradle.kts", "toolchains.json",
                   "gradlew", "gradlew.bat"} or key.startswith(
            ("gradle/", "buildSrc/")
        ):
            full.update(MODULES)
            discover = True
        elif key.startswith(("ci/", "tools/", ".github/")) or path.suffix == ".md":
            target = CI_TESTS.get(key, "test_" + path.stem.removeprefix("check_"))
            if path.parent == Path("ci/test") and path.stem.startswith("test_"):
                target = path.stem
            elif path.suffix == ".md":
                target = "test_documentation"
            if re.fullmatch(r"test_\w+", target) and (root / "ci/test" / f"{target}.py").is_file():
                python.add("ci.test." + target)
            else:
                discover = True
        else:
            for module, (owner, folder) in MODULES.items():
                if path.is_relative_to(owner):
                    if module not in full:
                        tests = android_tests(root / folder, root / path, sources)
                        if tests:
                            filters[module].update(tests)
                        else:
                            full.add(module)
                    break
            else:
                # Other Android libraries, native sources and unknown inputs reach the host.
                full.add("app")

    commands = []
    for module in MODULES:
        if module in full or module in filters:
            command = f"./gradlew :{module}:testDebugUnitTest"
            if module not in full:
                command += "".join(f" --tests {name}" for name in sorted(filters[module]))
            commands.append(command + " --no-daemon --console=plain")
    if discover:
        commands.append("python -B -m unittest discover -s ci/test")
    elif python:
        commands.append("python -B -m unittest " + " ".join(sorted(python)))
    return commands


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", help="Compare worktree to this revision (default HEAD), including untracked files")
    parser.add_argument("paths", nargs="*", help="Explicit repository paths instead of git diff")
    args = parser.parse_args()
    if args.paths and args.base:
        parser.error("use either paths or --base")
    try:
        commands = select(ROOT, args.paths or git_paths(ROOT, args.base or "HEAD"))
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        parser.error(str(exc))
    if not commands:
        print("No changed paths.", file=sys.stderr)
    for command in commands:
        print(command)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
