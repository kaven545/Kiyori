package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.terminal.CommandCancellationResult
import com.ai.assistance.operit.terminal.CommandExecutionEvent
import com.kiyori.runtime.tools.system.Terminal
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** 实际终端 owner 的操作接口，不持有会话/工作区或复制 PTY 状态。 */
internal interface TerminalCommandBackend {
    fun events(sessionId: String, command: String, commandId: String): Flow<CommandExecutionEvent>
    suspend fun cancel(sessionId: String, commandId: String, settleTimeoutMs: Long): CommandCancellationResult
    suspend fun ensureReady(sessionId: String): Boolean
    fun generation(sessionId: String): Long?
    fun healthy(sessionId: String): Boolean
}

internal class NativeTerminalCommandBackend(private val terminal: Terminal) : TerminalCommandBackend {
    override fun events(sessionId: String, command: String, commandId: String) =
        terminal.executeCommandFlow(sessionId, command, commandId)
    override suspend fun cancel(sessionId: String, commandId: String, settleTimeoutMs: Long) =
        terminal.cancelCommand(sessionId, commandId, settleTimeoutMs)
    override suspend fun ensureReady(sessionId: String) = terminal.ensureSessionReady(sessionId)
    override fun generation(sessionId: String) = terminal.getSessionShellGeneration(sessionId)
    override fun healthy(sessionId: String) = terminal.isSessionHealthy(sessionId)
}

internal data class TerminalCommandCollection(
    val capture: TerminalCommandCaptureSnapshot,
    val timedOut: Boolean,
    val sessionHealthy: Boolean,
    val sessionRecovered: Boolean,
    val contextPreserved: Boolean,
)

/** 人工/工具端口共用的命令生命周期；输出是本操作投影，真实状态仍只属于终端 owner。 */
internal class TerminalCommandRunner(private val backend: TerminalCommandBackend) {
    companion object {
        private const val CANCEL_SETTLE_MS = 3_000L
        private const val DRAIN_MS = 1_000L
        private const val CLEANUP_MS = 5_000L
    }

    suspend fun run(
        sessionId: String,
        command: String,
        timeoutMs: Long?,
        commandId: String = UUID.randomUUID().toString(),
        onCancellation: (CommandCancellationResult) -> Unit = {},
        onCompletion: () -> Unit = {},
        onChunk: suspend (CapturedTerminalChunk) -> Unit = {},
    ): TerminalCommandCollection = supervisorScope {
        currentCoroutineContext().ensureActive()
        val startingGeneration = backend.generation(sessionId)
        val capture = TerminalCommandEventCapture()
        // 子流错误由 await 原样报告；不能先取消父 scope，再用 CancellationException 掩盖首错。
        val collection = async(start = CoroutineStart.UNDISPATCHED) {
            backend.events(sessionId, command, commandId)
                .filter { it.sessionId == sessionId && it.commandId == commandId }
                .transformWhile { event -> emit(event); !event.isCompleted }
                .collect { event ->
                    capture.accept(event)?.let { onChunk(it) }
                    if (event.isCompleted) onCompletion()
                }
        }
        try {
            val withinDeadline = if (timeoutMs == null) {
                collection.await()
                true
            } else {
                withTimeoutOrNull(timeoutMs) { collection.await(); true } ?: false
            }
            var cancellationContextPreserved = true
            var cancellationRecovered = false
            var cancellationCommandFound: Boolean? = null
            val completedAtDeadline = capture.snapshot().hasCompleted
            check(!withinDeadline || completedAtDeadline) { "Terminal event stream ended before command completion" }
            if (!withinDeadline && !completedAtDeadline) {
                // 超时只取消本 commandId，收束期间继续收集该命令的真实完成事件。
                val cancellation = backend.cancel(sessionId, commandId, CANCEL_SETTLE_MS)
                onCancellation(cancellation)
                cancellationCommandFound = cancellation.commandFound
                cancellationContextPreserved = cancellation.contextPreserved
                cancellationRecovered = cancellation.sessionRecovered
                withTimeoutOrNull(DRAIN_MS) { collection.await() }
            }
            collection.cancelAndJoin()
            val ready = backend.ensureReady(sessionId)
            val endingGeneration = backend.generation(sessionId)
            val generationChanged = startingGeneration != null && endingGeneration != null &&
                startingGeneration != endingGeneration
            val healthy = ready && backend.healthy(sessionId)
            val finalCapture = capture.snapshot()
            TerminalCommandCollection(
                capture = finalCapture,
                timedOut = shouldReportCommandTimeout(!withinDeadline, completedAtDeadline,
                    cancellationCommandFound, finalCapture.hasCompleted),
                sessionHealthy = healthy,
                sessionRecovered = healthy && (cancellationRecovered || generationChanged),
                contextPreserved = healthy && cancellationContextPreserved && !generationChanged,
            )
        } catch (failure: Throwable) {
            fun recordCleanup(cleanup: Throwable) {
                failure.addSuppressed(cleanup)
                // 协程调试栈恢复可能再次复制/解包同类型异常，保留原始 cause 上的清理事实。
                // 不沿任意跨类型 cause 改写底层错误，只处理同类型/同消息的恢复包装。
                var original = failure
                repeat(8) {
                    val cause = original.cause
                    if (cause != null && cause !== original && cause.javaClass == failure.javaClass &&
                        cause.message == failure.message) original = cause
                }
                if (original !== failure) original.addSuppressed(cleanup)
            }
            // 关闭/取消/消费者失败必须停止真实命令，不能只停止监听后留下后台副作用。
            // 先结束提交流，避免 cancel 早于尚在排队的提交而产生“未找到”竞态。
            withContext(NonCancellable) {
                try {
                    withTimeout(CLEANUP_MS) { collection.cancelAndJoin() }
                } catch (cleanup: Exception) { recordCleanup(cleanup) }
                if (!capture.snapshot().hasCompleted) {
                    try {
                        val stopped = withTimeout(CLEANUP_MS) {
                            backend.cancel(sessionId, commandId, CANCEL_SETTLE_MS)
                        }
                        onCancellation(stopped)
                        if (stopped.commandFound && !stopped.settled) {
                            recordCleanup(IllegalStateException("Terminal command cancellation did not settle"))
                        }
                    } catch (cleanup: Exception) { recordCleanup(cleanup) }
                }
            }
            throw failure
        } finally {
            withContext(NonCancellable) { collection.cancel() }
        }
    }
}
