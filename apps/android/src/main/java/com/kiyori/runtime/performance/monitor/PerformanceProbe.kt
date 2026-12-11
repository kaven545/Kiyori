package com.kiyori.runtime.performance.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ProbeText(val source: String, val text: String)

private data class CoreStaticMeta(
    val minMhz: Double? = null,
    val maxMhz: Double? = null,
    val governor: String? = null,
)

/**
 * Scene 的只读节点发现移植与现代化扩展，不执行其调频/温控写入脚本。
 * - 单次批处理采集降低开销，静态拓扑（核心集群、最大频率、热区清单）仅初始化探测一次。
 * - 支持多厂商 GPU（Adreno / Mali / Dimensity GED / Exynos）、热区传感器、/proc/meminfo、
 *   网络速率、前台应用识别以及 SurfaceFlinger --latency / GfxInfo framestats 双帧率引擎。
 * - 特权调用只经宿主 AndroidShellExecutor，不创建独立 su、Shizuku 或 Ubuntu 通道。
 */
class PerformanceProbe(private val context: Context, private val config: MonitorConfig) {
    private var previousCpu = emptyMap<String, CpuTicks>()
    private var previousProcesses = emptyList<ProcessTicks>()
    private var previousTrackedPackage: String? = null
    private var previousNetElapsedMs: Long? = null
    private var previousRxBytes: Long = -1L
    private var previousTxBytes: Long = -1L

    private val sfFrames = PresentedFrameTracker()
    private var gfxFrames = GfxInfoFrameTracker()

    private val coreCount = Runtime.getRuntime().availableProcessors().coerceIn(1, 256)
    private val selectedPaths = mutableMapOf<String, String>()

    // 静态拓扑缓存（每个 probe 生命周期初始化一次，显著降低每秒 shell I/O）
    private var topologyLoaded = false
    private val coreMeta = mutableMapOf<Int, CoreStaticMeta>()
    private var relatedCpuGroups: List<List<Int>> = emptyList()
    private var gpuMaxMhzCached: Double? = null
    private var thermalZoneIds: List<Pair<Int, String>> = emptyList()

    private val paths = buildMap {
        put("cpu", listOf("/proc/stat"))
        put("meminfo", listOf("/proc/meminfo"))
        repeat(coreCount) { id ->
            put("core$id", listOf(
                "/sys/devices/system/cpu/cpu$id/cpufreq/scaling_cur_freq",
                "/sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_cur_freq",
            ))
            put("online$id", listOf("/sys/devices/system/cpu/cpu$id/online"))
        }
        put("gpu_mhz", listOf(
            "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
            "/sys/class/kgsl/kgsl-3d0/clock_mhz",
            "/sys/kernel/gpu/gpu_clock",
            "/sys/class/devfreq/gpufreq/cur_freq",
            "/sys/kernel/ged/hal/current_freqency",
            "/sys/kernel/debug/ged/hal/current_freqency",
            "/proc/gpufreqv2/gpufreq_status",
        ))
        put("gpu", listOf(
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
            "/sys/class/kgsl/kgsl-3d0/gpuload",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/class/devfreq/gpufreq/mali_ondemand/utilisation",
            "/sys/class/misc/mali0/device/utilization",
            "/sys/kernel/ged/hal/gpu_utilization",
            "/sys/kernel/debug/ged/hal/gpu_utilization",
            "/sys/module/ged/parameters/gpu_loading",
            "/proc/gpufreqv2/gpufreq_status",
        ))
        put("gpu_mem", listOf(
            "/sys/devices/virtual/kgsl/kgsl/page_alloc",
            "/sys/class/kgsl/kgsl-3d0/gpu_model",
        ))
    }

