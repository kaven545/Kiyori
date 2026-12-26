from __future__ import annotations

import sys
import os
import subprocess
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "ci" / "script"))

from pr_check import candidate_context, changed_paths, classify_paths  # noqa: E402


def git(repository: Path, *args: str) -> str:
    result = subprocess.run(
        ["git", *args],
        cwd=repository,
        check=True,
        capture_output=True,
        text=True,
    )
    return result.stdout.strip()


class ScopeClassificationTest(unittest.TestCase):
    def test_compose_host_and_runtime_regressions_select_toolpkg_checks(self) -> None:
        for path in ("tools/compose_dsl/module_resolution.test.mjs", "tools/compose_dsl/host_runtime_support.mjs",
                     "apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsExecutionScriptBuilder.kt"):
            with self.subTest(path=path):
                self.assertTrue(classify_paths([path]).toolpkg)

    def test_shared_toolchain_contract_selects_full_android_checks(self) -> None:
        for path in (
            "toolchains.json", "tools/android/prepare_ci_native.py", "tools/android/audit_android.py", "Cargo.toml", "Cargo.lock",
            "rust-toolchain.toml", "crates/kiyori_search/src/lib.rs", "crates/kiyori_runtime_jni/src/lib.rs",
            "tools/anima/generation_pipeline.cpp", "tools/anima/neuron_runtime.h", "tools/anima/source_lock.json",
            "tools/nightmare_mobile/integration.py", "libraries/nightmare/upstream.json",
            "tools/webtoapp/integration.py", "libraries/webtoapp/upstream.json",
            "libraries/reader/app/build.gradle.kts", "libraries/reader/app/src/testComic/java/PageTest.kt",
            "libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppContext.kt",
            "tools/local_image_generation/source.properties",
            "tools/local_image_generation/native/build_native.py", "tools/local_image_generation/native/anima_native_tiles.hpp",
            "tools/local_image_generation/native/localdream_anima_native.patch", "tools/local_image_generation/native/source-lock.json",
            "tools/realsr_runtime/source.properties", "tools/realsr_runtime/audit_apk.py",
        ):
            with self.subTest(path=path):
                self.assertTrue(classify_paths([path]).android_full)

    def test_relocated_terminal_gitlink_and_sources_use_full_android_lane(self) -> None:
        for path in ("libraries/terminal", "libraries/terminal/src/main/java/Entry.kt"):
            with self.subTest(path=path):
                self.assertTrue(classify_paths([path]).android_full)

    def test_localization_tool_change_selects_localization_checks(self) -> None:
        plan = classify_paths(["tools/localization/check_strings.py"])

        self.assertTrue(plan.localization)
        self.assertFalse(plan.android_full)

    def test_build_logic_change_uses_full_android_lane(self) -> None:
        plan = classify_paths(["buildSrc/src/main/kotlin/com/kiyori/buildlogic/tasks/GenerateBundledToolPkgAssetsTask.kt"])

        self.assertTrue(plan.android_full)
        self.assertFalse(plan.android_jvm)

    def test_companion_inputs_use_full_android_lane(self) -> None:
        for path in ("apps/codex-runtime/build.gradle.kts", "config/agent-runtimes/codex.lock.json",
                     "apps/antigravity-runtime/build.gradle.kts", "config/agent-runtimes/antigravity.lock.json",
                     "apps/android/src/main/java/com/kiyori/platform/engines/acp/AcpConnection.kt",
                     "libraries/agent-runtime-contract/src/main/AndroidManifest.xml",
                     "tools/android/prepare_codex_runtime.py"):
            with self.subTest(path=path):
                self.assertTrue(classify_paths([path]).android_full)

    def test_translation_only_uses_resource_lane(self) -> None:
        plan = classify_paths(
            [
                "apps/android/src/main/res/values-ro/strings.xml",
                'apps/android/src/main/res/xml/locales_config.xml',
            ]
        )

        self.assertTrue(plan.localization)
        self.assertTrue(plan.android_resources)
        self.assertFalse(plan.android_jvm)
        self.assertFalse(plan.android_full)
        self.assertFalse(plan.docs)

    def test_mihomo_source_patch_uses_full_android_lane(self) -> None:
        plan = classify_paths(["tools/mihomo_runtime/splice_linux.go"])
        self.assertTrue(plan.android_full)
        self.assertFalse(plan.android_jvm)

    def test_mcp_bridge_build_inputs_select_full_android_lane(self) -> None:
        for path in ("tools/mcp_bridge/index.ts", "tools/mcp_bridge/package-lock.json",
                     "tools/mcp_bridge/package.json", "tools/mcp_bridge/bridge.test.cjs"):
            with self.subTest(path=path):
                plan = classify_paths([path])
                self.assertTrue(plan.android_full)
                self.assertFalse(plan.android_jvm)

    def test_office_build_inputs_select_full_android_lane(self) -> None:
        for path in ("tools/office_native_build/source_lock.json", "tools/office_native_build/resources.py",
                     "tools/office_native_build/native.py", "tools/office_native_build/audit_apk.py",
                     "tools/office_native_build/patches/0002-shared-cxx-runtime.patch"):
            with self.subTest(path=path):
                plan = classify_paths([path])
                self.assertTrue(plan.android_full)
                self.assertFalse(plan.android_jvm)

    def test_default_strings_use_jvm_lane(self) -> None:
        plan = classify_paths(['apps/android/src/main/res/values/strings.xml'])

        self.assertTrue(plan.localization)
        self.assertFalse(plan.android_resources)
        self.assertTrue(plan.android_jvm)
        self.assertFalse(plan.android_full)

    def test_native_change_uses_full_lane(self) -> None:
        plan = classify_paths(["tools/cmake/kiyori-git-source.cmake"])

        self.assertFalse(plan.android_resources)
        self.assertFalse(plan.android_jvm)
        self.assertTrue(plan.android_full)

    def test_player_dependency_preparer_uses_full_lane(self) -> None:
        plan = classify_paths(["ci/script/prepare_mpv_player_dependency.py"])

        self.assertTrue(plan.ci)
        self.assertTrue(plan.android_full)
        self.assertFalse(plan.android_jvm)

    def test_upstream_only_docs_are_not_part_of_candidate_paths(self) -> None:
        plan = classify_paths(["apps/android/src/main/res/values-ro/strings.xml"])

        self.assertFalse(plan.docs)

    def test_rename_source_and_destination_cover_both_scopes(self) -> None:
        plan = classify_paths(
            [
                "apps/web-chat/src/legacy.tsx",
                "apps/android/src/main/java/com/example/Current.kt",
            ]
        )

        self.assertTrue(plan.web)
        self.assertTrue(plan.android_jvm)

    def test_type_change_path_is_classified_normally(self) -> None:
        plan = classify_paths(["apps/android/src/main/java/com/example/Current.kt"])

        self.assertTrue(plan.android_jvm)

    def test_issue_form_yaml_uses_yaml_lane(self) -> None:
        plan = classify_paths([".github/ISSUE_TEMPLATE/bug.yml"])

        self.assertTrue(plan.yaml)
        self.assertFalse(plan.ci)

    def test_root_npm_configuration_uses_javascript_lanes(self) -> None:
        plan = classify_paths([".npmrc", "npm-shrinkwrap.json"])

        self.assertTrue(plan.web)
        self.assertTrue(plan.toolpkg)

    def test_android_test_source_uses_instrumentation_compile(self) -> None:
        plan = classify_paths(["apps/android/src/androidTest/java/com/example/ExampleTest.kt"])

        self.assertTrue(plan.android_jvm)
        self.assertTrue(plan.android_instrumentation)

    def test_production_toolpkg_whitelist_uses_toolpkg_and_full_android_lanes(self) -> None:
        plan = classify_paths(["tools/example_packages/packages_whitelist.txt"])

        self.assertTrue(plan.toolpkg)
        self.assertTrue(plan.android_full)
        self.assertFalse(plan.android_jvm)

    def test_architecture_contract_snapshot_uses_ci_lane(self) -> None:
        plan = classify_paths(["config/architecture/manifest-components.txt"])

        self.assertTrue(plan.ci)
        self.assertFalse(plan.android_jvm)
        self.assertFalse(plan.android_full)


