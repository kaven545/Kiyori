package com.kiyori.runtime.performance.monitor

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Scene CpuLoadUtils / CpuFrequencyUtils / GpuUtils / FpsUtils 的只读算法移植与现代化扩展：
 * - CPU 差分修正 guest 重复计数并将 iowait 计入空闲
 * - 进程 CPU 验证 PID + starttime 防止 PID 复用
 * - SurfaceFlinger --latency 精确解析 actualPresentTime 并识别 127 帧环形缓冲覆盖
 * - GfxInfo framestats 解析支持 Android 10–16 应用与 Compose/View 帧耗时分析
 * - 多厂商 GPU（Adreno / Mali / Dimensity GED / Exynos / Tensor）只读频率与负载归一化
 * - 热区传感器分类、/proc/meminfo 解析、CPU 集群拓扑分组与帧时间直方图/稳帧指数
 *
 * 来源与原始输入：libraries/scene/upstream.json（GPL-3.0，helloklf/vtools）。
 */
object SceneMetricParser {
    private val whitespace = Regex("\\s+")
    private val cpuLineRegex = Regex("cpu[0-9]*")
    private val foregroundRegexes = listOf(
        Regex("mCurrentFocus=Window\\{[^}]*\\s([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/"),
        Regex("mFocusedApp=ActivityRecord\\{[^}]*\\s([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/"),
        Regex("topResumedActivity=ActivityRecord\\{[^}]*\\s([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/"),
        Regex("ResumedActivity: ActivityRecord\\{[^}]*\\s([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/"),
    )

    fun cpuTicks(text: String): Map<String, CpuTicks> =
        text.lineSequence().mapNotNull { line ->
            val fields = line.trim().split(whitespace)
            if (!fields.first().matches(cpuLineRegex) || fields.size < 5) return@mapNotNull null
            val ticks = fields.drop(1).take(8).map { it.toLongOrNull() ?: return@mapNotNull null }
            if (ticks.any { it < 0 }) return@mapNotNull null
            fields.first() to CpuTicks(ticks.sum(), ticks[3] + ticks.getOrElse(4) { 0 })
        }.toMap()

    fun cpuLoad(previous: CpuTicks?, current: CpuTicks?): Double? {
        if (previous == null || current == null) return null
        val total = current.total - previous.total
        val idle = current.idle - previous.idle
        if (total <= 0 || idle < 0 || idle > total) return null
        return 100.0 * (total - idle) / total
    }

    fun processTicks(line: String): ProcessTicks? {
        // comm 允许空格和括号，不能对整行直接按空白拆分。
        val closing = line.lastIndexOf(')')
        if (closing < 0) return null
        val pid = line.substringBefore(' ').toLongOrNull() ?: return null
        val fields = line.substring(closing + 1).trim().split(whitespace)
        if (fields.size < 20) return null
        val user = fields[11].toLongOrNull() ?: return null
        val system = fields[12].toLongOrNull() ?: return null
        val start = fields[19].toLongOrNull() ?: return null
        return ProcessTicks(pid, start, user + system)
    }

    fun processCpu(previous: List<ProcessTicks>, current: List<ProcessTicks>, totalDelta: Long, cores: Int): Double? {
        if (totalDelta <= 0 || cores <= 0 || current.isEmpty()) return null
        val old = previous.associateBy { it.pid to it.start }
        // PID 复用或新增进程的首点不能与旧计数相减。
        if (current.map { it.pid to it.start }.toSet() != old.keys) return null
        val delta = current.sumOf { it.ticks - old.getValue(it.pid to it.start).ticks }
        return if (delta < 0) null else 100.0 * delta * cores / totalDelta
    }

    fun processThreads(statusText: String): Int? =
        Regex("(?m)^Threads:\\s+(\\d+)").find(statusText)?.groupValues?.get(1)?.toIntOrNull()

    fun processVmRssKib(statusText: String): Double? =
        Regex("(?m)^VmRSS:\\s+(\\d+)\\s+kB").find(statusText)?.groupValues?.get(1)?.toDoubleOrNull()

    fun presentedFrames(text: String): List<Long> =
        text.lineSequence().mapNotNull { line ->
            val fields = line.trim().split(whitespace)
            if (fields.size != 3) return@mapNotNull null
            // SurfaceFlinger --latency 的第二列是 actualPresentTime；排除未呈现的哨兵。
            fields[1].toLongOrNull()?.takeIf { it > 0 && it != Long.MAX_VALUE }
        }.distinct().sorted().toList()

