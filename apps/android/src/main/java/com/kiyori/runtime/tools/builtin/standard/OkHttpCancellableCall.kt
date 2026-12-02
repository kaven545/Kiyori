package com.kiyori.runtime.tools.builtin.standard

import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response

/** 等待响应头；取消立即终止 socket，交付与取消竞争时由 continuation 关闭未接收的响应。 */
internal suspend fun Call.awaitCancellable(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isCancelled) return
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, unconsumedResponse, _ -> unconsumedResponse.close() }
        }
    })
}

/**
 * await 的取消钩子只覆盖响应交付前；正文读取仍可能阻塞，因此在整个 use 期间保留取消监听。
 * Unconfined 监听仅调用线程安全的 Call.cancel，不排队到可能正被正文读取占用的 IO 线程。
 */
internal suspend fun <T> Call.useCancellableResponse(block: suspend (Response) -> T): T = coroutineScope {
    val requestContext = currentCoroutineContext()
    val cancellationWatcher = launch(Dispatchers.Unconfined) {
        try {
            awaitCancellation()
        } finally {
            if (!requestContext.isActive) this@useCancellableResponse.cancel()
        }
    }
    try {
        awaitCancellable().use { response ->
            val result = block(response)
            requestContext.ensureActive()
            result
        }
    } catch (error: Exception) {
        // socket 被取消后通常先抛 IOException；恢复父 Job 的取消原因，不能转换为工具失败。
        requestContext.ensureActive()
        throw error
    } finally {
        cancellationWatcher.cancel()
    }
}
