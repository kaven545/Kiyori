package com.kiyori.data.engines

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ai.assistance.operit.data.model.ChatEntity

/**
 * Room 37 additive entities implementing Chapter 08.2 minimal incremental model:
 * - [WorkspaceRootEntity] (`workspace_roots`): stable random `rootKey` independent of list order
 * - [TurnTargetEntity] (`turn_targets`): immutable turn -> (messageId, variantId, expectedRev) anchor
 * - [ArtifactObjectEntity] (`artifact_objects`): unified managed artifact registry (Kiyori & external)
 * - [ArtifactLinkEntity] (`artifact_links`): cross-route artifact <-> turn / export receipt relations
 * - [RuntimeOperationEntity] (`runtime_operations`): durable idempotent multi-store operation journal
 *
 * Security invariant: NONE of these tables store raw private host paths, SAF URIs, tokens, or secrets.
 * Sensitive device-local locators stay inside `noBackupFilesDir` encrypted slots referenced by opaque keys.
 */

@Entity(
    tableName = "workspace_roots",
    indices = [
        Index(value = ["ownerScopeRef", "state"], name = "index_workspace_roots_owner_state"),
        Index(value = ["locatorRef"], name = "index_workspace_roots_locatorRef"),
    ],
)
data class WorkspaceRootEntity(
    @PrimaryKey
    val rootKey: String,
    val ownerScopeRef: String, // e.g. "chat:<id>", "project:<id>", "policy:default"
    val backendKind: String, // ANDROID_DIRECT | UBUNTU_PROOT | SAF_TREE | SSH_REMOTE
    val locatorRef: String, // Opaque device-local encrypted slot ID (NEVER raw private path/URI)
    val volumeOrHostRef: String, // Opaque volume/host fingerprint identifier
    @ColumnInfo(defaultValue = "1")
    val revision: Long = 1L,
    @ColumnInfo(defaultValue = "'ACTIVE'")
    val state: String = "ACTIVE", // ACTIVE | REVOKED | MISSING | ARCHIVED
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "turn_targets",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["hostedRunId"], name = "index_turn_targets_hostedRunId", unique = true),
        Index(value = ["chatId", "messageId"], name = "index_turn_targets_chat_message"),
        Index(value = ["chatId", "messageTimestamp"], name = "index_turn_targets_chat_ts"),
    ],
)
data class TurnTargetEntity(
    @PrimaryKey
    val turnKey: String,
    val chatId: String,
    val hostedRunId: String? = null,
    val messageId: Long,
    val variantId: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val variantIndexAtStart: Int = 0,
    val messageTimestamp: Long,
    @ColumnInfo(defaultValue = "1")
    val generation: Long = 1L,
    @ColumnInfo(defaultValue = "0")
    val lastProjectionRev: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val expectedMessageRev: Long = 0L,
    val expectedVariantRev: Long? = null,
    @ColumnInfo(defaultValue = "'ACTIVE'")
    val ownerState: String = "ACTIVE", // ACTIVE | DELIVERED | CONFLICT | DETACHED | MISSING
    val updatedAt: Long,
)

@Entity(
    tableName = "artifact_objects",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["turnKey", "originKey"], name = "index_artifact_objects_turn_origin", unique = true),
        Index(value = ["chatId", "state"], name = "index_artifact_objects_chat_state"),
        Index(value = ["payloadRef"], name = "index_artifact_objects_payloadRef"),
    ],
)
data class ArtifactObjectEntity(
    @PrimaryKey
    val artifactId: String,
    val chatId: String,
    val turnKey: String,
    val originKey: String, // e.g. "codex:thr:turn:item:0" or "kiyori:tool:callId:0"
    val kind: String, // GENERATED_IMAGE | ATTACHMENT | WORKSPACE_EXPORT | TEXT_DUMP
    val payloadRef: String, // Opaque device-local encrypted metadata/storage ref
    val mime: String,
    @ColumnInfo(defaultValue = "0")
    val byteCount: Long = 0L,
    val digestRef: String? = null, // sha256 hex of raw original bytes
    @ColumnInfo(defaultValue = "'STAGING'")
    val state: String = "STAGING", // STAGING | READY | FAILED | ORPHANED | DELETED
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "artifact_links",
    foreignKeys = [
        ForeignKey(
            entity = ArtifactObjectEntity::class,
            parentColumns = ["artifactId"],
            childColumns = ["artifactId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            value = ["artifactId", "targetTurnKey", "actionKey", "relation"],
            name = "index_artifact_links_unique_rel",
            unique = true,
        ),
        Index(value = ["targetTurnKey"], name = "index_artifact_links_targetTurnKey"),
        Index(value = ["receiptId"], name = "index_artifact_links_receiptId"),
    ],
)
data class ArtifactLinkEntity(
    @PrimaryKey
    val linkId: String,
    val artifactId: String,
    val targetTurnKey: String,
    val actionKey: String,
    val receiptId: String? = null,
    val relation: String, // PRODUCED_BY | EXPORTED_TO | SHARED_WITH | VIEWED_IN
    val targetRef: String? = null, // Safe opaque target summary (rootKey + relativePath digest ref)
    @ColumnInfo(defaultValue = "'PUBLISHED'")
    val state: String = "PUBLISHED", // INTENT | STAGED | PUBLISHED | CONFLICT | UNVERIFIED
    val createdAt: Long,
)

@Entity(
    tableName = "runtime_operations",
    indices = [
        Index(value = ["stage", "nextCheckAt"], name = "index_runtime_operations_stage_check"),
        Index(value = ["turnKey"], name = "index_runtime_operations_turnKey"),
        Index(value = ["scopeRef", "kind"], name = "index_runtime_operations_scope_kind"),
    ],
)
data class RuntimeOperationEntity(
    @PrimaryKey
    val opKey: String,
    val scopeRef: String, // Opaque owner scope (e.g. "chat:<id>" or "runtime:codex")
    val turnKey: String? = null,
    val kind: String, // ARTIFACT_EXPORT | BRANCH_CREATE | CHOICE_COMMIT | PLAN_STEP | DELIVERY_RETRY
    val argsDigest: String, // Canonical SHA-256 of non-secret operation inputs for idempotency conflict checks
    val stage: String, // INTENT | STAGED | COMMITTING | PUBLISHED | DONE | UNKNOWN | CONFLICT | CANCELLED
    val payloadRef: String? = null, // Opaque ref to device-local staged metadata
    @ColumnInfo(defaultValue = "1")
    val revision: Long = 1L,
    @ColumnInfo(defaultValue = "0")
    val attempts: Int = 0,
    val nextCheckAt: Long? = null,
    val updatedAt: Long,
)
