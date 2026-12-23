package com.kiyori.platform.services.core

import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.RunId
import com.kiyori.data.engines.RunJournal
import com.kiyori.data.engines.RunJournalTransition
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SettlementSource {
    LIVE_NOTIFICATION,
    MANUAL_RECONCILE,
    DISCONNECT,
    STOP_TIMEOUT,
}

data class SettlementOutcome(
    val runId: RunId,
    val status: EngineTerminalStatus,
    val phase: EngineRunPhase,
    val firstSettlement: Boolean,
    val errorCode: String? = null,
    val finalText: String? = null,
    val source: SettlementSource,
)

/**
 * Single terminal settlement arbitrator per [RunId] (B2 / 7.4).
 *
 * Ensures that concurrent live `turn/completed`, manual `reconcile`, and pipe-disconnect
 * events converge to at most ONE terminal publication, persist consistently via [RunJournal],
 * and never allow an already-settled terminal status (COMPLETED/FAILED/INTERRUPTED) to be
 * overwritten by a late disconnect or uncertain probe.
 */
class RunSettlementCoordinator(
    private val journal: RunJournal? = null,
) {
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val settled = ConcurrentHashMap<String, SettlementOutcome>()

    private fun lockFor(runId: RunId): Mutex = locks.computeIfAbsent(runId.value) { Mutex() }

    fun getSettled(runId: RunId): SettlementOutcome? = settled[runId.value]

    suspend fun settle(
        runId: RunId,
        expectedPhase: EngineRunPhase,
        status: EngineTerminalStatus,
        source: SettlementSource,
        errorCode: String? = null,
        finalText: String? = null,
        messageTimestamp: Long? = null,
        onPersistPublished: (suspend (SettlementOutcome) -> Unit)? = null,
    ): SettlementOutcome = lockFor(runId).withLock {
        val existing = settled[runId.value]
        if (existing != null) {
            // Allow UNCERTAIN to advance to a confirmed definitive terminal status via manual reconcile!
            val canUpgradeUncertain = existing.status == EngineTerminalStatus.UNCERTAIN &&
                status != EngineTerminalStatus.UNCERTAIN &&
                source == SettlementSource.MANUAL_RECONCILE
            if (!canUpgradeUncertain) {
                return@withLock existing.copy(firstSettlement = false)
            }
        }

        val targetPhase = status.toRunPhase()
        val effectiveStatus: EngineTerminalStatus
        val effectivePhase: EngineRunPhase
        val effectiveError: String?

        if (journal != null) {
            when (
                val cas = journal.settleTerminal(
                    runId = runId,
                    expectedPhase = existing?.phase ?: expectedPhase,
                    nextPhase = targetPhase,
                    terminalCode = errorCode,
                    messageTimestamp = messageTimestamp,
                    allowUncertainUpgrade = (source == SettlementSource.MANUAL_RECONCILE),
                )
            ) {
                is RunJournalTransition.Applied,
                is RunJournalTransition.IdempotentMatch -> {
                    effectiveStatus = status
                    effectivePhase = targetPhase
                    effectiveError = errorCode
                }
                is RunJournalTransition.Conflict -> {
                    // S07/§4.2 #5: On CAS conflict, inspect the authoritative persisted phase FIRST so
                    // we NEVER downgrade an already-COMPLETED run to UNCERTAIN in memory!
                    val persistedPhase = cas.actualPhase?.let {
                        runCatching { EngineRunPhase.valueOf(it) }.getOrNull()
                    }
                    if (persistedPhase != null && persistedPhase.isTerminal && persistedPhase != EngineRunPhase.UNCERTAIN) {
                        effectivePhase = persistedPhase
                        effectiveStatus = persistedPhase.toTerminalStatus()
                        effectiveError = errorCode
                    } else {
                        effectiveStatus = EngineTerminalStatus.UNCERTAIN
                        effectivePhase = EngineRunPhase.UNCERTAIN
                        effectiveError = cas.reason
                    }
                }
            }
        } else {
            effectiveStatus = status
            effectivePhase = targetPhase
            effectiveError = errorCode
        }

        val outcome = SettlementOutcome(
            runId = runId,
            status = effectiveStatus,
            phase = effectivePhase,
            firstSettlement = true,
            errorCode = effectiveError,
            finalText = finalText,
            source = source,
        )
        settled[runId.value] = outcome
        onPersistPublished?.invoke(outcome)
        outcome
    }

    suspend fun settleFromReconcile(
        result: ReconcileResult,
        expectedPhase: EngineRunPhase,
        messageTimestamp: Long? = null,
        onPersistPublished: (suspend (SettlementOutcome) -> Unit)? = null,
    ): SettlementOutcome? {
        val terminal = when (result.status) {
            ReconcileStatus.COMPLETED_RECONCILED -> EngineTerminalStatus.COMPLETED
            ReconcileStatus.INTERRUPTED_RECONCILED -> EngineTerminalStatus.INTERRUPTED
            ReconcileStatus.FAILED_RECONCILED -> EngineTerminalStatus.FAILED
            ReconcileStatus.UNCERTAIN_MANUAL_CHECK -> EngineTerminalStatus.UNCERTAIN
            ReconcileStatus.STILL_RUNNING -> return null
        }
        return settle(
            runId = result.runId,
            expectedPhase = expectedPhase,
            status = terminal,
            source = SettlementSource.MANUAL_RECONCILE,
            errorCode = result.terminalCode,
            finalText = result.finalText,
            messageTimestamp = messageTimestamp,
            onPersistPublished = onPersistPublished,
        )
    }

    fun forget(runId: RunId) {
        settled.remove(runId.value)
        locks.remove(runId.value)
    }

    private fun EngineTerminalStatus.toRunPhase(): EngineRunPhase = when (this) {
        EngineTerminalStatus.COMPLETED -> EngineRunPhase.COMPLETED
        EngineTerminalStatus.FAILED -> EngineRunPhase.FAILED
        EngineTerminalStatus.INTERRUPTED -> EngineRunPhase.INTERRUPTED
        EngineTerminalStatus.UNCERTAIN -> EngineRunPhase.UNCERTAIN
    }

    private fun EngineRunPhase.toTerminalStatus(): EngineTerminalStatus = when (this) {
        EngineRunPhase.COMPLETED -> EngineTerminalStatus.COMPLETED
        EngineRunPhase.FAILED -> EngineTerminalStatus.FAILED
        EngineRunPhase.INTERRUPTED -> EngineTerminalStatus.INTERRUPTED
        else -> EngineTerminalStatus.UNCERTAIN
    }
}
