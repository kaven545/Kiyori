package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.GenerationSpeed
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import org.mockito.MockedStatic

class TokenStatisticsDelegateTest {
    private lateinit var scope: CoroutineScope
    private lateinit var delegate: TokenStatisticsDelegate
    private lateinit var loggerMock: MockedStatic<KiyoriLogger>

    @Before
    fun setUp() {
        loggerMock = Mockito.mockStatic(KiyoriLogger::class.java)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        delegate = TokenStatisticsDelegate(scope) { null }
    }

    @After
    fun tearDown() {
        loggerMock.close()
        scope.cancel()
    }

    @Test
    fun generationSpeedFollowsActiveChatAndClearsWithoutLeakingToHistory() {
        val speed = GenerationSpeed(42.0, false)
        delegate.setActiveChatId("chat-a")
        delegate.setGenerationSpeed("chat-a", speed)
        delegate.setGenerationSpeed("chat-b", GenerationSpeed(8.0, true))
        assertEquals(speed, delegate.generationSpeedFlow.value)
        delegate.setActiveChatId("historical-chat")
        assertNull(delegate.generationSpeedFlow.value)
        delegate.setActiveChatId("chat-a")
        assertEquals(speed, delegate.generationSpeedFlow.value)
        delegate.setGenerationSpeed("chat-a", null)
        assertNull(delegate.generationSpeedFlow.value)
    }

    @Test
    fun providerUsageIsIsolatedByActiveChatAndRestoredOnSwitch() {
        val chatA =
            ProviderUsageAggregate(
                requestCount = 2,
                providerUsageRequestCount = 2,
                providerCacheMetricRequestCount = 1,
                providerCacheMetricPromptTokens = 100L,
                providerTotalInputTokens = 100L,
                providerUncachedInputTokens = 40L,
                providerCacheReadTokens = 60L,
                providerOutputTokens = 20L,
            )
        val chatB =
            ProviderUsageAggregate(
                requestCount = 1,
                providerUsageRequestCount = 1,
                providerCacheMetricRequestCount = 1,
                providerCacheMetricPromptTokens = 50L,
                providerTotalInputTokens = 50L,
                providerUncachedInputTokens = 10L,
                providerCacheReadTokens = 40L,
                providerOutputTokens = 8L,
            )

        delegate.setActiveChatId("chat-a")
        delegate.setProviderUsageAggregate("chat-a", chatA)
        delegate.setProviderUsageAggregate("chat-b", chatB)
        assertEquals(chatA, delegate.cumulativeProviderUsageFlow.value)

        delegate.setActiveChatId("chat-b")
        assertEquals(chatB, delegate.cumulativeProviderUsageFlow.value)
        assertEquals(chatA, delegate.getCumulativeProviderUsage("chat-a"))
    }

    @Test
    fun resetTokenStatisticsOnlyClearsRequestedChat() {
        val chatAUsage =
            ProviderUsageAggregate(
                requestCount = 2,
                providerUsageRequestCount = 2,
                providerTotalInputTokens = 100L,
                providerUncachedInputTokens = 100L,
                providerOutputTokens = 20L,
            )
        val chatBUsage =
            ProviderUsageAggregate(
                requestCount = 1,
                providerUsageRequestCount = 1,
                providerTotalInputTokens = 50L,
                providerUncachedInputTokens = 50L,
                providerOutputTokens = 10L,
            )
        delegate.setActiveChatId("chat-a")
        delegate.setTokenCounts("chat-a", 100L, 20L, 300L, chatAUsage)
        delegate.setTokenCounts("chat-b", 50L, 10L, 150L, chatBUsage)

        delegate.resetTokenStatistics("chat-a")

        assertEquals(0L, delegate.getCumulativeTokenCounts("chat-a").first)
        assertEquals(0L, delegate.getCumulativeTokenCounts("chat-a").second)
        assertEquals(0L, delegate.getLastCurrentWindowSize("chat-a"))
        assertEquals(0L, delegate.currentWindowSizeFlow.value)
        assertEquals(0, delegate.cumulativeProviderUsageFlow.value.requestCount)
        assertEquals(50L, delegate.getCumulativeTokenCounts("chat-b").first)
        assertEquals(10L, delegate.getCumulativeTokenCounts("chat-b").second)
        assertEquals(150L, delegate.getLastCurrentWindowSize("chat-b"))
        assertEquals(1, delegate.getCumulativeProviderUsage("chat-b").requestCount)

        delegate.setActiveChatId("chat-b")
        assertEquals(50L, delegate.cumulativeInputTokensFlow.value)
        delegate.resetTokenStatistics()
        assertEquals(0L, delegate.cumulativeOutputTokensFlow.value)
        assertEquals(0L, delegate.currentWindowSizeFlow.value)
    }
}
