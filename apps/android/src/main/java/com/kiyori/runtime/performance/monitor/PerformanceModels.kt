package com.kiyori.runtime.performance.monitor

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

/** 读超时是可观察的采样失败；只有父任务取消才沿生命周期取消路径退出。 */
internal suspend fun <T> monitorReadTimeout(timeoutMs: Long = 8_000, block: suspend () -> T): T =
    try {
        withTimeout(timeoutMs) { block() }
    } catch (timeout: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        throw IllegalStateException("采集超时，请检查权限或设备服务后重试", timeout)
    }

enum class MonitorAccess {
    BASIC,
    PRIVILEGED,
}

/** 帧时间采集通道：显式图层优先使用 SurfaceFlinger --latency，GfxInfo 适用于标准 Android 应用与 Compose/View 渲染。 */
enum class FrameCaptureSource {
    AUTO,
    SURFACE_FLINGER_LATENCY,
    GFXINFO_FRAMESTATS,
}

/** 悬浮监控样式，参考 Scene 多档浮窗体验。 */
enum class OverlayStyle {
    /** 极简横条：单行高对比度指标胶囊，适合游戏全屏场景。 */
    MINI_BAR,

    /** 精简卡片：实时微折线 + 核心指标 + 快捷录屏/暂停控制。 */
    COMPACT_CARD,

    /** 专业仪表盘：FPS/1% Low + CPU/GPU 负载频率 + 内存 + 温度功耗完整遥测。 */
    FULL_HUD,
}

data class OverlayConfig(
    val style: OverlayStyle = OverlayStyle.COMPACT_CARD,
    val opacity: Float = 0.88f,
    val locked: Boolean = false,
    val snapToEdge: Boolean = true,
    val showFps: Boolean = true,
    val showCpu: Boolean = true,
    val showGpu: Boolean = true,
    val showMemory: Boolean = true,
    val showTempPower: Boolean = true,
) {
    init {
        require(opacity in 0.40f..1.0f) { "悬浮窗不透明度必须在 40% 到 100% 之间" }
    }
}

data class MonitorConfig(
    val access: MonitorAccess = MonitorAccess.BASIC,
    val packageName: String? = null,
    val layer: String? = null,
    val intervalMs: Long = 1_000,
    val frameSource: FrameCaptureSource = FrameCaptureSource.AUTO,
    val autoDetectForeground: Boolean = false,
) {
    init {
        require(packageName == null || packageName.matches(PACKAGE_REGEX)) {
            "无效的应用包名：$packageName"
        }
        require(layer == null || (packageName != null && layer.length in 1..1024 && layer.none { it.isISOControl() })) {
            "无效的呈现图层名称"
        }
        require(intervalMs in SUPPORTED_INTERVALS) {
            "不支持的采样间隔：$intervalMs ms"
        }
        require(access == MonitorAccess.PRIVILEGED || (packageName == null && layer == null && !autoDetectForeground)) {
            "普通读取模式不能选择跨应用监测或前台自动跟随"
        }
    }

    companion object {
        val SUPPORTED_INTERVALS = listOf(500L, 1_000L, 2_000L, 5_000L)
        val PACKAGE_REGEX = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
    }
}

/** null 表示缺少证据，不能转换为零负载、零耗电或零帧率。 */
data class MonitorReading(
    val value: Double?,
    val source: String,
    val reason: String? = null,
)

data class MonitorCore(
    val id: Int,
    val mhz: MonitorReading,
    val load: MonitorReading,
    val online: Boolean? = null,
    val minMhz: Double? = null,
    val maxMhz: Double? = null,
    val governor: String? = null,
    val clusterId: Int = 0,
)

/** CPU 硬件集群（效能核 / 性能核 / 超大核）。 */
data class CpuClusterInfo(
    val clusterId: Int,
    val label: String,
    val coreIds: List<Int>,
    val curMhz: Double? = null,
    val minMhz: Double? = null,
    val maxMhz: Double? = null,
    val avgLoad: Double? = null,
    val governor: String? = null,
)

enum class ThermalCategory {
    SOC,
    CPU,
    GPU,
    BATTERY,
    SKIN,
    PMIC,
    OTHER,
}

data class ThermalSensorReading(
    val zoneId: Int,
    val rawType: String,
    val label: String,
    val celsius: Double,
    val category: ThermalCategory,
)

data class MemorySnapshot(
    val totalMiB: Double,
    val usedMiB: Double,
    val availableMiB: Double,
    val cachedMiB: Double? = null,
    val buffersMiB: Double? = null,
    val swapTotalMiB: Double? = null,
    val swapUsedMiB: Double? = null,
    val source: String = "ActivityManager",
) {
    val usedPercent: Double
        get() = if (totalMiB > 0.0) (usedMiB / totalMiB * 100.0).coerceIn(0.0, 100.0) else 0.0
}

data class BatterySnapshot(
    val levelPercent: Int? = null,
    val status: String = "未知",
    val health: String = "未知",
    val technology: String = "",
    val plugged: String = "未充电",
    val isCharging: Boolean = false,
    val voltageMv: Int? = null,
    val temperatureC: Double? = null,
    val currentMa: Double? = null,
    val powerW: Double? = null,
    val chargeCounterMah: Double? = null,
)

