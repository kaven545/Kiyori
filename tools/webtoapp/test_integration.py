"""Contract checks for the actual staged upstream and its Android handoff boundary."""
import json
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zipfile
from unittest.mock import patch

import integration as wta


class IntegrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temporary = tempfile.TemporaryDirectory()
        cls.output = Path(cls.temporary.name) / "staged"
        wta.prepare(cls.output)

    @classmethod
    def tearDownClass(cls):
        cls.temporary.cleanup()

    def test_snapshot_and_reviewed_patches_are_pinned(self):
        lock = wta.audit()
        self.assertEqual(lock["revision"], wta.REVISION)
        self.assertGreater(len(lock["files"]), 1500)

    def test_dependency_import_keeps_windows_and_retires_old_android_template(self):
        import sys
        sys.path.insert(0, str(wta.ROOT / "ci/script"))
        import prepare_android_dependencies as dependencies
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp) / "repo"
            root.mkdir()
            archive = Path(temp) / "subpack.zip"
            with zipfile.ZipFile(archive, "w") as package:
                package.writestr("apps/android/src/main/assets/subpack/android.apk", b"old shell")
                package.writestr("apps/android/src/main/assets/subpack/windows.zip", b"windows")
            dependencies.extract_archive(archive, root)
            self.assertFalse((root / "apps/android/src/main/assets/subpack/android.apk").exists())
            self.assertEqual((root / "apps/android/src/main/assets/subpack/windows.zip").read_bytes(), b"windows")

    def test_source_tampering_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            module = Path(temp)
            upstream = module / "upstream"
            upstream.mkdir()
            (upstream / "input").write_text("reviewed", encoding="utf-8")
            (module / "upstream.json").write_text(json.dumps({"revision": wta.REVISION, "files": wta.entries(upstream)}))
            (upstream / "input").write_text("modified", encoding="utf-8")
            with patch.object(wta, "MODULE", module), patch.object(wta, "UPSTREAM", upstream):
                with self.assertRaisesRegex(ValueError, "Unreviewed upstream"):
                    wta.audit()

    def test_reviewed_patch_keeps_original_hash_and_rejects_tampering(self):
        with tempfile.TemporaryDirectory() as temp:
            module = Path(temp)
            upstream = module / "upstream"
            upstream.mkdir()
            source = upstream / "input"
            source.write_text("original", encoding="utf-8")
            original = wta.entries(upstream)
            (module / "upstream.json").write_text(json.dumps({"revision": wta.REVISION, "files": original}))
            source.write_text("patched", encoding="utf-8")
            (upstream / "new-lock").write_text("resolved", encoding="utf-8")
            files = {name: {"upstreamSha256": original.get(name), "sha256": sha, "reason": "Security dependency repair"}
                     for name, sha in wta.entries(upstream).items()}
            manifest = {"schema": 1, "revision": wta.REVISION, "files": files}
            patches = module / "source-patches.json"
            patches.write_text(json.dumps(manifest))
            with patch.object(wta, "MODULE", module), patch.object(wta, "UPSTREAM", upstream):
                self.assertEqual(wta.audit()["files"], original)
                source.write_text("tampered", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "Unreviewed upstream"):
                    wta.audit()
                source.write_text("patched", encoding="utf-8")
                files["input"]["upstreamSha256"] = "0" * 64
                patches.write_text(json.dumps(manifest))
                with self.assertRaisesRegex(ValueError, "Invalid reviewed source patch"):
                    wta.audit()
                files["input"]["upstreamSha256"] = original["input"]
                manifest["revision"] = "unreviewed"
                patches.write_text(json.dumps(manifest))
                with self.assertRaisesRegex(ValueError, "pinned upstream revision"):
                    wta.audit()

    def test_security_updated_templates_keep_locale_locks_and_retire_stale_shared_packs(self):
        source = (self.output / "java/com/webtoapp/core/sample/SampleProjectExtractor.kt").read_text(encoding="utf-8")
        for name in ("python-django", "python-flask", "go-echo", "go-fiber"):
            self.assertNotIn(f'"{name}-shared"', source)
        templates = wta.UPSTREAM / "app/src/main/assets/sample_projects"
        for name, files in (("go-echo", ("go.mod", "go.sum")),
                            ("go-fiber", ("go.mod", "go.sum")),
                            ("php-laravel", ("composer.json", "composer.lock")),
                            ("python-django", ("requirements.txt",)),
                            ("python-flask", ("requirements.txt",))):
            for file in files:
                expected = (templates / name / file).read_bytes()
                for locale in ("-en", "-ar"):
                    actual = (templates / (name + locale) / file).read_bytes()
                    if file == "composer.json":
                        # 项目说明保留各自语言；参与依赖解析的两个字段必须完全一致。
                        for field in ("require", "require-dev"):
                            self.assertEqual(json.loads(expected)[field], json.loads(actual)[field],
                                             f"{name}{locale}/{file}:{field}")
                    else:
                        self.assertEqual(expected, actual, f"{name}{locale}/{file}")

    def test_manifest_has_one_private_entry_and_own_provider(self):
        root = ET.parse(self.output / "AndroidManifest.xml").getroot()
        app = root.find("application")
        self.assertEqual(app.attrib, {})
        for activity in app.findall("activity"):
            shortcut = activity.get(wta.ANDROID + "name") == "com.webtoapp.ui.splash.SplashLauncherActivity"
            self.assertEqual(activity.get(wta.ANDROID + "exported"), "true" if shortcut else "false")
            self.assertEqual(activity.get(wta.ANDROID + "enableOnBackInvokedCallback"), "false")
            self.assertTrue(activity.get(wta.ANDROID + "process").startswith(":webtoapp"))
            self.assertFalse(activity.findall("intent-filter"))
        shortcut_source = (self.output / "java/com/webtoapp/ui/splash/SplashLauncherActivity.kt").read_text(encoding="utf-8")
        self.assertLess(shortcut_source.index("PayloadIntegrity.verify("), shortcut_source.index("AppModifyPayload.fromJson("))
        providers = app.findall("provider")
        self.assertTrue(providers)
        for provider in providers:
            self.assertIn("${applicationId}.webtoapp.", provider.get(wta.ANDROID + "authorities"))
            self.assertNotEqual(provider.get(wta.ANDROID + "name"), "androidx.core.content.FileProvider")
        bridge = [s for s in app.findall("service") if s.get(wta.ANDROID + "name").endswith("WebToAppBuildService")]
        self.assertEqual(len(bridge), 1)
        self.assertEqual(bridge[0].get(wta.ANDROID + "exported"), "false")
        agent_bridge = [s for s in app.findall("service") if s.get(wta.ANDROID + "name").endswith("WebToAppAgentService")]
        self.assertEqual(len(agent_bridge), 1)
        self.assertEqual(agent_bridge[0].get(wta.ANDROID + "exported"), "false")

    def test_resources_cannot_override_host_names(self):
        for file in (self.output / "res").rglob("*"):
            if not file.is_file():
                continue
            self.assertTrue(file.name.startswith("wta_"))
            if file.parent.name.startswith("values"):
                for node in ET.parse(file).getroot():
                    if node.get("name"):
                        self.assertTrue(node.get("name").startswith("wta_"))

    def test_host_apk_can_never_be_used_as_export_template(self):
        source = (self.output / "java/com/webtoapp/core/apkbuilder/ShellTemplateProvider.kt").read_text(encoding="utf-8")
        default = source[source.index("fun default("):]
        self.assertNotIn("SelfAsTemplateProvider(context)", default)
        self.assertIn("AssetTemplateProvider(context)", default)

    def test_builder_and_home_use_the_host_adapters(self):
        java = self.output / "java/com/webtoapp"
        self.assertIn("WebToAppRuntime.createSigner(context)", (java / "core/apkbuilder/ApkBuilder.kt").read_text(encoding="utf-8"))
        # 已被 Kiyori 原生实现完整替代的上游页面不得重复输出到暂存目录
        self.assertFalse((java / "ui/screens/HomeScreen.kt").exists())
        self.assertFalse((java / "ui/screens/BuildApkScreen.kt").exists())
        self.assertFalse((java / "ui/screens/PluginManagerScreen.kt").exists())
        self.assertFalse((java / "ui/navigation/AppNavigation.kt").exists())
        self.assertFalse((java / "ui/design/WtaSwipeBack.kt").exists())
        self.assertFalse((java / "ui/design/WtaTransitions.kt").exists())
        self.assertFalse((java / "ui/MainActivity.kt").exists())
        nav_source = (wta.MODULE / "src/main/java/com/webtoapp/ui/navigation/AppNavigation.kt").read_text(encoding="utf-8")
        self.assertNotIn("StartupUpdateCheck(", nav_source)
        self.assertIn("WebToAppDesign.openAiChat", nav_source)


if __name__ == "__main__":
    unittest.main()
