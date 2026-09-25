package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentReadingPageHistoryTest {
    @Test fun `alternating turns restore exact pages across sections and uneven line heights`() {
        val history = DocumentReadingPageHistory()
        val pages = listOf(DocumentReadingPageAnchor(0, 0), DocumentReadingPageAnchor(0, 719),
            DocumentReadingPageAnchor(1, 231), DocumentReadingPageAnchor(1, 964))
        pages.zipWithNext().forEach { (a, b) -> history.record(a, b, 1) }
        repeat(100) {
            pages.zipWithNext().forEach { (a, b) ->
                assertEquals(b, history.adjacent(a, 1))
                assertEquals(a, history.adjacent(b, -1))
            }
        }
    }

    @Test fun `first backward turn establishes reversible edge`() {
        val history = DocumentReadingPageHistory()
        val current = DocumentReadingPageAnchor(7, 134)
        val previous = DocumentReadingPageAnchor(6, 852)
        history.record(current, previous, -1)
        assertEquals(current, history.adjacent(previous, 1))
        assertEquals(previous, history.adjacent(current, -1))
    }

    @Test fun `new layout clears all derived page coordinates`() {
        val history = DocumentReadingPageHistory()
        val start = DocumentReadingPageAnchor(0, 0)
        val end = DocumentReadingPageAnchor(0, 850)
        history.record(start, end, 1)
        history.clear()
        assertNull(history.adjacent(start, 1))
        assertNull(history.adjacent(end, -1))
    }

    @Test fun `boundary cache is bounded and does not create a self page at book end`() {
        val history = DocumentReadingPageHistory(2)
        val pages = (0..3).map { DocumentReadingPageAnchor(it, 0) }
        pages.zipWithNext().forEach { (a, b) -> history.record(a, b, 1) }
        history.record(pages.last(), pages.last(), 1)
        assertNull(history.adjacent(pages.first(), 1))
        assertEquals(pages[2], history.adjacent(pages[3], -1))
        assertNull(history.adjacent(pages.last(), 1))
    }

    @Test fun `replaced boundary never leaves ambiguous previous page`() {
        val history = DocumentReadingPageHistory()
        val a = DocumentReadingPageAnchor(0, 0)
        val b = DocumentReadingPageAnchor(0, 15)
        val c = DocumentReadingPageAnchor(0, 900)
        history.record(a, c, 1)
        history.record(b, c, 1)
        assertNull(history.adjacent(a, 1))
        assertEquals(b, history.adjacent(c, -1))
    }

    @Test fun `AI default excerpt is anchored to paragraph and preserves source text`() {
        val text = "前文不应默认发送。\r\n　　当前😀段落。\n后续情节。"
        val range = documentNovelExcerpt(text, text.indexOf("当前"))!!
        assertEquals("　　当前😀段落。", text.substring(range.start, range.end))
        assertEquals(range, documentNovelExcerpt(text, text.indexOf('\r')))
        assertNull(documentNovelExcerpt("\n\r  ", 0))
        assertEquals("后续情节。", documentNovelExcerpt(text, Int.MAX_VALUE)!!.let { text.substring(it.start, it.end) })
    }
}
