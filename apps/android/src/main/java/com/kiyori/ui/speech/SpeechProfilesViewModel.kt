package com.kiyori.ui.speech

import android.app.Application
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfilesSnapshot
import com.kiyori.runtime.api.speech.OfficialSttPresets
import com.kiyori.runtime.api.speech.SpeechServiceFactory

internal typealias SpeechProfilesState = SpeechEditorState<SttProfile, SttProfilesSnapshot>

internal class SpeechProfilesViewModel(application: Application) :
    SpeechEditorViewModel<SttProfile, SttProfilesSnapshot>(
        application,
        snapshots = { sttProfilesSnapshotFlow },
        active = { it.current },
        idOf = { it.id },
        resetService = { SpeechServiceFactory.resetInstance() },
    ) {
    fun create(name: String, type: SpeechServiceFactory.SpeechServiceType) = begin { base ->
        base.copy(
            name = name.trim(),
            serviceType = type,
            httpConfig = OfficialSttPresets.defaultConfig(type),
        )
    }

    override suspend fun commit(draft: SpeechDraft<SttProfile>) {
        if (draft.creating) {
            preferences.createSttProfileIfCurrent(draft.edited.name, draft.edited, draft.original)
        } else {
            preferences.updateSttProfile(draft.edited, expectedProfile = draft.original)
        }
    }

    override suspend fun switchTo(id: String) = preferences.selectSttProfile(id)
    override suspend fun remove(id: String) = preferences.deleteSttProfile(id)
}
