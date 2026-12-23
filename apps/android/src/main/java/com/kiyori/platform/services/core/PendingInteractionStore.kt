package com.kiyori.platform.services.core

import com.kiyori.capability.engines.InteractionWriteState
import com.kiyori.capability.engines.PendingRequestRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PendingInteractionEntry(
    val chatId: String,
    val request: PendingRequestRef,
    val writeState: InteractionWriteState = InteractionWriteState.PENDING,
    val arrivalOrder: Long = 0L,
    val errorCode: String? = null,
) {
    val identityKey: String
        get() = "${request.sessionInstanceId}|${request.hostEpoch}|${request.threadId}|${request.turnId}|${request.rpcId}|${request.requestDigest}"
}

sealed interface InteractionEnqueueResult {
    data object Enqueued : InteractionEnqueueResult
    data object DuplicateIdempotent : InteractionEnqueueResult
    data class Conflict(val reason: String) : InteractionEnqueueResult
}

/**
 * Process-scoped queue & atomic write-state coordinator for pending protocol interactions per chat
 * (S05 / §5 / P02–P04).
 *
 * Guarantees:
 * - Keys every request by full identity `(sessionInstanceId, hostEpoch, threadId, turnId, rpcId, digest)`.
 * - Orders blocking requests before non-blocking ones, then FIFO arrival order (`1/2`, `2/2`).
 * - Prevents double-submit via atomic `PENDING -> WRITING -> WRITTEN / UNCERTAIN -> RESOLVED` claims.
 * - Clears all entries cleanly on turn terminal, session close, or account revocation.
 */
class PendingInteractionStore {
    private val lock = Any()
    private var seq = 0L
    private val _byChat = MutableStateFlow<Map<String, List<PendingInteractionEntry>>>(emptyMap())
    val byChat: StateFlow<Map<String, List<PendingInteractionEntry>>> = _byChat.asStateFlow()

    fun enqueue(chatId: String, request: PendingRequestRef): InteractionEnqueueResult {
        synchronized(lock) {
            val existingList = _byChat.value[chatId].orEmpty()
            val sameRpc = existingList.firstOrNull {
                it.request.rpcId == request.rpcId &&
                    it.request.hostEpoch == request.hostEpoch &&
                    it.request.sessionInstanceId == request.sessionInstanceId
            }
            if (sameRpc != null) {
                return if (sameRpc.request.requestDigest == request.requestDigest) {
                    InteractionEnqueueResult.DuplicateIdempotent
                } else {
                    InteractionEnqueueResult.Conflict("RPC_ID_DIGEST_CONFLICT")
                }
            }
            val entry = PendingInteractionEntry(
                chatId = chatId,
                request = request,
                writeState = InteractionWriteState.PENDING,
                arrivalOrder = ++seq,
            )
            val updated = (existingList + entry).sortedWith(
                compareByDescending<PendingInteractionEntry> { it.request.payload?.isBlocking != false }
                    .thenBy { it.arrivalOrder },
            )
            _byChat.update { it + (chatId to updated) }
            return InteractionEnqueueResult.Enqueued
        }
    }

    /** Atomically claims a PENDING request for writing (prevents double-click duplicate RPC replies). */
    fun claimForWrite(chatId: String, request: PendingRequestRef): Boolean {
        synchronized(lock) {
            val list = _byChat.value[chatId].orEmpty()
            val idx = list.indexOfFirst { it.request.matchesIdentity(request) }
            if (idx < 0) return false
            val target = list[idx]
            if (target.writeState != InteractionWriteState.PENDING) return false
            val next = list.toMutableList().apply {
                this[idx] = target.copy(writeState = InteractionWriteState.WRITING, errorCode = null)
            }
            _byChat.update { it + (chatId to next) }
            return true
        }
    }

    fun markWritten(chatId: String, request: PendingRequestRef) {
        synchronized(lock) {
            val list = _byChat.value[chatId].orEmpty()
            val next = list.filterNot { it.request.matchesIdentity(request) }
            if (next.isEmpty()) _byChat.update { it - chatId } else _byChat.update { it + (chatId to next) }
        }
    }

    fun markWriteUncertain(chatId: String, request: PendingRequestRef, errorCode: String) {
        synchronized(lock) {
            val list = _byChat.value[chatId].orEmpty()
            val idx = list.indexOfFirst { it.request.matchesIdentity(request) }
            if (idx < 0) return
            val next = list.toMutableList().apply {
                this[idx] = list[idx].copy(writeState = InteractionWriteState.UNCERTAIN, errorCode = errorCode)
            }
            _byChat.update { it + (chatId to next) }
        }
    }

    fun markResolvedByRpcId(chatId: String, hostEpoch: Long, rpcId: String) {
        synchronized(lock) {
            val list = _byChat.value[chatId].orEmpty()
            val next = list.filterNot { it.request.hostEpoch == hostEpoch && it.request.rpcId == rpcId }
            if (next.isEmpty()) _byChat.update { it - chatId } else _byChat.update { it + (chatId to next) }
        }
    }

    fun clearChat(chatId: String) {
        synchronized(lock) {
            _byChat.update { it - chatId }
        }
    }

    fun entriesForChat(chatId: String): List<PendingInteractionEntry> = _byChat.value[chatId].orEmpty()
}

private fun PendingRequestRef.matchesIdentity(other: PendingRequestRef): Boolean =
    hostEpoch == other.hostEpoch &&
        sessionInstanceId == other.sessionInstanceId &&
        threadId == other.threadId &&
        turnId == other.turnId &&
        rpcId == other.rpcId &&
        requestDigest == other.requestDigest
