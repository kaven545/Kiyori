package com.ai.assistance.operit.core.ffmpeg.runtime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class FFmpegRuntimeClient private constructor(context: Context) {
    companion object {
        @Volatile
        private var instance: FFmpegRuntimeClient? = null

        fun getInstance(context: Context): FFmpegRuntimeClient =
            instance
                ?: synchronized(this) {
                    instance
                        ?: FFmpegRuntimeClient(context.applicationContext).also {
                            instance = it
                        }
                }

        private const val TAG = "FFmpegRuntimeClient"
        private const val CONNECTION_TIMEOUT_MILLIS = 10_000L
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val connectionLock = Any()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var nextRuntimeGeneration = 0L
    private var bindingAttempt: FFmpegRuntimeBindingAttempt? = null
    private var connectedRuntime: ConnectedFFmpegRuntime? = null

    private val callback =
        object : IFFmpegRuntimeCallback.Stub() {
            override fun onRequestStarted(
                runtimeGeneration: Long,
                eventSequence: Long,
                requestId: String?,
                sessionId: Long,
                processId: Int,
            ) {
                if (requestId == null) {
                    return
                }
                postEvent(runtimeGeneration, eventSequence) { requests ->
                    requests[requestId]?.recordStarted(sessionId, processId)
                }
            }

            override fun onRequestCompleted(
                runtimeGeneration: Long,
                eventSequence: Long,
                result: FFmpegRuntimeResult?,
            ) {
                if (result == null) {
                    return
                }
                postEvent(runtimeGeneration, eventSequence) { requests ->
                    val pending = requests[result.requestId]
                    if (pending == null) {
                        discardTerminalLog(result.outputLogPath)
                        return@postEvent
                    }
                    if (pending.request.operationWireValue != result.operationWireValue) {
                        discardTerminalLog(result.outputLogPath)
                        pending.terminal.completeExceptionally(
                            FFmpegRuntimeException(
                                "FFmpeg 运行时返回了不匹配的 operation",
                            ),
                        )
                        return@postEvent
                    }
                    pending.terminal.complete(FFmpegRuntimeTerminal.Completed(result))
                }
            }

            override fun onRequestFailed(
                runtimeGeneration: Long,
                eventSequence: Long,
                failure: FFmpegRuntimeFailure?,
            ) {
                if (failure == null) {
                    return
                }
                postEvent(runtimeGeneration, eventSequence) { requests ->
                    val pending = requests[failure.requestId]
                    if (pending == null) {
                        discardTerminalLog(failure.outputLogPath)
                        return@postEvent
                    }
                    if (pending.request.operationWireValue != failure.operationWireValue) {
                        discardTerminalLog(failure.outputLogPath)
                        pending.terminal.completeExceptionally(
                            FFmpegRuntimeException(
                                "FFmpeg 运行时返回了不匹配的 failure operation",
                            ),
                        )
                        return@postEvent
                    }
                    pending.terminal.complete(FFmpegRuntimeTerminal.Failed(failure))
                }
            }
        }

    suspend fun execute(command: String): FFmpegRuntimeResponse =
        submit(
            FFmpegRuntimeRequest(
                requestId = newRequestId(),
                operationWireValue = FFmpegRuntimeOperation.EXECUTE_COMMAND.wireValue,
                command = command,
            ),
        )

    suspend fun executeArguments(arguments: List<String>): FFmpegRuntimeResponse =
        submit(
            FFmpegRuntimeRequest(
                requestId = newRequestId(),
                operationWireValue = FFmpegRuntimeOperation.EXECUTE_ARGUMENTS.wireValue,
                arguments = arguments.toList(),
            ),
        )

    suspend fun probeMedia(inputPath: String): FFmpegRuntimeResponse =
        submit(
            FFmpegRuntimeRequest(
                requestId = newRequestId(),
                operationWireValue = FFmpegRuntimeOperation.PROBE_MEDIA.wireValue,
                inputPath = inputPath,
            ),
        )

    suspend fun queryRuntimeInfo(
        section: FFmpegRuntimeInformationSection = FFmpegRuntimeInformationSection.default,
    ): FFmpegRuntimeResponse =
        submit(
            FFmpegRuntimeRequest(
                requestId = newRequestId(),
                operationWireValue = FFmpegRuntimeOperation.RUNTIME_INFO.wireValue,
                informationSectionWireValue = section.wireValue,
            ),
        )

    fun executeBlocking(command: String): FFmpegRuntimeResponse {
        requireBackgroundThread()
        return runBlocking { execute(command) }
    }

    fun executeArgumentsBlocking(arguments: List<String>): FFmpegRuntimeResponse {
        requireBackgroundThread()
        return runBlocking { executeArguments(arguments) }
    }

    fun probeMediaBlocking(inputPath: String): FFmpegRuntimeResponse {
        requireBackgroundThread()
        return runBlocking { probeMedia(inputPath) }
    }

    fun queryRuntimeInfoBlocking(
        section: FFmpegRuntimeInformationSection = FFmpegRuntimeInformationSection.default,
    ): FFmpegRuntimeResponse {
        requireBackgroundThread()
        return runBlocking { queryRuntimeInfo(section) }
    }

    private suspend fun submit(request: FFmpegRuntimeRequest): FFmpegRuntimeResponse =
        withContext(Dispatchers.IO) {
            val runtime = awaitConnectedRuntime()
            // 代次摘除与登记互斥，避免在死亡清算之后把新请求挂到已经失效的连接。
            val pending = synchronized(connectionLock) {
                if (connectedRuntime !== runtime) throw FFmpegRuntimeException("FFmpeg 连接已变更，请求未提交")
                runtime.requests.register(request)
            }
            try {
                currentCoroutineContext().ensureActive()
                try {
                    check(runtime.remote.submit(runtime.runtimeGeneration, request)) {
                        "FFmpeg 运行时拒绝接收请求"
                    }
                } catch (_: RemoteException) {
                    runtime.requests.transportFailed(pending, runtime.binder.isBinderAlive, cancelling = false) {
                        handleRuntimeDisconnected(it, binderDied = true)
                    }
                }

                val terminal =
                    try {
                        pending.terminal.await()
                    } catch (cancelled: CancellationException) {
                        // 取消请求和短暂等待都不是 native 已停止的证据。保留调用方的取消语义。
                        cancel(runtime, pending)
                        withContext(NonCancellable) {
                            val settled = try {
                                withTimeoutOrNull(2_500L) { pending.terminal.await() }
                            } catch (_: FFmpegRuntimeException) {
                                null
                            }
                            when (settled) {
                                is FFmpegRuntimeTerminal.Completed -> discardTerminalLog(settled.result.outputLogPath)
                                is FFmpegRuntimeTerminal.Failed -> discardTerminalLog(settled.failure.outputLogPath)
                                else -> Unit
                            }
                        }
                        throw cancelled
                    }
                when (terminal) {
                    is FFmpegRuntimeTerminal.Completed -> {
                        val output = readAndDeleteOutput(terminal.result.outputLogPath)
                        FFmpegRuntimeResponse(terminal.result, output)
                    }
                    is FFmpegRuntimeTerminal.Failed -> {
                        val output = readAndDeleteOutput(terminal.failure.outputLogPath)
                        throw FFmpegRuntimeRequestException(terminal.failure, output)
                    }
                    FFmpegRuntimeTerminal.OutcomeUnknown -> {
                        throw FFmpegRuntimeException("FFmpeg 请求结果未知，尚未确认任务停止。请先核对任务状态。")
                    }
                    FFmpegRuntimeTerminal.ProcessDied -> {
                        val diagnosticLogPath =
                            ffmpegRuntimeLogFile(
                                appContext.cacheDir,
                                request.requestId,
                            ).absolutePath
                        // 旧代只读取自己的诊断。目录清理由掌握新代活动和预留路径的服务负责。
                        val partialOutput =
                            try {
                                boundFfmpegRuntimeDiagnostic(
                                    readFfmpegRuntimeOutput(appContext.cacheDir, diagnosticLogPath),
                                ).orEmpty()
                            } catch (_: IOException) {
                                Log.w(TAG, "FFmpeg process death diagnostic unavailable")
                                ""
                            }
                        throw FFmpegRuntimeProcessDiedException(
                            requestId = request.requestId,
                            partialOutput = partialOutput,
                            diagnosticLogPath = diagnosticLogPath,
                            processId = pending.processId.takeIf { value -> value > 0 },
                            sessionId = pending.sessionId.takeIf { value -> value > 0L },
                        )
                    }
                }
            } finally {
                runtime.requests.remove(pending)
            }
        }

    private suspend fun awaitConnectedRuntime(): ConnectedFFmpegRuntime {
        val existingOrStale =
            synchronized(connectionLock) {
                connectedRuntime
            }
        if (existingOrStale != null) {
            if (existingOrStale.binder.isBinderAlive) {
                return existingOrStale
            }
            handleRuntimeDisconnected(existingOrStale.runtimeGeneration, binderDied = true)
        }

        val attempt =
            synchronized(connectionLock) {
                // 另一个等待者可能已在两次取锁之间绑定成功。不能再建一代替换其回调。
                connectedRuntime?.let { return it }
                bindingAttempt
                    ?: FFmpegRuntimeBindingAttempt().also { created ->
                        bindingAttempt = created
                        mainHandler.post { bind(created) }
                    }
            }
        // 外层调用者自己的超时不能撤销其他请求共享的绑定。
        withTimeoutOrNull(CONNECTION_TIMEOUT_MILLIS) { attempt.connected.await() }?.let { return it }
        val error = FFmpegRuntimeException("连接 FFmpeg 运行时超时")
        abortBindingAttempt(attempt, error)
        throw error
    }

    private fun bind(attempt: FFmpegRuntimeBindingAttempt) {
        if (
            synchronized(connectionLock) {
                bindingAttempt !== attempt || attempt.invalidated
            }
        ) {
            return
        }
        val bound =
            runCatching {
                appContext.bindService(
                    Intent(appContext, FFmpegRuntimeService::class.java),
                    attempt.connection,
                    Context.BIND_AUTO_CREATE,
                )
            }.onFailure { error ->
                Log.e(TAG, "Unable to bind FFmpeg runtime", error)
            }.getOrDefault(false)
        if (!bound) {
            failBindingAttempt(attempt, FFmpegRuntimeException("无法绑定 FFmpeg 运行时"))
            return
        }
        val shouldUnbind =
            synchronized(connectionLock) {
                attempt.bound = true
                attempt.invalidated ||
                    (
                        bindingAttempt !== attempt &&
                            connectedRuntime?.connection !== attempt.connection
                    )
            }
        if (shouldUnbind) {
            unbind(attempt.connection)
        }
    }

    private fun handleServiceConnected(
        attempt: FFmpegRuntimeBindingAttempt,
        service: IBinder?,
    ) {
        if (service == null) {
            failBindingAttempt(attempt, FFmpegRuntimeException("FFmpeg 运行时返回空 Binder"))
            return
        }
        val remote = IFFmpegRuntime.Stub.asInterface(service)
        val runtimeGeneration =
            synchronized(connectionLock) {
                if (bindingAttempt !== attempt || attempt.invalidated) {
                    return
                }
                ++nextRuntimeGeneration
            }
        val deathRecipient =
            IBinder.DeathRecipient {
                mainHandler.post { handleRuntimeDisconnected(runtimeGeneration, binderDied = true) }
            }
        try {
            service.linkToDeath(deathRecipient, 0)
            check(remote.registerCallback(runtimeGeneration, callback)) {
                "FFmpeg 运行时拒绝注册回调"
            }
        } catch (error: Exception) {
            runCatching { service.unlinkToDeath(deathRecipient, 0) }
            failBindingAttempt(
                attempt,
                FFmpegRuntimeException("无法初始化 FFmpeg 运行时连接", error),
            )
            return
        }

        val runtime =
            ConnectedFFmpegRuntime(
                runtimeGeneration = runtimeGeneration,
                remote = remote,
                binder = service,
                connection = attempt.connection,
                deathRecipient = deathRecipient,
                eventCursor = FFmpegRuntimeEventCursor(runtimeGeneration),
            )
        val accepted =
            synchronized(connectionLock) {
                if (bindingAttempt !== attempt || attempt.invalidated) {
                    false
                } else {
                    bindingAttempt = null
                    connectedRuntime = runtime
                    true
                }
            }
        if (!accepted) {
            runCatching { service.unlinkToDeath(deathRecipient, 0) }
            unbind(attempt.connection)
            return
        }
        attempt.connected.complete(runtime)
    }

    private fun failBindingAttempt(
        attempt: FFmpegRuntimeBindingAttempt,
        error: FFmpegRuntimeException,
    ) {
        val shouldUnbind =
            synchronized(connectionLock) {
                if (bindingAttempt !== attempt) {
                    false
                } else {
                    bindingAttempt = null
                    attempt.invalidated = true
                    attempt.bound
                }
            }
        if (shouldUnbind) {
            unbind(attempt.connection)
        }
        attempt.connected.completeExceptionally(error)
    }

    private fun abortBindingAttempt(
        attempt: FFmpegRuntimeBindingAttempt,
        error: FFmpegRuntimeException,
    ) {
        val shouldUnbind =
            synchronized(connectionLock) {
                if (bindingAttempt !== attempt) {
                    false
                } else {
                    bindingAttempt = null
                    attempt.invalidated = true
                    attempt.bound
                }
            }
        // 一个 binding attempt 会被多个并发请求共享。失效时必须完成同一个 deferred，
        // 否则其他等待者只能分别耗尽自己的超时窗口。
        attempt.connected.completeExceptionally(error)
        if (shouldUnbind) {
            mainHandler.post {
                unbind(attempt.connection)
            }
        }
    }

    private fun handleRuntimeDisconnected(runtimeGeneration: Long, binderDied: Boolean) {
        val runtime =
            synchronized(connectionLock) {
                connectedRuntime
                    ?.takeIf { current -> current.runtimeGeneration == runtimeGeneration }
                    ?.also { connectedRuntime = null }
            } ?: return
        mainHandler.post {
            runCatching { runtime.binder.unlinkToDeath(runtime.deathRecipient, 0) }
            unbind(runtime.connection)
        }
        runtime.requests.disconnect(binderDied || !runtime.binder.isBinderAlive)
    }

    private fun postEvent(
        runtimeGeneration: Long,
        eventSequence: Long,
        action: (FFmpegRuntimeRequestTable) -> Unit,
    ) {
        mainHandler.post {
            val requests =
                synchronized(connectionLock) {
                    connectedRuntime
                        ?.takeIf { it.eventCursor.accept(runtimeGeneration, eventSequence) }
                        ?.requests
                } ?: return@post
            action(requests)
        }
    }

    private fun cancel(runtime: ConnectedFFmpegRuntime, pending: PendingFFmpegRuntimeRequest) {
        runCatching {
            runtime.remote.cancel(runtime.runtimeGeneration, pending.request.requestId)
        }.onFailure { error ->
            if (error is RemoteException) {
                runtime.requests.transportFailed(pending, runtime.binder.isBinderAlive, cancelling = true) {
                    handleRuntimeDisconnected(it, binderDied = true)
                }
            } else {
                Log.w(TAG, "FFmpeg cancellation unconfirmed (${error.javaClass.simpleName})")
            }
        }
    }

    private suspend fun readAndDeleteOutput(outputLogPath: String): String =
        withContext(Dispatchers.IO) {
            val outputFile =
                resolveFfmpegRuntimeLogFile(appContext.cacheDir, outputLogPath)
            try {
                if (outputFile.isFile) outputFile.readText(Charsets.UTF_8) else ""
            } finally {
                runCatching { outputFile.delete() }
                    .onFailure { error ->
                        Log.w(TAG, "Unable to delete completed FFmpeg runtime log", error)
                    }
            }
        }

    private fun discardTerminalLog(outputLogPath: String) {
        cleanupScope.launch {
            val outputFile =
                runCatching {
                    resolveFfmpegRuntimeLogFile(appContext.cacheDir, outputLogPath)
                }.onFailure { error ->
                    Log.w(TAG, "Rejected late FFmpeg runtime log path", error)
                }.getOrNull() ?: return@launch
            if (outputFile.exists() && !outputFile.delete()) {
                Log.w(TAG, "Unable to delete late FFmpeg runtime log: ${outputFile.path}")
            }
        }
    }

    private fun unbind(connection: ServiceConnection) {
        runCatching { appContext.unbindService(connection) }
            .onFailure { error ->
                Log.d(TAG, "FFmpeg runtime connection was already unbound", error)
            }
    }

    private fun requireBackgroundThread() {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "FFmpeg 同步工具接口不能在 Android 主线程执行"
        }
    }

    private fun newRequestId(): String = UUID.randomUUID().toString().replace("-", "")

    private inner class FFmpegRuntimeBindingAttempt {
        val connected = CompletableDeferred<ConnectedFFmpegRuntime>()

        @Volatile
        var invalidated = false

        @Volatile
        var bound = false

        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    handleServiceConnected(this@FFmpegRuntimeBindingAttempt, service)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    val runtimeGeneration =
                        synchronized(connectionLock) {
                            connectedRuntime
                                ?.takeIf { runtime -> runtime.connection === this }
                                ?.runtimeGeneration
                        }
                    if (runtimeGeneration != null) {
                        handleRuntimeDisconnected(runtimeGeneration, binderDied = false)
                    } else {
                        failBindingAttempt(
                            this@FFmpegRuntimeBindingAttempt,
                            FFmpegRuntimeException("FFmpeg 运行时连接在初始化前断开"),
                        )
                    }
                }

                override fun onBindingDied(name: ComponentName?) {
                    onServiceDisconnected(name)
                }

                override fun onNullBinding(name: ComponentName?) {
                    failBindingAttempt(
                        this@FFmpegRuntimeBindingAttempt,
                        FFmpegRuntimeException("FFmpeg 运行时不支持绑定"),
                    )
                }
            }
    }
}

