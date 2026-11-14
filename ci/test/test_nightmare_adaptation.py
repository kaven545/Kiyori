"""Verify reviewed source adaptations without changing the pinned upstream input."""
from __future__ import annotations

import importlib.util
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("nightmare_ui_adaptation", ROOT / "tools/nightmare_mobile/ui_adaptation.py")
assert SPEC and SPEC.loader
ADAPTATION = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(ADAPTATION)
UPSTREAM = ROOT / "libraries/nightmare/upstream/app/src/main"


class NightmareResourceAdaptationTest(unittest.TestCase):
    def test_percent_hint_is_literal_in_every_locale(self) -> None:
        for path in (UPSTREAM / "res").glob("values*/strings.xml"):
            with self.subTest(locale=path.parent.name):
                root = ET.fromstring(ADAPTATION.adapt_values(path, path.read_text(encoding="utf-8")))
                for name in ("wan_stream_hint", "dit_spectrum_hint"):
                    hint = root.find(f"string[@name='{name}']")
                    if hint is not None:
                        self.assertEqual("false", hint.get("formatted"))
                        self.assertIsNotNone(hint.text)
                self.assertIn("30%", root.find("string[@name='wan_stream_hint']").text)

    def test_russian_plural_one_displays_the_actual_count(self) -> None:
        path = UPSTREAM / "res/values-ru/strings.xml"
        root = ET.fromstring(ADAPTATION.adapt_values(path, path.read_text(encoding="utf-8")))
        # Russian one also includes 21 and 31; the caller supplies the same numeric format argument.
        for name in ("results_share_count", "results_share_images", "results_share_workflows"):
            plural = root.find(f"plurals[@name='{name}']")
            self.assertIsNotNone(plural)
            for item in plural:
                self.assertIn("%1$d", item.text)

    def test_resource_callbacks_observe_current_configuration(self) -> None:
        for name in ("LoraPicker.kt", "MaskWindow.kt", "NodeInspector.kt"):
            path = UPSTREAM / "java/com/abrah/nightmare/canvas" / name
            text = ADAPTATION.adapt(path, path.read_text(encoding="utf-8"))
            self.assertIn("LocalResources.current", text)
            if name == "NodeInspector.kt":
                self.assertNotIn("ctxRes = LocalContext.current", text)
            else:
                variable = "ctx" if name == "LoraPicker.kt" else "context"
                self.assertNotIn(f"{variable}.getString(", text)

    def test_csv_bom_removal_preserves_escaped_character(self) -> None:
        path = UPSTREAM / "java/com/abrah/nightmare/TagDictionary.kt"
        text = ADAPTATION.adapt(path, path.read_text(encoding="utf-8"))
        self.assertNotIn("\ufeff", text)
        self.assertEqual(2, text.count('removePrefix("\\uFEFF")'))


if __name__ == "__main__":
    unittest.main()
