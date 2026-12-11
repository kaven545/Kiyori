package com.kiyori.integration.http

import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.data.backup.RoomDatabaseFileSwapTransaction
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankVectorIndex
import com.kiyori.platform.logging.KiyoriLogRedactor
import com.kiyori.platform.storage.ArchiveExtractionBudget
import com.kiyori.platform.storage.FileProviderShareGuard
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnterpriseSecurityHardeningTest {

    @Test
    fun `request body reader enforces byte budget before reading and preserves path text verbatim`() {
        val syntheticPathBody = "/synthetic/audit/secret_marker.txt"
        val bytes = syntheticPathBody.toByteArray(StandardCharsets.UTF_8)
        val readBack = ExternalChatRequestBodyReader.read(
            inputStream = ByteArrayInputStream(bytes),
            contentLength = bytes.size.toLong(),
            charset = StandardCharsets.UTF_8,
            maxBytes = 1024
        )
        assertEquals(syntheticPathBody, readBack)

        var threwTooLarge = false
        try {
            ExternalChatRequestBodyReader.readBytes(
                inputStream = ByteArrayInputStream(ByteArray(0)),
                contentLength = 512L * 1024L * 1024L,
                maxBytes = 4 * 1024 * 1024
            )
        } catch (_: PayloadTooLargeException) {
            threwTooLarge = true
        }
        assertTrue("Oversized Content-Length must throw PayloadTooLargeException upfront", threwTooLarge)

        var threwEof = false
        try {
            ExternalChatRequestBodyReader.readBytes(
                inputStream = ByteArrayInputStream("short".toByteArray()),
                contentLength = 100L,
                maxBytes = 1024
            )
        } catch (_: EOFException) {
            threwEof = true
        }
        assertTrue("Truncated body must throw EOFException", threwEof)
    }

    @Test
    fun `active web content detection isolates html and svg while allowing safe media`() {
        assertTrue(ExternalIntegrationSecurity.isActiveWebContent("text/html", "evil.html"))
        assertTrue(ExternalIntegrationSecurity.isActiveWebContent("image/svg+xml", "vector.svg"))
        assertTrue(ExternalIntegrationSecurity.isActiveWebContent("application/octet-stream", "script.html"))
        assertTrue(ExternalIntegrationSecurity.isActiveWebContent("application/javascript", "a.js"))
        assertFalse(ExternalIntegrationSecurity.isActiveWebContent("image/png", "photo.png"))
        assertFalse(ExternalIntegrationSecurity.isActiveWebContent("video/mp4", "clip.mp4"))
        assertFalse(ExternalIntegrationSecurity.isActiveWebContent("application/pdf", "doc.pdf"))
    }

    @Test
    fun `workflow extras sanitizer strips auth tokens and caps payload size`() {
        val raw = mapOf(
            "auth_token" to "super-secret-token",
            "bearer_token" to "another-secret",
            "_kiyori_internal_intent_nonce" to "nonce",
            "user_param" to "hello"
        )
        val sanitized = ExternalIntegrationSecurity.sanitizeWorkflowExtras(raw)
        assertEquals(mapOf("user_param" to "hello"), sanitized)
    }

    @Test
    fun `log redactor strips bearer tokens query secrets and api keys`() {
        val raw = "Authorization: Bearer tok_1234567890 endpoint=https://api.example.com/mcp?api_key=sk-abcdefghijklmnop&ok=1 bearerToken=abcd123456"
        val redacted = KiyoriLogRedactor.redact(raw)
        assertFalse(redacted.contains("tok_1234567890"))
        assertFalse(redacted.contains("sk-abcdefghijklmnop"))
        assertFalse(redacted.contains("abcd123456"))
        assertTrue(redacted.contains("https://api.example.com/mcp"))

        val redactedUrl = KiyoriLogRedactor.redactUrl("https://mcp.example.com:8443/sse?token=secret123")
        assertEquals("https://mcp.example.com:8443/sse?<redacted-query>", redactedUrl)
    }

    @Test
    fun `archive extraction budget rejects entry flood oversized file and zip bomb ratio`() {
        val entryBudget = ArchiveExtractionBudget(maxEntries = 2)
        entryBudget.onEntry("a.txt", 10)
        entryBudget.onEntry("b.txt", 10)
        var entryRejected = false
        try {
            entryBudget.onEntry("c.txt", 10)
        } catch (_: IllegalArgumentException) {
            entryRejected = true
        }
        assertTrue(entryRejected)

        val ratioBudget = ArchiveExtractionBudget(
            maxSingleFileBytes = 50L * 1024L * 1024L,
            maxTotalBytes = 50L * 1024L * 1024L,
            maxCompressionRatio = 50.0,
            ratioCheckMinBytes = 1024L
        )
        ratioBudget.onEntry("bomb.txt", -1L)
        var ratioRejected = false
        try {
            ratioBudget.onBytesWritten("bomb.txt", 100_000L, 100_000, compressedSize = 100L)
        } catch (_: IllegalArgumentException) {
            ratioRejected = true
        }
        assertTrue("High compression ratio bomb must be rejected", ratioRejected)
    }

    @Test
    fun `file provider share guard blocks internal sensitive directories and allows normal files`() {
        val root = Files.createTempDirectory("kiyori_share_guard_").toFile()
        try {
            val dataDir = File(root, "data").apply { mkdirs() }
            val filesDir = File(dataDir, "files").apply { mkdirs() }
            val dbFile = File(dataDir, "databases/app_database").apply { parentFile?.mkdirs(); writeText("db") }
            val datastoreFile = File(filesDir, "datastore/model_configs.preferences_pb").apply { parentFile?.mkdirs(); writeText("ds") }
            val noBackupFile = File(dataDir, "no_backup/external_http_bearer.v1").apply { parentFile?.mkdirs(); writeText("enc") }
            val normalFile = File(filesDir, "exports/report.pdf").apply { parentFile?.mkdirs(); writeText("pdf") }

            assertFalse(FileProviderShareGuard.isShareablePath(dbFile.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
            assertFalse(FileProviderShareGuard.isShareablePath(datastoreFile.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
            assertFalse(FileProviderShareGuard.isShareablePath(noBackupFile.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
            assertTrue(FileProviderShareGuard.isShareablePath(normalFile.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `room database swap transaction rolls back all files when WAL placement fails`() {
        val dir = Files.createTempDirectory("room_swap_rollback_").toFile()
        try {
            val targetDb = File(dir, "app_database").apply { writeText("OLD_DB") }
            val targetWal = File(dir, "app_database-wal").apply { writeText("OLD_WAL") }
            val targetShm = File(dir, "app_database-shm").apply { writeText("OLD_SHM") }
            val stagedDb = File(dir, "staged_db").apply { writeText("NEW_DB") }
            val stagedWal = File(dir, "staged_wal").apply { writeText("NEW_WAL") }

            var failed = false
            try {
                RoomDatabaseFileSwapTransaction.commitWithRollback(
                    dir = dir,
                    stagedDb = stagedDb,
                    stagedWal = stagedWal,
                    targetDb = targetDb,
                    targetWal = targetWal,
                    targetShm = targetShm,
                    replaceFile = { from, to ->
                        if (from == stagedWal && to == targetWal) {
                            throw IOException("Simulated fault on WAL move")
                        }
                        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                )
            } catch (_: IOException) {
                failed = true
            }

            assertTrue(failed)
            assertEquals("OLD_DB", targetDb.readText())
            assertEquals("OLD_WAL", targetWal.readText())
            assertEquals("OLD_SHM", targetShm.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `vector index space fingerprint distinguishes endpoint and model changes`() {
        val fp1 = QuestionBankVectorIndex.computeSpaceFingerprint("https://api.a.com/v1/embeddings", "text-embedding-3-small")
        val fp1Normalized = QuestionBankVectorIndex.computeSpaceFingerprint("HTTPS://API.A.COM:443/v1/embeddings/", "text-embedding-3-small")
        val fpDiffEndpoint = QuestionBankVectorIndex.computeSpaceFingerprint("https://api.b.com/v1/embeddings", "text-embedding-3-small")
        val fpDiffModel = QuestionBankVectorIndex.computeSpaceFingerprint("https://api.a.com/v1/embeddings", "bge-m3")

        assertEquals(fp1, fp1Normalized)
        assertNotEquals(fp1, fpDiffEndpoint)
        assertNotEquals(fp1, fpDiffModel)
    }

    @Test
    fun `async external chat job store enforces idempotency and recovers interrupted jobs on reload`() {
        val dir = Files.createTempDirectory("async_jobs_").toFile()
        try {
            val storeFile = File(dir, "jobs.json")
            val store1 = ExternalChatAsyncJobStore(storeFile)

            val first = store1.tryAccept("req-1", "http://192.168.1.10:8080/cb")
            assertTrue(first is AsyncJobAcceptResult.NewlyAccepted)
            val dup = store1.tryAccept("req-1", "http://192.168.1.10:8080/cb")
            assertTrue(dup is AsyncJobAcceptResult.Duplicate)

            store1.markRunning("req-1")
            // Simulate process restart before req-1 finished:
            val store2 = ExternalChatAsyncJobStore(storeFile)
            val recovered = store2.getJob("req-1")
            assertEquals(ExternalChatAsyncJobRecord.STATUS_INTERRUPTED, recovered?.status)

            // Completed job persists result and callback outcome cleanly
            store2.tryAccept("req-2", "http://192.168.1.10:8080/cb")
            store2.recordResult("req-2", ExternalChatResult(requestId = "req-2", success = true, chatId = "c1", aiResponse = "ok"))
            store2.recordCallbackOutcome("req-2", delivered = true, attempts = 1)
            val store3 = ExternalChatAsyncJobStore(storeFile)
            val completed = store3.getJob("req-2")
            assertEquals(ExternalChatAsyncJobRecord.STATUS_COMPLETED, completed?.status)
            assertEquals(ExternalChatAsyncJobRecord.CALLBACK_DELIVERED, completed?.callbackStatus)
            assertEquals("ok", completed?.result?.aiResponse)
        } finally {
            dir.deleteRecursively()
        }
    }
}
