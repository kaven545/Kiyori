package com.kiyori.data.engines

import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.capability.engines.PatchProposalSummary
import com.kiyori.capability.engines.RunId
import java.io.File
import java.io.FileOutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
    val isCreate: Boolean = false,
    val diffTruncated: Boolean = false,
    val fileDeletedAfterApply: Boolean = false,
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
    data class Uncertain(val proposalId: String, val reason: String) : WritebackResult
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
        lineEndingPolicy: LineEndingPolicy = LineEndingPolicy.PRESERVE_EXISTING,
        bomPolicy: BomPolicy = BomPolicy.PRESERVE_EXISTING,
    ): Result<PatchProposalRecord> {
        val grant = grantStore.getValidGrant(grantId)
            ?: return Result.failure(IllegalStateException("WORKSPACE_GRANT_INVALID"))
        val entry = grant.files.firstOrNull { it.fileRef == fileRef }
            ?: return Result.failure(IllegalArgumentException("FILE_NOT_IN_GRANT"))
        val isCreate = !entry.baseExists
        val currentBytes: ByteArray
        val currentDigest: String
        if (isCreate) {
            if (Files.exists(entry.canonicalFile.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                return Result.failure(IllegalStateException("FILE_ALREADY_EXISTS"))
            }
            if (expectedBaseDigest != WorkspaceGrantStore.ABSENT_BASE_DIGEST) {
                return Result.failure(IllegalStateException("BASELINE_DIGEST_MISMATCH"))
            }
            currentBytes = ByteArray(0)
            currentDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST
        } else {
            currentBytes = runCatching { WorkspaceGrantStore.readRegular(entry.canonicalFile) }.getOrElse {
                return Result.failure(IllegalStateException("FILE_UNREADABLE"))
            }
            currentDigest = WorkspaceGrantStore.sha256Hex(currentBytes)
            if (currentDigest != entry.sha256 || currentDigest != expectedBaseDigest) {
                return Result.failure(IllegalStateException("BASELINE_DIGEST_MISMATCH"))
            }
        }

        val normalizedBody = WorkspaceTextLineEndings.applyPolicy(
            content = proposedContent,
            policy = lineEndingPolicy,
            isCreate = isCreate,
            existingLineEnding = entry.lineEnding,
            existingEndsWithNewline = entry.endsWithNewline,
        )
        val bodyBytes = normalizedBody.toByteArray(Charsets.UTF_8)
        val writeBom = WorkspaceTextLineEndings.resolveUtf8Bom(
            content = proposedContent,
            policy = bomPolicy,
            isCreate = isCreate,
            existingHasBom = !isCreate && entry.hasUtf8Bom,
        )
        val targetBytes = if (writeBom) {
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bodyBytes
        } else {
            bodyBytes
        }
        if (targetBytes.size > WorkspaceGrantStore.MAX_FILE_BYTES) {
            return Result.failure(IllegalArgumentException("PROPOSED_FILE_TOO_LARGE"))
        }

        val oldText = if (isCreate) "" else stripBomUtf8(currentBytes)
        val newText = stripBomUtf8(targetBytes)
        val oldHasBom = !isCreate && entry.hasUtf8Bom
        val diffResult = computeBoundedUnifiedDiff(entry.relativePath, oldText, newText, isCreate, oldHasBom, writeBom)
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
            unifiedDiff = diffResult.unifiedDiff,
            addedLines = diffResult.addedLines,
            removedLines = diffResult.removedLines,
            explanation = explanation.take(512),
            state = PatchProposalState.PENDING_REVIEW,
            updatedAtMillis = clockMillis(),
            isCreate = isCreate,
            diffTruncated = diffResult.truncated,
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
    ): WritebackResult = withContext(Dispatchers.IO) {
        val initial = proposals[proposalId]
            ?: return@withContext WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
        val mutex = WorkspaceMutationCoordinator.lockFor(initial.targetFile)
        mutex.withLock {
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

            if (current.isCreate) {
                if (Files.exists(current.targetFile.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    updateState(current, PatchProposalState.CONFLICT)
                    return@withLock WritebackResult.Conflict(proposalId, "FILE_ALREADY_EXISTS")
                }
                val committed = try {
                    createVerifiedNewFile(current, grant)
                } catch (_: FileAlreadyExistsException) {
                    updateState(current, PatchProposalState.CONFLICT)
                    return@withLock WritebackResult.Conflict(proposalId, "FILE_ALREADY_EXISTS")
                } catch (_: SecurityException) {
                    updateState(current, PatchProposalState.REJECTED)
                    return@withLock WritebackResult.Rejected(proposalId, "SYMLINK_OR_PATH_VIOLATION")
                } catch (_: Exception) {
                    return@withLock WritebackResult.Conflict(proposalId, "WRITEBACK_IO_ERROR")
                }
                if (!committed) {
                    return@withLock WritebackResult.Conflict(proposalId, "WRITEBACK_IO_ERROR")
                }
                val readBackDigest = runCatching {
                    WorkspaceGrantStore.sha256Hex(WorkspaceGrantStore.readRegular(current.targetFile.canonicalFile))
                }.getOrNull()
                if (readBackDigest == null) {
                    return@withLock WritebackResult.Uncertain(proposalId, "POST_WRITE_READBACK_UNAVAILABLE")
                }
                if (readBackDigest != current.targetDigest) {
                    updateState(current, PatchProposalState.CONFLICT)
                    return@withLock WritebackResult.Conflict(proposalId, "POST_WRITE_DIGEST_MISMATCH")
                }
                updateState(current, PatchProposalState.APPLIED)
                return@withLock WritebackResult.Applied(proposalId, readBackDigest)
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
            } catch (_: Exception) {
                return@withLock WritebackResult.Conflict(proposalId, "WRITEBACK_IO_ERROR")
            }
            val readBackDigest = runCatching {
                WorkspaceGrantStore.sha256Hex(WorkspaceGrantStore.readRegular(current.targetFile))
            }.getOrNull()
            if (readBackDigest == null) {
                return@withLock WritebackResult.Uncertain(proposalId, "POST_WRITE_READBACK_UNAVAILABLE")
            }
            if (readBackDigest != current.targetDigest) {
                updateState(current, PatchProposalState.CONFLICT)
                return@withLock WritebackResult.Conflict(proposalId, "POST_WRITE_DIGEST_MISMATCH")
            }
            updateState(current, PatchProposalState.APPLIED)
            WritebackResult.Applied(proposalId, readBackDigest)
        }
    }

    fun reject(proposalId: String): Boolean {
        val current = proposals[proposalId] ?: return false
        if (current.state != PatchProposalState.PENDING_REVIEW) return false
        updateState(current, PatchProposalState.REJECTED)
        return true
    }

    suspend fun undoApplied(proposalId: String): WritebackResult = withContext(Dispatchers.IO) {
        val initial = proposals[proposalId]
            ?: return@withContext WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
        val mutex = WorkspaceMutationCoordinator.lockFor(initial.targetFile)
        mutex.withLock {
            val current = proposals[proposalId]
                ?: return@withLock WritebackResult.Rejected(proposalId, "PROPOSAL_NOT_FOUND")
            if (current.state != PatchProposalState.APPLIED) {
                return@withLock WritebackResult.Rejected(proposalId, "NOT_APPLIED")
            }
            if (current.fileDeletedAfterApply) {
                return@withLock WritebackResult.Rejected(proposalId, "UNDO_TARGET_DELETED")
            }
            val grant = grantStore.getValidGrant(current.grantId)
            if (grant == null || grant.chatId != current.chatId || grant.grantEpoch != current.grantEpoch) {
                return@withLock WritebackResult.Rejected(proposalId, "WORKSPACE_GRANT_EXPIRED")
            }
            if (!current.isCreate && current.baseDigest == current.targetDigest) {
                return@withLock WritebackResult.Rejected(proposalId, "NO_OP_NOT_UNDOABLE")
            }
            val diskBytes = runCatching { WorkspaceGrantStore.readRegular(current.targetFile) }.getOrElse {
                return@withLock WritebackResult.Conflict(proposalId, "DISK_UNREADABLE")
            }
            if (WorkspaceGrantStore.sha256Hex(diskBytes) != current.targetDigest) {
                return@withLock WritebackResult.Conflict(proposalId, "MODIFIED_SINCE_APPLY_USE_REVERSE_DIFF")
            }
            if (current.isCreate) {
                try {
                    check(Files.isRegularFile(current.targetFile.toPath(), LinkOption.NOFOLLOW_LINKS))
                    Files.delete(current.targetFile.toPath())
                    check(!Files.exists(current.targetFile.toPath(), LinkOption.NOFOLLOW_LINKS))
                } catch (_: Exception) {
                    return@withLock WritebackResult.Conflict(proposalId, "UNDO_DELETE_FAILED")
                }
                updateState(current, PatchProposalState.UNDONE)
                return@withLock WritebackResult.Applied(proposalId, WorkspaceGrantStore.ABSENT_BASE_DIGEST)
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

    /**
     * Creates a new file without ever overwriting an existing target. Parent directories inside
     * the granted root are validated segment-by-segment before creation, and the final target is
     * created with OS-level `CREATE_NEW` exclusion so concurrent creators trigger conflict instead
     * of silent overwrite.
     */
    private fun createVerifiedNewFile(record: PatchProposalRecord, grant: WorkspaceGrantRecord): Boolean {
        val rootPath = grant.rootDirectory.canonicalFile.toPath()
        val targetPath = record.targetFile.toPath().normalize()
        if (!targetPath.startsWith(rootPath) || targetPath == rootPath) {
            throw SecurityException("OUTSIDE_ROOT")
        }
        val parentPath = requireNotNull(targetPath.parent)
        ensureSafeDirectories(rootPath, parentPath)
        val canonicalParent = parentPath.toFile().canonicalFile.toPath()
        if (!canonicalParent.startsWith(rootPath) || Files.isSymbolicLink(canonicalParent)) {
            throw SecurityException("PARENT_SYMLINK_VIOLATION")
        }
        val finalTarget = canonicalParent.resolve(targetPath.fileName)
        if (Files.exists(finalTarget, LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(finalTarget.toString())
        }
        check(grantStore.getValidGrant(record.grantId)?.chatId == record.chatId)
        check(proposals[record.proposalId]?.state == record.state)

        // Stage into sibling temp file + fsync, then link atomically without overwrite when supported,
        // falling back to CREATE_NEW + fsync (never REPLACE_EXISTING on create!).
        val tmp = File.createTempFile(".kiyori_create_", ".tmp", canonicalParent.toFile())
        try {
            FileOutputStream(tmp).use { out ->
                out.write(record.targetBytes)
                out.fd.sync()
            }
            try {
                Files.createLink(finalTarget, tmp.toPath())
                return true
            } catch (exists: FileAlreadyExistsException) {
                throw exists
            } catch (_: UnsupportedOperationException) {
                // Filesystems like Android FUSE/SDCardFS may not support hard links; use CREATE_NEW.
            } catch (_: java.io.IOException) {
                if (Files.exists(finalTarget, LinkOption.NOFOLLOW_LINKS)) {
                    throw FileAlreadyExistsException(finalTarget.toString())
                }
            }
            java.nio.channels.FileChannel.open(
                finalTarget,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE,
            ).use { ch ->
                val buf = java.nio.ByteBuffer.wrap(record.targetBytes)
                while (buf.hasRemaining()) {
                    ch.write(buf)
                }
                ch.force(true)
            }
            return true
        } finally {
            tmp.delete()
        }
    }

    private fun ensureSafeDirectories(rootPath: java.nio.file.Path, targetDir: java.nio.file.Path) {
        if (targetDir == rootPath) return
        val rel = rootPath.relativize(targetDir)
        var current = rootPath
        for (i in 0 until rel.nameCount) {
            val segment = rel.getName(i).toString()
            if (WorkspaceGrantStore.isSensitivePath(segment)) {
                throw SecurityException("SENSITIVE_SEGMENT")
            }
            current = current.resolve(segment)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw SecurityException("SYMLINK_OR_FILE_SEGMENT")
                }
            } else {
                Files.createDirectory(current)
            }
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
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            tmp.delete()
        }
    }

    fun invalidateUndoForDeletedTarget(chatId: String, canonicalFile: File) {
        val targetKey = runCatching { canonicalFile.canonicalFile.absolutePath }.getOrElse { canonicalFile.absolutePath }
        var changed = false
        proposals.values.forEach { record ->
            if (record.chatId == chatId && record.state == PatchProposalState.APPLIED && !record.fileDeletedAfterApply) {
                val recKey = runCatching { record.targetFile.canonicalFile.absolutePath }.getOrElse { record.targetFile.absolutePath }
                if (recKey == targetKey) {
                    proposals[record.proposalId] = record.copy(
                        fileDeletedAfterApply = true,
                        updatedAtMillis = clockMillis(),
                    )
                    changed = true
                }
            }
        }
        if (changed) publishSnapshot()
    }

    fun expireForChat(chatId: String) {
        proposals.values
            .filter { it.chatId == chatId && it.state == PatchProposalState.PENDING_REVIEW }
            .forEach { proposals[it.proposalId] = it.copy(state = PatchProposalState.EXPIRED, updatedAtMillis = clockMillis()) }
        publishSnapshot()
    }

    private fun updateState(record: PatchProposalRecord, next: PatchProposalState) {
        proposals[record.proposalId] = record.copy(state = next, updatedAtMillis = clockMillis())
        evictOldSettledPayloads()
        publishSnapshot()
    }

    private fun evictOldSettledPayloads() {
        if (proposals.size <= MAX_RETAINED_PROPOSALS) return
        val settled = proposals.values
            .filter { it.state != PatchProposalState.PENDING_REVIEW && it.state != PatchProposalState.APPROVED }
            .sortedBy { it.updatedAtMillis }
        val excess = (proposals.size - MAX_RETAINED_PROPOSALS).coerceAtLeast(0)
        settled.take(excess).forEach { old ->
            proposals[old.proposalId] = old.copy(
                baseBytes = ByteArray(0),
                targetBytes = ByteArray(0),
                unifiedDiff = "",
                diffTruncated = true,
            )
        }
    }

    private fun publishSnapshot() {
        _allProposals.value = proposals.values.sortedByDescending { it.updatedAtMillis }
    }

    private fun stripBomUtf8(bytes: ByteArray): String {
        val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        return String(bytes, if (hasBom) 3 else 0, bytes.size - if (hasBom) 3 else 0, Charsets.UTF_8)
    }

    private data class DiffSummary(
        val unifiedDiff: String,
        val addedLines: Int,
        val removedLines: Int,
        val truncated: Boolean,
    )

    private fun splitLogicalLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val normalized = text.replace("\r\n", "\n")
        val trimmedTrailing = if (normalized.endsWith("\n")) normalized.dropLast(1) else normalized
        return if (trimmedTrailing.isEmpty()) listOf("") else trimmedTrailing.split('\n')
    }

    private fun computeBoundedUnifiedDiff(
        path: String,
        oldText: String,
        newText: String,
        isCreate: Boolean,
        oldHasBom: Boolean = false,
        newHasBom: Boolean = false,
    ): DiffSummary {
        val oldLines = if (isCreate) emptyList() else splitLogicalLines(oldText)
        val newLines = splitLogicalLines(newText)
        val hasLongLine = oldLines.any { it.length > MAX_DIFF_LINE_CHARS } ||
            newLines.any { it.length > MAX_DIFF_LINE_CHARS }
        if (oldLines.size > MAX_DIFF_LINES || newLines.size > MAX_DIFF_LINES || hasLongLine) {
            val summary = buildString {
                appendLine(if (isCreate) "--- /dev/null" else "--- a/$path")
                appendLine("+++ b/$path")
                appendLine("@@ 差异未完整计算（文件过大或单行过长：${oldLines.size} → ${newLines.size} 行） @@")
            }
            return DiffSummary(
                unifiedDiff = summary,
                addedLines = if (isCreate) newLines.size else 0,
                removedLines = 0,
                truncated = true,
            )
        }
        var added = 0
        var removed = 0
        var truncated = false
        val sb = StringBuilder()
        sb.appendLine(if (isCreate) "--- /dev/null" else "--- a/$path")
        sb.appendLine("+++ b/$path")
        val maxLen = maxOf(oldLines.size, newLines.size)
        for (i in 0 until maxLen) {
            val o = oldLines.getOrNull(i)
            val n = newLines.getOrNull(i)
            when {
                o == n && o != null -> {
                    if (sb.length < MAX_DIFF_CHARS) sb.appendLine(" $o") else truncated = true
                }
                else -> {
                    if (o != null) {
                        if (sb.length < MAX_DIFF_CHARS) sb.appendLine("-$o") else truncated = true
                        removed++
                    }
                    if (n != null) {
                        if (sb.length < MAX_DIFF_CHARS) sb.appendLine("+$n") else truncated = true
                        added++
                    }
                }
            }
        }
        if (truncated) {
            sb.appendLine("@@ 差异未完整计算（已达预览上限） @@")
        } else if (!isCreate && added == 0 && removed == 0 && (oldText != newText || oldHasBom != newHasBom)) {
            if (oldText != newText) {
                val oldEol = WorkspaceTextLineEndings.detect(oldText)
                val newEol = WorkspaceTextLineEndings.detect(newText)
                sb.appendLine("@@ 仅换行符或末尾换行变更 ($oldEol -> $newEol) @@")
            }
            if (oldHasBom != newHasBom) {
                val fromBom = if (oldHasBom) "present" else "absent"
                val toBom = if (newHasBom) "present" else "absent"
                sb.appendLine("@@ UTF-8 BOM 变更 ($fromBom -> $toBom) @@")
            }
        }
        return DiffSummary(sb.toString(), added, removed, truncated)
    }

    companion object {
        private const val MAX_DIFF_LINES = 6000
        private const val MAX_DIFF_LINE_CHARS = 16_384
        private const val MAX_DIFF_CHARS = 256 * 1024
        private const val MAX_RETAINED_PROPOSALS = 128
    }
}
