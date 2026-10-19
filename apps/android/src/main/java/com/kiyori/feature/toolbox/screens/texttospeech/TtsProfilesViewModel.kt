package com.kiyori.feature.toolbox.screens.texttospeech

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class TtsProfilesState(
    val snapshot: SpeechServiceProfilesPreferences.TtsProfilesSnapshot? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val draft: TtsProfileDraft? = null,
)

internal data class TtsProfileDraft(
    val original: SpeechServiceProfilesPreferences.TtsProfile,
    val edited: SpeechServiceProfilesPreferences.TtsProfile = original,
) { val dirty get() = original != edited }

/** 仅投影原配置 owner；两个页面不持有第二份持久默认服务。 */
internal class TtsProfilesViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = SpeechServiceProfilesPreferences(application)
    private val mutableState = MutableStateFlow(TtsProfilesState())
    val state = mutableState.asStateFlow()

    private var observation: Job? = null
    init { reload() }

    fun reload() {
        observation?.cancel()
        mutableState.update { it.copy(error = null) }
        observation = viewModelScope.launch {
            try {
                preferences.ttsProfilesSnapshotFlow.collect { snapshot -> mutableState.update {
                    val draft = it.draft
                    it.copy(snapshot = snapshot, draft = if (draft == null || !draft.dirty) TtsProfileDraft(snapshot.current) else draft)
                } }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(error = "无法读取语音配置，请检查已保存的数据") }
            }
        }
    }

    fun select(id: String) {
        if (id != mutableState.value.snapshot?.current?.id) operation { preferences.selectTtsProfile(id) }
    }
    fun edit(change: (SpeechServiceProfilesPreferences.TtsProfile) -> SpeechServiceProfilesPreferences.TtsProfile) {
        if (!mutableState.value.saving) mutableState.update { state ->
            state.copy(draft = state.draft?.let { it.copy(edited = change(it.edited)) })
        }
    }
    fun discard() { mutableState.update { it.copy(draft = it.snapshot?.current?.let(::TtsProfileDraft)) } }
    fun save(onSaved: () -> Unit) = operation(onSaved) {
        val draft = checkNotNull(mutableState.value.draft)
        check(draft.original.id == preferences.getCurrentTtsProfile().id) { "当前配置已经改变" }
        val saved = preferences.updateTtsProfile(draft.edited, expectedProfile = draft.original)
        mutableState.update { it.copy(draft = TtsProfileDraft(saved)) }
    }
    fun create(name: String, type: VoiceServiceFactory.VoiceServiceType, onSaved: () -> Unit) = operation(onSaved) {
        val base = preferences.getCurrentTtsProfile()
        preferences.createTtsProfile(name, base.copy(serviceType = type, httpConfig = OfficialTtsPresets.config(type),
            vitsConfig = com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
            cleanerRegexs = com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.DEFAULT_TTS_CLEANER_REGEXS,
            speechRate = 1f, pitch = 1f))
    }
    fun delete(id: String) = operation { preferences.deleteTtsProfile(id) }
    fun dismissError() { mutableState.update { if (it.snapshot == null) it else it.copy(error = null) } }

    private fun operation(onSaved: () -> Unit = {}, action: suspend () -> Unit) {
        if (mutableState.value.saving) return
        mutableState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                // 开始写入后完成原 profile 与 legacy 投影，不允许导航取消留下两份不一致配置。
                withContext(NonCancellable + Dispatchers.IO) { action(); VoiceServiceFactory.resetInstance() }
                onSaved()
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(error = "语音配置操作失败，请重新读取配置后重试") }
            } finally { mutableState.update { it.copy(saving = false) } }
        }
    }
}
