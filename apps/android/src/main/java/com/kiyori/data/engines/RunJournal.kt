package com.kiyori.data.engines

import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.LocalRunLink
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface RunJournalTransition {
    data object Applied : RunJournalTransition
    data object IdempotentMatch : RunJournalTransition
    data class Conflict(val actualPhase: String?, val reason: String) : RunJournalTransition
}

/**
 * Sole two-phase coordinator of durable Room run projections ([EngineRunRepository]) and
 * encrypted device-local link mappings ([LocalEngineLinkStore]) (S06 / §4.2 #2–#5 / J01–J03).
 *
 * Strict invariants:
 * - Per-run serialization via [Mutex]: always reads current Room + local link state FIRST and
 *   validates invariants BEFORE writing any candidate file (never overwrites an existing mapping
 *   before checking for conflict!).
 * - Two-phase commit: stage candidate -> Room CAS with commit pointer -> promote candidate.
 *   Never double-writes `LocalRunLink` inside `EngineRunRepository`.
 * - Non-null remoteThreadId / remoteTurnId are write-once immutable: identical replay is
 *   [RunJournalTransition.IdempotentMatch], conflicting value preserves original mapping and
 *   returns [RunJournalTransition.Conflict].
 * - Settled definitive terminal phases (`COMPLETED`, `FAILED`, `INTERRUPTED`) can NEVER be
 *   overwritten. `UNCERTAIN` may advance at most once to a definitive terminal phase when
 *   [allowUncertainUpgrade] is explicitly true (manual reconcile).
 */
