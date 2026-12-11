package com.kiyori.runtime.performance.monitor

import android.content.Context
import android.os.Build
import com.kiyori.platform.util.AppLogger
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 主进程唯一性能监控采样与状态所有者：
 * - 工作台界面租用预览（attach/detach）；
 * - 前台服务持有后台记录与独立悬浮监控窗租约；
 * - 界面与悬浮窗只消费同一不可变 StateFlow，不创建第二次探测。
 */
class PerformanceMonitor private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controls = Mutex()
    private val storageRoot = File(context.noBackupFilesDir, "performance-monitor")
    private val prefsFile = File(storageRoot, "prefs.json")

    private val initialProfile: DeviceHardwareProfile = runCatching {
        PerformanceProbe.readDeviceProfile(context)
    }.getOrElse {
        DeviceHardwareProfile(
            brand = Build.BRAND.orEmpty(),
            model = Build.MODEL.orEmpty(),
            socName = Build.HARDWARE.orEmpty(),
            hardware = Build.HARDWARE.orEmpty(),
            abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            kernelVersion = "Linux",
            totalRamMiB = 0.0,
            coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            refreshRateHz = 60f,
            resolution = "",
        )
    }

    private val initialPrefs = loadPrefs()

    private val mutableState = MutableStateFlow(
        MonitorState(
            config = MonitorConfig(intervalMs = initialPrefs.first),
            overlayConfig = initialPrefs.second,
            deviceProfile = initialProfile,
        ),
    )
    val state = mutableState.asStateFlow()
    val records = PerformanceRecords(File(storageRoot, "records"))

    private var previews = 0
    private var sampler: Job? = null
    private var writer: PerformanceRecords.Writer? = null

    fun attach() = control {
        previews++
        reconcile()
    }

    fun detach() = control {
        previews = (previews - 1).coerceAtLeast(0)
        reconcile()
    }

    fun configure(config: MonitorConfig) = control {
        check(!state.value.recording) { "请先结束当前记录再更换监测配置" }
        stopSampler()
        savePrefs(config.intervalMs, state.value.overlayConfig)
        mutableState.value = state.value.copy(
            config = config,
            history = emptyList(),
            sample = null,
            sessionStats = LiveSessionStats(),
            error = null,
            paused = false,
            activePackage = config.packageName,
        )
        reconcile()
    }

    fun updateOverlayConfig(overlayConfig: OverlayConfig) = control {
        savePrefs(state.value.config.intervalMs, overlayConfig)
        mutableState.value = state.value.copy(overlayConfig = overlayConfig)
    }

    fun toggleOverlayLock() = control {
        val next = state.value.overlayConfig.copy(locked = !state.value.overlayConfig.locked)
        savePrefs(state.value.config.intervalMs, next)
        mutableState.value = state.value.copy(overlayConfig = next)
    }

    fun pauseOrResume() = control {
        mutableState.value = state.value.copy(paused = !state.value.paused, error = null)
        reconcile()
    }

    fun clearHistory() = control {
        mutableState.value = state.value.copy(
            history = emptyList(),
            sessionStats = LiveSessionStats(),
        )
    }

    fun retry() = control {
        mutableState.value = state.value.copy(paused = false, error = null)
        reconcile()
    }

    fun dismissError() {
        scope.launch {
            mutableState.value = state.value.copy(error = null)
        }
    }

    /** 悬浮窗可独立于记录开启（与 Scene 保持一致），并由前台服务托管生命周期。 */
    fun setOverlay(visible: Boolean) = control {
        mutableState.value = state.value.copy(overlay = visible)
        reconcile()
    }

    fun reportError(message: String) {
        scope.launch {
            mutableState.value = state.value.copy(error = message)
        }
    }

    fun endRecordingFromService() = scope.launch { finishRecording() }

    fun stopAllServiceLeases() = scope.launch {
        controls.withLock {
            stopSampler()
            closeWriter()
            mutableState.value = state.value.copy(
                recording = false,
                overlay = false,
                recordId = null,
                recordStartedMs = null,
            )
            reconcile()
        }
    }

    suspend fun beginRecording() = controls.withLock {
        if (state.value.recording) return@withLock
        stopSampler()
        val deviceModel = "${initialProfile.brand} ${initialProfile.model}".trim()
        writer = withContext(Dispatchers.IO) { records.create(state.value.config, deviceModel = deviceModel) }
        mutableState.value = state.value.copy(
            recording = true,
            recordSamples = 0,
            recordStartedMs = System.currentTimeMillis(),
            recordId = writer!!.id,
            paused = false,
            error = null,
            history = emptyList(),
            sample = null,
            sessionStats = LiveSessionStats(),
        )
        reconcile()
    }

    suspend fun finishRecording() = controls.withLock {
        val wasRecording = state.value.recording
        stopSampler()
        closeWriter()
        if (wasRecording) {
            mutableState.value = state.value.copy(
                recording = false,
                recordId = null,
                recordStartedMs = null,
            )
        }
        reconcile()
    }

    private fun control(action: suspend () -> Unit) = scope.launch {
        controls.withLock {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("PerformanceMonitor", "监控状态操作失败", error)
                reportError(error.message ?: "监控操作失败")
            }
        }
    }

    private suspend fun stopSampler() {
        sampler?.cancelAndJoin()
        sampler = null
        mutableState.value = state.value.copy(running = false)
    }

    private suspend fun closeWriter() {
        val closing = writer
        writer = null
        if (closing != null) {
            try {
                withContext(Dispatchers.IO + NonCancellable) { closing.finish() }
            } catch (error: Exception) {
                AppLogger.e("PerformanceMonitor", "记录封口失败，保留中断文件", error)
                reportError("记录封口失败；原始中断文件已保留")
            }
        }
    }

    private suspend fun reconcile() {
        val wanted = (previews > 0 || state.value.recording || state.value.overlay) && !state.value.paused
        if (!wanted) {
            stopSampler()
            return
        }
        if (sampler?.isActive == true) return
        val config = state.value.config
        val probe = PerformanceProbe(context, config)
        mutableState.value = state.value.copy(running = true)
        sampler = scope.launch {
            try {
                while (isActive) {
                    val sample = probe.sample()
                    ensureActive()
                    writer?.let { recording ->
                        withContext(Dispatchers.IO) { recording.append(sample) }
                    }
                    val current = state.value
                    val count = current.recordSamples + if (current.recording) 1 else 0
                    val nextHistory = (current.history + sample).takeLast(HISTORY_WINDOW)
                    val nextStats = computeLiveStats(nextHistory)
                    val activePkg = sample.foregroundPackage?.takeIf { config.autoDetectForeground }
                        ?: config.packageName

                    mutableState.value = current.copy(
                        sample = sample,
                        history = nextHistory,
                        sessionStats = nextStats,
                        recordSamples = count,
                        activePackage = activePkg,
                    )
                    if (current.recording && count >= PerformanceRecords.MAX_SAMPLES) {
                        closeWriter()
                        mutableState.value = state.value.copy(
                            recording = false,
                            recordId = null,
                            recordStartedMs = null,
                            paused = true,
                            running = false,
                            error = "已达到 ${PerformanceRecords.MAX_SAMPLES} 个样本上限，记录已自动封口保存",
                        )
                        break
                    }
                    delay((config.intervalMs - sample.samplingMs).coerceAtLeast(100))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("PerformanceMonitor", "采样停止，等待显式重试", error)
                closeWriter()
                mutableState.value = state.value.copy(
                    running = false,
                    recording = false,
                    recordId = null,
                    recordStartedMs = null,
                    paused = true,
                    error = error.message ?: "采样失败；请检查权限后重试",
                )
            }
        }
    }

    private fun computeLiveStats(history: List<MonitorSample>): LiveSessionStats {
        if (history.isEmpty()) return LiveSessionStats()
        val allFrames = history.flatMap { it.frameTimesMs }.filter { it > 0.0 && it.isFinite() }
        val janks = allFrames.count { it > 16.67 }
        return LiveSessionStats(
            sampleCount = history.size,
            cpu = SceneMetricParser.aggregate(history.map { it.readings["cpu"]?.value }),
            gpu = SceneMetricParser.aggregate(history.map { it.readings["gpu"]?.value }),
            fps = SceneMetricParser.aggregate(history.map { it.readings["fps"]?.value }),
            temperature = SceneMetricParser.aggregate(history.map { it.readings["temperature"]?.value }),
            power = SceneMetricParser.aggregate(history.map { it.readings["power"]?.value }),
            memoryUsedMiB = SceneMetricParser.aggregate(history.map { it.readings["memory"]?.value }),
            totalFrames = allFrames.size,
            totalJanks = janks,
        )
    }

    private fun loadPrefs(): Pair<Long, OverlayConfig> =
        runCatching {
            if (!prefsFile.isFile) return 1_000L to OverlayConfig()
            val json = JSONObject(prefsFile.readText(Charsets.UTF_8))
            val interval = json.optLong("interval_ms", 1_000L)
                .takeIf { it in MonitorConfig.SUPPORTED_INTERVALS } ?: 1_000L
            val style = runCatching {
                OverlayStyle.valueOf(json.optString("overlay_style", OverlayStyle.COMPACT_CARD.name))
            }.getOrDefault(OverlayStyle.COMPACT_CARD)
            val opacity = json.optDouble("overlay_opacity", 0.88).toFloat().coerceIn(0.45f, 1.0f)
            val overlayConfig = OverlayConfig(
                style = style,
                opacity = opacity,
                locked = false, // 重启后默认不锁死触摸，避免用户找不到入口
                snapToEdge = json.optBoolean("overlay_snap", true),
                showFps = json.optBoolean("show_fps", true),
                showCpu = json.optBoolean("show_cpu", true),
                showGpu = json.optBoolean("show_gpu", true),
                showMemory = json.optBoolean("show_memory", true),
                showTempPower = json.optBoolean("show_temp_power", true),
            )
            interval to overlayConfig
        }.getOrDefault(1_000L to OverlayConfig())

    private fun savePrefs(intervalMs: Long, overlayConfig: OverlayConfig) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!storageRoot.isDirectory) storageRoot.mkdirs()
                val json = JSONObject()
                    .put("interval_ms", intervalMs)
                    .put("overlay_style", overlayConfig.style.name)
                    .put("overlay_opacity", overlayConfig.opacity.toDouble())
                    .put("overlay_snap", overlayConfig.snapToEdge)
                    .put("show_fps", overlayConfig.showFps)
                    .put("show_cpu", overlayConfig.showCpu)
                    .put("show_gpu", overlayConfig.showGpu)
                    .put("show_memory", overlayConfig.showMemory)
                    .put("show_temp_power", overlayConfig.showTempPower)
                val tmp = File(storageRoot, "prefs.json.tmp")
                tmp.writeText(json.toString(), Charsets.UTF_8)
                tmp.renameTo(prefsFile)
            }.onFailure { error ->
                AppLogger.w("PerformanceMonitor", "保存监控偏好失败: ${error.message}")
            }
        }
    }

    companion object {
        const val HISTORY_WINDOW = 180

        @Volatile
        private var instance: PerformanceMonitor? = null

        fun get(context: Context): PerformanceMonitor =
            instance ?: synchronized(this) {
                instance ?: PerformanceMonitor(context.applicationContext).also { instance = it }
            }
    }
}
