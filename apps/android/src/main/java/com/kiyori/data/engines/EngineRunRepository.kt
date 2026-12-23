package com.kiyori.data.engines

import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineActionState
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.LocalRunLink
import kotlinx.coroutines.flow.Flow

sealed interface ActionRegistrationResult {
    data class Created(val entity: EngineActionEntity) : ActionRegistrationResult
    data class Existing(val entity: EngineActionEntity) : ActionRegistrationResult
    data class DigestConflict(val existing: EngineActionEntity) : ActionRegistrationResult
}

/**
 * Authoritative persistence owner for external engine runs, ordered items, and CAS-protected
 * tool/writeback actions. Never writes fake rows to `provider_executions`.
 */
class EngineRunRepository(
    private val database: AppDatabase,
    private val localLinkStore: LocalEngineLinkStore,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.engineDao()

    fun observeRuns(bindingId: BindingId): Flow<List<EngineRunEntity>> =
        dao.observeRunsForBinding(bindingId.value)

    fun observeItems(runId: RunId): Flow<List<EngineItemEntity>> =
        dao.observeItems(runId.value)

    fun observeActions(runId: RunId): Flow<List<EngineActionEntity>> =
        dao.observeActions(runId.value)

    suspend fun createPreparedRun(
        runId: RunId,
        bindingId: BindingId,
        bindingRevision: Long,
        messageTimestamp: Long? = null,
        variantIndex: Int = 0,
    ): EngineRunEntity {
        val now = clockMillis()
        val entity = EngineRunEntity(
            runId = runId.value,
            bindingId = bindingId.value,
            bindingRevision = bindingRevision,
            messageTimestamp = messageTimestamp,
            variantIndex = variantIndex,
            phase = EngineRunPhase.PREPARED.name,
            nextOrdinal = 0,
            terminalCode = null,
            createdAt = now,
            updatedAt = now,
        )
        val inserted = dao.insertRunIgnoring(entity)
        check(inserted != -1L) { "Duplicate runId ${runId.value}" }
        return entity
    }

    suspend fun markStartIntent(
        runId: RunId,
        bindingId: BindingId,
        hostEpoch: Long,
        remoteThreadId: String?,
        inputDigest: String,
    ): Boolean {
        val ok = markStartIntentCas(runId, localCommitId = null)
        if (ok) {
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
        }
        return ok
    }

    /**
     * Room-only CAS transition for [RunJournal] two-phase commit (S06: eliminates duplicate
     * localLinkStore writes so RunJournal is the sole link/Room coordinator).
     */
    suspend fun markStartIntentCas(
        runId: RunId,
        localCommitId: String?,
    ): Boolean = database.withTransaction {
        val now = clockMillis()
        val updated = dao.transitionRunPhase(
            runId = runId.value,
            expectedPhase = EngineRunPhase.PREPARED.name,
            nextPhase = EngineRunPhase.START_INTENT.name,
            terminalCode = null,
            messageTimestamp = null,
            updatedAt = now,
        )
        if (updated == 1 && localCommitId != null) {
            dao.updateRunCommitPointer(runId.value, localCommitId, now)
        }
        updated == 1
    }

    suspend fun markRunning(
        runId: RunId,
        remoteThreadId: String,
        remoteTurnId: String,
        hostEpoch: Long,
    ): Boolean {
        val ok = markRunningCas(runId, localCommitId = null)
        if (ok) {
            val prev = localLinkStore.readRunLink(runId)
            if (prev != null) {
                localLinkStore.saveRunLink(
                    prev.copy(
                        hostEpoch = hostEpoch,
                        remoteThreadId = remoteThreadId,
                        remoteTurnId = remoteTurnId,
                    ),
                )
            }
        }
        return ok
    }

    /** Room-only CAS transition for [RunJournal] two-phase commit (S06). */
    suspend fun markRunningCas(
        runId: RunId,
        localCommitId: String?,
    ): Boolean = database.withTransaction {
        val now = clockMillis()
        val updated = dao.transitionRunPhase(
            runId = runId.value,
            expectedPhase = EngineRunPhase.START_INTENT.name,
            nextPhase = EngineRunPhase.RUNNING.name,
            terminalCode = null,
            messageTimestamp = null,
            updatedAt = now,
        )
        if (updated == 1 && localCommitId != null) {
            dao.updateRunCommitPointer(runId.value, localCommitId, now)
        }
        updated == 1
    }

    suspend fun transitionPhase(
        runId: RunId,
        expectedPhase: EngineRunPhase,
        nextPhase: EngineRunPhase,
        terminalCode: String? = null,
        messageTimestamp: Long? = null,
    ): Boolean {
        return dao.transitionRunPhase(
            runId = runId.value,
            expectedPhase = expectedPhase.name,
            nextPhase = nextPhase.name,
            terminalCode = terminalCode,
            messageTimestamp = messageTimestamp,
            updatedAt = clockMillis(),
        ) == 1
    }

    suspend fun upsertItem(
        runId: RunId,
        itemKey: String,
        kind: EngineItemKind,
        state: String,
        safeSummary: String,
    ): EngineItemEntity = database.withTransaction {
        val now = clockMillis()
        val existing = dao.getItem(runId.value, itemKey)
        if (existing != null) {
            // Never resurrect a terminal item (COMPLETED/FAILED/CANCELLED/UNKNOWN) with a stale/late started event.
            if (existing.state !in TERMINAL_ITEM_STATES) {
                dao.updateItemIfNotCompleted(
                    runId = runId.value,
                    itemKey = itemKey,
                    state = state,
                    safeSummary = safeSummary.take(512),
                    updatedAt = now,
                )
            }
            return@withTransaction requireNotNull(dao.getItem(runId.value, itemKey))
        }
        val run = requireNotNull(dao.getRun(runId.value)) { "Unknown run ${runId.value}" }
        val ordinal = run.nextOrdinal
        dao.incrementRunOrdinal(runId.value, now)
        val item = EngineItemEntity(
            runId = runId.value,
            itemKey = itemKey,
            ordinal = ordinal,
            kind = kind.name,
            state = state,
            safeSummary = safeSummary.take(512),
            updatedAt = now,
        )
        dao.insertItemIgnoring(item)
        item
    }

    suspend fun registerAction(
        actionKey: String,
        runId: RunId,
        kind: String,
        payloadDigest: String,
    ): ActionRegistrationResult = database.withTransaction {
        val now = clockMillis()
        val candidate = EngineActionEntity(
            actionKey = actionKey,
            runId = runId.value,
            kind = kind,
            payloadDigest = payloadDigest,
            state = EngineActionState.PENDING.name,
            attempt = 0,
            resultCode = null,
            updatedAt = now,
        )
        val inserted = dao.insertActionIgnoring(candidate)
        if (inserted != -1L) {
            return@withTransaction ActionRegistrationResult.Created(candidate)
        }
        val existing = requireNotNull(dao.getAction(actionKey))
        if (existing.runId != runId.value || existing.payloadDigest != payloadDigest) {
            ActionRegistrationResult.DigestConflict(existing)
        } else {
            ActionRegistrationResult.Existing(existing)
        }
    }

    suspend fun transitionActionCas(
        actionKey: String,
        expectedState: EngineActionState,
        expectedAttempt: Int,
        nextState: EngineActionState,
        resultCode: String? = null,
    ): Boolean {
        return dao.compareAndSwapAction(
            actionKey = actionKey,
            expectedState = expectedState.name,
            expectedAttempt = expectedAttempt,
            nextState = nextState.name,
            resultCode = resultCode,
            updatedAt = clockMillis(),
        ) == 1
    }

    suspend fun expireUnclaimedActions(runId: RunId, reasonCode: String): Int =
        dao.expireUnclaimedActionsForRun(runId.value, reasonCode, clockMillis())

    suspend fun getAction(actionKey: String): EngineActionEntity? = dao.getAction(actionKey)

    suspend fun getRun(runId: RunId): EngineRunEntity? = dao.getRun(runId.value)

    suspend fun getRunsNeedingReconciliation(): List<EngineRunEntity> =
        dao.getAllRunsByPhases(
            listOf(
                EngineRunPhase.START_INTENT.name,
                EngineRunPhase.RUNNING.name,
                EngineRunPhase.WAITING_APPROVAL.name,
                EngineRunPhase.UNCERTAIN.name,
            ),
        )

    companion object {
        val TERMINAL_ITEM_STATES = setOf("COMPLETED", "FAILED", "CANCELLED", "CANCELED", "UNKNOWN")
    }
}
