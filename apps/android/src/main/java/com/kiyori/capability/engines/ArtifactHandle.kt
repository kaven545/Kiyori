package com.kiyori.capability.engines

/**
 * Classification of managed content tracked in [com.kiyori.data.engines.ArtifactIndex]
 * across BOTH native Kiyori turns and external Codex/DSH runs (Chapter 06.1).
 */
enum class ArtifactKind {
    GENERATED_IMAGE,
    ATTACHMENT,
    WORKSPACE_EXPORT,
    TEXT_DUMP,
}

enum class ArtifactState {
    STAGING,
    READY,
    FAILED,
    ORPHANED,
    DELETED,
}

enum class ArtifactExportMode(val wireValue: String) {
    CREATE_ONLY("create_only"),
    REPLACE_IF_MATCH("replace_if_match"),
    AUTO_RENAME("auto_rename"),
    ;

    companion object {
        fun parse(raw: String?): ArtifactExportMode =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: CREATE_ONLY
    }
}

/**
 * Model-safe, secret-free handle to a managed original artifact (Chapter 06.1–06.2).
 * Never exposes private host filesystem paths, Data URLs, or internal tokens.
 */
data class ArtifactHandle(
    val artifactId: String,
    val chatId: String,
    val turnKey: String,
    val originKey: String,
    val kind: ArtifactKind,
    val mime: String,
    val width: Int? = null,
    val height: Int? = null,
    val byteCount: Long,
    val sha256: String,
    val state: ArtifactState,
    val allowedActions: Set<String> = setOf("stat", "view", "export"),
    val createdAtMillis: Long,
)

/**
 * Structured host tool request for `kiyori_artifact_export` (Chapter 06.2).
 * Carries only small identifiers — never binary bytes or Base64 Data URLs!
 */
data class ArtifactExportRequest(
    val artifactId: String,
    val rootId: String,
    val path: String,
    val mode: ArtifactExportMode = ArtifactExportMode.CREATE_ONLY,
    val operationId: String,
    val expectedTargetDigest: String? = null,
)

sealed interface ArtifactExportOutcome {
    data class Exported(
        val receiptId: String,
        val rootKey: String,
        val relativePath: String,
        val sizeBytes: Long,
        val sha256: String,
        val verifiedReadback: Boolean,
        val wasAutoRenamed: Boolean = false,
    ) : ArtifactExportOutcome

    data class TargetExists(
        val rootKey: String,
        val relativePath: String,
        val suggestedAlternativePath: String,
    ) : ArtifactExportOutcome

    data class IdempotencyConflict(
        val operationId: String,
        val safeMessage: String = "相同的 operationId 已用于不同的导出目标或参数。",
    ) : ArtifactExportOutcome

    data class SourceChanged(val safeMessage: String = "源产物内容已变化或不可读。") : ArtifactExportOutcome
    data class TargetChanged(val safeMessage: String = "目标文件已被修改，与预期摘要不符。") : ArtifactExportOutcome
    data class AccessDenied(val code: String, val safeMessage: String) : ArtifactExportOutcome
    data class Failed(val code: String, val safeMessage: String) : ArtifactExportOutcome
}