class RunJournal(
    private val runRepository: EngineRunRepository,
    private val localLinkStore: LocalEngineLinkStore,
) {
    private val runLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(runId: RunId): Mutex = runLocks.computeIfAbsent(runId.value) { Mutex() }

    /**
     * J01/J03: Persists the staged local run link with real handshake [hostEpoch] and separate
     * [policyRevision] BEFORE transitioning Room to `START_INTENT`. If either step fails,
     * discards the candidate and refuses dispatch so no un-tracked billable request is sent.
     */
    suspend fun recordStartIntent(
        runId: RunId,
        bindingId: BindingId,
        hostEpoch: Long,
        remoteThreadId: String?,
        inputDigest: String,
        policyRevision: Long = 1L,
        sessionInstanceId: String? = null,
    ): RunJournalTransition = lockFor(runId).withLock {
        val currentGen = localLinkStore.currentRestoreGeneration()
        val existingRun = runRepository.getRun(runId)
        val existingLink = localLinkStore.readRunLink(runId, existingRun?.localCommitId)

        if (existingRun == null) {
            return@withLock RunJournalTransition.Conflict(null, "RUN_NOT_FOUND")
        }
        if (existingRun.bindingId != bindingId.value) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "BINDING_MISMATCH")
        }

        // Check idempotency or conflict BEFORE mutating any file!
        if (existingRun.phase != EngineRunPhase.PREPARED.name) {
            if (existingRun.phase == EngineRunPhase.START_INTENT.name &&
                existingLink != null &&
                existingLink.bindingId == bindingId.value &&
                existingLink.restoreGeneration == currentGen &&
                existingLink.inputDigest == inputDigest &&
                (existingLink.remoteThreadId == null || existingLink.remoteThreadId == remoteThreadId)
            ) {
                return@withLock RunJournalTransition.IdempotentMatch
            }
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "START_INTENT_PHASE_CONFLICT")
        }

        if (existingLink != null && existingLink.inputDigest != inputDigest) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "INPUT_DIGEST_CONFLICT")
        }

        val txnId = "si_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val candidate = LocalRunLink(
            runId = runId.value,
            bindingId = bindingId.value,
            restoreGeneration = currentGen,
            hostEpoch = hostEpoch,
            remoteThreadId = remoteThreadId,
            remoteTurnId = null,
            inputDigest = inputDigest,
            policyRevision = policyRevision,
            sessionInstanceId = sessionInstanceId,
            commitTxnId = txnId,
            committed = false,
        )
        if (!localLinkStore.stageRunLinkCandidate(candidate, txnId)) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "LOCAL_LINK_STAGE_FAILED")
        }

        val casOk = runRepository.markStartIntentCas(runId, localCommitId = txnId)
        if (!casOk) {
            localLinkStore.discardRunLinkCandidate(runId, txnId)
            val reread = runRepository.getRun(runId)
            val rereadLink = localLinkStore.readRunLink(runId, reread?.localCommitId)
            if (reread?.phase == EngineRunPhase.START_INTENT.name &&
                reread.bindingId == bindingId.value &&
                rereadLink?.inputDigest == inputDigest
            ) {
                return@withLock RunJournalTransition.IdempotentMatch
            }
            return@withLock RunJournalTransition.Conflict(reread?.phase, "START_INTENT_CAS_FAILED")
        }

        // Room committed with commit pointer `txnId`; promote candidate into primary slot.
        localLinkStore.promoteRunLinkCandidate(runId, txnId)
        RunJournalTransition.Applied
    }

    /**
     * S06 / J02: Validates existing Room state and local link BEFORE writing!
     * - If run is already bound to `T1` and caller passes conflicting `T2`, returns Conflict and
     *   leaves `T1` completely untouched on disk.
     * - Replaying `T1` afterwards succeeds cleanly as [RunJournalTransition.IdempotentMatch].
     */
    suspend fun markRunningVerified(
        runId: RunId,
        bindingId: BindingId,
        remoteThreadId: String,
        remoteTurnId: String,
        hostEpoch: Long,
    ): RunJournalTransition = lockFor(runId).withLock {
        if (remoteThreadId.isBlank() || remoteTurnId.isBlank()) {
            return@withLock RunJournalTransition.Conflict(null, "MISSING_REMOTE_IDS")
        }
        val currentGen = localLinkStore.currentRestoreGeneration()
        val existingRun = runRepository.getRun(runId)
            ?: return@withLock RunJournalTransition.Conflict(null, "RUN_NOT_FOUND")
        if (existingRun.bindingId != bindingId.value) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "BINDING_MISMATCH")
        }

        val prevLink = localLinkStore.readRunLink(runId, existingRun.localCommitId)
            ?: return@withLock RunJournalTransition.Conflict(existingRun.phase, "MISSING_LOCAL_RUN_LINK")
        if (prevLink.bindingId != bindingId.value || prevLink.restoreGeneration != currentGen) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "LINK_SCOPE_MISMATCH")
        }

        // Write-once immutability check BEFORE any file mutation (J02)!
        if (!prevLink.remoteThreadId.isNullOrBlank() && prevLink.remoteThreadId != remoteThreadId) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "REMOTE_THREAD_ID_CONFLICT")
        }
        if (!prevLink.remoteTurnId.isNullOrBlank() && prevLink.remoteTurnId != remoteTurnId) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "REMOTE_TURN_ID_CONFLICT")
        }

        // Exact idempotent replay when already RUNNING with matching IDs.
        if (existingRun.phase == EngineRunPhase.RUNNING.name &&
            prevLink.remoteThreadId == remoteThreadId &&
            prevLink.remoteTurnId == remoteTurnId
        ) {
            return@withLock RunJournalTransition.IdempotentMatch
        }

        // Only START_INTENT may advance to RUNNING; never resurrect a terminal run!
        if (existingRun.phase != EngineRunPhase.START_INTENT.name) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "INVALID_PHASE_FOR_RUNNING")
        }

        val txnId = "rn_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val candidate = prevLink.copy(
            hostEpoch = hostEpoch,
            remoteThreadId = remoteThreadId,
            remoteTurnId = remoteTurnId,
            commitTxnId = txnId,
            committed = false,
        )
        if (!localLinkStore.stageRunLinkCandidate(candidate, txnId)) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "LOCAL_LINK_STAGE_FAILED")
        }

        val ok = runRepository.markRunningCas(runId, localCommitId = txnId)
        if (!ok) {
            localLinkStore.discardRunLinkCandidate(runId, txnId)
            val reread = runRepository.getRun(runId)
            val rereadLink = localLinkStore.readRunLink(runId, reread?.localCommitId)
            if (reread != null &&
                reread.phase == EngineRunPhase.RUNNING.name &&
                reread.bindingId == bindingId.value &&
                rereadLink?.remoteThreadId == remoteThreadId &&
                rereadLink.remoteTurnId == remoteTurnId
            ) {
                return@withLock RunJournalTransition.IdempotentMatch
            }
            return@withLock RunJournalTransition.Conflict(reread?.phase, "MARK_RUNNING_CAS_CONFLICT")
        }

        localLinkStore.promoteRunLinkCandidate(runId, txnId)
        RunJournalTransition.Applied
    }

    /**
     * ACP / session-only correlation transition: advances START_INTENT -> RUNNING when the peer
     * protocol has a verified `remoteThreadId` (ACP sessionId) and a local connection/RPC
     * correlation key, WITHOUT fabricating a fake server `remoteTurnId`.
     */
    suspend fun markRunningSessionCorrelated(
        runId: RunId,
        bindingId: BindingId,
        remoteThreadId: String,
        localRpcCorrelationId: String,
        hostEpoch: Long,
    ): RunJournalTransition = lockFor(runId).withLock {
        if (remoteThreadId.isBlank() || localRpcCorrelationId.isBlank()) {
            return@withLock RunJournalTransition.Conflict(null, "MISSING_CORRELATION_IDS")
        }
        val currentGen = localLinkStore.currentRestoreGeneration()
        val existingRun = runRepository.getRun(runId)
            ?: return@withLock RunJournalTransition.Conflict(null, "RUN_NOT_FOUND")
        if (existingRun.bindingId != bindingId.value) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "BINDING_MISMATCH")
        }
        val prevLink = localLinkStore.readRunLink(runId, existingRun.localCommitId)
            ?: return@withLock RunJournalTransition.Conflict(existingRun.phase, "MISSING_LOCAL_RUN_LINK")
        if (prevLink.bindingId != bindingId.value || prevLink.restoreGeneration != currentGen) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "LINK_SCOPE_MISMATCH")
        }
        if (!prevLink.remoteThreadId.isNullOrBlank() && prevLink.remoteThreadId != remoteThreadId) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "REMOTE_THREAD_ID_CONFLICT")
        }
        if (!prevLink.localRpcCorrelationId.isNullOrBlank() && prevLink.localRpcCorrelationId != localRpcCorrelationId) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "LOCAL_RPC_CORRELATION_CONFLICT")
        }
        if (existingRun.phase == EngineRunPhase.RUNNING.name &&
            prevLink.remoteThreadId == remoteThreadId &&
            prevLink.localRpcCorrelationId == localRpcCorrelationId
        ) {
            return@withLock RunJournalTransition.IdempotentMatch
        }
        if (existingRun.phase != EngineRunPhase.START_INTENT.name) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "INVALID_PHASE_FOR_RUNNING")
        }

        val txnId = "rns_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val candidate = prevLink.copy(
            hostEpoch = hostEpoch,
            remoteThreadId = remoteThreadId,
            remoteTurnId = null,
            localRpcCorrelationId = localRpcCorrelationId,
            commitTxnId = txnId,
            committed = false,
        )
        if (!localLinkStore.stageRunLinkCandidate(candidate, txnId)) {
            return@withLock RunJournalTransition.Conflict(existingRun.phase, "LOCAL_LINK_STAGE_FAILED")
        }
        val ok = runRepository.markRunningCas(runId, localCommitId = txnId)
        if (!ok) {
            localLinkStore.discardRunLinkCandidate(runId, txnId)
            val reread = runRepository.getRun(runId)
            val rereadLink = localLinkStore.readRunLink(runId, reread?.localCommitId)
            if (reread != null &&
                reread.phase == EngineRunPhase.RUNNING.name &&
                reread.bindingId == bindingId.value &&
                rereadLink?.remoteThreadId == remoteThreadId &&
                rereadLink.localRpcCorrelationId == localRpcCorrelationId
            ) {
                return@withLock RunJournalTransition.IdempotentMatch
            }
            return@withLock RunJournalTransition.Conflict(reread?.phase, "MARK_RUNNING_CAS_CONFLICT")
        }
        localLinkStore.promoteRunLinkCandidate(runId, txnId)
        RunJournalTransition.Applied
    }

    /**
     * Settles a run into a terminal phase with strict allowed-transition validation BEFORE CAS
     * (S06 / §4.2 #5 / J06).
     *
     * Rules:
     * - Definitive terminal phases (`COMPLETED`, `FAILED`, `INTERRUPTED`) can NEVER be changed to
     *   a different phase (same phase returns [RunJournalTransition.IdempotentMatch]).
     * - `UNCERTAIN` can only advance to a definitive terminal phase when [allowUncertainUpgrade] is true.
     */
    suspend fun settleTerminal(
        runId: RunId,
        expectedPhase: EngineRunPhase,
        nextPhase: EngineRunPhase,
        terminalCode: String? = null,
        messageTimestamp: Long? = null,
        allowUncertainUpgrade: Boolean = true,
    ): RunJournalTransition = lockFor(runId).withLock {
        require(nextPhase.isTerminal) { "Expected terminal phase, got $nextPhase" }
        val existing = runRepository.getRun(runId)
            ?: return@withLock RunJournalTransition.Conflict(null, "RUN_NOT_FOUND")
        val observed = runCatching { EngineRunPhase.valueOf(existing.phase) }.getOrNull()
            ?: return@withLock RunJournalTransition.Conflict(existing.phase, "UNKNOWN_PERSISTED_PHASE")

        if (observed == nextPhase) {
            return@withLock RunJournalTransition.IdempotentMatch
        }
        if (!isAllowedTerminalTransition(observed, nextPhase, allowUncertainUpgrade)) {
            return@withLock RunJournalTransition.Conflict(observed.name, "TERMINAL_TRANSITION_FORBIDDEN")
        }

        val fromPhase = if (observed == expectedPhase) expectedPhase else observed
        val ok = runRepository.transitionPhase(
            runId = runId,
            expectedPhase = fromPhase,
            nextPhase = nextPhase,
            terminalCode = terminalCode,
            messageTimestamp = messageTimestamp,
        )
        if (ok) return@withLock RunJournalTransition.Applied

        val reread = runRepository.getRun(runId)
        return@withLock if (reread?.phase == nextPhase.name) {
            RunJournalTransition.IdempotentMatch
        } else {
            RunJournalTransition.Conflict(reread?.phase, "TERMINAL_CAS_CONFLICT")
        }
    }

    private fun isAllowedTerminalTransition(
        from: EngineRunPhase,
        to: EngineRunPhase,
        allowUncertainUpgrade: Boolean,
    ): Boolean {
        if (!to.isTerminal) return false
        return when (from) {
            EngineRunPhase.PREPARED,
            EngineRunPhase.START_INTENT,
            EngineRunPhase.RUNNING,
            EngineRunPhase.WAITING_APPROVAL -> true
            EngineRunPhase.UNCERTAIN -> allowUncertainUpgrade && to != EngineRunPhase.UNCERTAIN
            EngineRunPhase.COMPLETED,
            EngineRunPhase.FAILED,
            EngineRunPhase.INTERRUPTED -> false
        }
    }

    /**
     * R05: Returns all runs needing reconciliation grouped by binding and ordered oldest-first
     * within each binding so a stuck recent `UNCERTAIN` run never starves older runs.
     */
    suspend fun getOrderedRunsNeedingReconciliation(): List<EngineRunEntity> =
        runRepository.getRunsNeedingReconciliation()
            .sortedWith(compareBy<EngineRunEntity>({ it.bindingId }, { it.createdAt }, { it.runId }))

    suspend fun readRun(runId: RunId): EngineRunEntity? = runRepository.getRun(runId)

    suspend fun readRunLinkVerified(runId: RunId): LocalRunLink? {
        val run = runRepository.getRun(runId)
        return localLinkStore.readRunLink(runId, run?.localCommitId)
    }

    fun readRunLink(runId: RunId): LocalRunLink? = localLinkStore.readRunLink(runId)
}
