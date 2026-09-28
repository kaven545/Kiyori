package com.ai.assistance.operit.core.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** 自身超时是可显示的业务失败；外层取消仍传播，不能让取消操作变成错误或旧结果。 */
internal suspend fun <T : Any> musicSourceCallWithin(
    timeoutMillis: Long = 35_000,
    block: suspend CoroutineScope.() -> T,
): T = withTimeoutOrNull(timeoutMillis, block) ?: error("音源请求超时，请检查网络和脚本后重试")
