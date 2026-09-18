package com.ai.assistance.operit.core.performance

/** 单次进程计数快照。负数表示 Android 未提供该计数，不能显示为零流量。 */
internal data class RuntimeCounters(val elapsedMs: Long, val cpuMs: Long, val received: Long, val sent: Long)

internal data class RuntimeRates(val cpuPercent: Double?, val receivedPerSecond: Double?, val sentPerSecond: Double?)

internal fun runtimeRates(previous: RuntimeCounters?, current: RuntimeCounters): RuntimeRates {
    val elapsed = previous?.let { current.elapsedMs - it.elapsedMs }
    if (previous == null || elapsed == null || elapsed !in 1L..5_000L) return RuntimeRates(null, null, null)
    fun rate(before: Long, after: Long): Double? =
        if (before < 0 || after < before) null else (after - before).toDouble() * 1_000 / elapsed
    // 100% 是一个逻辑核心，可超过 100%；不把动态核心数误当作稳定归一化分母。
    return RuntimeRates(rate(previous.cpuMs, current.cpuMs)?.div(10),
        rate(previous.received, current.received), rate(previous.sent, current.sent))
}
