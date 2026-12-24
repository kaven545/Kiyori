package com.kiyori.data.engines

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class ChatEngineBindingProjection(
    val chatId: String,
    val engineId: String,
)

@Dao
interface EngineDao {
    // --- engine_bindings ---

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBinding(binding: EngineBindingEntity)

    @Update
    suspend fun updateBinding(binding: EngineBindingEntity): Int

    @Query(
        "UPDATE engine_bindings SET modelLabel = :modelLabel, revision = revision + 1, updatedAt = :updatedAt " +
            "WHERE chatId = :chatId AND bindingId = :bindingId AND revision = :expectedRevision",
    )
    suspend fun updateBindingModelCas(
        chatId: String,
        bindingId: String,
        expectedRevision: Long,
        modelLabel: String,
        updatedAt: Long,
    ): Int

    @Query("SELECT * FROM engine_bindings WHERE chatId = :chatId LIMIT 1")
    suspend fun getBindingByChatId(chatId: String): EngineBindingEntity?

    @Query("SELECT * FROM engine_bindings WHERE chatId = :chatId LIMIT 1")
    fun observeBindingByChatId(chatId: String): Flow<EngineBindingEntity?>

    @Query("SELECT chatId FROM engine_bindings WHERE engineId = :engineId")
    fun observeChatIdsByEngine(engineId: String): Flow<List<String>>

    @Query("SELECT chatId, engineId FROM engine_bindings")
    fun observeAllChatEngineBindings(): Flow<List<ChatEngineBindingProjection>>

    @Query("SELECT * FROM engine_bindings WHERE bindingId = :bindingId LIMIT 1")
    suspend fun getBindingById(bindingId: String): EngineBindingEntity?

    @Query("UPDATE engine_bindings SET parentChatId = NULL WHERE parentChatId = :deletedParentChatId")
    suspend fun clearDeletedParentReferences(deletedParentChatId: String): Int

    @Query("DELETE FROM engine_bindings WHERE chatId = :chatId")
    suspend fun deleteBindingByChatId(chatId: String): Int

    // --- engine_runs ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRunIgnoring(run: EngineRunEntity): Long

    @Query("SELECT * FROM engine_runs WHERE runId = :runId LIMIT 1")
    suspend fun getRun(runId: String): EngineRunEntity?

    @Query("SELECT * FROM engine_runs WHERE bindingId = :bindingId ORDER BY createdAt DESC")
    fun observeRunsForBinding(bindingId: String): Flow<List<EngineRunEntity>>

    @Query("SELECT * FROM engine_runs WHERE bindingId = :bindingId AND phase IN (:phases) ORDER BY updatedAt DESC")
    suspend fun getRunsByPhases(bindingId: String, phases: List<String>): List<EngineRunEntity>

    @Query("SELECT * FROM engine_runs WHERE phase IN (:phases) ORDER BY updatedAt DESC")
    suspend fun getAllRunsByPhases(phases: List<String>): List<EngineRunEntity>

    /** Independent recovery queue for runs whose terminal fact is persisted but final delivery is still PENDING (F11 / B09-13). */
    @Query(
        "SELECT * FROM engine_runs WHERE phase IN ('COMPLETED', 'FAILED', 'INTERRUPTED') " +
            "AND deliveryState = 'PENDING' ORDER BY updatedAt ASC LIMIT :limit",
    )
    suspend fun getTerminalRunsPendingDelivery(limit: Int = 32): List<EngineRunEntity>

    @Query(
        "UPDATE engine_runs SET phase = :nextPhase, terminalCode = :terminalCode, messageTimestamp = COALESCE(:messageTimestamp, messageTimestamp), updatedAt = :updatedAt " +
            "WHERE runId = :runId AND phase = :expectedPhase",
    )
    suspend fun transitionRunPhase(
        runId: String,
        expectedPhase: String,
        nextPhase: String,
        terminalCode: String?,
        messageTimestamp: Long?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE engine_runs SET deliveryState = :deliveryState, projectionRevision = :projectionRevision, updatedAt = :updatedAt " +
            "WHERE runId = :runId",
    )
    suspend fun updateRunDeliveryState(
        runId: String,
        deliveryState: String,
        projectionRevision: Long,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE engine_runs SET localCommitId = :localCommitId, updatedAt = :updatedAt WHERE runId = :runId",
    )
    suspend fun updateRunCommitPointer(
        runId: String,
        localCommitId: String?,
        updatedAt: Long,
    ): Int

