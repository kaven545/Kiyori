package com.kiyori.data.anima

import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred

/** 仅连接仓库操作与前台服务生命周期，不保存地址、URI 或第二份传输状态。 */
internal class AnimaModelTransferSession(val cancelled: AtomicBoolean) {
    val id: String = UUID.randomUUID().toString()
    val foregroundReady = CompletableDeferred<Unit>()
    val finished = CompletableDeferred<Unit>()
    private val failure = AtomicReference<String?>(null)
    val failureCode: String? get() = failure.get()

    fun abort(code: String) {
        failure.compareAndSet(null, code)
        cancelled.set(true)
        foregroundReady.completeExceptionally(IllegalStateException(code))
    }

    fun cancel() {
        cancelled.set(true)
        foregroundReady.completeExceptionally(CancellationException("ANIMA_OPERATION_CANCELLED"))
    }
}
