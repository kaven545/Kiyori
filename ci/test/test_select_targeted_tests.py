"""Offline routing contracts for the Android development CLI."""
from contextlib import redirect_stderr, redirect_stdout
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
        self.assertEqual(self.select("gradle.properties", self.app), [
            f"./gradlew :{name}:testDebugUnitTest --no-daemon --console=plain"
            for name in ("app", "reader", "webtoapp", "codex-runtime", "antigravity-runtime", "nightmare")
        ] + ["python -B -m unittest discover -s ci/test"])
        self.assertEqual(self.select("buildSrc/build.gradle.kts"), self.select("gradle.properties"))
        self.assertEqual(self.select("gradlew.bat"), self.select("gradle.properties"))

    def test_shared_contract_and_nightmare_keep_host_and_add_consumers(self):
        contract = Path("libraries/agent-runtime-contract/src/main/aidl/IRuntime.aidl")
        targets = router.targets_for(contract, root=self.root)
        self.assertEqual({(t.module, t.class_name) for t in targets},
                         {("app", None), ("codex-runtime", None), ("antigravity-runtime", None)})
        self.assertTrue(all(t.reason for t in targets))
        def full(*modules):
            return [f"./gradlew :{m}:testDebugUnitTest --no-daemon --console=plain" for m in modules]

        for suffix in ("src/main/java/SandboxStorageContract.kt", "src/main/aidl/IRuntime.aidl",
                       "src/main/res/values/strings.xml", "src/main/AndroidManifest.xml", "build.gradle.kts"):
            with self.subTest(suffix=suffix):
                self.assertEqual(self.select("libraries/agent-runtime-contract/" + suffix),
                                 full("app", "codex-runtime", "antigravity-runtime"))
        self.assertEqual(self.select("libraries/agent-runtime-contract-other/Other.kt"), full("app"))
        self.assertEqual(self.select("libraries/nightmare/upstream/app/src/main/res/values-ru/strings.xml"),
                         full("app", "nightmare"))
        self.assertEqual(self.select("apps/codex-runtime/src/test/java/RemovedTest.kt"),
                         full("app", "codex-runtime"))

    def test_reader_and_host_filters_are_independent_even_when_a_suite_disappears(self):
        source = "libraries/reader/app/src/main/java/io/legado/app/embedded/ReaderDesign.kt"
        self.fixture("libraries/reader/app/src/test/java/ReaderPresentationTest.kt",
                     "package io.legado.app.ui.theme\nclass ReaderPresentationTest { @Test fun a() {} }")
        self.fixture("libraries/reader/app/src/test/java/ReaderMistTokensTest.kt",
                     "package io.legado.app.embedded\nclass ReaderMistTokensTest { @Test fun b() {} }")
        reader = ("./gradlew :reader:testDebugUnitTest --tests io.legado.app.embedded.ReaderMistTokensTest"
                  " --tests io.legado.app.ui.theme.ReaderPresentationTest --no-daemon --console=plain")
        errors = StringIO()
        with redirect_stderr(errors):
            self.assertEqual(self.select(source, self.app), [
                "./gradlew :app:testDebugUnitTest --no-daemon --console=plain", reader,
            ])
        self.assertIn("KiyoriThemePackSafetyAndConsumersTest", errors.getvalue())
        self.fixture("apps/android/src/test/java/KiyoriThemePackSafetyAndConsumersTest.kt",
                     "package com.kiyori.design.theme\nclass KiyoriThemePackSafetyAndConsumersTest { @Test fun a() {} }")
        self.assertEqual(self.select(source), [
            "./gradlew :app:testDebugUnitTest --tests com.kiyori.design.theme.KiyoriThemePackSafetyAndConsumersTest"
            " --no-daemon --console=plain", reader,
        ])

    def test_toolbox_includes_page_consumer_and_rejects_incomplete_filter(self):
        path = "apps/android/src/main/java/com/kiyori/feature/toolbox/ToolboxCatalog.kt"
        names = [
            "com.kiyori.feature.anime.AnimeScreenTest", "com.kiyori.feature.toolbox.AiDrawerShortcutsTest",
            "com.kiyori.feature.toolbox.ToolboxCatalogTest", "com.kiyori.feature.toolbox.ToolboxImageMigrationTest",
            "com.kiyori.feature.toolbox.ToolboxInitialLayoutTest",
            "com.kiyori.runtime.extensions.plugins.MemoryLibraryPluginTest",
        ]
        for name in names:
            package, suite = name.rsplit(".", 1)
            self.fixture(f"apps/android/src/test/java/{suite}.kt",
                         f"package {package}\nclass {suite} {{ @Test fun x() {{}} }}")
        self.assertEqual(self.select(path, path), [
            "./gradlew :app:testDebugUnitTest" + "".join(f" --tests {n}" for n in names)
            + " --no-daemon --console=plain"
        ])
        self.fixture("apps/android/src/test/java/ToolboxInitialLayoutTest.kt", "package changed\nclass Helper")
        self.assertEqual(self.select(path), ["./gradlew :app:testDebugUnitTest --no-daemon --console=plain"])

    def test_tool_discovery_keeps_ci_and_never_echoes_unsafe_filenames(self):
        roots = ("tools/anima", "tools/example_packages", "tools/local_image_generation/native",
                 "tools/local_image_generation/qnn", "tools/nightmare_mobile", "tools/webtoapp")
        paths = [self.fixture(f"{root}/test_local.py", "") for root in roots]
        ci = "python -B -m unittest discover -s ci/test"
        self.assertEqual(self.select(*reversed(paths), paths[0]), [ci] + [
            f"python -B -m unittest discover -s {root} -p test_local.py" for root in roots
        ])
        expected = [ci, "python -B -m unittest discover -s tools/anima"]
        removed = "tools/anima/test_old.py"
        self.assertEqual(self.select(paths[0], removed), expected)
        self.assertEqual(self.select(removed, paths[0]), expected)
        self.assertEqual(self.select(self.fixture("tools/anima/test_a&b.py", "")), expected)
        self.assertEqual(self.select("tools/anima-other/test_local.py"), [ci])

    def test_repository_tool_suites_are_included_in_their_own_selection(self):
        for directory in ("tools/anima", "tools/example_packages", "tools/local_image_generation/qnn",
                          "tools/local_image_generation/native", "tools/nightmare_mobile", "tools/webtoapp"):
            files = sorted((router.ROOT / directory).glob("test_*.py"))
            self.assertTrue(files, directory)
            for path in files:
                with self.subTest(path=path):
                    self.assertIn(f"python -B -m unittest discover -s {directory} -p {path.name}",
                                  router.select(router.ROOT, [str(path)]))

    def test_real_consumer_contracts_resolve_without_full_module_expansion(self):
        for source, expected in router.CONSUMERS.items():
            self.assertTrue((router.ROOT / source).is_file(), source)
            targets = router.targets_for(Path(source))
            self.assertFalse(any(t.class_name is None for t in targets), source)
            for module, suites in expected.items():
                self.assertLessEqual(suites, {t.class_name for t in targets if t.module == module})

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
