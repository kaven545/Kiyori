package com.kiyori.feature.toolbox.screens.performance

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.kiyori.design.theme.KiyoriSemanticColors
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.design.theme.resolveKiyoriSemanticColors
import java.util.Locale
import kotlin.math.abs

@Immutable
internal data class MetricDisplaySpec(
    val key: String,
    val title: String,
    val shortLabel: String,
    val unit: String,
    val tone: KiyoriSemanticTone,
    val defaultPeak: Double = 100.0,
    val referenceLine: Double? = null,
)

internal object PerformanceMetricCatalog {
    val specs: Map<String, MetricDisplaySpec> = linkedMapOf(
        "cpu" to MetricDisplaySpec("cpu", "整机 CPU 负载", "CPU", "%", KiyoriSemanticTone.BLUE, 100.0),
        "gpu" to MetricDisplaySpec("gpu", "GPU 负载", "GPU", "%", KiyoriSemanticTone.PURPLE, 100.0),
        "gpu_mhz" to MetricDisplaySpec("gpu_mhz", "GPU 频率", "GPU 频率", "MHz", KiyoriSemanticTone.PURPLE, 1000.0),
        "memory" to MetricDisplaySpec("memory", "设备已用内存", "内存", "MiB", KiyoriSemanticTone.CYAN, 1024.0),
        "temperature" to MetricDisplaySpec("temperature", "电池温度", "电池温度", "°C", KiyoriSemanticTone.ORANGE, 55.0, 42.0),
        "soc_temp" to MetricDisplaySpec("soc_temp", "SoC / CPU 温度", "芯片温度", "°C", KiyoriSemanticTone.RED, 85.0, 65.0),
        "current" to MetricDisplaySpec("current", "电池电流", "电流", "mA", KiyoriSemanticTone.PINK, 2000.0),
        "power" to MetricDisplaySpec("power", "电池端功率", "功率", "W", KiyoriSemanticTone.PINK, 15.0),
        "app_cpu" to MetricDisplaySpec("app_cpu", "目标主进程 CPU", "进程 CPU", "% / 核", KiyoriSemanticTone.BLUE, 100.0),
        "app_rss" to MetricDisplaySpec("app_rss", "目标主进程 RSS", "进程内存", "MiB", KiyoriSemanticTone.CYAN, 512.0),
        "fps" to MetricDisplaySpec("fps", "实时帧率", "FPS", "FPS", KiyoriSemanticTone.GREEN, 60.0, 60.0),
        "frame_p95" to MetricDisplaySpec("frame_p95", "帧时间 P95", "P95", "ms", KiyoriSemanticTone.ORANGE, 33.3, 16.7),
        "frame_low" to MetricDisplaySpec("frame_low", "窗口 1% Low", "1% Low", "FPS", KiyoriSemanticTone.GREEN, 60.0, 45.0),
    )

    fun spec(key: String): MetricDisplaySpec =
        specs[key] ?: MetricDisplaySpec(key, key, key, "", KiyoriSemanticTone.BLUE, 100.0)
}

@Composable
internal fun performanceToneColors(tone: KiyoriSemanticTone): KiyoriSemanticColors {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return resolveKiyoriSemanticColors(tone, isDark)
}

@Composable
internal fun thermalToneForCelsius(celsius: Double?): KiyoriSemanticColors {
    val tone = when {
        celsius == null -> KiyoriSemanticTone.CYAN
        celsius >= 44.0 -> KiyoriSemanticTone.RED
        celsius >= 38.0 -> KiyoriSemanticTone.ORANGE
        else -> KiyoriSemanticTone.GREEN
    }
    return performanceToneColors(tone)
}

@Composable
internal fun fpsToneForValue(fps: Double?, refreshRateHz: Float = 60f): KiyoriSemanticColors {
    val target = refreshRateHz.coerceIn(30f, 120f).toDouble()
    val tone = when {
        fps == null -> KiyoriSemanticTone.BLUE
        fps >= target * 0.85 -> KiyoriSemanticTone.GREEN
        fps >= target * 0.55 -> KiyoriSemanticTone.ORANGE
        else -> KiyoriSemanticTone.RED
    }
    return performanceToneColors(tone)
}

@Composable
internal fun loadToneForPercent(percent: Double?): KiyoriSemanticColors {
    val tone = when {
        percent == null -> KiyoriSemanticTone.BLUE
        percent >= 85.0 -> KiyoriSemanticTone.RED
        percent >= 60.0 -> KiyoriSemanticTone.ORANGE
        else -> KiyoriSemanticTone.BLUE
    }
    return performanceToneColors(tone)
}

