"""Offline routing contracts for the Android development CLI."""
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from tools.android import select_targeted_tests as router


class TargetedTestsTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.app = self.fixture("apps/android/src/test/java/ServiceRefreshTest.kt")
        self.reader = self.fixture("libraries/reader/app/src/testComic/java/PageTest.kt")
        self.web = self.fixture("libraries/webtoapp/src/test/java/ExportTest.java")

    def fixture(self, relative, body=None):
        path = self.root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        if body is None:
            body = f"package fixture.name;\npublic class {path.stem} {{ @Test void smoke() {{}} }}"
        path.write_text(body, encoding="utf-8")
        return relative

    def select(self, *paths):
        return router.select(self.root, list(paths))

    def test_production_variants_and_direct_paths_are_sorted_and_deduplicated(self):
        self.fixture("apps/android/src/test/java/ServiceTest.kt")
        self.assertEqual(self.select(
            self.web, self.reader.replace("/", "\\"), str(self.root / self.app),
            "apps/android/src/compatibility/java/Service.kt", "libraries/reader/app/src/comic/java/Page.kt",
        ), [
            "./gradlew :app:testDebugUnitTest --tests fixture.name.ServiceRefreshTest"
            " --tests fixture.name.ServiceTest --no-daemon --console=plain",
            "./gradlew :reader:testDebugUnitTest --tests fixture.name.PageTest --no-daemon --console=plain",
            "./gradlew :webtoapp:testDebugUnitTest --tests fixture.name.ExportTest --no-daemon --console=plain",
        ])

    def test_uses_declared_names_including_multiple_suites(self):
        test = self.fixture("apps/android/src/test/java/Other.kt",
                            "package a.b\nclass OneTest { @Test fun x() {} }\ninternal class TwoTest { @Test fun y() {} }")
        self.assertIn("--tests a.b.OneTest --tests a.b.TwoTest", self.select(test)[0])

    def test_helpers_and_custom_runners_do_not_become_test_filters(self):
        path = self.fixture("apps/android/src/test/java/OtherTest.kt",
                            "package a.b\ninternal class Probe { @TestOnly fun x() {} }\n"
                            "class OtherTest { @org.junit.Test fun y() {} }\nclass OtherTestRunner")
        self.assertEqual(self.select(path), [
            "./gradlew :app:testDebugUnitTest --tests a.b.OtherTest --no-daemon --console=plain"
        ])

    def test_scenario_without_name_match_and_missing_target(self):
        source = "libraries/reader/app/src/main/java/io/legado/app/ui/config/ConfigNavScreen.kt"
        self.assertNotIn("--tests", self.select(source)[0])
        self.fixture("libraries/reader/app/src/test/java/ReaderPresentationTest.kt")
        self.assertIn("--tests fixture.name.ReaderPresentationTest", self.select(source)[0])

    def test_full_module_subsumes_filters_in_either_order(self):
        helper = self.fixture("apps/android/src/test/java/Helper.kt", "package a\nclass Helper")
        for path in [helper, "apps/android/src/test/java/RemovedTest.kt", "apps/android/src/main/res/a.xml",
                     "apps/android/src/main/java/Missing.kt", "apps/android/build.gradle.kts", "other/input"]:
            with self.subTest(path=path):
                expected = ["./gradlew :app:testDebugUnitTest --no-daemon --console=plain"]
                self.assertEqual(self.select(self.app, path), expected)
                self.assertEqual(self.select(path, self.app), expected)

    def test_module_boundaries_and_shared_build(self):
        self.assertEqual(self.select("libraries/reader/modules/book/build.gradle.kts",
                                     "libraries/webtoapp/shell/src/main/Code.kt"), [
            "./gradlew :reader:testDebugUnitTest --no-daemon --console=plain",
            "./gradlew :webtoapp:testDebugUnitTest --no-daemon --console=plain",
        ])
        self.assertEqual(len(self.select("gradle.properties", self.app)), 4)
        self.assertEqual(self.select("buildSrc/build.gradle.kts"), self.select("gradle.properties"))
        self.assertEqual(self.select("gradlew.bat"), self.select("gradle.properties"))

    def test_ci_alias_direct_test_and_discovery(self):
        test = self.fixture("ci/test/test_android_build_mode.py", "")
        self.fixture("ci/test/test_repo_hygiene.py", "")
        self.assertEqual(self.select("tools/android/check_android_mode.py", test, "ci/script/check_repo_hygiene.py"), [
            "python -B -m unittest ci.test.test_android_build_mode ci.test.test_repo_hygiene"
        ])
        self.assertEqual(self.select(test, "ci/script/new.py"), ["python -B -m unittest discover -s ci/test"])

    def test_git_includes_untracked_and_preserves_spaces_and_unicode(self):
        with patch.object(router.subprocess, "check_output", side_effect=[
            "旧 文件.kt\0new.kt\0".encode(), b"untracked.py\0"
        ]) as git:
            self.assertEqual(router.git_paths(self.root, "HEAD~1"), ["旧 文件.kt", "new.kt", "untracked.py"])
        self.assertIn("--no-renames", git.call_args_list[0].args[0])
        self.assertIn("HEAD~1", git.call_args_list[0].args[0])
        self.assertIn("--exclude-standard", git.call_args_list[1].args[0])

    def test_cli_defaults_to_head_and_only_prints_commands(self):
        output = StringIO()
        with patch.object(router, "ROOT", self.root), patch.object(router.sys, "argv", ["select"]), \
                patch.object(router, "git_paths", return_value=[self.web]) as git, redirect_stdout(output):
            self.assertEqual(router.main(), 0)
        git.assert_called_once_with(self.root, "HEAD")
        self.assertEqual(output.getvalue(), self.select(self.web)[0] + "\n")

    def test_empty_and_outside_paths(self):
        self.assertEqual(self.select(), [])
        with self.assertRaises(ValueError):
            self.select("../outside.kt")


if __name__ == "__main__":
    unittest.main()
