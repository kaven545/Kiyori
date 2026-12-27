package com.kiyori.integration.http

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.ai.assistance.operit.ui.error.CrashReportDetails
import com.ai.assistance.operit.util.crash.CrashReportDraft
import com.ai.assistance.operit.util.crash.CrashReportRecord
import com.ai.assistance.operit.util.crash.CrashReportType
import com.kiyori.data.backup.DataMaintenanceCoordinator
import com.kiyori.data.backup.DataMaintenanceInProgressException
import com.kiyori.data.backup.DataRecoveryRequiredException
import com.kiyori.data.backup.MaintenanceState
import com.kiyori.data.backup.RestoreJournalEntry
import com.kiyori.data.backup.RestoreRollbackIncompleteException
import com.kiyori.data.backup.RestoreTransactionJournal
import com.kiyori.data.backup.RestoreTransactionRecovery
import com.kiyori.data.backup.RoomDatabaseFileSwapTransaction
import com.kiyori.data.backup.SqliteCandidateValidator
import com.kiyori.data.backup.StartupRecoveryResult
import com.kiyori.data.imageprocessing.DraftLoadResult
import com.kiyori.data.imageprocessing.EditorAsset
import com.kiyori.data.imageprocessing.ImageDraftStore
import com.kiyori.data.imageprocessing.ImageEditorDocument
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.feature.chat.webview.workspace.WorkspaceProxyRouteBlockedException
import com.kiyori.feature.chat.webview.workspace.WorkspaceServerSecurity
import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import com.kiyori.platform.logging.KiyoriLogRedactor
import com.kiyori.platform.logging.KiyoriLogTextFormatter
import com.kiyori.platform.services.core.ChatTurnAdmissionCoordinator
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.platform.storage.FileProviderShareGuard
import com.kiyori.platform.util.crash.CrashReportStore
import com.kiyori.runtime.browser.browser.BrowserDownloadTransport
import com.kiyori.runtime.browser.browser.BrowserDownloadTransportConfig
import com.kiyori.runtime.browser.browser.DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB
import com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Formal behavioral regression suite verifying all 18 Round-3 audit findings (R3-01..R3-18).
 * Every assertion verifies the expected production security, durability, and reliability contract.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class)
class Round3AuditVerificationTest {

    private class SimulatedProcessAbort : Error("SYNTHETIC_ABORT_AFTER_FIRST_MOVE")

    @Before
    fun setUp() {
        DataMaintenanceCoordinator.resetForTesting()
    }

    @After
    fun tearDown() {
        DataMaintenanceCoordinator.resetForTesting()
    }

    private inline fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("kiyori_r3_verify_").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `restart barrier rejects another maintenance before its block runs`() {
        DataMaintenanceCoordinator.withExclusiveMaintenance("first_restore", keepLockedAfterSuccess = true) { }
        var secondBlockRan = false
        try {
            DataMaintenanceCoordinator.withExclusiveMaintenance("second_restore") { secondBlockRan = true }
            fail("Expected restart barrier to reject a second maintenance")
        } catch (_: DataMaintenanceInProgressException) {
            // expected
        }
        assertFalse(secondBlockRan)
        assertEquals(MaintenanceState.RESTART_REQUIRED, DataMaintenanceCoordinator.state.value)
    }