internal fun monitorNumber(value: Double?, decimals: Int = 1): String =
    value?.takeIf { it.isFinite() }?.let {
        String.format(Locale.getDefault(), "%.${decimals}f", it)
    } ?: "—"

internal fun formatFrequency(mhz: Double?): String {
    if (mhz == null || !mhz.isFinite() || mhz <= 0.0) return "—"
    return if (mhz >= 1000.0) {
        String.format(Locale.getDefault(), "%.2f GHz", mhz / 1000.0)
    } else {
        String.format(Locale.getDefault(), "%.0f MHz", mhz)
    }
}

// 整机负载按百分制。按核累计的进程负载（% / 核）仍可超过 100。
internal fun telemetryUpperBound(unit: String, minimum: Double, maximum: Double, reference: Double?): Double =
    if (unit == "%") 100.0 else maxOf(minimum, maximum * 1.12, reference ?: 0.0)

internal fun formatMemorySize(mib: Double?): String {
    if (mib == null || !mib.isFinite() || mib < 0.0) return "—"
    return if (mib >= 1024.0) {
        String.format(Locale.getDefault(), "%.2f GiB", mib / 1024.0)
    } else {
        String.format(Locale.getDefault(), "%.0f MiB", mib)
    }
}

internal fun formatPowerWatts(watts: Double?): String {
    if (watts == null || !watts.isFinite()) return "—"
    if (watts == 0.0) return "0 W"
    val sign = if (watts < 0.0) "−" else "+"
    val magnitude = abs(watts)
    return when {
        magnitude < 0.0001 -> "$sign<0.1 mW"
        magnitude < 0.01 -> "$sign${monitorNumber(magnitude * 1000, 1)} mW"
        else -> "$sign${monitorNumber(magnitude, 2)} W"
    }
}

/** 缩放只改变显示范围，值、缺测点和阈值均保持原始采样单位。 */
internal fun telemetryBounds(
    unit: String, minData: Double, maxData: Double, minimumPeak: Double,
    allowNegative: Boolean, reference: Double?, zoom: Boolean,
): Pair<Double, Double> {
    val floor = if (allowNegative) minOf(0.0, minData * 1.1) else 0.0
    val ceiling = if (unit == "MiB") maxOf(minimumPeak, maxData)
        else telemetryUpperBound(unit, minimumPeak, maxData, reference)
    if (!zoom) return floor to ceiling
    val margin = maxOf((maxData - minData) * 0.12, when (unit) {
        "MiB" -> 2.0
        "W" -> 0.01
        else -> 0.1
    })
    return maxOf(floor, minData - margin) to minOf(ceiling, maxData + margin)
}

internal fun telemetryLabel(value: Double?, unit: String): String {
    if (value == null || !value.isFinite()) return "—"
    return when (unit) {
        "MiB" -> "${monitorNumber(value / 1024.0, 3)} GiB"
        "W" -> formatPowerWatts(value)
        else -> "${monitorNumber(value)} $unit"
    }
}

internal fun formatNetworkRate(bytesPerSec: Double?): String {
    if (bytesPerSec == null || !bytesPerSec.isFinite() || bytesPerSec < 0.0) return "—"
    return when {
        bytesPerSec >= 1_048_576.0 -> String.format(Locale.getDefault(), "%.2f MB/s", bytesPerSec / 1_048_576.0)
        bytesPerSec >= 1024.0 -> String.format(Locale.getDefault(), "%.1f KB/s", bytesPerSec / 1024.0)
        else -> String.format(Locale.getDefault(), "%.0f B/s", bytesPerSec)
    }
}

internal fun formatDurationClock(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }
}

internal fun formatFileSizeBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1_048_576L -> String.format(Locale.getDefault(), "%.2f MB", safe / 1_048_576.0)
        safe >= 1024L -> String.format(Locale.getDefault(), "%.1f KB", safe / 1024.0)
        else -> "$safe B"
    }
}

internal fun smoothnessLabel(fps: Double?, stabilityScore: Double?): String = when {
    fps == null -> "等待帧数据"
    fps >= 55.0 && (stabilityScore == null || stabilityScore >= 82.0) -> "极度流畅"
    fps >= 45.0 && (stabilityScore == null || stabilityScore >= 65.0) -> "流畅稳定"
    fps >= 30.0 -> "轻微波动"
    else -> "明显卡顿"
}

internal fun shortenLayerName(raw: String): String {
    val trimmed = raw.trim()
    val slashIdx = trimmed.indexOf('/')
    return if (slashIdx in 1 until trimmed.length - 1) {
        trimmed.substring(slashIdx + 1).removeSuffix("#0")
    } else {
        trimmed.removeSuffix("#0")
    }
}
