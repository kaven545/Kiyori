package com.kiyori.ui.chat

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal object QuotaLabels {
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

    fun formatQuotaPercent(percent: Double?): String? =
        percent?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let {
            if (it >= 10.0 || it == 0.0 || abs(it - it.roundToInt()) < 0.05) {
                "${it.roundToInt()}%"
            } else {
                String.format(Locale.US, "%.1f%%", it)
            }
        }
}
