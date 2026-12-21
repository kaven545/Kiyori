package com.kiyori.ui.speech

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Typed separately for each engine. Never put a draft or a secret into a saved-state bundle. */
internal abstract class SpeechEditorViewModel<P : Any, S : Any>(
    application: Application,
    snapshots: SpeechServiceProfilesPreferences.() -> Flow<S>,
    private val active: (S) -> P,
    private val idOf: (P) -> String,
    private val resetService: () -> Unit,
) : AndroidViewModel(application) {
    protected val preferences = SpeechServiceProfilesPreferences(application)
    private val source = preferences.snapshots().flowOn(Dispatchers.Default)
    private val mutable = MutableStateFlow(SpeechEditorState<P, S>())
    val state = mutable.asStateFlow()
    private var observation: Job? = null

    init { reload() }

    fun reload() {
        if (state.value.saving) return
        mutable.update { it.copy(error = null) }
        observe()
    }

    private fun observe() {
        observation?.cancel()
        observation = viewModelScope.launch {
            try {
                source.collect { snapshot -> mutable.update { it.receive(snapshot, active(snapshot)) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage(R.string.ki_voice_read_failed)
            }
        }
    }

    private fun errorMessage(id: Int) {
        mutable.update { it.copy(error = getApplication<Application>().getString(id)) }
    }

    fun edit(change: (P) -> P) {
        val current = state.value
        val draft = current.draft ?: return
        if (!current.saving) mutable.value = current.copy(draft = draft.copy(edited = change(draft.edited)))
    }

    protected fun begin(template: (P) -> P) {
        val current = state.value
        val profile = active(current.snapshot ?: return)
        if (!current.saving && current.draft?.dirty != true) {
            mutable.value = current.copy(draft = SpeechDraft(profile, template(profile), creating = true), error = null)
        }
    }

    fun discard() {
        mutable.update { current ->
            if (current.saving) current
            else current.copy(draft = current.snapshot?.let { SpeechDraft(active(it)) })
        }
    }

    fun dismissError() {
        mutable.update { if (it.snapshot == null) it else it.copy(error = null) }
    }

    protected abstract suspend fun commit(draft: SpeechDraft<P>)
    protected abstract suspend fun switchTo(id: String)
    protected abstract suspend fun remove(id: String)

    fun select(id: String) {
        val current = state.value
        if (idOf(active(current.snapshot ?: return)) == id) return
        operation { switchTo(id) }
    }

    fun delete(id: String) = operation(changesActive = false) { remove(id) }

    fun save(onSaved: () -> Unit) {
        val draft = state.value.draft ?: return
        if (draft.dirty) operation(onSaved = onSaved, commitsDraft = true) { commit(draft) }
    }

    private fun operation(
        changesActive: Boolean = true,
        commitsDraft: Boolean = false,
        onSaved: () -> Unit = {},
        action: suspend () -> Unit,
    ) {
        if (state.value.saving) return
        observation?.cancel()
        mutable.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                // Refresh the snapshot before resuming a guarded selection or returning to a workbench.
                val snapshot = withContext(NonCancellable + Dispatchers.IO) {
                    action()
                    source.first()
                }
                mutable.update { current ->
                    val received = current.receive(snapshot, active(snapshot))
                    if (commitsDraft) received.copy(draft = SpeechDraft(active(snapshot))) else received
                }
                if (changesActive) {
                    try {
                        withContext(NonCancellable + Dispatchers.IO) { resetService() }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        errorMessage(R.string.ki_voice_reset_failed)
                        return@launch
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage(R.string.ki_voice_write_failed)
                return@launch
            } finally {
                mutable.update { it.copy(saving = false) }
                observe()
            }
            // onSaved can synchronously select a second profile. Release the saving gate first.
            onSaved()
        }
    }
}
