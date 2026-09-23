package com.ai.assistance.operit.api.voice

import java.io.File
import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Test

class TtsStreamingAudioTest {
    @Test fun `stream reads a bounded prefix and decoder rewinds without another network read`() {
        val bytes = ByteArray(128 * 1024) { (it % 251).toByte() }
        var consumed = 0
        var closed = false
        val source = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (consumed == bytes.size) return -1
                val count = minOf(byteCount.toInt(), bytes.size - consumed)
                sink.write(bytes, consumed, count); consumed += count
                return count.toLong()
            }
            override fun timeout() = Timeout.NONE
            override fun close() { closed = true }
        }.buffer()
        val body = object : ResponseBody() {
            override fun contentType() = "audio/mpeg".toMediaType()
            override fun contentLength() = bytes.size.toLong()
            override fun source() = source
        }
        val response = Response.Builder().request(Request.Builder().url("https://example.invalid/tts").build())
            .protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        val file = File.createTempFile("tts-stream-", ".bin")
        val stream = TtsStreamingAudio(response, file)
        try {
            val target = ByteArray(1024)
            assertEquals(1024, stream.readAt(0, target, 0, target.size))
            assertArrayEquals(bytes.copyOfRange(0, 1024), target)
            assertTrue(consumed <= 16 * 1024)
            val before = consumed
            assertEquals(1024, stream.readAt(100, target, 0, target.size))
            assertEquals(before, consumed)
            assertArrayEquals(bytes.copyOfRange(100, 1124), target)
            assertEquals(-1, stream.readAt(bytes.size.toLong(), target, 0, target.size))
            assertEquals(bytes.size.toLong(), file.length())
        } finally { stream.close() }
        assertTrue(closed)
        assertFalse(file.exists())
        assertThrows(IOException::class.java) { stream.readAt(0, ByteArray(1), 0, 1) }
    }
}