    /**
     * 解析 `dumpsys gfxinfo <pkg> framestats` 的 PROFILEDATA 块。
     * 返回 `(frameCompletedNs, frameDurationMs)` 对列表，按 completedNs 升序去重。
     * 列定义参考 Android HWUI ProfileData：
     * 0=Flags, 1=IntendedVsync, 2=Vsync, ..., 13=FrameCompleted（Android 12+ 可能扩展至 16+ 列，但前 14 列稳定）。
     */
    fun gfxInfoFrameSamples(text: String): List<Pair<Long, Double>> {
        var inProfileData = false
        val results = LinkedHashMap<Long, Double>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line == "---PROFILEDATA---") {
                inProfileData = !inProfileData
                continue
            }
            if (!inProfileData || line.isEmpty() || line.startsWith("Flags")) continue
            val cols = line.split(',')
            if (cols.size < 14) continue
            val flags = cols[0].trim().toLongOrNull() ?: continue
            // bit 0 为 1 表示异常/忽略帧（如首帧跳过），遵循 Android framestats 约定过滤。
            if ((flags and 1L) != 0L) continue
            val intendedVsync = cols[1].trim().toLongOrNull() ?: continue
            val completed = cols[13].trim().toLongOrNull() ?: continue
            if (intendedVsync <= 0L || completed <= intendedVsync || completed == Long.MAX_VALUE) continue
            val durationMs = (completed - intendedVsync) / 1_000_000.0
            if (durationMs in 0.1..5_000.0) {
                results[completed] = durationMs
            }
        }
        return results.entries.sortedBy { it.key }.map { it.key to it.value }
    }

    fun frameStatistics(timesMs: List<Double>, jankThresholdMs: Double = 16.67): FrameStatistics {
        val valid = timesMs.filter { it > 0.0 && it.isFinite() }.sorted()
        if (valid.isEmpty()) return FrameStatistics(null, null, null, null)

        val count = valid.size
        fun percentile(p: Double): Double =
            valid[ceil(count * p).toInt().coerceIn(1, count) - 1]

        val avgMs = valid.average()
        val slow1PctCount = ceil(count * 0.01).toInt().coerceAtLeast(1)
        val slow01PctCount = ceil(count * 0.001).toInt().coerceAtLeast(1)
        val onePercentLow = 1000.0 / valid.takeLast(slow1PctCount).average()
        val pointOnePercentLow = 1000.0 / valid.takeLast(slow01PctCount).average()

        val jankCount = valid.count { it > jankThresholdMs }
        val bigJankCount = valid.count { it > 50.0 }
        val stutterRatio = (jankCount.toDouble() / count) * 100.0

        // 稳帧指数（0..100）：综合帧时间变异系数（CV）与卡顿比例。
        val variance = valid.sumOf { val d = it - avgMs; d * d } / count
        val stdDev = sqrt(variance)
        val cv = if (avgMs > 0.0) stdDev / avgMs else 0.0
        val stabilityScore = (100.0 - cv * 48.0 - stutterRatio * 0.65).coerceIn(0.0, 100.0)

        val b0 = valid.count { it < 8.5 }
        val b1 = valid.count { it >= 8.5 && it < 16.8 }
        val b2 = valid.count { it >= 16.8 && it < 25.0 }
        val b3 = valid.count { it >= 25.0 && it < 33.5 }
        val b4 = valid.count { it >= 33.5 && it < 50.0 }
        val b5 = valid.count { it >= 50.0 }
        val denom = count.toFloat()
        val histogram = listOf(
            FrameHistogramBucket("<8.5ms", b0, b0 / denom, 0),
            FrameHistogramBucket("8.5-16.8", b1, b1 / denom, 0),
            FrameHistogramBucket("16.8-25", b2, b2 / denom, 1),
            FrameHistogramBucket("25-33.5", b3, b3 / denom, 2),
            FrameHistogramBucket("33.5-50", b4, b4 / denom, 2),
            FrameHistogramBucket(">50ms", b5, b5 / denom, 3),
        )

        return FrameStatistics(
            fps = 1000.0 / avgMs,
            p95Ms = percentile(0.95),
            onePercentLow = onePercentLow,
            longestMs = valid.last(),
            avgFrameMs = avgMs,
            p50Ms = percentile(0.50),
            p90Ms = percentile(0.90),
            p99Ms = percentile(0.99),
            pointOnePercentLow = pointOnePercentLow,
            jankCount = jankCount,
            bigJankCount = bigJankCount,
            stutterRatioPercent = stutterRatio,
            stabilityScore = stabilityScore,
            histogram = histogram,
        )
    }

    /**
     * 多厂商 GPU 频率解析（参考 Scene GpuUtils.java，覆盖 Adreno / Mali / Dimensity GED / Exynos）：
     * - Adreno `cur_freq` / Mali `cur_freq` 为 Hz（如 `680000000` -> `680.0 MHz`）
     * - Adreno `clock_mhz` 为 MHz（如 `680` -> `680.0 MHz`）
     * - MediaTek `current_freqency` 常见为 `<idx> <khz>`（如 `2 850000` -> `850.0 MHz`）或单列 kHz
     * - `/proc/gpufreqv2/gpufreq_status` 含 `cur_freq: 850000` (kHz)
     */
    fun parseGpuFreqMhz(raw: String, sourcePath: String): Double? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = sourcePath.lowercase(Locale.ROOT)
        // MediaTek gpufreqv2 status 格式
        if (lower.contains("gpufreq_status")) {
            val match = Regex("cur_freq\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE).find(text)
            val khz = match?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
            return normalizeFreqToMhz(khz, unitHint = "khz")
        }
        // MediaTek GED current_freqency: "0 850000" 或单值 kHz
        if (lower.contains("current_freqency") || lower.contains("current_frequency")) {
            val tokens = text.split(whitespace)
            val khz = (if (tokens.size >= 2) tokens[1] else tokens[0]).toDoubleOrNull() ?: return null
            return normalizeFreqToMhz(khz, unitHint = "khz")
        }
        val firstToken = text.substringBefore('\n').trim().split(whitespace).firstOrNull()?.toDoubleOrNull() ?: return null
        if (firstToken <= 0.0) return null
        return when {
            lower.endsWith("clock_mhz") || lower.endsWith("gpu_clock") -> normalizeFreqToMhz(firstToken, unitHint = "auto")
            else -> normalizeFreqToMhz(firstToken, unitHint = "hz")
        }
    }

    private fun normalizeFreqToMhz(raw: Double, unitHint: String): Double? {
        if (!raw.isFinite() || raw <= 0.0) return null
        val mhz = when {
            raw >= 10_000_000.0 -> raw / 1_000_000.0 // Hz
            raw >= 10_000.0 -> raw / 1_000.0 // kHz
            unitHint == "hz" && raw >= 100_000.0 -> raw / 1_000_000.0
            else -> raw // MHz
        }
        return mhz.takeIf { it in 1.0..5_000.0 }
    }

    /**
     * 多厂商 GPU 负载解析（参考 Scene GpuUtils.java）：
     * - Adreno `gpu_busy_percentage`: `35 %` 或 `35%`
     * - Adreno `gpubusy`: `<busy> <total>` 双列计数（不适用于单点，返回 null）
     * - MediaTek `gpu_utilization`: `42 40 2`（第一列为总负载%）
     * - Mali `utilisation`: `64`
     */
    fun parseGpuLoadPercent(raw: String, sourcePath: String = ""): Double? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = sourcePath.lowercase(Locale.ROOT)
        if (lower.contains("gpufreq_status")) {
            val match = Regex("loading\\s*[:=]\\s*(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).find(text)
            return match?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
        }
        val first = text.substringBefore('\n').trim().split(whitespace).firstOrNull()
            ?.removeSuffix("%")?.toDoubleOrNull() ?: return null
        return first.takeIf { it in 0.0..100.0 }
    }

    /** 解析 `/proc/meminfo` 获取精确 RAM / Cached / Buffers / Swap 分布（单位 MiB）。 */
    fun parseMemInfo(text: String): MemorySnapshot? {
        val map = HashMap<String, Double>(16)
        for (line in text.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            val valueKib = line.substring(colon + 1).trim().split(whitespace).firstOrNull()?.toDoubleOrNull() ?: continue
            map[key] = valueKib / 1024.0
        }
        val total = map["MemTotal"] ?: return null
        val available = map["MemAvailable"] ?: run {
            val free = map["MemFree"] ?: return null
            val cached = map["Cached"] ?: 0.0
            val buffers = map["Buffers"] ?: 0.0
            (free + cached + buffers).coerceAtMost(total)
        }
        val used = (total - available).coerceAtLeast(0.0)
        val swapTotal = map["SwapTotal"]
        val swapFree = map["SwapFree"]
        val swapUsed = if (swapTotal != null && swapFree != null) (swapTotal - swapFree).coerceAtLeast(0.0) else null
        return MemorySnapshot(
            totalMiB = total,
            usedMiB = used,
            availableMiB = available,
            cachedMiB = map["Cached"],
            buffersMiB = map["Buffers"],
            swapTotalMiB = swapTotal,
            swapUsedMiB = swapUsed,
            source = "/proc/meminfo",
        )
    }

    /**
     * 解析批量热区传感器行，格式：`zoneId|type|rawTemp`（每行一个传感器）。
     * 自动识别毫摄氏度（如 `42500` -> `42.5°C`）与摄氏度（如 `42` -> `42.0°C`），过滤无效哨兵值。
     */
    fun parseThermalZones(text: String): List<ThermalSensorReading> {
        val readings = mutableListOf<ThermalSensorReading>()
        for (line in text.lineSequence()) {
            val parts = line.trim().split('|')
            if (parts.size < 3) continue
            val zoneId = parts[0].toIntOrNull() ?: continue
            val rawType = parts[1].trim()
            val rawTemp = parts[2].trim().toDoubleOrNull() ?: continue
            if (rawType.isEmpty() || rawTemp == 0.0 || abs(rawTemp) > 300_000.0) continue
            val celsius = when {
                abs(rawTemp) >= 1000.0 -> rawTemp / 1000.0
                abs(rawTemp) >= 200.0 -> rawTemp / 10.0
                else -> rawTemp
            }
            if (celsius !in -20.0..135.0) continue
            val (category, label) = classifyThermalZone(rawType)
            readings += ThermalSensorReading(zoneId, rawType, label, celsius, category)
        }
        // 按关注优先级排序并去除同名重复，保留高价值核心传感器。
        return readings
            .sortedWith(compareBy<ThermalSensorReading> { it.category.ordinal }.thenByDescending { it.celsius })
            .distinctBy { "${it.category}:${it.label}" }
    }

    internal fun classifyThermalZone(rawType: String): Pair<ThermalCategory, String> {
        val lower = rawType.lowercase(Locale.ROOT)
        return when {
            lower.contains("gpu") || lower.contains("gpuss") -> ThermalCategory.GPU to "GPU 核心"
            lower.contains("battery") || lower.contains("bms") || lower == "batt" -> ThermalCategory.BATTERY to "电池热敏"
            lower.contains("skin") || lower.contains("quiet") || lower.contains("xo-therm") || lower.contains("shell") ->
                ThermalCategory.SKIN to "机身表面"
            lower.contains("pmic") || lower.contains("pm8") || lower.contains("chg") -> ThermalCategory.PMIC to "电源芯片"
            lower.contains("cpu") || lower.contains("cpuss") || lower.contains("big") || lower.contains("little") || lower.contains("prime") -> {
                val sub = when {
                    lower.contains("prime") || lower.contains("gold-plus") || lower.contains("cpu-1-7") -> "CPU 超大核"
                    lower.contains("big") || lower.contains("gold") -> "CPU 大核"
                    lower.contains("little") || lower.contains("silver") -> "CPU 小核"
                    else -> "CPU 传感器"
                }
                ThermalCategory.CPU to sub
            }
            lower.contains("soc") || lower.contains("tsens") || lower.contains("mtkts") || lower.contains("ap") ->
                ThermalCategory.SOC to "SoC 核心"
            else -> ThermalCategory.OTHER to rawType.take(20)
        }
    }

    /**
     * 按硬件 `related_cpus` 或最大频率将核心分组为小核 / 大核 / 超大核集群。
     */
    fun buildCpuClusters(
        cores: List<MonitorCore>,
        relatedGroups: List<List<Int>> = emptyList(),
    ): List<CpuClusterInfo> {
        if (cores.isEmpty()) return emptyList()
        val coreById = cores.associateBy { it.id }

        val rawGroups: List<List<Int>> = if (relatedGroups.isNotEmpty()) {
            relatedGroups
                .map { group -> group.filter { it in coreById }.distinct().sorted() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sortedBy { it.first() }
        } else {
            // 若无 related_cpus，按 maxMhz 分桶（允许 50 MHz 内合并），否则归为单一集群。
            val grouped = linkedMapOf<Int, MutableList<Int>>()
            cores.sortedBy { it.id }.forEach { core ->
                val bucket = ((core.maxMhz ?: 0.0) / 50.0).toInt()
                grouped.getOrPut(bucket) { mutableListOf() }.add(core.id)
            }
            grouped.values.sortedBy { it.first() }
        }

        // 按集群最大频率升序命名：效能核 -> 性能核 -> 超大核
        val sortedByPeak = rawGroups.mapIndexed { idx, ids ->
            val maxPeak = ids.mapNotNull { coreById[it]?.maxMhz ?: coreById[it]?.mhz?.value }.maxOrNull() ?: 0.0
            Triple(idx, ids, maxPeak)
        }.sortedBy { it.third }

        val labelByGroupIndex = HashMap<Int, String>()
        when (sortedByPeak.size) {
            1 -> labelByGroupIndex[sortedByPeak[0].first] = "全核集群"
            2 -> {
                labelByGroupIndex[sortedByPeak[0].first] = "效能核"
                labelByGroupIndex[sortedByPeak[1].first] = "性能核"
            }
            else -> {
                labelByGroupIndex[sortedByPeak.first().first] = "效能核"
                labelByGroupIndex[sortedByPeak.last().first] = "超大核"
                for (i in 1 until sortedByPeak.lastIndex) {
                    labelByGroupIndex[sortedByPeak[i].first] = if (sortedByPeak.size == 3) "性能核" else "性能核 $i"
                }
            }
        }

        return rawGroups.mapIndexed { index, ids ->
            val members = ids.mapNotNull { coreById[it] }
            val freqs = members.mapNotNull { it.mhz.value }
            val loads = members.mapNotNull { it.load.value }
            CpuClusterInfo(
                clusterId = index,
                label = labelByGroupIndex[index] ?: "集群 $index",
                coreIds = ids,
                curMhz = freqs.maxOrNull(),
                minMhz = members.mapNotNull { it.minMhz }.minOrNull(),
                maxMhz = members.mapNotNull { it.maxMhz }.maxOrNull(),
                avgLoad = loads.takeIf { it.isNotEmpty() }?.average(),
                governor = members.firstNotNullOfOrNull { it.governor?.takeIf(String::isNotBlank) },
            )
        }
    }

    /** 从 `dumpsys window` / `dumpsys activity` 输出提取当前前台应用包名。 */
    fun parseForegroundPackage(text: String): String? {
        for (regex in foregroundRegexes) {
            val candidate = regex.find(text)?.groupValues?.get(1) ?: continue
            if (candidate.matches(MonitorConfig.PACKAGE_REGEX) && candidate != "android") {
                return candidate
            }
        }
        return null
    }

    fun aggregate(values: List<Double?>): MetricAggregate? {
        val valid = values.filterNotNull().filter { it.isFinite() }
        if (valid.isEmpty()) return null
        return MetricAggregate(
            min = valid.min(),
            avg = valid.average(),
            max = valid.max(),
            count = valid.size,
        )
    }

    fun shellQuote(value: String): String {
        require(value.none { it == '\u0000' || it == '\n' || it == '\r' })
        return "'" + value.replace("'", "'\\''") + "'"
    }
}