private data class ConnectedFFmpegRuntime(
    val runtimeGeneration: Long,
    val remote: IFFmpegRuntime,
    val binder: IBinder,
    val connection: ServiceConnection,
    val deathRecipient: IBinder.DeathRecipient,
    val eventCursor: FFmpegRuntimeEventCursor,
    val requests: FFmpegRuntimeRequestTable = FFmpegRuntimeRequestTable(runtimeGeneration),
)

/** 每代连接独立持有自己的等待者。登记由连接锁保护，摘除整代后才调用 disconnect。 */
internal class FFmpegRuntimeRequestTable(private val runtimeGeneration: Long) {
    private val pending = ConcurrentHashMap<String, PendingFFmpegRuntimeRequest>()

    fun register(request: FFmpegRuntimeRequest): PendingFFmpegRuntimeRequest {
        val entry = PendingFFmpegRuntimeRequest(request)
        check(pending.putIfAbsent(request.requestId, entry) == null) { "Duplicate local FFmpeg runtime request ID" }
        return entry
    }

    operator fun get(id: String): PendingFFmpegRuntimeRequest? = pending[id]

    fun remove(entry: PendingFFmpegRuntimeRequest) {
        pending.remove(entry.request.requestId, entry)
    }

    fun transportFailed(
        entry: PendingFFmpegRuntimeRequest,
        binderAlive: Boolean,
        cancelling: Boolean,
        onDeath: (Long) -> Unit,
    ) {
        if (pending[entry.request.requestId] !== entry) return
        if (!binderAlive) {
            onDeath(runtimeGeneration)
        } else if (!cancelling && pending.remove(entry.request.requestId, entry)) {
            // 例如 TransactionTooLargeException 无法证明命令未执行。只结束本次等待，不补发。
            entry.terminal.complete(FFmpegRuntimeTerminal.OutcomeUnknown)
        }
        // 活连接取消失败时仍等原请求回调，不伪造 CANCELLED 或进程死亡。
    }

    fun disconnect(binderDied: Boolean) {
        val outcome = if (binderDied) FFmpegRuntimeTerminal.ProcessDied else FFmpegRuntimeTerminal.OutcomeUnknown
        for (entry in pending.values) {
            if (pending.remove(entry.request.requestId, entry)) entry.terminal.complete(outcome)
        }
    }
}

internal class PendingFFmpegRuntimeRequest(val request: FFmpegRuntimeRequest) {
    val terminal = CompletableDeferred<FFmpegRuntimeTerminal>()

    @Volatile
    var sessionId: Long = 0L
        private set

    @Volatile
    var processId: Int = 0
        private set

    fun recordStarted(sessionId: Long, processId: Int) {
        if (sessionId > 0L && processId > 0) {
            this.sessionId = sessionId
            this.processId = processId
        }
    }
}

internal sealed interface FFmpegRuntimeTerminal {
    data class Completed(val result: FFmpegRuntimeResult) : FFmpegRuntimeTerminal

    data class Failed(val failure: FFmpegRuntimeFailure) : FFmpegRuntimeTerminal

    data object OutcomeUnknown : FFmpegRuntimeTerminal

    data object ProcessDied : FFmpegRuntimeTerminal
}
