package com.ai.assistance.operit.data.model



fun ChatHistory.toProviderUsageAggregate(): ProviderUsageAggregate =
    ProviderUsageAggregate(
        requestCount = providerRequestCount,
        providerUsageRequestCount = providerUsageRequestCount,
        providerCacheMetricRequestCount = providerCacheMetricRequestCount,
        providerCacheMetricPromptTokens = providerCacheMetricPromptTokens,
        providerTotalInputTokens = providerTotalInputTokens,
        providerUncachedInputTokens = providerUncachedInputTokens,
        providerCacheReadTokens = providerCacheReadTokens,
        providerCacheWriteTokens = providerCacheWriteTokens,
        providerOutputTokens = providerOutputTokens,
        providerReasoningTokens = providerReasoningTokens,
        providerReasoningMetricRequestCount = providerReasoningMetricRequestCount,
        providerCacheWriteMetricRequestCount = providerCacheWriteMetricRequestCount,
    )

fun ChatEntity.toProviderUsageAggregate(): ProviderUsageAggregate =
    ProviderUsageAggregate(
        requestCount = providerRequestCount,
        providerUsageRequestCount = providerUsageRequestCount,
        providerCacheMetricRequestCount = providerCacheMetricRequestCount,
        providerCacheMetricPromptTokens = providerCacheMetricPromptTokens,
        providerTotalInputTokens = providerTotalInputTokens,
        providerUncachedInputTokens = providerUncachedInputTokens,
        providerCacheReadTokens = providerCacheReadTokens,
        providerCacheWriteTokens = providerCacheWriteTokens,
        providerOutputTokens = providerOutputTokens,
        providerReasoningTokens = providerReasoningTokens,
        providerReasoningMetricRequestCount = providerReasoningMetricRequestCount,
        providerCacheWriteMetricRequestCount = providerCacheWriteMetricRequestCount,
    )

fun ChatMessage.toProviderUsageAggregate(): ProviderUsageAggregate =
    ProviderUsageAggregate(
        requestCount = providerRequestCount,
        providerUsageRequestCount = providerUsageRequestCount,
        providerCacheMetricRequestCount = providerCacheMetricRequestCount,
        providerCacheMetricPromptTokens = providerCacheMetricPromptTokens,
        providerTotalInputTokens = providerTotalInputTokens,
        providerUncachedInputTokens = providerUncachedInputTokens,
        providerCacheReadTokens = providerCacheReadTokens,
        providerCacheWriteTokens = providerCacheWriteTokens,
        providerOutputTokens = providerOutputTokens,
        providerReasoningTokens = providerReasoningTokens,
        providerReasoningMetricRequestCount = providerReasoningMetricRequestCount,
        providerCacheWriteMetricRequestCount = providerCacheWriteMetricRequestCount,
    )

fun ChatMessage.withProviderUsageAggregate(
    usage: ProviderUsageAggregate,
): ChatMessage =
    copy(
        providerRequestCount = usage.requestCount,
        providerUsageRequestCount = usage.providerUsageRequestCount,
        providerCacheMetricRequestCount = usage.providerCacheMetricRequestCount,
        providerCacheMetricPromptTokens = usage.providerCacheMetricPromptTokens,
        providerTotalInputTokens = usage.providerTotalInputTokens,
        providerUncachedInputTokens = usage.providerUncachedInputTokens,
        providerCacheReadTokens = usage.providerCacheReadTokens,
        providerCacheWriteTokens = usage.providerCacheWriteTokens,
        providerOutputTokens = usage.providerOutputTokens,
        providerReasoningTokens = usage.providerReasoningTokens,
        providerReasoningMetricRequestCount = usage.providerReasoningMetricRequestCount,
        providerCacheWriteMetricRequestCount = usage.providerCacheWriteMetricRequestCount,
    )
