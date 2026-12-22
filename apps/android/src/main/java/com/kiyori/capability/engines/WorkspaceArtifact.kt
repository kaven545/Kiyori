package com.kiyori.capability.engines

/**
 * Typed file-level user actions across message deliveries, workbench, changes tab,
 * file manager, and document workbench.
 */
enum class WorkspaceAction {
    BROWSE,
    REVEAL,
    VIEW,
    EDIT_SOURCE,
    REVIEW_DIFF,
}

/**
 * Minimal, opaque reference to a workspace file. Never place raw tokens, secrets,
 * or arbitrary user/model paths directly into routes or logs; pass an opaque requestId
 * across navigation boundaries and re-verify permissions via the file/grant owner.
 */
data class WorkspaceFileRef(
    val chatId: String,
    val rootKey: String,
    val environmentKey: String,
    val relativePath: String,
    val fileGeneration: Long? = null,
    val rootRevision: Long = 0L,
    val expectedDigest: String? = null,
    val proposalId: String? = null,
    val isRemoteHost: Boolean = false,
)

/**
 * Single-consumption navigation request for opening, revealing, reviewing, or editing
 * a verified workspace artifact or directory.
 */
data class WorkspaceOpenRequest(
    val requestId: String,
    val ref: WorkspaceFileRef,
    val action: WorkspaceAction,
    val originKey: String,
    val requestedAtElapsedMillis: Long = 0L,
)

/**
 * Typed read classification separating genuine empty files from expected absences,
 * binary payloads, size-exceeded payloads, and read failures.
 */
sealed interface FileRead {
    data class Text(
        val value: String,
        val digest: String,
        val complete: Boolean,
        val byteLength: Long = value.toByteArray(Charsets.UTF_8).size.toLong(),
        val hasUtf8Bom: Boolean = false,
        val lineEnding: String = "\n",
        val endsWithNewline: Boolean = value.endsWith("\n"),
    ) : FileRead

    data object ExpectedAbsent : FileRead
    data object Binary : FileRead
    data object TooLarge : FileRead
    data class Unavailable(val reasonCode: String) : FileRead
}

fun canEditFileRead(now: FileRead, writable: Boolean, deleted: Boolean): Boolean =
    now is FileRead.Text && now.complete && writable && !deleted

enum class WorkspaceArtifactAction {
    CREATED,
    UPDATED,
    DELETED,
    UNDONE,
}

/**
 * Typed receipt emitted directly by host file mutations (write, edit, staged commit,
 * delete, undo) so messages, workbench, and changes tab share one authoritative record
 * without reverse-parsing truncated JSON strings.
 */
data class WorkspaceArtifactReceipt(
    val receiptId: String,
    val chatId: String,
    val runId: RunId,
    val callId: String,
    val rootKey: String,
    val rootAlias: String,
    val environmentKey: String,
    val relativePath: String,
    val fileName: String,
    val action: WorkspaceArtifactAction,
    val digest: String,
    val sizeBytes: Long,
    val timestampMillis: Long,
    val proposalId: String? = null,
    val fileGeneration: Long? = null,
    val isCreate: Boolean = action == WorkspaceArtifactAction.CREATED,
    val verifiedReadback: Boolean = true,
)

sealed interface WorkspaceMutationOutcome {
    data class Applied(
        val verifiedDigest: String,
        val sizeBytes: Long,
        val fileGeneration: Long,
    ) : WorkspaceMutationOutcome

    data class Conflict(val reasonCode: String) : WorkspaceMutationOutcome
    data class Rejected(val reasonCode: String) : WorkspaceMutationOutcome
    data class Uncertain(val reasonCode: String) : WorkspaceMutationOutcome
}
