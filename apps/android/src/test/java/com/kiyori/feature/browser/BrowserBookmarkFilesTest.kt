package com.kiyori.feature.browser

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class BrowserBookmarkFilesTest {
    @Test fun `archive preserves UTF8 text`() {
        val text = "{\"title\":\"书签📖\"}"
        assertEquals(text, readBrowserBookmarkArchiveText(ByteArrayInputStream(text.toByteArray())))
    }
    @Test(expected = java.nio.charset.CharacterCodingException::class)
    fun `invalid UTF8 is rejected rather than changing backup content`() {
        readBrowserBookmarkArchiveText(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28)))
    }
    @Test fun `unbounded provider is rejected after reading only limit plus one byte`() {
        var consumed = 0
        val input = object : InputStream() {
            override fun read() = 'x'.code.also { consumed++ }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                buffer.fill('x'.code.toByte(), offset, offset + length)
                consumed += length
                return length
            }
        }
        assertThrows(IllegalArgumentException::class.java) { readBrowserBookmarkArchiveText(input) }
        assertEquals(16 * 1024 * 1024 + 1, consumed)
    }
}