data class NetworkSnapshot(
    val rxBytesPerSec: Double? = null,
    val txBytesPerSec: Double? = null,
    val totalRxBytes: Long = 0L,
    val totalTxBytes: Long = 0L,
)

data class DeviceHardwareProfile(
    val brand: String,
    val model: String,
    val socName: String,
    val hardware: String,
    val abi: String,
    val androidVersion: String,
    val sdkInt: Int,
    val kernelVersion: String,
    val totalRamMiB: Double,
    val coreCount: Int,
    val refreshRateHz: Float,
    val resolution: String,
)

data class FrameHistogramBucket(
    val label: String,
    val count: Int,
    val ratio: Float,
    val tier: Int, // 0 = ultra smooth, 1 = smooth, 2 = warning, 3 = jank
)

data class FrameStatistics(
    val fps: Double?,
    val p95Ms: Double?,
    val onePercentLow: Double?,
    val longestMs: Double?,
    val avgFrameMs: Double? = null,
    val p50Ms: Double? = null,
    val p90Ms: Double? = null,
    val p99Ms: Double? = null,
    val pointOnePercentLow: Double? = null,
    val jankCount: Int = 0,
    val bigJankCount: Int = 0,
    val stutterRatioPercent: Double? = null,
    val stabilityScore: Double? = null,
    val histogram: List<FrameHistogramBucket> = emptyList(),
)

data class MetricAggregate(
    val min: Double,
    val avg: Double,
    val max: Double,
    val count: Int,
)

data class LiveSessionStats(
    val sampleCount: Int = 0,
    val cpu: MetricAggregate? = null,
    val gpu: MetricAggregate? = null,
    val fps: MetricAggregate? = null,
    val temperature: MetricAggregate? = null,
    val power: MetricAggregate? = null,
    val memoryUsedMiB: MetricAggregate? = null,
    val totalFrames: Int = 0,
    val totalJanks: Int = 0,
)

data class MonitorSample(
    val wallTimeMs: Long,
    val elapsedMs: Long,
    val readings: Map<String, MonitorReading>,
    val cores: List<MonitorCore> = emptyList(),
    val frameTimesMs: List<Double> = emptyList(),
    val samplingMs: Long = 0,
    val clusters: List<CpuClusterInfo> = emptyList(),
    val thermals: List<ThermalSensorReading> = emptyList(),
    val memory: MemorySnapshot? = null,
    val battery: BatterySnapshot? = null,
    val network: NetworkSnapshot? = null,
    val foregroundPackage: String? = null,
    val processThreads: Int? = null,
    val processPid: Long? = null,
    val gpuMemoryMiB: Double? = null,
    val gpuMaxMhz: Double? = null,
)

data class MonitorState(
    val config: MonitorConfig = MonitorConfig(),
    val overlayConfig: OverlayConfig = OverlayConfig(),
    val deviceProfile: DeviceHardwareProfile? = null,
    val running: Boolean = false,
    val paused: Boolean = false,
    val recording: Boolean = false,
    val overlay: Boolean = false,
    val sample: MonitorSample? = null,
    val history: List<MonitorSample> = emptyList(),
    val sessionStats: LiveSessionStats = LiveSessionStats(),
    val error: String? = null,
    val recordSamples: Int = 0,
    val recordStartedMs: Long? = null,
    val recordId: String? = null,
    val activePackage: String? = null,
)

data class MonitorRecord(
    val id: String,
    val startedMs: Long,
    val packageName: String?,
    val interrupted: Boolean,
    val bytes: Long,
    val error: String? = null,
    val title: String? = null,
    val layer: String? = null,
    val access: String? = null,
    val intervalMs: Long? = null,
    val deviceModel: String? = null,
    val sampleCount: Int? = null,
    val durationMs: Long? = null,
    val avgFps: Double? = null,
    val onePercentLow: Double? = null,
    val avgCpu: Double? = null,
    val avgGpu: Double? = null,
    val maxTemp: Double? = null,
)

data class RecordTimelinePoint(
    val wallTimeMs: Long,
    val elapsedMs: Long,
    val offsetMs: Long,
    val samplingMs: Long,
    val cpu: Double?,
    val gpu: Double?,
    val gpuMhz: Double?,
    val memoryMiB: Double?,
    val temperature: Double?,
    val currentMa: Double?,
    val powerW: Double?,
    val appCpu: Double?,
    val appRssMiB: Double?,
    val fps: Double?,
    val frameP95Ms: Double?,
    val frameLow1Pct: Double?,
)

data class MonitorRecordSummary(
    val samples: Int,
    val frameCount: Int,
    val frames: FrameStatistics,
    val elapsedMs: Long,
    val cpu: MetricAggregate? = null,
    val gpu: MetricAggregate? = null,
    val gpuMhz: MetricAggregate? = null,
    val memoryMiB: MetricAggregate? = null,
    val temperature: MetricAggregate? = null,
    val powerW: MetricAggregate? = null,
    val appCpu: MetricAggregate? = null,
    val appRssMiB: MetricAggregate? = null,
    val avgSamplingMs: Double? = null,
)

data class MonitorRecordDetail(
    val record: MonitorRecord,
    val summary: MonitorRecordSummary,
    val timeline: List<RecordTimelinePoint>,
    val frameTimesMs: List<Double>,
)

data class CpuTicks(val total: Long, val idle: Long)
data class ProcessTicks(val pid: Long, val start: Long, val ticks: Long)
