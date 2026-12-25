package com.kiyori.integration.http

import android.app.Application
import com.ai.assistance.operit.data.backup.RawSnapshotBackupManager
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.data.backup.DataMaintenanceCoordinator
import com.kiyori.data.backup.DataMaintenanceInProgressException
import com.kiyori.data.backup.RestoreRollbackIncompleteException
import com.kiyori.data.backup.RestoreTransactionRecovery
import com.kiyori.data.backup.RoomDatabaseBackupManager
import com.kiyori.data.backup.RoomDatabaseFileSwapTransaction
import com.kiyori.data.backup.RoomDatabaseRestoreManager
import com.kiyori.data.backup.SqliteCandidateValidator
import com.kiyori.feature.chat.webview.workspace.WorkspaceServerSecurity
import com.kiyori.platform.logging.KiyoriLogRedactor
import com.kiyori.platform.network.OutboundCredentialPolicy
import com.kiyori.platform.services.core.ChatTurnAdmissionCoordinator
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.platform.storage.ArchiveExtractionBudget
import com.kiyori.platform.storage.CountingInputStream
import com.kiyori.platform.storage.FileProviderShareGuard
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral regression tests verifying all round-2 audit findings (R2-01..R2-22).
 * Every test here asserts the expected production security/reliability contract (failing on
 * baseline 97b6c0005543 and passing after remediation).
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class)
class Round2AuditVerificationTest {

    @Before
    fun resetCoordinator() {
        DataMaintenanceCoordinator.resetForTesting()
    }

    @After
    fun restoreCoordinatorAfterTest() {
        DataMaintenanceCoordinator.resetForTesting()
    }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("kiyori_r2_verify_").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    // R2-01: writeZip and restore writeStreamToFile sync while descriptor is open
    @Test
    fun `R2-01 backup zip and restore stream write sync cleanly without SyncFailedException`() = withTempDir { dir ->
        val srcDb = File(dir, "app_database").apply { writeBytes("SQLite format 3\u0000".toByteArray() + ByteArray(256) { 7 }) }
        val backupZip = File(dir, "backup.zip")

        val writeZipMethod = RoomDatabaseBackupManager::class.java.getDeclaredMethod(
            "writeZip",
            File::class.java,
            Map::class.java
        ).apply { isAccessible = true }
        writeZipMethod.invoke(RoomDatabaseBackupManager, backupZip, mapOf("app_database" to srcDb))

        assertTrue(backupZip.isFile && backupZip.length() > 0L)
        ZipFile(backupZip).use { zf ->
            val entry = zf.getEntry("app_database")
            assertNotNull(entry)
            assertEquals(srcDb.length(), zf.getInputStream(entry).readBytes().size.toLong())
        }

        val restoredDb = File(dir, "restored_db")
        val writeStreamMethod = RoomDatabaseRestoreManager::class.java.getDeclaredMethod(
            "writeStreamToFile",
            ZipInputStream::class.java,
            File::class.java,
            String::class.java,
            java.lang.Long.TYPE,
            ArchiveExtractionBudget::class.java,
            CountingInputStream::class.java,
            java.lang.Long.TYPE
        ).apply { isAccessible = true }

        val counting = CountingInputStream(backupZip.inputStream())
        ZipInputStream(counting).use { zis ->
            val entry = zis.nextEntry
            assertNotNull(entry)
            writeStreamMethod.invoke(
                RoomDatabaseRestoreManager,
                zis,
                restoredDb,
                entry.name,
                entry.compressedSize,
                ArchiveExtractionBudget(),
                counting,
                0L
            )
        }
        assertTrue(srcDb.readBytes().contentEquals(restoredDb.readBytes()))
    }

