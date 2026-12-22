package com.kiyori.data.engines

import com.kiyori.capability.engines.RunId
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

enum class StagedWriteState {
    STAGING,
    COMMITTING,
    COMMITTED,
    ABORTED,
    EXPIRED,
}

data class StagedWriteDraft(
    val writeId: String,
    val chatId: String,
    val runId: RunId,
    val rootId: String,
    val rootDirectory: File,
    val relativePath: String,
    val targetFile: File,
    val mode: String, // "create" | "overwrite" | "create_or_overwrite"
    val isCreate: Boolean,
    val frozenBaseDigest: String,
    val explanation: String,
    val grantEpoch: Long,
    val workspaceRevision: Long,
    val draftFile: File,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val state: StagedWriteState = StagedWriteState.STAGING,
    val nextSeq: Int = 0,
    val totalBytes: Long = 0L,
    val chunkDigests: List<String> = emptyList(),
    val receiptJson: String? = null,
)

sealed interface StagedBeginResult {
    data class Created(val draft: StagedWriteDraft) : StagedBeginResult
    data class Rejected(val code: String, val message: String) : StagedBeginResult
}

sealed interface StagedChunkResult {
    data class Accepted(
        val writeId: String,
        val acceptedSeq: Int,
        val nextSeq: Int,
        val totalBytes: Long,
        val remainingBytes: Long,
        val chunkSha256: String,
        val replayed: Boolean,
    ) : StagedChunkResult

    data class Rejected(
        val code: String,
        val message: String,
        val expectedSeq: Int? = null,
        val maxChunkUtf16: Int? = null,
        val maxChunkBytes: Int? = null,
        val maxFileBytes: Long? = null,
    ) : StagedChunkResult
}

sealed interface StagedCommitFreezeResult {
    data class Ready(val draft: StagedWriteDraft, val fullText: String) : StagedCommitFreezeResult
    data class AlreadyCommitted(val draft: StagedWriteDraft, val receiptJson: String) : StagedCommitFreezeResult
    data class Rejected(val code: String, val message: String) : StagedCommitFreezeResult
}

sealed interface StagedAbortResult {
    data class Discarded(val writeId: String) : StagedAbortResult
    data class AlreadyCommitted(val writeId: String, val receiptJson: String) : StagedAbortResult
    data class Rejected(val code: String, val message: String) : StagedAbortResult
}

/**
 * Owns isolated private staged drafts for multi-chunk workspace file writes
 * (`kiyori_fs_write_begin` / `_chunk` / `_status` / `_commit` / `_abort`).
 *
 * Never modifies the target workspace path until explicit freeze + approval + atomic commit via
 * [PatchProposalRepository]. Enforces per-run draft count (2), per-run total byte budget (2 MiB),
 * per-file cap (1 MiB), per-chunk UTF-16 (32,768) & UTF-8 (64 KiB) limits, strict sequential ordering,
 * idempotent same-seq replay, and single-transaction cleanup.
 */
