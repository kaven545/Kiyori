"""Offline checks for real Android inputs, the PR plan and main push filters."""
from fnmatch import fnmatchcase
from pathlib import Path
import re
import shlex
import sys
import tomllib
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ci" / "script"))
import pr_check  # noqa: E402


def step(workflow: str, name: str) -> str:
    _, body = workflow.split(f"\n      - name: {name}\n")
    return body.split("\n      - name: ", 1)[0]


def main_paths(workflow: str) -> list[str]:
    # Only the current literal and directory patterns are supported. A negation
    # or a change of YAML shape needs review, not an approximate glob match.
    events = workflow.split("\non:\n", 1)[1].split("\n\n", 1)[0]
    _, paths = events.split("\n  push:\n    branches: [main]\n    paths:\n")
    result = []
    for line in paths.splitlines():
        entry = re.fullmatch(r"      - ([\w./-]+(?:/\*\*)?)", line)
        if not entry:
            raise ValueError(f"Review unsupported push filter: {line!r}")
        result.append(entry[1])
    return result


def extra_tasks(full: str, paths: list[str]) -> set[str]:
    # Read the three git-diff guarded task additions without executing shell
    # from the candidate. The samples use literal files and directory prefixes.
    additions = re.findall(
        r'if ! git diff --quiet "\$BASE_SHA" "\$CANDIDATE_SHA" -- (.*?); then\n(.*?)\n          fi',
        full.replace("\\\n", " "), re.DOTALL,
    )
    tasks = set()
    for condition, body in additions:
        patterns = shlex.split(condition)
        if any(path.startswith(p) if p.endswith("/") else fnmatchcase(path, p)
               for path in paths for p in patterns):
            (values,) = re.findall(r"(?m)^ +tasks\+=\((.+)\)$", body)
            tasks.update(shlex.split(values))
    return tasks


class RouteCoverageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.routes = tomllib.loads((ROOT / "config/ci/routes.toml").read_text(encoding="utf-8"))
        cls.pr = (ROOT / ".github/workflows/pr-check.yml").read_text(encoding="utf-8")
        cls.build = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
        cls.push = main_paths(cls.build)
        cls.full = step(cls.pr, "Run full Android checks")

    def on_main(self, path: str) -> bool:
        return any(path.startswith(p[:-2]) if p.endswith("/**") else path == p for p in self.push)

    def test_full_plan_and_push_reach_debug_build_and_audit(self):
        self.assertIn("\non:\n  pull_request:\n    branches: [main]\n", self.pr)
        plan = step(self.pr, "Plan candidate checks")
        self.assertIn("id: plan\n", plan)
        self.assertIn("ci/script/pr_check.py plan", plan)
        self.assertIn('--github-output "$GITHUB_OUTPUT"', plan)
        audit = step(self.pr, "Audit complete Debug APK")
        for body in (self.full, audit):
            self.assertIn("if: steps.plan.outputs.android_full == 'true'\n", body)
        (base,) = re.findall(r"(?m)^ +tasks=\((.+)\)$", self.full)
        self.assertTrue({":app:assembleDebug", ":app:testDebugUnitTest", ":app:lintDebug", ":buildSrc:test"}
                        .issubset(shlex.split(base)))
        self.assertIn('./gradlew "${tasks[@]}"', self.full)
        build = step(self.build, "Run Gradle build")
        self.assertIn("push) gradle_task=:app:assembleDebug ;;", build)
        self.assertRegex(build, r'(?m)^ +\./gradlew .+ "\$gradle_task" ')
        push_audit = step(self.build, "Audit and export complete Debug APK")
        self.assertIn("github.event_name == 'push'", push_audit)
        for body in (audit, push_audit):
            self.assertIn("tools/android/audit_android.py build/android/app/outputs/apk/debug/app-debug.apk", body)

    def test_launcher_sources_producers_and_variant_outputs(self):
        gradle = (ROOT / "apps/android/build.gradle.kts").read_text(encoding="utf-8")
        launchers = self.routes["launcher"]
        self.assertEqual(set(launchers), {"shell_identity_launcher", "mihomo_parent_launcher"})
        producers = re.findall(r'tasks\.register<BuildShellIdentityLauncherTask>\("(\w+)"\)', gradle)
        self.assertCountEqual(producers, [item["task"] for item in launchers.values()])
        for directory, item in launchers.items():
            root = f"tools/{directory}"
            source = f"{root}/native-lib.cpp"
            task = item["task"]
            with self.subTest(source=source):
                self.assertTrue((ROOT / source).is_file())
                body = gradle.split(f'BuildShellIdentityLauncherTask>("{task}") {{', 1)[1].split("\n    }", 1)[0]
                self.assertIn(f'sourceFile.set(rootProject.layout.projectDirectory.file("{source}"))',
                              re.sub(r"\s+", "", body))
                self.assertIn(f'outputRelativePath.set("{item["output"]}")', body)
                self.assertIn(f'{item["source_set"]}.addGeneratedSourceDirectory({task})', gradle)
                self.assertEqual(self.push.count(f"{root}/**"), 1)
                for path in (source, f"{root}/nested/helper.h"):
                    self.assertTrue(self.on_main(path))
                    self.assertEqual(pr_check.classify_paths([path]).output_values()["android_full"], "true")
                    self.assertEqual(extra_tasks(self.full, [path]), set())
                unknown = f"{root}_other/native-lib.cpp"
                self.assertFalse(self.on_main(unknown))
                self.assertFalse(pr_check.classify_paths([unknown]).android_full)

    def test_existing_inputs_and_registered_differences(self):
        seen = set()
        for group in ("full_and_push", "full_pending_push", "pending_both"):
            for path, expected in self.routes[group].items():
                with self.subTest(path=path):
                    self.assertNotIn(path, seen)
                    seen.add(path)
                    self.assertTrue((ROOT / path).is_file())
                    plan = pr_check.classify_paths([path])
                    self.assertFalse(plan.android_resources or plan.android_jvm)
                    if group != "pending_both" or self.on_main(path):
                        self.assertTrue(plan.android_full, "Main coverage must include a PR check")
                    if plan.android_full:
                        self.assertEqual(extra_tasks(self.full, [path]), set(expected))
                    if group == "full_and_push":
                        self.assertTrue(self.on_main(path))
        self.assertGreaterEqual(len(seen), 9)  # Eight controls plus a shared build input.

    def test_deletions_renames_and_mixed_scopes_preserve_full(self):
        web = "apps/web-chat/old.ts"
        for directory in self.routes["launcher"]:
            source = f"tools/{directory}/native-lib.cpp"
            for paths in ([source], [source, web], [web, source]):
                data = b"".join(path.encode() + b"\0" for path in paths)
                with self.subTest(paths=paths), patch.object(pr_check, "run_git", return_value=data) as git:
                    changed = pr_check.changed_paths("base", "candidate")
                    git.assert_called_once_with("diff", "--name-only", "--no-renames", "--diff-filter=ACMRDT",
                                                "-z", "base", "candidate", text=False)
                    self.assertEqual(changed, paths)
                    self.assertTrue(any(self.on_main(path) for path in changed))
                    plan = pr_check.classify_paths(changed)
                    self.assertTrue(plan.android_full)
                    self.assertEqual(plan.web, web in paths)
            mixed = [source, "apps/android/src/main/res/values-ro/strings.xml",
                     "apps/android/src/main/java/Example.kt", "build.gradle.kts"]
            plan = pr_check.classify_paths(mixed)
            self.assertTrue(plan.localization and plan.android_full)
            self.assertFalse(plan.android_resources or plan.android_jvm)
            self.assertEqual(extra_tasks(self.full, mixed), {":reader:testDebugUnitTest"})