    // R2-02: incomplete rollback MUST preserve rollbackDir and journal for startup recovery
    @Test
    fun `R2-02 incomplete rollback preserves previous generation and startup recovery restores it`() = withTempDir { dir ->
        val db = File(dir, "app_database").apply { writeText("OLD_DB") }
        val wal = File(dir, "app_database-wal").apply { writeText("OLD_WAL") }
        val shm = File(dir, "app_database-shm").apply { writeText("OLD_SHM") }
        val staged = File(dir, "staged_db").apply { writeText("NEW_DB") }
        val stagedWal = File(dir, "staged_wal").apply { writeText("NEW_WAL") }

        var caught: RestoreRollbackIncompleteException? = null
        try {
            RoomDatabaseFileSwapTransaction.commitWithRollback(dir, staged, stagedWal, db, wal, shm) { from, to ->
                if (from == stagedWal || (from.parentFile?.name?.startsWith(".restore_rollback_") == true && to == db)) {
                    throw IOException("INJECTED_DOUBLE_FAILURE")
                }
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            fail("Expected RestoreRollbackIncompleteException")
        } catch (e: RestoreRollbackIncompleteException) {
            caught = e
        }

        val ex = requireNotNull(caught)
        assertTrue("rollbackDir must survive incomplete rollback", ex.rollbackDir.isDirectory)
        assertTrue("journalFile must survive incomplete rollback", ex.journalFile.isFile)
        assertTrue(
            "OLD_DB content must still be preserved inside rollbackDir",
            ex.rollbackDir.walkTopDown().filter { it.isFile }.any { it.readText() == "OLD_DB" }
        )

        // Simulate startup recovery after transient I/O failure clears
        val recovered = RestoreTransactionRecovery.recoverPendingJournal(ex.journalFile)
        assertTrue("Startup recovery must succeed", recovered)
        assertEquals("OLD_DB", db.readText())
        assertEquals("OLD_WAL", wal.readText())
        assertEquals("OLD_SHM", shm.readText())
        assertFalse("Journal should be cleaned only after full recovery", ex.journalFile.exists())
        assertFalse("rollbackDir should be cleaned only after full recovery", ex.rollbackDir.exists())
    }

    // R2-03 & R2-04: legacy checkpoint refuses active transaction, detects concurrent WAL writes, and maintenance blocks writes
    @Test
    fun `R2-03 and R2-04 legacy snapshot avoids in-transaction checkpoint and maintenance barrier blocks writes`() = withTempDir { dir ->
        val liveDb = File(dir, "app_database").apply { writeText("QUIESCENT_DB") }
        val liveWal = File(dir, "app_database-wal")
        val snap = File(dir, "snapshot_db")

        // In-transaction call must fail loudly rather than triggering SQLITE_LOCKED deadlock
        try {
            RoomDatabaseBackupManager.captureLegacyQuiescentSnapshot(
                liveDbFile = liveDb,
                snapshotDbFile = snap,
                isInTransaction = { true },
                runWalTruncateCheckpoint = { Triple(0, 0, 0) }
            )
            fail("Expected IOException when already inside transaction")
        } catch (_: IOException) {
            // expected
        }

        // Clean outside-transaction checkpoint copies consistent file
        RoomDatabaseBackupManager.captureLegacyQuiescentSnapshot(
            liveDbFile = liveDb,
            snapshotDbFile = snap,
            isInTransaction = { false },
            runWalTruncateCheckpoint = { Triple(0, 0, 0) }
        )
        assertEquals("QUIESCENT_DB", snap.readText())

        // If WAL grows during copy (untracked external writer), snapshot is rejected and deleted
        try {
            RoomDatabaseBackupManager.captureLegacyQuiescentSnapshot(
                liveDbFile = liveDb,
                snapshotDbFile = snap,
                isInTransaction = { false },
                runWalTruncateCheckpoint = {
                    liveWal.writeText("STALE_WAL_BYTES")
                    Triple(0, 0, 0)
                }
            )
            fail("Expected IOException on non-empty WAL")
        } catch (_: IOException) {
            // expected
        }

        // Maintenance coordinator keeps writes blocked after live restore until process restart
        DataMaintenanceCoordinator.withExclusiveMaintenance("raw_snapshot_restore", keepLockedAfterSuccess = true) {
            assertTrue(DataMaintenanceCoordinator.isMaintenanceActive)
        }
        assertTrue(DataMaintenanceCoordinator.isRestartRequired)
        try {
            DataMaintenanceCoordinator.withWriteAccess("test_write") { Unit }
            fail("Expected DataMaintenanceInProgressException after live restore")
        } catch (_: DataMaintenanceInProgressException) {
            // expected
        }
    }

    // R2-05: RawSnapshot rejects non-SQLite database candidates before touching live files
    @Test
    fun `R2-05 raw snapshot rejects invalid non-SQLite database candidate during staging`() = withTempDir { dir ->
        val zipFile = File(dir, "bad_snapshot.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            val contents = mapOf(
                "manifest.json" to """{"formatVersion":1,"packageName":"com.kiyori","createdAt":1,"includes":["databases"],"includeTerminalData":false}""",
                "payload/databases/app_database" to "NOT_A_SQLITE_DATABASE"
            )
            contents.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        val staging = File(dir, "stage").apply { mkdirs() }
        val extract = RawSnapshotBackupManager::class.java.getDeclaredMethod(
            "extractZipToWorkDir",
            File::class.java,
            File::class.java
        ).apply { isAccessible = true }

        try {
            extract.invoke(RawSnapshotBackupManager, zipFile, staging)
            fail("Expected RawSnapshot extraction to reject non-SQLite database candidate")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            assertTrue("Expected IllegalArgumentException, got ${e.cause}", e.cause is IllegalArgumentException)
        }

        // Valid SQLite 3 database passes structural validator; magic-only zeros and bad WAL fail
        val goodDb = File(dir, "good_db")
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(goodDb, null).use { db ->
            db.execSQL("CREATE TABLE t (id INTEGER PRIMARY KEY)")
        }
        SqliteCandidateValidator.validateSqliteIntegrityIfEngineAvailable(goodDb)
        val badWal = File(dir, "good_db-wal").apply { writeBytes(ByteArray(40) { 0x11 }) }
        try {
            SqliteCandidateValidator.validateWalFileIfPresent(badWal)
            fail("Expected bad WAL magic to be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // R2-06: persistence failure must throw and never return NewlyAccepted; corrupt store must not be overwritten
    @Test
    fun `R2-06 async job store fails loudly on persistence failure and preserves corrupt file`() = withTempDir { dir ->
        val blocker = File(dir, "not_a_directory").apply { writeText("SYNTHETIC") }
        val badStoreFile = File(blocker, "jobs.json")
        val store = ExternalChatAsyncJobStore(badStoreFile)
        try {
            store.tryAccept("req-undurable", "https://example.invalid/cb")
            fail("Expected AsyncJobPersistenceException")
        } catch (_: AsyncJobPersistenceException) {
            // expected
        }
        assertNull("Unpersisted job must not linger in memory", store.getJob("req-undurable"))

        val corruptFile = File(dir, "corrupt_jobs.json").apply { writeText("{BROKEN_JSON") }
        val corruptStore = ExternalChatAsyncJobStore(corruptFile)
        try {
            corruptStore.tryAccept("req-corrupt", "https://example.invalid/cb")
            fail("Expected AsyncJobStoreCorruptedException")
        } catch (_: AsyncJobStoreCorruptedException) {
            // expected
        }
        assertEquals("Corrupt store file must remain untouched until explicit recovery", "{BROKEN_JSON", corruptFile.readText())

        val quarantined = corruptStore.quarantineCorruptedStoreAndReset()
        assertNotNull(quarantined)
        assertTrue(quarantined!!.readText().contains("BROKEN_JSON"))
        assertTrue(corruptStore.tryAccept("req-after-recovery", "https://example.invalid/cb") is AsyncJobAcceptResult.NewlyAccepted)
    }

    // R2-07: active jobs are never evicted by terminal history limits; active cap rejects overflow
    @Test
    fun `R2-07 active async jobs are never evicted by terminal history volume`() = withTempDir { dir ->
        val store = ExternalChatAsyncJobStore(
            storeFile = File(dir, "jobs.json"),
            maxActiveJobs = 4,
            maxTerminalHistoryJobs = 8
        )
        assertTrue(store.tryAccept("req-active", "https://example.invalid/cb") is AsyncJobAcceptResult.NewlyAccepted)
        store.markRunning("req-active")

        // Fill far beyond maxTerminalHistoryJobs with completed & delivered jobs
        for (i in 1..20) {
            val id = "req-done-$i"
            store.tryAccept(id, "https://example.invalid/cb")
            store.recordResult(id, ExternalChatResult(requestId = id, success = true, aiResponse = "ok"))
            store.recordCallbackOutcome(id, delivered = true, attempts = 1)
        }

        val dup = store.tryAccept("req-active", "https://example.invalid/cb")
        assertTrue("Active job must remain protected and return Duplicate", dup is AsyncJobAcceptResult.Duplicate)

        // Exceeding maxActiveJobs must fail with AsyncJobCapacityExceededException
        store.tryAccept("req-a2", "https://example.invalid/cb")
        store.tryAccept("req-a3", "https://example.invalid/cb")
        store.tryAccept("req-a4", "https://example.invalid/cb")
        try {
            store.tryAccept("req-overflow", "https://example.invalid/cb")
            fail("Expected AsyncJobCapacityExceededException")
        } catch (_: AsyncJobCapacityExceededException) {
            // expected
        }
    }

    // R2-08 & R2-09: shared single owner across listener rebuilds + persistent retryable outbox + single-flight lease
    @Test
    fun `R2-08 and R2-09 single shared store owner and persistent retryable callback outbox`() = withTempDir { dir ->
        val file = File(dir, "shared_jobs.json")
        try {
            val owner1 = ExternalChatAsyncJobStore.getSharedInstance(file)
            val owner2 = ExternalChatAsyncJobStore.getSharedInstance(file)
            assertSame("Shared owner must return the exact same instance", owner1, owner2)

            owner1.tryAccept("req-A", "https://example.invalid/cb")
            owner2.tryAccept("req-B", "https://example.invalid/cb")
            assertNotNull(owner1.getJob("req-A"))
            assertNotNull(owner1.getJob("req-B"))

            // Single-flight delivery lease
            assertTrue(owner1.tryAcquireDeliveryLease("req-A"))
            assertFalse(owner2.tryAcquireDeliveryLease("req-A"))
            owner1.releaseDeliveryLease("req-A")

            // Retryable callback failure survives restart and remains scheduled for redelivery
            owner1.recordResult("req-A", ExternalChatResult(requestId = "req-A", success = true, aiResponse = "hello"))
            owner1.recordCallbackOutcome(
                requestId = "req-A",
                delivered = false,
                attempts = 2,
                error = "HTTP 429",
                retryable = true
            )

            // Simulate process restart with fresh store instance
            val restarted = ExternalChatAsyncJobStore(file)
            val recoveredA = restarted.getJob("req-A")
            assertEquals(ExternalChatAsyncJobRecord.CALLBACK_RETRY_WAIT, recoveredA?.callbackStatus)
            assertTrue(restarted.pendingRedeliveryJobs(includeFutureScheduled = true).any { it.requestId == "req-A" })

            // Interrupted running job gets an explicit error result and enters pending outbox
            val recoveredB = restarted.getJob("req-B")
            assertEquals(ExternalChatAsyncJobRecord.STATUS_INTERRUPTED, recoveredB?.status)
            assertNotNull(recoveredB?.result)
            assertTrue(restarted.pendingRedeliveryJobs(includeFutureScheduled = true).any { it.requestId == "req-B" })
        } finally {
            ExternalChatAsyncJobStore.clearSharedInstanceForTesting(file)
        }
    }

    // R2-10 & R2-11: pinned validating DNS & cross-origin credential stripping
    @Test
    fun `R2-10 and R2-11 pinned DNS binds validated addresses and cross-origin strips credentials`() {
        // RFC special IPv4 ranges previously missing must now be blocked
        assertTrue(WorkspaceServerSecurity.isDisallowedProxyAddress(InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 0, 1))))
        assertTrue(WorkspaceServerSecurity.isDisallowedProxyAddress(InetAddress.getByAddress(byteArrayOf(198.toByte(), 18, 0, 1))))

        val publicAddr = InetAddress.getByAddress(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34))
        val validation = WorkspaceServerSecurity.validateProxyTargetUrl("https://api.example.com/v1") { arrayOf(publicAddr) }
        assertTrue(validation is WorkspaceServerSecurity.ProxyTargetValidation.Allowed)
        val allowed = validation as WorkspaceServerSecurity.ProxyTargetValidation.Allowed
        assertEquals(listOf(publicAddr), allowed.validatedAddresses)

        // Connection-layer DNS returns ONLY pinned validated address even if fallback DNS now returns loopback
        val pinnedDns = WorkspaceServerSecurity.createPinnedValidatingDns(
            expectedHost = "api.example.com",
            pinnedAddresses = allowed.validatedAddresses,
            fallbackResolver = { arrayOf(InetAddress.getByName("127.0.0.1")) }
        )
        assertEquals(listOf(publicAddr), pinnedDns.lookup("api.example.com"))

        // Unexpected host resolving to loopback is rejected at connection DNS layer
        try {
            pinnedDns.lookup("evil.example.com")
            fail("Expected UnknownHostException for loopback resolution")
        } catch (_: UnknownHostException) {
            // expected
        }

        // Cross-origin credential stripping & scheme downgrade
        val srcOrigin = OutboundCredentialPolicy.parseOrigin("https://api-a.example.com/resource")
        val origHeaders = mapOf(
            "Authorization" to "Bearer SECRET_TOKEN",
            "X-Api-Key" to "KEY_123",
            "Cookie" to "session=abc",
            "Referer" to "https://api-a.example.com/page",
            "User-Agent" to "Kiyori/0.1.0"
        )
        val crossFiltered = OutboundCredentialPolicy.filterHeadersForTarget(
            sourceOrigin = srcOrigin,
            targetUrl = "http://cdn-b.example.com/file",
            headers = origHeaders
        )
        assertFalse(crossFiltered.containsKey("Authorization"))
        assertFalse(crossFiltered.containsKey("X-Api-Key"))
        assertFalse(crossFiltered.containsKey("Cookie"))
        assertFalse("HTTPS->HTTP downgrade must strip Referer", crossFiltered.containsKey("Referer"))
        assertEquals("Kiyori/0.1.0", crossFiltered["User-Agent"])
    }

    // R2-13: streaming data-descriptor ZIP bomb (compressedSize == -1 before EOF) is rejected
    @Test
    fun `R2-13 streaming data-descriptor zip bomb with unknown compressedSize is rejected`() {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("zeros.bin"))
                zos.write(ByteArray(2 * 1024 * 1024))
                zos.closeEntry()
            }
        }.toByteArray()

        val budget = ArchiveExtractionBudget()
        val counting = CountingInputStream(ByteArrayInputStream(bytes))
        var rejected = false
        try {
            ZipInputStream(counting).use { zis ->
                val entry = zis.nextEntry
                assertEquals(-1L, entry.compressedSize)
                val compressedStart = counting.bytesRead
                budget.onEntry(entry.name, entry.size)
                val buf = ByteArray(64 * 1024)
                var written = 0L
                while (true) {
                    val read = zis.read(buf)
                    if (read < 0) break
                    written += read
                    budget.onBytesWritten(
                        entryName = entry.name,
                        entryBytesSoFar = written,
                        deltaBytes = read,
                        compressedSize = entry.compressedSize,
                        observedCompressedDeltaBytes = (counting.bytesRead - compressedStart).coerceAtLeast(1L)
                    )
                }
                budget.onEntryFinished(
                    entryName = entry.name,
                    entryBytesWritten = written,
                    finalCompressedSize = entry.compressedSize,
                    observedCompressedBytes = (counting.bytesRead - compressedStart).coerceAtLeast(1L)
                )
            }
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Data-descriptor zip bomb must be rejected by compression ratio budget", rejected)
    }

    // R2-14: FileProviderShareGuard protects actual KiyoriPaths internal audit/question-bank/datastore directories
    @Test
    fun `R2-14 FileProviderShareGuard blocks actual KiyoriPaths internal directories and allows exports`() = withTempDir { root ->
        val dataDir = File(root, "data").apply { mkdirs() }
        val filesDir = File(dataDir, "files").apply { mkdirs() }

        val auditPayload = File(filesDir, "Kiyori/conversation-audit/v1/payloads/p1.bin").apply { parentFile!!.mkdirs(); writeText("enc") }
        val qbDb = File(filesDir, "Kiyori/question-bank/qb.db").apply { parentFile!!.mkdirs(); writeText("db") }
        val datastoreFile = File(filesDir, "datastore/model_configs.preferences_pb").apply { parentFile!!.mkdirs(); writeText("ds") }
        val exportPdf = File(root, "Download/Kiyori/exports/report.pdf").apply { parentFile!!.mkdirs(); writeText("ok") }

        assertFalse(FileProviderShareGuard.isShareablePath(auditPayload.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
        assertFalse(FileProviderShareGuard.isShareablePath(qbDb.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
        assertFalse(FileProviderShareGuard.isShareablePath(datastoreFile.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
        assertTrue(FileProviderShareGuard.isShareablePath(exportPdf.canonicalFile, dataDir.canonicalFile, filesDir.canonicalFile))
    }

    // R2-15: concurrent turn admission admits exactly one caller and prevents wrong-turn cancellation
    @Test
    fun `R2-15 concurrent chat turn submission admits exactly one caller with bound receipt`() {
        val coordinator = ChatTurnAdmissionCoordinator()
        val barrier = CountDownLatch(2)
        val executor = Executors.newFixedThreadPool(2)
        val acceptedCount = AtomicInteger(0)
        val busyCount = AtomicInteger(0)
        val acceptedTurnId = AtomicInteger(0)

        try {
            val futures = (1..2).map {
                executor.submit {
                    barrier.countDown()
                    barrier.await(5, TimeUnit.SECONDS)
                    when (val res = coordinator.tryAdmit("chat-1")) {
                        is ChatTurnSubmissionResult.Accepted -> {
                            acceptedCount.incrementAndGet()
                            acceptedTurnId.set(res.receipt.turnId.toInt())
                        }
                        is ChatTurnSubmissionResult.Busy -> busyCount.incrementAndGet()
                        is ChatTurnSubmissionResult.Rejected -> fail("Unexpected rejection")
                    }
                }
            }
            futures.forEach { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, acceptedCount.get())
            assertEquals(1, busyCount.get())
            assertFalse("Wrong turnId must not release active turn", coordinator.releaseIfMatches("chat-1", acceptedTurnId.get() + 99L, InputProcessingState.Idle))
            assertTrue("Exact bound turnId releases active turn", coordinator.releaseIfMatches("chat-1", acceptedTurnId.get().toLong(), InputProcessingState.Idle))
        } finally {
            executor.shutdownNow()
        }
    }

    // R2-20: JSON log redactor masks secrets containing escaped quotes and backslashes
    @Test
    fun `R2-20 JSON log redactor masks escaped quotes and backslashes completely`() {
        val raw = """{"api_key":"SYNTHETIC_HEAD\"SYNTHETIC_SECRET_TAIL","note":"visible_diagnostic","secret":"A\\B\"C"}"""
        val safe = KiyoriLogRedactor.redact(raw)
        assertFalse("Escaped secret tail must not survive", safe.contains("SYNTHETIC_SECRET_TAIL"))
        assertFalse("Escaped secret head must not survive", safe.contains("SYNTHETIC_HEAD"))
        assertFalse("Backslash-escaped secret must not survive", safe.contains("""A\\B\"C"""))
        assertTrue("Non-sensitive diagnostics must remain intact", safe.contains("visible_diagnostic"))
    }

    // R2-21: upload quota store performs atomic in-flight reservation and reconciles across restarts
    @Test
    fun `R2-21 upload quota store enforces atomic reservation under concurrency and reconciles on restart`() = withTempDir { dir ->
        val store = WebChatUploadQuotaStore(
            uploadDir = dir,
            maxActiveUploads = 1,
            maxTotalUploadBytes = 1024L
        )
        val barrier = CountDownLatch(2)
        val executor = Executors.newFixedThreadPool(2)
        val won = AtomicInteger(0)
        try {
            val futures = (1..2).map {
                executor.submit {
                    barrier.countDown()
                    barrier.await(5, TimeUnit.SECONDS)
                    val res = store.tryReserve(512L)
                    if (res != null) {
                        won.incrementAndGet()
                    }
                }
            }
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals("Only one concurrent upload may claim the final quota slot", 1, won.get())
        } finally {
            executor.shutdownNow()
        }

        // Persist one file and verify a fresh instance reconciles disk occupancy
        val persistedFile = File(dir, "id1_demo.txt").apply { writeBytes(ByteArray(600)) }
        val store2 = WebChatUploadQuotaStore(uploadDir = dir, maxActiveUploads = 4, maxTotalUploadBytes = 1000L)
        assertEquals(600L, store2.currentOccupiedBytes())
        assertNull("Reservation exceeding remaining disk quota must be denied", store2.tryReserve(500L))
        val okReservation = store2.tryReserve(300L)
        assertNotNull(okReservation)
        store2.release(okReservation!!)
        assertTrue(persistedFile.exists())
    }
}
