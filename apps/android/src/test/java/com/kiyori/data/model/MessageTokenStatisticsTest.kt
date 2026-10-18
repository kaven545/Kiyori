package com.kiyori.data.model

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.messageTokenStatistics
import org.junit.Assert.*
import org.junit.Test

class MessageTokenStatisticsTest {
    @Test
    fun localPrefixCacheIsNeverDisplayedAsProviderCache() {
        val stats = ChatMessage("ai", inputTokens = 8816, cachedInputTokens = 8816)
            .messageTokenStatistics()
        assertEquals(8816L, stats.input)
        assertEquals(0L, stats.output)
        assertNull(stats.cached)
        assertTrue(stats.estimated)
    }

    @Test
    fun noUsageOnFailedRequestRemainsUnknownEvenWhenLegacyEstimateExists() {
        val stats = ChatMessage("ai", inputTokens = 8816, cachedInputTokens = 8816,
            providerRequestCount = 1).messageTokenStatistics()
        assertNull(stats.input)
        assertNull(stats.output)
        assertNull(stats.cached)
        assertNull(stats.total)
        assertFalse(stats.estimated)
    }

    @Test
    fun reportedZeroAndReportedHitRemainDistinctFromUnreportedCache() {
        val message = ChatMessage("ai", providerRequestCount = 1, providerUsageRequestCount = 1,
            providerTotalInputTokens = 7224, providerUncachedInputTokens = 7224, providerOutputTokens = 5,
            providerCacheMetricRequestCount = 1, providerCacheMetricPromptTokens = 7224)
        assertEquals(0L, message.messageTokenStatistics().cached)
        val hit = message.copy(providerCacheReadTokens = 7040, providerUncachedInputTokens = 184).messageTokenStatistics()
        assertEquals(7040L, hit.cached)
        assertEquals(7229L, hit.total)
        assertFalse(hit.estimated)
        assertNull(message.copy(providerCacheMetricRequestCount = 0).messageTokenStatistics().cached)
    }
}
