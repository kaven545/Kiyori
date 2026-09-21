package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentReadingTextRangeTest {
    @Test fun `long unbroken paragraphs and blank lines have bounded text layouts without losing characters`() {
        listOf("x".repeat(24000), "\n".repeat(24000), "😀".repeat(12000), "段落\r\n".repeat(4000), "").forEach { text ->
            val ranges = documentReadingTextRanges(text)
            assertEquals(text, ranges.joinToString("") { text.substring(it.start, it.end) })
            ranges.forEach { range ->
                assertTrue(range.end - range.start <= 2048)
                assertTrue(text.substring(range.start, range.end).count { it == '\n' } <= 64)
                if (range.end < text.length) assertFalse(text[range.end - 1].isHighSurrogate())
                assertTrue(range.displayEnd in range.start..range.end)
            }
            for (offset in 0..text.length) assertEquals(1, ranges.count { it.contains(offset, text.length) })
        }
    }

    @Test fun `only boundary newline is consumed by the layout boundary`() {
        val text = "a\n".repeat(100)
        val ranges = documentReadingTextRanges(text)
        assertEquals(2, ranges.size)
        assertEquals(ranges.first().end - 1, ranges.first().displayEnd)
        assertEquals(text.length, ranges.last().displayEnd)
    }
}
