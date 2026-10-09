package com.kiyori.runtime.api.chat.enhance

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** 只管理一次调用的领取交接/异常收尾；业务身份和持久化继续属于原账本/审计 owner。 */
internal object ToolExecutionLifecycle {
    private const val SETTLEMENT_TIMEOUT_MS = 10_000L

    suspend fun <T> acquire(
        timeoutMs: Long = SETTLEMENT_TIMEOUT_MS,
        claim: suspend () -> T,
        received: (T) -> Unit,
    ): T {
        currentCoroutineContext().ensureActive()
        val value = withContext(NonCancellable) {
            withTimeout(timeoutMs) { claim().also(received) }
        }
        // 收到 identity 后才把父取消向外传播，使 catch 可收尾精确已领取调用。
        currentCoroutineContext().ensureActive()
        return value
    }

    suspend fun settleFailure(
        original: Exception,
        timeoutMs: Long = SETTLEMENT_TIMEOUT_MS,
        ledger: suspend () -> Unit,
        audit: suspend () -> Unit,
        failed: (String, Exception) -> Unit,
    ) {
        withContext(NonCancellable) {
            // 两个 owner 独立收尾：账本失败不能阻止审计尝试，也不能覆盖原执行异常。
            for ((label, action) in listOf("ledger" to ledger, "audit" to audit)) {
                try { withTimeout(timeoutMs) { action() } }
                catch (cleanup: Exception) {
                    preserveCleanup(original, cleanup)
                    try { failed(label, cleanup) }
                    catch (diagnostic: Exception) { preserveCleanup(original, diagnostic) }
                }
            }
        }
    }

    private fun preserveCleanup(original: Exception, cleanup: Exception) {
        if (original === cleanup) return
        original.addSuppressed(cleanup)
        // 协程 debug recovery 可包裹同类型/同消息异常；解包时仍需保留清理失败事实。
        var current: Throwable = original
        val seen = mutableSetOf<Throwable>(original)
        while (true) {
            val cause = current.cause ?: break
            if (!seen.add(cause) || cause.javaClass != original.javaClass || cause.message != original.message) break
            if (cause !== cleanup) cause.addSuppressed(cleanup)
            current = cause
        }
    }
}
