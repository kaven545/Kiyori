package com.ai.assistance.operit.data.model

/** 两处消息 UI 共用来源投影；本地前缀计算缓存不属于供应商计费缓存。 */
data class MessageTokenStatistics(
    val input: Long?,
    val output: Long?,
    val cached: Long?,
    val estimated: Boolean,
) {
    val total: Long? get() = if (input != null && output != null) {
        if (Long.MAX_VALUE - input < output) Long.MAX_VALUE else input + output
    } else null
}

fun ChatMessage.messageTokenStatistics(): MessageTokenStatistics {
    val usage = toProviderUsageAggregate()
    if (usage.requestCount > 0) {
        return MessageTokenStatistics(
            usage.providerTotalInputTokens.takeIf { usage.providerUsageRequestCount > 0 },
            usage.providerOutputTokens.takeIf { usage.providerUsageRequestCount > 0 },
            usage.providerCacheReadTokens.takeIf { usage.providerCacheMetricRequestCount > 0 },
            estimated = false,
        )
    }
    return MessageTokenStatistics(
        inputTokens.toLong().takeIf { inputTokens > 0 || outputTokens > 0 },
        outputTokens.toLong().takeIf { inputTokens > 0 || outputTokens > 0 },
        cached = null,
        estimated = inputTokens > 0 || outputTokens > 0,
    )
}
