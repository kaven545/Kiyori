"""办公打包事务与 ELF 审计失败路径；真实核心另由 native.py 实测。"""
import copy
import json
from pathlib import Path
import tempfile
from unittest import TestCase, mock
import zipfile

from tools.office_native_build import audit_apk, native, prepare, resources

ROOT = Path(__file__).resolve().parents[2]
LOCK = prepare.load_lock(ROOT / "tools/office_native_build/source_lock.json")


class OfficeNativePackageTest(TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.source = self.root / "source"
        self.resources = self.root / "resources"
        self.output = self.root / "output"
        self.libraries = {}
        for name in LOCK["native_outputs"]:
            path = self.source / "android/jniLibs/arm64-v8a" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(f"fixture {name}".encode())
            self.libraries[name] = path
        self.assets = self.resources / "assets"
        (self.assets / "office/licenses").mkdir(parents=True)
        (self.assets / "office/licenses/LICENSE").write_bytes(b"fixture license")
        (self.assets / "share").mkdir()
        (self.assets / "share/empty").touch()
        self.manifest = {"schema": 1, "artifact": "office_resources", "source_commit": LOCK["commit"],
                         "source_patches": prepare.source_patches(LOCK), "files": [
            {"path": name, "size": (self.assets / name).stat().st_size,
             "sha256": resources.digest(self.assets / name)} for name in ("office/licenses/LICENSE", "share/empty")]}
        self.write_manifest()
        self.aar = self.root / "player.aar"
        with zipfile.ZipFile(self.aar, "w") as archive:
            archive.writestr("jni/arm64-v8a/libc++_shared.so", b"unique player runtime")
        self.metadata = {name: {"needed": set(), "imports": set(), "exports": set(), "load_alignments": [16384]}
                         for name in LOCK["native_outputs"]}
        self.metadata["liblo-native-code.so"].update(
            needed={"libc++_shared.so", "libnss3.so"}, imports={"cxx@ABI", "nss"}, exports=set(native.BOOTSTRAP_SYMBOLS))
        self.metadata["libc++_shared.so"]["exports"] = {"cxx@ABI"}
        self.metadata["libnss3.so"]["exports"] = {"nss"}

    def write_manifest(self):
        (self.assets / "office/manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")

    def audit(self):
        with mock.patch.object(native, "inspect_elf", side_effect=lambda path, *_: copy.deepcopy(self.metadata[path.name])):
            return native.audit_closure(self.libraries, Path("readelf"), self.root / "26", LOCK)

    def generate(self, verify=lambda: None):
        with mock.patch.object(native, "inspect_elf", side_effect=lambda path, *_: copy.deepcopy(self.metadata[path.name])):
            return native.generate(self.source, self.resources, self.aar, Path("readelf"), self.root / "26",
                                   self.output, LOCK, verify)

    def test_versioned_symbols_do_not_confuse_weak_or_local_symbols(self):
        incoming, outgoing = native.symbols("""
  1: 0000000000000000 0 FUNC GLOBAL DEFAULT UND require@ABI (2)
  2: 0000000000000000 0 FUNC WEAK DEFAULT UND optional
  3: 0000000000000010 4 FUNC GLOBAL DEFAULT 3 default@@ABI
  4: 0000000000000014 4 FUNC GLOBAL DEFAULT 3 old@ABI
  5: 0000000000000018 4 FUNC LOCAL DEFAULT 3 private
  6: 000000000000001c 4 FUNC GLOBAL HIDDEN 3 hidden
""")
        self.assertEqual({"require@ABI"}, incoming)
        self.assertEqual({"default", "default@ABI", "old@ABI"}, outgoing)

    def test_success_binds_resources_and_uses_only_player_runtime(self):
        result = self.generate()
        self.assertEqual(resources.digest(self.assets / "office/manifest.json"), result["resource_manifest_sha256"])
        self.assertFalse(result["device_verified"])
        self.assertFalse((self.output / "jniLibs/arm64-v8a/libc++_shared.so").exists())
        self.assertFalse((self.output / "libc++_shared.so").exists())
        self.assertEqual(13, len(list((self.output / "jniLibs/arm64-v8a").glob("*.so"))))
        row = next(row for row in result["libraries"] if row["path"] == "libc++_shared.so")
        import hashlib
        self.assertEqual(hashlib.sha256(b"unique player runtime").hexdigest(), row["sha256"])
        self.assertEqual(b"", (self.output / "assets/share/empty").read_bytes())

    def test_missing_cxx_symbol_or_wrong_version_fails_without_output(self):
        self.metadata["libc++_shared.so"]["exports"] = {"cxx@OTHER"}
        with self.assertRaisesRegex(prepare.BuildInputError, "强引用"):
            self.generate()
        self.assertFalse(self.output.exists())
        self.assertEqual([], list(self.root.glob(".office-native-*")))

    def test_unlinked_library_cannot_supply_missing_symbols(self):
        self.metadata["libnss3.so"]["exports"] = set()
        self.metadata["libnssckbi.so"]["exports"] = {"nss"}
        with self.assertRaisesRegex(prepare.BuildInputError, "强引用"):
            self.audit()

    def test_unknown_dependency_and_missing_bootstrap_fail(self):
        core = self.metadata["liblo-native-code.so"]
        core["needed"].add("libunexpected.so")
        with self.assertRaisesRegex(prepare.BuildInputError, "未声明"):
            self.audit()
        core["needed"].remove("libunexpected.so")
        core["exports"].remove("libreofficekit_initialize")
        with self.assertRaisesRegex(prepare.BuildInputError, "bootstrap"):
            self.audit()

    def test_corrupt_resource_source_and_existing_output_are_rejected(self):
        (self.assets / "office/licenses/LICENSE").write_bytes(b"changed")
        with self.assertRaisesRegex(prepare.BuildInputError, "摘要"):
            self.generate()
        self.assertFalse(self.output.exists())
        self.output.mkdir()
        sentinel = self.output / "user-content"
        sentinel.write_bytes(b"keep")
        with self.assertRaisesRegex(prepare.BuildInputError, "新目录"):
            self.generate()
        self.assertEqual(b"keep", sentinel.read_bytes())

    def test_failed_final_verification_cleans_only_own_staging(self):
        untouched = self.root / ".office-native-user"
        untouched.mkdir()
        verification = mock.Mock(side_effect=[None, prepare.BuildInputError("source changed")])
        with self.assertRaisesRegex(prepare.BuildInputError, "source changed"):
            self.generate(verification)
        self.assertFalse(self.output.exists())
        self.assertEqual([untouched], list(self.root.glob(".office-native-*")))

    def test_duplicate_or_traversal_resources_never_publish(self):
        for name in ("../outside", "/absolute", "share/../outside", "office/licenses/LICENSE"):
            with self.subTest(name=name):
                extra = dict(self.manifest["files"][0], path=name)
                self.manifest["files"].append(extra)
                self.write_manifest()
                with self.assertRaises(prepare.BuildInputError):
                    self.generate()
                self.assertFalse(self.output.exists())
                self.manifest["files"].pop()

    def write_apk(self, compressed=None, duplicate_cpp=False):
        apk = self.root / "candidate.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            for path in (self.output / "assets").rglob("*"):
                if path.is_file():
                    name = "assets/" + path.relative_to(self.output / "assets").as_posix()
                    archive.write(path, name, compress_type=zipfile.ZIP_DEFLATED if name == compressed else zipfile.ZIP_STORED)
            for path in (self.output / "jniLibs/arm64-v8a").glob("*.so"):
                archive.write(path, f"lib/arm64-v8a/{path.name}")
            archive.writestr("lib/arm64-v8a/libc++_shared.so", b"unique player runtime")
            if duplicate_cpp:
                archive.writestr("lib/other-abi/libc++_shared.so", b"unique player runtime")
        return apk

    def test_final_apk_checks_actual_bytes_compression_and_unique_runtime(self):
        self.generate()
        # resource fixture also records the split used by runtime extraction.
        manifest_path = self.output / "assets/office/manifest.json"
        manifest = json.loads(manifest_path.read_text())
        for row in manifest["files"]:
            row["unpack"] = False
        manifest_path.write_text(json.dumps(manifest))
        native_path = self.output / "assets/office/native-manifest.json"
        binding = json.loads(native_path.read_text())
        binding["resource_manifest_sha256"] = resources.digest(manifest_path)
        native_path.write_text(json.dumps(binding))
        result = audit_apk.audit(self.write_apk(), self.output, LOCK)
        self.assertEqual(14, result["office_libraries"])
        apk = self.write_apk()
        with zipfile.ZipFile(apk, "a") as archive:
            archive.writestr("assets/program/unexpected", b"conflicting source set")
        with self.assertRaisesRegex(ValueError, "namespace"):
            audit_apk.audit(apk, self.output, LOCK)
        with self.assertRaisesRegex(ValueError, "compression"):
            audit_apk.audit(self.write_apk(compressed="assets/office/licenses/LICENSE"), self.output, LOCK)
        with self.assertRaisesRegex(ValueError, "unique"):
            audit_apk.audit(self.write_apk(duplicate_cpp=True), self.output, LOCK)
        (self.output / "jniLibs/arm64-v8a/libnss3.so").write_bytes(b"tampered")
        with self.assertRaises(ValueError):
            audit_apk.audit(self.write_apk(), self.output, LOCK)
