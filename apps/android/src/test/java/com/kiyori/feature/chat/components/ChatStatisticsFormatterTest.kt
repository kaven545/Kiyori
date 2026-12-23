package com.kiyori.feature.chat.components

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.GenerationSpeed
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.RunId
import com.kiyori.feature.chat.details.resolveConversationTotalTokens
import com.kiyori.runtime.engines.codex.CodexEventReducer
import com.kiyori.runtime.engines.codex.CodexInboundMessage
import com.kiyori.runtime.engines.codex.ManagedCodexLogin
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStatisticsFormatterTest {
    @Test
    fun contextPercentageKeepsPrecisionAndDoesNotHideOverLimit() {
        assertEquals("12.5%", ChatStatisticsFormatter.formatContextUsage(25523, 204800))
        assertEquals("0.0%", ChatStatisticsFormatter.formatContextUsage(0, 204800))
        assertEquals("125.0%", ChatStatisticsFormatter.formatContextUsage(256000, 204800))
        assertNull(ChatStatisticsFormatter.formatContextUsage(25523, 0))
        assertNull(ChatStatisticsFormatter.formatContextUsage(-1, 204800))
    }

    @Test
    fun generationSpeedRejectsInvalidMeasurements() {
        assertEquals("62.5", ChatStatisticsFormatter.formatGenerationSpeed(62.5))
        listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach {
            assertNull(ChatStatisticsFormatter.formatGenerationSpeed(it))
        }
    }

    @Test
    fun cacheHitRateUsesStableOneDecimalPercent() {
        assertEquals("73.3%", ChatStatisticsFormatter.formatCacheHitRate(110.0 / 150.0))
        assertEquals("0.0%", ChatStatisticsFormatter.formatCacheHitRate(0.0))
        assertEquals("100.0%", ChatStatisticsFormatter.formatCacheHitRate(1.0))
    }

    @Test
    fun missingCacheMetricRemainsUnknown() {
        assertNull(ChatStatisticsFormatter.formatCacheHitRate(null))
        for (rate in listOf(-0.1, 1.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(ChatStatisticsFormatter.formatCacheHitRate(rate))
        }
    }

    @Test fun durationHasExplicitUnitsAndRejectsNegativeTime() {
        assertEquals("1.25 s", ChatStatisticsFormatter.formatDuration(1250))
        assertEquals("0.00 s", ChatStatisticsFormatter.formatDuration(0))
        assertNull(ChatStatisticsFormatter.formatDuration(-1))
    }

    @Test
    fun coverageKeepsReportedAndTotalHopsDistinct() {
        assertEquals("2/5", ChatStatisticsFormatter.formatCoverage(2, 5))
    }

    @Test
    fun resolveChatStatsUsageViewSwitchesBetweenCumulativeAndRecentCleanly() {
        val cumulative = ProviderUsageAggregate(
            requestCount = 5,
            providerUsageRequestCount = 5,
            providerCacheMetricRequestCount = 5,
            providerCacheMetricPromptTokens = 50_000L,
            providerTotalInputTokens = 50_000L,
            providerUncachedInputTokens = 18_000L,
            providerCacheReadTokens = 30_000L,
            providerCacheWriteTokens = 2_000L,
            providerOutputTokens = 5_000L,
            providerReasoningTokens = 1_500L,
            providerReasoningMetricRequestCount = 5,
            providerCacheWriteMetricRequestCount = 5,
        )
        val recentUsage = ProviderUsageAggregate(
            requestCount = 1,
            providerUsageRequestCount = 1,
            providerCacheMetricRequestCount = 1,
            providerCacheMetricPromptTokens = 10_000L,
            providerTotalInputTokens = 10_000L,
            providerUncachedInputTokens = 1_500L,
            providerCacheReadTokens = 8_000L,
            providerCacheWriteTokens = 500L,
            providerOutputTokens = 600L,
            providerReasoningTokens = 200L,
            providerReasoningMetricRequestCount = 1,
            providerCacheWriteMetricRequestCount = 1,
        )
        val speed = GenerationSpeed(
            tokensPerSecond = 45.0,
            isEstimated = false,
            providerModel = "gpt-5",
            providerUsage = recentUsage,
            inputTokens = 10_000L,
            outputTokens = 600L,
            reasoningTokens = 200L,
            cacheWriteTokens = 500L,
        )

        val cumView = resolveChatStatsUsageView(recent = false, cumulativeUsage = cumulative, speed = speed)
        assertEquals(55_000L, cumView.totalTokens)
        assertEquals(50_000L, cumView.inputTokens)
        assertEquals(5_000L, cumView.outputTokens)
        assertEquals(30_000L, cumView.cacheReadTokens)
        assertEquals(0.6, cumView.cacheHitRate!!, 0.0001)

        val recentView = resolveChatStatsUsageView(recent = true, cumulativeUsage = cumulative, speed = speed)
        assertEquals(10_600L, recentView.totalTokens)
        assertEquals(10_000L, recentView.inputTokens)
        assertEquals(600L, recentView.outputTokens)
        assertEquals(8_000L, recentView.cacheReadTokens)
        assertEquals(0.8, recentView.cacheHitRate!!, 0.0001)

        // 部分实报（providerUsageRequestCount == 0 但 speed 含 inputTokens/outputTokens）也能正确汇总单次总量
        val partialSpeed = GenerationSpeed(
            tokensPerSecond = 30.0,
            isEstimated = false,
            providerUsage = ProviderUsageAggregate(requestCount = 1),
            inputTokens = 1_200L,
            outputTokens = 300L,
        )
        val partialView = resolveChatStatsUsageView(recent = true, cumulativeUsage = cumulative, speed = partialSpeed)
        assertEquals(1_500L, partialView.totalTokens)
        assertEquals(1_200L, partialView.inputTokens)
        assertEquals(300L, partialView.outputTokens)
        assertNull(partialView.cacheHitRate)

        // 无最近样本时不回漏累计数据
        val emptyRecent = resolveChatStatsUsageView(recent = true, cumulativeUsage = cumulative, speed = null)
        assertNull(emptyRecent.totalTokens)
        assertNull(emptyRecent.inputTokens)
        assertNull(emptyRecent.cacheReadTokens)
        assertNull(emptyRecent.cacheHitRate)
    }

    @Test
    fun resolveConversationTotalTokensPrefersProviderReportedCounts() {
        val messages = listOf(
            ChatMessage(
                sender = "ai",
                content = "a",
                inputTokens = 100,
                outputTokens = 50,
                providerTotalInputTokens = 1_000L,
                providerOutputTokens = 250L,
            ),
            ChatMessage(
                sender = "ai",
                content = "b",
                inputTokens = 300,
                outputTokens = 80,
                providerTotalInputTokens = 0L,
                providerOutputTokens = 0L,
            ),
        )
        assertEquals(1_630L, resolveConversationTotalTokens(messages))
    }

    @Test
    fun codexModeAlwaysRendersCircularRingWithZeroForEmptyAndDashForUnknownAfterSend() {
        val freshZero = ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = 0L,
            maxTokens = 0L,
            externalEngineId = "codex",
            isPreCompaction = false,
            hasSentMessages = false,
        )
        assertTrue(freshZero.showRing)
        assertEquals("0%", freshZero.percentageLabel)
        assertEquals(0f, freshZero.progress, 0.0001f)
        assertTrue(freshZero.isApproximate)

        // S09 / Q09: After messages have been sent, missing metrics/window MUST render "—" rather than faking 0%.
        val sentUnknown = ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = 0L,
            maxTokens = 0L,
            externalEngineId = "codex",
            isPreCompaction = false,
            hasSentMessages = true,
            hasReportedContextTokens = false,
        )
        assertTrue(sentUnknown.showRing)
        assertEquals("—", sentUnknown.percentageLabel)
        assertTrue(sentUnknown.isUnknown)
        assertNull(sentUnknown.ratio)

        val knownWindow = ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = 68_000L,
            maxTokens = 272_000L,
            externalEngineId = "codex",
            isPreCompaction = false,
            hasSentMessages = true,
            hasReportedContextTokens = true,
        )
        assertTrue(knownWindow.showRing)
        assertEquals("25%", knownWindow.percentageLabel)
        assertEquals(0.25f, knownWindow.progress, 0.001f)
        assertFalse(knownWindow.isApproximate)

        // Over-window clamps ring progress to 1f while preserving true percentage text.
        val overWindow = ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = 160_000L,
            maxTokens = 128_000L,
            externalEngineId = "codex",
            isPreCompaction = false,
            hasSentMessages = true,
            hasReportedContextTokens = true,
        )
        assertTrue(overWindow.showRing)
        assertEquals("125%", overWindow.percentageLabel)
        assertEquals(1f, overWindow.progress, 0.0001f)

        val preCompaction = ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = 136_000L,
            maxTokens = 272_000L,
            externalEngineId = "codex",
            isPreCompaction = true,
            hasSentMessages = true,
            hasReportedContextTokens = true,
        )
        assertTrue(preCompaction.showRing)
        assertEquals("50%", preCompaction.percentageLabel)
        assertTrue(preCompaction.isApproximate)

        // Native Kiyori keeps bar-chart fallback when maxTokens is unconfigured.
        val kiyoriNoWindow = ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = 0L,
            maxTokens = 0L,
            externalEngineId = null,
        )
        assertFalse(kiyoriNoWindow.showRing)
        assertNull(kiyoriNoWindow.percentageLabel)
    }

    @Test
    fun codexContextWindowUsesOnlySameSourceCatalogAndNeverGuessesFromDisplayName() {
        assertEquals(400_000L, ChatStatisticsFormatter.resolveSameSourceCatalogWindow(400_000L))
        assertNull(ChatStatisticsFormatter.resolveSameSourceCatalogWindow(null))
        assertNull(ChatStatisticsFormatter.resolveSameSourceCatalogWindow(0L))
        assertNull(ChatStatisticsFormatter.resolveSameSourceCatalogWindow(-100L))
    }

    @Test
    fun fiveHourAndWeeklyQuotaFormattingHandlesExactDurationsAndPastReset() {
        // Q08: Exact duration labels — ONLY 300m -> 5 小时额度, ONLY 10080m -> 每周额度.
        assertEquals("5 小时额度", ChatStatisticsFormatter.formatQuotaWindowTitle(300L, isPrimary = true))
        assertEquals("每周额度", ChatStatisticsFormatter.formatQuotaWindowTitle(10_080L, isPrimary = false))
        assertEquals("每日额度", ChatStatisticsFormatter.formatQuotaWindowTitle(1_440L, isPrimary = false))
        assertEquals("4 小时额度", ChatStatisticsFormatter.formatQuotaWindowTitle(240L, isPrimary = true))
        assertEquals("6 小时额度", ChatStatisticsFormatter.formatQuotaWindowTitle(360L, isPrimary = true))
        assertEquals("5 小时 30 分额度", ChatStatisticsFormatter.formatQuotaWindowTitle(330L, isPrimary = true))
        assertEquals("15 分钟额度", ChatStatisticsFormatter.formatQuotaWindowTitle(15L, isPrimary = true))
        assertEquals("额度周期未提供", ChatStatisticsFormatter.formatQuotaWindowTitle(null, isPrimary = true))
        assertEquals("额度周期未提供", ChatStatisticsFormatter.formatQuotaWindowTitle(null, isPrimary = false))

        assertEquals(72.0, ChatStatisticsFormatter.remainingPercent(28.0)!!, 0.001)
        assertEquals("72%", ChatStatisticsFormatter.formatQuotaPercent(72.0))
        assertEquals("3.5%", ChatStatisticsFormatter.formatQuotaPercent(3.5))
        assertNull(ChatStatisticsFormatter.remainingPercent(150.0))
        assertNull(ChatStatisticsFormatter.remainingPercent(-5.0))
        assertEquals("Plus", ChatStatisticsFormatter.formatPlanTypeLabel("plus"))

        // Q12: Tri-state ordinaryUsageAllowed labels.
        assertEquals("常规用量可用", ChatStatisticsFormatter.formatOrdinaryUsageAllowedLabel(true))
        assertEquals("常规用量当前不可用", ChatStatisticsFormatter.formatOrdinaryUsageAllowedLabel(false))
        assertNull(ChatStatisticsFormatter.formatOrdinaryUsageAllowedLabel(null))

        val nowMillis = 1_798_000_000_000L
        val resetTwoHours = (nowMillis / 1000L) + 2L * 3600L + 15L * 60L
        val resetText = ChatStatisticsFormatter.formatQuotaResetTime(resetTwoHours, nowMillis, Locale.CHINA)
        assertNotNull(resetText)
        assertTrue(resetText!!.startsWith("2 小时 15 分后重置 · "))

        val resetThreeDays = (nowMillis / 1000L) + 3L * 86_400L + 4L * 3600L
        val weeklyText = ChatStatisticsFormatter.formatQuotaResetTime(resetThreeDays, nowMillis, Locale.CHINA)
        assertNotNull(weeklyText)
        assertTrue(weeklyText!!.startsWith("3 天 4 小时后重置 · "))

        // S09: Past reset timestamp MUST say "已到重置时间，等待更新", NEVER "即将重置"!
        val pastReset = (nowMillis / 1000L) - 10L
        assertEquals("已到重置时间，等待更新", ChatStatisticsFormatter.formatQuotaResetTime(pastReset, nowMillis, Locale.CHINA))

        assertEquals("刚刚更新", ChatStatisticsFormatter.formatObservedAge(nowMillis - 15_000L, nowMillis, Locale.CHINA))
        assertEquals("5 分钟前更新", ChatStatisticsFormatter.formatObservedAge(nowMillis - 5L * 60_000L, nowMillis, Locale.CHINA))
    }

    @Test
    fun parseRateLimitsSupportsCamelCaseAndSnakeCaseFiveHourAndWeeklyPayloads() {
        val snakePayload = JSONObject(
            """
            {
              "rate_limits": {
                "limit_id": "codex",
                "plan_type": "pro",
                "allowed": true,
                "primary": { "used_percent": 18.5, "window_minutes": 300, "resets_at": 1798010000 },
                "secondary": { "used_percent": 42.0, "window_minutes": 10080, "resets_at": 1798500000 },
                "credits": { "unlimited": false, "balance": "${'$'}12.50" }
              },
              "rate_limits_by_limit_id": {
                "codex_spark": {
                  "limit_id": "codex_spark",
                  "primary": { "used_percent": 5.0, "window_minutes": 300, "resets_at": 1798010000 }
                }
              }
            }
            """.trimIndent(),
        )
        val parsed = ManagedCodexLogin.parseRateLimits(snakePayload, nowMillis = 1_798_000_000_000L)
        assertEquals("codex", parsed.limitId)
        assertEquals("pro", parsed.planType)
        assertEquals(true, parsed.ordinaryUsageAllowed)
        val primary = requireNotNull(parsed.primary)
        val secondary = requireNotNull(parsed.secondary)
        assertEquals(18.5, primary.usedPercent!!, 0.001)
        assertEquals(300L, primary.windowDurationMins)
        assertEquals(42.0, secondary.usedPercent!!, 0.001)
        assertEquals(10_080L, secondary.windowDurationMins)
        assertEquals("\$12.50", parsed.creditsBalance)
        assertTrue("codex_spark" in parsed.bucketsByLimitId)
    }

    @Test
    fun codexEventReducerParsesSnakeCaseAndCamelCaseTokenUsageNotifications() {
        val reducer = CodexEventReducer(
            runId = RunId("run_usage_1"),
            hostEpoch = 1L,
            expectedThreadId = "thr_1",
            policyRevision = 1L,
        )
        val events = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                method = "thread/tokenUsage/updated",
                params = JSONObject(
                    """
                    {
                      "threadId": "thr_1",
                      "token_usage": {
                        "model_context_window": 272000,
                        "last": { "input_tokens": 12000, "cached_input_tokens": 9000, "output_tokens": 800, "total_tokens": 12800 },
                        "total": { "input_tokens": 24000, "output_tokens": 1600, "total_tokens": 25600 }
                      }
                    }
                    """.trimIndent(),
                ),
            ),
        )
        val usageEvent = events.single() as EngineEvent.UsageObserved
        assertEquals(272_000L, usageEvent.usage.modelContextWindow)
        assertEquals(12_800L, usageEvent.usage.effectiveLastContextTokens)
        assertEquals(9_000L, usageEvent.usage.lastCachedInputTokens)
        assertEquals(25_600L, usageEvent.usage.totalTokens)
    }
}
