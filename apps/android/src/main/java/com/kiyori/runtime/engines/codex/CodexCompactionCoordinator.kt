package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineCompactionOrigin
import com.kiyori.capability.engines.EngineUsageReport
import com.kiyori.capability.engines.FundingRef
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
            return _stateByChat.value[chatId] ?: CompactionRecord(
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
        fun publish(phase: CompactionPhase, detail: String? = null): CompactionRecord {
            val rec = CompactionRecord(
                chatId = chatId,
                bindingId = bindingId.value,
                operationId = opId,
                phase = phase,
                origin = EngineCompactionOrigin.MANUAL,
                startedAtMillis = started,
                updatedAtMillis = clockMillis(),
                detail = detail,
                usageBefore = usageBefore,
            )
            _stateByChat.update { it + (chatId to rec) }
            return rec
        }

        return try {
            publish(CompactionPhase.PREPARING, "正在连接并恢复线程…")
            val outcome = execute(opId) { phase, detail ->
                publish(phase, detail)
            }
            when (outcome) {
                is CompactionTransportOutcome.Completed -> {
                    val doneAt = clockMillis()
                    runCatching { onCompleted(EngineCompactionOrigin.MANUAL, doneAt) }
                    publish(
                        CompactionPhase.COMPLETED,
                        outcome.summary?.takeIf { it.isNotBlank() } ?: "上下文压缩已完成，等待下一次统计",
                    )
                }
                is CompactionTransportOutcome.Rejected ->
                    publish(CompactionPhase.REJECTED, "${outcome.code}: ${outcome.message}")
                is CompactionTransportOutcome.Failed ->
                    publish(CompactionPhase.FAILED, "${outcome.code}: ${outcome.message}")
                is CompactionTransportOutcome.Unverified ->
                    publish(CompactionPhase.UNVERIFIED, "${outcome.code}: ${outcome.message}")
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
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