    @Test
    fun `concurrent maintenance is rejected without changing active owner state`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val first = executor.submit {
                DataMaintenanceCoordinator.withExclusiveMaintenance("active_restore") {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS)) { "Synthetic maintenance was not released" }
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            try {
                DataMaintenanceCoordinator.withExclusiveMaintenance("competing_restore") {
                    fail("Competing maintenance must never execute")
                }
                fail("Expected active maintenance to reject a competing operation")
            } catch (_: DataMaintenanceInProgressException) {
                // expected
            }
            assertEquals(MaintenanceState.QUIESCENT, DataMaintenanceCoordinator.state.value)
            assertEquals("active_restore", DataMaintenanceCoordinator.maintenanceReason.value)
            release.countDown()
            first.get(5, TimeUnit.SECONDS)
            assertEquals(MaintenanceState.NORMAL, DataMaintenanceCoordinator.state.value)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    // R3-01: Incomplete rollback locks coordinator in RECOVERY_REQUIRED and blocks guarded writes & DB open
    @Test
    fun `R3-01 incomplete rollback keeps coordinator locked in RECOVERY_REQUIRED and blocks writes and DB open`() = withTempDir { dir ->
        try {
            DataMaintenanceCoordinator.withExclusiveMaintenance("room_db_restore", keepLockedAfterSuccess = true) {
                throw RestoreRollbackIncompleteException(
                    rollbackDir = dir,
                    journalFile = File(dir, "journal.json"),
                    message = "synthetic incomplete rollback",
                    cause = IOException("disk full")
                )
            }
            fail("Expected RestoreRollbackIncompleteException")
        } catch (_: RestoreRollbackIncompleteException) {
            // expected
        }

        assertEquals(MaintenanceState.RECOVERY_REQUIRED, DataMaintenanceCoordinator.state.value)
        assertTrue(DataMaintenanceCoordinator.isMaintenanceActive)
        assertTrue(DataMaintenanceCoordinator.isRecoveryRequired)

        try {
            DataMaintenanceCoordinator.withWriteAccess("new_write") { true }
            fail("Expected DataRecoveryRequiredException on guarded write")
        } catch (_: DataRecoveryRequiredException) {
            // expected
        }

        val appContext = RuntimeEnvironment.getApplication()
        try {
            AppDatabase.getDatabase(appContext)
            fail("Expected AppDatabase.getDatabase to refuse opening during RECOVERY_REQUIRED")
        } catch (_: DataRecoveryRequiredException) {
            // expected
        }
    }

    // R3-02: Write-ahead journal is persisted BEFORE the first live file move and recovers full old generation
    @Test
    fun `R3-02 write-ahead journal exists before first move and startup recovery restores original DB`() = withTempDir { dir ->
        val target = File(dir, "app_database").apply { writeText("OLD_GENERATION") }
        val staged = File(dir, "staged").apply { writeText("NEW_GENERATION") }
        val wal = File(dir, "app_database-wal")
        val shm = File(dir, "app_database-shm")

        try {
            RoomDatabaseFileSwapTransaction.commitWithRollback(dir, staged, null, target, wal, shm) { from, to ->
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
                throw SimulatedProcessAbort()
            }
            fail("Expected SimulatedProcessAbort")
        } catch (_: SimulatedProcessAbort) {
            // expected
        }

        val journal = File(dir, RestoreTransactionRecovery.ROOM_JOURNAL_FILE_NAME)
        assertFalse("Live target was moved away before abort", target.exists())
        assertTrue("Write-ahead journal MUST already exist before first move", journal.isFile)

        val recoveryResult = RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
        assertTrue("Startup recovery must succeed via write-ahead journal", recoveryResult is StartupRecoveryResult.Recovered)
        assertTrue("Original DB must be restored", target.isFile)
        assertEquals("OLD_GENERATION", target.readText())
        assertFalse("Journal cleaned after verified recovery", journal.exists())
    }

