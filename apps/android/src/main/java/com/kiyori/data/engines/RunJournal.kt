package com.kiyori.data.engines

import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.LocalRunLink

sealed interface RunJournalTransition {
    data object Applied : RunJournalTransition
    data object IdempotentMatch : RunJournalTransition
    data class Conflict(val actualPhase: String?, val reason: String) : RunJournalTransition
}

/**
 * Coordinates durable Room run projections ([EngineRunRepository]) and encrypted local link
 * mappings ([LocalEngineLinkStore]) across recoverable boundaries (R01, R02, R05, G2).
 *
 * Never duplicates message prose; keeps secrets/remote refs strictly in [LocalEngineLinkStore].
 */
class RunJournal(
    private val runRepository: EngineRunRepository,
    private val localLinkStore: LocalEngineLinkStore,
) {
    /**
     * R01: Persists the encrypted local run link with the real [hostEpoch] BEFORE transitioning
     * Room to `START_INTENT`. If either step fails, refuses dispatch so no un-tracked billable
     * request is ever sent.
     */
    suspend fun recordStartIntent(
        runId: RunId,
        bindingId: BindingId,
        hostEpoch: Long,
        remoteThreadId: String?,
        inputDigest: String,
    ): RunJournalTransition {
        val linkSaved = runCatching {
            localLinkStore.saveRunLink(
                LocalRunLink(
                    runId = runId.value,
                    bindingId = bindingId.value,
                    restoreGeneration = localLinkStore.currentRestoreGeneration(),
                    hostEpoch = hostEpoch,
                    remoteThreadId = remoteThreadId,
                    remoteTurnId = null,
                    inputDigest = inputDigest,
                ),
            )
            true
        }.getOrDefault(false)
        if (!linkSaved) {
            return RunJournalTransition.Conflict(null, "LOCAL_LINK_WRITE_FAILED")
        }
        val transitioned = runRepository.markStartIntent(
            runId = runId,
            bindingId = bindingId,
            hostEpoch = hostEpoch,
            remoteThreadId = remoteThreadId,
            inputDigest = inputDigest,
        )
        if (transitioned) return RunJournalTransition.Applied
        val existing = runRepository.getRun(runId)
        val existingLink = localLinkStore.readRunLink(runId)
        if (existing?.phase == EngineRunPhase.START_INTENT.name &&
            existing.bindingId == bindingId.value &&
            existingLink?.inputDigest == inputDigest
        ) {
            return RunJournalTransition.IdempotentMatch
        }
        return RunJournalTransition.Conflict(existing?.phase, "START_INTENT_CAS_FAILED")
    }

    /**
     * R02: Captures expected phase before CAS; never performs bogus `RUNNING -> RUNNING` updates.
     * On CAS miss, reads back both Room and the encrypted local link and treats as idempotent
     * ONLY when `(runId, bindingId, remoteThreadId, remoteTurnId)` match exactly.
     */
    suspend fun markRunningVerified(
        runId: RunId,
        bindingId: BindingId,
        remoteThreadId: String,
        remoteTurnId: String,
        hostEpoch: Long,
    ): RunJournalTransition {
        if (remoteThreadId.isBlank() || remoteTurnId.isBlank()) {
            return RunJournalTransition.Conflict(null, "MISSING_REMOTE_IDS")
        }
        val prevLink = localLinkStore.readRunLink(runId)
            ?: return RunJournalTransition.Conflict(null, "MISSING_LOCAL_RUN_LINK")

        val linkUpdated = runCatching {
            localLinkStore.saveRunLink(
                prevLink.copy(
                    hostEpoch = hostEpoch,
                    remoteThreadId = remoteThreadId,
                    remoteTurnId = remoteTurnId,
                ),
            )
            true
        }.getOrDefault(false)
        if (!linkUpdated) {
            return RunJournalTransition.Conflict(null, "LOCAL_LINK_UPDATE_FAILED")
        }

        val ok = runRepository.markRunning(
            runId = runId,
            remoteThreadId = remoteThreadId,
            remoteTurnId = remoteTurnId,
            hostEpoch = hostEpoch,
        )
        if (ok) return RunJournalTransition.Applied

        val current = runRepository.getRun(runId)
        val currentLink = localLinkStore.readRunLink(runId)
        if (current != null &&
            current.phase == EngineRunPhase.RUNNING.name &&
            current.bindingId == bindingId.value &&
            currentLink?.remoteThreadId == remoteThreadId &&
            currentLink.remoteTurnId == remoteTurnId
        ) {
            return RunJournalTransition.IdempotentMatch
        }
        return RunJournalTransition.Conflict(current?.phase, "MARK_RUNNING_CAS_CONFLICT")
    }

    /**
     * Settles a run into a terminal phase with CAS + idempotent read-back.
     * Never allows a settled terminal phase to regress.
     */
    suspend fun settleTerminal(
        runId: RunId,
        expectedPhase: EngineRunPhase,
        nextPhase: EngineRunPhase,
        terminalCode: String? = null,
        messageTimestamp: Long? = null,
    ): RunJournalTransition {
        require(nextPhase.isTerminal) { "Expected terminal phase, got $nextPhase" }
        val ok = runRepository.transitionPhase(
            runId = runId,
            expectedPhase = expectedPhase,
            nextPhase = nextPhase,
            terminalCode = terminalCode,
            messageTimestamp = messageTimestamp,
        )
        if (ok) return RunJournalTransition.Applied
        val existing = runRepository.getRun(runId)
            ?: return RunJournalTransition.Conflict(null, "RUN_NOT_FOUND")
        if (existing.phase == nextPhase.name) {
            return RunJournalTransition.IdempotentMatch
        }
        // If current phase in DB is still non-terminal (e.g., WAITING_APPROVAL -> COMPLETED),
        // retry CAS once from the observed non-terminal phase.
        val observed = runCatching { EngineRunPhase.valueOf(existing.phase) }.getOrNull()
        if (observed != null && (!observed.isTerminal || observed == EngineRunPhase.UNCERTAIN)) {
            val retried = runRepository.transitionPhase(
                runId = runId,
                expectedPhase = observed,
                nextPhase = nextPhase,
                terminalCode = terminalCode,
                messageTimestamp = messageTimestamp,
            )
            if (retried) return RunJournalTransition.Applied
        }
        val reread = runRepository.getRun(runId)
        return if (reread?.phase == nextPhase.name) {
            RunJournalTransition.IdempotentMatch
        } else {
            RunJournalTransition.Conflict(reread?.phase, "TERMINAL_CAS_CONFLICT")
        }
    }

    /**
     * R05: Returns all runs needing reconciliation grouped by binding and ordered oldest-first
     * within each binding so a stuck recent `UNCERTAIN` run never starves older runs.
     */
    suspend fun getOrderedRunsNeedingReconciliation(): List<EngineRunEntity> =
        runRepository.getRunsNeedingReconciliation()
            .sortedWith(compareBy<EngineRunEntity>({ it.bindingId }, { it.createdAt }, { it.runId }))

    fun readRunLink(runId: RunId): LocalRunLink? = localLinkStore.readRunLink(runId)
}
