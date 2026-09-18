"""办公资源生成的真实文件事务；不把构建树夹具当作 LibreOffice 运行结果。"""
import json
from pathlib import Path
import tempfile
from unittest import TestCase, mock

from tools.office_native_build import prepare, resources


ROOT = Path(__file__).resolve().parents[2]
LOCK = prepare.load_lock(ROOT / "tools/office_native_build/source_lock.json")


class OfficeResourceTest(TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.source = self.root / "source"
        self.source.mkdir()
        self.output = self.root / "output"
        self.put("config_host.mk", "export OS=ANDROID\nexport CPUNAME=AARCH64\nexport ANDROID_API_LEVEL=26\n"
                 "export ANDROID_NDK_VERSION=29.0.14206865\nexport ANDROID_PACKAGE_NAME=com.kiyori\n"
                 "export ENABLE_ANDROID_EDITING=TRUE\n")
        # 子进程真实使用仓库 Python 读取/生成 XML，夹具只隔离尚未完成的上游构建。
        self.put("android/mobile-config.py", "import sys\nimport xml.etree.ElementTree as E\n"
                 "E.parse(sys.argv[1]).write(sys.argv[2], encoding='UTF-8', xml_declaration=True)\n")
        self.put("android/source/build.gradle", "fixed resource rule fixture\n")
        self.put("android/source/fonts.conf", "<fontconfig><dir>/system/fonts</dir>"
                 "<cachedir>/data/data/@@APPLICATION_ID@@/fontconfig</cachedir></fontconfig>\n")
        for relative in resources.RESOURCE_SOURCES:
            if not (self.source / relative).exists():
                self.put(relative, "fixed breakiterator source fixture\n")
        self.rules = {p: resources.digest(self.source / p) for p in resources.RESOURCE_SOURCES}
        self.patch = mock.patch.object(resources, "RESOURCE_SOURCES", self.rules)
        self.patch.start()
        self.addCleanup(self.patch.stop)
        for path in (
            "program/types/offapi.rdb", "program/types/oovbaapi.rdb", "program/types.rdb",
            "program/services.rdb", "program/services/services.rdb", "LICENSE", "NOTICE",
            "share/registry/other.xcd", "share/filter/presetShapeDefinitions.xml",
            "share/config/images_colibre.zip", "share/config/soffice.cfg/simpress/layout.xml",
            "share/config/soffice.cfg/modules/swriter/ui/annotation.ui",
        ):
            self.put(f"instdir/{path}", f"fixture {path}\n")
        for font in ("LiberationSans-Regular.ttf", "Caladea-Regular.ttf", "Carlito-Regular.ttf",
                     "GenBasR.ttf", "opens___.ttf"):
            self.put(f"instdir/share/fonts/truetype/{font}", f"font fixture {font}")
        self.put("workdir/CustomTarget/i18npool/breakiterator/dict_zh.data", "breakiterator fixture")
        for license_name in ("COPYING", "COPYING.MPL", "COPYING.LGPL"):
            self.put(license_name, f"license fixture {license_name}")
        for registry in ("main.xcd", "res/registry_en-US.xcd"):
            self.put(f"instdir/share/registry/{registry}", "<registry><data/></registry>")

    def put(self, relative, content):
        path = self.source / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8", newline="\n")
        return path

    def generate(self, output=None, verify=None):
        return resources.generate(self.source, output or self.output, LOCK, verify or (lambda: None))

    def test_assets_match_manifest_and_generation_is_deterministic(self):
        manifest = self.generate()
        self.assertFalse(manifest["native_runtime_verified"])
        self.assertFalse(manifest["fonts"]["bundled_cjk"])
        self.assertEqual(5, len(manifest["fonts"]["bundled"]))
        self.assertEqual("/system/fonts", manifest["fonts"]["system_directory"])
        assets = self.output / "assets"
        actual = {p.relative_to(assets).as_posix() for p in assets.rglob("*") if p.is_file()}
        self.assertEqual({f["path"] for f in manifest["files"]} | {"office/manifest.json"}, actual)
        for entry in manifest["files"]:
            path = assets / entry["path"]
            self.assertEqual(entry["size"], path.stat().st_size)
            self.assertEqual(entry["sha256"], resources.digest(path))
            self.assertEqual(entry["unpack"], entry["path"].startswith("unpack/"))
        self.assertEqual(manifest, json.loads((assets / "office/manifest.json").read_text(encoding="utf-8")))
        second = self.root / "second"
        self.assertEqual(manifest, self.generate(second))
        self.assertEqual((assets / "office/manifest.json").read_bytes(), (second / "assets/office/manifest.json").read_bytes())
        self.assertEqual([], list(self.root.glob(".office-resources-*")))

    def test_bootstrap_namespaces_and_font_cache_use_kiyori(self):
        self.generate()
        assets = self.output / "assets"
        sofficerc = (assets / "unpack/program/sofficerc").read_text()
        self.assertIn("URE_BOOTSTRAP=file:///assets/program/fundamentalrc", sofficerc)
        self.assertIn("file:///assets/program/services/services.rdb", (assets / "program/unorc").read_text())
        self.assertIn("UserInstallation=file://$APP_DATA_DIR/profile", (assets / "program/bootstraprc").read_text())
        fundamental = (assets / "program/fundamentalrc").read_text()
        self.assertIn("BRAND_BASE_DIR=file:///assets\n", fundamental)
        self.assertIn("CONFIGURATION_LAYERS=xcsxcu:${BRAND_BASE_DIR}/share/registry res:${BRAND_BASE_DIR}/share/registry", fundamental)
        self.assertTrue((assets / "share/registry/main.xcd").is_file())
        self.assertFalse((assets / "unpack/share/registry").exists())
        self.assertTrue((assets / "unpack/profile/user/fonts/opens___.ttf").is_file())
        self.assertFalse((assets / "unpack/user/fonts").exists())
        fonts = (assets / "unpack/etc/fonts/fonts.conf").read_text()
        self.assertIn("/data/data/com.kiyori/fontconfig", fonts)
        self.assertNotIn("@@APPLICATION_ID@@", fonts)
        for patch in prepare.source_patches(LOCK):
            self.assertEqual(prepare.locked_patch_file(patch), (assets / "office/licenses" / Path(patch["path"]).name).read_bytes())

    def test_missing_required_resources_never_publish(self):
        for relative in ("instdir/program/types/offapi.rdb", "instdir/LICENSE", "instdir/NOTICE",
                         "instdir/share/fonts/truetype/GenBasR.ttf",
                         "instdir/share/registry/main.xcd"):
            path = self.source / relative
            content = path.read_bytes()
            path.unlink()
            try:
                with self.subTest(path=relative), self.assertRaises(prepare.BuildInputError):
                    self.generate()
                self.assertFalse(self.output.exists())
            finally:
                path.write_bytes(content)

    def test_current_icu_breakiterator_does_not_require_removed_legacy_data_assets(self):
        (self.source / "workdir/CustomTarget/i18npool/breakiterator/dict_zh.data").unlink()
        manifest = self.generate()
        self.assertFalse(any(entry["path"].endswith("dict_zh.data") for entry in manifest["files"]))
        self.assertIn("i18npool/Library_i18npool.mk", manifest["resource_rules"])

    def test_empty_license_and_modified_source_rule_are_rejected(self):
        self.put("COPYING", "")
        with self.assertRaisesRegex(prepare.BuildInputError, "为空"):
            self.generate()
        self.put("COPYING", "restored fixture")
        self.put("android/mobile-config.py", "raise RuntimeError('unexpected script must not execute')")
        with self.assertRaisesRegex(prepare.BuildInputError, "固定源码"):
            self.generate()
        self.assertFalse(self.output.exists())

    def test_existing_output_and_source_tree_are_not_overwritten(self):
        self.output.mkdir()
        sentinel = self.output / "user-file"
        sentinel.write_bytes(b"keep")
        with self.assertRaises(prepare.BuildInputError):
            self.generate()
        self.assertEqual(b"keep", sentinel.read_bytes())
        with self.assertRaises(prepare.BuildInputError):
            self.generate(self.source / "generated")
        self.assertFalse((self.source / "generated").exists())

    def test_failed_transform_discards_only_its_temporary_directory(self):
        self.put("instdir/share/registry/main.xcd", "invalid xml")
        unrelated = self.root / ".office-resources-user"
        unrelated.mkdir()
        with self.assertRaises(resources.subprocess.CalledProcessError):
            self.generate()
        self.assertFalse(self.output.exists())
        self.assertEqual([unrelated], list(self.root.glob(".office-resources-*")))

    def test_source_mutation_before_publication_is_rejected(self):
        def changed():
            raise prepare.BuildInputError("source changed")
        with self.assertRaisesRegex(prepare.BuildInputError, "source changed"):
            self.generate(verify=changed)
        self.assertFalse(self.output.exists())
        self.assertEqual([], list(self.root.glob(".office-resources-*")))

    def test_wrong_configuration_cannot_publish_stale_resources(self):
        config = self.source / "config_host.mk"
        config.write_text(config.read_text().replace("ANDROID_API_LEVEL=26", "ANDROID_API_LEVEL=35"))
        with self.assertRaisesRegex(prepare.BuildInputError, "ANDROID_API_LEVEL"):
            self.generate()
        self.assertFalse(self.output.exists())

    def test_earlier_input_mutation_during_transform_is_rejected(self):
        run = resources.subprocess.run
        def mutate(*args, **kwargs):
            result = run(*args, **kwargs)
            self.put("instdir/program/types/offapi.rdb", "changed after copy")
            return result
        with mock.patch.object(resources.subprocess, "run", side_effect=mutate):
            with self.assertRaisesRegex(prepare.BuildInputError, "输入发生变化"):
                self.generate()
        self.assertFalse(self.output.exists())

    def test_outside_input_link_is_rejected_and_internal_link_keeps_source(self):
        path = self.source / "instdir/program/types/offapi.rdb"
        path.unlink()
        outside = self.root / "outside.rdb"
        outside.write_bytes(b"outside")
        try:
            path.symlink_to(outside)
        except OSError:
            self.skipTest("当前环境不能创建符号链接")
        with self.assertRaisesRegex(prepare.BuildInputError, "越界"):
            self.generate()
        path.unlink()
        internal = self.put("workdir/types.rdb", "internal build input")
        path.symlink_to(internal)
        self.generate()
        self.assertEqual(internal.read_bytes(), (self.output / "assets/unpack/program/offapi.rdb").read_bytes())
        self.assertEqual(b"outside", outside.read_bytes())
