package com.kiyori.data.engines

import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.capability.engines.PatchProposalSummary
import com.kiyori.capability.engines.RunId
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PatchProposalRecord(
    val proposalId: String,
    val chatId: String,
    val runId: RunId,
    val grantId: String,
    val grantEpoch: Long,
    val workspaceRevision: Long,
    val fileRef: String,
    val relativePath: String,
    val rootAlias: String,
    val targetFile: File,
    val baseDigest: String,
    val baseBytes: ByteArray,
    val targetDigest: String,
    val targetBytes: ByteArray,
    val unifiedDiff: String,
    val addedLines: Int,
    val removedLines: Int,
    val explanation: String,
    val state: PatchProposalState,
    val updatedAtMillis: Long,
) {
    fun toSummary(): PatchProposalSummary =
        PatchProposalSummary(
            proposalId = proposalId,
            runId = runId,
            fileRef = fileRef,
            relativePath = relativePath,
            rootAlias = rootAlias,
            baseDigest = baseDigest,
            targetDigest = targetDigest,
            addedLines = addedLines,
            removedLines = removedLines,
            explanation = explanation,
            state = state,
            updatedAtMillis = updatedAtMillis,
        )
}

sealed interface WritebackResult {
    data class Applied(val proposalId: String, val verifiedDigest: String) : WritebackResult
    data class AlreadyApplied(val proposalId: String) : WritebackResult
    data class Conflict(val proposalId: String, val reason: String) : WritebackResult
    data class Rejected(val proposalId: String, val reason: String) : WritebackResult
}

/**
 * Manages candidate patches proposed by Codex via `kiyori_propose_patch`.
 * Only the main Kiyori application can write back approved proposals, with per-file serialization,
 * SHA-256 baseline verification, atomic temp-file + fsync + rename, and safe undo checks.
 */
