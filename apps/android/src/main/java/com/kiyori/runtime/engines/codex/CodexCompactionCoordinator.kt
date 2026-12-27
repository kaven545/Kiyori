package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineCompactionOrigin
import com.kiyori.capability.engines.EngineUsageReport
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

enum class CompactionPhase {
    IDLE,
    PREPARING,
    REQUESTING,
    COMPACTING,
    COMPLETED,
    REJECTED,
    FAILED,
    UNVERIFIED,
}

data class CompactionRecord(
    val chatId: String,
    val bindingId: String?,
    val operationId: String,
    val phase: CompactionPhase,
    val origin: EngineCompactionOrigin,
    val startedAtMillis: Long,
    val updatedAtMillis: Long,
    val detail: String? = null,
    val usageBefore: EngineUsageReport? = null,
    val usageAfter: EngineUsageReport? = null,
) {
    val isInFlight: Boolean
        get() = phase == CompactionPhase.PREPARING ||
            phase == CompactionPhase.REQUESTING ||
            phase == CompactionPhase.COMPACTING
}

sealed interface CompactionTransportOutcome {
    data class Completed(val itemId: String?, val summary: String?) : CompactionTransportOutcome
    data class Rejected(val code: String, val message: String) : CompactionTransportOutcome
    data class Failed(val code: String, val message: String) : CompactionTransportOutcome
    data class Unverified(val code: String, val message: String) : CompactionTransportOutcome
}

