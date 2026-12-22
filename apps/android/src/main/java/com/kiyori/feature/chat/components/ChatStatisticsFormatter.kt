package com.kiyori.feature.chat.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal data class HeaderContextRingState(
    val showRing: Boolean,
    val progress: Float,
    val percentageLabel: String?,
    val ratio: Double?,
    val isApproximate: Boolean = false,
)

internal object ChatStatisticsFormatter {
    fun contextUsageRatio(currentTokens: Long, maxTokens: Long): Double? =
        if (currentTokens < 0L || maxTokens <= 0L) null else currentTokens.toDouble() / maxTokens

    fun formatContextUsage(currentTokens: Long, maxTokens: Long): String? =
        contextUsageRatio(currentTokens, maxTokens)?.let { String.format(Locale.US, "%.1f%%", it * 100.0) }

    /**
     * 顶栏入口只有一圈进度可用，必须一眼读完：取整到个位，不显示小数。
     * 面板里仍然给一位小数，两处精度差异是刻意的。
     */
    fun formatContextUsageCompact(currentTokens: Long, maxTokens: Long): String? =
        contextUsageRatio(currentTokens, maxTokens)
            ?.let { String.format(Locale.US, "%d%%", (it * 100.0).roundToInt().coerceIn(0, 999)) }

    /**
     * Resolves the header context-usage icon state.
     *
     * For external engines (Codex / DeepSeek Harness), the header indicator MUST ALWAYS render
     * as a circular progress ring with percentage text inside (e.g. `0%` on a fresh chat or
     * exact `%` once usage is reported), never falling back to a bare bar-chart icon.
     */
    fun resolveHeaderContextRing(
        currentTokens: Long,
        maxTokens: Long,
        externalEngineId: String?,
        isPreCompaction: Boolean = false,
    ): HeaderContextRingState {
        val safeCurrent = currentTokens.coerceAtLeast(0L)
        if (externalEngineId != null) {
            if (maxTokens > 0L) {
                val ratio = safeCurrent.toDouble() / maxTokens.toDouble()
                val pct = (ratio * 100.0).roundToInt().coerceIn(0, 999)
                return HeaderContextRingState(
                    showRing = true,
                    progress = ratio.toFloat().coerceIn(0f, 1f),
                    percentageLabel = "$pct%",
                    ratio = ratio,
                    isApproximate = isPreCompaction,
                )
            }
            return HeaderContextRingState(
                showRing = true,
                progress = 0f,
                percentageLabel = "0%",
                ratio = 0.0,
                isApproximate = true,
            )
        }
        val ratio = contextUsageRatio(safeCurrent, maxTokens)
        val compact = formatContextUsageCompact(safeCurrent, maxTokens)
        return HeaderContextRingState(
            showRing = ratio != null,
            progress = (ratio ?: 0.0).toFloat().coerceIn(0f, 1f),
            percentageLabel = compact,
            ratio = ratio,
            isApproximate = false,
        )
    }

