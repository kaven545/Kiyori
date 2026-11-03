package com.kiyori.integration.ai.anima

import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.core.content.ContextCompat
import com.kiyori.data.anima.AnimaGenerationRequest
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.data.anima.AnimaFailure
import com.kiyori.data.anima.AnimaOutputSettingsStore
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.anima.AnimaGenerationService
import com.kiyori.runtime.anima.AnimaWorkerProtocol
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class AnimaGenerationState(
    val requestId: String? = null,
    val running: Boolean = false,
    val cancelling: Boolean = false,
    val phase: String = "就绪",
    val completed: Long = 0,
    val total: Long = 0,
    val resultId: String? = null,
    val errorCode: String? = null,
    val runtimeVersion: String? = null,
    val failurePhase: String? = null,
    val failureDetail: String? = null,
    val startedElapsedMs: Long = 0,
    val requestedSteps: Int = 0,
    val outputSaved: Boolean = false,
    val outputError: String? = null,
    val previewRevision: Int = 0,
    val postprocessError: String? = null,
)

/** 主进程持有 worker 状态投影；不自动重试、不在页面重建或进程重启后重提任务。 */
internal class AnimaGenerationCoordinator private constructor(context: Context) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(AnimaGenerationState())
    val state: StateFlow<AnimaGenerationState> = mutableState.asStateFlow()
    private var worker: Messenger? = null
    private var death: IBinder.DeathRecipient? = null
    private var connection: ServiceConnection? = null
    private var outputReservation: String? = null
    private val cleanupScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val client = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == AnimaWorkerProtocol.STATUS) receive(message)
        true
    })

    fun start(request: AnimaGenerationRequest) = startTask(request, null)

    fun startLocalImage(request: com.kiyori.data.imagegeneration.LocalImageRequest) = startTask(null, request)

    private fun startTask(request: AnimaGenerationRequest?, local: com.kiyori.data.imagegeneration.LocalImageRequest?) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (mutableState.value.running) return
        try {
            if (request != null) {
                request.validateForGeneration()
                require(isSupportedDevice()) { "ANIMA_DEVICE_UNSUPPORTED" }
            } else {
                requireNotNull(local).validate()
                require(local.format.unsupportedReason() == null) { "ANIMA_DEVICE_UNSUPPORTED" }
            }
            val id = UUID.randomUUID().toString()
            val outputDirectory = AnimaOutputSettingsStore.get(app).reserveForTask(id)
            outputReservation = id
            mutableState.value = AnimaGenerationState(requestId = id, running = true, phase = "启动生成进程",
                startedElapsedMs = android.os.SystemClock.elapsedRealtime(), requestedSteps = request?.steps ?: requireNotNull(local).steps)
            val startIntent = Intent(app, AnimaGenerationService::class.java).apply {
                action = AnimaWorkerProtocol.START
                putExtra(AnimaWorkerProtocol.ID, id); putExtra(AnimaWorkerProtocol.CLIENT, client)
                if (request != null) {
                    putExtra("prompt", request.prompt); putExtra("seed", request.seed); putExtra("steps", request.steps)
                    putExtra("threads", request.cpuThreads); putExtra("model_id", request.modelId)
                    putExtra("cache_enabled", request.cacheEnabled)
                    putExtra("width", request.width); putExtra("height", request.height)
                } else putExtra("local_request", requireNotNull(local).json().toString())
                // 保存目标与本次请求一起冻结；不让worker跨进程读取偏好缓存。
                putExtra(AnimaWorkerProtocol.OUTPUT_DIRECTORY, outputDirectory)
            }
            val binding = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    if (!mutableState.value.running || mutableState.value.requestId != id) return
                    worker = Messenger(binder)
                    val recipient = IBinder.DeathRecipient { handler.post {
                        if (mutableState.value.running && mutableState.value.requestId == id) terminalError("ANIMA_WORKER_DIED")
                    } }
                    try {
                        binder.linkToDeath(recipient, 0)
                        death = recipient
                        ContextCompat.startForegroundService(app, startIntent)
                    } catch (failure: Exception) {
                        KiyoriLogger.e("AnimaCoordinator", "Start transport failed (${failure.javaClass.simpleName})")
                        terminalError("ANIMA_WORKER_START_FAILED")
                    }
                }
                override fun onServiceDisconnected(name: ComponentName) {
                    if (mutableState.value.running && mutableState.value.requestId == id) terminalError("ANIMA_WORKER_DIED")
                }
                override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
                override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
            }
            require(app.bindService(Intent(app, AnimaGenerationService::class.java), binding, Context.BIND_AUTO_CREATE)) { "ANIMA_WORKER_BIND_FAILED" }
            connection = binding
            handler.postDelayed({
                if (mutableState.value.requestId == id && mutableState.value.running && worker == null) {
                    // 尚未获得绑定时从未发送 START，解绑即可取消，不会误判后台仍在推理。
                    terminalError("ANIMA_WORKER_START_TIMEOUT")
                }
            }, 30_000)
        } catch (failure: Exception) {
            val code = failure.message?.takeIf(AnimaFailure.codePattern::matches) ?: "ANIMA_WORKER_START_FAILED"
            KiyoriLogger.e("AnimaCoordinator", "$code (${failure.javaClass.simpleName})")
            terminalError(code)
        }
    }

    /** 作品 owner 删除成功后清除失效引用；不影响正在执行的任务。 */
    fun forgetDeletedResults(ids: Set<String>) {
        check(Looper.myLooper() == Looper.getMainLooper())
        val current = mutableState.value
        if (current.resultId in ids) mutableState.value = current.copy(resultId = null)
    }

    fun cancel() {
        check(Looper.myLooper() == Looper.getMainLooper())
        val state = mutableState.value
        if (!state.running || state.cancelling) return
        if (worker == null) { terminalError("ANIMA_OPERATION_CANCELLED"); return }
        mutableState.value = state.copy(cancelling = true, phase = "等待当前计算结束后取消")
        try {
            worker?.send(Message.obtain(null, 2).apply { data.putString(AnimaWorkerProtocol.ID, state.requestId) })
        } catch (failure: Exception) {
            KiyoriLogger.e("AnimaCoordinator", "Cancel transport failed (${failure.javaClass.simpleName})")
            terminalError("ANIMA_WORKER_CONNECTION_LOST")
        }
    }

    private fun receive(message: Message) {
        val bundle = message.data
        val current = mutableState.value
        if (!current.running || bundle.getString(AnimaWorkerProtocol.ID) != current.requestId) return
        val terminal = bundle.getBoolean(AnimaWorkerProtocol.TERMINAL)
        mutableState.value = current.copy(
            running = !terminal, cancelling = if (terminal) false else current.cancelling,
            phase = bundle.getString(AnimaWorkerProtocol.PHASE) ?: current.phase,
            completed = bundle.getLong(AnimaWorkerProtocol.COMPLETED), total = bundle.getLong(AnimaWorkerProtocol.TOTAL),
            resultId = bundle.getString(AnimaWorkerProtocol.RESULT), errorCode = bundle.getString(AnimaWorkerProtocol.ERROR),
            runtimeVersion = bundle.getString("runtime_version") ?: current.runtimeVersion,
            failurePhase = bundle.getString(AnimaWorkerProtocol.FAILURE_PHASE)?.takeIf { it in AnimaDiagnostics.phases },
            failureDetail = bundle.getString(AnimaWorkerProtocol.FAILURE_DETAIL)?.takeIf(AnimaFailure::safeReason),
            outputSaved = bundle.getBoolean(AnimaWorkerProtocol.OUTPUT_SAVED),
            outputError = bundle.getString(AnimaWorkerProtocol.OUTPUT_ERROR)?.takeIf { it.matches(Regex("ANIMA_OUTPUT_[A-Z0-9_]+")) },
            previewRevision = bundle.getInt("preview_revision", current.previewRevision),
            postprocessError = bundle.getString("postprocess_error")?.takeIf { it.matches(Regex("ANIMA_[A-Z0-9_]+")) },
        )
        if (terminal) disconnect()
        else if (current.cancelling) {
            try { worker?.send(Message.obtain(null, 2).apply { data.putString(AnimaWorkerProtocol.ID, current.requestId) }) }
            catch (_: android.os.RemoteException) { terminalError("ANIMA_WORKER_DIED") }
        }
    }

    private fun terminalError(code: String) {
        val previous = mutableState.value
        AnimaDiagnostics.record("failure", previous.phase.takeIf { it in AnimaDiagnostics.phases } ?: "准备",
            runtime = previous.runtimeVersion, done = previous.completed, total = previous.total,
            failure = AnimaFailure.classify(IllegalStateException(code), previous.phase), requestId = previous.requestId)
        mutableState.value = previous.copy(running = false, cancelling = false, phase = "生成未完成", errorCode = code,
            failurePhase = previous.phase)
        disconnect()
    }
    private fun disconnect() {
        outputReservation?.let { id ->
            outputReservation = null
            AnimaOutputSettingsStore.get(app).finishTask(id)?.let { address -> cleanupScope.launch {
                try {
                    if (app.contentResolver.persistedUriPermissions.any { it.uri.toString() == address })
                        com.kiyori.runtime.browser.browser.BrowserDownloadManager.getInstance(app).releasePersistedDirectoryPermissionIfUnused(address)
                }
                catch (failure: Exception) { AnimaDiagnostics.recordFailure("设置保存位置", "ANIMA_OUTPUT_PERMISSION_RELEASE_FAILED", failure) }
            } }
        }
        death?.let { recipient -> worker?.binder?.unlinkToDeath(recipient, 0) }
        death = null; worker = null
        connection?.let { app.unbindService(it) }
        connection = null
    }

    companion object {
        @Volatile private var instance: AnimaGenerationCoordinator? = null
        fun get(context: Context): AnimaGenerationCoordinator = instance ?: synchronized(this) {
            instance ?: AnimaGenerationCoordinator(context).also { instance = it }
        }
        fun isSupportedDevice(): Boolean = Build.VERSION.SDK_INT >= 35 &&
            (Build.SOC_MODEL.equals("MT6991", true) || Build.HARDWARE.equals("mt6991", true))
    }
}
