#!/usr/bin/env python3
"""生成公开、无用户数据的办公验收输入；结构完整不代表 LOK 或设备验收通过。"""
from __future__ import annotations

import argparse
import hashlib
import importlib.metadata
import io
import json
import re
from datetime import datetime
from pathlib import Path
import zipfile

FIXED_TIME = datetime(2026, 9, 18, 0, 0, 0)


def canonical_zip(data: bytes) -> bytes:
    """冻结 ZIP 元数据，包含 PPTX 图表的嵌入工作簿，以便核对样本身份。"""
    target = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as source, zipfile.ZipFile(target, "w") as result:
        for name in sorted(source.namelist()):
            content = source.read(name)
            if name == "docProps/core.xml":
                # openpyxl 在 save 时更新 modified；规范化仅影响本生成器创建的验收文件元数据。
                content = re.sub(rb"(<dcterms:(?:created|modified)[^>]*>)[^<]*(</dcterms:(?:created|modified)>)",
                                 rb"\g<1>2026-09-18T00:00:00Z\g<2>", content)
            if name.endswith(".xlsx"):
                content = canonical_zip(content)
            info = zipfile.ZipInfo(name, (2026, 9, 18, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            result.writestr(info, content)
    return target.getvalue()


def make_image(path: Path) -> None:
    from PIL import Image, ImageDraw
    image = Image.new("RGBA", (600, 240), (255, 255, 255, 255))
    drawing = ImageDraw.Draw(image)
    drawing.rectangle((20, 20, 190, 220), fill=(220, 50, 50, 255))
    drawing.ellipse((210, 20, 390, 220), fill=(40, 140, 70, 255))
    drawing.polygon(((410, 220), (580, 220), (495, 20)), fill=(35, 90, 210, 128))
    image.save(path)


def make_docx(path: Path, image: Path) -> dict:
    from docx import Document
    from docx.oxml import OxmlElement
    from docx.oxml.ns import qn
    from docx.shared import Cm, Pt, RGBColor
    document = Document()
    document.core_properties.created = FIXED_TIME
    document.core_properties.modified = FIXED_TIME
    section = document.sections[0]
    section.page_width, section.page_height = Cm(21), Cm(29.7)
    section.top_margin = section.bottom_margin = Cm(2)
    section.left_margin = section.right_margin = Cm(2.2)
    style = document.styles["Normal"]
    style.font.name, style.font.size = "Liberation Sans", Pt(12)
    style.element.get_or_add_rPr().get_or_add_rFonts().set(qn("w:eastAsia"), "Noto Sans CJK SC")
    section.header.paragraphs[0].text = "Kiyori · 布局验收 HEADER"
    footer = section.footer.paragraphs[0]
    footer.add_run("PAGE ")
    field = OxmlElement("w:fldSimple")
    field.set(qn("w:instr"), "PAGE")
    footer._p.append(field)
    document.add_heading("中文与 English 混排", 0)
    paragraph = document.add_paragraph("第一段：标点、数字 2026 与中文应保持完整。")
    run = paragraph.add_run(" Bold / 蓝色")
    run.bold = True
    run.font.color.rgb = RGBColor.from_string("245AD2")
    paragraph.paragraph_format.line_spacing = 1.5
    paragraph.paragraph_format.first_line_indent = Cm(.8)
    table = document.add_table(rows=3, cols=3)
    table.style = "Table Grid"
    table.cell(0, 0).merge(table.cell(0, 2)).text = "合并标题"
    for row, values in zip(table.rows[1:], (("名称", "数量", "备注"), ("项目 A", "12", "保留边框"))):
        for cell, value in zip(row.cells, values):
            cell.text = value
    document.add_picture(str(image), width=Cm(12))
    document.add_paragraph("红矩形、绿圆形、半透明蓝三角应保持位置与比例。")
    document.add_page_break()
    document.add_heading("第二页 · Explicit page break", 1)
    for text in ("第一项", "Second item", "第三项：中文输入测试位置"):
        document.add_paragraph(text, style="List Bullet")
    run = document.add_paragraph("字体替代观察：").add_run("宋体 SimSun missing-font probe")
    run.font.name = "SimSun"
    run._element.get_or_add_rPr().get_or_add_rFonts().set(qn("w:eastAsia"), "SimSun")
    document.save(path)
    return {"explicit_pages": 2, "paper_mm": [210, 297], "tables": 1, "images": 1,
            "header": "Kiyori · 布局验收 HEADER", "footer_field": "PAGE",
            "font_probe": ["Liberation Sans", "Noto Sans CJK SC", "SimSun"],
            "observe": ["页眉页脚和页码", "第二页前强制分页", "合并表格与边框", "彩色及半透明图像", "列表与字体替代"]}


def make_xlsx(path: Path, image: Path) -> dict:
    from openpyxl import Workbook
    from openpyxl.chart import BarChart, Reference
    from openpyxl.drawing.image import Image
    from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
    from openpyxl.workbook.properties import CalcProperties
    book = Workbook()
    book.properties.created = book.properties.modified = FIXED_TIME
    book.calculation = CalcProperties(calcId=191029, fullCalcOnLoad=True)
    sheet = book.active
    sheet.title = "明细 中文"
    sheet.append(("项目", "数量", "单价", "金额"))
    sheet.append(("A", 2, 12.5, "=B2*C2"))
    sheet.append(("B", 3, 20, "=B3*C3"))
    sheet.append(("合计", None, None, "=SUM(D2:D3)"))
    sheet["A6"] = "日期"; sheet["B6"] = datetime(2026, 9, 18)
    sheet["B6"].number_format = "yyyy-mm-dd"
    sheet["A7"] = "百分比"; sheet["B7"] = .125; sheet["B7"].number_format = "0.0%"
    sheet["A8"] = "错误值"; sheet["B8"] = "=1/0"
    sheet.merge_cells("A10:D10"); sheet["A10"] = "合并单元格 · 不应拆散"
    for row in sheet.iter_rows(min_row=1, max_row=4, max_col=4):
        for cell in row:
            cell.border = Border(*(Side(style="thin", color="445566") for _ in range(4)))
            cell.alignment = Alignment(horizontal="center", vertical="center")
    for cell in sheet[1]:
        cell.font = Font(bold=True, color="FFFFFF")
        cell.fill = PatternFill("solid", fgColor="245AD2")
    for cell in ("C2", "C3", "D2", "D3", "D4"):
        sheet[cell].number_format = "#,##0.00"
    for column in "ABCD": sheet.column_dimensions[column].width = 20
    sheet.row_dimensions[1].height = 30
    sheet.freeze_panes = "B2"
    chart = BarChart(); chart.title = "数量对照"
    chart.add_data(Reference(sheet, min_col=2, min_row=1, max_row=3), titles_from_data=True)
    chart.set_categories(Reference(sheet, min_col=1, min_row=2, max_row=3))
    sheet.add_chart(chart, "F2")
    picture = Image(str(image)); picture.width = 300; picture.height = 120
    sheet.add_image(picture, "A12")
    sheet.print_area = "A1:L20"; sheet.print_title_rows = "1:1"
    sheet.page_setup.orientation = "landscape"; sheet.page_setup.paperSize = sheet.PAPERSIZE_A4
    sheet.page_setup.fitToWidth = 1; sheet.page_setup.fitToHeight = 0
    second = book.create_sheet("汇总😀")
    second.append(("来自明细的总额", "='明细 中文'!D4"))
    second.column_dimensions["A"].width = 28
    book.save(path)
    return {"sheets": ["明细 中文", "汇总😀"], "computed_after_engine_load": {"D2": 25, "D3": 60, "D4": 85, "B8": "#DIV/0!"},
            "stored_formula": "='明细 中文'!D4", "merged": "A10:D10", "charts": 1, "images": 1,
            "observe": ["真实二维单元格", "日期2026-09-18与12.5%", "公式重算与错误值", "图表和图像", "两工作表不等于两打印页"]}


def make_pptx(path: Path, image: Path) -> dict:
    from pptx import Presentation
    from pptx.chart.data import CategoryChartData
    from pptx.enum.chart import XL_CHART_TYPE
    from pptx.enum.shapes import MSO_SHAPE
    from pptx.dml.color import RGBColor
    from pptx.util import Inches
    deck = Presentation()
    deck.core_properties.created = deck.core_properties.modified = FIXED_TIME
    deck.slide_width, deck.slide_height = Inches(13.333333), Inches(7.5)
    slide = deck.slides.add_slide(deck.slide_layouts[0])
    slide.shapes.title.text = "Kiyori · 中文演示"
    slide.placeholders[1].text = "主题与母版继承 / 16:9"
    slide.notes_slide.notes_text_frame.text = "备注一：验收时应保留此备注。"
    slide = deck.slides.add_slide(deck.slide_layouts[5])
    slide.shapes.title.text = "图片、形状和表格"
    slide.shapes.add_picture(str(image), Inches(.6), Inches(1.8), width=Inches(6))
    shape = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, Inches(7.2), Inches(1.8), Inches(4.5), Inches(1.2))
    shape.text = "对象文字 · Editable later"
    shape.fill.solid(); shape.fill.fore_color.rgb = RGBColor(36, 90, 210)
    table = slide.shapes.add_table(3, 2, Inches(7.2), Inches(3.5), Inches(4.5), Inches(2)).table
    for row, values in enumerate((("项目", "数量"), ("Alpha", "12"), ("中文", "24"))):
        for column, value in enumerate(values): table.cell(row, column).text = value
    slide.notes_slide.notes_text_frame.text = "备注二：图片比例、形状圆角、表格边界。"
    slide = deck.slides.add_slide(deck.slide_layouts[5])
    slide.shapes.title.text = "真实图表"
    data = CategoryChartData(); data.categories = ["一月", "二月", "三月"]; data.add_series("数量", (12, 24, 18))
    slide.shapes.add_chart(XL_CHART_TYPE.COLUMN_CLUSTERED, Inches(1), Inches(1.6), Inches(11), Inches(5), data)
    slide.notes_slide.notes_text_frame.text = "备注三：图表必须是图表对象，不能转换成截图。"
    deck.save(path)
    return {"slides": 3, "aspect": "16:9", "images": 1, "tables": 1, "charts": 1, "notes": 3,
            "observe": ["主题/母版与标题", "图像及形状坐标", "表格边界", "原生图表", "备注保留"]}


def generate(output: Path) -> dict:
    # 不覆盖已有样本或验收证据；失败时保留不含完成清单的目录供定位。
    output.mkdir(parents=True, exist_ok=False)
    image = output / "color-shapes.png"
    make_image(image)
    cases = {}
    for name, builder in (("layout.docx", make_docx), ("formulas.xlsx", make_xlsx), ("objects.pptx", make_pptx)):
        path = output / name
        expected = builder(path, image)
        path.write_bytes(canonical_zip(path.read_bytes()))
        cases[name] = {"sha256": hashlib.sha256(path.read_bytes()).hexdigest(), "bytes": path.stat().st_size, "expected": expected}
    manifest = {"schema": 1, "purpose": "native_office_acceptance_inputs", "device_verified": False,
                "engine_verified": False, "packages": {name: importlib.metadata.version(name) for name in ("python-docx", "openpyxl", "python-pptx", "Pillow")}, "cases": cases}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    print(json.dumps(generate(args.output), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