/** One listener per manual request. The peer reader and the request coroutine run independently. */
internal class CodexManualCompactionReceipt(
    private val threadId: String,
    private val timeoutMillis: Long = 90_000L,
) {
    private data class Event(val itemId: String?, val turnId: String?, val outcome: CompactionTransportOutcome?)

    private val terminal = CompletableDeferred<CompactionTransportOutcome>()
    private val restoredItems = mutableSetOf<String>()
    private val failedTurns = mutableSetOf<String>()
    private val early = mutableListOf<Event>()
    private var submitted = false
    private var accepted = false
    private var expectedItem: String? = null
    private var expectedTurn: String? = null

    private fun JSONObject.id(key: String) = (opt(key) as? String)?.takeIf { it.isNotBlank() }

    @Synchronized
    fun onNotification(notification: CodexInboundMessage.Notification) {
        if (terminal.isCompleted) return
        val params = notification.params
        val thread = params.id("threadId") ?: params.optJSONObject("thread")?.id("id")
        if (thread != threadId) return
        val turnId = params.id("turnId")
        val event = when (notification.method) {
            "item/started", "item/completed" -> {
                val item = params.optJSONObject("item") ?: return
                if (item.opt("type") != "contextCompaction") return
                val id = item.id("id") ?: return
                if (!submitted) {
                    restoredItems.add(id)
                    if (restoredItems.size > MAX_OBSERVATIONS) ambiguous()
                    return
                }
                if (id in restoredItems) return
                val outcome = if (notification.method == "item/completed") {
                    val status = item.optString("status").lowercase()
                    when {
                        status in failureStates || item.opt("success") == false ||
                            !item.isNull("error") || !item.isNull("failure") ->
                            CompactionTransportOutcome.Failed("COMPACTION_FAILED", "压缩执行失败")
                        // v2 contextCompaction may carry only type and id on item/completed.
                        (!item.has("status") || status == "completed") &&
                            (!item.has("success") || item.opt("success") == true) ->
                            CompactionTransportOutcome.Completed(id, "手动上下文压缩已完成，等待下一次统计")
                        else -> return
                    }
                } else null
                Event(id, turnId, outcome)
            }
            "turn/completed" -> {
                val turn = params.optJSONObject("turn") ?: return
                if (!submitted || turn.optString("status").lowercase() !in failureStates) return
                Event(null, turn.id("id") ?: turnId ?: return, null)
            }
            else -> return // thread/compacted cannot identify a manual v2 operation.
        }
        if (accepted) {
            consume(event)
        } else if (early.size < MAX_OBSERVATIONS) {
            early.add(event)
        } else {
            // Do not drop a possible identity or failure and later infer success.
            ambiguous()
        }
    }

    private fun ambiguous() {
        terminal.complete(CompactionTransportOutcome.Unverified("COMPACTION_AMBIGUOUS", "压缩通知无法关联，状态待核对"))
    }

    // Empty acknowledgements are normal. A matching start can disambiguate early terminals,
    // but two distinct candidates with no stronger evidence must not be resolved by arrival order.
    private fun consumeEarly() {
        val candidates = early.filter { event ->
            event.itemId != null && (expectedItem == null || event.itemId == expectedItem) &&
                (expectedTurn == null || event.turnId == expectedTurn || (event.turnId == null && expectedItem != null))
        }
        val starts = candidates.filter { it.outcome == null }
        val ids = starts.ifEmpty { candidates }.mapNotNull { it.itemId }.distinct()
        if (ids.size > 1) return ambiguous()
        // An empty acknowledgement plus a lone completion cannot distinguish a delayed
        // item from this request. Only a reply identity or a new start can bind success.
        if (expectedTurn != null || starts.isNotEmpty()) {
            expectedItem = expectedItem ?: ids.singleOrNull()
        }
        val turns = candidates.filter { it.itemId == expectedItem }.mapNotNull { it.turnId }.distinct()
        if (turns.size > 1) return ambiguous()
        expectedTurn = expectedTurn ?: turns.singleOrNull()
        early.forEach(::consume)
    }

    private fun consume(event: Event) {
        if (terminal.isCompleted) return
        if (event.itemId == null) {
            // A failed turn may arrive before a v2 item supplies the missing turn association.
            failedTurns.add(event.turnId ?: return)
            if (failedTurns.size > MAX_OBSERVATIONS) return ambiguous()
        } else {
            if (expectedItem != null && event.itemId != expectedItem) return
            if (expectedTurn != null && event.turnId != null && expectedTurn != event.turnId) return
            if (expectedTurn != null && event.turnId == null && expectedItem == null) return
            if (expectedItem == null && expectedTurn == null &&
                event.outcome is CompactionTransportOutcome.Completed
            ) return
            expectedItem = event.itemId
            expectedTurn = expectedTurn ?: event.turnId
        }
        if (expectedTurn?.let(failedTurns::contains) == true) {
            terminal.complete(CompactionTransportOutcome.Failed("COMPACTION_TURN_FAILED", "压缩回合失败"))
        } else {
            event.outcome?.let { terminal.complete(it) }
        }
    }

    @Synchronized
    fun onDisconnected() {
        terminal.complete(CompactionTransportOutcome.Unverified("COMPACTION_DISCONNECTED", "压缩连接断开，状态待核对"))
    }

    suspend fun submit(
        onAccepted: () -> Unit = {},
        start: suspend () -> JSONObject,
    ): CompactionTransportOutcome {
        synchronized(this) {
            check(!submitted)
            submitted = true
        }
        if (terminal.isCompleted) return terminal.await()
        val reply = try {
            start()
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            return CompactionTransportOutcome.Unverified("COMPACTION_TIMEOUT", "压缩请求超时，状态待核对")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: CodexRpcException) {
            return CompactionTransportOutcome.Rejected("COMPACTION_REJECTED", "压缩请求被拒绝（${error.code}）")
        } catch (_: Exception) {
            // The peer fails pending calls before its asynchronous disconnect callback runs.
            return CompactionTransportOutcome.Unverified("COMPACTION_DISCONNECTED", "压缩应答中断，状态待核对")
        }
        synchronized(this) {
            val replyThread = reply.id("threadId") ?: reply.optJSONObject("thread")?.id("id")
            if (replyThread != null && replyThread != threadId) {
                return CompactionTransportOutcome.Unverified("COMPACTION_THREAD_MISMATCH", "压缩应答线程不匹配")
            }
            expectedItem = reply.id("itemId") ?: reply.optJSONObject("item")?.id("id")
            expectedTurn = reply.id("turnId") ?: reply.optJSONObject("turn")?.id("id")
            accepted = true
            consumeEarly()
            early.clear()
        }
        if (!terminal.isCompleted) onAccepted()
        return withTimeoutOrNull(timeoutMillis) { terminal.await() }
            ?: CompactionTransportOutcome.Unverified("COMPACTION_TIMEOUT", "等待压缩完成超时，状态待核对")
    }

    private companion object {
        const val MAX_OBSERVATIONS = 32
        val failureStates = setOf("failed", "error", "declined", "cancelled", "canceled", "interrupted")
    }
}

