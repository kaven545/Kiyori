package com.kiyori.data.preferences

import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.flowOf
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType

class SpeechServicesDefaultProfileTest {
    @Test fun `initial STT is default local while explicit legacy selection and credentials survive`() = runBlocking {
        val legacy: SpeechServicesPreferences = mock()
        whenever(legacy.hasStoredSttSettings()).thenReturn(false)
        whenever(legacy.sttServiceTypeFlow).thenReturn(flowOf(SpeechServicesPreferences.DEFAULT_STT_SERVICE_TYPE))
        whenever(legacy.sttHttpConfigFlow).thenReturn(flowOf(SpeechServicesPreferences.DEFAULT_STT_HTTP_PRESET))
        val fresh = SpeechServiceProfilesPreferences.initialSttProfile(legacy, "默认配置", "已迁移配置", 1)
        assertEquals("默认配置", fresh.name)
        assertEquals(SpeechServiceType.SHERPA_NCNN, fresh.serviceType)
        whenever(legacy.hasStoredSttSettings()).thenReturn(true)
        whenever(legacy.sttServiceTypeFlow).thenReturn(flowOf(SpeechServiceType.OPENAI_STT))
        val config = SpeechServicesPreferences.SttHttpConfig("https://fixture.test/audio/transcriptions", "fixture-key", "whisper-1")
        whenever(legacy.sttHttpConfigFlow).thenReturn(flowOf(config))
        val migrated = SpeechServiceProfilesPreferences.initialSttProfile(legacy, "默认配置", "已迁移配置", 2)
        assertEquals("已迁移配置", migrated.name)
        assertEquals(SpeechServiceType.OPENAI_STT, migrated.serviceType)
        assertEquals(config, migrated.httpConfig)
    }
    @Test
    fun `next preset carries the verified request contract`() {
        val config = SpeechServicesPreferences.DEFAULT_NEXT_TTS_PRESET

        assertEquals("GET", config.httpMethod)
        assertEquals("audio/mpeg", config.contentType)
        assertEquals("zh-CN-XiaoxiaoNeural", config.voiceId)
        assertEquals(
            SpeechServicesPreferences.HttpTtsRateParameterMode.OFFSET_PERCENT,
            config.rateParameterMode,
        )
        assertTrue(config.urlTemplate.contains("t={text}"))
        assertTrue(config.urlTemplate.contains("v={voice}"))
        assertTrue(config.urlTemplate.contains("r={rate}"))
        assertFalse(config.urlTemplate.contains("api_key={apiKey}"))
    }

    @Test
    fun `new install chooses next while legacy settings choose migrated profile`() {
        val legacy = sampleProfile("legacy")
        val next = sampleProfile(SpeechServicesPreferences.DEFAULT_NEXT_TTS_PROFILE_ID)

        assertEquals(next, SpeechServiceProfilesPreferences.chooseInitialTtsProfile(false, legacy, next))
        assertEquals(legacy, SpeechServiceProfilesPreferences.chooseInitialTtsProfile(true, legacy, next))
    }

    private fun sampleProfile(id: String): SpeechServiceProfilesPreferences.TtsProfile =
        SpeechServiceProfilesPreferences.TtsProfile(
            id = id,
            name = id,
            serviceType = VoiceServiceFactory.VoiceServiceType.HTTP_TTS,
            httpConfig = SpeechServicesPreferences.DEFAULT_NEXT_TTS_PRESET,
            vitsConfig = SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
            cleanerRegexs = emptyList(),
            speechRate = 1.0f,
            pitch = 1.0f,
            createdAt = 1L,
            updatedAt = 1L,
        )
}
