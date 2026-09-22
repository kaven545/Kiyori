package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentEditingPolicyTest {
    @Test fun `search is literal bounded and supports case and word boundaries`() {
        val text = "cat Cat cat_ concatenate [cat]"
        assertEquals(5, findDocumentMatches(text, DocumentSearch("cat")).matches.size)
        assertEquals(3, findDocumentMatches(text, DocumentSearch("cat", wholeWord = true)).matches.size)
        assertEquals(2, findDocumentMatches(text, DocumentSearch("cat", matchCase = true, wholeWord = true)).matches.size)
        assertEquals(1, findDocumentMatches(text, DocumentSearch("[cat]")).matches.size)
        assertTrue(findDocumentMatches(text, DocumentSearch("cat"), 2).truncated)
        assertFalse(findDocumentMatches("aa", DocumentSearch("a"), 2).truncated)
        assertTrue(findDocumentMatches(text, DocumentSearch("")).matches.isEmpty())
    }

    @Test fun `replace all uses original nonoverlapping positions and preserves other characters`() {
        val text = "one\r\none 😀"
        assertEquals("two\r\ntwo 😀", replaceDocumentMatches(text, findDocumentMatches(text, DocumentSearch("one")).matches, "two"))
        assertEquals("\r\n 😀", replaceDocumentMatches(text, findDocumentMatches(text, DocumentSearch("one")).matches, ""))
    }

    @Test fun `replacement rejects overlap while allowing text beyond former byte limit`() {
        assertThrows(IllegalArgumentException::class.java) { replaceDocumentMatches("abc", listOf(DocumentMatch(0, 2), DocumentMatch(1, 3)), "x") }
        val replacement = "中".repeat(DOCUMENT_EDIT_LIMIT / 2)
        assertEquals(replacement, replaceDocumentMatches("a", listOf(DocumentMatch(0, 1)), replacement))
    }

    @Test fun `line positions count CRLF and empty final lines without clamping invalid input`() {
        assertEquals(0, documentLineOffset("a\r\nb\n", 1))
        assertEquals(3, documentLineOffset("a\r\nb\n", 2))
        assertEquals(5, documentLineOffset("a\r\nb\n", 3))
        assertThrows(IllegalArgumentException::class.java) { documentLineOffset("a", 2) }
        assertThrows(IllegalArgumentException::class.java) { documentLineOffset("a", 0) }
    }

    @Test fun `selected AI revision preserves surrounding text and rejects stale range`() {
        val revision = DocumentRevision("doc", 2, "old", "new", 7, 10)
        assertEquals("before new after", revision.applyTo("doc", 2, "before old after"))
        assertThrows(IllegalArgumentException::class.java) { revision.applyTo("doc", 3, "before old after") }
        assertThrows(IllegalArgumentException::class.java) { revision.applyTo("doc", 2, "before OLD after") }
    }
}
