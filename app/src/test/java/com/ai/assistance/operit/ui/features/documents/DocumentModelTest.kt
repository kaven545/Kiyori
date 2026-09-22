package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentModelTest {
    @Test fun `code and office formats do not share an editable model`() {
        assertEquals(DocumentKind.CODE, DocumentKind.detect("FILE.PY"))
        assertEquals(DocumentKind.MARKDOWN, DocumentKind.detect("README.md"))
        assertEquals(DocumentKind.CODE, DocumentKind.detect(".env"))
        assertFalse(DocumentKind.DOCX.editable)
        assertNull(DocumentKind.detect("unknown.exe"))
    }

    @Test fun `chapter splitting preserves every character and surrogate pair`() {
        val text = "第一章 开始\r\n" + "😀".repeat(16000) + "\n第二章 继续\n最后一行"
        val sections = documentTextSections(text)
        assertEquals(text, sections.joinToString("") { it.text })
        assertTrue(sections.all { it.text.length <= 24000 && !it.text.last().isHighSurrogate() })
        assertTrue(sections.any { it.title == "第二章 继续" })
    }

    @Test fun `decode rejects malformed UTF8 and binary without lossy replacement`() {
        expectFailure { decodeDocumentText(byteArrayOf(0xc3.toByte(), 0x28)) }
        expectFailure { decodeDocumentText(byteArrayOf(0x61, 0)) }
        assertEquals("中文", decodeDocumentText("\uFEFF中文".toByteArray()))
    }

    /**
     * 编辑上限不再由纯文本校验决定：TXT 取消大小门槛后，只剩二进制与控制字符必须拒绝；
     * 代码与 Markdown 的 1 MiB 预算改由 WorkspaceDocument.editable 与 update 承担。
     */
    @Test fun `editable validation rejects binary while revision binds identity version and source`() {
        validateEditableText("中".repeat(DOCUMENT_EDIT_LIMIT / 2))
        expectFailure { validateEditableText("a\u0000b") }
        val patch = DocumentRevision("a", 4, "old", "new")
        assertEquals("new", patch.applyTo("a", 4, "old"))
        expectFailure { patch.applyTo("b", 4, "old") }
        expectFailure { patch.applyTo("a", 5, "old") }
        expectFailure { patch.applyTo("a", 4, "changed") }
    }

    @Test fun `bounded stream rejects overflow without returning a prefix`() {
        assertArrayEquals(byteArrayOf(1, 2), readBounded(byteArrayOf(1, 2).inputStream(), 2))
        expectFailure { readBounded(byteArrayOf(1, 2, 3).inputStream(), 2) }
    }

    @Test fun `EPUB follows spine rather than alphabetical filenames and never includes scripts`() {
        archive(mapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>",
            "OPS/book.opf" to "<package><manifest><item id='a' href='a.xhtml' media-type='application/xhtml+xml'/><item id='z' href='z.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='z'/><itemref idref='a'/></spine></package>",
            "OPS/a.xhtml" to "<html><body><h1>Second</h1><p>two</p></body></html>",
            "OPS/z.xhtml" to "<html><body><h1>First</h1><script>forbidden</script><p>one</p><img src='https://example.invalid/tracker'/></body></html>",
        )) { file ->
            val content = DocumentArchiveReader(file).use { it.read(DocumentKind.EPUB) }
            assertEquals(listOf("First", "Second"), content.sections.map { it.title })
            assertFalse(content.sections.joinToString { it.text }.contains("forbidden"))
        }
    }

    @Test fun `archive traversal and XML declarations are rejected`() {
        archive(mapOf("../outside" to "secret")) { file -> expectFailure { DocumentArchiveReader(file).close() } }
        archive(mapOf("word/document.xml" to "<!DOCTYPE x [<!ENTITY leak SYSTEM 'file:///secret'>]><document>&leak;</document>")) { file ->
            expectFailure { DocumentArchiveReader(file).use { it.read(DocumentKind.DOCX) } }
        }
    }

    @Test fun `EPUB external spine references are rejected rather than fetched`() {
        archive(mapOf(
            "META-INF/container.xml" to "<container><rootfile full-path='book.opf'/></container>",
            "book.opf" to "<package><manifest><item id='remote' href='https://example.invalid/chapter' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='remote'/></spine></package>",
        )) { file -> expectFailure { DocumentArchiveReader(file).use { it.read(DocumentKind.EPUB) } } }
    }

    @Test fun `presentation follows actual relationship ordering`() {
        archive(mapOf(
            "ppt/presentation.xml" to "<p:presentation><p:sldIdLst><p:sldId r:id='r2'/><p:sldId r:id='r1'/></p:sldIdLst></p:presentation>",
            "ppt/_rels/presentation.xml.rels" to "<Relationships><Relationship Id='r1' Target='slides/slide1.xml'/><Relationship Id='r2' Target='slides/slide2.xml'/></Relationships>",
            "ppt/slides/slide1.xml" to "<p:sld><a:p><a:r><a:t>one</a:t></a:r></a:p></p:sld>",
            "ppt/slides/slide2.xml" to "<p:sld><a:p><a:r><a:t>two</a:t></a:r></a:p></p:sld>",
        )) { file -> assertEquals(listOf("two", "one"), DocumentArchiveReader(file).use { it.read(DocumentKind.PPTX) }.sections.map { it.text }) }
    }

    @Test fun `spreadsheet preserves sparse cell coordinates and distinguishes formula cache`() {
        archive(mapOf(
            "xl/workbook.xml" to "<workbook><sheets><sheet name='Data' r:id='r1'/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id='r1' Target='worksheets/sheet1.xml'/></Relationships>",
            "xl/sharedStrings.xml" to "<sst><si><t>hello</t></si></sst>",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData><row r='8'><c r='A8' t='s'><v>0</v></c><c r='Z8'><f>SUM(A1:A7)</f><v>42</v></c></row></sheetData></worksheet>",
        )) { file ->
            val text = DocumentArchiveReader(file).use { it.read(DocumentKind.XLSX) }.sections.single().text
            assertTrue(text.contains("A8: hello")); assertTrue(text.contains("Z8: 42")); assertTrue(text.contains("缓存值未重算"))
        }
    }

    @Test fun `repeated shared strings cannot amplify spreadsheet beyond rendered text budget`() {
        archive(mapOf(
            "xl/workbook.xml" to "<workbook><sheet name='Data' r:id='r1'/></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id='r1' Target='worksheets/sheet1.xml'/></Relationships>",
            "xl/sharedStrings.xml" to "<sst><si><t>${"a".repeat(80)}</t></si></sst>",
            "xl/worksheets/sheet1.xml" to "<worksheet><row><c r='A1' t='s'><v>0</v></c><c r='B1' t='s'><v>0</v></c></row></worksheet>",
        )) { file ->
            expectFailure { DocumentArchiveReader(file, textLimit = 128).use { it.read(DocumentKind.XLSX) } }
            assertTrue(DocumentArchiveReader(file, textLimit = 256).use { it.read(DocumentKind.XLSX) }.sections.single().text.contains("B1:"))
        }
    }

    private fun archive(entries: Map<String, String>, block: (File) -> Unit) {
        val file = File.createTempFile("document-test-", ".zip")
        try {
            ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path)); zip.write(content.toByteArray()); zip.closeEntry()
            } }
            block(file)
        } finally { file.delete() }
    }

    private fun expectFailure(block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch (expected: Exception) { assertNotNull(expected) }
    }
}
