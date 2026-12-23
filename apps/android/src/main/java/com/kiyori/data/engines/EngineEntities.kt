package com.kiyori.data.engines

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ai.assistance.operit.data.model.ChatEntity

@Entity(
    tableName = "engine_bindings",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["bindingId"], name = "index_engine_bindings_bindingId", unique = true),
    ],
)
data class EngineBindingEntity(
    @PrimaryKey
    val chatId: String,
    val bindingId: String,
    val engineId: String,
    val fundingKind: String,
    val modelLabel: String,
    val revision: Long,
    val parentChatId: String?,
    val updatedAt: Long,
)

@Entity(
    tableName = "engine_runs",
    foreignKeys = [
        ForeignKey(
            entity = EngineBindingEntity::class,
            parentColumns = ["bindingId"],
            childColumns = ["bindingId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["bindingId", "phase"], name = "index_engine_runs_bindingId_phase"),
        Index(value = ["phase", "updatedAt"], name = "index_engine_runs_phase_updatedAt"),
        Index(value = ["deliveryState", "updatedAt"], name = "index_engine_runs_deliveryState_updatedAt"),
    ],
)
data class EngineRunEntity(
    @PrimaryKey
    val runId: String,
    val bindingId: String,
    val bindingRevision: Long,
    val messageTimestamp: Long?,
    val variantIndex: Int,
    val phase: String,
    @ColumnInfo(defaultValue = "0")
    val nextOrdinal: Int = 0,
    val terminalCode: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val localCommitId: String? = null,
    @ColumnInfo(defaultValue = "0")
    val projectionRevision: Long = 0L,
    @ColumnInfo(defaultValue = "'LEGACY_UNKNOWN'")
    val deliveryState: String = "LEGACY_UNKNOWN",
)

@Entity(
    tableName = "engine_artifacts",
    foreignKeys = [
        ForeignKey(
            entity = EngineRunEntity::class,
            parentColumns = ["runId"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["runId", "actionKey", "ordinal"], name = "index_engine_artifacts_run_action_ord", unique = true),
        Index(value = ["chatId", "messageTimestamp", "variantIndex"], name = "index_engine_artifacts_chat_msg_var"),
        Index(value = ["runId", "createdAt"], name = "index_engine_artifacts_runId_createdAt"),
    ],
)
data class EngineArtifactEntity(
    @PrimaryKey
    val opaqueArtifactId: String,
    val runId: String,
    val chatId: String,
    val messageTimestamp: Long?,
    @ColumnInfo(defaultValue = "0")
    val variantIndex: Int = 0,
    val actionKey: String,
    @ColumnInfo(defaultValue = "0")
    val ordinal: Int = 0,
    val actionType: String, // CREATED | UPDATED | DELETED | IMAGE_SAVED | UNDONE
    val verifyState: String, // PENDING | VERIFIED | UNVERIFIED | CONFLICT
    val fileName: String,
    @ColumnInfo(defaultValue = "0")
    val sizeBytes: Long = 0L,
    val payloadRef: String, // Opaque device-local encrypted detail slot ID
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "engine_items",
    primaryKeys = ["runId", "itemKey"],
    foreignKeys = [
        ForeignKey(
            entity = EngineRunEntity::class,
            parentColumns = ["runId"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["runId", "ordinal"], name = "index_engine_items_runId_ordinal", unique = true),
    ],
)
data class EngineItemEntity(
    val runId: String,
    val itemKey: String,
    val ordinal: Int,
    val kind: String,
    val state: String,
    val safeSummary: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "engine_actions",
    foreignKeys = [
        ForeignKey(
            entity = EngineRunEntity::class,
            parentColumns = ["runId"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["runId", "state"], name = "index_engine_actions_runId_state"),
    ],
)
data class EngineActionEntity(
    @PrimaryKey
    val actionKey: String,
    val runId: String,
    val kind: String,
    val payloadDigest: String,
    val state: String,
    @ColumnInfo(defaultValue = "0")
    val attempt: Int = 0,
    val resultCode: String?,
    val updatedAt: Long,
)
