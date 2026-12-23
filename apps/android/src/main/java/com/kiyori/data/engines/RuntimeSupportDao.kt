package com.kiyori.data.engines

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Minimal Room DAO for the 5 Room 37 runtime support tables (Chapter 08.2).
 */
@Dao
interface RuntimeSupportDao {

    // --- workspace_roots ---

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWorkspaceRoot(root: WorkspaceRootEntity)

    @Query("SELECT * FROM workspace_roots WHERE rootKey = :rootKey LIMIT 1")
    suspend fun getWorkspaceRoot(rootKey: String): WorkspaceRootEntity?

    @Query(
        "SELECT * FROM workspace_roots WHERE ownerScopeRef = :ownerScopeRef AND state = :state ORDER BY createdAt ASC",
    )
    suspend fun getWorkspaceRootsByScope(ownerScopeRef: String, state: String = "ACTIVE"): List<WorkspaceRootEntity>

    @Query("SELECT * FROM workspace_roots WHERE locatorRef = :locatorRef LIMIT 1")
    suspend fun getWorkspaceRootByLocator(locatorRef: String): WorkspaceRootEntity?

    @Query(
        "UPDATE workspace_roots SET state = :nextState, revision = revision + 1, updatedAt = :updatedAt " +
            "WHERE rootKey = :rootKey AND revision = :expectedRevision",
    )
    suspend fun updateWorkspaceRootStateCas(
        rootKey: String,
        expectedRevision: Long,
        nextState: String,
        updatedAt: Long,
    ): Int

    // --- turn_targets ---

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTurnTarget(target: TurnTargetEntity)

    @Query("SELECT * FROM turn_targets WHERE turnKey = :turnKey LIMIT 1")
    suspend fun getTurnTarget(turnKey: String): TurnTargetEntity?

    @Query("SELECT * FROM turn_targets WHERE hostedRunId = :hostedRunId LIMIT 1")
    suspend fun getTurnTargetByRunId(hostedRunId: String): TurnTargetEntity?

    @Query("SELECT * FROM turn_targets WHERE chatId = :chatId AND messageId = :messageId ORDER BY updatedAt DESC")
    suspend fun getTurnTargetsForMessage(chatId: String, messageId: Long): List<TurnTargetEntity>

    @Query(
        "UPDATE turn_targets SET variantId = :variantId, expectedVariantRev = :expectedVariantRev, " +
            "generation = generation + 1, updatedAt = :updatedAt " +
            "WHERE turnKey = :turnKey AND generation = :expectedGeneration",
    )
    suspend fun bindTurnTargetVariantCas(
        turnKey: String,
        expectedGeneration: Long,
        variantId: Long,
        expectedVariantRev: Long,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE turn_targets SET lastProjectionRev = :projectionRev, expectedMessageRev = :nextMessageRev, " +
            "expectedVariantRev = :nextVariantRev, ownerState = :ownerState, updatedAt = :updatedAt " +
            "WHERE turnKey = :turnKey AND generation = :expectedGeneration",
    )
    suspend fun advanceTurnTargetCas(
        turnKey: String,
        expectedGeneration: Long,
        projectionRev: Long,
        nextMessageRev: Long,
        nextVariantRev: Long?,
        ownerState: String,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE turn_targets SET ownerState = :ownerState, generation = generation + 1, updatedAt = :updatedAt " +
            "WHERE chatId = :chatId AND messageId = :messageId AND ownerState = 'ACTIVE'",
    )
    suspend fun markActiveTargetsConflictedForMessage(
        chatId: String,
        messageId: Long,
        ownerState: String = "CONFLICT",
        updatedAt: Long,
    ): Int

    // --- artifact_objects ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtifactObjectIgnoring(obj: ArtifactObjectEntity): Long

    @Query("SELECT * FROM artifact_objects WHERE artifactId = :artifactId LIMIT 1")
    suspend fun getArtifactObject(artifactId: String): ArtifactObjectEntity?

    @Query("SELECT * FROM artifact_objects WHERE turnKey = :turnKey AND originKey = :originKey LIMIT 1")
    suspend fun getArtifactObjectByOrigin(turnKey: String, originKey: String): ArtifactObjectEntity?