    /**
     * Best-effort fallback context window for well-known Codex models before the first
     * `thread/tokenUsage/updated` event reports the authoritative `modelContextWindow`.
     */
    fun inferCodexFallbackContextWindow(modelId: String?, catalogContextWindow: Long? = null): Long? {
        if (catalogContextWindow != null && catalogContextWindow > 0L) return catalogContextWindow
        val normalized = modelId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalized.isEmpty()) return null
        return when {
            normalized.startsWith("gpt-5") -> 272_000L
            normalized.startsWith("codex-") -> 272_000L
            normalized.startsWith("o3") || normalized.startsWith("o4") -> 200_000L
            normalized.startsWith("gpt-4.1") -> 1_047_576L
            normalized.startsWith("gpt-4o") -> 128_000L
            else -> null
        }
    }

    fun formatQuotaWindowTitle(windowDurationMins: Long?, isPrimary: Boolean): String {
        if (windowDurationMins != null && windowDurationMins > 0L) {
            return when {
                windowDurationMins in 240L..360L -> "5 小时额度"
                windowDurationMins % (24L * 60L) == 0L -> {
                    val days = windowDurationMins / (24L * 60L)
                    when (days) {
                        7L -> "每周额度"
                        1L -> "每日额度"
                        else -> "${days} 天额度"
                    }
                }
                windowDurationMins % 60L == 0L -> "${windowDurationMins / 60L} 小时额度"
                else -> "${windowDurationMins} 分钟额度"
            }
        }
        return if (isPrimary) "5 小时额度" else "每周额度"
    }

    fun remainingPercent(usedPercent: Double?): Double? =
        usedPercent?.takeIf { it.isFinite() }?.let { (100.0 - it).coerceIn(0.0, 100.0) }

    fun formatQuotaPercent(percent: Double?): String? =
        percent?.takeIf { it.isFinite() }?.let {
            val clamped = it.coerceIn(0.0, 100.0)
            if (clamped >= 10.0 || clamped == 0.0 || kotlin.math.abs(clamped - clamped.roundToInt()) < 0.05) {
                "${clamped.roundToInt()}%"
            } else {
                String.format(Locale.US, "%.1f%%", clamped)
            }
        }

    fun formatQuotaResetTime(
        resetsAtEpochSeconds: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault(),
    ): String? {
        val sec = resetsAtEpochSeconds?.takeIf { it > 0L } ?: return null
        val resetMillis = sec * 1000L
        val diffMillis = resetMillis - nowMillis
        if (diffMillis <= 0L) return "即将重置"
        val totalMinutes = (diffMillis / 60_000L).coerceAtLeast(1L)
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val mins = totalMinutes % 60L
        val clockStr = if (days > 0L) {
            SimpleDateFormat("M月d日 HH:mm", locale).format(Date(resetMillis))
        } else {
            SimpleDateFormat("HH:mm", locale).format(Date(resetMillis))
        }
        val countdown = when {
            days > 0L && hours > 0L -> "${days} 天 ${hours} 小时后重置"
            days > 0L -> "${days} 天后重置"
            hours > 0L && mins > 0L -> "${hours} 小时 ${mins} 分后重置"
            hours > 0L -> "${hours} 小时后重置"
            else -> "${mins} 分钟后重置"
        }
        return "$countdown · $clockStr"
    }

    fun formatObservedAge(
        observedAtMillis: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault(),
    ): String? {
        val ts = observedAtMillis?.takeIf { it > 0L } ?: return null
        val diffMillis = (nowMillis - ts).coerceAtLeast(0L)
        return when {
            diffMillis < 60_000L -> "刚刚更新"
            diffMillis < 3_600_000L -> "${diffMillis / 60_000L} 分钟前更新"
            diffMillis < 86_400_000L -> "${diffMillis / 3_600_000L} 小时前更新"
            else -> "${SimpleDateFormat("M月d日 HH:mm", locale).format(Date(ts))} 更新"
        }
    }

    fun formatPlanTypeLabel(planType: String?): String? {
        val raw = planType?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when (raw.lowercase(Locale.ROOT)) {
            "plus" -> "Plus"
            "pro" -> "Pro"
            "team" -> "Team"
            "enterprise" -> "Enterprise"
            "edu" -> "Edu"
            "free" -> "Free"
            else -> raw
        }
    }

    fun formatLimitBucketTitle(limitId: String): String {
        val normalized = limitId.trim().lowercase(Locale.ROOT)
        return when {
            normalized == "codex" || normalized == "default" -> "Codex 常规额度"
            normalized.contains("spark") -> "Spark 专项额度"
            normalized.contains("review") -> "代码审查额度"
            normalized == "codex_other" -> "其他模型专项额度"
            else -> limitId
        }
    }

    fun formatGenerationSpeed(tokensPerSecond: Double?): String? =
        tokensPerSecond?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { String.format(Locale.US, "%.1f", it) }

    fun formatCacheHitRate(rate: Double?): String? =
        rate?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?.let { String.format(Locale.US, "%.1f%%", it * 100.0) }

    fun formatDuration(milliseconds: Long?): String? = milliseconds?.takeIf { it >= 0L }
        ?.let { String.format(Locale.US, "%.2f s", it.toDouble() / 1000.0) }

    fun formatCoverage(reported: Int, total: Int): String = "$reported/$total"
}