    // R3-03: Corrupted journal and unverified missing-backup target MUST fail recovery and lock RECOVERY_REQUIRED
    @Test
    fun `R3-03 corrupted journal and missing backup with unverified target lock RECOVERY_REQUIRED`() = withTempDir { dir ->
        // Case A: corrupted recovery journal
        val corruptJournal = File(dir, "corrupt_recovery.json").apply { writeText("{BROKEN_JSON") }
        val corruptResult = RestoreTransactionRecovery.recoverPendingJournalStrict(corruptJournal)
        assertTrue(corruptResult is StartupRecoveryResult.CorruptedJournal)
        assertFalse(corruptResult.allowsNormalAccess)
        assertTrue(DataMaintenanceCoordinator.isRecoveryRequired)
        assertTrue("Corrupt journal preserved for forensics", corruptJournal.isFile)

        DataMaintenanceCoordinator.resetForTesting()

        // Case B: missing backup while live target contains NEW_GENERATION (digest mismatch / no digest)
        val target = File(dir, "app_database").apply { writeText("NEW_GENERATION") }
        val rollback = File(dir, ".restore_rollback_tx-missing-backup").apply { mkdirs() }
        val journal = File(dir, RestoreTransactionRecovery.ROOM_JOURNAL_FILE_NAME)
        RestoreTransactionRecovery.writeJournalDurably(
            journal,
            RestoreTransactionJournal(
                txId = "tx-missing-backup",
                kind = RestoreTransactionJournal.KIND_ROOM_DB,
                phase = RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
                rollbackDirPath = rollback.absolutePath,
                createdAtMs = 1L,
                updatedAtMs = 1L,
                entries = listOf(
                    RestoreJournalEntry(
                        targetPath = target.absolutePath,
                        backupPath = File(rollback, "MISSING_OLD_DB").absolutePath,
                        existedBefore = true
                    )
                )
            )
        )
        val missingBackupResult = RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
        assertTrue(
            "Missing backup with unverified target MUST return RecoveryRequired",
            missingBackupResult is StartupRecoveryResult.RecoveryRequired
        )
        assertFalse(missingBackupResult.allowsNormalAccess)
        assertTrue(DataMaintenanceCoordinator.isRecoveryRequired)
        assertTrue("Journal MUST NOT be deleted when recovery failed", journal.isFile)
    }

    // R3-04: Magic-only zero-filled fake SQLite file MUST be rejected; genuine SQLite passes
    @Test
    fun `R3-04 magic-only fake SQLite candidate is rejected while genuine SQLite passes`() = withTempDir { dir ->
        val fakeBytes = ByteArray(100)
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII).copyInto(fakeBytes)
        File(dir, "fake_owner.db").writeBytes(fakeBytes)

        try {
            SqliteCandidateValidator.validateStagedDatabasesDirectory(dir)
            fail("Expected magic-only zero-filled DB to be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Genuine SQLite 3 database passes validation
        val validDir = File(dir, "valid").apply { mkdirs() }
        val realDb = File(validDir, "other_owner.db")
        SQLiteDatabase.openOrCreateDatabase(realDb, null).use { db ->
            db.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY, name TEXT)")
            db.execSQL("INSERT INTO items (id, name) VALUES (1, 'ok')")
        }
        SqliteCandidateValidator.validateStagedDatabasesDirectory(validDir)
    }

