package io.legado.app.model.localBook

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtWindowReadTest {
    private val boundary = 8 * 1024 * 1024

    private class ShortStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var closed = false
        private var firstSkip = true
        private var firstRead = true

        override fun available() = 0

        override fun skip(n: Long): Long {
            if (firstSkip) {
                firstSkip = false
                return 0
            }
            return super.skip(minOf(n, 16_129L))
        }

        override fun read(target: ByteArray, off: Int, len: Int): Int {
            if (firstRead) {
                firstRead = false
                return 0
            }
            return super.read(target, off, minOf(len, 2003))
        }

        override fun close() {
            closed = true
            super.close()
        }
    }

    @Test
    fun adjacentAndCrossingChaptersMatchTheSourceInBothDirections() {
        val source = ByteArray(boundary + 41) { (it xor (it ushr 21)).toByte() }
        "跨窗读写".toByteArray().copyInto(source, boundary - 4)
        val window = TxtWindow()
        val streams = mutableListOf<ShortStream>()
        fun checkSlice(start: Int, end: Int) {
            val result = window.read(start.toLong(), end.toLong()) { ShortStream(source).also { streams.add(it) } }
            assertArrayEquals(source.copyOfRange(start, end), result)
        }
        checkSlice(boundary - 8, boundary)
        checkSlice(boundary, boundary + 4)
        checkSlice(boundary + 4, source.size)
        assertEquals(2, streams.size)
        checkSlice(boundary - 8, boundary)
        checkSlice(boundary - 4, boundary + 8)
        checkSlice(0, 8)
        assertEquals(4, streams.size)
        assertTrue(streams.all { it.closed })
    }

    @Test
    fun shortWindowDoesNotExposePaddingOrReplaceEarlierBytesAfterFailure() {
        val window = TxtWindow()
        val old = "old".toByteArray()
        assertArrayEquals(old, window.read(0, 3) { ShortStream(old) })
        val short = ShortStream("bad".toByteArray())
        assertThrows(EOFException::class.java) { window.read(1, 4) { short } }
        assertTrue(short.closed)
        assertThrows(EOFException::class.java) {
            window.read(boundary.toLong(), boundary + 4L) { ShortStream(old) }
        }
        assertThrows(EOFException::class.java) {
            window.read(boundary - 2L, boundary + 2L) { ShortStream(ByteArray(boundary)) }
        }
        assertArrayEquals(old, window.read(0, 3) { error("有效窗口不应失效") })
    }

    @Test
    fun cancellationAndCloseErrorsAreNotPublished() {
        val window = TxtWindow()
        val cancelled = CancellationException("fixture")
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2)) {
            var closed = false
            override fun read(target: ByteArray, off: Int, len: Int): Int = throw cancelled
            override fun close() { closed = true }
        }
        val thrown = assertThrows(CancellationException::class.java) { window.read(0, 2) { input } }
        assertSame(cancelled, thrown)
        assertTrue(input.closed)
        assertThrows(IOException::class.java) {
            window.read(0, 2) {
                object : ByteArrayInputStream(byteArrayOf(1, 2)) {
                    override fun close() { throw IOException("close") }
                }
            }
        }
        assertArrayEquals(byteArrayOf(3, 4), window.read(0, 2) { ShortStream(byteArrayOf(3, 4)) })
    }

    @Test
    fun invalidRangesFailBeforeOpeningAndAbsoluteOffsetsStayLong() {
        val window = TxtWindow()
        for ((start, end) in listOf(-1L to 0L, 2L to 1L, 0L to (Int.MAX_VALUE + 1L))) {
            assertThrows(IllegalArgumentException::class.java) { window.read(start, end) { error("无效区间不得开流") } }
        }
        assertArrayEquals(ByteArray(0), window.read(0, 0) { error("空白章节不需要字节") })
        val base = 3L * 1024 * 1024 * 1024
        val bytes = window.read(base + 1, base + 3) {
            object : ByteArrayInputStream(byteArrayOf(0, 1, 2)) {
                override fun skip(n: Long): Long {
                    assertEquals(base, n)
                    return n
                }
            }
        }
        assertArrayEquals(byteArrayOf(1, 2), bytes)
    }
}
