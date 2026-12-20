package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.platform.util.stream.SharedStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred

/**
 * Authoritative handle representing a single admitted chat turn (R2-15 / R3-08).
 *
 * Callers (such as WebChat HTTP SSE) consume ONLY the stream, turnId, terminal state, and
 * immutable final assistant message snapshot bound to their own receipt, never guessing ownership
 * from global "current stream changed", global processing state, or "latest AI message in chat"
 * queries that can collide with a subsequent turn.
 */
class ChatTurnSubmissionReceipt(
    val submissionId: String,
    val chatId: String,
    val turnId: Long,
    val streamDeferred: CompletableDeferred<SharedStream<String>?> = CompletableDeferred(),
    val finalAssistantMessageDeferred: CompletableDeferred<ChatMessage?> = CompletableDeferred(),
    val terminalStateDeferred: CompletableDeferred<InputProcessingState> = CompletableDeferred()
) {
    fun publishStream(stream: SharedStream<String>) {
        streamDeferred.complete(stream)
    }

    /**
     * Publishes the immutable persisted assistant message snapshot owned by this turn BEFORE the
     * chat turn slot is released to any subsequent turn (R3-08).
     */
    fun publishFinalAssistantMessage(message: ChatMessage?) {
        finalAssistantMessageDeferred.complete(message?.copy(contentStream = null))
    }

    fun completeTerminal(
        state: InputProcessingState,
        finalMessage: ChatMessage? = null
    ) {
        if (!streamDeferred.isCompleted) {
            streamDeferred.complete(null)
        }
        if (finalMessage != null) {
            finalAssistantMessageDeferred.complete(finalMessage.copy(contentStream = null))
        } else if (!finalAssistantMessageDeferred.isCompleted) {
            finalAssistantMessageDeferred.complete(null)
        }
        terminalStateDeferred.complete(state)
    }
}

sealed class ChatTurnSubmissionResult {
    data class Accepted(val receipt: ChatTurnSubmissionReceipt) : ChatTurnSubmissionResult()
    data class Busy(val chatId: String, val activeTurnId: Long) : ChatTurnSubmissionResult()
    data class Rejected(val chatId: String, val reason: String) : ChatTurnSubmissionResult()
}

/**
 * Sole per-chat atomic admission lock & turn-receipt coordinator used by [MessageProcessingDelegate]
 * (R2-15 / R3-08).
 *
 * Guarantees that under concurrent submissions for the same [chatId]:
 * - At most one submission is admitted; all concurrent contenders receive [ChatTurnSubmissionResult.Busy].
 * - Cancellation and terminal release require an exact `(chatId, turnId)` match, so a stale or
 *   rejected caller can never read or cancel another caller's turn.
 */
class ChatTurnAdmissionCoordinator {
    private enum class Phase { RUNNING, CANCELLING, RELEASING }

    private class Slot {
        var sequence = 0L
        var phase = Phase.RUNNING
        @Volatile
        var activeReceipt: ChatTurnSubmissionReceipt? = null
    }

    private val slots = ConcurrentHashMap<String, Slot>()

    private fun slotFor(chatId: String): Slot = slots.computeIfAbsent(chatId) { Slot() }

    /** 在同一临界区绑定 Job。取消不能在已受理但还没有 Job 的窗口中提前释放回合。 */
    fun tryAdmit(
        chatId: String,
        bindRuntime: (ChatTurnSubmissionReceipt) -> Unit = {},
    ): ChatTurnSubmissionResult {
        val slot = slotFor(chatId)
        val (failedReceipt, failure) = synchronized(slot) {
            val current = slot.activeReceipt
            if (current != null) {
                return ChatTurnSubmissionResult.Busy(chatId, current.turnId)
            }
            val receipt = ChatTurnSubmissionReceipt(
                submissionId = UUID.randomUUID().toString(),
                chatId = chatId,
                turnId = ++slot.sequence
            )
            slot.phase = Phase.RUNNING
            slot.activeReceipt = receipt
            try {
                bindRuntime(receipt)
                return ChatTurnSubmissionResult.Accepted(receipt)
            } catch (error: Throwable) {
                // 同步完成回调可能已经释放旧回合，甚至受理了下一轮。只撤回自己的绑定。
                if (slot.activeReceipt === receipt) slot.activeReceipt = null
                receipt to error
            }
        }
        // activeReceipt 可在绑定期间被无锁读取。清空槽位后仍须唤醒已取得回执的等待者；
        // 完成 Deferred 可能同步触发下一次发送，不能持有 slot 锁。
        failedReceipt.completeTerminal(InputProcessingState.Error("对话回合启动失败"))
        throw failure
    }

    /** 一旦取消接管，发送 Job 的 finally 不能先于 join 和部分消息持久化解除准入。 */
    fun beginCancellation(chatId: String, expectedTurnId: Long?): ChatTurnSubmissionReceipt? {
        val slot = slots[chatId] ?: return null
        synchronized(slot) {
            val receipt = slot.activeReceipt ?: return null
            if (slot.phase != Phase.RUNNING ||
                (expectedTurnId != null && expectedTurnId != receipt.turnId)
            ) return null
            slot.phase = Phase.CANCELLING
            return receipt
        }
    }

    fun releaseIfMatches(
        chatId: String,
        turnId: Long,
        finalState: InputProcessingState,
        finalMessage: ChatMessage? = null,
        fromCancellation: Boolean = false,
        beforeRelease: () -> Unit = {},
    ): Boolean {
        val slot = slots[chatId] ?: return false
        val released = synchronized(slot) {
            val current = slot.activeReceipt ?: return false
            val expectedPhase = if (fromCancellation) Phase.CANCELLING else Phase.RUNNING
            if (current.turnId != turnId || slot.phase != expectedPhase) return false
            slot.phase = Phase.RELEASING
            current
        }
        // 清理可触发观察者，不能持锁回调。此时旧回执仍在槽中，下一轮不能提前复用运行态。
        try {
            beforeRelease()
        } finally {
            synchronized(slot) { slot.activeReceipt = null }
            released.completeTerminal(finalState, finalMessage)
        }
        return true
    }

    /** 只允许当前代际同步发布状态，防止旧收集器在取消后更新新回合。 */
    fun publishIfRunning(receipt: ChatTurnSubmissionReceipt, publish: () -> Unit): Boolean {
        val slot = slots[receipt.chatId] ?: return false
        synchronized(slot) {
            if (slot.activeReceipt !== receipt || slot.phase != Phase.RUNNING) return false
            publish()
            return true
        }
    }

    fun activeReceipt(chatId: String): ChatTurnSubmissionReceipt? {
        // 无锁 volatile 读取：避免跨模块只读查询与 tryAdmit/releaseIfMatches 的 slot 临界区形成锁序倒置死锁。
        return slots[chatId]?.activeReceipt
    }
}
