package com.kiyori.ui.common.markdown

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownIncrementalCacheTest {

    @Test
    fun `incremental code line splitter reuses completed prefix lines on append-only streaming`() {
        val splitter = IncrementalCodeLineSplitter()

        val step1 = splitter.split("val a = 1\nval b = 2\nval c")
        assertEquals("val a = 1\nval b = 2\nval c".lines(), step1)
        assertEquals(0, splitter.lastReusedPrefixLineCount)

        // Append characters to the trailing line without adding a newline.
        val step2 = splitter.split("val a = 1\nval b = 2\nval c = 3")
        assertEquals("val a = 1\nval b = 2\nval c = 3".lines(), step2)
        assertEquals(2, splitter.lastReusedPrefixLineCount)
        assertSame(step1[0], step2[0])
        assertSame(step1[1], step2[1])

        // Append multiple new lines.
        val step3 = splitter.split("val a = 1\nval b = 2\nval c = 3\nval d = 4\nval e = ")
        assertEquals("val a = 1\nval b = 2\nval c = 3\nval d = 4\nval e = ".lines(), step3)
        assertEquals(2, splitter.lastReusedPrefixLineCount)
        assertSame(step1[0], step3[0])
        assertSame(step1[1], step3[1])

        // Further append on line 5 reuses all 4 completed lines.
        val step4 = splitter.split("val a = 1\nval b = 2\nval c = 3\nval d = 4\nval e = 5")
        assertEquals("val a = 1\nval b = 2\nval c = 3\nval d = 4\nval e = 5".lines(), step4)
        assertEquals(4, splitter.lastReusedPrefixLineCount)
        for (i in 0 until 4) {
            assertSame("Line $i should be reused verbatim", step3[i], step4[i])
        }
    }

    @Test
    fun `incremental code line splitter handles CRLF split across streaming chunks identically to lines()`() {
        val splitter = IncrementalCodeLineSplitter()
        val chunks = listOf(
            "line1\r",
            "line1\r\n",
            "line1\r\nline2",
            "line1\r\nline2\r",
            "line1\r\nline2\r\nline3\r\n",
            "line1\r\nline2\r\nline3\r\n\nline5",
        )
        for (chunk in chunks) {
            assertEquals("Mismatch for chunk=${chunk.replace("\r", "\\r").replace("\n", "\\n")}", chunk.lines(), splitter.split(chunk))
        }
    }

    @Test
    fun `incremental code line splitter resets cleanly on non-append edits and empty strings`() {
        val splitter = IncrementalCodeLineSplitter()
        val initial = splitter.split("a\nb\nc")
        assertEquals(listOf("a", "b", "c"), initial)

        val replaced = splitter.split("x\ny")
        assertEquals(listOf("x", "y"), replaced)
        assertEquals(0, splitter.lastReusedPrefixLineCount)

        val empty = splitter.split("")
        assertEquals("".lines(), empty)
    }

    @Test
    fun `bounded LRU syntax highlight cache caps size and evicts least recently used entries`() {
        val cache = SyntaxHighlightLruCache(maxEntries = 3)
        val a = AnnotatedString("val a = 1")
        val b = AnnotatedString("val b = 2")
        val c = AnnotatedString("val c = 3")
        val d = AnnotatedString("val d = 4")

        cache.put("Kotlin", "val a = 1", a)
        cache.put("kotlin", "val b = 2", b)
        cache.put("kotlin", "val c = 3", c)
        assertEquals(3, cache.size())

        // Touch 'a' with different language casing to confirm normalization + LRU recency bump.
        assertSame(a, cache.get("KOTLIN", "val a = 1"))

        // Insert 4th entry -> 'b' (least recently used) must be evicted, 'a' and 'c' remain.
        cache.put("kotlin", "val d = 4", d)
        assertEquals(3, cache.size())
        assertSame(a, cache.get("kotlin", "val a = 1"))
        assertNull(cache.get("kotlin", "val b = 2"))
        assertSame(c, cache.get("kotlin", "val c = 3"))
        assertSame(d, cache.get("kotlin", "val d = 4"))

        // Different language key does not collide with Kotlin entry.
        assertNull(cache.get("python", "val a = 1"))

        // getAllCached hits when all lines present, returns null if any line misses.
        val allHit = cache.getAllCached(listOf("val a = 1", "val c = 3", "val d = 4"), "kotlin")
        assertNotNull(allHit)
        assertEquals(3, allHit!!.size)
        assertNull(cache.getAllCached(listOf("val a = 1", "val b = 2"), "kotlin"))
    }

    @Test
    fun `default syntax highlight cache enforces 2000 entry upper bound`() {
        val cache = SyntaxHighlightLruCache()
        for (i in 0 until SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES + 120) {
            cache.getOrPut("kotlin", "val v$i = $i") { AnnotatedString("val v$i = $i") }
        }
        assertEquals(SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES, cache.size())
        assertNull(cache.get("kotlin", "val v0 = 0"))
        assertNotNull(cache.get("kotlin", "val v${SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES + 119} = ${SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES + 119}"))
    }

    @Test
    fun `highlightSyntaxLine produces styled spans for kotlin code`() {
        val highlighted = highlightSyntaxLine("val count = 42 // answer", "kotlin")
        assertEquals("val count = 42 // answer", highlighted.text)
        assertTrue(highlighted.spanStyles.isNotEmpty())
    }

    @Test
    fun `incremental table parser cache matches parseTable across streaming chunks and reuses completed rows`() {
        val cache = TableIncrementalParseCache()
        val chunks = listOf(
            "| Name | Score |",
            "| Name | Score |\n| --- | --- |",
            "| Name | Score |\n| --- | --- |\n| Alice |",
            "| Name | Score |\n| --- | --- |\n| Alice | 98 |",
            "| Name | Score |\n| --- | --- |\n| Alice | 98 |\n| Bob<br/>Jr | 95 |\n",
            "| Name | Score |\n| --- | --- |\n| Alice | 98 |\n| Bob<br/>Jr | 95 |\n| Carol | 99 | extra |",
        )

        var previousData: TableData? = null
        chunks.forEachIndexed { idx, chunk ->
            val incremental = cache.parse(chunk)
            val full = parseTable(chunk)
            assertEquals("Parity mismatch at chunk $idx", full, incremental)
            if (idx == 4) {
                assertTrue("Expected completed header+separator lines reused", cache.lastReusedCompletedLineCount >= 2)
                previousData = incremental
            }
            if (idx == 5) {
                // Previous 3 completed rows (header + separator + Alice + Bob = 4 filtered lines) reused.
                assertEquals(4, cache.lastReusedCompletedLineCount)
                // Column count widened from 2 to 3; parity still exact.
                assertEquals(3, incremental.rows.first().size)
                assertNotNull(previousData)
            }
        }

        // Streaming one more row with stable column count reuses completed row list instances verbatim.
        val stableBase = "| A | B |\n| --- | --- |\n| 1 | 2 |\n| 3 | 4 |\n| 5 |"
        val d1 = cache.parse(stableBase)
        assertEquals(parseTable(stableBase), d1)
        val stableNext = "$stableBase 6 |\n| 7 | 8 |"
        val d2 = cache.parse(stableNext)
        assertEquals(parseTable(stableNext), d2)
        assertEquals(4, cache.lastReusedCompletedLineCount)
        assertSame(d1.rows[0], d2.rows[0])
        assertSame(d1.rows[1], d2.rows[1])
        assertSame(d1.rows[2], d2.rows[2])
    }

    @Test
    fun `incremental table parser cache handles CRLF and resets on non-append edits`() {
        val cache = TableIncrementalParseCache()
        val crlf = "| H1 | H2 |\r\n| --- | --- |\r\n| v1 | v2 |\r\n"
        assertEquals(parseTable(crlf), cache.parse(crlf))

        val replacement = "| X |\n| Y |"
        val parsedReplacement = cache.parse(replacement)
        assertEquals(parseTable(replacement), parsedReplacement)
        assertEquals(0, cache.lastReusedCompletedLineCount)
        assertEquals(false, parsedReplacement.hasHeader)

        val empty = cache.parse("not a table")
        assertEquals(TableData(emptyList(), false), empty)
    }
}