    @Query(
        "SELECT * FROM artifact_objects WHERE chatId = :chatId AND state = :state ORDER BY createdAt ASC",
    )
    suspend fun getArtifactObjectsForChat(chatId: String, state: String = "READY"): List<ArtifactObjectEntity>

    @Query(
        "SELECT * FROM artifact_objects WHERE chatId = :chatId AND turnKey = :turnKey AND state = 'READY' ORDER BY createdAt ASC",
    )
    suspend fun getReadyArtifactsForTurn(chatId: String, turnKey: String): List<ArtifactObjectEntity>

    @Query(
        "SELECT * FROM artifact_objects WHERE chatId = :chatId ORDER BY createdAt ASC",
    )
    fun observeArtifactObjectsForChat(chatId: String): Flow<List<ArtifactObjectEntity>>

    @Query(
        "UPDATE artifact_objects SET state = :state, byteCount = :byteCount, digestRef = :digestRef, " +
            "mime = :mime, updatedAt = :updatedAt WHERE artifactId = :artifactId",
    )
    suspend fun markArtifactObjectState(
        artifactId: String,
        state: String,
        byteCount: Long,
        digestRef: String?,
        mime: String,
        updatedAt: Long,
    ): Int

    @Query("SELECT payloadRef FROM artifact_objects WHERE chatId = :chatId")
    suspend fun getArtifactPayloadRefsForChat(chatId: String): List<String>

    @Query("DELETE FROM artifact_objects WHERE chatId = :chatId")
    suspend fun deleteArtifactObjectsForChat(chatId: String): Int

    // --- artifact_links ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtifactLinkIgnoring(link: ArtifactLinkEntity): Long

    @Query("SELECT * FROM artifact_links WHERE artifactId = :artifactId ORDER BY createdAt ASC")
    suspend fun getLinksForArtifact(artifactId: String): List<ArtifactLinkEntity>

    @Query("SELECT * FROM artifact_links WHERE targetTurnKey = :turnKey ORDER BY createdAt ASC")
    suspend fun getLinksForTurn(turnKey: String): List<ArtifactLinkEntity>

    @Query(
        "UPDATE artifact_links SET state = :state, receiptId = COALESCE(:receiptId, receiptId), " +
            "targetRef = COALESCE(:targetRef, targetRef) WHERE linkId = :linkId",
    )
    suspend fun updateArtifactLinkState(
        linkId: String,
        state: String,
        receiptId: String?,
        targetRef: String?,
    ): Int

    // --- runtime_operations ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOperationIgnoring(op: RuntimeOperationEntity): Long

    @Query("SELECT * FROM runtime_operations WHERE opKey = :opKey LIMIT 1")
    suspend fun getOperation(opKey: String): RuntimeOperationEntity?

    @Query(
        "SELECT * FROM runtime_operations WHERE stage IN (:stages) AND (nextCheckAt IS NULL OR nextCheckAt <= :nowMillis) " +
            "ORDER BY updatedAt ASC LIMIT :limit",
    )
    suspend fun getPendingOperations(
        stages: List<String>,
        nowMillis: Long,
        limit: Int = 32,
    ): List<RuntimeOperationEntity>

    @Query(
        "UPDATE runtime_operations SET stage = :nextStage, payloadRef = COALESCE(:payloadRef, payloadRef), " +
            "revision = revision + 1, attempts = attempts + :attemptDelta, nextCheckAt = :nextCheckAt, updatedAt = :updatedAt " +
            "WHERE opKey = :opKey AND revision = :expectedRevision",
    )
    suspend fun advanceOperationCas(
        opKey: String,
        expectedRevision: Long,
        nextStage: String,
        payloadRef: String?,
        attemptDelta: Int,
        nextCheckAt: Long?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE runtime_operations SET stage = 'CANCELLED', payloadRef = NULL, revision = revision + 1, updatedAt = :updatedAt " +
            "WHERE scopeRef = :scopeRef AND stage IN ('INTENT', 'STAGED', 'COMMITTING', 'UNKNOWN')",
    )
    suspend fun cancelPendingOperationsForScope(scopeRef: String, updatedAt: Long): Int

    @Query("DELETE FROM runtime_operations WHERE scopeRef = :scopeRef AND stage IN ('DONE', 'CANCELLED') AND updatedAt < :olderThanMillis")
    suspend fun pruneExpiredOperations(scopeRef: String, olderThanMillis: Long): Int
}
