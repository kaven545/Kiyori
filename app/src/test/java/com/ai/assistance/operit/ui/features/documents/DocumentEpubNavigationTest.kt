package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class DocumentEpubNavigationTest {
    @Test fun `many paragraph projection preserves anchors without mutating DOM`() {
        val source = "<body>" + (0 until 30000).joinToString("") { "<p id='p$it'>paragraph $it<br>end</p>" } + "</body>"
        val body = Jsoup.parse(source).body()
        val childCount = body.childNodeSize()
        val started = System.nanoTime()
        val projection = DocumentEpubNavigation.project(body, setOf("p29999"), blockBreaks = true)
        assertEquals(childCount, body.childNodeSize())
        assertTrue(projection.text.startsWith("paragraph 0\nend\nparagraph 1"))
        assertEquals("paragraph 29999\nend\n", projection.text.substring(projection.anchors.getValue("p29999")))
        println("EPUB paragraphs=30000 chars=${projection.text.length} elapsedMs=${(System.nanoTime() - started) / 1000000}")
        assertThrows(IllegalArgumentException::class.java) { DocumentEpubNavigation.project(body, emptySet(), true, 100) }
    }

    private val container = "<container><rootfile full-path='OPS/book.opf'/></container>"
    private fun epub(nav: String, chapter: String, chapterPath: String = "text/chapter.xhtml", epub2: Boolean = false,
        block: (DocumentContent) -> Unit) {
        val path = if (epub2) "toc.ncx" else "nav/toc.xhtml"
        val manifest = "<item id='text' href='$chapterPath' media-type='application/xhtml+xml'/>" +
            "<item id='toc' href='$path' media-type='${if (epub2) "application/x-dtbncx+xml" else "application/xhtml+xml"}' ${if (epub2) "" else "properties='nav'"}/>"
        val files = mapOf("META-INF/container.xml" to container,
            "OPS/book.opf" to "<package><manifest>$manifest</manifest><spine ${if (epub2) "toc='toc'" else ""}><itemref idref='text'/></spine></package>",
            "OPS/$path" to nav, "OPS/${java.net.URI(chapterPath).path}" to chapter)
        val file = File.createTempFile("document-epub-", ".epub")
        try {
            ZipOutputStream(file.outputStream()).use { zip -> files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray()); zip.closeEntry()
            } }
            DocumentArchiveReader(file).use { block(it.read(DocumentKind.EPUB)) }
        } finally { file.delete() }
    }

    private fun nav(items: String, prefix: String = "epub") =
        "<html xmlns:$prefix='http://www.idpf.org/2007/ops'><body><nav $prefix:type='toc'><ol>$items</ol></nav></body></html>"

    @Test fun `EPUB3 nested labels and anchors do not change reading section boundaries`() {
        val chapter = "<html><body><h1>Printed heading</h1><p>intro</p><h2 id='second'>Second</h2><p>end</p></body></html>"
        epub(nav("<li><span>Part I</span><ol><li><a href='../text/chapter.xhtml'>Opening</a></li>" +
            "<li><a href='../text/chapter.xhtml#second'>The actual chapter title</a></li></ol></li>"), chapter) { content ->
            assertEquals(1, content.sections.size)
            assertEquals("Printed heading", content.sections.single().title)
            assertEquals(listOf("Part I", "Opening", "The actual chapter title"), content.outline.map { it.title })
            assertEquals(listOf(0, 1, 1), content.outline.map { it.depth })
            assertNull(content.outline.first().section)
            val anchor = content.outline.last()
            assertEquals(0, anchor.section)
            assertTrue(content.sections[anchor.section!!].text.substring(anchor.offset).startsWith("Second"))
        }
    }

    @Test fun `alternate EPUB namespace prefix and percent encoded paths and fragments resolve`() {
        epub(nav("<li><a href='../text/chapter%20one.xhtml#%E7%AB%A0'>中文章节</a></li>", "ops"),
            "<html><body><p>before</p><p id='章'>target</p></body></html>", "text/chapter%20one.xhtml") { content ->
            val entry = content.outline.single()
            assertEquals("target\n", content.sections[entry.section!!].text.substring(entry.offset))
        }
        assertEquals(DocumentEpubReference("OPS/text/chapter one.xhtml", "章"),
            DocumentEpubNavigation.reference("OPS/text/chapter one.xhtml", "#%E7%AB%A0"))
    }

    @Test fun `NCX follows document hierarchy and accepts inert public doctype`() {
        val ncx = "<!DOCTYPE ncx PUBLIC '-//NISO//DTD ncx 2005-1//EN' 'http://www.daisy.org/z3986/2005/ncx-2005-1.dtd'>" +
            "<ncx><navMap><navPoint playOrder='9'><navLabel><text>Parent</text></navLabel><content src='text/chapter.xhtml'/>" +
            "<navPoint playOrder='2'><navLabel><text>Nested</text></navLabel><content src='text/chapter.xhtml#child'/></navPoint>" +
            "</navPoint></navMap></ncx>"
        epub(ncx, "<html><body><p>start</p><p id='child'>child text</p></body></html>", epub2 = true) { content ->
            assertEquals(listOf("Parent", "Nested"), content.outline.map { it.title })
            assertEquals(listOf(0, 1), content.outline.map { it.depth })
            val child = content.outline.last()
            assertTrue(content.sections[child.section!!].text.substring(child.offset).startsWith("child text"))
        }
    }

    @Test fun `anchors after bounded splits map to exact section offsets including surrogate pairs`() {
        epub(nav("<li><a href='../text/chapter.xhtml#late'>Late</a></li>"),
            "<html><body><p>${"😀".repeat(16000)}</p><h2 id='late'>Late target</h2></body></html>") { content ->
            val entry = content.outline.single()
            assertTrue(entry.section!! > 0)
            assertTrue(content.sections[entry.section].text.substring(entry.offset).startsWith("Late target"))
            assertTrue(content.sections.all { it.text.length <= 24000 })
        }
    }

    @Test fun `projection retains old wholeText semantics and records only requested anchors`() {
        val body = Jsoup.parse("<p id='a'>one <b>two</b><br>three</p><pre id='b'> a\n b </pre><a name='legacy'>four</a>").body()
        val result = DocumentEpubNavigation.project(body, setOf("b", "legacy"))
        assertEquals(body.wholeText(), result.text)
        assertEquals(setOf("b", "legacy"), result.anchors.keys)
        assertTrue(result.text.substring(result.anchors.getValue("b")).startsWith(" a\n b "))
        assertTrue(result.text.substring(result.anchors.getValue("legacy")).startsWith("four"))
    }

    @Test fun `missing duplicate and removed script targets are rejected explicitly`() {
        for (chapter in listOf("<p>no target</p>", "<p id='anchor'>a</p><p id='anchor'>b</p>", "<script id='anchor'>bad</script>")) {
            assertThrows(IllegalArgumentException::class.java) {
                epub(nav("<li><a href='../text/chapter.xhtml#anchor'>Entry</a></li>"), chapter) {}
            }
        }
    }

    @Test fun `external query encoded traversal and root escapes cannot become navigation targets`() {
        for (href in listOf("https://example.invalid/book#x", "//example.invalid/book", "../../../outside", "../%2e%2e/%2e%2e/outside", "chapter?token=1", "/absolute", "../%5coutside", "../%00outside")) {
            assertThrows(IllegalArgumentException::class.java) { DocumentEpubNavigation.reference("OPS/nav/toc.xhtml", href) }
        }
    }

    @Test fun `landmarks are not mistaken for the TOC and mismatched namespace is rejected`() {
        val source = "<html xmlns:epub='http://www.idpf.org/2007/ops'><body>" +
            "<nav epub:type='landmarks'><ol><li><a href='https://example.invalid'>Not read</a></li></ol></nav>" +
            "<nav epub:type='toc'><ol><li><a href='../text/chapter.xhtml'>Read</a></li></ol></nav></body></html>"
        epub(source, "<p>text</p>") { assertEquals("Read", it.outline.single().title) }
        assertThrows(IllegalArgumentException::class.java) {
            epub(source.replace("http://www.idpf.org/2007/ops", "https://example.invalid"), "<p>text</p>") {}
        }
    }

    @Test fun `deep and oversized navigation and entity declarations are rejected`() {
        val deep = "<li><span>deep</span><ol>".repeat(34) + "<li><a href='../text/chapter.xhtml'>end</a></li>" + "</ol></li>".repeat(34)
        for (items in listOf(deep, "<li><a href='../text/chapter.xhtml'>entry</a></li>".repeat(4097))) {
            assertThrows(IllegalArgumentException::class.java) { epub(nav(items), "<p>text</p>") {} }
        }
        assertThrows(IllegalArgumentException::class.java) {
            epub("<!DOCTYPE x [<!ENTITY secret SYSTEM 'file:///secret'>]><ncx><navMap/></ncx>", "<p>text</p>", epub2 = true) {}
        }
    }
}
