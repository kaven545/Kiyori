package com.kiyori.feature.documents

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeTextIndexTest {
    private val tempDir = Files.createTempDirectory("kiyori-office-index-").toFile()

    @After fun tearDown() { tempDir.deleteRecursively() }

    private fun writeZip(name: String, entries: Map<String, String>): File {
        val file = File(tempDir, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return file
    }

    @Test fun `docx indexer extracts heading outline paragraphs stats and searchable matches`() {
        val docx = writeZip(
            "sample.docx",
            mapOf(
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>第一章 项目总览</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Kiyori 办公渲染引擎支持整页预渲染。</w:t></w:r></w:p>
                        <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>1.1 性能目标</w:t></w:r></w:p>
                        <w:p><w:r><w:t>零白屏流畅滑动体验。</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                """.trimIndent(),
            ),
        )
        val index = DocumentOfficeTextIndexer.build(docx, DocumentKind.DOCX)
        assertEquals(2, index.outline.size)
        assertEquals("第一章 项目总览", index.outline[0].title)
        assertEquals(0, index.outline[0].depth)
        assertEquals(1, index.outline[1].depth)
        assertEquals(4, index.stats.paragraphs)
        assertTrue(index.stats.words > 10)
        val matches = index.search("预渲染")
        assertEquals(1, matches.size)
        assertTrue(matches.single().snippet.contains("预渲染"))
        assertTrue(index.aiContextFor(0, "全文").contains("Kiyori"))
    }

    @Test fun `xlsx indexer extracts sheet cells formulas and exact cell search hits`() {
        val xlsx = writeZip(
            "sample.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="销售汇总" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                """.trimIndent(),
                "xl/_rels/workbook.xml.rels" to """
                    <Relationships>
                      <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                """.trimIndent(),
                "xl/sharedStrings.xml" to """
                    <sst><si><t>季度总营收</t></si></sst>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet><sheetData>
                      <row r="1">
                        <c r="A1" t="s"><v>0</v></c>
                        <c r="B1"><f>SUM(B2:B5)</f><v>128000</v></c>
                      </row>
                    </sheetData></worksheet>
                """.trimIndent(),
            ),
        )
        val index = DocumentOfficeTextIndexer.build(xlsx, DocumentKind.XLSX)
        assertEquals(1, index.sheets.size)
        assertEquals(2, index.stats.cells)
        assertEquals(1, index.stats.formulas)
        val hits = index.search("128000")
        assertEquals(1, hits.size)
        assertEquals(0, hits.single().partIndex)
        assertEquals("B1", hits.single().cellAddress)
        assertTrue(hits.single().locationLabel.contains("销售汇总"))
    }

    @Test fun `pptx indexer extracts slide titles speaker notes and slide index matches`() {
        val pptx = writeZip(
            "sample.pptx",
            mapOf(
                "ppt/presentation.xml" to """
                    <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:sldIdLst><p:sldId id="256" r:id="rId1"/></p:sldIdLst>
                    </p:presentation>
                """.trimIndent(),
                "ppt/_rels/presentation.xml.rels" to """
                    <Relationships><Relationship Id="rId1" Target="slides/slide1.xml"/></Relationships>
                """.trimIndent(),
                "ppt/slides/slide1.xml" to """
                    <p:sld><p:cSld><p:spTree><p:sp><p:txBody>
                      <a:p><a:r><a:t>年度产品路线图</a:t></a:r></a:p>
                      <a:p><a:r><a:t>核心聚焦移动端 Office 体验</a:t></a:r></a:p>
                    </p:txBody></p:sp></p:spTree></p:cSld></p:sld>
                """.trimIndent(),
                "ppt/slides/_rels/slide1.xml.rels" to """
                    <Relationships><Relationship Id="rId2" Target="../notesSlides/notesSlide1.xml"/></Relationships>
                """.trimIndent(),
                "ppt/notesSlides/notesSlide1.xml" to """
                    <p:notes><p:cSld><p:spTree><p:sp><p:txBody>
                      <a:p><a:r><a:t>强调流畅度与零白屏架构</a:t></a:r></a:p>
                    </p:txBody></p:sp></p:spTree></p:cSld></p:notes>
                """.trimIndent(),
            ),
        )
        val index = DocumentOfficeTextIndexer.build(pptx, DocumentKind.PPTX)
        assertEquals(1, index.slides.size)
        assertEquals("年度产品路线图", index.slides.single().title)
        assertEquals("强调流畅度与零白屏架构", index.slides.single().notes)
        assertEquals(1, index.stats.notesSlides)
        val hits = index.search("零白屏")
        assertEquals(1, hits.size)
        assertEquals(0, hits.single().partIndex)
    }

    @Test fun `xml entity declaration is rejected`() {
        val malicious = writeZip("xxe.docx", mapOf("word/document.xml" to "<!DOCTYPE foo><w:document/>"))
        assertThrows(IllegalArgumentException::class.java) {
            DocumentOfficeTextIndexer.build(malicious, DocumentKind.DOCX)
        }
    }
}
