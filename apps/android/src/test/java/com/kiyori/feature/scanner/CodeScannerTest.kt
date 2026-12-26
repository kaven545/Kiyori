package com.kiyori.feature.scanner

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class CodeScannerTest {
    @Test fun recentScansAreUniqueAndBoundedToTheCurrentSession() {
        val session = ScannerSession()
        val history = session.recent
        repeat(24) { session.record(CodeScannerResult(it.toString(), "QR_CODE")) }
        session.record(CodeScannerResult("9", "QR_CODE"))
        assertEquals(20, history.size)
        assertEquals("9", history.first().text)
        assertEquals("4", history.last().text)
        assertEquals(20, history.distinct().size)
        assertEquals(history.first(), session.current.value)
        session.browsing.value = true
        session.clear()
        assertTrue(history.isEmpty())
        assertNull(session.current.value)
        assertFalse(session.browsing.value)
    }

    @Test fun `recognizes actual QR and rotated barcode pixels`() {
        listOf(BarcodeFormat.QR_CODE to "https://example.com/path?x=1", BarcodeFormat.CODE_128 to "123456789012").forEach { (format, text) ->
            val matrix = MultiFormatWriter().encode(text, format, 360, 240)
            val pixels = ByteArray(matrix.width * matrix.height) { index -> if (matrix[index % matrix.width, index / matrix.width]) 0 else 255.toByte() }
            assertEquals(CodeScannerResult(text, format.name), decodeScannerLuminance(pixels, matrix.width, matrix.height))
            val rotated = ByteArray(pixels.size)
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) rotated[x * matrix.height + matrix.height - y - 1] = pixels[y * matrix.width + x]
            assertEquals(text, decodeScannerLuminance(rotated, matrix.height, matrix.width)?.text)
            assertEquals(text, decodeScannerLuminance(pixels.map { (255 - (it.toInt() and 255)).toByte() }.toByteArray(), matrix.width, matrix.height)?.text)
        }
    }

    @Test fun `extracts padded Y plane with pixel stride and initial offset`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(99, 1, 90, 2, 90, 90, 3, 90, 4))
        buffer.position(1)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), copyScannerLuminance(buffer, 2, 2, 5, 2))
        assertEquals(1, buffer.position())
    }

    @Test(expected = IllegalArgumentException::class) fun `rejects incomplete Y plane`() {
        copyScannerLuminance(ByteBuffer.wrap(byteArrayOf(1, 2, 3)), 2, 2, 2, 1)
    }

    @Test fun `blank frame has no scan result`() {
        assertNull(decodeScannerLuminance(ByteArray(120 * 120) { 255.toByte() }, 120, 120))
    }

    @Test fun `only explicit web URLs can navigate`() {
        assertEquals("https://example.com/a?q=1", scannerWebUrl(" https://example.com/a?q=1 "))
        assertEquals("HTTP://example.com:8080/", scannerWebUrl("HTTP://example.com:8080/"))
        listOf("javascript:alert(1)", "intent://example", "file:///sdcard/test", "data:text/html,test", "WIFI:S:test;P:secret;;",
            "https://user:password@example.com", "https://example.com:99999/", "https://", "普通文字", "https://example.com/\nabc").forEach {
            assertNull(it, scannerWebUrl(it))
        }
    }

    @Test fun `confirmation requires stable recent repeated content`() {
        val gate = ScannerResultStability()
        val first = CodeScannerResult("one", "QR_CODE")
        val other = CodeScannerResult("two", "QR_CODE")
        assertFalse(gate.accept(first, 100))
        assertTrue(gate.accept(first, 300))
        assertFalse(gate.accept(other, 400))
        assertFalse(gate.accept(first, 500))
        assertFalse(gate.accept(first, 2000))
        assertTrue(gate.accept(first, 2300))
    }
}
