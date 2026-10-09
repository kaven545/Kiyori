package com.kiyori.platform.files

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class KiyoriUtf8DocumentReaderTest {
    @Test fun `unicode BOM and CRLF remain intact with exact byte count`() {
        val text = "\uFEFF中文😀\r\nsecond\n"
        val bytes = text.toByteArray()
        val read = readKiyoriUtf8Document(ByteArrayInputStream(bytes))
        assertEquals(text, read.content)
        assertEquals(bytes.size, read.byteCount)
    }

    @Test fun `empty and exactly limited documents are complete`() {
        assertEquals("", readKiyoriUtf8Document(ByteArrayInputStream(byteArrayOf())).content)
        assertEquals(KIYORI_TEXT_DOCUMENT_LIMIT, readKiyoriUtf8Document(
            ByteArrayInputStream(ByteArray(KIYORI_TEXT_DOCUMENT_LIMIT) { 65 })).byteCount)
    }

    @Test fun `oversized malformed and binary documents fail`() {
        assertThrows(IllegalArgumentException::class.java) { readKiyoriUtf8Document(
            ByteArrayInputStream(ByteArray(KIYORI_TEXT_DOCUMENT_LIMIT + 1) { 65 })) }
        assertThrows(CharacterCodingException::class.java) { readKiyoriUtf8Document(
            ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28))) }
        assertThrows(IllegalArgumentException::class.java) { readKiyoriUtf8Document(
            ByteArrayInputStream(byteArrayOf(65, 0, 66))) }
    }

    @Test fun `stalled input fails instead of spinning forever`() {
        val input = object : InputStream() {
            override fun read(): Int = 0
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertThrows(IOException::class.java) { readKiyoriUtf8Document(input) }
    }

    @Test fun `cancellation and read failures never publish a partial document`() {
        var checks = 0
        assertThrows(CancellationException::class.java) { readKiyoriUtf8Document(
            ByteArrayInputStream(ByteArray(32768) { 65 })) {
                if (++checks == 2) throw CancellationException("cancelled")
            } }
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("read failure")
        }
        assertThrows(IOException::class.java) { readKiyoriUtf8Document(input) }
    }
}
