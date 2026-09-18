package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentMarkdownStructureTest {
    private fun sections(text: String) = documentTextSections(text, markdown = true)
    private fun outline(text: String) = documentMarkdownOutline(sections(text))
    private fun rendered(text: String) = sections(text).joinToString("") { projectDocumentMarkdown(it).text }

    @Test fun `mismatched shorter and trailing text fences do not close literal code`() {
        val source = "# Real\n````kotlin\n# fake1\n~~~\n# fake2\n```\n# fake3\n```` trailing\n# fake4\n`````  \t\n## End\n"
        val parsed = sections(source)
        assertEquals(source, parsed.joinToString("") { it.text })
        assertEquals(listOf("Real", "End"), documentMarkdownOutline(parsed).map { it.title })
        for (number in 1..4) {
            val piece = parsed.first { "# fake$number" in it.text }
            val offset = piece.text.indexOf("# fake$number")
            assertTrue(piece.markdown.any { it.style == DocumentMarkdownStyle.CODE && offset in it.start until it.end })
        }
        assertTrue(rendered(source).contains("```\n# fake3\n```` trailing"))
    }

    @Test fun `unclosed fence continues through physical chunk and surrogate boundaries`() {
        val source = "~~~\n" + "😀".repeat(36000) + "\n# code heading\n"
        val parsed = sections(source)
        assertTrue(parsed.size >= 4)
        assertEquals(source, parsed.joinToString("") { it.text })
        assertTrue(parsed.all { it.text.length <= 24000 && !it.text.last().isHighSurrogate() })
        assertTrue(documentMarkdownOutline(parsed).isEmpty())
        assertTrue(parsed.drop(1).all { it.markdown.any { block -> block.style == DocumentMarkdownStyle.CODE } })
        assertEquals(source.removePrefix("~~~"), parsed.joinToString("") { projectDocumentMarkdown(it).text })
    }

    @Test fun `existing fake heading partitions and stored section indices remain stable`() {
        val source = "# first\n```\n# second\ntext\n```\n# third\n"
        val parsed = sections(source)
        assertEquals(listOf("# first\n```\n", "# second\ntext\n```\n", "# third\n"), parsed.map { it.text })
        assertEquals(listOf(0, 2), documentMarkdownOutline(parsed).map { it.section })
    }

    @Test fun `indentation info strings and closing whitespace obey top level fence rules`() {
        assertEquals(listOf("real"), outline("    ```\n# real\n").map { it.title })
        assertEquals(listOf("real"), outline("```bad`info\n# real\n").map { it.title })
        assertEquals(listOf("end"), outline("  ~~~ info`\n# code\n   ~~~\t\n# end").map { it.title })
        assertEquals("\n a\nb\n\nend", rendered("  ```\n   a\n b\n ```\n# end"))
    }

    @Test fun `ATX levels closing hashes CRLF and literal ordered markers are preserved`() {
        val source = "  ## 标题 😀 ###  \r\n> 引用\r\n12. 第一项\r\n13) 第二项\r\n#hashtag\r\n####### literal\r\n# ###\r\n###### 最后"
        assertEquals(listOf("标题 😀", "最后"), outline(source).map { it.title })
        assertEquals(listOf(1, 5), outline(source).map { it.depth })
        assertEquals("标题 😀\r\n引用\r\n12. 第一项\r\n13) 第二项\r\n#hashtag\r\n####### literal\r\n\r\n最后", rendered(source))
    }

    @Test fun `source positions map monotonically to exact rendered search ranges`() {
        val parsed = sections("### 标题 😀 ###\r\n> 查询 😀\r\n")
        parsed.forEach { section ->
            val view = projectDocumentMarkdown(section)
            var previous = 0
            for (offset in 0..section.text.length) {
                val current = view.displayOffset(offset)
                assertTrue(current in previous..view.text.length)
                previous = current
            }
            assertEquals(0, view.displayOffset(-1))
            assertEquals(view.text.length, view.displayOffset(Int.MAX_VALUE))
            val position = section.text.indexOf("查询 😀")
            if (position >= 0) assertEquals("查询 😀", view.text.substring(view.displayOffset(position), view.displayOffset(position + "查询 😀".length)))
        }
        val heading = documentMarkdownOutline(parsed).single()
        val view = projectDocumentMarkdown(parsed[heading.section!!])
        assertEquals(0, view.displayOffset(heading.offset))
    }

    @Test fun `long heading has one bounded outline entry across multiple chunks`() {
        val source = "# " + "😀".repeat(24000)
        val parsed = sections(source)
        val entry = documentMarkdownOutline(parsed).single()
        assertTrue(parsed.all { it.title.length <= 245 })
        assertTrue(entry.title.length <= 241)
        assertFalse(entry.title[entry.title.lastIndex - 1].isHighSurrogate())
        assertEquals(source.drop(2), parsed.joinToString("") { projectDocumentMarkdown(it).text })
    }

    @Test fun `empty and plain projections never append extra newline or activate HTML`() {
        assertEquals("", rendered(""))
        val source = "<tool name=\"delete\">raw</tool>\n![image](https://example.com/x)\n**inline pending**"
        assertEquals("<tool name=\"delete\">raw</tool>\n![image](https://example.com/x)\ninline pending", rendered(source))
        assertTrue(outline(source).isEmpty())
    }

    @Test(timeout = 3000) fun `long internal whitespace and literal hashes do not backtrack or disappear`() {
        val source = "# begin" + " ".repeat(100000) + "end###"
        assertEquals(source.drop(2), rendered(source))
        assertEquals(listOf("foo###", "foo ### x"), outline("# foo\\###\n# foo ### x").map { it.title })
    }

    @Test fun `malformed overlapping metadata cannot generate an invalid map`() {
        val block = DocumentMarkdownBlock(0, 3, 0, 3, DocumentMarkdownStyle.CODE)
        assertThrows(IllegalArgumentException::class.java) { projectDocumentMarkdown(DocumentSection("", "abc", listOf(block, block))) }
    }

    @Test fun `outline budget refuses excessive headings without silently truncating`() {
        val error = assertThrows(IllegalArgumentException::class.java) { sections("# title\n".repeat(DOCUMENT_MARKDOWN_OUTLINE_LIMIT + 1)) }
        assertTrue(error.message.orEmpty().contains("4096"))
    }

    @Test fun `physical section budget also protects plain chapter documents`() {
        val error = assertThrows(IllegalArgumentException::class.java) { documentTextSections("第一章 开始\n".repeat(DOCUMENT_SECTION_LIMIT + 1)) }
        assertTrue(error.message.orEmpty().contains("8192"))
    }

    @Test fun `style budget refuses too many short code lines`() {
        val error = assertThrows(IllegalArgumentException::class.java) { sections("~~~\n" + "x\n".repeat(DOCUMENT_MARKDOWN_RANGE_LIMIT)) }
        assertTrue(error.message.orEmpty().contains("131072"))
    }
}