    suspend fun sample(): MonitorSample = withContext(Dispatchers.IO) {
        monitorReadTimeout {
            val began = SystemClock.elapsedRealtime()
            val texts = if (config.access == MonitorAccess.PRIVILEGED) privilegedTexts() else basicTexts()

            // 解析静态拓扑（首次采样返回）
            if (!topologyLoaded) {
                parseStaticTopology(texts)
                topologyLoaded = true
            }

            val cpu = SceneMetricParser.cpuTicks(texts["cpu"]?.text.orEmpty())
            val cpuSource = texts["cpu"]?.source ?: "/proc/stat"
            val readings = linkedMapOf<String, MonitorReading>()

            fun reading(
                value: Double?,
                source: String,
                reason: String = "设备未公开此指标，或当前权限不可读",
            ): MonitorReading =
                MonitorReading(value?.takeIf { it.isFinite() }, source, if (value == null || !value.isFinite()) reason else null)

            // 1. 整机 CPU 负载
            readings["cpu"] = reading(
                SceneMetricParser.cpuLoad(previousCpu["cpu"], cpu["cpu"]),
                cpuSource,
                if (cpu.isEmpty()) "当前权限无法读取 /proc/stat 整机 CPU 计数" else "等待下一次有效差分采样",
            )

            // 2. GPU 负载 & 频率（多厂商归一化）
            val gpuLoadRaw = texts["gpu"]
            val gpuLoadVal = gpuLoadRaw?.let { SceneMetricParser.parseGpuLoadPercent(it.text, it.source) }
            readings["gpu"] = reading(
                gpuLoadVal,
                gpuLoadRaw?.source ?: "GPU sysfs（Adreno / Mali / GED）",
                if (config.access == MonitorAccess.BASIC) "普通权限不可读 GPU 负载，可切换 Shizuku/Root" else "设备未公开兼容的 GPU 负载节点",
            )

            val gpuFreqRaw = texts["gpu_mhz"]
            val gpuFreqVal = gpuFreqRaw?.let { SceneMetricParser.parseGpuFreqMhz(it.text, it.source) }
            readings["gpu_mhz"] = reading(
                gpuFreqVal,
                gpuFreqRaw?.source ?: "GPU devfreq（Adreno / Mali / GED）",
                if (config.access == MonitorAccess.BASIC) "普通权限不可读 GPU 频率，可切换 Shizuku/Root" else "设备未公开兼容的 GPU 频率节点",
            )

            val gpuMemMiB = texts["gpu_mem"]?.takeIf { it.source.endsWith("page_alloc") }?.text?.trim()
                ?.toLongOrNull()?.takeIf { it >= 0L }?.div(1_048_576.0)

            // 3. 内存快照（优先 /proc/meminfo，补充 ActivityManager）
            val amMemory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(amMemory)
            val parsedMem = texts["meminfo"]?.text?.let(SceneMetricParser::parseMemInfo)
            val memorySnapshot = parsedMem ?: MemorySnapshot(
                totalMiB = amMemory.totalMem / 1_048_576.0,
                usedMiB = (amMemory.totalMem - amMemory.availMem) / 1_048_576.0,
                availableMiB = amMemory.availMem / 1_048_576.0,
                source = "ActivityManager",
            )
            readings["memory"] = reading(memorySnapshot.usedMiB, "${memorySnapshot.source} · 设备已用内存")
            readings["memory_total"] = reading(memorySnapshot.totalMiB, "${memorySnapshot.source} · 设备总内存")

            // 4. 电池与功耗遥测
            val batterySnapshot = readBatterySnapshot()
            readings["temperature"] = reading(
                batterySnapshot.temperatureC,
                "BatteryManager · 电池温度（非 CPU 温度）",
            )
            readings["current"] = reading(
                batterySnapshot.currentMa,
                "BatteryManager · 瞬时电池电流（正充电、负放电）",
            )
            readings["power"] = reading(
                batterySnapshot.powerW,
                "电池电压 × 瞬时电流 · 电池端功率（非墙上整机功耗）",
            )

            // 5. 热区温度（SoC / CPU / GPU / Skin）
            val thermals = texts["thermals"]?.text?.let(SceneMetricParser::parseThermalZones).orEmpty()
            val socOrCpuTemp = thermals.firstOrNull { it.category == ThermalCategory.CPU || it.category == ThermalCategory.SOC }
            if (socOrCpuTemp != null) {
                readings["soc_temp"] = reading(socOrCpuTemp.celsius, "thermal_zone${socOrCpuTemp.zoneId} (${socOrCpuTemp.rawType})")
            }

            // 6. 全机网络实时速率
            val networkSnapshot = readNetworkSnapshot(began)

            // 7. 前台应用 & 目标进程指标
            val detectedForeground = texts["foreground"]?.text?.let(SceneMetricParser::parseForegroundPackage)
            val effectivePackage = if (config.autoDetectForeground) detectedForeground ?: config.packageName else config.packageName

            if (effectivePackage != previousTrackedPackage) {
                previousProcesses = emptyList()
                gfxFrames = GfxInfoFrameTracker()
                previousTrackedPackage = effectivePackage
            }

            val processes = texts.filterKeys { it.startsWith("stat_") }.values
                .mapNotNull { SceneMetricParser.processTicks(it.text.trim()) }
            var processThreads: Int? = null
            var processPid: Long? = null
            if (effectivePackage != null) {
                val delta = (cpu["cpu"]?.total ?: 0L) - (previousCpu["cpu"]?.total ?: 0L)
                readings["app_cpu"] = reading(
                    SceneMetricParser.processCpu(previousProcesses, processes, delta, cpu.keys.count { it != "cpu" }),
                    "/proc/<pid>/stat · 目标主进程（100% = 一个逻辑核）",
                    if (processes.isEmpty()) "目标主进程未运行，或当前权限不可读" else "等待进程身份一致的下一次差分采样",
                )
                val statusEntries = texts.filterKeys { it.startsWith("rss_") }.values
                val rssList = statusEntries.mapNotNull { SceneMetricParser.processVmRssKib(it.text) }
                readings["app_rss"] = reading(
                    rssList.takeIf { processes.isNotEmpty() && it.size == processes.size }?.sum()?.div(1024.0),
                    "/proc/<pid>/status · 目标主进程 VmRSS（含共享页，非 PSS）",
                    "目标主进程未运行，或 RSS 不可读",
                )
                processThreads = statusEntries.firstNotNullOfOrNull { SceneMetricParser.processThreads(it.text) }
                processPid = processes.firstOrNull()?.pid
            }

            // 8. 帧率与帧时间双引擎（SurfaceFlinger --latency 或 GfxInfo framestats）
            var frameTimes = emptyList<Double>()
            val targetLayer = config.layer
            val useSurfaceFlinger = targetLayer != null &&
                (config.frameSource == FrameCaptureSource.SURFACE_FLINGER_LATENCY || config.frameSource == FrameCaptureSource.AUTO)
            val useGfxInfo = effectivePackage != null &&
                (config.frameSource == FrameCaptureSource.GFXINFO_FRAMESTATS ||
                    (config.frameSource == FrameCaptureSource.AUTO && targetLayer == null))

            if (useSurfaceFlinger) {
                val present = SceneMetricParser.presentedFrames(texts["frames"]?.text.orEmpty())
                frameTimes = sfFrames.accept(present)
                val stats = SceneMetricParser.frameStatistics(frameTimes)
                val reason = when {
                    sfFrames.overwritten -> "图层帧缓冲已覆盖；此窗口缺测，建议缩短间隔至 0.5s/1s"
                    present.isEmpty() -> "图层未返回有效呈现时间；应用可能已退后台或系统不支持 --latency"
                    else -> "暂无新的呈现帧（静止画面）；不推断为零帧率"
                }
                val source = "SurfaceFlinger --latency · $targetLayer"
                readings["fps"] = reading(stats.fps, source, reason)
                readings["frame_p95"] = reading(stats.p95Ms, source, reason)
                readings["frame_low"] = reading(stats.onePercentLow, "$source · 窗口最慢 1% 帧均值倒数", reason)
            } else if (useGfxInfo) {
                val gfxRaw = texts["gfxframes"]?.text.orEmpty()
                val samples = SceneMetricParser.gfxInfoFrameSamples(gfxRaw)
                frameTimes = gfxFrames.accept(samples)
                val stats = SceneMetricParser.frameStatistics(frameTimes)
                val reason = when {
                    gfxRaw.isBlank() -> "无法读取 gfxinfo 帧统计；请确认 Shizuku/Root 权限"
                    samples.isEmpty() -> "未捕获到 HWUI 帧记录（Vulkan/SurfaceView 游戏请改选 SurfaceFlinger 图层）"
                    else -> "画面静止无新提交帧；不推断为零帧率"
                }
                val source = "dumpsys gfxinfo framestats · $effectivePackage"
                readings["fps"] = reading(stats.fps, source, reason)
                readings["frame_p95"] = reading(stats.p95Ms, source, reason)
                readings["frame_low"] = reading(stats.onePercentLow, "$source · 窗口最慢 1% 帧均值倒数", reason)
            }

            // 9. CPU 各核频率、在线状态与集群分组
            val allCoreIds = (cpu.keys.filter { it != "cpu" }.mapNotNull { it.removePrefix("cpu").toIntOrNull() } +
                (0 until coreCount)).distinct().sorted()

            val coreToClusterId = mutableMapOf<Int, Int>()
            relatedCpuGroups.forEachIndexed { clusterIdx, group ->
                group.forEach { coreId -> coreToClusterId[coreId] = clusterIdx }
            }

            val cores = allCoreIds.map { id ->
                val frequency = texts["core$id"]
                val onlineRaw = texts["online$id"]?.text?.trim()
                val online = when (onlineRaw) {
                    "1" -> true
                    "0" -> false
                    else -> if (frequency?.text?.trim()?.toDoubleOrNull() != null) true else null
                }
                val meta = coreMeta[id]
                val curMhz = if (online == false) null else frequency?.text?.trim()?.toDoubleOrNull()?.div(1000.0)
                MonitorCore(
                    id = id,
                    mhz = reading(
                        curMhz,
                        frequency?.source ?: "cpu$id/cpufreq",
                        if (online == false) "核心已离线休眠" else "核心频率不可读",
                    ),
                    load = reading(
                        if (online == false) null else SceneMetricParser.cpuLoad(previousCpu["cpu$id"], cpu["cpu$id"]),
                        "$cpuSource · cpu$id",
                        if (online == false) "核心已离线" else "等待有效差分或核心不可读",
                    ),
                    online = online,
                    minMhz = meta?.minMhz,
                    maxMhz = meta?.maxMhz,
                    governor = meta?.governor,
                    clusterId = coreToClusterId[id] ?: 0,
                )
            }

            val clusters = SceneMetricParser.buildCpuClusters(cores, relatedCpuGroups)
            val clusterByCore = mutableMapOf<Int, Int>()
            clusters.forEach { cluster -> cluster.coreIds.forEach { clusterByCore[it] = cluster.clusterId } }
            val clusteredCores = cores.map { it.copy(clusterId = clusterByCore[it.id] ?: it.clusterId) }

            previousCpu = cpu
            previousProcesses = processes

            MonitorSample(
                wallTimeMs = System.currentTimeMillis(),
                elapsedMs = SystemClock.elapsedRealtime(),
                readings = readings,
                cores = clusteredCores,
                frameTimesMs = frameTimes,
                samplingMs = SystemClock.elapsedRealtime() - began,
                clusters = clusters,
                thermals = thermals,
                memory = memorySnapshot,
                battery = batterySnapshot,
                network = networkSnapshot,
                foregroundPackage = detectedForeground,
                processThreads = processThreads,
                processPid = processPid,
                gpuMemoryMiB = gpuMemMiB,
                gpuMaxMhz = gpuMaxMhzCached,
            )
        }
    }

