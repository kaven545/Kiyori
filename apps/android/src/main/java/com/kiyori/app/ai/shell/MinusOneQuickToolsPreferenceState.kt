package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.data.preferences.MinusOneQuickToolsPreferences
import com.kiyori.data.preferences.MinusOneQuickToolsState
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CancellationException

/** 仅保存加载/保存的 UI 生命周期；配置事实始终由 DataStore 发出。 */
internal class MinusOneQuickToolsPreferenceState(val owner: MinusOneQuickToolsPreferences) {
    var value by mutableStateOf<MinusOneQuickToolsState?>(null)
        internal set
    var saving by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        internal set
    var loadFailed by mutableStateOf(false)
        internal set
    var reload by mutableIntStateOf(0)
        private set
    fun retry() { reload++ }
    fun clearTransientError() { if (!loadFailed) errorMessage = null }
    suspend fun save(block: suspend MinusOneQuickToolsPreferences.() -> Unit): Boolean {
        if (saving || value == null || loadFailed) return false
        saving = true
        errorMessage = null
        return try {
            owner.block()
            true
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            KiyoriLogger.e("MinusOneQuickTools", "快捷工具偏好保存失败", failure)
            errorMessage = "保存快捷工具失败（${failure.javaClass.simpleName}），请重试。"
            false
        } finally { saving = false }
    }
}

@Composable
internal fun rememberMinusOneQuickToolsPreferences(): MinusOneQuickToolsPreferenceState {
    val context = LocalContext.current.applicationContext
    val state = remember(context) { MinusOneQuickToolsPreferenceState(MinusOneQuickToolsPreferences(context)) }
    LaunchedEffect(state, state.reload) {
        state.loadFailed = false
        state.errorMessage = null
        try { state.owner.data.collect { state.value = it }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            KiyoriLogger.e("MinusOneQuickTools", "快捷工具偏好读取失败", failure)
            state.loadFailed = true
            state.errorMessage = "读取快捷工具失败（${failure.javaClass.simpleName}），请重试。原配置未被覆盖。"
        }
    }
    return state
}

@Composable
internal fun MinusOneQuickToolsPreferenceNotice(state: MinusOneQuickToolsPreferenceState) {
    state.errorMessage?.let { message ->
        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = KiyoriUiShapes.control) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text(message, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                if (state.loadFailed) TextButton(onClick = state::retry) { Text("重新读取") }
            }
        }
    }
    if (state.value == null && !state.loadFailed || state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
}

