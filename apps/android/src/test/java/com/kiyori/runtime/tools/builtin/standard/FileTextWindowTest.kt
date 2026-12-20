package com.kiyori.runtime.tools.builtin.standard

import java.io.ByteArrayInputStream
import java.io.Reader
import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class FileTextWindowTest {
    private fun read(text: String, start: Int = 1, end: Int? = null, limit: Int = 32_000) =
        FileTextWindow.read(text.reader(), start, end, limit)

    @Test fun matchesReaderForRandomMixedNewlinesAndClampedRanges() {
        val random = Random(317)
        repeat(800) {
            val input = buildString {
                repeat(random.nextInt(100)) { append(listOf("x", "中", "😀", "\n", "\r", "\r\n", " ")[random.nextInt(7)]) }
            }
            val all = input.reader().readLines()
            val first = random.nextInt(-4, 60)
            val last = random.nextInt(-2, 60)
            val start = first.coerceIn(1, maxOf(1, all.size))
            val expected = all.drop(start - 1).take(maxOf(last, start) - start + 1)
            val window = read(input, first, last)
            assertEquals(expected, window.lines)
            assertEquals(all.size, window.totalLines)
            assertEquals(start - 1, window.startIndex)
            assertEquals(start - 1 + expected.size, window.endLine)
            assertFalse(window.truncated)
        }
    }

    @Test fun countsCrLfSplitAcrossBuffersOnlyOnce() {
        val input = "a".repeat(8191) + "\r\n\r\nlast\r"
        assertEquals(FileTextWindow(1, 3, listOf("", "last"), false), read(input, 2))
        assertEquals(FileTextWindow(2, 3, listOf("las"), true), read(input, 999, limit = 3))
    }

    @Test fun selectedRangeAndBudgetAreIndependent() {
        assertEquals(FileTextWindow(1, 4, listOf("abc", "d"), true), read("0\nabc\ndef\nzzz", 2, 4, 5))
        assertEquals(FileTextWindow(1, 4, listOf("abc"), true), read("0\nabc\ndef\nzzz", 2, 4, 3))
        assertEquals(FileTextWindow(1, 4, listOf("abc"), false), read("0\nabc\ndef\nzzz", 2, 2, 3))
        assertEquals(FileTextWindow(0, 2, listOf("", ""), false), read("\n\n", limit = 1))
        assertEquals(FileTextWindow(0, 0, emptyList(), false), read(""))
        assertEquals(200, read("x\n".repeat(300)).endLine)
        assertEquals(Int.MAX_VALUE, FileTextWindow.requestEnd(Int.MAX_VALUE - 3, null))
    }

    @Test fun longLineIsScannedWithoutReadLineOrMaterializingTheWholeInput() {
        var remaining = 5_000_000
        val source = object : Reader() {
            override fun read(buf: CharArray, off: Int, len: Int): Int {
                if (remaining == 0) return -1
                val count = minOf(remaining, len)
                buf.fill('x', off, off + count)
                remaining -= count
                return count
            }
            override fun close() = Unit
        }
        assertEquals(FileTextWindow(0, 1, listOf("xxxxx"), true), FileTextWindow.read(source, 1, 2, 5))
        assertEquals(0, remaining)
    }

    @Test fun supportsLocalAndSshFinalNewlinesWithoutInventingBlankLines() {
        fun lines(value: String, expected: Int = 3) = FileTextWindow.providerLines(value, expected, 50).first
        assertEquals(listOf("1", "2", "3"), lines("1\n2\n3\n"))
        assertEquals(listOf("1", "2", "3"), lines("1\n2\n3"))
        assertEquals(listOf("1", "2", ""), lines("1\n2\n"))
        assertEquals(listOf(""), lines("", 1))
        assertTrue(lines("", 0).isEmpty())
        assertEquals(listOf("12345", "67") to true, FileTextWindow.bound(listOf("12345", "67890"), 8))
    }

    @Test fun truncationNeverLeavesHalfAnEmojiOrAnUnshownRow() {
        assertEquals(FileTextWindow(0, 2, listOf("a"), true), read("a\n😀", limit = 3))
        assertEquals(FileTextWindow(0, 2, listOf("a", "😀"), false), read("a\n😀", limit = 4))
        assertEquals(listOf("abc"), read("abc😀z", limit = 4).lines)
    }

    @Test fun shortByteReadsAndExactEndAreDistinguishedFromTruncation() {
        val raw = "a中😀".toByteArray()
        for (limit in 1..raw.size + 1) {
            val source = object : ByteArrayInputStream(raw) {
                override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(1, len))
            }
            val (bytes, truncated) = FileTextWindow.readPrefix(source, limit)
            assertEquals(limit < raw.size, truncated)
            val expected = when { limit < 4 -> "a"; limit < 8 -> "a中"; else -> "a中😀" }
            assertEquals(expected, FileTextWindow.decodePrefix(bytes, truncated))
        }
        assertEquals("�", FileTextWindow.decodePrefix(byteArrayOf(0xc2.toByte()), false))
    }

    @Test fun cancellationDuringCountingIsNotReportedAsSuccess() {
        var checks = 0
        assertThrows(CancellationException::class.java) {
            FileTextWindow.read("a\n".repeat(20000).reader(), 1, 1) {
                if (++checks == 2) throw CancellationException()
            }
        }
        assertEquals(2, checks)
    }
}