/** 每个配置/图层独立持有；重复环形缓冲不重复累计，时间回退重建基线。 */
class PresentedFrameTracker {
    private var last: Long? = null
    var overwritten: Boolean = false
        private set

    fun accept(frames: List<Long>): List<Double> {
        overwritten = false
        if (frames.isEmpty()) return emptyList()
        val previous = last
        if (previous == null || frames.last() < previous) {
            last = frames.last()
            return emptyList()
        }
        // AOSP 缓冲最多提供 127 个已完成记录。上次末帧已被覆盖时，不把丢失区间误算为长卡顿。
        if (frames.size >= 127 && previous < frames.first()) {
            overwritten = true
            last = frames.last()
            return emptyList()
        }
        val fresh = frames.filter { it > previous }
        var cursor: Long = previous
        val durations = fresh.map { ((it - cursor) / 1_000_000.0).also { _ -> cursor = it } }
        last = fresh.lastOrNull() ?: previous
        return durations
    }
}

/** GfxInfo framestats 增量去重追踪器，仅提取上次之后新完成的帧。 */
class GfxInfoFrameTracker {
    private var lastCompletedNs: Long? = null

    fun accept(samples: List<Pair<Long, Double>>): List<Double> {
        if (samples.isEmpty()) return emptyList()
        val previous = lastCompletedNs
        if (previous == null || samples.last().first < previous) {
            lastCompletedNs = samples.last().first
            return emptyList()
        }
        val fresh = samples.filter { it.first > previous }
        if (fresh.isEmpty()) return emptyList()
        lastCompletedNs = fresh.last().first
        return fresh.map { it.second }
    }
}
