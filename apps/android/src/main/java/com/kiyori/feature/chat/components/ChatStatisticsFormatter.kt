package com.kiyori.feature.chat.components

import com.kiyori.capability.engines.EngineUsageReport
import com.kiyori.runtime.engines.codex.CodexQuotaView
import com.kiyori.runtime.engines.codex.CodexQuotaWindow
import java.text.NumberFormat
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
    val isUnknown: Boolean = false,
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
     * Resolves the header context-usage icon state (S09 / Q09 / §3.4 #7).
     *
     * Rules:
     * - For external engines (Codex / DeepSeek Harness), the top-bar ring entry is ALWAYS visible
     *   (`showRing = true`).
     * - When the window and usage are known: progress is clamped to `[0f, 1f]` while percentage text
     *   honestly displays true ratio (including >100% when exceeding context window).
     * - When a thread is confirmed empty (`!hasSentMessages` and `currentTokens == 0L`): renders `"0%"`.
     * - When messages have been sent (`hasSentMessages`) but context metrics or window are missing:
     *   renders `"—"` (`isUnknown = true`) instead of pretending `0%`!
     */
    fun resolveHeaderContextRing(
        currentTokens: Long,
        maxTokens: Long,
        externalEngineId: String?,
        isPreCompaction: Boolean = false,
        hasSentMessages: Boolean = false,
        usingCatalogEstimatedWindow: Boolean = false,
        hasReportedContextTokens: Boolean = currentTokens > 0L,
    ): HeaderContextRingState {
        val safeCurrent = currentTokens.coerceAtLeast(0L)
        if (externalEngineId != null) {
            if (maxTokens > 0L && (hasReportedContextTokens || !hasSentMessages)) {
                val ratio = safeCurrent.toDouble() / maxTokens.toDouble()
                val pct = (ratio * 100.0).roundToInt().coerceIn(0, 999)
                return HeaderContextRingState(
                    showRing = true,
                    progress = ratio.toFloat().coerceIn(0f, 1f),
                    percentageLabel = "$pct%",
                    ratio = ratio,
                    isApproximate = isPreCompaction || usingCatalogEstimatedWindow,
                    isUnknown = false,
                )
            }
            if (!hasSentMessages && safeCurrent == 0L) {
                return HeaderContextRingState(
                    showRing = true,
                    progress = 0f,
                    percentageLabel = "0%",
                    ratio = 0.0,
                    isApproximate = true,
                    isUnknown = false,
                )
            }
            // S09/Q09: Messages were sent, but context tokens or window are missing -> display "—", NEVER fake 0%!
            return HeaderContextRingState(
                showRing = true,
                progress = 0f,
                percentageLabel = "—",
                ratio = null,
                isApproximate = false,
                isUnknown = true,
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
            isUnknown = ratio == null,
        )
    }

    /**
     * Returns ONLY the authoritative same-source catalog window when provided (S09: never guess
     * a window from model display names or cross-source catalogs!).
     */
    fun resolveSameSourceCatalogWindow(catalogContextWindow: Long?): Long? =
        catalogContextWindow?.takeIf { it > 0L }

    /**
     * Exact window title formatter (§3.4 #5 / S09 / Q08).
     *
     * Rules:
     * - ONLY `300L` -> `"5 小时额度"`, ONLY `10_080L` -> `"每周额度"`, `1_440L` -> `"每日额度"`.
     * - Exact hours (`240 -> "4 小时额度"`, `360 -> "6 小时额度"`), hours+minutes (`330 -> "5 小时 30 分额度"`),
     *   exact minutes (`15 -> "15 分钟额度"`).
     * - Missing/non-positive duration -> `"额度周期未提供"` (NEVER guesses 5h or weekly!).
     */
    fun formatQuotaWindowTitle(
        windowDurationMins: Long?,
        @Suppress("UNUSED_PARAMETER") isPrimary: Boolean = true,
    ): String {
        val mins = windowDurationMins?.takeIf { it > 0L } ?: return "额度周期未提供"
        return when {
            mins == 300L -> "5 小时额度"
            mins == 10_080L -> "每周额度"
            mins == 1_440L -> "每日额度"
            mins % (24L * 60L) == 0L -> "${mins / (24L * 60L)} 天额度"
            mins % 60L == 0L -> "${mins / 60L} 小时额度"
            mins > 60L -> "${mins / 60L} 小时 ${mins % 60L} 分额度"
            else -> "${mins} 分钟额度"
        }
    }

    fun remainingPercent(usedPercent: Double?): Double? =
        usedPercent?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { (100.0 - it).coerceIn(0.0, 100.0) }

    fun formatQuotaPercent(percent: Double?): String? =
        percent?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let {
            if (it >= 10.0 || it == 0.0 || kotlin.math.abs(it - it.roundToInt()) < 0.05) {
                "${it.roundToInt()}%"
            } else {
                String.format(Locale.US, "%.1f%%", it)
            }
        }

    /**
     * Formats reset timestamp safely in local timezone (§3.4 #6 / S09).
     * When `resetMillis <= nowMillis`, explicitly reports `"已到重置时间，等待更新"` instead of `"即将重置"`.
     */
    fun formatQuotaResetTime(
        resetsAtEpochSeconds: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault(),
    ): String? {
        val sec = resetsAtEpochSeconds?.takeIf { it > 0L } ?: return null
        val resetMillis = runCatching { Math.multiplyExact(sec, 1000L) }.getOrNull() ?: return null
        val diffMillis = resetMillis - nowMillis
        if (diffMillis <= 0L) return "已到重置时间，等待更新"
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
        isDiskRestored: Boolean = false,
    ): String? {
        val ts = observedAtMillis?.takeIf { it > 0L } ?: return null
        val clockTime = SimpleDateFormat("HH:mm", locale).format(Date(ts))
        if (isDiskRestored) return "上次记录 · $clockTime"
        val diffMillis = nowMillis - ts
        if (diffMillis < 0L) return "上次记录 · $clockTime"
        return when {
            diffMillis < 60_000L -> "刚刚更新"
            diffMillis < 3_600_000L -> "${diffMillis / 60_000L} 分钟前更新"
            diffMillis < 86_400_000L -> "${diffMillis / 3_600_000L} 小时前更新"
            else -> "${SimpleDateFormat("M月d日 HH:mm", locale).format(Date(ts))} 更新"
        }
    }

    /** Tri-state ordinary usage label (§3.4 #4 / Q12): null produces null (never inferred!). */
    fun formatOrdinaryUsageAllowedLabel(ordinaryUsageAllowed: Boolean?): String? = when (ordinaryUsageAllowed) {
        true -> "常规用量可用"
        false -> "常规用量当前不可用"
        null -> null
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

    /**
     * Pure sanitized copy projection shared by UI and clipboard export (§3.4 #7 / Q02).
     * Intentionally omits account email, workspace name, credits balance, and URLs by default.
     */
    fun formatSanitizedUsageReport(
        engineTitle: String,
        modelId: String?,
        usage: EngineUsageReport?,
        effectiveContextWindow: Long?,
        usingEstimatedWindow: Boolean,
        quotaView: CodexQuotaView?,
        nowMillis: Long,
        locale: Locale = Locale.getDefault(),
    ): String {
        val nf = NumberFormat.getIntegerInstance(locale)
        fun fmt(v: Long?): String = v?.let(nf::format) ?: "暂无数据"
        fun formatHitRate(cached: Long?, input: Long?): String? {
            if (cached == null || input == null || input <= 0L) return null
            return formatCacheHitRate(cached.toDouble() / input.toDouble())
        }

        val lastTotal = usage?.effectiveLastContextTokens
        val lastHitRate = formatHitRate(usage?.lastCachedInputTokens, usage?.lastInputTokens)
        val totalHitRate = formatHitRate(usage?.totalCachedInputTokens, usage?.totalInputTokens)

        return buildString {
            appendLine("$engineTitle 用量与上下文")
            modelId?.takeIf { it.isNotBlank() }?.let { appendLine("模型：$it") }
            if (lastTotal != null && effectiveContextWindow != null && effectiveContextWindow > 0L) {
                val pct = formatContextUsage(lastTotal, effectiveContextWindow) ?: "—"
                val approx = if (usingEstimatedWindow) "约 " else ""
                val preComp = if (usage.isPreCompaction) "（压缩前的记录）" else ""
                appendLine("当前上下文：${approx}已用 $pct (${nf.format(lastTotal)} / ${nf.format(effectiveContextWindow)} tokens)$preComp")
            } else if (lastTotal != null) {
                appendLine("当前上下文：${nf.format(lastTotal)} tokens（窗口未提供）")
            } else {
                appendLine("当前上下文：暂无数据")
            }
            if (quotaView != null) {
                appendLine("--- 账号额度 ---")
                formatOrdinaryUsageAllowedLabel(quotaView.ordinaryUsageAllowed)?.let { appendLine("状态：$it") }
                fun appendWindow(w: CodexQuotaWindow) {
                    val title = formatQuotaWindowTitle(w.windowDurationMins)
                    val rem = formatQuotaPercent(remainingPercent(w.usedPercent))
                    val reset = formatQuotaResetTime(w.resetsAtEpochSeconds, nowMillis, locale)?.let { " · $it" }.orEmpty()
                    if (rem != null) {
                        appendLine("$title：剩余 $rem$reset")
                    } else {
                        appendLine("$title：暂无比例$reset")
                    }
                }
                quotaView.primary?.let(::appendWindow)
                quotaView.secondary?.let(::appendWindow)
                quotaView.bucketsByLimitId.values.forEach { b ->
                    val bTitle = formatLimitBucketTitle(b.limitId)
                    b.primary?.let { w ->
                        val rem = formatQuotaPercent(remainingPercent(w.usedPercent)) ?: "暂无比例"
                        appendLine("$bTitle（${formatQuotaWindowTitle(w.windowDurationMins)}）：剩余 $rem")
                    }
                }
            }
            if (usage?.isTurnUsage == true) {
                appendLine("--- 最近一轮 ---")
                appendLine("总计 ${fmt(usage.lastTokens)} · 缓存写入 ${fmt(usage.lastCacheWriteTokens)}")
            } else appendLine("--- 最近一次请求 ---")
            appendLine("输入：${fmt(usage?.lastInputTokens)} · 缓存命中：${fmt(usage?.lastCachedInputTokens)}${lastHitRate?.let { " ($it)" }.orEmpty()}")
            appendLine("输出：${fmt(usage?.lastOutputTokens)} · 推理：${fmt(usage?.lastReasoningOutputTokens)}")
            appendLine("--- 线程累计 ---")
            if (usage?.isTurnUsage == true) appendLine("缓存写入 ${fmt(usage.totalCacheWriteTokens)}")
            appendLine("总计：${fmt(usage?.totalTokens)} · 输入：${fmt(usage?.totalInputTokens)} · 缓存：${fmt(usage?.totalCachedInputTokens)}${totalHitRate?.let { " ($it)" }.orEmpty()} · 输出：${fmt(usage?.totalOutputTokens)}")
        }.trimEnd()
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
