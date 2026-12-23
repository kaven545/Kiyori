package com.kiyori.data.engines

import com.kiyori.capability.engines.RunId
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class StagedWriteState {
    STAGING,
    COMMITTING,
    COMMITTED,
    ABORTED,
    EXPIRED,
    UNCERTAIN,
    QUARANTINED,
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
    val draftFile: File, // Per-draft directory or primary manifest anchor inside private stagingRoot
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val state: StagedWriteState = StagedWriteState.STAGING,
    val nextSeq: Int = 0,
    val totalBytes: Long = 0L,
    val chunkDigests: List<String> = emptyList(),
    val chunkByteLengths: List<Int> = emptyList(),
    val receiptJson: String? = null,
    val uncertainReason: String? = null,
    val lineEndingPolicy: LineEndingPolicy = LineEndingPolicy.AS_INPUT,
    val bomPolicy: BomPolicy = BomPolicy.AS_INPUT,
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

data class StagedOrphanReconcileReport(
    val quarantinedCount: Int,
    val prunedCount: Int,
)

/**
 * Owns isolated private staged drafts for multi-chunk workspace file writes
 * (`kiyori_fs_write_begin` / `_chunk` / `_status` / `_commit` / `_abort`).
 *
 * Hardened invariants (G3):
 * 1. Only `STAGING -> EXPIRED` transitions are permitted; late chunks or `cleanupRun` NEVER
 *    expire, overwrite, or delete `COMMITTING`, `COMMITTED`, or `UNCERTAIN` drafts.
 * 2. Each chunk is written to an isolated per-seq segment file via temp + fsync + atomic move
 *    on `Dispatchers.IO` under a per-draft mutex (never holding the global store lock across
 *    `fd.sync`), preventing partial-append tail corruption on I/O failure or crash.
 * 3. `freezeForCommit` verifies every chunk's byte length and SHA-256 digest before assembling,
 *    detecting same-length corruption and rejecting unpaired UTF-16 surrogates at chunk intake.
 * 4. Every draft maintains a private manifest file so startup reconciliation can safely
 *    quarantine uncertain/orphaned drafts without trusting orphan files as authorization.
 */
class StagedWorkspaceWriteStore(
    private val stagingRoot: File,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val storeMutex = Mutex()
    private val draftLocks = ConcurrentHashMap<String, Mutex>()
    private val drafts = ConcurrentHashMap<String, StagedWriteDraft>()
    private val pendingReservedBytesByRun = ConcurrentHashMap<String, Long>()

    private fun draftLock(writeId: String): Mutex =
        draftLocks.computeIfAbsent(writeId) { Mutex() }

    private fun draftDirFor(draft: StagedWriteDraft): File =
        File(draft.draftFile.parentFile ?: stagingRoot, "${draft.writeId}.d")

    private fun segmentFileFor(draft: StagedWriteDraft, seq: Int): File =
        File(draftDirFor(draft), "seg_%05d.part".format(seq))

    private fun manifestFileFor(draft: StagedWriteDraft): File =
        File(draftDirFor(draft), "manifest.json")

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
        lineEndingPolicy: LineEndingPolicy = LineEndingPolicy.AS_INPUT,
        bomPolicy: BomPolicy = BomPolicy.AS_INPUT,
    ): StagedBeginResult {
        val writeId = "sw_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val runDir = File(stagingRoot, sanitizeSegment(runId.value))
        val anchorFile = File(runDir, "$writeId.draft")
        val now = clockMillis()

        val draft = storeMutex.withLock {
            pruneExpiredLocked()
            val activeForRun = drafts.values.filter {
                it.runId == runId && (it.state == StagedWriteState.STAGING || it.state == StagedWriteState.COMMITTING)
            }
            if (activeForRun.size >= MAX_CONCURRENT_DRAFTS_PER_RUN) {
                return StagedBeginResult.Rejected(
                    "STAGED_DRAFT_LIMIT_REACHED",
                    "当前回合最多同时暂存 $MAX_CONCURRENT_DRAFTS_PER_RUN 个长文件草稿，请先提交或取消已有草稿。",
                )
            }
            val activeRunBytes = activeForRun.sumOf { it.totalBytes } +
                (pendingReservedBytesByRun[runId.value] ?: 0L)
            if (activeRunBytes >= MAX_TOTAL_STAGED_BYTES_PER_RUN) {
                return StagedBeginResult.Rejected(
                    "STAGED_RUN_BUDGET_EXHAUSTED",
                    "当前回合暂存空间已达上限（${MAX_TOTAL_STAGED_BYTES_PER_RUN} B）。",
                )
            }
            val created = StagedWriteDraft(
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
                draftFile = anchorFile,
                createdAtMillis = now,
                expiresAtMillis = now + ttlMillis,
                lineEndingPolicy = lineEndingPolicy,
                bomPolicy = bomPolicy,
            )
            drafts[writeId] = created
            created
        }

        val ioOk = withContext(Dispatchers.IO) {
            runCatching {
                runDir.mkdirs()
                draftDirFor(draft).mkdirs()
                writeManifestAtomic(draft)
                true
            }.getOrElse { false }
        }
        if (!ioOk) {
            storeMutex.withLock {
                drafts.remove(writeId)
                draftLocks.remove(writeId)
            }
            withContext(Dispatchers.IO) { deleteDraftArtifacts(draft) }
            return StagedBeginResult.Rejected("STAGING_IO_ERROR", "无法创建暂存草稿目录或清单")
        }
        return StagedBeginResult.Created(draft)
    }

    suspend fun appendChunk(
        writeId: String,
        chatId: String,
        runId: RunId,
        seq: Int,
        content: String,
    ): StagedChunkResult {
        if (hasUnpairedSurrogate(content)) {
            return StagedChunkResult.Rejected(
                "INVALID_UTF16_SURROGATE",
                "分段文本包含未配对的 UTF-16 代理项，请按码点边界分片。",
                maxChunkUtf16 = MAX_CHUNK_UTF16,
                maxChunkBytes = MAX_CHUNK_UTF8_BYTES,
            )
        }
        if (content.length > MAX_CHUNK_UTF16) {
            return StagedChunkResult.Rejected(
                "CHUNK_UTF16_EXCEEDED",
                "单段文本超过 $MAX_CHUNK_UTF16 个 UTF-16 单元",
                maxChunkUtf16 = MAX_CHUNK_UTF16,
                maxChunkBytes = MAX_CHUNK_UTF8_BYTES,
            )
        }
        val chunkBytes = content.toByteArray(Charsets.UTF_8)
        if (chunkBytes.size > MAX_CHUNK_UTF8_BYTES) {
            return StagedChunkResult.Rejected(
                "CHUNK_BYTES_EXCEEDED",
                "单段 UTF-8 字节数 (${chunkBytes.size}) 超过上限 ($MAX_CHUNK_UTF8_BYTES B)",
                maxChunkUtf16 = MAX_CHUNK_UTF16,
                maxChunkBytes = MAX_CHUNK_UTF8_BYTES,
            )
        }
        val chunkDigest = WorkspaceGrantStore.sha256Hex(chunkBytes)

        return draftLock(writeId).withLock {
            // Phase 1: short store lock — check state BEFORE expiry, validate sequence & atomically reserve bytes.
            val snapshot: StagedWriteDraft
            val reservedDelta: Long
            val earlyReturn: StagedChunkResult? = storeMutex.withLock {
                val draft = drafts[writeId]
                    ?: return@withLock StagedChunkResult.Rejected("STAGED_WRITE_NOT_FOUND", "未找到指定暂存草稿")
                if (draft.chatId != chatId || draft.runId != runId) {
                    return@withLock StagedChunkResult.Rejected("STAGED_WRITE_SCOPE_MISMATCH", "无权访问其他回合或对话的草稿")
                }
                // Check non-STAGING state BEFORE checking TTL so COMMITTING/COMMITTED/UNCERTAIN are NEVER expired.
                if (draft.state != StagedWriteState.STAGING) {
                    return@withLock StagedChunkResult.Rejected(
                        "STAGED_WRITE_NOT_WRITABLE",
                        "草稿当前状态为 ${draft.state.name}，不再接受新分段",
                    )
                }
                if (isExpired(draft)) {
                    expireDraftLocked(draft)
                    return@withLock StagedChunkResult.Rejected("STAGED_WRITE_EXPIRED", "草稿已过期，请重新发起写入")
                }
                if (seq < 0) {
                    return@withLock StagedChunkResult.Rejected(
                        "INVALID_CHUNK_SEQ",
                        "分段序号必须 >= 0",
                        expectedSeq = draft.nextSeq,
                    )
                }
                if (seq < draft.nextSeq) {
                    val prevDigest = draft.chunkDigests.getOrNull(seq)
                    val prevLen = draft.chunkByteLengths.getOrNull(seq)
                    return@withLock if (prevDigest == chunkDigest && prevLen == chunkBytes.size) {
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
                val activeRunBytes = drafts.values
                    .filter { it.runId == runId && (it.state == StagedWriteState.STAGING || it.state == StagedWriteState.COMMITTING) }
                    .sumOf { it.totalBytes }
                val pendingBytes = pendingReservedBytesByRun[runId.value] ?: 0L
                if (activeRunBytes + pendingBytes + chunkBytes.size > MAX_TOTAL_STAGED_BYTES_PER_RUN) {
                    return@withLock StagedChunkResult.Rejected(
                        "STAGED_RUN_BUDGET_EXHAUSTED",
                        "回合暂存总字节数超过上限 ($MAX_TOTAL_STAGED_BYTES_PER_RUN B)",
                        maxFileBytes = MAX_FILE_BYTES,
                    )
                }
                pendingReservedBytesByRun[runId.value] = pendingBytes + chunkBytes.size
                null
            }
            if (earlyReturn != null) return@withLock earlyReturn

            snapshot = drafts[writeId]
                ?: run {
                    releasePendingBytes(runId.value, chunkBytes.size.toLong())
                    return@withLock StagedChunkResult.Rejected("STAGED_WRITE_NOT_FOUND", "未找到指定暂存草稿")
                }
            reservedDelta = chunkBytes.size.toLong()

            // Phase 2: write isolated chunk segment via temp + fsync + atomic move on Dispatchers.IO
            // outside the global storeMutex so slow storage never blocks unrelated drafts.
            val ioError = withContext(Dispatchers.IO) {
                writeSegmentAtomic(snapshot, seq, chunkBytes)
            }
            if (ioError != null) {
                releasePendingBytes(runId.value, reservedDelta)
                return@withLock StagedChunkResult.Rejected("STAGING_IO_ERROR", ioError)
            }

            // Phase 3: commit metadata & manifest atomically.
            val updated = storeMutex.withLock {
                releasePendingBytesLocked(runId.value, reservedDelta)
                val current = drafts[writeId]
                if (current == null || current.state != StagedWriteState.STAGING || current.nextSeq != seq) {
                    return@withLock null
                }
                val next = current.copy(
                    nextSeq = current.nextSeq + 1,
                    totalBytes = current.totalBytes + chunkBytes.size,
                    chunkDigests = current.chunkDigests + chunkDigest,
                    chunkByteLengths = current.chunkByteLengths + chunkBytes.size,
                )
                drafts[writeId] = next
                next
            } ?: return@withLock StagedChunkResult.Rejected("STAGED_WRITE_STATE_CHANGED", "草稿状态在写入期间发生变化")

            withContext(Dispatchers.IO) { runCatching { writeManifestAtomic(updated) } }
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
                if (effective.uncertainReason != null) {
                    put("uncertainReason", effective.uncertainReason)
                }
            }
    }

    suspend fun freezeForCommit(
        writeId: String,
        chatId: String,
        runId: RunId,
        expectedChunks: Int,
        expectedTotalBytes: Long,
    ): StagedCommitFreezeResult = draftLock(writeId).withLock {
        // Validate & freeze state under short storeMutex first.
        val candidate: StagedWriteDraft = storeMutex.withLock {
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
            if (draft.state == StagedWriteState.UNCERTAIN) {
                return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_UNCERTAIN", "草稿提交结果待核对，禁止重复提交")
            }
            if (draft.state == StagedWriteState.QUARANTINED) {
                return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_QUARANTINED", "草稿完整性受损已隔离，请重新写入")
            }
            if (draft.state == StagedWriteState.ABORTED) {
                return@withLock StagedCommitFreezeResult.Rejected("STAGED_WRITE_ABORTED", "草稿已取消")
            }
            if (draft.state == StagedWriteState.EXPIRED || isExpired(draft)) {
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
            val frozen = draft.copy(state = StagedWriteState.COMMITTING)
            drafts[writeId] = frozen
            frozen
        }.let { resultOrDraft ->
            if (resultOrDraft is StagedCommitFreezeResult) return@withLock resultOrDraft
            resultOrDraft as StagedWriteDraft
        }

        // Re-read & verify EVERY chunk's byte length and SHA-256 digest on Dispatchers.IO.
        val assembledResult: Result<String> = withContext(Dispatchers.IO) {
            runCatching {
                writeManifestAtomic(candidate)
                val out = ByteArrayOutputStream(candidate.totalBytes.coerceAtMost(MAX_FILE_BYTES).toInt())
                for (seq in 0 until candidate.nextSeq) {
                    val segFile = segmentFileFor(candidate, seq)
                    if (!segFile.isFile) {
                        error("STAGING_SEGMENT_MISSING:$seq")
                    }
                    val segBytes = segFile.readBytes()
                    val expectedLen = candidate.chunkByteLengths.getOrNull(seq) ?: -1
                    val expectedSha = candidate.chunkDigests.getOrNull(seq) ?: ""
                    if (segBytes.size != expectedLen) {
                        error("STAGING_SEGMENT_LENGTH_MISMATCH:$seq")
                    }
                    val actualSha = WorkspaceGrantStore.sha256Hex(segBytes)
                    if (actualSha != expectedSha) {
                        error("STAGING_SEGMENT_DIGEST_MISMATCH:$seq")
                    }
                    out.write(segBytes)
                }
                val fullBytes = out.toByteArray()
                if (fullBytes.size.toLong() != candidate.totalBytes || fullBytes.size > MAX_FILE_BYTES) {
                    error("STAGING_TOTAL_LENGTH_MISMATCH")
                }
                WorkspaceGrantStore.decodeUtf8Strict(fullBytes, stripBom = false).getOrElse {
                    error("INVALID_UTF8_STAGED_CONTENT")
                }
            }
        }

        assembledResult.fold(
            onSuccess = { fullText ->
                StagedCommitFreezeResult.Ready(candidate, fullText)
            },
            onFailure = { err ->
                val msg = err.message.orEmpty()
                val isUtf8 = msg.contains("INVALID_UTF8_STAGED_CONTENT")
                val quarantined = storeMutex.withLock {
                    val current = drafts[writeId]
                    if (current != null && current.state == StagedWriteState.COMMITTING) {
                        val next = current.copy(state = StagedWriteState.QUARANTINED)
                        drafts[writeId] = next
                        next
                    } else {
                        null
                    }
                }
                if (quarantined != null) {
                    withContext(Dispatchers.IO) { runCatching { writeManifestAtomic(quarantined) } }
                }
                if (isUtf8) {
                    StagedCommitFreezeResult.Rejected("INVALID_UTF8_STAGED_CONTENT", "暂存内容不是合法 UTF-8 文本")
                } else {
                    StagedCommitFreezeResult.Rejected("STAGING_INTEGRITY_MISMATCH", "暂存分段摘要或长度校验失败，草稿已隔离")
                }
            },
        )
    }

    suspend fun completeCommit(writeId: String, receiptJson: String) {
        val updated = storeMutex.withLock {
            val current = drafts[writeId] ?: return@withLock null
            val next = current.copy(
                state = StagedWriteState.COMMITTED,
                receiptJson = receiptJson,
                uncertainReason = null,
            )
            drafts[writeId] = next
            next
        }
        if (updated != null) {
            withContext(Dispatchers.IO) { deleteDraftArtifacts(updated) }
        }
    }

    /**
     * Marks a committing draft as UNCERTAIN when disk replacement started and readback
     * or confirmation failed. Never returns such a draft to STAGING.
     */
    suspend fun markUncertain(writeId: String, reason: String) {
        val updated = storeMutex.withLock {
            val current = drafts[writeId] ?: return@withLock null
            if (current.state == StagedWriteState.COMMITTED) return@withLock null
            val next = current.copy(
                state = StagedWriteState.UNCERTAIN,
                uncertainReason = reason.take(160),
            )
            drafts[writeId] = next
            next
        }
        if (updated != null) {
            withContext(Dispatchers.IO) { runCatching { writeManifestAtomic(updated) } }
        }
    }

    suspend fun releaseCommitLock(writeId: String, abortDraft: Boolean = false) {
        val updated = storeMutex.withLock {
            val current = drafts[writeId] ?: return@withLock null
            if (current.state != StagedWriteState.COMMITTING) return@withLock null
            val next = if (abortDraft) {
                current.copy(state = StagedWriteState.ABORTED)
            } else {
                current.copy(state = StagedWriteState.STAGING)
            }
            drafts[writeId] = next
            next
        }
        if (updated != null) {
            withContext(Dispatchers.IO) {
                if (abortDraft) {
                    deleteDraftArtifacts(updated)
                } else {
                    runCatching { writeManifestAtomic(updated) }
                }
            }
        }
    }

    suspend fun abort(writeId: String, chatId: String, runId: RunId): StagedAbortResult = draftLock(writeId).withLock {
        val result = storeMutex.withLock {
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
            if (draft.state == StagedWriteState.UNCERTAIN) {
                return@withLock StagedAbortResult.Rejected("STAGED_WRITE_UNCERTAIN", "草稿提交结果待核对，无法取消")
            }
            drafts[writeId] = draft.copy(state = StagedWriteState.ABORTED)
            StagedAbortResult.Discarded(writeId)
        }
        if (result is StagedAbortResult.Discarded) {
            drafts[writeId]?.let { d -> withContext(Dispatchers.IO) { deleteDraftArtifacts(d) } }
        }
        result
    }

    /**
     * Cleans only non-committing STAGING drafts belonging to [runId].
     * NEVER deletes or overwrites COMMITTING, COMMITTED, or UNCERTAIN drafts.
     */
    suspend fun cleanupRun(runId: RunId) {
        val toDelete = storeMutex.withLock {
            val targets = drafts.values.filter {
                it.runId == runId && it.state == StagedWriteState.STAGING
            }
            targets.forEach { draft ->
                drafts[draft.writeId] = draft.copy(state = StagedWriteState.EXPIRED)
            }
            targets
        }
        if (toDelete.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                toDelete.forEach { deleteDraftArtifacts(it) }
            }
        }
    }

    /**
     * Reconciles orphaned staging artifacts on process startup without assuming authorization.
     * Drafts whose manifest indicates COMMITTING/UNCERTAIN are quarantined for inspection rather
     * than blindly deleted; expired STAGING orphans are pruned cleanly.
     */
    suspend fun reconcileOrphanedDrafts(retentionMillis: Long = ORPHAN_RETENTION_MILLIS): StagedOrphanReconcileReport =
        withContext(Dispatchers.IO) {
            if (!stagingRoot.isDirectory) return@withContext StagedOrphanReconcileReport(0, 0)
            val now = clockMillis()
            var quarantined = 0
            var pruned = 0
            val activeIds = storeMutex.withLock { drafts.keys.toSet() }
            stagingRoot.listFiles().orEmpty().forEach { runDir ->
                if (!runDir.isDirectory) return@forEach
                runDir.listFiles().orEmpty().forEach { entry ->
                    val name = entry.name
                    val id = name.removeSuffix(".d").removeSuffix(".draft")
                    if (id in activeIds) return@forEach
                    val manifest = if (entry.isDirectory) File(entry, "manifest.json") else null
                    val parsed = manifest?.takeIf { it.isFile }?.let {
                        runCatching { JSONObject(it.readText(Charsets.UTF_8)) }.getOrNull()
                    }
                    val state = parsed?.optString("state").orEmpty()
                    val age = (now - entry.lastModified()).coerceAtLeast(0L)
                    if ((state == StagedWriteState.COMMITTING.name || state == StagedWriteState.UNCERTAIN.name) && age < retentionMillis) {
                        if (manifest != null && parsed != null && state != StagedWriteState.QUARANTINED.name) {
                            parsed.put("state", StagedWriteState.QUARANTINED.name)
                            runCatching { writeTextAtomic(manifest, parsed.toString()) }
                        }
                        quarantined++
                    } else if (age >= retentionMillis || state == StagedWriteState.STAGING.name || state == StagedWriteState.ABORTED.name || state == StagedWriteState.EXPIRED.name || parsed == null) {
                        runCatching { entry.deleteRecursively() }
                        pruned++
                    }
                }
                if (runDir.listFiles().isNullOrEmpty()) {
                    runCatching { runDir.delete() }
                }
            }
            StagedOrphanReconcileReport(quarantinedCount = quarantined, prunedCount = pruned)
        }

    fun getDraftForTest(writeId: String): StagedWriteDraft? = drafts[writeId]

    private fun isExpired(draft: StagedWriteDraft): Boolean = clockMillis() > draft.expiresAtMillis

    private fun expireDraftLocked(draft: StagedWriteDraft): StagedWriteDraft {
        if (draft.state != StagedWriteState.STAGING) return draft
        runCatching { deleteDraftArtifacts(draft) }
        return draft.copy(state = StagedWriteState.EXPIRED).also { drafts[draft.writeId] = it }
    }

    private fun pruneExpiredLocked() {
        drafts.values
            .filter { it.state == StagedWriteState.STAGING && isExpired(it) }
            .forEach { expireDraftLocked(it) }
        // Evict oldest settled metadata beyond bounded in-memory cap.
        if (drafts.size > MAX_RETAINED_SETTLED_DRAFTS) {
            val settled = drafts.values
                .filter { it.state == StagedWriteState.ABORTED || it.state == StagedWriteState.EXPIRED }
                .sortedBy { it.createdAtMillis }
            val excess = (drafts.size - MAX_RETAINED_SETTLED_DRAFTS).coerceAtLeast(0)
            settled.take(excess).forEach {
                drafts.remove(it.writeId)
                draftLocks.remove(it.writeId)
            }
        }
    }

    private suspend fun releasePendingBytes(runKey: String, delta: Long) {
        storeMutex.withLock { releasePendingBytesLocked(runKey, delta) }
    }

    private fun releasePendingBytesLocked(runKey: String, delta: Long) {
        val cur = pendingReservedBytesByRun[runKey] ?: 0L
        val next = (cur - delta).coerceAtLeast(0L)
        if (next == 0L) pendingReservedBytesByRun.remove(runKey) else pendingReservedBytesByRun[runKey] = next
    }

    private fun writeSegmentAtomic(draft: StagedWriteDraft, seq: Int, bytes: ByteArray): String? {
        val dir = draftDirFor(draft)
        if (!dir.exists() && !dir.mkdirs()) {
            return "无法创建暂存目录"
        }
        val target = segmentFileFor(draft, seq)
        val tmp = File(dir, "seg_%05d.tmp_%s".format(seq, UUID.randomUUID().toString().take(8)))
        return try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (tmp.length().toInt() != bytes.size) {
                tmp.delete()
                return "分段短写校验失败"
            }
            WorkspaceMutationCoordinator.moveTempOverTarget(tmp.toPath(), target.toPath())
            null
        } catch (err: Exception) {
            runCatching { tmp.delete() }
            err.message ?: "分段写入失败"
        }
    }

    private fun writeManifestAtomic(draft: StagedWriteDraft) {
        val dir = draftDirFor(draft)
        if (!dir.exists()) dir.mkdirs()
        val json = JSONObject()
            .put("writeId", draft.writeId)
            .put("chatId", draft.chatId)
            .put("runId", draft.runId.value)
            .put("rootId", draft.rootId)
            .put("relativePath", draft.relativePath)
            .put("state", draft.state.name)
            .put("nextSeq", draft.nextSeq)
            .put("totalBytes", draft.totalBytes)
            .put("expiresAtMillis", draft.expiresAtMillis)
            .put("chunkDigests", JSONArray(draft.chunkDigests))
            .put("chunkByteLengths", JSONArray(draft.chunkByteLengths))
            .put("lineEndingPolicy", draft.lineEndingPolicy.wireValue)
            .put("bomPolicy", draft.bomPolicy.wireValue)
            .apply { draft.uncertainReason?.let { put("uncertainReason", it) } }
        writeTextAtomic(manifestFileFor(draft), json.toString())
    }

    private fun writeTextAtomic(target: File, text: String) {
        val parent = target.parentFile ?: stagingRoot
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.tmp_${UUID.randomUUID().toString().take(8)}")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            WorkspaceMutationCoordinator.moveTempOverTarget(tmp.toPath(), target.toPath())
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private fun deleteDraftArtifacts(draft: StagedWriteDraft) {
        runCatching { draftDirFor(draft).deleteRecursively() }
        runCatching { draft.draftFile.delete() }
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
        const val ORPHAN_RETENTION_MILLIS = 24L * 60 * 60 * 1000L
        private const val MAX_RETAINED_SETTLED_DRAFTS = 64

        fun hasUnpairedSurrogate(text: String): Boolean {
            var i = 0
            while (i < text.length) {
                val ch = text[i]
                if (Character.isHighSurrogate(ch)) {
                    if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return true
                    i += 2
                } else if (Character.isLowSurrogate(ch)) {
                    return true
                } else {
                    i++
                }
            }
            return false
        }
    }
}
