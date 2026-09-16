package com.ai.assistance.operit.api.chat.llmprovider

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/** Provider 可能阻塞于同步 socket 读取；只取消协程不足以解除它，必须同时取消实际请求。 */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun <T : Any> withModelProbeDeadline(
    timeoutMillis: Long,
    cancelRequest: () -> Unit,
    block: suspend () -> T,
): T? = coroutineScope {
    val request = async { block() }
    try {
        select {
            request.onAwait { it }
            onTimeout(timeoutMillis) {
                cancelRequest()
                request.cancel()
                null
            }
        }
    } finally {
        if (!request.isCompleted) {
            cancelRequest()
            request.cancel()
        }
    }
}