    private fun readBatterySnapshot(): BatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)?.takeIf { it >= 0 }
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        val pct = level?.let { (it * 100 / scale).coerceIn(0, 100) }
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val statusCode = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val pluggedCode = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty()

        val statusLabel = when (statusCode) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "充电中"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "放电中"
            BatteryManager.BATTERY_STATUS_FULL -> "已充满"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "未充电"
            else -> "未知"
        }
        val healthLabel = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "良好"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "过热"
            BatteryManager.BATTERY_HEALTH_DEAD -> "损耗严重"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "过压"
            BatteryManager.BATTERY_HEALTH_COLD -> "低温"
            else -> "正常"
        }
        val pluggedLabel = when (pluggedCode) {
            BatteryManager.BATTERY_PLUGGED_AC -> "交流快充"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB 供电"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "无线充电"
            else -> "电池供电"
        }

        val manager = context.getSystemService(BatteryManager::class.java)
        val rawCurrent = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            .takeIf { it != Long.MIN_VALUE && it != Int.MIN_VALUE.toLong() }
        val chargeCounterUah = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            .takeIf { it > 0L && it != Long.MIN_VALUE }

        // Android 规范定义 BATTERY_PROPERTY_CURRENT_NOW 为微安（µA），正充电、负放电。
        val currentMa = rawCurrent?.div(1000.0)
        val powerW = if (voltageMv != null && rawCurrent != null) {
            voltageMv * rawCurrent / 1_000_000_000.0
        } else {
            null
        }

        return BatterySnapshot(
            levelPercent = pct,
            status = statusLabel,
            health = healthLabel,
            technology = technology,
            plugged = pluggedLabel,
            isCharging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING || pluggedCode != 0,
            voltageMv = voltageMv,
            temperatureC = tempTenths?.div(10.0),
            currentMa = currentMa,
            powerW = powerW,
            chargeCounterMah = chargeCounterUah?.div(1000.0),
        )
    }

    private fun readNetworkSnapshot(nowElapsedMs: Long): NetworkSnapshot {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) {
            return NetworkSnapshot()
        }
        val prevElapsed = previousNetElapsedMs
        var rxRate: Double? = null
        var txRate: Double? = null
        if (prevElapsed != null && nowElapsedMs > prevElapsed && previousRxBytes >= 0 && previousTxBytes >= 0) {
            val dtSec = (nowElapsedMs - prevElapsed) / 1000.0
            if (dtSec > 0.05 && rx >= previousRxBytes && tx >= previousTxBytes) {
                rxRate = (rx - previousRxBytes) / dtSec
                txRate = (tx - previousTxBytes) / dtSec
            }
        }
        previousNetElapsedMs = nowElapsedMs
        previousRxBytes = rx
        previousTxBytes = tx
        return NetworkSnapshot(rxRate, txRate, rx, tx)
    }

    private fun parseStaticTopology(texts: Map<String, ProbeText>) {
        // CPU 各核静态上下限与调速器
        val groups = mutableListOf<List<Int>>()
        repeat(coreCount) { id ->
            val minMhz = texts["min$id"]?.text?.trim()?.toDoubleOrNull()?.div(1000.0)
            val maxMhz = texts["max$id"]?.text?.trim()?.toDoubleOrNull()?.div(1000.0)
            val gov = texts["gov$id"]?.text?.trim()?.takeIf { it.isNotEmpty() }
            if (minMhz != null || maxMhz != null || gov != null) {
                coreMeta[id] = CoreStaticMeta(minMhz, maxMhz, gov)
            }
            val rel = texts["rel$id"]?.text?.trim().orEmpty()
            if (rel.isNotEmpty()) {
                val parsed = rel.split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.sorted()
                if (parsed.isNotEmpty() && parsed !in groups) groups += parsed
            }
        }
        relatedCpuGroups = groups

        // GPU 最大频率
        texts["gpu_max"]?.let { raw ->
            gpuMaxMhzCached = SceneMetricParser.parseGpuFreqMhz(raw.text, raw.source)
        }

        // 发现的热区传感器 ID 列表（供后续高频采样复用）
        val thermalsRaw = texts["thermals"]?.text.orEmpty()
        if (thermalsRaw.isNotBlank()) {
            val parsed = SceneMetricParser.parseThermalZones(thermalsRaw)
            thermalZoneIds = parsed.take(10).map { it.zoneId to it.rawType }
        }
    }

    private fun basicTexts(): Map<String, ProbeText> {
        val output = linkedMapOf<String, ProbeText>()
        paths.forEach { (key, candidates) ->
            val path = selectedPaths[key] ?: candidates.firstOrNull { File(it).canRead() }?.also { selectedPaths[key] = it }
            if (path != null) {
                readFileBounded(path)?.let { output[key] = ProbeText(path, it) }
            }
        }
        if (!topologyLoaded) {
            repeat(coreCount) { id ->
                readFileBounded("/sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_min_freq")
                    ?.let { output["min$id"] = ProbeText("cpu$id/min", it) }
                val maxText = readFileBounded("/sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_max_freq")
                    ?: readFileBounded("/sys/devices/system/cpu/cpu$id/cpufreq/scaling_max_freq")
                maxText?.let { output["max$id"] = ProbeText("cpu$id/max", it) }
                readFileBounded("/sys/devices/system/cpu/cpu$id/cpufreq/scaling_governor")
                    ?.let { output["gov$id"] = ProbeText("cpu$id/gov", it) }
                readFileBounded("/sys/devices/system/cpu/cpu$id/cpufreq/related_cpus")
                    ?.let { output["rel$id"] = ProbeText("cpu$id/rel", it) }
            }
            // 读取可读热区
            val thermalBuilder = StringBuilder()
            for (z in 0..48) {
                val typeText = readFileBounded("/sys/class/thermal/thermal_zone$z/type")?.trim() ?: continue
                val tempText = readFileBounded("/sys/class/thermal/thermal_zone$z/temp")?.trim() ?: continue
                thermalBuilder.append(z).append('|').append(typeText).append('|').append(tempText).append('\n')
            }
            if (thermalBuilder.isNotEmpty()) {
                output["thermals"] = ProbeText("/sys/class/thermal", thermalBuilder.toString())
            }
        } else if (thermalZoneIds.isNotEmpty()) {
            val thermalBuilder = StringBuilder()
            for ((z, type) in thermalZoneIds) {
                val tempText = readFileBounded("/sys/class/thermal/thermal_zone$z/temp")?.trim() ?: continue
                thermalBuilder.append(z).append('|').append(type).append('|').append(tempText).append('\n')
            }
            if (thermalBuilder.isNotEmpty()) {
                output["thermals"] = ProbeText("/sys/class/thermal", thermalBuilder.toString())
            }
        }
        return output
    }

    private fun readFileBounded(path: String): String? =
        try {
            val f = File(path)
            if (!f.canRead()) null
            else f.bufferedReader().use { it.readTextBounded() }
        } catch (_: java.io.IOException) {
            null
        } catch (_: SecurityException) {
            null
        }

    private fun java.io.Reader.readTextBounded(): String {
        val text = StringBuilder()
        val buffer = CharArray(4096)
        while (true) {
            val count = read(buffer)
            if (count < 0) return text.toString()
            check(text.length + count <= 65_536) { "设备节点输出超限" }
            text.append(buffer, 0, count)
        }
    }

    private suspend fun privilegedTexts(): Map<String, ProbeText> {
        val command = buildString {
            append("emit() { printf '@@%s|%s\\n' \"${'$'}1\" \"${'$'}2\"; cat \"${'$'}2\" 2>/dev/null; printf '\\n'; };\n")
            paths.forEach { (key, candidates) ->
                val fixed = selectedPaths[key]
                if (fixed != null) {
                    append("emit $key ${SceneMetricParser.shellQuote(fixed)};\n")
                } else {
                    append("for p in ${candidates.joinToString(" ") { SceneMetricParser.shellQuote(it) }}; do ")
                    append("if [ -r \"${'$'}p\" ]; then emit $key \"${'$'}p\"; break; fi; done;\n")
                }
            }

            // 首次采样收集静态 CPU 集群拓扑、GPU 最大频率与热区目录
            if (!topologyLoaded) {
                repeat(coreCount) { id ->
                    append("if [ -r /sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_max_freq ]; then emit max$id /sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_max_freq; ")
                    append("elif [ -r /sys/devices/system/cpu/cpu$id/cpufreq/scaling_max_freq ]; then emit max$id /sys/devices/system/cpu/cpu$id/cpufreq/scaling_max_freq; fi;\n")
                    append("if [ -r /sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_min_freq ]; then emit min$id /sys/devices/system/cpu/cpu$id/cpufreq/cpuinfo_min_freq; fi;\n")
                    append("if [ -r /sys/devices/system/cpu/cpu$id/cpufreq/scaling_governor ]; then emit gov$id /sys/devices/system/cpu/cpu$id/cpufreq/scaling_governor; fi;\n")
                    append("if [ -r /sys/devices/system/cpu/cpu$id/cpufreq/related_cpus ]; then emit rel$id /sys/devices/system/cpu/cpu$id/cpufreq/related_cpus; fi;\n")
                }
                append("for p in /sys/class/kgsl/kgsl-3d0/devfreq/max_freq /sys/class/kgsl/kgsl-3d0/max_gpuclk /sys/class/devfreq/gpufreq/max_freq; do ")
                append("if [ -r \"${'$'}p\" ]; then emit gpu_max \"${'$'}p\"; break; fi; done;\n")
                append("printf '@@thermals|/sys/class/thermal\\n'; ")
                append("for z in /sys/class/thermal/thermal_zone*; do ")
                append("if [ -r \"${'$'}z/type\" ] && [ -r \"${'$'}z/temp\" ]; then ")
                append("id=${'$'}{z##*thermal_zone}; t=${'$'}(cat \"${'$'}z/type\" 2>/dev/null); v=${'$'}(cat \"${'$'}z/temp\" 2>/dev/null); ")
                append("printf '%s|%s|%s\\n' \"${'$'}id\" \"${'$'}t\" \"${'$'}v\"; fi; done;\n")
            } else if (thermalZoneIds.isNotEmpty()) {
                append("printf '@@thermals|/sys/class/thermal\\n'; ")
                thermalZoneIds.forEach { (id, rawType) ->
                    val safeType = SceneMetricParser.shellQuote(rawType)
                    append("v=${'$'}(cat /sys/class/thermal/thermal_zone$id/temp 2>/dev/null); ")
                    append("if [ -n \"${'$'}v\" ]; then printf '%s|%s|%s\\n' $id $safeType \"${'$'}v\"; fi;\n")
                }
            }

            // 前台应用自动跟随
            if (config.autoDetectForeground) {
                append("printf '@@foreground|dumpsys_window\\n'; ")
                append("dumpsys -t 2 window displays 2>/dev/null | grep -E 'mCurrentFocus|mFocusedApp' | head -n 4;\n")
            }

            val targetPkg = config.packageName
            if (targetPkg != null) {
                append("for pid in ${'$'}(pidof ${SceneMetricParser.shellQuote(targetPkg)}); do ")
                append("case \"${'$'}pid\" in *[!0-9]*|'') continue;; esac; ")
                append("emit stat_${'$'}pid /proc/${'$'}pid/stat; emit rss_${'$'}pid /proc/${'$'}pid/status; done;\n")
            }

            val targetLayer = config.layer
            val useSurfaceFlinger = targetLayer != null &&
                (config.frameSource == FrameCaptureSource.SURFACE_FLINGER_LATENCY || config.frameSource == FrameCaptureSource.AUTO)
            val useGfxInfo = targetPkg != null &&
                (config.frameSource == FrameCaptureSource.GFXINFO_FRAMESTATS ||
                    (config.frameSource == FrameCaptureSource.AUTO && targetLayer == null))

            if (useSurfaceFlinger) {
                append("printf '@@frames|SurfaceFlinger\\n'; dumpsys -t 2 SurfaceFlinger --latency ${SceneMetricParser.shellQuote(targetLayer)};\n")
            } else if (useGfxInfo) {
                append("printf '@@gfxframes|gfxinfo\\n'; dumpsys -t 2 gfxinfo ${SceneMetricParser.shellQuote(targetPkg)} framestats;\n")
            }

            append("printf '@@end|end\\n'")
        }

        val result = AndroidShellExecutor.executePrivilegedShellCommand(boundedCommand(command))
        check(result.success) { "特权采集失败：请检查 Kiyori 的 Shizuku / Root 授权（exit ${result.exitCode}）" }
        check(result.stdout.length <= 786_432 && result.stdout.contains("@@end|end")) { "采集输出超限或不完整" }

        val output = linkedMapOf<String, ProbeText>()
        var key: String? = null
        var source = ""
        val content = StringBuilder()
        fun commit() {
            key?.let { output[it] = ProbeText(source, content.toString()) }
            content.clear()
        }
        result.stdout.lineSequence().forEach { line ->
            if (line.startsWith("@@")) {
                commit()
                key = line.removePrefix("@@").substringBefore('|')
                source = line.substringAfter('|')
            } else {
                content.appendLine(line)
            }
        }
        commit()
        paths.keys.forEach { name -> output[name]?.let { selectedPaths[name] = it.source } }
        return output
    }

    companion object {
        /** 内部生成的批量脚本允许换行；用户输入已单独验证/引用。内层超时同时约束阻塞式 Root 后端。 */
        private fun boundedCommand(script: String) =
            "/system/bin/timeout -s KILL 6 /system/bin/sh -c '" + script.replace("'", "'\\''") + "'"

        fun readDeviceProfile(context: Context): DeviceHardwareProfile {
            val am = context.getSystemService(ActivityManager::class.java)
            val memInfo = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val dm = context.resources.displayMetrics
            @Suppress("DEPRECATION")
            val refreshHz = runCatching {
                val wm = context.getSystemService(WindowManager::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.display.refreshRate
                } else {
                    wm.defaultDisplay.refreshRate
                }
            }.getOrDefault(60f)

            val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.takeUnless { it.isNullOrBlank() || it == Build.UNKNOWN }
                    ?: Build.HARDWARE
            } else {
                Build.HARDWARE
            }

            return DeviceHardwareProfile(
                brand = Build.BRAND.orEmpty().replaceFirstChar { it.uppercase() },
                model = Build.MODEL.orEmpty(),
                socName = socModel,
                hardware = Build.HARDWARE.orEmpty(),
                abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                androidVersion = Build.VERSION.RELEASE.orEmpty(),
                sdkInt = Build.VERSION.SDK_INT,
                kernelVersion = System.getProperty("os.version").orEmpty().ifBlank { "Linux" },
                totalRamMiB = memInfo.totalMem / 1_048_576.0,
                coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
                refreshRateHz = refreshHz,
                resolution = "${dm.widthPixels} × ${dm.heightPixels}",
            )
        }

        suspend fun layers(packageName: String): List<String> {
            MonitorConfig(access = MonitorAccess.PRIVILEGED, packageName = packageName)
            val result = monitorReadTimeout {
                AndroidShellExecutor.executePrivilegedShellCommand(
                    boundedCommand("dumpsys -t 2 SurfaceFlinger --list"),
                )
            }
            check(result.success) { "无法读取图层，请检查 Shizuku / Root 授权" }
            check(result.stdout.length <= 524_288) { "图层清单超限" }
            return result.stdout.lineSequence()
                .filter { it.contains(packageName) && it.length <= 1024 && it.none(Char::isISOControl) }
                .distinct()
                .sorted()
                .take(200)
                .toList()
        }

        suspend fun detectForegroundPackage(): String? {
            val result = monitorReadTimeout {
                AndroidShellExecutor.executePrivilegedShellCommand(
                    boundedCommand("dumpsys -t 2 window displays 2>/dev/null | grep -E 'mCurrentFocus|mFocusedApp' | head -n 6"),
                )
            }
            check(result.success) { "无法读取前台应用，请检查 Shizuku / Root 授权" }
            return SceneMetricParser.parseForegroundPackage(result.stdout)
        }
    }
}
