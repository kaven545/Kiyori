package com.kiyori.data.repository

import com.kiyori.feature.settings.screens.UsageDailyPoint
import com.kiyori.feature.settings.screens.aggregateWindowTopChats
import com.kiyori.feature.settings.screens.tokenCostAndSavings
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageReadProjection65Test {
    private val prices = Triple(20.0, 40.0, 2.0)

    @Test
    fun windowReportedZerosOverrideBothNonzeroAndEmptyLegacyValues() {
        for ((oldInput, oldOutput) in listOf(100L to 5L, 0L to 0L)) {
            val amounts = requireNotNull(projectUsageAmounts(
                oldInput, oldOutput, requests = 1, reported = 1, cacheReports = 1,
                cachePrompt = 100, input = 100, output = 0, cached = 0,
            ))
            assertEquals(UsageAmounts(100, 0, 0, 100, 1, estimated = false, incomplete = false), amounts)
            assertEquals(0.0, requireNotNull(amounts.cacheHitRate), 0.0)
            assertEquals(2000.0, amounts.tokenCostAndSavings(prices).first * 1_000_000, 1e-9)
        }
    }

    @Test
    fun windowDistinguishesZeroUnknownAndLocalEstimatesWithoutInferringRequests() {
        val zero = requireNotNull(projectUsageAmounts(0, 0, 1, 1, 1, 0, 0, 0, 0))
        val missing = requireNotNull(projectUsageAmounts(100, 5, 1, 0, 0, 0, 0, 0, 0))
        val local = requireNotNull(projectUsageAmounts(100, 5, 0, 0, 0, 0, 0, 0, 0))
        assertEquals(UsageAmounts(0, 0, 0, 0, 1, estimated = false, incomplete = false), zero)
        assertEquals(0.0, requireNotNull(zero.cacheHitRate), 0.0)
        assertEquals(UsageAmounts(null, null, null, null, 1, estimated = false, incomplete = true), missing)
        assertEquals(UsageAmounts(100, 5, null, null, null, estimated = true, incomplete = false), local)
        assertNull(projectUsageAmounts(0, 0, 0, 0, 0, 0, 0, 0, 0))
        val sum = zero + missing + local
        assertEquals(UsageAmounts(100, 5, 0, 0, 2, estimated = true, incomplete = true), sum)

        val records = listOf(zero, missing, local).mapIndexed { index, amounts ->
            WindowUsageRecord(index.toLong(), "chat", "P", "m", amounts).forRanking()
        }
        val chat = aggregateWindowTopChats(records, mapOf("chat" to "Title")).single()
        assertEquals(2, chat.requestCount)
        assertEquals(100L, chat.inputTokens)
        assertEquals(5L, chat.outputTokens)
        assertEquals(0L, chat.cachedReadTokens)
    }

    @Test
    fun windowCacheRateUsesOnlyCoveredInputAndChargesWritesOnce() {
        val known = requireNotNull(projectUsageAmounts(30, 9, 1, 1, 1, 90, 90, 9, 60))
        val missing = requireNotNull(projectUsageAmounts(110, 11, 1, 1, 0, 0, 110, 11, 0))
        assertEquals(1080.0, known.tokenCostAndSavings(prices).first * 1_000_000, 1e-9)
        assertEquals(60.0 / 90.0, requireNotNull((known + missing).cacheHitRate), 1e-12)
    }

    @Test
    fun windowInvalidReadsCannotUseAnotherRowsInputOrChangeTheDailyCost() {
        val invalid = requireNotNull(projectUsageAmounts(0, 0, 1, 1, 1, 30, 30, 0, 60))
        val valid = requireNotNull(projectUsageAmounts(0, 0, 1, 1, 1, 90, 90, 0, 0))
        val noMetric = requireNotNull(projectUsageAmounts(0, 0, 1, 1, 0, 0, 300, 0, 0))
        assertNull(invalid.cacheHitRate)
        assertNull(noMetric.cacheHitRate)
        val merged = invalid + valid + noMetric
        assertEquals(UsageAmounts(420, 0, 0, 90, 3, estimated = false, incomplete = false), merged)
        val daily = listOf(invalid, valid, noMetric).sumOf { it.tokenCostAndSavings(prices).first }
        assertEquals(8400.0, daily * 1_000_000, 1e-9)
        assertEquals(daily, merged.tokenCostAndSavings(prices).first, 1e-12)
    }

    @Test
    fun windowTrendSaturatesAndKeepsReportedZeroDistinctFromAbsentDays() {
        val large = projectUsageAmounts(0, 0, 1, 1, 1, Long.MAX_VALUE, Long.MAX_VALUE, 1, 10)
        val point = UsageDailyPoint("2025-03-10", "03/10", large, 0.0)
        assertEquals(Long.MAX_VALUE, point.totalTokens)
        val zero = projectUsageAmounts(0, 0, 1, 1, 1, 0, 0, 0, 0)
        assertEquals(0L, point.copy(amounts = zero).totalTokens)
        assertEquals(1, requireNotNull(zero?.requests))
        assertNull(point.copy(amounts = null, costDisplayAmount = null).amounts)
    }

    @Test
    fun windowUsesLocalMidnightAcrossShortDaysAndIncludesTheThirtiethDay() {
        val window = UsageWindow(Instant.parse("2025-03-10T04:05:00Z").toEpochMilli(), ZoneId.of("America/New_York"))
        assertEquals(Instant.parse("2025-03-10T04:00:00Z").toEpochMilli(), window.start(1))
        assertEquals(Instant.parse("2025-03-04T05:00:00Z").toEpochMilli(), window.start(7))
        val first = Instant.parse("2025-02-09T05:00:00Z").toEpochMilli()
        val days = window.start(30)..window.through
        assertTrue(first in days)
        assertFalse(first - 1 in days)
        assertFalse(window.through + 1 in days)
    }
}
