package com.ai.assistance.operit.core.tools.javascript

import java.io.Closeable
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class KiyoriQuickJsEngine : Closeable {

    private val nativeInterfaceRef = AtomicReference<Any?>()
    private val methodCache = ConcurrentHashMap<String, Method>()
    private val closed = AtomicBoolean(false)
    private val admission = Any()
    private val runtimeThread = AtomicReference<Thread?>()
    private var closeTask: Future<Unit>? = null
    private val runtimeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "OperitQuickJsRuntime").apply { isDaemon = true }.also(runtimeThread::set)
    }
    private val hostDispatcher = QuickJsNativeHostDispatcher(
        dispatchTimer = ::dispatchTimerOnRuntimeThread,
        forwardCall = ::dispatchNativeCall
    )
    private val runtime = try {
        runOnRuntimeThread(waitUntilDone = true) {
            val created = QuickJsNativeRuntime.create(hostDispatcher)
            try {
                created.installCompatLayerOrThrow()
                created
            } catch (error: Throwable) {
                runCatching { created.close() }.exceptionOrNull()?.let(error::addSuppressed)
                throw error
            }
        }
    } catch (error: Throwable) {
        runCatching { hostDispatcher.close() }.exceptionOrNull()?.let(error::addSuppressed)
        runCatching { runtimeExecutor.shutdown() }.exceptionOrNull()?.let(error::addSuppressed)
        throw error
    }

    fun bindNativeInterface(instance: Any) {
        synchronized(admission) {
            check(!closed.get()) { "QuickJS engine already closed" }
            nativeInterfaceRef.set(instance)
            methodCache.clear()
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> evaluate(script: String, fileName: String = "<eval>"): T? {
        check(!closed.get()) { "QuickJS engine already closed" }
        return runOnRuntimeThread {
            val result = runtime.eval(script, fileName)
            if (!result.success) {
                error(result.describeFailure("QuickJS evaluation failed"))
            }
            if (!closed.get()) runtime.executePendingJobs()
            decodeJsonValue(result.valueJson) as T?
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> callFunction(
        functionName: String,
        argsJson: String,
        callSite: String = "<call:$functionName>"
    ): T? {
        check(!closed.get()) { "QuickJS engine already closed" }
        return runOnRuntimeThread {
            val result = runtime.callFunction(functionName, argsJson, callSite)
            if (!result.success) {
                error(result.describeFailure("QuickJS function call failed"))
            }
            if (!closed.get()) runtime.executePendingJobs()
            decodeJsonValue(result.valueJson) as T?
        }
    }

    fun interrupt() {
        runtime.interrupt()
    }

    override fun close() {
        val onRuntimeThread = Thread.currentThread() === runtimeThread.get()
        val task = synchronized(admission) {
            closeTask ?: run {
                closed.set(true)
                val interruptFailure = runCatching { runtime.beginClose() }.exceptionOrNull()
                // 不取消队列中的 Future，等待方必须得到拒绝或结果。当前任务退出后才可析构 VM。
                runtimeExecutor.submit<Unit> {
                    try {
                        releaseRuntime(interruptFailure)
                    } catch (failure: Throwable) {
                        if (onRuntimeThread) {
                            System.err.println("QuickJS deferred close failed: ${failure.javaClass.simpleName}")
                        }
                        throw failure
                    }
                }.also {
                    closeTask = it
                    runtimeExecutor.shutdown()
                }
            }
        }
        // 宿主回调仍在 QuickJS 栈上；它不能等待排在自己之后的清理。
        if (!onRuntimeThread) await(task, waitUntilDone = true)
    }

    private fun releaseRuntime(interruptFailure: Throwable?) {
        var first = interruptFailure
        fun release(action: () -> Unit) {
            try {
                action()
            } catch (error: Throwable) {
                val previous = first
                if (previous == null) first = error else if (previous !== error) previous.addSuppressed(error)
            }
        }
        try {
            // 取消真正持有任务的宿主调度器；脚本的定时器表随 VM 回收。
            // 关闭时不能再调用可能已被用户脚本改写的 __operitClearAllTimers。
            release { hostDispatcher.close() }
        } finally {
            release { runtime.close() }
            nativeInterfaceRef.set(null)
            methodCache.clear()
        }
        first?.let { throw it }
    }

    private fun dispatchTimerOnRuntimeThread(timerId: Int) {
        if (closed.get()) {
            return
        }
        try {
            runtimeExecutor.execute {
                if (closed.get()) {
                    return@execute
                }
                runCatching {
                    val result = runtime.dispatchTimer(timerId)
                    if (!result.success) {
                        error(result.describeFailure("QuickJS timer callback failed"))
                    }
                    if (!closed.get()) runtime.executePendingJobs()
                }.getOrElse { error ->
                    System.err.println("QuickJS timer dispatch failed: ${error.javaClass.simpleName}")
                }
            }
        } catch (error: RejectedExecutionException) {
            if (!closed.get()) {
                throw error
            }
        }
    }

    private fun <T> runOnRuntimeThread(waitUntilDone: Boolean = false, block: () -> T): T {
        check(Thread.currentThread() !== runtimeThread.get()) { "Cannot re-enter the QuickJS executor" }
        val future = synchronized(admission) {
            check(!closed.get()) { "QuickJS engine already closed" }
            runtimeExecutor.submit<T> {
                check(!closed.get()) { "QuickJS engine already closed" }
                block()
            }
        }
        return await(future, waitUntilDone)
    }

    private fun <T> await(future: Future<T>, waitUntilDone: Boolean): T {
        var interrupted = false
        try {
            while (true) {
                try {
                    return future.get()
                } catch (error: InterruptedException) {
                    if (!waitUntilDone) throw error
                    // 构造和关闭必须接住 VM 的所有权变更，再恢复调用方的中断状态。
                    interrupted = true
                } catch (error: ExecutionException) {
                    throw (error.cause ?: error)
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun dispatchNativeCall(methodName: String, argsJson: String?): String? {
        val target = nativeInterfaceRef.get() ?: error("NativeInterface is not bound")
        val args = decodeArgs(argsJson)
        val method = resolveMethod(target, methodName, args.size)
        val convertedArgs = method.parameterTypes.mapIndexed { index, type ->
            convertArg(args[index], type)
        }.toTypedArray()
        return method.invoke(target, *convertedArgs)?.toString()
    }

    private fun resolveMethod(target: Any, methodName: String, argCount: Int): Method {
        val cacheKey = "${target.javaClass.name}#$methodName/$argCount"
        return methodCache.getOrPut(cacheKey) {
            target.javaClass.methods.firstOrNull { method ->
                method.name == methodName && method.parameterTypes.size == argCount
            } ?: error("NativeInterface method not found: $methodName/$argCount")
        }
    }

    private fun decodeArgs(argsJson: String?): List<Any?> {
        if (argsJson.isNullOrBlank()) {
            return emptyList()
        }
        val parsed = JSONTokener(argsJson).nextValue()
        if (parsed !is JSONArray) {
            return emptyList()
        }
        return List(parsed.length()) { index -> normalizeJsonValue(parsed.opt(index)) }
    }

    private fun decodeJsonValue(valueJson: String?): Any? {
        if (valueJson.isNullOrBlank()) {
            return null
        }
        return normalizeJsonValue(JSONTokener(valueJson).nextValue())
    }

    private fun normalizeJsonValue(value: Any?): Any? {
        return when (value) {
            JSONObject.NULL -> null
            is JSONArray -> List(value.length()) { index -> normalizeJsonValue(value.opt(index)) }
            is JSONObject -> value.toString()
            else -> value
        }
    }

    private fun convertArg(value: Any?, parameterType: Class<*>): Any? {
        return when (parameterType) {
            String::class.java -> value?.toString() ?: ""
            Int::class.java,
            Int::class.javaObjectType -> (value as? Number)?.toInt()
                ?: value?.toString()?.toIntOrNull()
                ?: 0
            Long::class.java,
            Long::class.javaObjectType -> (value as? Number)?.toLong()
                ?: value?.toString()?.toLongOrNull()
                ?: 0L
            Boolean::class.java,
            Boolean::class.javaObjectType -> when (value) {
                is Boolean -> value
                is Number -> value.toInt() != 0
                else -> value?.toString()?.toBooleanStrictOrNull() ?: false
            }
            Double::class.java,
            Double::class.javaObjectType -> (value as? Number)?.toDouble()
                ?: value?.toString()?.toDoubleOrNull()
                ?: 0.0
            Float::class.java,
            Float::class.javaObjectType -> (value as? Number)?.toFloat()
                ?: value?.toString()?.toFloatOrNull()
                ?: 0f
            else -> value?.toString()
        }
    }
}
