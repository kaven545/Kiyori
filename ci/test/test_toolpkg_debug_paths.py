"""Debug packaging must not read host files via manifest paths or links."""
import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

SCRIPT = Path(__file__).resolve().parents[2] / "tools/toolpkg/debug_toolpkg.py"
SPEC = importlib.util.spec_from_file_location("debug_toolpkg", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = MODULE
SPEC.loader.exec_module(MODULE)


class DebugPathsTest(unittest.TestCase):
    def test_manifest_rejects_host_paths(self):
        for main in ("../private.js", "/private.js", "C:/private.js", "C:private.js", "a/../../b", "."):
            with self.subTest(main=main), self.assertRaises(MODULE.ToolPkgDebugError):
                MODULE.parse_manifest_text(json.dumps({"toolpkg_id": "test", "main": main}), Path("manifest.json"))

    def test_root_manifest_is_required(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory) / "nested.toolpkg"
            with zipfile.ZipFile(archive, "w") as output:
                output.writestr("nested/manifest.json", '{"toolpkg_id":"test","main":"main.js"}')
                output.writestr("main.js", "code")
            with self.assertRaisesRegex(MODULE.ToolPkgDebugError, "root manifest"):
                MODULE.load_manifest_from_archive(archive)

    def test_valid_nested_main_roundtrips(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "dist").mkdir()
            (root / "dist/main.js").write_text("code", encoding="utf-8")
            (root / "manifest.json").write_text('{"toolpkg_id":"test","main":"dist/main.js"}', encoding="utf-8")
            source = MODULE.resolve_source(str(root))
            archive = MODULE.build_temp_archive(source)
            self.addCleanup(MODULE.shutil.rmtree, archive.parent)
            self.assertEqual(MODULE.load_manifest_from_archive(archive), ("test", "dist/main.js"))

    def test_file_link_cannot_leak_outside_data(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "package"
            package.mkdir()
            (root / "private.txt").write_text("private", encoding="utf-8")
            (package / "linked.txt").symlink_to(root / "private.txt")
            with self.assertRaisesRegex(MODULE.ToolPkgDebugError, "linked entry"):
                MODULE.iter_folder_files(package)

    def test_failed_archive_does_not_leave_temporary_directory(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "package"
            package.mkdir()
            (package / "main.js").write_text("code", encoding="utf-8")
            output = root / "temporary"
            output.mkdir()
            source = MODULE.ToolPkgSource("folder", package, "test", "main.js")
            with patch.object(MODULE.tempfile, "mkdtemp", return_value=str(output)), \
                 patch.object(MODULE.zipfile.ZipFile, "write", side_effect=OSError("disk full")):
                with self.assertRaisesRegex(OSError, "disk full"):
                    MODULE.build_temp_archive(source)
            self.assertFalse(output.exists())

    def test_linked_directory_is_rejected_before_traversal(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "package"
            package.mkdir()
            external = root / "external"
            external.mkdir()
            (package / "linked").symlink_to(external, target_is_directory=True)
            with self.assertRaisesRegex(MODULE.ToolPkgDebugError, "linked entry"):
                MODULE.iter_folder_files(package)


if __name__ == "__main__":
    unittest.main()
