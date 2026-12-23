package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.RunId

sealed interface TurnCorrelationOutcome {
    /** First authoritative channel (either `turn/start` RPC response or `turn/started` notification) bound [turnId]. */
    data class FirstBound(val turnId: String, val channel: String) : TurnCorrelationOutcome

    /** Second channel confirmed the exact same [turnId] (idempotent, no second Started event). */
    data class IdempotentMatch(val turnId: String) : TurnCorrelationOutcome

    /** Second channel returned a DIFFERENT turnId -> block further host tool side effects and require reconcile! */
    data class Conflict(val boundTurnId: String, val conflictingTurnId: String, val channel: String) : TurnCorrelationOutcome

    /** Terminal already reached before this late start confirmation arrived; never regress to RUNNING. */
    data class IgnoredAfterTerminal(val turnId: String) : TurnCorrelationOutcome

    /** Payload carried no valid turnId. */
    data object MissingTurnId : TurnCorrelationOutcome
}

/**
 * Dual-channel `turn/start` RPC response + `turn/started` notification correlator (§4.3 / J04).
 *
 * Guarantees:
 * - Whichever authoritative source delivers a valid `turnId` first atomically binds the run and
 *   triggers at most ONE `EngineEvent.Started` / `RUNNING` transition.
 * - The second channel with the same `turnId` is strictly idempotent.
 * - A contradictory `turnId` freezes `hasConflict = true` so subsequent host tool side effects are
 *   refused and the turn enters read-only reconciliation.
 * - If `turn/completed` arrives before the `turn/start` RPC reply returns, the late reply cannot
 *   regress the settled terminal state.
 */
class TurnStartCorrelator(
    val sessionInstanceId: String,
    val runId: RunId,
    val expectedThreadId: String,
) {
    private val lock = Any()
    private var boundTurnId: String? = null
    private var terminalReached: Boolean = false
    private var conflictDetected: Boolean = false
    private var conflictDetail: String? = null
    private val earlyBufferedNotifications = ArrayDeque<CodexInboundMessage.Notification>()

    fun currentTurnId(): String? = synchronized(lock) { boundTurnId }

    fun hasConflict(): Boolean = synchronized(lock) { conflictDetected }

    fun conflictReason(): String? = synchronized(lock) { conflictDetail }

    fun isTerminalReached(): Boolean = synchronized(lock) { terminalReached }

    fun onRpcStartResponse(rawTurnId: String?): TurnCorrelationOutcome =
        correlate(rawTurnId, channel = "rpc_response")

    fun onTurnStartedNotification(rawTurnId: String?): TurnCorrelationOutcome =
        correlate(rawTurnId, channel = "notification")

    private fun correlate(rawTurnId: String?, channel: String): TurnCorrelationOutcome {
        val turnId = rawTurnId?.trim()?.takeIf { it.isNotEmpty() } ?: return TurnCorrelationOutcome.MissingTurnId
        return synchronized(lock) {
            if (terminalReached) {
                return@synchronized TurnCorrelationOutcome.IgnoredAfterTerminal(turnId)
            }
            val existing = boundTurnId
            when {
                existing == null -> {
                    boundTurnId = turnId
                    TurnCorrelationOutcome.FirstBound(turnId, channel)
                }
                existing == turnId -> TurnCorrelationOutcome.IdempotentMatch(turnId)
                else -> {
                    conflictDetected = true
                    conflictDetail = "TURN_ID_CONFLICT:$channel"
                    TurnCorrelationOutcome.Conflict(existing, turnId, channel)
                }
            }
        }
    }

    /**
     * Buffers an early notification that arrived before turn ownership was confirmed (bounded to
     * [MAX_BUFFERED_EARLY_EVENTS] so memory is strictly capped and zero host side effects fire early).
     */
    fun bufferEarlyIfUnbound(notification: CodexInboundMessage.Notification): Boolean = synchronized(lock) {
        if (boundTurnId != null || terminalReached) return@synchronized false
        if (earlyBufferedNotifications.size >= MAX_BUFFERED_EARLY_EVENTS) {
            earlyBufferedNotifications.removeFirst()
        }
        earlyBufferedNotifications.addLast(notification)
        true
    }

    /** Drains any buffered early notifications immediately after `FirstBound`. */
    fun drainEarlyBuffered(): List<CodexInboundMessage.Notification> = synchronized(lock) {
        if (earlyBufferedNotifications.isEmpty()) return@synchronized emptyList()
        val copy = earlyBufferedNotifications.toList()
        earlyBufferedNotifications.clear()
        copy
    }

    fun markTerminalReached() {
        synchronized(lock) {
            terminalReached = true
            earlyBufferedNotifications.clear()
        }
    }

    companion object {
        const val MAX_BUFFERED_EARLY_EVENTS = 64
    }
}