class CandidateContractTest(unittest.TestCase):
    def test_stale_branch_uses_candidate_first_parent_diff(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            repository = Path(directory)
            git(repository, "init", "-b", "main")
            git(repository, "config", "user.name", "CI Test")
            git(repository, "config", "user.email", "ci@example.com")

            (repository / "README.md").write_text("base\n", encoding="utf-8")
            git(repository, "add", "README.md")
            git(repository, "commit", "-m", "base")

            git(repository, "switch", "-c", "feature")
            translation = repository / "apps/android/src/main/res/values-ro/strings.xml"
            translation.parent.mkdir(parents=True)
            translation.write_text("<resources/>\n", encoding="utf-8")
            git(repository, "add", str(translation.relative_to(repository)))
            git(repository, "commit", "-m", "translation")
            head_sha = git(repository, "rev-parse", "HEAD")

            git(repository, "switch", "main")
            docs = repository / "docs/upstream.md"
            docs.parent.mkdir()
            docs.write_text("upstream\n", encoding="utf-8")
            git(repository, "add", str(docs.relative_to(repository)))
            git(repository, "commit", "-m", "upstream docs")
            base_sha = git(repository, "rev-parse", "HEAD")

            git(repository, "merge", "--no-ff", "feature", "-m", "candidate")
            candidate_sha = git(repository, "rev-parse", "HEAD")

            previous_directory = Path.cwd()
            try:
                os.chdir(repository)
                context = candidate_context(candidate_sha, base_sha, head_sha)
                paths = changed_paths(context.base_sha, context.candidate_sha)
                with self.assertRaisesRegex(ValueError, "first parent"):
                    candidate_context(candidate_sha, head_sha, head_sha)
                with self.assertRaisesRegex(ValueError, "second parent"):
                    candidate_context(candidate_sha, base_sha, base_sha)
            finally:
                os.chdir(previous_directory)

            self.assertEqual(paths, ["apps/android/src/main/res/values-ro/strings.xml"])

    def test_non_merge_candidate_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            repository = Path(directory)
            git(repository, "init", "-b", "main")
            git(repository, "config", "user.name", "CI Test")
            git(repository, "config", "user.email", "ci@example.com")
            (repository / "README.md").write_text("base\n", encoding="utf-8")
            git(repository, "add", "README.md")
            git(repository, "commit", "-m", "base")
            commit = git(repository, "rev-parse", "HEAD")

            previous_directory = Path.cwd()
            try:
                os.chdir(repository)
                with self.assertRaisesRegex(ValueError, "exactly two parents"):
                    candidate_context(commit, commit, commit)
            finally:
                os.chdir(previous_directory)


if __name__ == "__main__":
    unittest.main()
