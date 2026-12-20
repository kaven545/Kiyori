package com.kiyori.data.audit

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class ConversationAuditPayloadStreamingTest {
    @Test fun retainedAndOmittedBodiesBothRequireTheDeclaredHashAndLength() {
        val body = "记忆🙂\nlong stream ".repeat(6_000).encodeToByteArray()
        val gzip = compress(body)
        val buffer = ByteArray(2_039)
        val digest = ConversationAuditHasher.sha256(body)
        val length = body.size.toLong()
        assertArrayEquals(body, verifyGzipBody(gzip, length, digest, true, buffer))
        assertNull(verifyGzipBody(gzip, length, digest, false, buffer))
        for (keep in listOf(true, false)) {
            assertThrows(IllegalArgumentException::class.java) { verifyGzipBody(gzip, length - 1, digest, keep, buffer) }
            assertThrows(IllegalArgumentException::class.java) { verifyGzipBody(gzip, length + 1, digest, keep, buffer) }
            assertThrows(IllegalArgumentException::class.java) { verifyGzipBody(gzip, length, "0".repeat(64), keep, buffer) }
            assertThrows(IOException::class.java) {
                verifyGzipBody(gzip.copyOf(gzip.size - 3), length, digest, keep, buffer)
            }
        }
    }

    @Test fun contentReuseChecksBothLengthAndAllBytesEvenAtBlockBoundaries() {
        for (size in listOf(0, 1, 8191, 8192, 8193, 500_000)) {
            val body = ByteArray(size) { (it % 193).toByte() }
            val gzip = compress(body)
            assertTrue(matchesGzipContent(gzip, body))
            assertFalse(matchesGzipContent(gzip, body + 1.toByte()))
            if (size > 0) {
                assertFalse(matchesGzipContent(gzip, body.copyOf(size - 1)))
                body[size - 1]++
                assertFalse(matchesGzipContent(gzip, body))
            }
        }
    }

    private fun compress(bytes: ByteArray) = ByteArrayOutputStream().also { output ->
        GZIPOutputStream(output).use { it.write(bytes) }
    }.toByteArray()
}
