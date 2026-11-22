package com.kiyori.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 页面内简短反馈。页面持有 [hostState] 并交给骨架绘制 Snackbar；[show] 可在普通回调中调用。
 * 新消息先关闭上一条，避免连续操作排队数十秒。只有没有页面宿主（悬浮窗、Service）时才保留 Toast。
 */
@Stable
class KiyoriSnackbarFeedback internal constructor(
    val hostState: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    private var messageJob: Job? = null

    fun show(message: String) {
        // showSnackbar 在内部互斥等待；只 dismiss 可见项仍会留下尚未显示的排队请求。
        // 同时取消前一请求，连续点击始终只保留最新反馈，生命周期退出仍由页面 scope 取消。
        messageJob?.cancel()
        messageJob = scope.launch {
            hostState.showSnackbar(message)
        }
    }
}

@Composable
fun rememberKiyoriSnackbarFeedback(): KiyoriSnackbarFeedback {
    val scope = rememberCoroutineScope()
    return remember(scope) { KiyoriSnackbarFeedback(SnackbarHostState(), scope) }
}
