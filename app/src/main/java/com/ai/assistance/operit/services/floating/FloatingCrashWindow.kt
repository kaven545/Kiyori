package com.ai.assistance.operit.services.floating

internal object FloatingCrashWindow {
    fun nextCount(previousCount: Int, previousAt: Long, now: Long): Int =
        if (previousCount > 0 && previousAt > 0 && now >= previousAt && now - previousAt <= 60_000) {
            previousCount.coerceAtMost(3) + 1
        } else 1
}