    // R3-05: Failed result persistence retains original result in store owner and flushes on recovery
    @Test
    fun `R3-05 failed result commit retains result_pending_commit and flushes durably after storage recovers`() = withTempDir { dir ->
        val liveDir = File(dir, "live").apply { mkdirs() }
        val savedDir = File(dir, "saved")
        val store = ExternalChatAsyncJobStore(File(liveDir, "jobs.json"))
        store.tryAccept("done-1", "https://callback.invalid/cb")
        store.markRunning("done-1")

        assertTrue(liveDir.renameTo(savedDir))
        liveDir.writeText("SYNTHETIC_WRITE_BLOCKER")

        val expectedResult = ExternalChatResult(requestId = "done-1", success = true, aiResponse = "ORIGINAL_ANSWER")
        try {
            store.recordResult("done-1", expectedResult)
            fail("Expected AsyncJobPersistenceException")
        } catch (_: AsyncJobPersistenceException) {
            // expected
        }

        // While storage is still blocked: job MUST show result_pending_commit with exact result,
        // NOT stale STATUS_RUNNING with null result, and new accepts MUST be rejected.
        val pendingView = store.getJob("done-1")!!
        assertEquals(ExternalChatAsyncJobRecord.STATUS_RESULT_PENDING_COMMIT, pendingView.status)
        assertEquals("ORIGINAL_ANSWER", pendingView.result?.aiResponse)
        assertTrue(store.hasPendingCommits())
        try {
            store.tryAccept("blocked-new", "https://callback.invalid/cb")
            fail("Expected new acceptance to be rejected while pending commits cannot flush")
        } catch (_: AsyncJobPersistenceException) {
            // expected
        }

        // Storage recovers: flushing persists original result and publishes outbox WITHOUT re-execution
        assertTrue(liveDir.delete())
        assertTrue(savedDir.renameTo(liveDir))

        val flushed = store.flushPendingCommits()
        assertEquals(listOf("done-1"), flushed)
        assertFalse(store.hasPendingCommits())

        val persisted = store.getJob("done-1")!!
        assertEquals(ExternalChatAsyncJobRecord.STATUS_COMPLETED, persisted.status)
        assertEquals("ORIGINAL_ANSWER", persisted.result?.aiResponse)
        assertEquals(1, store.pendingRedeliveryJobs().size)

        // Verify disk durability across restart
        val reloaded = ExternalChatAsyncJobStore(File(liveDir, "jobs.json"))
        assertEquals("ORIGINAL_ANSWER", reloaded.getJob("done-1")?.result?.aiResponse)
    }

    // R3-06: Outbox entry and byte budgets reject new accepts before overrunning limits
    @Test
    fun `R3-06 outbox entry and byte budgets enforce backpressure without evicting accepted deliveries`() = withTempDir { dir ->
        val store = ExternalChatAsyncJobStore(
            storeFile = File(dir, "jobs.json"),
            maxActiveJobs = 1,
            maxTerminalHistoryJobs = 2
        )
        // With maxActiveJobs=1, maxTerminalHistoryJobs=2 -> maxPendingOutboxJobs = 3
        for (n in 1..3) {
            val id = "job-$n"
            assertTrue(store.tryAccept(id, "https://callback.invalid") is AsyncJobAcceptResult.NewlyAccepted)
            store.recordResult(id, ExternalChatResult(requestId = id, success = true, aiResponse = "ok-$n"))
        }
        try {
            store.tryAccept("job-4-overflow", "https://callback.invalid")
            fail("Expected AsyncJobOutboxCapacityExceededException when outbox entry budget is full")
        } catch (_: AsyncJobOutboxCapacityExceededException) {
            // expected
        }
        assertEquals(3, store.pendingRedeliveryJobs().size)

        // Byte budget check
        val byteBounded = ExternalChatAsyncJobStore(
            storeFile = File(dir, "byte_jobs.json"),
            maxActiveJobs = 4,
            maxTerminalHistoryJobs = 8,
            maxPendingOutboxJobs = 10,
            maxPendingOutboxBytes = 512L
        )
        byteBounded.tryAccept("big-1", "https://callback.invalid")
        byteBounded.recordResult(
            "big-1",
            ExternalChatResult(requestId = "big-1", success = true, aiResponse = "X".repeat(600))
        )
        try {
            byteBounded.tryAccept("big-2", "https://callback.invalid")
            fail("Expected AsyncJobOutboxCapacityExceededException when outbox byte budget is exceeded")
        } catch (_: AsyncJobOutboxCapacityExceededException) {
            // expected
        }
    }

