package com.kiyori.data.engines

import com.kiyori.capability.engines.RunId
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedWorkspaceWriteStoreTest {
    @Test
    fun `stages utf8 chunks sequentially with idempotent replay, conflict detection, and budget enforcement`() = runBlocking {
        val stagingRoot = createTempDirectory("kiyori_stage_root").toFile()
        val workspaceRoot = createTempDirectory("kiyori_ws_stage").toFile()
        try {
            val store = StagedWorkspaceWriteStore(stagingRoot)
            val target = File(workspaceRoot, "report.md")
            val runId = RunId("run_stage_1")

            val begin = store.begin(
                chatId = "chat_1",
                runId = runId,
                rootId = "root_0",
                rootDirectory = workspaceRoot,
                relativePath = "report.md",
                targetFile = target,
                mode = "create",
                isCreate = true,
                frozenBaseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
                explanation = "Write final report",
                bomPolicy = BomPolicy.INCLUDE,
                grantEpoch = 1L,
                workspaceRevision = 1L,
            )
            assertTrue(begin is StagedBeginResult.Created)
            val writeId = (begin as StagedBeginResult.Created).draft.writeId
            // Target file must NOT exist while staging!
            assertFalse(target.exists())

            // Chunk 0 with Chinese + emoji + CRLF
            val chunk0 = "# 验收报告 🚀\r\n"
            val c0 = store.appendChunk(writeId, "chat_1", runId, 0, chunk0)
            assertTrue(c0 is StagedChunkResult.Accepted)
            val acc0 = c0 as StagedChunkResult.Accepted
            assertEquals(1, acc0.nextSeq)
            assertFalse(acc0.replayed)

            // Idempotent replay of seq=0 with identical content returns original receipt
            val c0Replay = store.appendChunk(writeId, "chat_1", runId, 0, chunk0)
            assertTrue(c0Replay is StagedChunkResult.Accepted && c0Replay.replayed)

            // Same seq=0 with DIFFERENT content must reject as CHUNK_CONTENT_CONFLICT
            val c0Conflict = store.appendChunk(writeId, "chat_1", runId, 0, "TAMPERED")
            assertTrue(c0Conflict is StagedChunkResult.Rejected && c0Conflict.code == "CHUNK_CONTENT_CONFLICT")

            // Out-of-order seq=2 must reject with expectedSeq=1
            val c2Skip = store.appendChunk(writeId, "chat_1", runId, 2, "skipped")
            assertTrue(c2Skip is StagedChunkResult.Rejected && c2Skip.code == "CHUNK_OUT_OF_ORDER" && c2Skip.expectedSeq == 1)

            // Oversized UTF-16 chunk (> 32,768) rejected before touching disk
            val tooLargeUtf16 = store.appendChunk(writeId, "chat_1", runId, 1, "a".repeat(StagedWorkspaceWriteStore.MAX_CHUNK_UTF16 + 1))
            assertTrue(tooLargeUtf16 is StagedChunkResult.Rejected && tooLargeUtf16.code == "CHUNK_UTF16_EXCEEDED")

            // Oversized UTF-8 chunk (3-byte CJK chars > 64 KiB within 32,768 UTF-16) rejected
            val tooLargeUtf8 = store.appendChunk(writeId, "chat_1", runId, 1, "中".repeat(25_000))
            assertTrue(tooLargeUtf8 is StagedChunkResult.Rejected && tooLargeUtf8.code == "CHUNK_BYTES_EXCEEDED")

            // Chunk 1 succeeds
            val chunk1 = "所有 14 项测试通过。\n"
            val c1 = store.appendChunk(writeId, "chat_1", runId, 1, chunk1)
            assertTrue(c1 is StagedChunkResult.Accepted)
            val totalBytes = (c1 as StagedChunkResult.Accepted).totalBytes
            assertEquals((chunk0 + chunk1).toByteArray(Charsets.UTF_8).size.toLong(), totalBytes)

            // Status is scoped and never leaks raw draft text
            val status = store.status(writeId, "chat_1", runId)
            assertNotNull(status)
            assertEquals(2, status!!.getInt("receivedChunks"))
            assertFalse(status.toString().contains("验收报告"))

            // Mismatched expectedTotalBytes rejected
            val badFreeze = store.freezeForCommit(writeId, "chat_1", runId, expectedChunks = 2, expectedTotalBytes = totalBytes + 1)
            assertTrue(badFreeze is StagedCommitFreezeResult.Rejected && badFreeze.code == "TOTAL_BYTES_MISMATCH")

            // Valid freeze blocks further chunks while committing
            val freeze = store.freezeForCommit(writeId, "chat_1", runId, expectedChunks = 2, expectedTotalBytes = totalBytes)
            assertTrue(freeze is StagedCommitFreezeResult.Ready)
            assertEquals(chunk0 + chunk1, (freeze as StagedCommitFreezeResult.Ready).fullText)
            assertEquals(BomPolicy.INCLUDE, freeze.draft.bomPolicy)

            val duringCommit = store.appendChunk(writeId, "chat_1", runId, 2, "late")
            assertTrue(duringCommit is StagedChunkResult.Rejected && duringCommit.code == "STAGED_WRITE_NOT_WRITABLE")

            // Complete commit -> abort afterwards returns AlreadyCommitted with receipt
            val receiptJson = """{"written":true,"path":"report.md"}"""
            store.completeCommit(writeId, receiptJson)
            val abortAfter = store.abort(writeId, "chat_1", runId)
            assertTrue(abortAfter is StagedAbortResult.AlreadyCommitted)
            val reCommit = store.freezeForCommit(writeId, "chat_1", runId, 2, totalBytes)
            assertTrue(reCommit is StagedCommitFreezeResult.AlreadyCommitted)
        } finally {
            stagingRoot.deleteRecursively()
            workspaceRoot.deleteRecursively()
        }
    }

    @Test
    fun `enforces max 2 concurrent drafts per run and cleans up aborted drafts`() = runBlocking {
        val stagingRoot = createTempDirectory("kiyori_stage_limit").toFile()
        val workspaceRoot = createTempDirectory("kiyori_ws_limit").toFile()
        try {
            val store = StagedWorkspaceWriteStore(stagingRoot)
            val runId = RunId("run_limit")
            val d1 = store.begin("c", runId, "root_0", workspaceRoot, "a.txt", File(workspaceRoot, "a.txt"), "create", true, "ABSENT", "a", 1L, 1L)
            val d2 = store.begin("c", runId, "root_0", workspaceRoot, "b.txt", File(workspaceRoot, "b.txt"), "create", true, "ABSENT", "b", 1L, 1L)
            val d3 = store.begin("c", runId, "root_0", workspaceRoot, "c.txt", File(workspaceRoot, "c.txt"), "create", true, "ABSENT", "c", 1L, 1L)
            assertTrue(d1 is StagedBeginResult.Created)
            assertTrue(d2 is StagedBeginResult.Created)
            assertTrue(d3 is StagedBeginResult.Rejected && d3.code == "STAGED_DRAFT_LIMIT_REACHED")

            val w1 = (d1 as StagedBeginResult.Created).draft
            val abort1 = store.abort(w1.writeId, "c", runId)
            assertTrue(abort1 is StagedAbortResult.Discarded)
            assertFalse(w1.draftFile.exists())

            val d3Retry = store.begin("c", runId, "root_0", workspaceRoot, "c.txt", File(workspaceRoot, "c.txt"), "create", true, "ABSENT", "c", 1L, 1L)
            assertTrue(d3Retry is StagedBeginResult.Created)
        } finally {
            stagingRoot.deleteRecursively()
            workspaceRoot.deleteRecursively()
        }
    }
}
