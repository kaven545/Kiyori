package com.kiyori.runtime.api.speech

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DoubaoAsrProtocolTest {
    @Test fun requestMatchesObservedEnvelopeFixture() {
        // 对应参考 Python encode_request('StartTask', 'key') 的固定字节，不用被测编码器造期望值。
        val expected = "12036b65791a0a566f69636547656e69652a0953746172745461736b32027b7d"
        assertEquals(expected, DoubaoAsrProtocol.request("StartTask", "key").joinToString("") { "%02x".format(it) })
    }

    @Test fun decodesObservedResponseAndSkipsUnknownFields() {
        val bytes = byteArrayOf(0x0a, 0x01, 't'.code.toByte(), 0x22, 0x01, 'e'.code.toByte(), 0x28, 0x00,
            0x78, 0x01, 0x82.toByte(), 0x01, 0x02, 0x03, 0x04)
        val result = DoubaoAsrProtocol.response(bytes)
        assertEquals("t", result.getString("task_id"))
        assertEquals("e", result.getString("event"))
        assertEquals(0L, result.getLong("status_code"))
        assertEquals(3, result.length())
    }

    @Test fun rejectsTruncationOverflowWrongWireAndInvalidUtf8() {
        listOf(byteArrayOf(0), byteArrayOf(0x80.toByte()), ByteArray(10) { 0xff.toByte() },
            byteArrayOf(0x22, 0x02, 0x01), byteArrayOf(0x20, 0), byteArrayOf(0x22, 0x01, 0xff.toByte()),
            byteArrayOf(0x2a, 0), byteArrayOf(0x1b)).forEach { bytes ->
            assertThrows(Exception::class.java) { DoubaoAsrProtocol.response(bytes) }
        }
    }

    @Test fun guestBootstrapUsesServerValuesAndRejectsChangedPage() {
        val html = "<script>window._ROUTER_DATA = {\"loaderData\":{\"chat_layout\":{\"chat_layout\":{\"launchCore\":{\"web_id\":\"123456\"},\"pc_version\":\"1.2\",\"aid\":\"123\"}}}};</script>"
        val result = DoubaoAsrClient.guestParameters(html)
        assertEquals("123456", result["device_id"])
        assertEquals("1.2", result["pc_version"])
        assertFalse(result.keys.any { it.contains("cookie", true) || it == "ttwid" })
        listOf("<html></html>", html.replace("123456", "000000"), html.replace("123456", "identity"),
            html.replace("\"123\"", "\"bad-aid\"")).forEach { invalid ->
            assertThrows(Exception::class.java) { DoubaoAsrClient.guestParameters(invalid) }
        }
    }

    @Test fun pcmBoundariesAndWavHeaderPreserveAllSamples() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("speech-pcm-test").toFile()
        try {
            val pcm = File(root, "audio.pcm")
            pcm.writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5))
            SpeechPcmAudio.withWav(pcm) { wav ->
                val all = wav.readBytes()
                assertEquals(50, all.size)
                assertEquals(6, ByteBuffer.wrap(all, 40, 4).order(ByteOrder.LITTLE_ENDIAN).int)
                assertArrayEquals(pcm.readBytes(), all.copyOfRange(44, all.size))
            }
            assertEquals(listOf("audio.pcm"), root.list()!!.toList())
            pcm.writeBytes(byteArrayOf(1))
            assertThrows(IllegalArgumentException::class.java) { SpeechPcmAudio.validate(pcm) }
            pcm.writeBytes(byteArrayOf())
            assertThrows(IllegalArgumentException::class.java) { SpeechPcmAudio.validate(pcm) }
            RandomAccessFile(pcm, "rw").use { it.setLength(SpeechPcmAudio.MAX_BYTES + 2) }
            assertThrows(IllegalArgumentException::class.java) { SpeechPcmAudio.validate(pcm) }
            Unit
        } finally { root.deleteRecursively() }
    }

    @Test fun httpParsingNeverTreatsJsonErrorAsRecognizedText() {
        assertEquals("hello", SpeechHttpTranscription.parseText("{\"text\":\"hello\"}", false))
        assertThrows(Exception::class.java) { SpeechHttpTranscription.parseText("{\"error\":\"bad\"}", false) }
        assertThrows(Exception::class.java) { SpeechHttpTranscription.parseText("{\"results\":{}}", true) }
        assertThrows(Exception::class.java) { SpeechHttpTranscription.parseText("<html>service error</html>", false) }
        assertThrows(Exception::class.java) { SpeechHttpTranscription.parseText("{\"results\":{\"channels\":[{\"alternatives\":[{\"transcript\":123}]}]}}", true) }
        assertEquals("hi", SpeechHttpTranscription.parseText("{\"results\":{\"channels\":[{\"alternatives\":[{\"transcript\":\"hi\"}]}]}}", true))
    }
}
