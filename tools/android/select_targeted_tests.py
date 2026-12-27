"""Print local regression commands for changed paths, without executing tests."""
from __future__ import annotations

import argparse
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
MODULES = {
    "app": ("apps/android", "apps/android"),
    "reader": ("libraries/reader", "libraries/reader/app"),
    "webtoapp": ("libraries/webtoapp", "libraries/webtoapp"),
    "codex-runtime": ("apps/codex-runtime", "apps/codex-runtime"),
    "antigravity-runtime": ("apps/antigravity-runtime", "apps/antigravity-runtime"),
    "nightmare": ("libraries/nightmare", "libraries/nightmare"),
}
# These suites live outside ci/test. Never interpolate an arbitrary path in a command.
TOOL_SUITES = {
    "tools/anima", "tools/example_packages", "tools/local_image_generation/native",
    "tools/local_image_generation/qnn", "tools/nightmare_mobile", "tools/webtoapp",
}
SHARED_RUNTIME = ("app", "codex-runtime", "antigravity-runtime")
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
}
# Keep the normal prefix matches as well. Missing or renamed consumers must not
# silently narrow a selection just because a different suite still matches.
CONSUMERS = {
    "apps/android/src/main/java/com/kiyori/feature/toolbox/ToolboxCatalog.kt": {
        "app": {
            "com.kiyori.feature.toolbox.ToolboxCatalogTest",
            "com.kiyori.feature.toolbox.AiDrawerShortcutsTest",
            "com.kiyori.feature.toolbox.ToolboxImageMigrationTest",
            "com.kiyori.feature.toolbox.ToolboxInitialLayoutTest",
            "com.kiyori.feature.anime.AnimeScreenTest",
            "com.kiyori.runtime.extensions.plugins.MemoryLibraryPluginTest",
        },
    },
    "libraries/reader/app/src/main/java/io/legado/app/embedded/ReaderDesign.kt": {
        "reader": {
            "io.legado.app.ui.theme.ReaderPresentationTest",
            "io.legado.app.embedded.ReaderMistTokensTest",
        },
        "app": {"com.kiyori.design.theme.KiyoriThemePackSafetyAndConsumersTest"},
    },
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


def test_sources(module: Path, sources: dict[Path, list[Path]]) -> list[Path]:
    if module not in sources:
        sources[module] = [
            candidate for kind in ("test", "testComic")
            for candidate in (module / "src" / kind).rglob("*Test.*")
            if candidate.suffix in {".kt", ".java"}
        ]
    return sources[module]


def android_tests(module: Path, path: Path, sources: dict[Path, list[Path]]) -> set[str]:
    if path.suffix not in {".kt", ".java"}:
        return set()
    roots = [module / "src" / kind for kind in ("test", "testComic")]
    if any(path.is_relative_to(directory) for directory in roots):
        return set(test_classes(path))
    if not any(path.is_relative_to(module / "src" / kind) for kind in ("main", "comic", "compatibility", "debug")):
        return set()
    # Include domain-specific variants, e.g. MultiServiceManagerConfigRefreshTest.
    relative = path.relative_to(module / "src")
    related = RELATED.get("/".join(relative.parts[2:]), set())
    tests = {
        name
        for candidate in test_sources(module, sources)
        if candidate.stem.startswith(path.stem) or candidate.stem in related
        for name in test_classes(candidate)
    }
    missing = related - {name.rsplit(".", 1)[-1] for name in tests}
    if missing:
        print(f"Missing suites {sorted(missing)}; selecting all tests in {module.name}", file=sys.stderr)
        return set()
    return tests


@dataclass(frozen=True)
class Target:
    module: str
    class_name: str | None
    reason: str


def targets_for(path: Path, *, root: Path = ROOT, sources: dict[Path, list[Path]] | None = None) -> set[Target]:
    """Return JVM targets for one repository-relative input. None means the whole module."""
    if sources is None:
        sources = {}
    if path.is_relative_to("libraries/agent-runtime-contract"):
        return {Target(module, None, "shared runtime contract") for module in SHARED_RUNTIME}
    key = path.as_posix()
    targets: set[Target] = set()
    consumers = CONSUMERS.get(key, {})
    for module, (owner, folder) in sorted(MODULES.items(), key=lambda item: -len(item[1][0])):
        if not path.is_relative_to(owner):
            continue
        matches = android_tests(root / folder, root / path, sources)
        if module in {"codex-runtime", "antigravity-runtime", "nightmare"}:
            targets.add(Target("app", None, "host consumer"))
        targets.update(Target(module, name, "source or suite match") for name in matches)
        if not matches and module not in consumers:
            targets.add(Target(module, None, "no reliable suite match"))
        break
    for module, required in consumers.items():
        stems = {name.rsplit(".", 1)[-1] for name in required}
        found = {
            name for candidate in test_sources(root / MODULES[module][1], sources)
            if candidate.stem in stems for name in test_classes(candidate)
        }
        missing = required - found
        if missing:
            print(f"Missing suites {sorted(missing)}; selecting all tests in {module}", file=sys.stderr)
            targets.add(Target(module, None, "missing consumer: " + ", ".join(sorted(missing))))
        else:
            targets.update(Target(module, name, "registered consumer") for name in required)
    return targets or {Target("app", None, "unknown input")}


def select(root: Path, paths: list[str]) -> list[str]:
    sources: dict[Path, list[Path]] = {}
    filters: dict[str, set[str]] = defaultdict(set)
    full = set()
    python = set()
    tool_suites: dict[str, set[str]] = defaultdict(set)
    full_tools = set()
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
            directory = path.parent.as_posix()
            if directory in TOOL_SUITES and path.match("test_*.py"):
                if (root / path).is_file() and re.fullmatch(r"test_[A-Za-z0-9_]+\.py", path.name):
                    tool_suites[directory].add(path.name)
                else:
                    full_tools.add(directory)
                    print(f"Missing or unsupported test filename; discovering {directory}", file=sys.stderr)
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
            for target in targets_for(path, root=root, sources=sources):
                if target.class_name is not None:
                    filters[target.module].add(target.class_name)
                else:
                    full.add(target.module)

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
    for directory in sorted(full_tools | tool_suites.keys()):
        command = f"python -B -m unittest discover -s {directory}"
        if directory in full_tools:
            commands.append(command)
        else:
            commands.extend(f"{command} -p {name}" for name in sorted(tool_suites[directory]))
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
