package com.kiyori.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.runtime.api.speech.OfficialSttPresets
import kotlinx.serialization.json.Json
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

/** 使用真实 DataStore edit/序列化逻辑和同一个内存存储；不把 Windows 文件重命名当 Android 存储证据。 */
class SpeechProfilesIntegrationTest {
    @Test fun ttsSnapshotAndCasProtectSharedProfileWithoutChangingStt() = runBlocking {
        val (settings, workbench, _) = fixture()
        val stt = settings.getCurrentSttProfile()
        val original = settings.getCurrentTtsProfile()
        val configured = original.copy(name = "讯飞", serviceType = VoiceServiceType.XFYUN_TTS,
            httpConfig = original.httpConfig.copy(appId = "fixture-id", apiKey = "fixture-key", apiSecret = "fixture-secret", resourceId = "fixture-resource"))
        val saved = settings.updateTtsProfile(configured, expectedProfile = original)
        assertEquals(saved, workbench.ttsProfilesSnapshotFlow.first().current)
        assertEquals(configured.httpConfig, workbench.getCurrentTtsProfile().httpConfig)
        assertTrue(runCatching { workbench.updateTtsProfile(original.copy(name = "stale"), expectedProfile = original) }.isFailure)
        assertEquals(saved, workbench.getCurrentTtsProfile())
        assertEquals(stt, settings.getCurrentSttProfile())
        assertTrue(runCatching { settings.deleteTtsProfile(saved.id) }.isFailure)
    }
    private class MemoryStore(initial: Preferences) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = mutex.withLock {
            transform(state.value).also { state.value = it }
        }
    }
    private suspend fun fixture(): Triple<SpeechServiceProfilesPreferences, SpeechServiceProfilesPreferences, StateFlow<SpeechServiceType>> {
        val initial = SpeechServiceProfilesPreferences.SttProfile("initial", "Local", SpeechServiceType.SHERPA_NCNN,
            SpeechServicesPreferences.SttHttpConfig("", "", ""), 1, 1)
        val tts = SpeechServiceProfilesPreferences.TtsProfile("tts", "TTS", VoiceServiceType.SIMPLE_TTS,
            SpeechServicesPreferences.DEFAULT_HTTP_TTS_PRESET, SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
            emptyList(), 1f, 1f, 1, 1)
        val store = MemoryStore(mutablePreferencesOf(
            stringPreferencesKey("stt_profiles") to SpeechServiceProfilesPreferences.json.encodeToString(listOf(initial)),
            stringPreferencesKey("tts_profiles") to SpeechServiceProfilesPreferences.json.encodeToString(listOf(tts)),
            stringPreferencesKey("current_stt_profile_id") to initial.id,
            stringPreferencesKey("current_tts_profile_id") to tts.id,
        ))
        val legacy: SpeechServicesPreferences = mock()
        val projected = MutableStateFlow(initial.serviceType)
        whenever(legacy.saveSttSettings(any(), any())).thenAnswer { projected.value = it.getArgument(0); Unit }
        whenever(legacy.ttsServiceTypeFlow).thenReturn(flowOf(tts.serviceType))
        whenever(legacy.ttsHttpConfigFlow).thenReturn(flowOf(tts.httpConfig))
        whenever(legacy.ttsVitsPackageConfigFlow).thenReturn(flowOf(tts.vitsConfig))
        whenever(legacy.ttsCleanerRegexsFlow).thenReturn(flowOf(tts.cleanerRegexs))
        whenever(legacy.ttsSpeechRateFlow).thenReturn(flowOf(tts.speechRate))
        whenever(legacy.ttsPitchFlow).thenReturn(flowOf(tts.pitch))
        return Triple(SpeechServiceProfilesPreferences(store, legacy), SpeechServiceProfilesPreferences(store, legacy), projected)
    }

    @Test fun bothEntrancesObserveSameSelectionAndTtsSaveCannotOverwriteStt() = runBlocking {
        val (settings, workbench, projected) = fixture()
        val initial = settings.getCurrentSttProfile()
        val doubao = settings.createSttProfile("豆包", initial.copy(serviceType = SpeechServiceType.DOUBAO_WEB_STT))
        assertEquals(doubao, workbench.sttProfilesSnapshotFlow.first().current)
        assertEquals(SpeechServiceType.DOUBAO_WEB_STT, projected.value)
        settings.syncTtsFromLegacyPreferences()
        assertEquals(doubao, workbench.getCurrentSttProfile())
        workbench.selectSttProfile(initial.id)
        val snapshot = settings.sttProfilesSnapshotFlow.first()
        assertEquals(initial, snapshot.current)
        assertEquals(setOf(initial.id, doubao.id), snapshot.profiles.map { it.id }.toSet())
        settings.deleteSttProfile(doubao.id)
        assertEquals(listOf(initial), workbench.sttProfilesSnapshotFlow.first().profiles)
    }

    @Test fun staleDraftCannotOverwriteAnotherEntranceAndActiveDeletionIsRejected() = runBlocking {
        val (first, second, _) = fixture()
        val original = first.getCurrentSttProfile()
        val saved = second.updateSttProfile(original.copy(name = "其他入口的新名称"), expectedProfile = original)
        val conflict = runCatching { first.updateSttProfile(original.copy(name = "过期草稿"), expectedProfile = original) }.exceptionOrNull()
        assertTrue(conflict is IllegalStateException)
        assertEquals(saved, first.getCurrentSttProfile())
        assertTrue(runCatching { first.deleteSttProfile(saved.id) }.isFailure)
        assertEquals(saved, second.sttProfilesSnapshotFlow.first().current)
    }

    @Test fun officialCredentialsRoundTripThroughSameOwnerWithoutChangingOtherProfiles() = runBlocking {
        val (settings, workbench, _) = fixture()
        val local = settings.getCurrentSttProfile()
        val config = OfficialSttPresets.defaultConfig(SpeechServiceType.TENCENT_STT)
            .copy(apiKey = "fixture-secret", accessKey = "fixture-id", appId = "123")
        val official = settings.createSttProfile("腾讯云", local.copy(serviceType = SpeechServiceType.TENCENT_STT, httpConfig = config))
        assertEquals(config, workbench.getCurrentSttProfile().httpConfig)
        settings.syncTtsFromLegacyPreferences()
        assertEquals(official, workbench.getCurrentSttProfile())
        workbench.selectSttProfile(local.id)
        assertEquals(local, settings.getCurrentSttProfile())
        assertEquals(config, settings.sttProfilesSnapshotFlow.first().profiles.first { it.id == official.id }.httpConfig)
    }

    @Test fun legacyHttpConfigurationDecodesWithEmptyAdditionalCredentials() {
        val old = Json.decodeFromString<SpeechServicesPreferences.SttHttpConfig>(
            """{"endpointUrl":"https://example.com/audio/transcriptions","apiKey":"fixture","modelName":"whisper-1"}""")
        assertEquals("", old.appId); assertEquals("", old.accessKey); assertEquals("", old.apiSecret)
        assertEquals("fixture", old.apiKey)
    }

    @Test fun switchingBeforeSaveRejectsAStaleEditorForBothEngines() = runBlocking {
        val (editor, workbench, projected) = fixture()
        val previousInput = editor.getCurrentSttProfile()
        val previousOutput = editor.getCurrentTtsProfile()
        val input = workbench.createSttProfile("Second input", previousInput.copy(serviceType = SpeechServiceType.DOUBAO_WEB_STT))
        val output = workbench.createTtsProfile("Second output", previousOutput)
        assertTrue(runCatching { editor.updateSttProfile(previousInput.copy(name = "stale"), previousInput) }.isFailure)
        assertTrue(runCatching { editor.updateTtsProfile(previousOutput.copy(name = "stale"), previousOutput) }.isFailure)
        assertTrue(runCatching { editor.createSttProfileIfCurrent("stale", previousInput, previousInput) }.isFailure)
        assertTrue(runCatching { editor.createTtsProfileIfCurrent("stale", previousOutput, previousOutput) }.isFailure)
        assertEquals(listOf(previousInput, input), editor.sttProfilesSnapshotFlow.first().profiles)
        assertEquals(listOf(previousOutput, output), editor.ttsProfilesSnapshotFlow.first().profiles)
        assertEquals(output, editor.getCurrentTtsProfile())
        assertEquals(input, editor.getCurrentSttProfile())
        assertEquals(input.serviceType, projected.value)
    }

    @Test fun invalidSelectionsAndNonfiniteRatesLeaveBothActiveProfilesIntact() = runBlocking {
        val (editor, workbench, _) = fixture()
        val input = editor.getCurrentSttProfile()
        val output = editor.getCurrentTtsProfile()
        assertTrue(runCatching { workbench.selectTtsProfile("missing") }.isFailure)
        assertTrue(runCatching { workbench.selectSttProfile("missing") }.isFailure)
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, 0f, -1f)) {
            assertTrue(runCatching { workbench.updateTtsProfile(output.copy(pitch = bad)) }.isFailure)
            assertTrue(runCatching { workbench.updateTtsProfile(output.copy(speechRate = bad)) }.isFailure)
        }
        assertEquals(input, editor.getCurrentSttProfile())
        assertEquals(output, editor.getCurrentTtsProfile())
    }
}