class PatchProposalRepository(
    private val grantStore: WorkspaceGrantStore,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val proposals = ConcurrentHashMap<String, PatchProposalRecord>()
    private val fileLocks = ConcurrentHashMap<String, Mutex>()
    private val _allProposals = MutableStateFlow<List<PatchProposalRecord>>(emptyList())
    val allProposals: StateFlow<List<PatchProposalRecord>> = _allProposals.asStateFlow()

    fun proposalsForChat(chatId: String): List<PatchProposalRecord> =
        proposals.values.filter { it.chatId == chatId }.sortedByDescending { it.updatedAtMillis }

    fun getProposal(proposalId: String): PatchProposalRecord? = proposals[proposalId]

    fun createProposal(
        chatId: String,
        runId: RunId,
        grantId: String,
        fileRef: String,
        expectedBaseDigest: String,
        proposedContent: String,
        explanation: String,
    ): Result<PatchProposalRecord> {
        val grant = grantStore.getValidGrant(grantId)
            ?: return Result.failure(IllegalStateException("WORKSPACE_GRANT_INVALID"))
        val entry = grant.files.firstOrNull { it.fileRef == fileRef }
            ?: return Result.failure(IllegalArgumentException("FILE_NOT_IN_GRANT"))
        val currentBytes = runCatching { WorkspaceGrantStore.readRegular(entry.canonicalFile) }.getOrElse {
            return Result.failure(IllegalStateException("FILE_UNREADABLE"))
        }
        val currentDigest = WorkspaceGrantStore.sha256Hex(currentBytes)
        if (currentDigest != entry.sha256 || currentDigest != expectedBaseDigest) {
            return Result.failure(IllegalStateException("BASELINE_DIGEST_MISMATCH"))
        }

        // Preserve UTF-8 BOM, line endings, and trailing newline semantics.
        val normalizedBody = proposedContent
            .replace("\r\n", "\n")
            .let { if (entry.lineEnding == "\r\n") it.replace("\n", "\r\n") else it }
            .let { body ->
                if (entry.endsWithNewline && !body.endsWith(entry.lineEnding)) body + entry.lineEnding else body
            }
        val bodyBytes = normalizedBody.toByteArray(Charsets.UTF_8)
        val targetBytes = if (entry.hasUtf8Bom) {
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bodyBytes
        } else {
            bodyBytes
        }
        if (targetBytes.size > WorkspaceGrantStore.MAX_FILE_BYTES) {
            return Result.failure(IllegalArgumentException("PROPOSED_FILE_TOO_LARGE"))
        }

        val oldText = stripBomUtf8(currentBytes)
        val newText = stripBomUtf8(targetBytes)
        val (diff, added, removed) = computeSimpleUnifiedDiff(entry.relativePath, oldText, newText)
        val proposal = PatchProposalRecord(
            proposalId = "pp_${UUID.randomUUID()}",
            chatId = chatId,
            runId = runId,
            grantId = grant.grantId,
            grantEpoch = grant.grantEpoch,
            workspaceRevision = grant.workspaceRevision,
            fileRef = entry.fileRef,
            relativePath = entry.relativePath,
            rootAlias = grant.rootAlias,
            targetFile = entry.canonicalFile,
            baseDigest = currentDigest,
            baseBytes = currentBytes,
            targetDigest = WorkspaceGrantStore.sha256Hex(targetBytes),
            targetBytes = targetBytes,
            unifiedDiff = diff,
            addedLines = added,
            removedLines = removed,
            explanation = explanation.take(512),
            state = PatchProposalState.PENDING_REVIEW,
            updatedAtMillis = clockMillis(),
        )
        proposals[proposal.proposalId] = proposal
        publishSnapshot()
        return Result.success(proposal)
    }

    suspend fun approveAndApply(
        proposalId: String,
        expectedBaseDigest: String,
        expectedTargetDigest: String,
        expectedGrantEpoch: Long,
    ): WritebackResult {
        val initial = proposals[proposalId]
            ?: return WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
        val mutex = fileLocks.computeIfAbsent(initial.targetFile.absolutePath) { Mutex() }
        return mutex.withLock {
            val current = proposals[proposalId]
                ?: return@withLock WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
            if (current.state == PatchProposalState.APPLIED) {
                return@withLock WritebackResult.AlreadyApplied(proposalId)
            }
            if (current.state != PatchProposalState.PENDING_REVIEW && current.state != PatchProposalState.APPROVED) {
                return@withLock WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_PENDING:${current.state}")
            }
            if (current.baseDigest != expectedBaseDigest ||
                current.targetDigest != expectedTargetDigest ||
                current.grantEpoch != expectedGrantEpoch
            ) {
                return@withLock WritebackResult.Rejected(proposalId, "APPROVAL_BINDING_MISMATCH")
            }
            val grant = grantStore.getValidGrant(current.grantId)
            if (grant == null || grant.grantEpoch != expectedGrantEpoch) {
                updateState(current, PatchProposalState.EXPIRED)
                return@withLock WritebackResult.Rejected(proposalId, "WORKSPACE_GRANT_EXPIRED")
            }
            val diskBytes = runCatching { WorkspaceGrantStore.readRegular(current.targetFile) }.getOrElse {
                return@withLock WritebackResult.Conflict(proposalId, "DISK_UNREADABLE")
            }
            val diskDigest = WorkspaceGrantStore.sha256Hex(diskBytes)
            if (diskDigest == current.targetDigest) {
                updateState(current, PatchProposalState.APPLIED)
                return@withLock WritebackResult.AlreadyApplied(proposalId)
            }
            if (diskDigest != current.baseDigest) {
                updateState(current, PatchProposalState.CONFLICT)
                return@withLock WritebackResult.Conflict(proposalId, "FILE_MODIFIED_EXTERNALLY")
            }

            try {
                replaceVerified(current, current.targetBytes, current.baseDigest)
                val readBackDigest = WorkspaceGrantStore.sha256Hex(WorkspaceGrantStore.readRegular(current.targetFile))
                if (readBackDigest != current.targetDigest) {
                    updateState(current, PatchProposalState.CONFLICT)
                    return@withLock WritebackResult.Conflict(proposalId, "POST_WRITE_DIGEST_MISMATCH")
                }
                updateState(current, PatchProposalState.APPLIED)
                WritebackResult.Applied(proposalId, readBackDigest)
            } catch (_: Exception) {
                WritebackResult.Conflict(proposalId, "WRITEBACK_IO_ERROR")
            }
        }
    }

    fun reject(proposalId: String): Boolean {
        val current = proposals[proposalId] ?: return false
        if (current.state != PatchProposalState.PENDING_REVIEW) return false
        updateState(current, PatchProposalState.REJECTED)
        return true
    }

    suspend fun undoApplied(proposalId: String): WritebackResult {
        val initial = proposals[proposalId]
            ?: return WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
        val mutex = fileLocks.computeIfAbsent(initial.targetFile.absolutePath) { Mutex() }
        return mutex.withLock {
            val current = proposals[proposalId]
                ?: return@withLock WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
            if (current.state != PatchProposalState.APPLIED) {
                return@withLock WritebackResult.Rejected(proposalId, "NOT_APPLIED")
            }
            val diskBytes = runCatching { WorkspaceGrantStore.readRegular(current.targetFile) }.getOrElse {
                return@withLock WritebackResult.Conflict(proposalId, "DISK_UNREADABLE")
            }
            if (WorkspaceGrantStore.sha256Hex(diskBytes) != current.targetDigest) {
                return@withLock WritebackResult.Conflict(proposalId, "MODIFIED_SINCE_APPLY_USE_REVERSE_DIFF")
            }
            try {
                replaceVerified(current, current.baseBytes, current.targetDigest)
                check(WorkspaceGrantStore.sha256Hex(WorkspaceGrantStore.readRegular(current.targetFile)) == current.baseDigest)
            } catch (_: Exception) {
                return@withLock WritebackResult.Conflict(proposalId, "UNDO_FAILED")
            }
            updateState(current, PatchProposalState.UNDONE)
            WritebackResult.Applied(proposalId, current.baseDigest)
        }
    }

    private fun replaceVerified(record: PatchProposalRecord, content: ByteArray, expected: String) {
        val target = record.targetFile
        val parent = requireNotNull(target.parentFile)
        check(parent.canonicalFile == parent)
        val tmp = File.createTempFile(".kiyori_patch_", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { it.write(content); it.fd.sync() }
            check(WorkspaceGrantStore.sha256Hex(WorkspaceGrantStore.readRegular(target)) == expected)
            check(grantStore.getValidGrant(record.grantId)?.chatId == record.chatId)
            check(proposals[record.proposalId]?.state == record.state)
            java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun expireForChat(chatId: String) {
        proposals.values
            .filter { it.chatId == chatId && it.state == PatchProposalState.PENDING_REVIEW }
            .forEach { proposals[it.proposalId] = it.copy(state = PatchProposalState.EXPIRED, updatedAtMillis = clockMillis()) }
        publishSnapshot()
    }

    private fun updateState(record: PatchProposalRecord, next: PatchProposalState) {
        proposals[record.proposalId] = record.copy(state = next, updatedAtMillis = clockMillis())
        publishSnapshot()
    }

    private fun publishSnapshot() {
        _allProposals.value = proposals.values.sortedByDescending { it.updatedAtMillis }
    }

    private fun stripBomUtf8(bytes: ByteArray): String {
        val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        return String(bytes, if (hasBom) 3 else 0, bytes.size - if (hasBom) 3 else 0, Charsets.UTF_8)
    }

    private fun computeSimpleUnifiedDiff(path: String, oldText: String, newText: String): Triple<String, Int, Int> {
        val oldLines = oldText.replace("\r\n", "\n").lines()
        val newLines = newText.replace("\r\n", "\n").lines()
        var added = 0
        var removed = 0
        val sb = StringBuilder()
        sb.appendLine("--- a/$path")
        sb.appendLine("+++ b/$path")
        val maxLen = maxOf(oldLines.size, newLines.size)
        for (i in 0 until maxLen) {
            val o = oldLines.getOrNull(i)
            val n = newLines.getOrNull(i)
            when {
                o == n && o != null -> sb.appendLine(" $o")
                else -> {
                    if (o != null) {
                        sb.appendLine("-$o")
                        removed++
                    }
                    if (n != null) {
                        sb.appendLine("+$n")
                        added++
                    }
                }
            }
        }
        return Triple(sb.toString(), added, removed)
    }
}
