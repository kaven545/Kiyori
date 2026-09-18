package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentMarkdownInlineTest {
    private fun sections(source: String) = documentTextSections(source, true)
    private fun render(source: String) = sections(source).joinToString("") { projectDocumentMarkdown(it).text }

    @Test fun `nested emphasis renders with both styles and incomplete syntax stays literal`() {
        val source = "**strong *italic*** and __bold__ _em_ foo_bar_baz"
        assertEquals("strong italic and bold em foo_bar_baz", render(source))
        val view = projectDocumentMarkdown(sections(source).single())
        assertTrue(view.spans.any { it.style == DocumentMarkdownStyle.BOLD && view.text.substring(it.start, it.end) == "strong italic" })
        assertTrue(view.spans.any { it.style == DocumentMarkdownStyle.ITALIC && view.text.substring(it.start, it.end) == "italic" })
        for (text in listOf("*", "plain **", "**unclosed", "<br", "text [", "`unclosed", "\\")) assertEquals(text, render(text))
    }

    @Test fun `inline code normalizes line breaks and one enclosing space without parsing its content`() {
        assertEquals("a b", render("` a\r\nb `"))
        assertEquals("**literal** &amp; \\*", render("`**literal** &amp; \\*`"))
        assertEquals("`nested`", render("`` `nested` ``"))
        assertEquals("   ", render("`   `"))
        assertEquals("a b", render("`\na\nb\n`"))
        assertEquals("a b", render("> `a\n> b`"))
    }

    @Test fun `escaped punctuation and entities retain exact source to displayed search mapping`() {
        val source = "\\*literal\\* &amp; &#x1F600; &NotEqualTilde; tail"
        val view = projectDocumentMarkdown(sections(source).single())
        assertEquals("*literal* & 😀 ≂̸ tail", view.text)
        val tail = source.indexOf("tail")
        assertEquals("tail", view.text.substring(view.displayOffset(tail), view.displayOffset(tail + 4)))
        val entity = source.indexOf("&#x1F600;")
        assertEquals("😀", view.text.substring(view.displayOffset(entity), view.displayOffset(entity + 9)))
        var previous = 0
        for (offset in 0..source.length) {
            val mapped = view.displayOffset(offset)
            assertTrue(mapped in previous..view.text.length); previous = mapped
        }
    }

    @Test fun `links use parsed nested labels escaped targets and reference definitions`() {
        val source = "[**name**](https://example.test/a_(b) \"title\") and <https://example.test>\n\n[ref][id]\n\n[id]: https://example.test/ref"
        assertEquals("name and https://example.test\n\nref\n\n", render(source))
        val view = projectDocumentMarkdown(sections(source).single())
        assertEquals(listOf("https://example.test/a_(b)", "https://example.test", "https://example.test/ref"),
            view.spans.filter { it.style == DocumentMarkdownStyle.LINK }.map { it.target })
        assertTrue(view.spans.any { it.style == DocumentMarkdownStyle.BOLD && view.text.substring(it.start, it.end) == "name" })
        assertEquals("empty [](https://example.test)", render("empty [](https://example.test)"))
    }

    @Test fun `HTML images and fenced code never activate or receive inline changes`() {
        val source = "<tool name=\"x\">raw</tool>\n\n![**image**](https://example.test/x)\n\n```\n**code** &amp;\n```"
        assertEquals("<tool name=\"x\">raw</tool>\n\n![**image**](https://example.test/x)\n\n\n**code** &amp;\n", render(source))
    }

    @Test fun `emphasis code entities and link context survive physical section boundaries`() {
        val emphasized = "**" + "😀".repeat(26000) + "**"
        assertEquals("😀".repeat(26000), render(emphasized))
        assertTrue(sections(emphasized).all { section -> projectDocumentMarkdown(section).spans.any { it.style == DocumentMarkdownStyle.BOLD } })
        val code = "` " + "x".repeat(49000) + " `"
        assertEquals("x".repeat(49000), render(code))
        val link = "[" + "x".repeat(49000) + "](https://example.test)"
        assertEquals("x".repeat(49000), render(link))
        val entity = "x".repeat(23998) + "&amp;end"
        assertEquals("x".repeat(23998) + "&end", render(entity))
    }

    @Test(timeout = 3000) fun `complex and deeply nested inputs fail before unbounded projection`() {
        assertThrows(IllegalArgumentException::class.java) { sections("*".repeat(DOCUMENT_MARKDOWN_RANGE_LIMIT + 1)) }
        assertThrows(IllegalArgumentException::class.java) { sections("*".repeat(150) + "text" + "*".repeat(150)) }
    }

    @Test fun `web targets reject executable local credential and malformed addresses`() {
        assertEquals("https://example.test/a?q=1#x", documentWebLink("https://example.test/a?q=1#x"))
        for (target in listOf("javascript:alert(1)", "file:///etc/x", "content://x", "intent://x", "data:text/html,x", "#heading", "../file.md",
            "https://user:pass@example.test", "https://example.test\\@evil.test", "https://example.test\n", "https://example.test/\u202E", "https://")) {
            assertThrows(target, IllegalArgumentException::class.java) { documentWebLink(target) }
        }
        assertThrows(IllegalArgumentException::class.java) { documentWebLink("https://example.test/" + "x".repeat(DOCUMENT_LINK_LIMIT)) }
    }

    @Test fun `line end spaces and explicit break markers do not leak or reject valid text`() {
        assertEquals("line\nnext", render("line\\\nnext"))
        assertEquals("line\nnext", render("line  \nnext"))
        assertEquals("line\t\nnext", render("line\t \nnext"))
        assertEquals("text", render("text \t"))
        assertEquals("text  \n next", render("text &#32;  \n next"))
        assertEquals("space ", render("[space ](https://example.test)"))
    }

    @Test fun `numeric entities follow the markdown parser rather than browser legacy recoding`() {
        assertEquals("\uFFFD \u0080 😀", render("&#0; &#x80; &#128512;"))
        assertEquals("\uFFFD", render("`\u0000`"))
        assertEquals("&copy;", render("\\&copy;"))
    }

    @Test fun `outline labels use visible inline content without changing source coordinates`() {
        val parsed = sections("# **Title** &amp; `code`\n")
        val entry = documentMarkdownOutline(parsed).single()
        assertEquals("Title & code", entry.title)
        assertEquals(2, entry.offset)
        assertEquals("# **Title** &amp; `code`\n", parsed.single().text)
    }

    @Test(timeout = 10000) fun `mixed punctuation projections remain bounded monotonic and lossless at source ends`() {
        val random = java.util.Random(8147)
        val alphabet = "abc *_[]()`\\&;!<>#\t\n"
        repeat(600) {
            val source = buildString { repeat(100) { append(alphabet[random.nextInt(alphabet.length)]) } }
            val parsed = try { sections(source) } catch (failure: IllegalArgumentException) {
                throw AssertionError("Generated fixture: " + source.replace("\n", "\\n").replace("\t", "\\t"), failure)
            }
            assertEquals(source, parsed.joinToString("") { it.text })
            parsed.forEach { section ->
                val view = projectDocumentMarkdown(section)
                var previous = 0
                for (offset in 0..section.text.length) {
                    val current = view.displayOffset(offset)
                    assertTrue(current in previous..view.text.length); previous = current
                }
                assertEquals(view.text.length, view.displayOffset(section.text.length))
            }
        }
    }
}
