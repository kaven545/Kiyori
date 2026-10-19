package com.kiyori.feature.toolbox.screens.speechtotext

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SpeechProfilesState(
    val snapshot: SpeechServiceProfilesPreferences.SttProfilesSnapshot? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val draft: SpeechProfileDraft? = null,
)

internal data class SpeechProfileDraft(
    val original: SpeechServiceProfilesPreferences.SttProfile,
    val edited: SpeechServiceProfilesPreferences.SttProfile = original,
) { val dirty get() = original != edited }

/** 仅投影原配置 owner；两个页面不持有第二份持久默认服务。 */
internal class SpeechProfilesViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = SpeechServiceProfilesPreferences(application)
    private val mutableState = MutableStateFlow(SpeechProfilesState())
    val state = mutableState.asStateFlow()

    private var observation: Job? = null
    init { reload() }

    fun reload() {
        observation?.cancel()
        mutableState.update { it.copy(error = null) }
        observation = viewModelScope.launch {
            try {
                preferences.sttProfilesSnapshotFlow.collect { snapshot -> mutableState.update {
                    val draft = it.draft
                    it.copy(snapshot = snapshot, draft = if (draft == null || !draft.dirty) SpeechProfileDraft(snapshot.current) else draft)
                } }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(error = "无法读取语音配置，请检查已保存的数据") }
            }
        }
    }

    fun select(id: String) {
        if (id != mutableState.value.snapshot?.current?.id) operation { preferences.selectSttProfile(id) }
    }
    fun edit(change: (SpeechServiceProfilesPreferences.SttProfile) -> SpeechServiceProfilesPreferences.SttProfile) {
        if (!mutableState.value.saving) mutableState.update { state ->
            state.copy(draft = state.draft?.let { it.copy(edited = change(it.edited)) })
        }
    }
    fun discard() { mutableState.update { it.copy(draft = it.snapshot?.current?.let(::SpeechProfileDraft)) } }
    fun save(onSaved: () -> Unit) = operation(onSaved) {
        val draft = checkNotNull(mutableState.value.draft)
        check(draft.original.id == preferences.getCurrentSttProfile().id) { "当前配置已经改变" }
        val saved = preferences.updateSttProfile(draft.edited, expectedProfile = draft.original)
        mutableState.update { it.copy(draft = SpeechProfileDraft(saved)) }
    }
    fun create(name: String, type: SpeechServiceFactory.SpeechServiceType, onSaved: () -> Unit) = operation(onSaved) {
        val base = preferences.getCurrentSttProfile()
        preferences.createSttProfile(name, base.copy(serviceType = type, httpConfig = SpeechServicesPreferences.SttHttpConfig("", "", "")))
    }
    fun delete(id: String) = operation { preferences.deleteSttProfile(id) }
    fun dismissError() { mutableState.update { if (it.snapshot == null) it else it.copy(error = null) } }

    private fun operation(onSaved: () -> Unit = {}, action: suspend () -> Unit) {
        if (mutableState.value.saving) return
        mutableState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                // 开始写入后完成原 profile 与 legacy 投影，不允许导航取消留下两份不一致配置。
                withContext(NonCancellable + Dispatchers.IO) { action(); SpeechServiceFactory.resetInstance() }
                onSaved()
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(error = "语音配置操作失败，请重新读取配置后重试") }
            } finally { mutableState.update { it.copy(saving = false) } }
        }
    }
}
