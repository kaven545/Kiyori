"""样本输入的对象/公式/关系回归；不冒充 native 渲染或往返验收。"""
from __future__ import annotations

import hashlib
import importlib.util
import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile

from tools.office_native_build.samples import generate, canonical_zip


@unittest.skipUnless(all(importlib.util.find_spec(name) for name in ("docx", "openpyxl", "pptx", "PIL")),
                     "optional sample SDKs are not installed; see office_native_build/README.md")
class OfficeSamplesTest(unittest.TestCase):
    def test_objects_formulas_and_source_identities(self):
        from docx import Document
        from openpyxl import load_workbook
        from pptx import Presentation
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / "samples"
            manifest = generate(root)
            self.assertFalse(manifest["engine_verified"])
            self.assertFalse(manifest["device_verified"])
            for name, metadata in manifest["cases"].items():
                data = (root / name).read_bytes()
                self.assertEqual(metadata["sha256"], hashlib.sha256(data).hexdigest())
                with zipfile.ZipFile(root / name) as archive:
                    self.assertIsNone(archive.testzip())
                    for part in archive.namelist():
                        if part.endswith((".xml", ".rels")):
                            ET.fromstring(archive.read(part))
            document = Document(root / "layout.docx")
            self.assertEqual(1, len(document.tables))
            self.assertEqual(1, len(document.inline_shapes))
            self.assertEqual("合并标题", document.tables[0].cell(0, 2).text)
            self.assertIn("HEADER", document.sections[0].header.paragraphs[0].text)
            book = load_workbook(root / "formulas.xlsx")
            self.assertEqual(["明细 中文", "汇总😀"], book.sheetnames)
            self.assertEqual("=SUM(D2:D3)", book.worksheets[0]["D4"].value)
            self.assertEqual("='明细 中文'!D4", book.worksheets[1]["B1"].value)
            self.assertEqual("=1/0", book.worksheets[0]["B8"].value)
            self.assertIn("A10:D10", book.worksheets[0].merged_cells)
            self.assertEqual(1, len(book.worksheets[0]._charts))
            self.assertEqual(1, len(book.worksheets[0]._images))
            book.close()
            deck = Presentation(root / "objects.pptx")
            self.assertEqual(3, len(deck.slides))
            self.assertEqual(1, sum(shape.has_chart for slide in deck.slides for shape in slide.shapes))
            self.assertEqual(1, sum(shape.has_table for slide in deck.slides for shape in slide.shapes))
            self.assertTrue(all("备注" in slide.notes_slide.notes_text_frame.text for slide in deck.slides))

    def test_existing_evidence_directory_is_never_overwritten(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            marker = root / "user-evidence.txt"
            marker.write_text("preserve", encoding="utf-8")
            with self.assertRaises(FileExistsError):
                generate(root)
            self.assertEqual("preserve", marker.read_text(encoding="utf-8"))
            self.assertEqual([marker], list(root.iterdir()))

    def test_samples_and_nested_chart_workbooks_are_reproducible(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            first = generate(root / "a")
            second = generate(root / "b")
            self.assertEqual(first, second)
            for name in first["cases"]:
                data = (root / "a" / name).read_bytes()
                self.assertEqual(data, canonical_zip(data))


if __name__ == "__main__":
    unittest.main()
