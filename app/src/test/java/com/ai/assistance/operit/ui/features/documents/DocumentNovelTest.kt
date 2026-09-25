package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class DocumentNovelTest {
    @Test fun `narrow reading windows preserve asymmetric margins without squeezing text to one glyph`() {
        val layout = documentNovelHorizontalLayout(210f, 100, 90)
        assertEquals(80f, layout.width, .001f)
        assertEquals(100f / 90f, layout.left / layout.right, .001f)
        assertEquals(210f, layout.left + layout.width + layout.right, .001f)
    }

    @Test fun `invalid legacy typography is readable and palette changes do not reposition text`() {
        assertEquals(10, DocumentNovelStyle(lineSpacing = 0).normalized().lineSpacing)
        assertEquals(12, DocumentNovelStyle(textSize = 5).normalized().textSize)
        val base = DocumentNovelStyle()
        assertTrue(base.layoutEquals(base.copy(night = true, preset = 3, pageAnimation = 1,
            narrationSkipSilence = true, narrationStreaming = true)))
        assertFalse(base.layoutEquals(base.copy(right = 40)))
        val restored = DocumentNovelStyle.fromJson(base.copy(narrationSkipSilence = true, narrationStreaming = true).json())
        assertTrue(restored.narrationSkipSilence && restored.narrationStreaming)
    }

    @Test fun `AI chapter joins rendering fragments and honors intra section chapter boundaries`() {
        val sections = listOf(DocumentSection("A", "abcDEF"), DocumentSection("A", "GHIjkl", chapterStart = false))
        val chapters = listOf(DocumentOutlineEntry("A", 0, 0), DocumentOutlineEntry("B", 0, 3), DocumentOutlineEntry("C", 1, 3))
        val chapter = documentAiChapter(sections, chapters, 1, 1)
        assertEquals("B", chapter.title)
        assertEquals("DEFGHI", chapter.text)
        val refused = documentAiChapter(sections, chapters, 0, 4, limit = 5)
        assertNull(refused.text)
        assertEquals(6L, refused.characters)
    }

    @Test fun `paragraph projection hides the heading and blank lines while keeping source coordinates`() {
        val text = "标题\n  正文\n\n  后文"
        val paragraphs = documentNovelParagraphs(text, "标题")
        assertEquals(listOf("正文" to text.indexOf("正文"), "后文" to text.indexOf("后文")),
            paragraphs.map { text.substring(it.start, it.end) to it.start })
        assertTrue(paragraphs.all { it.first && it.last })
    }

    @Test fun `page turn mode and per preset colors survive style persistence`() {
        val override = DocumentPaperColors(0xFF112233, 0xFFEEEEEE, 0xFF8899AA)
        val style = DocumentNovelStyle(preset = 2, night = true, pageAnimation = 2,
            customColors = mapOf(5 to override))
        val restored = DocumentNovelStyle.fromJson(style.json())
        assertEquals(2, restored.pageAnimation)
        assertEquals(override, restored.colors())
        assertEquals(documentNovelPresets[2].day, restored.copy(night = false).colors())
        assertEquals(3, DocumentNovelStyle.fromJson(null).pageAnimation)
    }

    @Test fun `default novel spacing is compact and page margins retain a glyph safety inset`() {
        val style = DocumentNovelStyle()
        assertEquals(11, style.lineSpacing)
        assertEquals(2, style.paragraphSpacing)
        assertEquals(8, style.top)
        assertEquals(8, style.bottom)
        assertEquals(28f, documentNovelPageEdgeInset(28f, 0), .001f)
        assertEquals(20f, documentNovelPageEdgeInset(28f, 20, existingInsetDp = 8f), .001f)
        assertEquals(8f, documentNovelPageEdgeInset(28f, 8, existingInsetDp = 32f), .001f)
        assertEquals(style, DocumentNovelStyle.fromJson(style.json()))
    }

    @Test fun `page turns choose line boundaries instead of cutting a line at either edge`() {
        val lines = listOf(DocumentNovelPageLine(0f, 24f), DocumentNovelPageLine(24f, 48f),
            DocumentNovelPageLine(48f, 72f), DocumentNovelPageLine(72f, 96f), DocumentNovelPageLine(96f, 120f))
        assertEquals(-4f, documentNovelPageAlignmentOffset(28f, lines)!!, .001f)
        assertEquals(20f, documentNovelPreviousPageAlignmentOffset(28f, lines)!!, .001f)
        assertNull(documentNovelPreviousPageAlignmentOffset(24f, lines))
        assertEquals(48f, documentNovelPageForwardOffset(24f, 75f, lines, 40f), .001f)
        assertEquals(-24f, documentNovelPageBackwardOffset(96f, 120f, lines, -40f), .001f)
        assertEquals(-40f, documentNovelPageBackwardOffset(0f, 40f, lines, -40f), .001f)
        val back = documentNovelPageBackwardOffset(96f, 171f, lines, -75f)
        assertEquals(-72f, back, .001f)
        // 24..99 的前页完整容纳 24..96，向前再翻恰好接回 96，不丢 72..96 这一行。
        assertEquals(72f, documentNovelPageForwardOffset(96f + back, 171f + back, lines, 75f), .001f)
    }

    @Test fun `asymmetric novel margins reserve the specified right edge`() {
        assertEquals(DocumentNovelHorizontalLayout(12f, 316f, 32f),
            documentNovelHorizontalLayout(360f, 12, 32))
        assertEquals(DocumentNovelHorizontalLayout(20f, 40f, 20f),
            documentNovelHorizontalLayout(80f, 80, 80))
    }

    private fun txt(text: String, charset: Charset = Charsets.UTF_8, test: (DocumentContent) -> Unit) {
        val source = File.createTempFile("novel-", ".txt")
        val store = File(source.path + ".reading")
        try {
            source.writeBytes(text.toByteArray(charset))
            test(readDocumentNovel(source, store))
        } finally { store.delete(); source.delete() }
    }

    @Test fun `GB18030 UTF16 BOM and UTF8 preserve all characters and identify actual chapters`() {
        val book = "序章\r\n　故事😀\n第００１章 开始\n下一行\nChapter IV Ending\n结束"
        for (charset in listOf(Charsets.UTF_8, Charset.forName("GB18030"), Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            val bom = if (charset in listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)) "\uFEFF" else ""
            txt(bom + book, charset) { content ->
                assertEquals(book, content.sections.joinToString("") { it.readText() })
                assertTrue(content.sections.all { it.text.isEmpty() })
                assertEquals(listOf("序章", "第００１章 开始", "Chapter IV Ending"), content.outline.map { it.title })
                assertTrue(content.notice!!.contains(charset.name()))
            }
        }
    }

    @Test fun `over 64 MiB TXT is disk indexed and memory contains only metadata`() {
        val source = File.createTempFile("novel-large-", ".txt")
        val store = File(source.path + ".reading")
        try {
            val line = ("大文件😀正文".repeat(1000) + "\n").toByteArray()
            var expected = 0L
            source.outputStream().buffered().use { output -> repeat(4000) { output.write(line); expected += String(line).length } }
            assertTrue(source.length() > 64L * 1024 * 1024)
            val content = readDocumentNovel(source, store)
            assertEquals(expected, content.sections.sumOf { it.textLength.toLong() })
            assertTrue(content.sections.all { it.text.isEmpty() && it.textLength <= 12001 })
            assertFalse(content.sections.last().readText().last().isHighSurrogate())
            assertEquals(expected * 2, store.length())
        } finally { store.delete(); source.delete() }
    }

    @Test fun `split long paragraphs preserve surrogate pairs and genuine heading count`() {
        val text = "第一章 开始\n" + "😀".repeat(17000) + "\n第二章 下一章\n完"
        txt(text) {
            assertEquals(text, it.sections.joinToString("") { section -> section.readText() })
            assertEquals(2, it.outline.size)
            assertEquals(2, it.sections.count { section -> section.chapterStart })
            assertTrue(it.sections.none { section -> section.readText().lastOrNull()?.isHighSurrogate() == true })
        }
    }

    @Test fun `cancellation deletes partial text store and leaves original intact`() {
        val source = File.createTempFile("novel-cancel-", ".txt")
        val store = File(source.path + ".reading")
        try {
            source.writeText("\uFEFF" + "文本".repeat(100000))
            var checks = 0
            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                readDocumentNovel(source, store) { if (++checks > 2) throw kotlinx.coroutines.CancellationException() }
            }
            assertFalse(store.exists())
            assertTrue(source.length() > 0)
        } finally { store.delete(); source.delete() }
    }

    @Test fun `book search reaches later chapters and caps matches without loading full book`() {
        txt("第一章 开始\n前文\n第二章 后来\n目标文字\n目标文字") { content ->
            val found = searchDocumentBook(content.sections, DocumentSearch("目标"), limit = 1)
            assertEquals(1, found.matches.size)
            assertTrue(found.truncated)
            val hit = found.matches.single()
            assertEquals("目标", content.sections[hit.section].readText().substring(hit.start, hit.end))
            assertEquals(1, hit.section)
        }
    }

    @Test fun `search finds a phrase crossing rendering fragments but never joins chapters`() {
        val sections = listOf(DocumentSection("章一", "前文目标"), DocumentSection("章一", "文字后文", chapterStart = false), DocumentSection("章二", "下一章"))
        val result = searchDocumentBook(sections, DocumentSearch("目标文字"))
        assertEquals(1, result.matches.size)
        assertEquals(0, result.matches.single().section)
        assertEquals(2, result.matches.single().start)
        assertTrue(searchDocumentBook(sections, DocumentSearch("后文下一")).matches.isEmpty())
    }

    @Test fun `current chapter uses character anchor within a shared spine fragment`() {
        val chapters = listOf(DocumentOutlineEntry("开始", 0), DocumentOutlineEntry("中段", 0, 50),
            DocumentOutlineEntry("下一章", 2))
        assertEquals(0, documentChapterAt(chapters, 0, 20))
        assertEquals(1, documentChapterAt(chapters, 0, 50))
        assertEquals(1, documentChapterAt(chapters, 1, 100))
        assertEquals(2, documentChapterAt(chapters, 2, 0))
    }

    @Test fun `image sampling bounds decoded pixels without capping source file size`() {
        assertEquals(1, documentImageSample(800, 1200))
        val sample = documentImageSample(50000, 40000)
        assertTrue(50000 / sample <= 2048)
        assertTrue((50000L / sample) * (40000L / sample) <= 3_000_000)
        assertThrows(IllegalArgumentException::class.java) { documentImageSample(-1, 100) }
    }

    @Test fun `EPUB single chapter over 64 MiB streams without a chapter DOM or total text cap`() {
        val file = File.createTempFile("novel-large-", ".epub")
        val store = File(file.path + ".reading")
        try {
            val paragraph = "<p>" + "大书内容".repeat(100) + "</p>"
            val data = paragraph.toByteArray()
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                mapOf("META-INF/container.xml" to "<container><rootfile full-path='book.opf'/></container>",
                    "book.opf" to "<package><manifest><item id='c' href='c.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='c'/></spine></package>").forEach { (name, text) ->
                    zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry("c.xhtml")); zip.write("<html><body>".toByteArray())
                repeat(60000) { zip.write(data) }
                zip.write("</body></html>".toByteArray()); zip.closeEntry()
            }
            assertTrue(data.size.toLong() * 60000 > 64L * 1024 * 1024)
            val content = readDocumentNovelEpub(file, store)
            assertEquals(401L * 60000, content.sections.sumOf { it.textLength.toLong() })
            assertTrue(content.sections.all { it.text.isEmpty() })
            assertEquals(1, content.outline.size)
            assertTrue(content.sections.last().readText().endsWith("大书内容\n"))
        } finally { store.delete(); file.delete() }
    }

    @Test fun `paragraph layout removes duplicate heading and whitespace without changing character coordinates`() {
        val text = "第一章\r\n\r\n　　正文😀。\n下一段。"
        val result = documentNovelParagraphs(text, "第一章")
        assertEquals(listOf("正文😀。", "下一段。"), result.map { text.substring(it.start, it.end) })
        val huge = documentNovelParagraphs("😀".repeat(3000))
        assertEquals(1, huge.count { it.first })
        assertEquals(1, huge.count { it.last })
        assertTrue(huge.all { it.start % 2 == 0 && it.end % 2 == 0 })
    }

    @Test fun `zero paragraph spacing omits the extra blank line`() {
        val text = "第一段\n第二段"
        assertEquals("第一段\n第二段", documentNovelTextBlocks(text, paragraphSpacing = 2).single().text)
        assertEquals("第一段\n第二段", documentNovelTextBlocks(text, paragraphSpacing = 0).single().text)
    }

    private fun epub(chapter: String, images: Map<String, ByteArray> = emptyMap(), block: (DocumentContent) -> Unit) {
        val file = File.createTempFile("novel-", ".epub")
        val store = File(file.path + ".reading")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                mapOf("META-INF/container.xml" to "<container><rootfile full-path='OPS/book.opf'/></container>",
                    "OPS/book.opf" to ("<package><manifest><item id='c' href='chapter.xhtml' media-type='application/xhtml+xml'/><item id='n' href='nav.xhtml' media-type='application/xhtml+xml' properties='nav'/>" +
                        images.keys.mapIndexed { index, path -> "<item id='image$index' href='$path' media-type='image/png'/>" }.joinToString("") +
                        "</manifest><spine><itemref idref='c'/></spine></package>"),
                    "OPS/nav.xhtml" to "<html xmlns:epub='http://www.idpf.org/2007/ops'><body><nav epub:type='toc'><ol><li><a href='chapter.xhtml'>开篇</a></li><li><a href='chapter.xhtml#late'>后文</a></li></ol></nav></body></html>",
                    "OPS/chapter.xhtml" to chapter).forEach { (name, text) ->
                        zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
                }
                images.forEach { (path, bytes) -> zip.putNextEntry(ZipEntry("OPS/$path")); zip.write(bytes); zip.closeEntry() }
            }
            block(readDocumentNovelEpub(file, store))
        } finally { store.delete(); file.delete() }
    }

    @Test fun `EPUB images are isolated lazy items and later anchors still resolve`() {
        epub("<html><body><p>前文</p><img src='pic.png' alt='插画'/><p id='late'>后文</p></body></html>", mapOf("pic.png" to byteArrayOf(1, 2, 3))) { content ->
            val image = content.sections.single { it.image != null }
            assertEquals("OPS/pic.png", image.image!!.path)
            assertEquals("插画", image.image.description)
            assertFalse(image.chapterStart)
            val entry = content.outline.last()
            assertTrue(content.sections[entry.section!!].readText().substring(entry.offset).startsWith("后文"))
        }
        epub("<html><body><img src='https://example.invalid/pic.png'/><p id='late'>后文</p></body></html>") {
            assertTrue(it.sections.none { section -> section.image != null })
            assertTrue(it.sections.joinToString("") { section -> section.readText() }.contains("外部图片未加载"))
        }
    }

    @Test fun `streaming EPUB preserves entity text ignores scripts and maps anchors beyond splits`() {
        epub("<!DOCTYPE html PUBLIC '-//W3C//DTD XHTML 1.1//EN' 'https://example.invalid/not-fetched.dtd'>" +
            "<html><body><p>开始 &amp; &nbsp; &lt;文字&gt;</p><script>bad()</script>" +
            "<p>${"😀".repeat(15000)}</p><p id='late'>目标</p></body></html>") { content ->
            val text = content.sections.joinToString("") { it.readText() }
            assertTrue(text.startsWith("开始 & \u00a0 <文字>"))
            assertFalse(text.contains("bad"))
            val target = content.outline.last()
            assertTrue(target.section!! > 0)
            assertTrue(content.sections[target.section].readText().substring(target.offset).startsWith("目标"))
        }
    }

    @Test fun `XML comments and CDATA preserve literal ampersands while internal entities are rejected`() {
        epub("<html><body><!-- &bogus; --><p><![CDATA[A &amp; B < C]]></p><p id='late'>结束</p></body></html>") {
            assertTrue(it.sections.joinToString("") { section -> section.readText() }.startsWith("A &amp; B < C"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            epub("<!DOCTYPE html [<!ENTITY x SYSTEM 'file:///secret'>]><html><body><p id='late'>&x;</p></body></html>") {}
        }
    }
}