/**
 * Deterministic state machine for manual & automatic Codex thread compaction.
 *
 * Guarantees:
 * - Single shared `canCompact` rule across top bar, statistics sheet, workbench, and `/compact`.
 * - Per-binding mutual exclusion so double-clicks never launch two concurrent compactions.
 * - Never treats an empty `thread/compact/start` RPC reply as completed: waits for matching
 *   v2 `contextCompaction` terminal item or marks `UNVERIFIED` on disconnect/timeout.
 * - Preserves manual vs auto trigger provenance and marks prior usage as pre-compaction.
 */
class CodexCompactionCoordinator(
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val bindingLocks = ConcurrentHashMap<String, Mutex>()
    private val _stateByChat = MutableStateFlow<Map<String, CompactionRecord>>(emptyMap())
    val stateByChat: StateFlow<Map<String, CompactionRecord>> = _stateByChat.asStateFlow()

    fun currentRecord(chatId: String): CompactionRecord? = _stateByChat.value[chatId]

    fun canCompact(
        chatId: String,
        hasBoundThread: Boolean,
        hasValidGrantAndRuntime: Boolean,
        isGeneratingOrQueued: Boolean,
        hasPendingApproval: Boolean,
    ): Boolean {
        if (!hasBoundThread || !hasValidGrantAndRuntime || isGeneratingOrQueued || hasPendingApproval) {
            return false
        }
        val current = _stateByChat.value[chatId]
        return current == null || !current.isInFlight
    }

    suspend fun requestManualCompaction(
        chatId: String,
        bindingId: BindingId,
        usageBefore: EngineUsageReport?,
        execute: suspend (
            operationId: String,
            onPhase: (CompactionPhase, String?) -> Unit,
        ) -> CompactionTransportOutcome,
        onCompleted: suspend (EngineCompactionOrigin, Long) -> Unit = { _, _ -> },
    ): CompactionRecord {
        val mutex = bindingLocks.computeIfAbsent(bindingId.value) { Mutex() }
        if (!mutex.tryLock()) {
            return CompactionRecord(
                chatId = chatId,
                bindingId = bindingId.value,
                operationId = "busy",
                phase = CompactionPhase.REJECTED,
                origin = EngineCompactionOrigin.MANUAL,
                startedAtMillis = clockMillis(),
                updatedAtMillis = clockMillis(),
                detail = "已有压缩任务正在进行中",
            )
        }
        val opId = "cmp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val started = clockMillis()
        val initial = CompactionRecord(
            chatId = chatId,
            bindingId = bindingId.value,
            operationId = opId,
            phase = CompactionPhase.PREPARING,
            origin = EngineCompactionOrigin.MANUAL,
            startedAtMillis = started,
            updatedAtMillis = started,
            detail = "正在连接并恢复线程…",
            usageBefore = usageBefore,
        )
        fun publish(phase: CompactionPhase, detail: String?): CompactionRecord {
            while (true) {
                val state = _stateByChat.value
                val current = state[chatId]
                if (current?.operationId != opId || current.bindingId != bindingId.value || !current.isInFlight) {
                    // A new binding or an observed operation owns this chat now. Never mark its usage.
                    return initial.copy(
                        phase = CompactionPhase.UNVERIFIED,
                        updatedAtMillis = clockMillis(),
                        detail = "压缩记录已变更，状态待核对",
                    )
                }
                if (phase == CompactionPhase.REQUESTING && current.phase != CompactionPhase.PREPARING) return current
                val next = current.copy(phase = phase, detail = detail, updatedAtMillis = clockMillis())
                if (_stateByChat.compareAndSet(state, state + (chatId to next))) return next
            }
        }

        return try {
            _stateByChat.update { it + (chatId to initial) }
            val outcome = execute(opId) { phase, detail ->
                if (phase == CompactionPhase.REQUESTING || phase == CompactionPhase.COMPACTING) {
                    publish(phase, detail)
                }
            }
            currentCoroutineContext().ensureActive()
            when (outcome) {
                is CompactionTransportOutcome.Completed -> {
                    if (outcome.itemId.isNullOrBlank()) {
                        return publish(CompactionPhase.UNVERIFIED, "缺少压缩项目标识，状态待核对")
                    }
                    // Claim the terminal transition before any suspending side effect or late phase.
                    val done = publish(
                        CompactionPhase.COMPLETED,
                        outcome.summary?.takeIf { it.isNotBlank() } ?: "上下文压缩已完成，等待下一次统计",
                    )
                    if (done.phase == CompactionPhase.COMPLETED) {
                        try {
                            onCompleted(EngineCompactionOrigin.MANUAL, done.updatedAtMillis)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            // A local usage write cannot invalidate the confirmed remote result.
                            val warning = done.copy(detail = "上下文压缩已完成，本地用量标记待核对")
                            _stateByChat.update { if (it[chatId] == done) it + (chatId to warning) else it }
                            return warning
                        }
                    }
                    done
                }
                is CompactionTransportOutcome.Rejected ->
                    publish(CompactionPhase.REJECTED, "${outcome.code}: ${outcome.message}")
                is CompactionTransportOutcome.Failed ->
                    publish(CompactionPhase.FAILED, "${outcome.code}: ${outcome.message}")
                is CompactionTransportOutcome.Unverified ->
                    publish(CompactionPhase.UNVERIFIED, "${outcome.code}: ${outcome.message}")
            }
        } catch (cancel: CancellationException) {
            publish(CompactionPhase.UNVERIFIED, "压缩任务已中断，状态待核对")
            throw cancel
        } catch (error: Throwable) {
            publish(CompactionPhase.FAILED, error.message ?: error.javaClass.simpleName)
        } finally {
            mutex.unlock()
        }
    }

    fun recordObservedAutoCompaction(
        chatId: String,
        bindingId: String?,
        origin: EngineCompactionOrigin,
        summary: String?,
        usageBefore: EngineUsageReport?,
    ) {
        val now = clockMillis()
        val rec = CompactionRecord(
            chatId = chatId,
            bindingId = bindingId,
            operationId = "obs_$now",
            phase = CompactionPhase.COMPLETED,
            origin = origin,
            startedAtMillis = now,
            updatedAtMillis = now,
            detail = summary?.takeIf { it.isNotBlank() } ?: when (origin) {
                EngineCompactionOrigin.AUTO -> "引擎自动压缩已完成"
                EngineCompactionOrigin.MANUAL -> "手动压缩已完成"
                EngineCompactionOrigin.UNKNOWN -> "上下文压缩已完成"
            },
            usageBefore = usageBefore,
        )
        _stateByChat.update { it + (chatId to rec) }
    }

    fun recordPostCompactionUsage(chatId: String, usage: EngineUsageReport) {
        _stateByChat.update { map ->
            val current = map[chatId] ?: return@update map
            if (current.phase == CompactionPhase.COMPLETED && current.usageAfter == null) {
                map + (chatId to current.copy(usageAfter = usage, updatedAtMillis = clockMillis()))
            } else {
                map
            }
        }
    }
}
