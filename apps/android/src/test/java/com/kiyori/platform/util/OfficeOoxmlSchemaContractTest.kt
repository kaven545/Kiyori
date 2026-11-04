package com.kiyori.platform.util

import android.app.Application
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OfficeOoxmlSchemaContractTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun schemaEnumHasItsRequiredNestHost() {
        // lite 6.0.0 中该枚举存在而宿主缺失，JVM 载入宿主和 Android D8 均失败。
        val host = Class.forName("org.openxmlformats.schemas.presentationml.x2006.main.STTLTriggerEvent")
        val member = Class.forName("${host.name}\$Enum")
        assertEquals(host, member.nestHost)
    }

    @Test fun docxRoundTripPreservesChineseTextThroughTheProductionExtractor() {
        val source = temporary.newFile("source.docx")
        val target = temporary.newFile("result.txt")
        XWPFDocument().use { document ->
            document.createParagraph().createRun().setText("文档转换回归 Kiyori")
            source.outputStream().use(document::write)
        }
        assertTrue(DocumentConversionUtil.extractTextFromDocx(source, target))
        assertEquals("文档转换回归 Kiyori", target.readText().trim())
    }

    @Test fun xlsxRoundTripPreservesValuesAndEscapingThroughTheProductionConverter() {
        val source = temporary.newFile("source.xlsx")
        val target = temporary.newFile("result.html")
        XSSFWorkbook().use { workbook ->
            val row = workbook.createSheet("工作表").createRow(0)
            row.createCell(0).setCellValue("<Kiyori & 测试>")
            row.createCell(1).setCellValue(42.0)
            source.outputStream().use(workbook::write)
        }
        assertTrue(DocumentConversionUtil.convertSpreadsheetToHtml(source, target))
        val html = target.readText()
        assertTrue(html.contains("&lt;Kiyori &amp; 测试&gt;"))
        assertTrue(html.contains(">42</td>"))
    }
}
