package com.kiyori.ui.speech

import android.app.Application
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfilesSnapshot
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import com.kiyori.runtime.api.voice.VoiceServiceFactory

internal typealias TtsProfilesState = SpeechEditorState<TtsProfile, TtsProfilesSnapshot>

internal class TtsProfilesViewModel(application: Application) :
    SpeechEditorViewModel<TtsProfile, TtsProfilesSnapshot>(
        application,
        snapshots = { ttsProfilesSnapshotFlow },
        active = { it.current },
        idOf = { it.id },
        resetService = { VoiceServiceFactory.resetInstance() },
    ) {
    fun create(name: String, type: VoiceServiceFactory.VoiceServiceType) = begin { base ->
        base.copy(
            name = name.trim(),
            serviceType = type,
            httpConfig = OfficialTtsPresets.config(type),
            vitsConfig = SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
            cleanerRegexs = SpeechServicesPreferences.DEFAULT_TTS_CLEANER_REGEXS,
            speechRate = SpeechServicesPreferences.DEFAULT_TTS_SPEECH_RATE,
            pitch = SpeechServicesPreferences.DEFAULT_TTS_PITCH,
        )
    }

    override suspend fun commit(draft: SpeechDraft<TtsProfile>) {
        if (draft.creating) {
            preferences.createTtsProfileIfCurrent(draft.edited.name, draft.edited, draft.original)
        } else {
            preferences.updateTtsProfile(draft.edited, expectedProfile = draft.original)
        }
    }

    override suspend fun switchTo(id: String) = preferences.selectTtsProfile(id)
    override suspend fun remove(id: String) = preferences.deleteTtsProfile(id)
}
