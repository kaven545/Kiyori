package com.kiyori.data.backup

import android.app.Application
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class)
class RestoreCommitProtocolTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private lateinit var live: File
    private lateinit var rollback: File
    private lateinit var journal: File

    @Before
    fun setUp() {
        DataMaintenanceCoordinator.resetForTesting()
        live = temporary.newFolder("live")
        rollback = temporary.newFolder("rollback_test")
        journal = File(temporary.root, RestoreTransactionRecovery.RAW_SNAPSHOT_JOURNAL_FILE_NAME)
    }

    @After
    fun tearDown() {
        DataMaintenanceCoordinator.resetForTesting()
    }

    private fun original(name: String): RestoreJournalEntry {
        val target = File(live, name).apply { writeText("old-$name") }
        val backup = File(rollback, name).apply { writeText("old-$name") }
        return RestoreJournalEntry(
            targetPath = target.absolutePath,
            backupPath = backup.absolutePath,
            existedBefore = true,
            originalSha256 = RestoreTransactionRecovery.sha256Hex(backup),
            originalSizeBytes = backup.length(),
            backupVerified = true
        )
    }

    private fun entry(name: String): RestoreJournalEntry {
        val source = File(temporary.root, "staged-$name").apply { writeText("new-$name") }
        return RestoreCommitProtocol.placeSnapshotFile(original(name), source)
    }

    private fun placeAddition(name: String): RestoreJournalEntry {
        val source = File(temporary.root, "staged-$name").apply { writeText("new-$name") }
        return RestoreCommitProtocol.placeSnapshotFile(
            RestoreJournalEntry(File(live, name).absolutePath, null, false),
            source
        )
    }

    private fun record(phase: String, vararg entries: RestoreJournalEntry) {
        RestoreTransactionRecovery.writeJournalDurably(
            journal,
            RestoreTransactionJournal(
                txId = "test",
                kind = RestoreTransactionJournal.KIND_RAW_SNAPSHOT,
                phase = phase,
                rollbackDirPath = rollback.absolutePath,
                createdAtMs = 1L,
                updatedAtMs = 1L,
                entries = entries.toList()
            )
        )
    }

    @Test
    fun `last damaged source blocks every replacement and deletion until a verified retry`() {
        val damaged = entry("a")
        val valid = entry("b")
        val addition = placeAddition("added")
        val newFile = File(addition.targetPath)
        // The journal is replayed backwards. The damaged item is checked last.
        record(
            RestoreTransactionJournal.PHASE_SWAPPING,
            damaged, valid, addition
        )
        File(rollback, "a").writeText("bad-a")
        val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal) { _, _ ->
            throw AssertionError("A failed preflight must not start staging")
        }
        assertTrue(result is StartupRecoveryResult.RecoveryRequired)
        assertTrue(DataMaintenanceCoordinator.isRecoveryRequired)
        assertEquals(
            RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
            RestoreTransactionRecovery.readJournal(journal)?.phase
        )
        assertEquals("new-a", File(live, "a").readText())
        assertEquals("new-b", File(live, "b").readText())
        assertEquals("new-added", newFile.readText())
        assertEquals("old-b", File(rollback, "b").readText())

        DataMaintenanceCoordinator.resetForTesting()
        File(rollback, "a").writeText("old-a")
        assertTrue(RestoreTransactionRecovery.recoverPendingJournal(journal))
        assertEquals("old-a", File(live, "a").readText())
        assertEquals("old-b", File(live, "b").readText())
        assertFalse(newFile.exists())
        assertFalse(rollback.exists())
        assertFalse(journal.exists())
    }

    @Test
    fun `old journal without placement fields restores missing originals and leaves absent targets alone`() {
        val existing = original("a")
        assertTrue(File(existing.targetPath).delete())
        val absent = File(live, "absent")
        record(RestoreTransactionJournal.PHASE_SWAPPING, existing, RestoreJournalEntry(absent.absolutePath, null, false))
        val old = requireNotNull(RestoreTransactionRecovery.readJournal(journal))
        // Default JSON omits optional fields, as the previous schema did for placement evidence.
        journal.writeText(Json.encodeToString(RestoreTransactionJournal.serializer(), old))
        assertFalse(journal.readText().contains("placedSha256"))
        assertTrue(RestoreTransactionRecovery.recoverPendingJournal(journal))
        assertEquals("old-a", File(live, "a").readText())
        assertFalse(absent.exists())
    }

    @Test
    fun `old journal cannot authorize replacing an unknown occupant despite verified backup`() {
        val existing = original("a")
        val missing = original("b")
        assertTrue(File(missing.targetPath).delete())
        File(existing.targetPath).writeText("new-a")
        record(RestoreTransactionJournal.PHASE_SWAPPING, existing, missing)
        val old = requireNotNull(RestoreTransactionRecovery.readJournal(journal))
        journal.writeText(Json.encodeToString(RestoreTransactionJournal.serializer(), old))
        assertFalse(journal.readText().contains("placedSha256"))
        repeat(2) {
            DataMaintenanceCoordinator.resetForTesting()
            val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
            assertTrue(result is StartupRecoveryResult.RecoveryRequired)
            assertEquals("new-a", File(existing.targetPath).readText())
            assertFalse(File(missing.targetPath).exists())
            assertEquals("old-a", File(rollback, "a").readText())
            assertEquals("old-b", File(rollback, "b").readText())
        }
    }

    @Test
    fun `preparing with an unplaced file cannot delete it or restore another target on retry`() {
        val unknown = File(live, "absent-at-planning")
        val moved = original("a")
        assertTrue(File(moved.targetPath).delete())
        record(
            RestoreTransactionJournal.PHASE_PREPARING,
            RestoreJournalEntry(unknown.absolutePath, null, false), moved
        )
        unknown.writeText("other-owner")
        repeat(2) {
            DataMaintenanceCoordinator.resetForTesting()
            val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
            assertTrue(result is StartupRecoveryResult.RecoveryRequired)
            assertTrue(DataMaintenanceCoordinator.isRecoveryRequired)
            assertEquals("other-owner", unknown.readText())
            assertFalse(File(moved.targetPath).exists())
            assertEquals("old-a", File(rollback, "a").readText())
        }
    }

    @Test
    fun `same length external edit during staging prevents replacement and deletion`() {
        val addition = placeAddition("b")
        record(RestoreTransactionJournal.PHASE_SWAPPING, entry("a"), addition)
        val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal) { source, scratch ->
            RestoreTransactionRecovery.copyWithSync(source, scratch)
            File(addition.targetPath).writeText("alt-b")
        }
        assertTrue(result is StartupRecoveryResult.RecoveryRequired)
        assertEquals("alt-b", File(addition.targetPath).readText())
        assertEquals("new-a", File(live, "a").readText())
        assertEquals("old-a", File(rollback, "a").readText())
    }

    @Test
    fun `changed preserved original during staging blocks all replacements and deletions`() {
        val kept = original("kept")
        val addition = placeAddition("added")
        record(RestoreTransactionJournal.PHASE_SWAPPING, entry("a"), kept, addition)
        val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal) { source, scratch ->
            RestoreTransactionRecovery.copyWithSync(source, scratch)
            File(kept.targetPath).writeText("alt-kept")
        }
        assertTrue(result is StartupRecoveryResult.RecoveryRequired)
        assertEquals("alt-kept", File(kept.targetPath).readText())
        assertEquals("new-a", File(live, "a").readText())
        assertEquals("new-added", File(addition.targetPath).readText())
        assertEquals("old-kept", File(rollback, "kept").readText())
    }

    @Test
    fun `same length change to a replacement during staging stops the entire batch`() {
        val replaced = entry("b")
        record(RestoreTransactionJournal.PHASE_SWAPPING, replaced, entry("a"))
        val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal) { source, scratch ->
            RestoreTransactionRecovery.copyWithSync(source, scratch)
            File(replaced.targetPath).writeText("alt-b")
        }
        assertTrue(result is StartupRecoveryResult.RecoveryRequired)
        assertEquals("alt-b", File(replaced.targetPath).readText())
        assertEquals("new-a", File(live, "a").readText())
        assertEquals("old-b", File(rollback, "b").readText())
    }

    @Test
    fun `placing unexpected bytes cannot generate deletion evidence`() {
        val source = File(temporary.root, "source").apply { writeText("new") }
        val target = File(live, "target")
        val plan = RestoreJournalEntry(target.absolutePath, null, false)
        assertThrows(IOException::class.java) {
            RestoreCommitProtocol.placeDatabasePart(plan, source) { _, destination -> destination.writeText("bad") }
        }
        assertThrows(IOException::class.java) {
            RestoreCommitProtocol.rollback(listOf(plan), rollback)
        }
        assertEquals("bad", target.readText())
    }

    @Test
    fun `Room refuses late WAL and SHM and keeps the previous generation`() {
        for (suffix in listOf("-wal", "-shm")) {
            val dir = temporary.newFolder("case$suffix")
            val db = File(dir, RoomDatabaseRestoreManager.DB_NAME).apply { writeText("old-db") }
            val stagedDb = File(dir, "staged").apply { writeText("new-db") }
            val late = File(dir, db.name + suffix)
            val failure = assertThrows(RestoreRollbackIncompleteException::class.java) {
                RoomDatabaseFileSwapTransaction.commitWithRollback(
                    dir, stagedDb, null, db, File(dir, db.name + "-wal"), File(dir, db.name + "-shm")
                ) { from, to ->
                    atomicallyReplaceDatabaseFile(from, to)
                    if (from == stagedDb) late.writeText("unowned")
                }
            }
            assertEquals("unowned", late.readText())
            assertEquals("new-db", db.readText())
            assertEquals("old-db", File(failure.rollbackDir, db.name).readText())
            assertEquals(
                RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
                RestoreTransactionRecovery.readJournal(failure.journalFile)?.phase
            )
        }
    }

    @Test
    fun `Room preserves an unowned sidecar recreated after its original moved even on retry`() {
        for (suffix in listOf("-wal", "-shm")) {
            val dir = temporary.newFolder("old$suffix")
            val db = File(dir, RoomDatabaseRestoreManager.DB_NAME).apply { writeText("old-db") }
            val sidecar = File(dir, db.name + suffix).apply { writeText("old-sidecar") }
            val staged = File(dir, "staged").apply { writeText("new-db") }
            val failure = assertThrows(RestoreRollbackIncompleteException::class.java) {
                RoomDatabaseFileSwapTransaction.commitWithRollback(
                    dir, staged, null, db, File(dir, db.name + "-wal"), File(dir, db.name + "-shm")
                ) { from, to ->
                    atomicallyReplaceDatabaseFile(from, to)
                    if (from == staged) sidecar.writeText("alt-sidecar")
                }
            }
            assertEquals("alt-sidecar", sidecar.readText())
            assertEquals("new-db", db.readText())
            repeat(2) {
                DataMaintenanceCoordinator.resetForTesting()
                val result = RestoreTransactionRecovery.recoverPendingJournalStrict(failure.journalFile)
                assertTrue(result is StartupRecoveryResult.RecoveryRequired)
                assertEquals("alt-sidecar", sidecar.readText())
                assertEquals("new-db", db.readText())
                assertEquals("old-sidecar", File(failure.rollbackDir, sidecar.name).readText())
                assertEquals("old-db", File(failure.rollbackDir, db.name).readText())
            }
            DataMaintenanceCoordinator.resetForTesting()
        }
    }

    @Test
    fun `failed WAL placement removes only the newly placed verified DB`() {
        val db = File(live, RoomDatabaseRestoreManager.DB_NAME)
        val stagedDb = File(live, "staged-db").apply { writeText("new-db") }
        val stagedWal = File(live, "staged-wal").apply { writeText("new-wal") }
        val injected = IOException("WAL placement failed")
        val failure = assertThrows(IOException::class.java) {
            RoomDatabaseFileSwapTransaction.commitWithRollback(
                live, stagedDb, stagedWal, db, File(live, db.name + "-wal"), File(live, db.name + "-shm")
            ) { from, to ->
                if (from == stagedWal) throw injected
                atomicallyReplaceDatabaseFile(from, to)
            }
        }
        assertTrue(failure === injected)
        assertFalse(db.exists())
        assertFalse(File(live, RestoreTransactionRecovery.ROOM_JOURNAL_FILE_NAME).exists())
        assertEquals("new-wal", stagedWal.readText())
    }

    @Test
    fun `preparing retains a matching live original despite corrupt backup`() {
        val original = original("a")
        File(rollback, "a").writeText("bad-a")
        record(RestoreTransactionJournal.PHASE_PREPARING, original)
        assertTrue(RestoreTransactionRecovery.recoverPendingJournal(journal) { _, _ ->
            throw AssertionError("Original must not be replaced")
        })
        assertEquals("old-a", File(live, "a").readText())
    }

    @Test
    fun `legacy backup without digest is insufficient even with matching length`() {
        record(RestoreTransactionJournal.PHASE_NEEDS_RECOVERY, entry("a").copy(originalSha256 = null))
        val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
        assertTrue(result is StartupRecoveryResult.RecoveryRequired)
        assertTrue(DataMaintenanceCoordinator.isRecoveryRequired)
        assertEquals("new-a", File(live, "a").readText())
        assertEquals("old-a", File(rollback, "a").readText())
        assertTrue(journal.isFile)
    }

    @Test
    fun `duplicate targets and inconsistent sizes cannot authorize changes`() {
        val a = entry("a")
        assertThrows(IOException::class.java) {
            RestoreCommitProtocol.rollback(listOf(a, a), rollback)
        }
        assertThrows(IOException::class.java) {
            RestoreCommitProtocol.rollback(listOf(a.copy(originalSizeBytes = 1L)), rollback)
        }
        assertEquals("new-a", File(live, "a").readText())
    }

    @Test
    fun `last damaged scratch file blocks publishing the entire batch`() {
        val entries = listOf(entry("a"), entry("b"))
        var copies = 0
        assertThrows(IOException::class.java) {
            RestoreCommitProtocol.rollback(
                entries, rollback,
                copyToStage = { source, scratch ->
                    assertEquals(live, scratch.parentFile)
                    RestoreTransactionRecovery.copyWithSync(source, scratch)
                    if (++copies == 2) scratch.writeText("bad-a")
                },
                replaceFile = { _, _ -> throw AssertionError("No scratch file can be published") }
            )
        }
        assertEquals(2, copies)
        assertEquals("new-a", File(live, "a").readText())
        assertEquals("new-b", File(live, "b").readText())
        assertEquals(setOf("a", "b"), live.list().orEmpty().toSet())
        assertEquals("old-a", File(rollback, "a").readText())
        assertEquals("old-b", File(rollback, "b").readText())
    }

    @Test
    fun `Room keeps the placed DB if a required WAL backup is corrupt`() {
        val db = File(live, RoomDatabaseRestoreManager.DB_NAME).apply { writeText("old-db") }
        val wal = File(live, db.name + "-wal").apply { writeText("old-wal") }
        val stagedDb = File(live, "new-db").apply { writeText("new-db") }
        val stagedWal = File(live, "new-wal").apply { writeText("new-wal") }
        lateinit var walBackup: File
        val failure = assertThrows(RestoreRollbackIncompleteException::class.java) {
            RoomDatabaseFileSwapTransaction.commitWithRollback(
                live, stagedDb, stagedWal, db, wal, File(live, db.name + "-shm")
            ) { from, to ->
                if (from == wal) walBackup = to
                if (from == stagedWal) {
                    walBackup.writeText("bad-wal")
                    throw IOException("Simulated placement failure")
                }
                atomicallyReplaceDatabaseFile(from, to)
            }
        }
        assertEquals("new-db", db.readText())
        assertFalse(wal.exists())
        assertEquals("old-db", File(failure.rollbackDir, db.name).readText())
        assertEquals(
            RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
            RestoreTransactionRecovery.readJournal(failure.journalFile)?.phase
        )
    }

    @Test
    fun `committed journal cannot select another transaction for cleanup`() {
        val other = temporary.newFolder("rollback_other")
        val original = File(other, "data").apply { writeText("unrelated") }
        record(RestoreTransactionJournal.PHASE_COMMITTED, entry("a"))
        val valid = checkNotNull(RestoreTransactionRecovery.readJournal(journal))
        RestoreTransactionRecovery.writeJournalDurably(journal, valid.copy(rollbackDirPath = other.absolutePath))
        assertTrue(RestoreTransactionRecovery.recoverPendingJournalStrict(journal) is StartupRecoveryResult.CorruptedJournal)
        assertEquals("unrelated", original.readText())
        assertTrue(journal.isFile)
        assertEquals("old-a", File(rollback, "a").readText())
    }

    @Test
    fun `cleanup preserves unexpected directories and keeps the committed journal for retry`() {
        record(RestoreTransactionJournal.PHASE_COMMITTED, entry("a"))
        val child = File(rollback, "unexpected").apply { mkdir() }
        val original = File(child, "data").apply { writeText("unrelated") }
        assertFalse(RestoreTransactionRecovery.cleanupCommittedArtifacts(journal, rollback))
        assertEquals("unrelated", original.readText())
        assertTrue(journal.isFile)
        assertEquals("old-a", File(rollback, "a").readText())
    }

    @Test
    fun `replaying a committed journal only finishes cleanup`() {
        record(RestoreTransactionJournal.PHASE_COMMITTED, entry("a"))
        assertTrue(RestoreTransactionRecovery.recoverPendingJournal(journal))
        assertEquals("new-a", File(live, "a").readText())
        assertFalse(journal.exists())
        assertFalse(rollback.exists())
        assertEquals(
            StartupRecoveryResult.NoPending,
            RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
        )
    }

    @Test
    fun `unrecognized phase is preserved across attempts`() {
        record("future_phase", entry("a"))
        val untouched = journal.readText()
        repeat(2) {
            val result = RestoreTransactionRecovery.recoverPendingJournalStrict(journal)
            assertTrue(result is StartupRecoveryResult.CorruptedJournal)
            assertEquals(untouched, journal.readText())
            assertEquals("new-a", File(live, "a").readText())
            assertEquals("old-a", File(rollback, "a").readText())
        }
    }
}
