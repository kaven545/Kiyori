package com.kiyori.feature.floating.voice

import java.util.Locale

/**
 * 文本级回声指纹过滤器（Echo Text Guard）。
 *
 * 维护最近一段时间内已播报 TTS 文本的滑动窗口（含唤醒问候语如「我在」），
 * 在 TTS 播报期间及结束后的尾音保护窗内，拦截与播报内容高度一致的残余回声识别结果，
 * 杜绝扬声器自录入导致 AI 与自己对话的回声循环。
 */
internal class VoiceEchoTextGuard(
    private val historyWindowMs: Long = 6_000L,
    private val tailGuardWindowMs: Long = 1_800L,
    private val similarityThreshold: Double = 0.80,
) {
    private data class SpokenEntry(
        val normalized: String,
        val recordedAtMs: Long,
    )

    private val entries = ArrayDeque<SpokenEntry>()
    private var lastTtsFinishedAtMs: Long = 0L

    @Synchronized
    fun recordSpokenText(rawText: String, nowMs: Long = System.currentTimeMillis()) {
        val normalized = normalize(rawText)
        if (normalized.isEmpty()) return
        prune(nowMs)
        entries.addLast(SpokenEntry(normalized, nowMs))
        while (entries.size > 16) {
            entries.removeFirst()
        }
    }

    @Synchronized
    fun markTtsPlaybackFinished(nowMs: Long = System.currentTimeMillis()) {
        lastTtsFinishedAtMs = nowMs
    }

    @Synchronized
    fun clear() {
        entries.clear()
        lastTtsFinishedAtMs = 0L
    }

    @Synchronized
    fun isLikelyEcho(
        candidateText: String,
        isTtsActive: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val candidate = normalize(candidateText)
        if (candidate.isEmpty()) return false
        prune(nowMs)
        if (entries.isEmpty()) return false
        val withinTailWindow =
            isTtsActive || (lastTtsFinishedAtMs > 0L && nowMs - lastTtsFinishedAtMs <= tailGuardWindowMs)
        if (!withinTailWindow) return false

        for (entry in entries) {
            if (candidate == entry.normalized) return true
            if (candidate.length >= 2 && entry.normalized.contains(candidate)) return true
            if (entry.normalized.length >= 2 && candidate.length <= entry.normalized.length + 2 &&
                candidate.contains(entry.normalized)
            ) {
                return true
            }
            if (normalizedSimilarity(candidate, entry.normalized) >= similarityThreshold) {
                return true
            }
        }
        return false
    }

    private fun prune(nowMs: Long) {
        while (entries.isNotEmpty() && nowMs - entries.first().recordedAtMs > historyWindowMs) {
            entries.removeFirst()
        }
    }

    companion object {
        private val NON_CONTENT_REGEX = Regex("[\\s\\p{Punct}，。！？；：、“”‘’【】（）()\\[\\]{}<>《》~～·…—\\-]+")

        internal fun normalize(text: String): String =
            text.trim().lowercase(Locale.ROOT).replace(NON_CONTENT_REGEX, "")

        internal fun normalizedSimilarity(a: String, b: String): Double {
            if (a == b) return 1.0
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val maxLen = maxOf(a.length, b.length)
            val distance = levenshtein(a, b)
            return (1.0 - distance.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
        }

        private fun levenshtein(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            var curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                val ca = a[i - 1]
                for (j in 1..b.length) {
                    val cost = if (ca == b[j - 1]) 0 else 1
                    curr[j] = minOf(
                        curr[j - 1] + 1,
                        prev[j] + 1,
                        prev[j - 1] + cost,
                    )
                }
                val tmp = prev
                prev = curr
                curr = tmp
            }
            return prev[b.length]
        }
    }
}
