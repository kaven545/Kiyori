"""Inventory tools must include the terminal at its actual module path."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/design"))
import icon_inventory
import color_inventory
import page_inventory


class DesignInventoryPathsTest(unittest.TestCase):
    def test_page_inventory_includes_reader_and_excludes_test_and_build_sources(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            paths = ["apps/android/src/main/java/App.kt", "libraries/reader/app/src/main/java/Reader.kt",
                     "libraries/reader/app/src/test/java/Test.kt", "build/android/generated/Generated.kt"]
            for relative in paths:
                path = root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("package test\n@Composable\nfun ExamplePage() {}\n", encoding="utf-8")
            with patch.object(page_inventory.subprocess, "check_output", return_value="\0".join(paths).encode()):
                rows = page_inventory.inventory(root)
            self.assertEqual([row[2] for row in rows], paths[:2])
            self.assertEqual({row[-1] for row in rows}, {"review_pending"})

    def test_both_inventories_visit_the_terminal_submodule(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            terminal = root / "libraries/terminal"
            source = terminal / "src/main/java/Test.kt"
            source.parent.mkdir(parents=True)
            (terminal / ".git").write_text("gitdir: test", encoding="utf-8")
            source.write_text("val icon = Icons.Default.Add\nval color = Color(0xFF123456)\n", encoding="utf-8")

            def tracked(path, include_new=True):
                return ["src/main/java/Test.kt"] if path == terminal else []

            with patch.object(icon_inventory, "ROOT", root), \
                 patch.object(icon_inventory, "tracked_files", side_effect=tracked):
                icons = icon_inventory.inventory({"Add": "NEUTRAL"})
            self.assertEqual(icons[0][2], "libraries/terminal/src/main/java/Test.kt")
            with patch.object(color_inventory, "ROOT", root), \
                 patch.object(color_inventory, "tracked_files", side_effect=tracked):
                _, colors, _ = color_inventory.reports()
            self.assertEqual(colors[0][0], "libraries/terminal/src/main/java/Test.kt")
            self.assertEqual(colors[0][3], "terminal_owner")


if __name__ == "__main__":
    unittest.main()
