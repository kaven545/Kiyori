package com.kiyori.runtime.api.chat.llmprovider

internal data class DeepSeekWebSearchRequestSnapshot(
    val phase: DeepSeekWebSearchRequestPhase,
    val submissionState: DeepSeekWebSearchSubmissionState,
    val attempts: Int,
    val cancelOwner: String?,
    val elapsedMs: Long,
    val configuredTimeoutMs: Long?,
    val httpElapsedMs: Long?,
    val retryWaitMs: Long,
    val providerRequestId: String?,
)

internal data class DeepSeekWebSearchRequestSettlement(
    val outcome: DeepSeekWebSearchTerminalOutcome,
    val cancelOwner: String?,
    val cancelReason: String?,
    val snapshot: DeepSeekWebSearchRequestSnapshot,
) {
    fun cancellationException(): DeepSeekWebSearchException =
        DeepSeekWebSearchException(
            code = DeepSeekWebSearchErrorCode.REQUEST_CANCELLED,
            message = cancelReason ?: "DeepSeek Search request was cancelled.",
            attempts = snapshot.attempts,
            retryWaitMs = snapshot.retryWaitMs,
            phase = snapshot.phase.wireValue,
            cancelOwner = cancelOwner,
            submissionState = snapshot.submissionState.wireValue,
            elapsedMs = snapshot.elapsedMs,
            configuredTimeoutMs = snapshot.configuredTimeoutMs,
            providerRequestId = snapshot.providerRequestId,
        )
}

/**
 * Owns one DeepSeek Search request's observable phase and atomic terminal outcome.
 *
 * Cancellation and worker completion must settle through this single owner. That keeps an
 * explicit cancel racing a successful response from delivering two different callback results.
 */
internal class DeepSeekWebSearchRequestLifecycle(
    val requestId: String,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private enum class State {
        ACTIVE,
        CANCEL_REQUESTED,
        TERMINAL,
    }

    private val lock = Any()
    private val startedAtNs = nanoTime()
    private var state = State.ACTIVE
    private var phase = DeepSeekWebSearchRequestPhase.CREATED
    private var submissionState = DeepSeekWebSearchSubmissionState.NOT_SENT
    private var attempts = 0
    private var retryWaitMs = 0L
    private var httpElapsedMs: Long? = null
    private var providerRequestId: String? = null
    private var configuredTimeoutMs: Long? = null
    private var cancelOwner: String? = null
    private var cancelReason: String? = null
    private var terminalAtNs: Long? = null

    fun configureHttpTimeout(timeoutMs: Long) {
        synchronized(lock) {
            configuredTimeoutMs = timeoutMs
        }
    }

    fun markPhase(nextPhase: DeepSeekWebSearchRequestPhase) {
        synchronized(lock) {
            if (state != State.TERMINAL) {
                phase = nextPhase
            }
        }
    }

    fun markAttemptStarted(attempt: Int) {
        synchronized(lock) {
            if (state == State.TERMINAL) return
            attempts = maxOf(attempts, attempt)
            submissionState = DeepSeekWebSearchSubmissionState.SUBMISSION_UNKNOWN
            phase = DeepSeekWebSearchRequestPhase.WAITING_RESPONSE
        }
    }

    fun recordHttpElapsed(elapsedMs: Long) {
        synchronized(lock) {
            httpElapsedMs = (httpElapsedMs ?: 0L) + elapsedMs.coerceAtLeast(0L)
        }
    }

    fun markRetryWait(waitMs: Long) {
        synchronized(lock) {
            if (state == State.TERMINAL) return
            retryWaitMs += waitMs.coerceAtLeast(0L)
            phase = DeepSeekWebSearchRequestPhase.RETRY_WAIT
        }
    }

    fun markResponseReceived(nextProviderRequestId: String?) {
        synchronized(lock) {
            if (state == State.TERMINAL) return
            submissionState = DeepSeekWebSearchSubmissionState.RESPONSE_STARTED
            if (!nextProviderRequestId.isNullOrBlank()) {
                providerRequestId = nextProviderRequestId
            }
        }
    }

    fun requestCancellation(
        owner: DeepSeekWebSearchCancellationOwner,
        reason: String,
    ): Boolean {
        synchronized(lock) {
            if (state != State.ACTIVE) return false
            state = State.CANCEL_REQUESTED
            cancelOwner = owner.wireValue
            cancelReason = reason
            return true
        }
    }

    fun isCancellationRequested(): Boolean =
        synchronized(lock) { state == State.CANCEL_REQUESTED }

    fun settle(proposedOutcome: DeepSeekWebSearchTerminalOutcome): DeepSeekWebSearchRequestSettlement? {
        synchronized(lock) {
            if (state == State.TERMINAL) return null
            val outcome =
                if (state == State.CANCEL_REQUESTED) {
                    DeepSeekWebSearchTerminalOutcome.CANCELLED
                } else {
                    proposedOutcome
                }
            state = State.TERMINAL
            phase = DeepSeekWebSearchRequestPhase.TERMINAL
            terminalAtNs = nanoTime()
            return DeepSeekWebSearchRequestSettlement(
                outcome = outcome,
                cancelOwner = cancelOwner,
                cancelReason = cancelReason,
                snapshot = snapshotLocked(),
            )
        }
    }

    fun snapshot(): DeepSeekWebSearchRequestSnapshot =
        synchronized(lock) { snapshotLocked() }

    fun executionDiagnostics(): DeepSeekWebSearchExecutionDiagnostics {
        val snapshot = snapshot()
        return DeepSeekWebSearchExecutionDiagnostics(
            totalElapsedMs = snapshot.elapsedMs,
            attempts = snapshot.attempts,
            httpElapsedMs = snapshot.httpElapsedMs,
            retryWaitMs = snapshot.retryWaitMs,
            submissionState = snapshot.submissionState,
            providerRequestId = snapshot.providerRequestId,
        )
    }

    private fun snapshotLocked(): DeepSeekWebSearchRequestSnapshot {
        val endNs = terminalAtNs ?: nanoTime()
        return DeepSeekWebSearchRequestSnapshot(
            phase = phase,
            submissionState = submissionState,
            attempts = attempts,
            cancelOwner = cancelOwner,
            elapsedMs = ((endNs - startedAtNs).coerceAtLeast(0L)) / 1_000_000L,
            configuredTimeoutMs = configuredTimeoutMs,
            httpElapsedMs = httpElapsedMs,
            retryWaitMs = retryWaitMs,
            providerRequestId = providerRequestId,
        )
    }
}
