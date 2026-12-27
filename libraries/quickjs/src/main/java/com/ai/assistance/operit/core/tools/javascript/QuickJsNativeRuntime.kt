package com.ai.assistance.operit.core.tools.javascript

import java.io.Closeable
import org.json.JSONObject

internal object QuickJsNativeBridge {
    init {
        System.loadLibrary("quickjsjni")
    }

    @JvmStatic
    external fun nativeCreate(hostBridge: QuickJsNativeRuntime.HostBridge, memoryLimit: Long, stackLimit: Long): Long

    @JvmStatic
    external fun nativeDestroy(handle: Long)

    @JvmStatic
    external fun nativeEvaluate(handle: Long, script: String, fileName: String): String

    @JvmStatic
    external fun nativeCallFunction(
        handle: Long,
        functionName: String,
        argsJson: String,
        callSite: String
    ): String

    @JvmStatic
    external fun nativeExecutePendingJobs(handle: Long, maxJobs: Int): Int

    @JvmStatic
    external fun nativeInterrupt(handle: Long)
}

class QuickJsNativeRuntime private constructor(
    private val handle: Long,
    @Suppress("unused") private val hostBridge: HostBridge
) : Closeable {

    interface HostBridge {
        fun onCall(method: String, argsJson: String?): String?
    }

    data class EvalResult(
        val success: Boolean,
        val valueJson: String?,
        val errorMessage: String?,
        val errorStack: String?,
        val errorDetailsJson: String?
    )

    companion object {
        fun create(hostBridge: HostBridge, memoryLimit: Long = 0, stackLimit: Long = 0): QuickJsNativeRuntime {
            require(memoryLimit >= 0 && stackLimit >= 0)
            val handle = QuickJsNativeBridge.nativeCreate(hostBridge, memoryLimit, stackLimit)
            require(handle != 0L) { "Failed to create QuickJS runtime" }
            return try {
                QuickJsNativeRuntime(handle, hostBridge)
            } catch (error: Throwable) {
                runCatching { QuickJsNativeBridge.nativeDestroy(handle) }.exceptionOrNull()?.let(error::addSuppressed)
                throw error
            }
        }
    }

    // 执行互斥与生命周期分开。中断和关闭不能等待持有 VM 的脚本或其宿主回调。
    private val executionLock = Any()
    private val lifecycleLock = Any()
    private var executing = false
    private var interruptRequested = false
    private var closing = false
    private var closed = false

    fun eval(script: String, fileName: String = "<eval>"): EvalResult {
        val resultJson = withOpenHandle { QuickJsNativeBridge.nativeEvaluate(it, script, fileName) }
        return parseEvalResult(resultJson)
    }

    fun callFunction(
        functionName: String,
        argsJson: String,
        callSite: String = "<call:$functionName>"
    ): EvalResult {
        val resultJson = withOpenHandle {
            QuickJsNativeBridge.nativeCallFunction(it, functionName, argsJson, callSite)
        }
        return parseEvalResult(resultJson)
    }

    fun installCompatLayerOrThrow() {
        val result = eval(
            script = buildQuickJsCompatScript(),
            fileName = "<quickjs-compat>"
        )
        check(result.success) {
            result.describeFailure("Failed to initialize QuickJS compat layer")
        }
        executePendingJobs()
    }

    fun executePendingJobs(maxJobs: Int = 128): Int {
        require(maxJobs > 0) { "maxJobs must be > 0" }
        return withOpenHandle { QuickJsNativeBridge.nativeExecutePendingJobs(it, maxJobs) }
    }

    fun dispatchTimer(timerId: Int): EvalResult {
        return eval(
            script = "(function(){ return globalThis.__operitDispatchTimer($timerId); })()",
            fileName = "<timer:$timerId>"
        )
    }

    fun clearAllTimers(): EvalResult = eval(
        script = "(function(){ if (typeof globalThis.__operitClearAllTimers === 'function') { globalThis.__operitClearAllTimers(); } return null; })()",
        fileName = "<clear-all-timers>",
    )

    fun interrupt() {
        synchronized(lifecycleLock) {
            if (!closed && executing) {
                QuickJsNativeBridge.nativeInterrupt(handle)
                interruptRequested = true
            }
        }
    }

    internal fun beginClose() {
        synchronized(lifecycleLock) {
            if (closing || closed) return
            closing = true
            if (executing) QuickJsNativeBridge.nativeInterrupt(handle)
        }
    }

    override fun close() {
        synchronized(lifecycleLock) {
            if (closed) return
            closed = true
            if (executing) {
                // 直接使用 runtime 的宿主也可在回调中关闭，由当前借用者负责归还。
                QuickJsNativeBridge.nativeInterrupt(handle)
                return
            }
        }
        QuickJsNativeBridge.nativeDestroy(handle)
    }

    private inline fun <T> withOpenHandle(block: (Long) -> T): T {
        synchronized(lifecycleLock) {
            check(!closed && !closing) { "QuickJS runtime already closed" }
        }
        return synchronized(executionLock) {
            synchronized(lifecycleLock) {
                check(!closed && !closing) { "QuickJS runtime already closed" }
                check(!executing) { "Cannot re-enter the QuickJS runtime" }
                if (interruptRequested) {
                    // 中断可能迟至上一次 JNI 返回后才到达。零预算只做原生收尾，
                    // 在新调用开放中断之前清掉旧请求，不运行任务或覆盖上次首错。
                    QuickJsNativeBridge.nativeExecutePendingJobs(handle, 0)
                    interruptRequested = false
                }
                executing = true
            }
            try {
                block(handle)
            } finally {
                val release = synchronized(lifecycleLock) {
                    executing = false
                    closed
                }
                if (release) QuickJsNativeBridge.nativeDestroy(handle)
            }
        }
    }

    private fun parseEvalResult(resultJson: String): EvalResult {
        val payload = JSONObject(resultJson)
        return EvalResult(
            success = payload.optBoolean("success", false),
            valueJson = payload.optNullableString("valueJson"),
            errorMessage = payload.optNullableString("errorMessage"),
            errorStack = payload.optNullableString("errorStack"),
            errorDetailsJson = payload.optNullableString("errorDetailsJson")
        )
    }
}

internal fun QuickJsNativeRuntime.EvalResult.describeFailure(defaultMessage: String): String {
    return buildString {
        append(errorMessage ?: defaultMessage)
        if (!errorStack.isNullOrBlank()) {
            append('\n').append(errorStack)
        }
        if (!errorDetailsJson.isNullOrBlank()) {
            append("\nQuickJS details: ").append(errorDetailsJson)
        }
    }
}

private fun JSONObject.optNullableString(name: String): String? {
    return if (!has(name) || isNull(name)) {
        null
    } else {
        getString(name)
    }
}
