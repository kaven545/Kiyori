"""Inventory tools must include the terminal at its actual module path."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/design"))
import icon_inventory
import color_inventory


class DesignInventoryPathsTest(unittest.TestCase):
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
