package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.platform.util.stream.SharedStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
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
internal class ChatTurnAdmissionCoordinator {
    private data class Slot(
        val lock: Any = Any(),
        val sequence: AtomicLong = AtomicLong(0L),
        @Volatile var activeReceipt: ChatTurnSubmissionReceipt? = null
    )

    private val slots = ConcurrentHashMap<String, Slot>()

    private fun slotFor(chatId: String): Slot = slots.computeIfAbsent(chatId) { Slot() }

    fun tryAdmit(chatId: String): ChatTurnSubmissionResult {
        val slot = slotFor(chatId)
        synchronized(slot.lock) {
            val current = slot.activeReceipt
            if (current != null) {
                return ChatTurnSubmissionResult.Busy(chatId, current.turnId)
            }
            val turnId = slot.sequence.incrementAndGet()
            val receipt = ChatTurnSubmissionReceipt(
                submissionId = UUID.randomUUID().toString(),
                chatId = chatId,
                turnId = turnId
            )
            slot.activeReceipt = receipt
            return ChatTurnSubmissionResult.Accepted(receipt)
        }
    }

    fun nextTurnSequence(chatId: String): Long = slotFor(chatId).sequence.incrementAndGet()

    fun releaseIfMatches(
        chatId: String,
        turnId: Long,
        finalState: InputProcessingState,
        finalMessage: ChatMessage? = null
    ): Boolean {
        val slot = slotFor(chatId)
        val released = synchronized(slot.lock) {
            val current = slot.activeReceipt
            if (current != null && current.turnId == turnId) {
                slot.activeReceipt = null
                current
            } else {
                null
            }
        }
        released?.completeTerminal(finalState, finalMessage)
        return released != null
    }

    fun activeReceipt(chatId: String): ChatTurnSubmissionReceipt? = slotFor(chatId).activeReceipt
}