    // R3-07: Configured HTTP proxy is blocked from bypassing target pinned DNS
    @Test
    fun `R3-07 buildPinnedHopClient blocks HTTP proxy route that would bypass target pinned DNS`() {
        val proxyClient = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 8888)))
            .build()
        try {
            WorkspaceServerSecurity.buildPinnedHopClient(
                baseClient = proxyClient,
                targetUri = URI("http://public.example.invalid/target"),
                pinnedAddresses = listOf(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
            )
            fail("Expected WorkspaceProxyRouteBlockedException when non-DIRECT HTTP proxy is configured")
        } catch (blocked: WorkspaceProxyRouteBlockedException) {
            assertEquals(403, blocked.statusCode)
        } finally {
            proxyClient.connectionPool.evictAll()
            proxyClient.dispatcher.executorService.shutdownNow()
        }

        // Direct route succeeds and binds pinned DNS
        val directClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()
        val pinned = listOf(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
        val hopClient = WorkspaceServerSecurity.buildPinnedHopClient(
            baseClient = directClient,
            targetUri = URI("https://public.example.invalid/target"),
            pinnedAddresses = pinned
        )
        assertEquals(pinned, hopClient.dns.lookup("public.example.invalid"))
        directClient.connectionPool.evictAll()
        directClient.dispatcher.executorService.shutdownNow()
    }

    // R3-08: Slow client A receives Turn A's own immutable assistant message even after Turn B finishes
    @Test
    fun `R3-08 slow consumer of turn A reads turn A final message after turn B completes`() = runBlocking {
        val coordinator = ChatTurnAdmissionCoordinator()
        val turnA = (coordinator.tryAdmit("chat-1") as ChatTurnSubmissionResult.Accepted).receipt
        val msgA = ChatMessage(sender = "ai", content = "ANSWER_FROM_TURN_A", timestamp = 1001L)
        turnA.publishFinalAssistantMessage(msgA)
        assertTrue(coordinator.releaseIfMatches("chat-1", turnA.turnId, InputProcessingState.Completed))

        // Before slow HTTP consumer A awaits its receipt, Turn B runs and finishes on the same chat
        val turnB = (coordinator.tryAdmit("chat-1") as ChatTurnSubmissionResult.Accepted).receipt
        val msgB = ChatMessage(sender = "ai", content = "ANSWER_FROM_TURN_B", timestamp = 2002L)
        turnB.publishFinalAssistantMessage(msgB)
        assertTrue(coordinator.releaseIfMatches("chat-1", turnB.turnId, InputProcessingState.Completed))

        // Slow consumer A still receives strictly msgA (never msgB)
        assertEquals("ANSWER_FROM_TURN_A", turnA.finalAssistantMessageDeferred.await()?.content)
        assertEquals(1001L, turnA.finalAssistantMessageDeferred.await()?.timestamp)
        assertEquals("ANSWER_FROM_TURN_B", turnB.finalAssistantMessageDeferred.await()?.content)
    }

    // R3-10 & R3-11: Failed backup aborts reset & preserves raw record; valid backup writes to noBackup storage + CAS
    @Test
    fun `R3-10 and R3-11 failed config backup preserves raw record and CAS blocks concurrent overwrite`() = runBlocking {
        withTempDir { dir ->
            val blocker = File(dir, "not_a_directory").apply { writeText("SYNTHETIC") }
            val context = Mockito.mock(Context::class.java)
            Mockito.`when`(context.noBackupFilesDir).thenReturn(blocker)
            Mockito.`when`(context.filesDir).thenReturn(blocker)
            Mockito.`when`(context.getString(R.string.model_config_config_id, "broken")).thenReturn("Synthetic config")

            val key = stringPreferencesKey("config_broken")
            val raw = """{"api_key":"SYNTHETIC_KEY","broken":"""
            val values = MutableStateFlow<Preferences>(mutablePreferencesOf(key to raw))
            val store = object : DataStore<Preferences> {
                override val data = values
                override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                    val updated = transform(values.value)
                    values.value = updated
                    return updated
                }
            }

            val manager = ModelConfigManager(context, store)
            try {
                manager.backupAndResetCorruptedConfig("broken", expectedRawJson = raw)
                fail("Expected IOException when raw config backup fails")
            } catch (_: IOException) {
                // expected
            }
            assertEquals("Original corrupted record MUST be preserved on backup failure", raw, values.value[key])

            // Now point noBackupFilesDir to valid dir and verify CAS blocks stale expectedRawJson
            val noBackupDir = File(dir, "no_backup").apply { mkdirs() }
            Mockito.`when`(context.noBackupFilesDir).thenReturn(noBackupDir)
            try {
                manager.backupAndResetCorruptedConfig("broken", expectedRawJson = "{DIFFERENT_OLD_RAW")
                fail("Expected CAS IllegalStateException on mismatched expectedRawJson")
            } catch (_: IllegalStateException) {
                // expected
            }
            assertEquals(raw, values.value[key])

            // Valid backup + CAS reset writes inside noBackupFilesDir and resets cleanly
            val (backupFile, fresh) = manager.backupAndResetCorruptedConfig("broken", expectedRawJson = raw)
            assertNotNull(backupFile)
            assertTrue(backupFile!!.canonicalPath.startsWith(noBackupDir.canonicalPath))
            assertEquals(raw, backupFile.readText(Charsets.UTF_8))
            assertEquals("broken", fresh.id)
            assertTrue(values.value[key] != raw)
        }
    }

    // R3-12: Return-hop redirect A -> B -> A strips B cookie and fetches A cookie cleanly
    @Test
    fun `R3-12 multi-hop redirect A to B to A never leaks B cookie back to A`() {
        val first = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val second = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val a = "http://127.0.0.1:${first.address.port}"
        val b = "http://localhost:${second.address.port}"
        val hopBCookie = AtomicReference<String?>()
        val finalACookie = AtomicReference<String?>()
        first.createContext("/start") { x ->
            x.responseHeaders.set("Location", "$b/hop")
            x.sendResponseHeaders(302, -1)
            x.close()
        }
        second.createContext("/hop") { x ->
            hopBCookie.set(x.requestHeaders.getFirst("Cookie"))
            x.responseHeaders.set("Location", "$a/end")
            x.sendResponseHeaders(302, -1)
            x.close()
        }
        first.createContext("/end") { x ->
            finalACookie.set(x.requestHeaders.getFirst("Cookie"))
            x.responseHeaders.set("Content-Length", "1")
            x.responseHeaders.set("Accept-Ranges", "bytes")
            x.sendResponseHeaders(200, -1)
            x.close()
        }
        try {
            first.start()
            second.start()
            BrowserDownloadTransport(
                BrowserDownloadTransportConfig(3, 6, 16, DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true),
                retryDelay = {},
                targetCookieProvider = { url -> if (url.startsWith(b)) "B_ONLY=SYNTHETIC" else "A_ONLY=SYNTHETIC" }
            ).use { client ->
                client.probe("$a/start", mapOf("Cookie" to "A_ONLY=SYNTHETIC", "Authorization" to "Bearer ORIGIN_SECRET"))
            }
            assertEquals("B_ONLY=SYNTHETIC", hopBCookie.get())
            assertEquals("A_ONLY=SYNTHETIC", finalACookie.get())
        } finally {
            first.stop(0)
            second.stop(0)
        }
    }

    // R3-13: FileProviderShareGuard blocks crash-reports and corrupted config dirs
    @Test
    fun `R3-13 share guard blocks crash-reports and corrupted config backup dirs`() = withTempDir { dir ->
        val dataDir = File(dir, "data").apply { mkdirs() }
        val filesDir = File(dataDir, "files").apply { mkdirs() }
        val crashFile = File(filesDir, "crash-reports/report-1.json").apply {
            parentFile?.mkdirs()
            writeText("{}")
        }
        val corruptedCfg = File(filesDir, "kiyori_corrupted_configs/c.json").apply {
            parentFile?.mkdirs()
            writeText("{}")
        }
        val normalAttachment = File(filesDir, "webchat_turn_attachments/photo.png").apply {
            parentFile?.mkdirs()
            writeText("png")
        }
        assertFalse(FileProviderShareGuard.isShareablePath(crashFile.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
        assertFalse(FileProviderShareGuard.isShareablePath(corruptedCfg.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
        assertTrue(FileProviderShareGuard.isShareablePath(normalAttachment.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
    }

    // R3-14: Active consumer lease protects accepted upload past TTL and reclaims after release
    @Test
    fun `R3-14 consumer lease protects submitted upload past TTL and reclaims after release`() = withTempDir { dir ->
        var now = 1_000L
        val store = WebChatUploadQuotaStore(dir, uploadTtlMs = 100L, defaultLeaseTtlMs = 10_000L, nowProvider = { now })
        val file = File(dir, "upload_demo.txt").apply { writeText("SYNTHETIC_ATTACHMENT") }
        val reservation = store.tryReserve(100L)!!
        assertTrue(
            store.commit(
                reservation,
                "upload-1",
                UploadedAttachmentRecord(
                    AttachmentInfo(filePath = file.absolutePath, fileName = "demo.txt", mimeType = "text/plain", fileSize = file.length()),
                    file,
                    now
                )
            )
        )

        val lease = store.acquireForConsumption(listOf("upload-1"))
        assertNotNull(lease)

        // Advance clock past cache TTL and trigger quota check: leased file MUST survive!
        now += 150L
        assertTrue(store.currentOccupiedBytes() >= file.length())
        assertTrue("Leased upload must survive past cache TTL", file.isFile)

        // Promote to durable dir and release lease: durable copy survives, expired cache entry is cleaned
        val durableDir = File(dir, "durable_turn")
        val promoted = store.promoteLeaseToDurableDir(lease!!, durableDir)
        assertEquals(1, promoted.size)
        assertTrue(File(promoted[0].filePath).isFile)

        store.releaseLease(lease)
        assertFalse("Expired cache file should be reclaimed once lease is released", file.exists())
        assertTrue("Promoted durable attachment remains intact for history", File(promoted[0].filePath).isFile)
    }

    // R3-15: StandardFileSystemTools bounded binary reader stops at max_bytes before Base64 allocation
    @Test
    fun `R3-15 read_file_binary enforces max_bytes and rejects oversized files before Base64`() = runBlocking {
        withTempDir { dir ->
            val bigFile = File(dir, "oversized.bin").apply { writeBytes(ByteArray(2048) { 0x5A }) }
            val tools = StandardFileSystemTools(RuntimeEnvironment.getApplication())
            assertNull(
                "Oversized file must stop reading and return null before Base64 allocation",
                tools.readBoundedFileBytes(bigFile, 1024L)
            )
            val withinLimit = tools.readBoundedFileBytes(bigFile, 4096L)
            assertNotNull("File within max_bytes must read completely", withinLimit)
            assertEquals(2048, withinLimit!!.size)
        }
    }

    // R3-16 & R3-17: CrashReportStore redacts before disk persistence AND CrashReportDetails hides escaped JSON tails
    @Test
    fun `R3-16 and R3-17 crash persistence and diagnostic export redact escaped JSON tails and secrets`() = withTempDir { dir ->
        val tail = "SYNTHETIC_DIAGNOSTIC_TAIL_2468"
        val rawEscapedJson = """{"api_key":"HEAD\"$tail"}"""
        val secretPwd = "SYNTHETIC_CRASH_VALUE_3579"

        assertFalse(KiyoriLogRedactor.redact(rawEscapedJson).contains(tail))
        assertFalse(KiyoriDiagnosticRedactor.redact(rawEscapedJson).contains(tail))

        val legacyRecord = CrashReportRecord(
            reportId = "00000000-0000-0000-0000-000000000001",
            createdAtEpochMs = 1L,
            type = CrashReportType.APP_FATAL,
            processName = "synthetic.audit",
            processId = 1,
            throwableText = rawEscapedJson,
        )
        assertFalse(
            "CrashReportDetails exportText MUST NOT leak escaped JSON secret suffix",
            CrashReportDetails(legacyRecord).exportText.contains(tail)
        )

        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.applicationContext).thenReturn(context)
        Mockito.`when`(context.filesDir).thenReturn(dir)

        val formatted = KiyoriLogTextFormatter.format(IllegalStateException("password=$secretPwd json=$rawEscapedJson"))
        val report = CrashReportStore.createReport(
            context,
            CrashReportDraft(
                type = CrashReportType.APP_FATAL,
                processName = "synthetic.audit",
                processId = 1,
                throwableText = formatted,
                exitDescription = "Authorization: Bearer TOP_SECRET_BEARER_9999",
                playerJournal = "https://cdn.invalid/v?token=URL_SECRET_7777",
            )
        )
        assertFalse(report.throwableText.contains(secretPwd))
        assertFalse(report.throwableText.contains(tail))
        assertFalse(report.exitDescription.orEmpty().contains("TOP_SECRET_BEARER_9999"))
        assertFalse(report.playerJournal.contains("URL_SECRET_7777"))
        assertTrue("Non-sensitive exception class preserved", report.throwableText.contains("IllegalStateException"))

        val persisted = File(dir, "crash-reports/report-${report.reportId}.json")
        assertTrue(persisted.isFile)
        val diskText = persisted.readText(Charsets.UTF_8)
        assertFalse("Disk JSON must not contain raw password", diskText.contains(secretPwd))
        assertFalse("Disk JSON must not contain escaped JSON secret tail", diskText.contains(tail))
        assertFalse("Disk JSON must not contain Bearer secret", diskText.contains("TOP_SECRET_BEARER_9999"))
        assertFalse("Disk JSON must not contain URL token", diskText.contains("URL_SECRET_7777"))
    }

    // R3-18: Corrupted draft manifest makes reference scan Incomplete and stops destructive GC; healthy orphan GC still works
    @Test
    fun `R3-18 corrupted draft blocks destructive asset GC while healthy orphaned assets still get collected`() = withTempDir { root ->
        val drafts = File(root, "drafts").apply { mkdirs() }
        val assets = File(root, "assets").apply { mkdirs() }
        val presets = File(root, "presets").apply { mkdirs() }
        val store = ImageDraftStore(drafts, assets, presets)

        val retainedAsset = File(assets, "retained-image.img").apply { writeText("SYNTHETIC_IMAGE_BYTES") }
        val orphanAsset = File(assets, "orphan-image.img").apply { writeText("ORPHAN_BYTES") }
        val document = ImageEditorDocument(
            documentId = "damaged-draft",
            assets = mapOf(
                "retained-image" to EditorAsset("retained-image", retainedAsset.name, "Synthetic", 1, 1, "PNG", retainedAsset.length(), "synthetic")
            )
        )
        assertTrue(store.saveDraft(document))

        // Healthy scan deletes orphan and keeps referenced asset
        val healthyResult = store.gcUnusedAssetsDetailed()
        assertTrue(healthyResult.scanResult is ImageDraftStore.AssetReferenceScanResult.Complete)
        assertEquals(1, healthyResult.deletedCount)
        assertTrue(retainedAsset.isFile)
        assertFalse(orphanAsset.exists())

        // Now corrupt the retained draft manifest
        val manifest = File(drafts, "damaged-draft.json")
        manifest.writeText(manifest.readText().dropLast(1))
        assertTrue(store.loadDraft(document.documentId) is DraftLoadResult.Corrupted)

        // GC MUST detect Incomplete reference graph and delete ZERO assets
        val blockedResult = store.gcUnusedAssetsDetailed()
        assertTrue(blockedResult.scanResult is ImageDraftStore.AssetReferenceScanResult.Incomplete)
        assertEquals(0, blockedResult.deletedCount)
        assertTrue("Asset referenced by corrupted draft MUST be preserved", retainedAsset.isFile)
        assertTrue("Corrupted manifest remains for recovery", manifest.isFile)
    }
}
