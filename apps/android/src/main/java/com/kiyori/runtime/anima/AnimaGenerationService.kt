package com.kiyori.runtime.anima

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.SystemClock
import android.os.Debug
import androidx.annotation.RequiresApi
import androidx.core.content.IntentCompat
import com.kiyori.data.anima.AnimaGenerationRequest
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.data.anima.AnimaFailure
import com.kiyori.data.anima.AnimaModelStore
import com.kiyori.data.anima.AnimaNoise
import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.data.anima.AnimaOutputCopies
import com.kiyori.platform.anima.AnimaGenerationBridge
import com.kiyori.platform.anima.AnimaTokenizerBridge
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.logging.KiyoriLogger
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 与主进程共享应用 UID 的独立进程 :anima；不初始化页面、网络、模型下载或数据库。 */
class AnimaGenerationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelled = AtomicBoolean(false)
    private val nativeLock = Any()
    private var nativeHandle = 0L
    private var requestId: String? = null
    private var client: Messenger? = null
    private var clientDeath: IBinder.DeathRecipient? = null
    private var clientLinked = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentPhase = "准备"
    private var progressDone = 0L
    private var progressTotal = 0L
    private var lastProgress = 0L
    private var runtimeVersion: String? = null
    @Volatile private var localRunner: com.kiyori.runtime.imagegeneration.LocalDreamRunner? = null
    private var previewRevision = 0
    private var lastNotification = 0L
    private val commands = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == 2 && message.data.getString(AnimaWorkerProtocol.ID) == requestId) cancelGeneration()
        true
    })

    override fun onBind(intent: Intent?): IBinder = commands.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AnimaWorkerProtocol.CANCEL) {
            if (intent.getStringExtra(AnimaWorkerProtocol.ID) == requestId) cancelGeneration()
            return START_NOT_STICKY
        }
        if (intent?.action != AnimaWorkerProtocol.START) { stopSelf(startId); return START_NOT_STICKY }
        val incoming = intent.getStringExtra(AnimaWorkerProtocol.ID)
        if (requestId != null) {
            // 主进程重启后，旧 worker 可能仍在同步取消边界之前；明确拒绝新请求。
            if (incoming != requestId) IntentCompat.getParcelableExtra(intent, AnimaWorkerProtocol.CLIENT, Messenger::class.java)?.let { caller ->
                try { caller.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = Bundle().apply {
                    putString(AnimaWorkerProtocol.ID, incoming); putString(AnimaWorkerProtocol.PHASE, "生成进程仍在结束上一任务")
                    putBoolean(AnimaWorkerProtocol.TERMINAL, true); putString(AnimaWorkerProtocol.ERROR, "ANIMA_WORKER_BUSY")
                } }) } catch (_: android.os.RemoteException) { KiyoriLogger.w("AnimaGeneration", "Busy reply client disconnected") }
            }
            return START_NOT_STICKY
        }
        try {
            client = IntentCompat.getParcelableExtra(intent, AnimaWorkerProtocol.CLIENT, Messenger::class.java)
            requestId = incoming
            val local = intent.getStringExtra("local_request")?.let(com.kiyori.data.imagegeneration.LocalImageRequest::parse)
            // Service 也必须独立执行支持边界，不能只依赖页面；旧系统仍可收到明确的拒绝消息。
            if (Build.VERSION.SDK_INT < 35) throw IllegalArgumentException("ANIMA_DEVICE_UNSUPPORTED")
            require(local != null || Build.SOC_MODEL.equals("MT6991", true) || Build.HARDWARE.equals("mt6991", true)) { "ANIMA_DEVICE_UNSUPPORTED" }
            require(local == null || local.format.unsupportedReason() == null) { "ANIMA_DEVICE_UNSUPPORTED" }
            require(incoming != null && incoming.matches(Regex("[a-f0-9-]{36}"))) { "ANIMA_REQUEST_ID_INVALID" }
            require(client != null) { "ANIMA_CLIENT_REQUIRED" }
            val request = if (local == null) AnimaGenerationRequest(
                prompt = intent.getStringExtra("prompt") ?: "", seed = intent.getLongExtra("seed", 0),
                steps = intent.getIntExtra("steps", 0), cpuThreads = intent.getIntExtra("threads", 4),
                modelId = intent.getStringExtra("model_id") ?: "",
                cacheEnabled = intent.getBooleanExtra("cache_enabled", true),
                width = intent.getIntExtra("width", 512), height = intent.getIntExtra("height", 512),
            ).also { it.validateForGeneration() } else null
            val memory = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            require(!memory.lowMemory) { "ANIMA_DEVICE_LOW_MEMORY" }
            require(request?.cacheEnabled != true || memory.availMem >= 3L * 1024 * 1024 * 1024) { "ANIMA_CACHE_MEMORY_REQUIRED" }
            // 发热由系统自身管理；热状态只作遥测，不作为应用拒绝或取消长时生成的条件。
            clientDeath = IBinder.DeathRecipient { cancelGeneration() }
            client!!.binder.linkToDeath(clientDeath!!, 0)
            clientLinked = true
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "图片生成", NotificationManager.IMPORTANCE_LOW))
            startForeground(NOTIFICATION, notification("准备本地模型"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kiyori:Anima").apply {
                setReferenceCounted(false)
                // 原生大画布可超过一小时；有界唤醒锁覆盖媒体处理窗口，终态仍立即释放。
                acquire((if (local?.animaNativeGlobal == true || local?.animaFlexible == true) 6L else 1L) * 60 * 60 * 1000)
            }
            val outputDirectory = intent.getStringExtra(AnimaWorkerProtocol.OUTPUT_DIRECTORY)
            scope.launch { if (local != null) executeLocal(local, outputDirectory) else execute(requireNotNull(request), startId, outputDirectory) }
        } catch (failure: Exception) {
            fail(failure)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @RequiresApi(35)
    private fun execute(request: AnimaGenerationRequest, startId: Int, outputDirectory: String?) {
        val started = SystemClock.elapsedRealtime()
        var phaseStarted = started
        var timedPhase = currentPhase
        var published = false
        fun recordResources() {
            val memory = ActivityManager.MemoryInfo()
            getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            val process = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            val java = Runtime.getRuntime()
            AnimaDiagnostics.recordResources(currentPhase, mapOf(
                "java_heap_bytes" to (java.totalMemory() - java.freeMemory()).coerceAtLeast(0),
                "java_heap_limit_bytes" to java.maxMemory(),
                "native_heap_bytes" to Debug.getNativeHeapAllocatedSize(),
                "process_pss_bytes" to process.totalPss.toLong() * 1024,
                "system_available_bytes" to memory.availMem,
                "thermal_status" to getSystemService(PowerManager::class.java).currentThermalStatus.toLong(),
                "power_save" to if (getSystemService(PowerManager::class.java).isPowerSaveMode) 1L else 0L,
            ), requireNotNull(requestId))
        }
        AnimaDiagnostics.record("start", currentPhase, request.modelId, requestId = requestId)
        AnimaDiagnostics.recordConfiguration(request, requireNotNull(requestId))
        fun enterPhase(name: String) {
            if (name != timedPhase) {
                val now = SystemClock.elapsedRealtime()
                // 只记录固定阶段及单调时钟，不记录提示词、token、下载地址或私有路径。
                // 去噪阶段包含主机边界和图恢复；这不是 NPU kernel 的独立耗时。
                KiyoriLogger.i("AnimaTiming", "phase=$timedPhase elapsed_ms=${now - phaseStarted}")
                AnimaDiagnostics.record("phase", timedPhase, request.modelId, runtimeVersion,
                    progressDone, progressTotal, now - phaseStarted, requestId = requestId)
                timedPhase = name
                phaseStarted = now
                progressDone = 0; progressTotal = 0
            }
            currentPhase = name
        }
        try {
            val store = AnimaModelStore(KiyoriPaths.animaModelsDir(this))
            enterPhase("校验模型")
            report(currentPhase)
            store.acquire(request.modelId, cancelled = { cancelled.get() }, progress = { done, total ->
                report(currentPhase, done, total)
            }).use { lease ->
                checkCancellation()
                require(request.steps in lease.model.manifest.supportedSteps) { "ANIMA_STEPS_ASSET_REQUIRED" }
                enterPhase("检查 NPU 运行时")
                runtimeVersion = AnimaGenerationBridge.runtimeVersion()
                report(currentPhase)
                enterPhase("分词")
                report(currentPhase)
                val directory = lease.model.directory
                val tokens = AnimaTokenizerBridge.encode(
                    File(directory, "tokenizers/qwen.json").readText(Charsets.UTF_8),
                    File(directory, "tokenizers/t5.json").readText(Charsets.UTF_8), request.prompt,
                )
                val harem = lease.model.manifest.catalog.directorySource
                require(!harem || tokens.t5Ids.size <= 256) { "ANIMA_PROMPT_TOKEN_LIMIT" }
                checkCancellation()
                enterPhase("准备采样")
                report(currentPhase)
                recordResources()
                val noise = AnimaNoise.create(request.seed, request.width, request.height)
                val handle = synchronized(nativeLock) {
                    AnimaGenerationBridge.createTask().also { nativeHandle = it; if (cancelled.get()) AnimaGenerationBridge.cancelTask(it) }
                }
                val rgb = try {
                    val observer = object : AnimaGenerationBridge.Observer {
                            override fun onProgress(phase: Int, completed: Int, total: Int) {
                                enterPhase(when (phase) { 1 -> "文本编码"; 2 -> "条件适配"; 3 -> "NPU 去噪"; 4 -> "图像解码"; else -> error("ANIMA_PROGRESS_INVALID") })
                                report(currentPhase, completed.toLong(), total.toLong())
                                if ((phase == 3 && completed > 0 && completed % (if (harem) 4 else 84) == 0) || phase == 4 && completed == 0)
                                    recordResources()
                            }
                            override fun onPerformance(metric: Int, microseconds: Long, calls: Long, bytes: Long) {
                                AnimaDiagnostics.recordPerformance(currentPhase, metric, microseconds, calls, bytes, requireNotNull(requestId))
                            }
                        }
                    (if (harem) AnimaGenerationBridge.generateHarem(handle, directory.absolutePath,
                        tokens.qwenIds.toIntArray(), tokens.t5Ids.toIntArray(), tokens.t5Weights.toFloatArray(), noise,
                        request.width, request.height, request.steps, request.cpuThreads, observer)
                    else AnimaGenerationBridge.generate(handle, directory.absolutePath, tokens.qwenIds.toIntArray(), tokens.t5Ids.toIntArray(),
                        tokens.t5Weights.toFloatArray(), noise, request.steps, request.cpuThreads, request.cacheEnabled, observer))
                        ?: throw CancellationException("ANIMA_OPERATION_CANCELLED")
                } finally {
                    synchronized(nativeLock) { nativeHandle = 0; AnimaGenerationBridge.releaseTask(handle) }
                }
                checkCancellation()
                require(rgb.size == request.width * request.height * 3) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
                enterPhase("保存图像")
                report(currentPhase)
                val pixels = IntArray(request.width * request.height) { index ->
                    (0xff shl 24) or ((rgb[index * 3].toInt() and 255) shl 16) or
                        ((rgb[index * 3 + 1].toInt() and 255) shl 8) or (rgb[index * 3 + 2].toInt() and 255)
                }
                val bitmap = Bitmap.createBitmap(pixels, request.width, request.height, Bitmap.Config.ARGB_8888)
                val png = try { ByteArrayOutputStream().use { output ->
                    require(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "ANIMA_PNG_ENCODING_FAILED" }
                    output.toByteArray()
                } } finally { bitmap.recycle() }
                checkCancellation()
                val saved = AnimaResultStore(KiyoriPaths.animaResultsDir(this)).publish(png, request, SystemClock.elapsedRealtime() - started,
                    requireNotNull(runtimeVersion)) { cancelled.get() }
                published = true
                var outputSaved = false
                var outputError: String? = null
                if (outputDirectory != null) {
                    enterPhase("保存副本")
                    report(currentPhase)
                    try {
                        AnimaOutputCopies.write(this, outputDirectory, saved) { cancelled.get() }
                        outputSaved = true
                    } catch (failure: Exception) {
                        // 原作品已原子发布；副本失败必须单独反馈，不能把成功出图误报为生成失败。
                        outputError = AnimaOutputCopies.failureCode(failure)
                        AnimaDiagnostics.recordFailure("保存副本", outputError, failure)
                    }
                }
                report("完成", terminal = true, result = saved.id, outputSaved = outputSaved, outputError = outputError)
            }
        } catch (failure: Exception) { fail(failure, SystemClock.elapsedRealtime() - phaseStarted, request.modelId) }
        catch (failure: LinkageError) { fail(failure, SystemClock.elapsedRealtime() - phaseStarted, request.modelId) }
        finally {
            val finished = SystemClock.elapsedRealtime()
            // stopSelf 后 onDestroy 会设置取消标记；日志应记录计算结束时的状态，
            // 不能把正常销毁服务误记为用户取消。
            val wasCancelled = cancelled.get()
            unlinkClient()
            if (wakeLock?.isHeld == true) wakeLock?.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            KiyoriLogger.i("AnimaTiming", "phase=$timedPhase elapsed_ms=${finished - phaseStarted}")
            KiyoriLogger.i("AnimaTiming", "worker_elapsed_ms=${finished - started} published=$published cancelled=$wasCancelled")
            AnimaDiagnostics.record("phase", currentPhase, request.modelId, runtimeVersion,
                progressDone, progressTotal, finished - phaseStarted, requestId = requestId)
            AnimaDiagnostics.record(if (published) "complete" else "worker_stopped", currentPhase,
                request.modelId, runtimeVersion, progressDone, progressTotal, finished - started, requestId = requestId)
        }
    }

    @RequiresApi(35)
    private fun executeLocal(request: com.kiyori.data.imagegeneration.LocalImageRequest, outputDirectory: String?) {
        val started = SystemClock.elapsedRealtime()
        var phaseStarted = started
        var lastSample = 0L
        var lastLoggedStep = -1
        fun sampleResources(force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastSample < 5000) return
            lastSample = now
            val memory = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            val process = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            val java = Runtime.getRuntime()
            val power = getSystemService(PowerManager::class.java)
            // 此PSS是worker，不是独立native子进程；系统可用内存用于观察整体压力。
            AnimaDiagnostics.recordResources(currentPhase, mapOf(
                "java_heap_bytes" to java.totalMemory() - java.freeMemory(), "java_heap_limit_bytes" to java.maxMemory(),
                "native_heap_bytes" to Debug.getNativeHeapAllocatedSize(), "process_pss_bytes" to process.totalPss.toLong() * 1024,
                "system_available_bytes" to memory.availMem, "thermal_status" to power.currentThermalStatus.toLong(),
                "power_save" to if (power.isPowerSaveMode) 1L else 0L), requireNotNull(requestId))
        }
        fun enterPhase(name: String) {
            val now = SystemClock.elapsedRealtime()
            AnimaDiagnostics.record("phase", currentPhase, runtime = runtimeVersion, elapsed = now - phaseStarted, requestId = requestId)
            currentPhase = name; phaseStarted = now
            report(name); sampleResources(true)
        }
        var saved: com.kiyori.data.anima.AnimaSavedImage? = null
        var outputSaved = false
        var outputError: String? = null
        var postprocessError: String? = null
        val latestEngine = linkedMapOf<List<Long>, com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic>()
        var localIdentity: org.json.JSONObject? = null
        fun diagnosticSnapshot() {
            latestEngine.values.forEach { AnimaDiagnostics.recordLocalEngine(currentPhase, it, requireNotNull(requestId), snapshot = true) }
            localIdentity?.let { AnimaDiagnostics.recordLocalIdentity(it, requireNotNull(requestId)) }
            AnimaDiagnostics.recordLocalConfiguration(request, requireNotNull(requestId))
            sampleResources(true)
        }
        val preview = File(cacheDir, "local-image-preview/${requireNotNull(requestId)}.jpg")
        fun copyOutput(image: com.kiyori.data.anima.AnimaSavedImage) {
            if (outputDirectory == null) return
            enterPhase("保存副本")
            outputSaved = false; outputError = null
            try { AnimaOutputCopies.write(this, outputDirectory, image) { cancelled.get() }; outputSaved = true }
            catch (failure: Exception) {
                outputError = AnimaOutputCopies.failureCode(failure)
                AnimaDiagnostics.recordFailure("保存副本", outputError!!, failure)
            }
        }
        try {
            val results = AnimaResultStore(KiyoriPaths.animaResultsDir(this))
            runtimeVersion = "3.0.0"
            currentPhase = "启动本地引擎"; report(currentPhase)
            AnimaDiagnostics.record("start", currentPhase, runtime = runtimeVersion, requestId = requestId)
            AnimaDiagnostics.recordLocalConfiguration(request, requireNotNull(requestId))
            sampleResources(true)
            run {
                localIdentity = assets.open("local_image/anima_native/source.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
                if (request.animaFlexible) {
                    val attention = assets.open("local_image/anima_flexible/source.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
                    requireNotNull(localIdentity).put("profile", "kiyori.anima.flexible.v1")
                        .put("attentionClientSha256", attention.getString("client_sha256"))
                }
                else if (!request.animaNativeGlobal) requireNotNull(localIdentity).put("profile", "kiyori.localdream.v1")
                AnimaDiagnostics.recordLocalIdentity(requireNotNull(localIdentity), requireNotNull(requestId))
            }
            val runner = com.kiyori.runtime.imagegeneration.LocalDreamRunner(this, cancelled::get)
            localRunner = runner
            runner.use {
                val png = runner.generate(request, ::enterPhase, { totalMs, firstMs ->
                    listOf("local_engine_total" to totalMs, "local_first_step" to firstMs).forEach { (metric, value) ->
                        if (value != null) AnimaDiagnostics.recordPerformance(currentPhase, AnimaDiagnostics.performanceMetrics.indexOf(metric),
                            value * 1000, 1, 0, requireNotNull(requestId))
                    }
                }, { diagnostic ->
                    checkCancellation()
                    // 计时在每步开始时归零；完成快照必须保留步骤，不能用最后一步冒充整次汇总。
                    latestEngine[listOf(diagnostic.values.getValue("operation"), diagnostic.values.getValue("component"), diagnostic.graph,
                        diagnostic.values.getValue("sampling_step"))] = diagnostic
                    if (latestEngine.size > 512) latestEngine.remove(latestEngine.keys.first())
                    AnimaDiagnostics.recordLocalEngine(currentPhase, diagnostic, requireNotNull(requestId))
                }) { done, total, bytes ->
                    checkCancellation()
                    if (bytes != null) {
                        require(bytes.size <= 3 * 1024 * 1024) { "ANIMA_LOCAL_PREVIEW_INVALID" }
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        require(bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048) { "ANIMA_LOCAL_PREVIEW_INVALID" }
                        preview.parentFile!!.mkdirs()
                        val pending = File(preview.parentFile, "${preview.name}.pending")
                        try { pending.writeBytes(bytes)
                            java.nio.file.Files.move(pending.toPath(), preview.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        } finally { pending.delete() }
                        previewRevision++
                    }
                    report(currentPhase, done.toLong(), total.toLong())
                    if (done != lastLoggedStep) {
                        lastLoggedStep = done
                        AnimaDiagnostics.record("progress", currentPhase, runtime = runtimeVersion, done = done.toLong(), total = total.toLong(),
                            elapsed = SystemClock.elapsedRealtime() - phaseStarted, requestId = requestId)
                    }
                    sampleResources()
                }
                checkCancellation()
                enterPhase("保存图像")
                saved = results.publishLocal(png, request.copy(colorCorrection = 0), SystemClock.elapsedRealtime() - started, cancelled = cancelled::get)
                copyOutput(requireNotNull(saved))
                var processed = png
                if (request.colorCorrection > 0) {
                    enterPhase("色彩校正")
                    try {
                        processed = com.kiyori.runtime.imagegeneration.LocalImageColorCorrection.apply(png, request.colorCorrection, cancelled::get)
                        saved = results.publishLocal(processed, request, SystemClock.elapsedRealtime() - started,
                            parentId = requireNotNull(saved).id, cancelled = cancelled::get)
                        copyOutput(requireNotNull(saved))
                    } catch (failure: Exception) {
                        postprocessError = AnimaFailure.classify(failure, currentPhase, cancelled.get()).code
                        AnimaDiagnostics.recordFailure(currentPhase, postprocessError, failure)
                    }
                }
                if (request.upscale && postprocessError == null) {
                    enterPhase("模型超分")
                    try {
                        val expanded = runner.upscale(processed)
                        saved = results.publishLocal(expanded, request, SystemClock.elapsedRealtime() - started,
                            request.outputWidth * 4, request.outputHeight * 4, requireNotNull(saved).id, cancelled::get)
                        copyOutput(requireNotNull(saved))
                    } catch (failure: Exception) {
                        // 生图成功与派生处理分开提交；超分失败/取消后仍显示原始作品。
                        postprocessError = AnimaFailure.classify(failure, currentPhase, cancelled.get()).code
                        AnimaDiagnostics.recordFailure(currentPhase, postprocessError, failure)
                    }
                }
            }
            enterPhase("完成")
            diagnosticSnapshot()
            report("完成", terminal = true, result = requireNotNull(saved).id, outputSaved = outputSaved,
                outputError = outputError, postprocessError = postprocessError)
            AnimaDiagnostics.record("complete", "完成", runtime = runtimeVersion, elapsed = SystemClock.elapsedRealtime() - started, requestId = requestId)
        } catch (failure: Throwable) {
            if (failure !is Exception && failure !is LinkageError && failure !is OutOfMemoryError) throw failure
            if (failure !is OutOfMemoryError) diagnosticSnapshot()
            if (saved != null) report("完成", terminal = true, result = saved.id, outputSaved = outputSaved,
                outputError = outputError, postprocessError = "ANIMA_LOCAL_POSTPROCESS_FAILED")
            else fail(failure, SystemClock.elapsedRealtime() - phaseStarted)
        } finally {
            localRunner = null
            preview.delete()
            unlinkClient()
            if (wakeLock?.isHeld == true) wakeLock?.release()
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    private fun report(phase: String, done: Long = 0, total: Long = 0, terminal: Boolean = false, result: String? = null, error: String? = null,
        failurePhase: String? = null, failureDetail: String? = null, outputSaved: Boolean = false, outputError: String? = null,
        postprocessError: String? = null) {
        if (!terminal) { progressDone = done; progressTotal = total }
        val now = SystemClock.elapsedRealtime()
        if (!terminal && total > 0 && done != total && now - lastProgress < 100) return
        lastProgress = now
        if (!terminal && now - lastNotification >= 2000) {
            lastNotification = now
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(phase))
        }
        try {
            client?.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { replyTo = commands; data = Bundle().apply {
                putString(AnimaWorkerProtocol.ID, requestId); putString(AnimaWorkerProtocol.PHASE, phase)
                putLong(AnimaWorkerProtocol.COMPLETED, done); putLong(AnimaWorkerProtocol.TOTAL, total)
                putBoolean(AnimaWorkerProtocol.TERMINAL, terminal); putString(AnimaWorkerProtocol.RESULT, result)
                putString(AnimaWorkerProtocol.ERROR, error)
                putString(AnimaWorkerProtocol.FAILURE_PHASE, failurePhase)
                putString(AnimaWorkerProtocol.FAILURE_DETAIL, failureDetail)
                putBoolean(AnimaWorkerProtocol.OUTPUT_SAVED, outputSaved)
                putString(AnimaWorkerProtocol.OUTPUT_ERROR, outputError)
                putString("runtime_version", runtimeVersion)
                putInt("preview_revision", previewRevision)
                putString("postprocess_error", postprocessError)
            } })
        } catch (_: android.os.RemoteException) { cancelGeneration() }
    }

    private fun fail(failure: Throwable, elapsedMillis: Long = 0, modelId: String? = null) {
        val details = AnimaFailure.classify(failure, currentPhase, cancelled.get())
        val code = details.code
        AnimaDiagnostics.record("failure", currentPhase, modelId = modelId, runtime = runtimeVersion,
            done = progressDone, total = progressTotal, elapsed = elapsedMillis, failure = details, requestId = requestId)
        KiyoriLogger.e("AnimaGeneration", "$currentPhase: $code (${failure.javaClass.simpleName})")
        report(if (code == "ANIMA_OPERATION_CANCELLED") "已取消" else "生成失败", terminal = true, error = code,
            failurePhase = currentPhase, failureDetail = details.reason)
    }

    private fun cancelGeneration() {
        cancelled.set(true)
        localRunner?.cancel()
        synchronized(nativeLock) { if (nativeHandle != 0L) AnimaGenerationBridge.cancelTask(nativeHandle) }
    }
    private fun checkCancellation() { if (cancelled.get()) throw CancellationException("ANIMA_OPERATION_CANCELLED") }

    private fun notification(text: String): Notification {
        val cancel = PendingIntent.getService(this, 7401,
            Intent(this, AnimaGenerationService::class.java).setAction(AnimaWorkerProtocol.CANCEL)
                .putExtra(AnimaWorkerProtocol.ID, requestId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setContentTitle("图片生成").setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_gallery).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "取消", cancel).build()).build()
    }

    private fun unlinkClient() = synchronized(nativeLock) {
        if (clientLinked) {
            clientDeath?.let { death -> client?.binder?.unlinkToDeath(death, 0) }
            clientLinked = false
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelGeneration()
        report("运行超时，正在释放资源", terminal = true, error = "ANIMA_WORKER_TIMEOUT")
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
    override fun onDestroy() {
        cancelGeneration(); scope.cancel()
        unlinkClient()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }

    companion object { private const val CHANNEL = "anima_generation"; private const val NOTIFICATION = 7401 }
}