    @Query(
        "SELECT DISTINCT eb.chatId FROM engine_runs er INNER JOIN engine_bindings eb ON er.bindingId = eb.bindingId " +
            "WHERE er.phase IN ('START_INTENT', 'RUNNING', 'WAITING_APPROVAL', 'UNCERTAIN')",
    )
    fun observeChatIdsWithPendingRuns(): Flow<List<String>>

    @Query("UPDATE engine_runs SET nextOrdinal = nextOrdinal + 1, updatedAt = :updatedAt WHERE runId = :runId")
    suspend fun incrementRunOrdinal(runId: String, updatedAt: Long): Int

    // --- engine_items ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItemIgnoring(item: EngineItemEntity): Long

    @Query("SELECT * FROM engine_items WHERE runId = :runId AND itemKey = :itemKey LIMIT 1")
    suspend fun getItem(runId: String, itemKey: String): EngineItemEntity?

    @Query(
        "UPDATE engine_items SET state = :state, safeSummary = :safeSummary, updatedAt = :updatedAt " +
            "WHERE runId = :runId AND itemKey = :itemKey AND state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED', 'CANCELED', 'UNKNOWN')",
    )
    suspend fun updateItemIfNotCompleted(
        runId: String,
        itemKey: String,
        state: String,
        safeSummary: String,
        updatedAt: Long,
    ): Int

    @Query("SELECT * FROM engine_items WHERE runId = :runId ORDER BY ordinal ASC")
    fun observeItems(runId: String): Flow<List<EngineItemEntity>>

    @Query("SELECT * FROM engine_items WHERE runId = :runId ORDER BY ordinal ASC")
    suspend fun getItems(runId: String): List<EngineItemEntity>

    // --- engine_actions ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActionIgnoring(action: EngineActionEntity): Long

    @Query("SELECT * FROM engine_actions WHERE actionKey = :actionKey LIMIT 1")
    suspend fun getAction(actionKey: String): EngineActionEntity?

    @Query("SELECT * FROM engine_actions WHERE runId = :runId ORDER BY updatedAt ASC")
    fun observeActions(runId: String): Flow<List<EngineActionEntity>>

    @Query(
        "UPDATE engine_actions SET state = :nextState, attempt = attempt + 1, resultCode = :resultCode, updatedAt = :updatedAt " +
            "WHERE actionKey = :actionKey AND state = :expectedState AND attempt = :expectedAttempt",
    )
    suspend fun compareAndSwapAction(
        actionKey: String,
        expectedState: String,
        expectedAttempt: Int,
        nextState: String,
        resultCode: String?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE engine_actions SET state = 'EXPIRED', resultCode = :reasonCode, updatedAt = :updatedAt " +
            "WHERE runId = :runId AND state IN ('PENDING', 'APPROVED')",
    )
    suspend fun expireUnclaimedActionsForRun(runId: String, reasonCode: String, updatedAt: Long): Int

    // --- engine_artifacts (Room 36 persistent delivery receipts) ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtifactIgnoring(artifact: EngineArtifactEntity): Long

    @Query(
        "UPDATE engine_artifacts SET verifyState = :verifyState, sizeBytes = :sizeBytes, updatedAt = :updatedAt " +
            "WHERE runId = :runId AND actionKey = :actionKey AND ordinal = :ordinal",
    )
    suspend fun updateArtifactStateByKey(
        runId: String,
        actionKey: String,
        ordinal: Int,
        verifyState: String,
        sizeBytes: Long,
        updatedAt: Long,
    ): Int

    @Query(
        "SELECT * FROM engine_artifacts WHERE chatId = :chatId AND messageTimestamp = :messageTimestamp AND variantIndex = :variantIndex " +
            "ORDER BY createdAt ASC, ordinal ASC",
    )
    fun observeArtifactsForMessage(
        chatId: String,
        messageTimestamp: Long,
        variantIndex: Int,
    ): Flow<List<EngineArtifactEntity>>

    @Query(
        "SELECT * FROM engine_artifacts WHERE chatId = :chatId ORDER BY createdAt ASC, ordinal ASC",
    )
    fun observeArtifactsForChat(chatId: String): Flow<List<EngineArtifactEntity>>

    @Query("SELECT * FROM engine_artifacts WHERE runId = :runId ORDER BY createdAt ASC, ordinal ASC")
    suspend fun getArtifactsForRun(runId: String): List<EngineArtifactEntity>

    @Query("SELECT * FROM engine_artifacts WHERE chatId = :chatId ORDER BY createdAt ASC, ordinal ASC")
    suspend fun getArtifactsForChat(chatId: String): List<EngineArtifactEntity>

    @Query("DELETE FROM engine_artifacts WHERE chatId = :chatId")
    suspend fun deleteArtifactsForChat(chatId: String): Int
}
