package com.kiyori.data.engines

import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Result summary of a single bounded startup recovery sweep across the two independent
 * recovery queues defined in Chapter 07.4 & F11:
 * - Queue 1: active/uncertain runs needing reconciliation (`RunJournal`)
 * - Queue 2: already-terminal runs whose `deliveryState == PENDING`, plus pending `runtime_operations`
 *
 * LEGACY_UNKNOWN rows are read-only classified and NEVER bulk re-delivered.
 */
data class StartupRecoveryReport(
    val pendingReconcileCount: Int,
    val terminalPendingDeliveryCount: Int,
    val deliveredCount: Int,
    val partialPreservedCount: Int,
    val conflictSkippedCount: Int,
    val pendingOperationsCount: Int,
)

/**
 * Independent delivery & durable-operation recovery scanner (Chapter 07.4 / F11 / B09-13).
 * Closes the crash window between persisting terminal run state (`COMPLETED`/`FAILED`/`INTERRUPTED`)
 * and committing the final message delivery transaction without ever re-invoking inference.
 */
class DeliveryRecovery(
    private val database: AppDatabase,
    private val runJournal: RunJournal,
    private val deliveryCoordinator: RunDeliveryCoordinator,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val runMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private fun lockFor(runId: String): Mutex =
        runMutexes.computeIfAbsent(runId) { Mutex() }

    /**
     * Scans Queue 2 (`phase IN (COMPLETED, FAILED, INTERRUPTED) AND deliveryState = 'PENDING'`)
     * in bounded batches and replays idempotent delivery using the supplied locally-cached
     * final-text lookup (zero remote inference calls!).
     */
    suspend fun recoverPendingTerminalDeliveries(
        batchSize: Int = 32,
        cachedFinalTextLookup: suspend (EngineRunEntity) -> String? = { null },
    ): StartupRecoveryReport {
        val engineDao = database.engineDao()
        val supportDao = database.runtimeSupportDao()

        val reconcileQueue = runJournal.getOrderedRunsNeedingReconciliation()
        val pendingDeliveryRuns = engineDao.getTerminalRunsPendingDelivery(limit = batchSize)
        val pendingOps = supportDao.getPendingOperations(
            stages = listOf("INTENT", "STAGED", "COMMITTING", "PUBLISHED"),
            nowMillis = clockMillis(),
            limit = batchSize,
        )

        var delivered = 0
        var partial = 0
        var conflicted = 0

        for (run in pendingDeliveryRuns) {
            lockFor(run.runId).withLock {
                val fresh = engineDao.getRun(run.runId) ?: return@withLock
                if (fresh.deliveryState != RunDeliveryState.PENDING.name) return@withLock
                val phase = runCatching { EngineRunPhase.valueOf(fresh.phase) }.getOrNull() ?: return@withLock
                if (!phase.isTerminal || phase == EngineRunPhase.UNCERTAIN) return@withLock

                val binding = engineDao.getBindingById(fresh.bindingId) ?: return@withLock
                val finalText = cachedFinalTextLookup(fresh)
                when (
                    deliveryCoordinator.deliverReconciledOutput(
                        runId = RunId(fresh.runId),
                        expectedChatId = binding.chatId,
                        expectedBindingId = binding.bindingId,
                        confirmedFinalText = finalText,
                        terminalPhase = phase,
                        terminalCode = fresh.terminalCode,
                    )
                ) {
                    RunDeliveryOutcome.Delivered, RunDeliveryOutcome.AlreadyDelivered -> delivered++
                    RunDeliveryOutcome.PartialPreserved -> partial++
                    is RunDeliveryOutcome.Skipped -> conflicted++
                }
            }
        }

        return StartupRecoveryReport(
            pendingReconcileCount = reconcileQueue.size,
            terminalPendingDeliveryCount = pendingDeliveryRuns.size,
            deliveredCount = delivered,
            partialPreservedCount = partial,
            conflictSkippedCount = conflicted,
            pendingOperationsCount = pendingOps.size,
        )
    }
}