class StagedWorkspaceWriteStore(
    private val stagingRoot: File,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val storeMutex = Mutex()
    private val drafts = ConcurrentHashMap<String, StagedWriteDraft>()

    suspend fun begin(
        chatId: String,
        runId: RunId,
        rootId: String,
        rootDirectory: File,
        relativePath: String,
        targetFile: File,
        mode: String,
        isCreate: Boolean,
        frozenBaseDigest: String,
        explanation: String,
        grantEpoch: Long,
        workspaceRevision: Long,
        ttlMillis: Long = DEFAULT_TTL_MILLIS,
    ): StagedBeginResult = storeMutex.withLock {
        pruneExpiredLocked()
        val activeForRun = drafts.values.filter {
            it.runId == runId && (it.state == StagedWriteState.STAGING || it.state == StagedWriteState.COMMITTING)
        }
        if (activeForRun.size >= MAX_CONCURRENT_DRAFTS_PER_RUN) {
            return@withLock StagedBeginResult.Rejected(
                "STAGED_DRAFT_LIMIT_REACHED",
                "当前回合最多同时暂存 $MAX_CONCURRENT_DRAFTS_PER_RUN 个长文件草稿，请先提交或取消已有草稿。",
            )
        }
        val activeRunBytes = activeForRun.sumOf { it.totalBytes }
        if (activeRunBytes >= MAX_TOTAL_STAGED_BYTES_PER_RUN) {
            return@withLock StagedBeginResult.Rejected(
                "STAGED_RUN_BUDGET_EXHAUSTED",
                "当前回合暂存空间已达上限（${MAX_TOTAL_STAGED_BYTES_PER_RUN} B）。",
            )
        }

        val writeId = "sw_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val runDir = File(stagingRoot, sanitizeSegment(runId.value)).apply { mkdirs() }
        val draftFile = File(runDir, "$writeId.draft")
        try {
            FileOutputStream(draftFile).use { it.fd.sync() }
        } catch (err: Exception) {
            runCatching { draftFile.delete() }
            return@withLock StagedBeginResult.Rejected("STAGING_IO_ERROR", err.message ?: "无法创建暂存草稿")
        }

        val now = clockMillis()
        val draft = StagedWriteDraft(
            writeId = writeId,
            chatId = chatId,
            runId = runId,
            rootId = rootId,
            rootDirectory = rootDirectory,
            relativePath = relativePath,
            targetFile = targetFile,
            mode = mode,
            isCreate = isCreate,
            frozenBaseDigest = frozenBaseDigest,
            explanation = explanation.take(512),
            grantEpoch = grantEpoch,
            workspaceRevision = workspaceRevision,
            draftFile = draftFile,
            createdAtMillis = now,
            expiresAtMillis = now + ttlMillis,
        )
        drafts[writeId] = draft
        StagedBeginResult.Created(draft)
    }

    suspend fun appendChunk(
        writeId: String,
        chatId: String,
        runId: RunId,
        seq: Int,
        content: String,
    ): StagedChunkResult = storeMutex.withLock {
        val draft = drafts[writeId]
            ?: return@withLock StagedChunkResult.Rejected("STAGED_WRITE_NOT_FOUND", "未找到指定暂存草稿")
        if (draft.chatId != chatId || draft.runId != runId) {
            return@withLock StagedChunkResult.Rejected("STAGED_WRITE_SCOPE_MISMATCH", "无权访问其他回合或对话的草稿")
        }
        if (isExpired(draft)) {
            expireDraftLocked(draft)
            return@withLock StagedChunkResult.Rejected("STAGED_WRITE_EXPIRED", "草稿已过期，请重新发起写入")
        }
        if (draft.state != StagedWriteState.STAGING) {
            return@withLock StagedChunkResult.Rejected(
                "STAGED_WRITE_NOT_WRITABLE",
                "草稿当前状态为 ${draft.state.name}，不再接受新分段",
            )
        }
        if (seq < 0) {
            return@withLock StagedChunkResult.Rejected("INVALID_CHUNK_SEQ", "分段序号必须 >= 0", expectedSeq = draft.nextSeq)
        }
        if (content.length > MAX_CHUNK_UTF16) {
            return@withLock StagedChunkResult.Rejected(
                "CHUNK_UTF16_EXCEEDED",
                "单段文本超过 $MAX_CHUNK_UTF16 个 UTF-16 单元",
                maxChunkUtf16 = MAX_CHUNK_UTF16,
                maxChunkBytes = MAX_CHUNK_UTF8_BYTES,
            )
        }
        val chunkBytes = content.toByteArray(Charsets.UTF_8)
        if (chunkBytes.size > MAX_CHUNK_UTF8_BYTES) {
            return@withLock StagedChunkResult.Rejected(
                "CHUNK_BYTES_EXCEEDED",
                "单段 UTF-8 字节数 (${chunkBytes.size}) 超过上限 ($MAX_CHUNK_UTF8_BYTES B)",
                maxChunkUtf16 = MAX_CHUNK_UTF16,
                maxChunkBytes = MAX_CHUNK_UTF8_BYTES,
            )
        }
        val chunkDigest = WorkspaceGrantStore.sha256Hex(chunkBytes)

        // Idempotent replay vs conflict check for already-received sequence numbers.
        if (seq < draft.nextSeq) {
            val prevDigest = draft.chunkDigests.getOrNull(seq)
            return@withLock if (prevDigest == chunkDigest) {
                StagedChunkResult.Accepted(
                    writeId = writeId,
                    acceptedSeq = seq,
                    nextSeq = draft.nextSeq,
                    totalBytes = draft.totalBytes,
                    remainingBytes = (MAX_FILE_BYTES - draft.totalBytes).coerceAtLeast(0L),
                    chunkSha256 = chunkDigest,
                    replayed = true,
                )
            } else {
                StagedChunkResult.Rejected(
                    "CHUNK_CONTENT_CONFLICT",
                    "分段 seq=$seq 已接收过不同内容，禁止覆盖",
                    expectedSeq = draft.nextSeq,
                )
            }
        }
        if (seq > draft.nextSeq) {
            return@withLock StagedChunkResult.Rejected(
                "CHUNK_OUT_OF_ORDER",
                "分段序号跳跃：收到 $seq，期望 ${draft.nextSeq}",
                expectedSeq = draft.nextSeq,
            )
        }

        val nextTotalBytes = draft.totalBytes + chunkBytes.size
        if (nextTotalBytes > MAX_FILE_BYTES) {
            return@withLock StagedChunkResult.Rejected(
                "FILE_TOO_LARGE",
                "累计文件大小 ($nextTotalBytes B) 超过单文件上限 ($MAX_FILE_BYTES B)",
                maxFileBytes = MAX_FILE_BYTES,
            )
        }
        val otherRunBytes = drafts.values
            .filter { it.runId == runId && it.writeId != writeId && (it.state == StagedWriteState.STAGING || it.state == StagedWriteState.COMMITTING) }
            .sumOf { it.totalBytes }
        if (otherRunBytes + nextTotalBytes > MAX_TOTAL_STAGED_BYTES_PER_RUN) {
            return@withLock StagedChunkResult.Rejected(
                "STAGED_RUN_BUDGET_EXHAUSTED",
                "回合暂存总字节数超过上限 ($MAX_TOTAL_STAGED_BYTES_PER_RUN B)",
                maxFileBytes = MAX_FILE_BYTES,
            )
        }

        try {
            FileOutputStream(draft.draftFile, true).use { out ->
                out.write(chunkBytes)
                out.fd.sync()
            }
        } catch (err: Exception) {
            return@withLock StagedChunkResult.Rejected("STAGING_IO_ERROR", err.message ?: "分段写入失败")
        }

        val updated = draft.copy(
            nextSeq = draft.nextSeq + 1,
            totalBytes = nextTotalBytes,
            chunkDigests = draft.chunkDigests + chunkDigest,
        )
        drafts[writeId] = updated
        StagedChunkResult.Accepted(
            writeId = writeId,
            acceptedSeq = seq,
            nextSeq = updated.nextSeq,
            totalBytes = updated.totalBytes,
            remainingBytes = (MAX_FILE_BYTES - updated.totalBytes).coerceAtLeast(0L),
            chunkSha256 = chunkDigest,
            replayed = false,
        )
    }

    suspend fun status(writeId: String, chatId: String, runId: RunId): JSONObject? = storeMutex.withLock {
        val draft = drafts[writeId] ?: return@withLock null
        if (draft.chatId != chatId || draft.runId != runId) return@withLock null
        val effective = if (draft.state == StagedWriteState.STAGING && isExpired(draft)) {
            expireDraftLocked(draft)
        } else {
            draft
        }
        JSONObject()
            .put("writeId", effective.writeId)
            .put("state", effective.state.name)
            .put("rootId", effective.rootId)
            .put("path", effective.relativePath)
            .put("receivedChunks", effective.nextSeq)
            .put("nextSeq", effective.nextSeq)
            .put("totalBytes", effective.totalBytes)
            .put("remainingBytes", (MAX_FILE_BYTES - effective.totalBytes).coerceAtLeast(0L))
            .put("expiresAtMillis", effective.expiresAtMillis)
            .apply {
                if (effective.receiptJson != null) {
                    put("receipt", runCatching { JSONObject(effective.receiptJson) }.getOrNull() ?: effective.receiptJson)
                }
            }
    }

    suspend fun freezeForCommit(
        writeId: String,
        chatId: String,
        runId: RunId,
        expectedChunks: Int,
        expectedTotalBytes: Long,
    ): StagedCommitFreezeResult = storeMutex.withLock {
        val draft = drafts[writeId]
            ?: return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_NOT_FOUND", "未找到指定暂存草稿")
        if (draft.chatId != chatId || draft.runId != runId) {
            return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_SCOPE_MISMATCH", "无权提交其他回合或对话的草稿")
        }
        if (draft.state == StagedWriteState.COMMITTED && draft.receiptJson != null) {
            return@withLock StagedCommitFreezeResult.AlreadyCommitted(draft, draft.receiptJson)
        }
        if (draft.state == StagedWriteState.COMMITTING) {
            return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_COMMIT_IN_PROGRESS", "草稿正在审批或提交中")
        }
        if (draft.state == StagedWriteState.ABORTED) {
            return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_ABORTED", "草稿已取消")
        }
        if (isExpired(draft)) {
            expireDraftLocked(draft)
            return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_EXPIRED", "草稿已过期")
        }
        if (expectedChunks != draft.nextSeq) {
            return@withLock StagedCommitFreezeResult.Rejected(
                "CHUNK_COUNT_MISMATCH",
                "期望分段数 ($expectedChunks) 与已接收分段数 (${draft.nextSeq}) 不一致",
            )
        }
        if (expectedTotalBytes != draft.totalBytes) {
            return@withLock StagedCommitFreezeResult.Rejected(
                "TOTAL_BYTES_MISMATCH",
                "期望总字节数 ($expectedTotalBytes) 与已暂存字节数 (${draft.totalBytes}) 不一致",
            )
        }
        val bytes = runCatching { draft.draftFile.readBytes() }.getOrElse {
            return@withLock StagedCommitFreezeResult.Rejected("STAGING_READ_FAILED", "无法读取暂存草稿")
        }
        if (bytes.size.toLong() != draft.totalBytes || bytes.size > MAX_FILE_BYTES) {
            return@withLock StagedCommitFreezeResult.Rejected("STAGING_INTEGRITY_MISMATCH", "暂存文件长度校验不通过")
        }
        val text = WorkspaceGrantStore.decodeUtf8Strict(bytes, stripBom = false).getOrElse {
            return@withLock StagedCommitFreezeResult.Rejected("INVALID_UTF8_STAGED_CONTENT", "暂存内容不是合法 UTF-8 文本")
        }
        val frozen = draft.copy(state = StagedWriteState.COMMITTING)
        drafts[writeId] = frozen
        StagedCommitFreezeResult.Ready(frozen, text)
    }

    suspend fun completeCommit(writeId: String, receiptJson: String) = storeMutex.withLock {
        val current = drafts[writeId] ?: return@withLock
        runCatching { current.draftFile.delete() }
        drafts[writeId] = current.copy(
            state = StagedWriteState.COMMITTED,
            receiptJson = receiptJson,
        )
    }

    suspend fun releaseCommitLock(writeId: String, abortDraft: Boolean = false) = storeMutex.withLock {
        val current = drafts[writeId] ?: return@withLock
        if (current.state != StagedWriteState.COMMITTING) return@withLock
        if (abortDraft) {
            runCatching { current.draftFile.delete() }
            drafts[writeId] = current.copy(state = StagedWriteState.ABORTED)
        } else {
            drafts[writeId] = current.copy(state = StagedWriteState.STAGING)
        }
    }

    suspend fun abort(writeId: String, chatId: String, runId: RunId): StagedAbortResult = storeMutex.withLock {
        val draft = drafts[writeId]
            ?: return@withLock StagedAbortResult.Rejected("STAGED_WRITE_NOT_FOUND", "未找到指定暂存草稿")
        if (draft.chatId != chatId || draft.runId != runId) {
            return@withLock StagedAbortResult.Rejected("STAGED_WRITE_SCOPE_MISMATCH", "无权取消其他回合或对话的草稿")
        }
        if (draft.state == StagedWriteState.COMMITTED && draft.receiptJson != null) {
            return@withLock StagedAbortResult.AlreadyCommitted(writeId, draft.receiptJson)
        }
        if (draft.state == StagedWriteState.COMMITTING) {
            return@withLock StagedAbortResult.Rejected("STAGED_WRITE_COMMIT_IN_PROGRESS", "草稿正在提交临界区，无法取消")
        }
        runCatching { draft.draftFile.delete() }
        drafts[writeId] = draft.copy(state = StagedWriteState.ABORTED)
        StagedAbortResult.Discarded(writeId)
    }

    suspend fun cleanupRun(runId: RunId) = storeMutex.withLock {
        drafts.values
            .filter { it.runId == runId && it.state != StagedWriteState.COMMITTED }
            .forEach { draft ->
                runCatching { draft.draftFile.delete() }
                drafts[draft.writeId] = draft.copy(state = StagedWriteState.EXPIRED)
            }
    }

    private fun isExpired(draft: StagedWriteDraft): Boolean = clockMillis() > draft.expiresAtMillis

    private fun expireDraftLocked(draft: StagedWriteDraft): StagedWriteDraft {
        runCatching { draft.draftFile.delete() }
        return draft.copy(state = StagedWriteState.EXPIRED).also { drafts[draft.writeId] = it }
    }

    private fun pruneExpiredLocked() {
        drafts.values
            .filter { it.state == StagedWriteState.STAGING && isExpired(it) }
            .forEach { expireDraftLocked(it) }
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64).ifBlank { "run" }

    companion object {
        const val MAX_CONCURRENT_DRAFTS_PER_RUN = 2
        const val MAX_TOTAL_STAGED_BYTES_PER_RUN = 2L * 1024 * 1024
        const val MAX_FILE_BYTES = WorkspaceGrantStore.MAX_FILE_BYTES
        const val MAX_CHUNK_UTF16 = 32_768
        const val MAX_CHUNK_UTF8_BYTES = 64 * 1024
        const val DEFAULT_TTL_MILLIS = 15L * 60 * 1000L
        const val RESERVED_COMMIT_CALLS = 2
    }
}
