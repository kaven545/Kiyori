package com.kiyori.feature.floating.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceEchoTextGuardTest {
    @Test
    fun filtersExactWakeGreetingEchoDuringAndRightAfterTts() {
        val guard = VoiceEchoTextGuard(historyWindowMs = 6_000L, tailGuardWindowMs = 1_800L)
        guard.recordSpokenText("我在", nowMs = 1_000L)
        guard.markTtsPlaybackFinished(nowMs = 1_800L)

        assertTrue(guard.isLikelyEcho("我在", isTtsActive = true, nowMs = 1_500L))
        assertTrue(guard.isLikelyEcho("我在。", isTtsActive = false, nowMs = 2_300L))
        assertTrue(guard.isLikelyEcho("我在！", isTtsActive = false, nowMs = 3_000L))
    }

    @Test
    fun allowsRealUserSpeechAndExpiresAfterTailWindow() {
        val guard = VoiceEchoTextGuard(historyWindowMs = 6_000L, tailGuardWindowMs = 1_800L)
        guard.recordSpokenText("我在", nowMs = 1_000L)
        guard.markTtsPlaybackFinished(nowMs = 1_800L)

        // 无关真实用户输入绝不被误拦截
        assertFalse(guard.isLikelyEcho("今天天气怎么样", isTtsActive = false, nowMs = 2_100L))
        // 超过尾音保护窗后，用户主动说「我在」也不再拦截
        assertFalse(guard.isLikelyEcho("我在", isTtsActive = false, nowMs = 4_000L))
    }

    @Test
    fun filtersSubstringAndHighSimilarityEcho() {
        val guard = VoiceEchoTextGuard()
        guard.recordSpokenText("好的，马上帮你查询今天的日程安排。", nowMs = 10_000L)
        guard.markTtsPlaybackFinished(nowMs = 12_000L)

        assertTrue(guard.isLikelyEcho("马上帮你查询今天的日程安排", isTtsActive = false, nowMs = 12_500L))
        assertTrue(guard.isLikelyEcho("好的马上帮你查询今天的日程安排", isTtsActive = false, nowMs = 12_600L))
    }
}
