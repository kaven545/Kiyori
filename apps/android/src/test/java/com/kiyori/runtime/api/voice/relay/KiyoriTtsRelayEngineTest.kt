package com.kiyori.runtime.api.voice.relay

import com.kiyori.runtime.api.voice.TtsAudioFiles
import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriTtsRelayEngineTest {
    @Test
    fun voiceNameRoundTripsProfileId() {
        val voice = KiyoriTtsRelayEngine.voiceNameForProfile("doubao-1")
        assertEquals("kiyori-profile-doubao-1", voice)
        assertEquals("doubao-1", KiyoriTtsRelayEngine.profileIdFromVoiceName(voice))
        assertNull(KiyoriTtsRelayEngine.profileIdFromVoiceName("other-engine-voice"))
    }

    @Test
    fun wavFastPathParsesStandardPcm16AndStreamsExactPayload() {
        val temp = File.createTempFile("kiyori-relay-wav-", ".wav")
        try {
            val samples = ShortArray(240) { i -> ((i * 137) % 30000).toShort() }
            TtsAudioFiles.writeWav(temp, samples, 24_000)
            assertEquals("audio/wav", KiyoriTtsRelayEngine.detectAudioMime(temp))

            var headerRate = 0
            var headerChannels = 0
            var streamedBytes = 0
            val ok = KiyoriTtsRelayEngine.tryStreamWavPcm16(
                file = temp,
                isCancelled = { false },
                onFormat = { rate, ch ->
                    headerRate = rate
                    headerChannels = ch
                },
                onPcmChunk = { _, len -> streamedBytes += len },
            )
            assertTrue(ok)
            assertEquals(24_000, headerRate)
            assertEquals(1, headerChannels)
            assertEquals(samples.size * 2, streamedBytes)
        } finally {
            temp.delete()
        }
    }

    @Test
    fun legadoHttpTtsJsonContainsLoopbackEndpointAndAuthHeaderWhenConfigured() {
        val jsonStr = KiyoriHttpTtsRelayServer.buildLegadoHttpTtsJson(
            name = "Kiyori 测试",
            port = 18765,
            token = "secret-token",
            format = "mp3",
        )
        val array = JSONArray(jsonStr)
        assertEquals(1, array.length())
        val item = array.getJSONObject(0)
        assertEquals("Kiyori 测试", item.getString("name"))
        assertTrue(item.getString("url").startsWith("http://127.0.0.1:18765/tts?"))
        assertTrue(item.getString("url").contains("format=mp3"))
        assertEquals("audio/mpeg", item.getString("contentType"))
        assertTrue(item.getString("header").contains("Bearer secret-token"))
    }

    @Test
    fun sanitizeErrorRedactsBearerTokensAndUrls() {
        val err = IllegalStateException("HTTP 401 Authorization Bearer sk-123456789 at https://api.example.com/v1/tts")
        val sanitized = KiyoriTtsRelayEngine.sanitizeError(err)
        assertFalse(sanitized.contains("sk-123456789"))
        assertFalse(sanitized.contains("api.example.com"))
        assertTrue(sanitized.contains("Bearer ***"))
        assertTrue(sanitized.contains("[URL]"))
    }
}
