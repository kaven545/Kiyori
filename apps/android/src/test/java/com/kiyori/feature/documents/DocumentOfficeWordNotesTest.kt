package com.kiyori.feature.documents

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeWordNotesTest {
    private val directory = Files.createTempDirectory("kiyori-word-notes-").toFile()
    private val word = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private val relationship = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/"
    private val packageNamespace = "http://schemas.openxmlformats.org/package/2006/relationships"

    @After fun tearDown() { directory.deleteRecursively() }

    private fun archive(entries: Map<String, String>): File = File(directory, "${directory.list().orEmpty().size}.docx").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
        }
    }

    private fun entries(body: String = "<a:p><a:r><a:t>正文</a:t><a:footnoteReference a:id=\"0\"/></a:r></a:p>",
        note: String = "<a:footnote a:id=\"0\"><a:p><a:r><a:t>注释正文</a:t></a:r></a:p></a:footnote>",
        target: String = "notes/custom.xml", attributes: String = "", namespace: String = word,
        type: String = relationship + "footnotes"): Map<String, String> = mapOf(
        "word/document.xml" to "<a:document xmlns:a=\"$namespace\"><a:body>$body</a:body></a:document>",
        "word/_rels/document.xml.rels" to "<Relationships xmlns=\"$packageNamespace\"><Relationship Id=\"notes\" Type=\"$type\" Target=\"$target\" $attributes/></Relationships>",
        "word/notes/custom.xml" to "<a:footnotes xmlns:a=\"$namespace\">$note</a:footnotes>",
    )

    private fun index(entries: Map<String, String>) = DocumentOfficeTextIndexer.build(archive(entries), DocumentKind.DOCX)

    private fun assertReadingHit(index: DocumentOfficeTextIndex, query: String): DocumentOfficeSearchMatch {
        val hit = index.search(query).single()
        val location = requireNotNull(hit.readingLocation)
        assertEquals(query, index.sections[location.section].text.substring(location.character, location.character + query.length))
        return hit
    }

    @Test fun `referenced notes use actual relationships exclude separators and preserve body anchors`() {
        val body = """
            <a:p><a:pPr><a:pStyle a:val="Heading1"/></a:pPr><a:r><a:t>标题</a:t></a:r></a:p>
            <a:p><a:r><a:t>正文中间</a:t><a:footnoteReference a:id="0"/></a:r></a:p>
            <a:p><a:r><a:endnoteReference a:id="17"/></a:r></a:p>
            <a:p><a:r><a:t>正文结尾</a:t><a:footnoteReference a:id="0"/></a:r></a:p>
        """.trimIndent()
        val notes = """
            <a:footnote a:id="-1" a:type="separator"><a:p><a:r><a:t>分隔符不要读</a:t></a:r></a:p></a:footnote>
            <a:footnote a:id="1" a:type="continuationSeparator"><a:p><a:r><a:t>续页不要读</a:t></a:r></a:p></a:footnote>
            <a:footnote a:id="2" a:type="continuationNotice"><a:p><a:r><a:t>续注不要读</a:t></a:r></a:p></a:footnote>
            <a:footnote a:id="0"><a:p><a:r><a:t>脚注Alpha</a:t></a:r></a:p><a:p><a:r><a:t>脚注第二段</a:t></a:r></a:p></a:footnote>
            <a:footnote a:id="99"><a:p><a:r><a:t>未引用不要读</a:t></a:r></a:p></a:footnote>
        """.trimIndent()
        val source = entries(body, notes).toMutableMap()
        source["word/_rels/document.xml.rels"] = """
            <p:Relationships xmlns:p="$packageNamespace">
              <p:Relationship Id="f" Type="${relationship}footnotes" Target="notes/custom.xml"/>
              <p:Relationship Id="e" Type="${relationship}endnotes" Target="../custom/end.xml"/>
            </p:Relationships>
        """.trimIndent()
        source["custom/end.xml"] = "<a:endnotes xmlns:a=\"$word\"><a:endnote a:id=\"17\" a:type=\"normal\"><a:p><a:r><a:t>尾注Omega</a:t></a:r></a:p></a:endnote></a:endnotes>"
        val index = index(source)
        assertFalse(index.truncated)
        assertEquals(6, index.stats.paragraphs)
        val heading = index.outline.single()
        assertEquals("标题", heading.title)
        val headingLocation = requireNotNull(index.readingLocationAt(requireNotNull(heading.readingOffset)))
        assertEquals("标题", index.sections[headingLocation.section].text.substring(headingLocation.character).take(2))
        val text = index.aiContextFor(0, "全文")
        assertFalse(text.contains("不要读"))
        assertEquals(1, Regex("脚注Alpha").findAll(text).count())
        assertTrue(text.contains("脚注第二段")); assertTrue(text.contains("尾注Omega"))
        assertEquals(1f / 3f, assertReadingHit(index, "脚注Alpha").progressFraction, 0f)
        assertEquals(1f / 3f, assertReadingHit(index, "尾注Omega").progressFraction, 0f)
        assertEquals(2f / 3f, assertReadingHit(index, "正文结尾").progressFraction, 0f)
        assertTrue(index.search("脚注Alpha").single().locationLabel.startsWith("脚注"))
        assertEquals("标题正文中间正文结尾脚注Alpha脚注第二段尾注Omega".length, index.stats.characters)
    }

    @Test fun `strict namespaces and zero ordinary note ids do not depend on the w prefix`() {
        val strict = "http://purl.oclc.org/ooxml/wordprocessingml/main"
        val index = index(entries(namespace = strict, type = "http://purl.oclc.org/ooxml/officeDocument/relationships/footnotes"))
        assertReadingHit(index, "注释正文")
        assertEquals(2, index.stats.paragraphs)
    }

    @Test fun `package rooted internal targets and XML integer whitespace resolve to the same note`() {
        val index = index(entries(body = "<a:p><a:r><a:t>正文</a:t><a:footnoteReference a:id=\" +0 \"/></a:r></a:p>",
            note = "<a:footnote a:id=\" 00 \"><a:p><a:r><a:t>根路径注释</a:t></a:r></a:p></a:footnote>",
            target = "/word/notes/custom.xml", attributes = "TargetMode=\"Internal\""))
        assertReadingHit(index, "根路径注释")
        assertNull(index.readingLocationAt(-1))
        assertNull(index.readingLocationAt(index.sections.sumOf { it.textLength } + 1))
    }

    @Test fun `a reset default namespace cannot inject foreign text into the note`() {
        val note = """<a:footnote a:id="0"><p xmlns="$word"><r><t>真实注释</t><t xmlns="">外来文字</t></r></p></a:footnote>"""
        val index = index(entries(note = note))
        assertReadingHit(index, "真实注释")
        assertTrue(index.search("外来文字").isEmpty())
    }

    @Test fun `orphan parts and foreign namespace references are not treated as notes`() {
        val source = entries(body = "<a:p><a:r><a:t>正文</a:t><x:footnoteReference xmlns:x=\"urn:foreign\" x:id=\"0\"/></a:r></a:p>").toMutableMap()
        source["word/notes/custom.xml"] = "<!DOCTYPE invalid>"
        source.remove("word/_rels/document.xml.rels")
        val index = index(source)
        assertEquals(1, index.stats.paragraphs)
        assertFalse(index.aiContextFor(0, "全文").contains("注释"))
    }

    @Test fun `missing note relationships parts or ids fail explicitly`() {
        val noRelationship = entries().minus("word/_rels/document.xml.rels")
        val noPart = entries().minus("word/notes/custom.xml")
        val missingId = entries(note = "<a:footnote a:id=\"9\"><a:p><a:r><a:t>另一个注释</a:t></a:r></a:p></a:footnote>")
        val invalidReference = entries(body = "<a:p><a:r><a:t>正文</a:t><a:footnoteReference a:id=\"bad\"/></a:r></a:p>")
        for (source in listOf(noRelationship, noPart, missingId, invalidReference)) {
            assertThrows(IllegalArgumentException::class.java) { index(source) }
        }
    }

    @Test fun `external escaping and fragment note targets are rejected without fallback`() {
        for ((target, attributes) in listOf(
            "https://example.invalid/note.xml" to "TargetMode=\"External\"",
            "../../escape.xml" to "", "%2e%2e/%2e%2e/escape.xml" to "",
            "/../../escape.xml" to "", "//example.invalid/note.xml" to "",
            "notes/custom.xml#fragment" to "", "notes/custom.xml?query" to "",
        )) assertThrows(IllegalArgumentException::class.java) { index(entries(target = target, attributes = attributes)) }
    }

    @Test fun `duplicate relationships duplicate ordinary ids and wrong part types are rejected`() {
        val duplicateRelationship = entries().toMutableMap().also { source ->
            source["word/_rels/document.xml.rels"] = source.getValue("word/_rels/document.xml.rels")
                .replace("</Relationships>", "<Relationship Id=\"second\" Type=\"${relationship}footnotes\" Target=\"notes/custom.xml\"/></Relationships>")
        }
        val duplicateId = entries(note = "<a:footnote a:id=\"0\"/><a:footnote a:id=\"0\"/>")
        val wrongType = entries().toMutableMap().also { it["word/notes/custom.xml"] = "<a:endnotes xmlns:a=\"$word\"/>" }
        val duplicateAttribute = entries(note = "<a:footnote xmlns:b=\"$word\" a:id=\"0\" b:id=\"1\"/>")
        for (source in listOf(duplicateRelationship, duplicateId, wrongType, duplicateAttribute)) {
            assertThrows(IllegalArgumentException::class.java) { index(source) }
        }
    }

    @Test fun `note XML declarations use the same XXE boundary as the main body`() {
        val source = entries().toMutableMap()
        source["word/notes/custom.xml"] = "<!DOCTYPE notes [<!ENTITY leak SYSTEM 'file:///private'>]><a:footnotes xmlns:a=\"$word\"/>"
        assertThrows(IllegalArgumentException::class.java) { index(source) }
    }

    @Test fun `note only documents are readable and long paragraphs retain exact search coordinates across sections`() {
        val longNote = "甲".repeat(48_100) + "📝定位针"
        val source = entries(body = "<a:p><a:r><a:footnoteReference a:id=\"0\"/></a:r></a:p>",
            note = "<a:footnote a:id=\"0\"><a:p><a:r><a:t>$longNote</a:t></a:r></a:p></a:footnote>")
        val index = index(source)
        val hit = assertReadingHit(index, "定位针")
        assertTrue(requireNotNull(hit.readingLocation).section >= 2)
        assertEquals(longNote.length, index.stats.characters)
        assertFalse(index.aiContextFor(0, "全文").contains("没有可提取"))
        assertEquals(0f, hit.progressFraction, 0f)
    }

    @Test fun `note line breaks tabs and nested paragraphs are extracted once`() {
        val note = """<a:footnote a:id="0"><a:p><a:r><a:t>第一行</a:t><a:br/><a:t>第二行</a:t><a:tab/><a:t>后文</a:t></a:r>
            <a:r><a:txbxContent><a:p><a:r><a:t>嵌套段落</a:t></a:r></a:p></a:txbxContent></a:r></a:p></a:footnote>"""
        val index = index(entries(note = note))
        val context = index.aiContextFor(0, "全文")
        assertTrue(context.contains("第一行\n第二行\t后文"))
        assertEquals(1, Regex("嵌套段落").findAll(context).count())
        assertEquals(3, index.stats.paragraphs)
    }

    @Test fun `note labels and content share the bounded projection budget`() {
        val source = entries(body = "<a:p><a:r><a:t>${"正".repeat(1_499_970)}</a:t><a:footnoteReference a:id=\"0\"/></a:r></a:p>",
            note = "<a:footnote a:id=\"0\"><a:p><a:r><a:t>${"注".repeat(24)}</a:t></a:r></a:p></a:footnote>")
        val index = index(source)
        assertTrue(index.truncated)
        assertTrue(index.sections.sumOf { it.textLength } <= 1_500_000)
        assertEquals(1_499_970, index.stats.characters)
        assertTrue(index.search("注").isEmpty())
        assertTrue(index.aiContextFor(0, "全文").startsWith("【$DOCUMENT_OFFICE_TRUNCATION_NOTICE】"))
    }

    @Test fun `body heading markup participates in the same projection bound`() {
        val text = "正".repeat(1_499_998)
        val index = index(entries(body = "<a:p><a:pPr><a:pStyle a:val=\"Heading1\"/></a:pPr><a:r><a:t>$text</a:t></a:r></a:p><a:p><a:r><a:t>尾</a:t></a:r></a:p>"))
        assertTrue(index.truncated)
        assertEquals(1_500_000, index.sections.sumOf { it.textLength })
        assertEquals(text.length, index.stats.characters)
        assertTrue(index.search("尾").isEmpty())
    }

    @Test fun `cancellation during note processing propagates rather than publishing a partial index`() {
        val file = archive(entries())
        var checks = 0
        assertThrows(CancellationException::class.java) {
            DocumentOfficeTextIndexer.build(file, DocumentKind.DOCX) {
                if (++checks == 6) throw CancellationException("cancel notes")
            }
        }
        assertEquals(6, checks)
    }
}
