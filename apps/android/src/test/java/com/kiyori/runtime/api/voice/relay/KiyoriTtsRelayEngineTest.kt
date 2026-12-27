package com.kiyori.runtime.api.voice.relay

import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfilesSnapshot
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.VitsTtsPackageConfig
import com.kiyori.runtime.api.voice.TtsAudioFiles
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriTtsRelayEngineTest {
    private val cloud = TtsProfile(
        id = "cloud",
        name = "Local",
        serviceType = VoiceServiceType.HTTP_TTS,
        httpConfig = TtsHttpConfig(urlTemplate = "", apiKey = "", headers = emptyMap(), voiceId = "Narrator"),
        vitsConfig = VitsTtsPackageConfig(),
        cleanerRegexs = emptyList(),
        speechRate = 1f,
        pitch = 1f,
        createdAt = 1L,
        updatedAt = 1L,
    )
    private val local = cloud.copy(
        id = "local",
        name = "Narrator",
        serviceType = VoiceServiceType.VITS_TTS,
        httpConfig = cloud.httpConfig.copy(voiceId = "Voice-A"),
    )
    private val snapshot = TtsProfilesSnapshot(listOf(cloud, local), current = cloud)

    @Test
    fun defaultsFollowRelaySelectionAndOnlyUnpinnedDefaultsFollowCurrent() {
        for (hint in listOf(null, " ", "kiyori-default-zh-cn")) {
            assertEquals(cloud, KiyoriTtsRelayEngine.selectProfile(snapshot, "", TtsRelaySource.SYSTEM_TTS, hint))
            assertEquals(local, KiyoriTtsRelayEngine.selectProfile(snapshot, local.id, TtsRelaySource.SYSTEM_TTS, hint))
            assertThrows(IllegalStateException::class.java) {
                KiyoriTtsRelayEngine.selectProfile(snapshot, "deleted", TtsRelaySource.SYSTEM_TTS, hint)
            }
        }
    }

    @Test
    fun httpMatchesExactIdBeforeNameBeforeVoiceIdAndAllowsOverridingAPin() {
        fun resolve(hint: String) =
            KiyoriTtsRelayEngine.selectProfile(snapshot, "deleted", TtsRelaySource.HTTP_RELAY, hint)

        assertEquals(local, resolve(" local "))
        assertEquals(cloud, resolve("LOCAL"))
        assertEquals(local, resolve("nArRaToR"))
        assertEquals(local, resolve("voice-a"))
        assertEquals(local, resolve("kiyori-profile-local"))
    }

    @Test
    fun deletedTargetsCannotReachEngineCreationViaCurrentOrMatchingAlias() {
        val remaining = cloud.copy(httpConfig = cloud.httpConfig.copy(voiceId = "kiyori-profile-local"))
        val afterDeletion = TtsProfilesSnapshot(listOf(remaining), current = remaining)
        val creations = mutableListOf<String>()
        fun request(source: TtsRelaySource, hint: String?, pin: String = "") {
            val profile = KiyoriTtsRelayEngine.selectProfile(afterDeletion, pin, source, hint)
            creations += profile.id
        }

        for (source in TtsRelaySource.entries) {
            assertThrows(IllegalStateException::class.java) { request(source, null, local.id) }
        }
        for (source in listOf(TtsRelaySource.READER, TtsRelaySource.PREVIEW)) {
            assertThrows(IllegalArgumentException::class.java) { request(source, local.id) }
        }
        for (source in listOf(TtsRelaySource.SYSTEM_TTS, TtsRelaySource.HTTP_RELAY)) {
            assertThrows(IllegalArgumentException::class.java) { request(source, "kiyori-profile-local") }
            assertThrows(IllegalArgumentException::class.java) { request(source, "kiyori-profile-") }
            assertThrows(IllegalArgumentException::class.java) { request(source, "unknown", remaining.id) }
        }
        assertTrue(creations.isEmpty())
        request(TtsRelaySource.SYSTEM_TTS, "kiyori-profile-cloud")
        assertEquals(listOf(remaining.id), creations)
    }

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
