package com.kiyori.runtime.tools.builtin.standard

import org.junit.Assert.*
import org.junit.Test

class FileResponseSummaryTest {
    @Test fun summaryCountsTheSamePhysicalLinesAsTheReader() {
        for (value in listOf("", "x", "\r", "\n", "\r\n", "a\rb\r", "中\r\n\n\r😀")) {
            val expected = "lines=" + value.reader().readLines().size + "; bytes=" + value.toByteArray().size + ";"
            assertTrue(FileToolResponsePolicy.summary(value, "report.txt").startsWith(expected))
        }
    }

    @Test fun diffRetainsBothEdgesAndValidUnicode() {
        val input = "x".repeat(3999) + "😀" + "z".repeat(3000) + "😀" + "y".repeat(1499)
        val diff = FileToolResponsePolicy.diff(input, "summary")!!
        assertEquals(diff, diff.toByteArray().toString(Charsets.UTF_8))
        assertTrue(diff.contains("characters omitted"))
        assertSame(input, FileToolResponsePolicy.diff(input, "full"))
        assertNull(FileToolResponsePolicy.diff(input, "none"))
    }

    @Test fun manyLinesKeepExactOmissionCountAndTail() {
        val text = (1..10000).joinToString("\r\n") { "line-$it" }
        val diff = FileToolResponsePolicy.diff(text, "summary")!!
        assertTrue(diff.contains("line-40\n… 9945 diff lines omitted"))
        assertEquals("line-9986", diff.lines()[41])
        assertTrue(diff.endsWith("line-10000"))
        val short = (1..60).joinToString("\r") { "line-$it" }
        assertSame(short, FileToolResponsePolicy.diff(short, "summary"))
    }
}
