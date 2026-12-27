package com.kiyori.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Explicit process-wide lifecycle states for data maintenance and restore recovery.
 */
enum class MaintenanceState {
    NORMAL,
    ENTERING_MAINTENANCE,
    QUIESCENT,
    REPLACING,
    RESTART_REQUIRED,
    RECOVERY_REQUIRED
}

/**
 * Thrown when a data-modifying or owner-open operation is attempted while a backup/restore
 * maintenance window, post-restore restart barrier, or recovery lock is active.
 */
open class DataMaintenanceInProgressException(
    val reason: String,
    message: String = "Data maintenance in progress ($reason); writes are temporarily blocked"
) : IllegalStateException(message)

/**
 * Thrown when an interrupted restore, incomplete rollback, or corrupted recovery journal leaves
 * the data generation unverified and requires explicit recovery before normal DB/writer access.
 */
class DataRecoveryRequiredException(
    reason: String,
    val journalFile: File? = null,
    val rollbackDir: File? = null,
    message: String = "Data recovery required ($reason); normal database and writer access is locked"
) : DataMaintenanceInProgressException(reason = reason, message = message)

/**
 * Thrown when both forward restore placement and rollback fail, leaving the previous
 * generation preserved in [rollbackDir] with a durable recovery journal so startup
 * recovery or manual intervention can recover the data.
 */
class RestoreRollbackIncompleteException(
    val rollbackDir: File,
    val journalFile: File,
    message: String,
    cause: Throwable
) : IOException(message, cause)

/**
 * Strongly typed outcome of startup recovery inspection/execution.
 */
sealed class StartupRecoveryResult {
    data object NoPending : StartupRecoveryResult()

    data class Recovered(
        val txId: String,
        val kind: String,
        val cleanupComplete: Boolean
    ) : StartupRecoveryResult()

    data class RecoveryRequired(
        val journalFile: File,
        val rollbackDir: File?,
        val reason: String
    ) : StartupRecoveryResult()

    data class CorruptedJournal(
        val journalFile: File,
        val reason: String
    ) : StartupRecoveryResult()

    val allowsNormalAccess: Boolean
        get() = this is NoPending || this is Recovered
}

/**
 * Single process-wide maintenance barrier coordinating backup/restore quiescence and recovery
 * admission across known data owners (Room, ObjectBox, QuestionBank SQLite, DataStore configs,
 * AsyncJobStore, and backup/restore transactions).
 *
 * State invariants:
 * - [MaintenanceState.ENTERING_MAINTENANCE] blocks new writers/openers immediately while active
 *   synchronous and suspend leases drain.
 * - [MaintenanceState.RESTART_REQUIRED] blocks writes and owner reopens after a live restore
 *   until the process restarts.
 * - [MaintenanceState.RECOVERY_REQUIRED] is entered on incomplete rollback, failed startup recovery,
 *   or corrupted recovery journal; it is NEVER silently cleared by finally blocks.
 */
object DataMaintenanceCoordinator {
    private const val TAG = "DataMaintenance"
    private const val LEASE_DRAIN_TIMEOUT_MS = 5_000L

    private val rwLock = ReentrantReadWriteLock(true)
    private val maintenanceAdmissionLock = Any()
    private val activeSuspendWriteLeases = AtomicInteger(0)

    private val _state = MutableStateFlow(MaintenanceState.NORMAL)
    val state: StateFlow<MaintenanceState> = _state.asStateFlow()

    private val _maintenanceReason = MutableStateFlow<String?>(null)
    val maintenanceReason: StateFlow<String?> = _maintenanceReason.asStateFlow()

    @Volatile
    private var restartRequiredReason: String? = null

    @Volatile
    private var recoveryRequiredReason: String? = null

    @Volatile
    private var recoveryJournalFile: File? = null

    @Volatile
    private var recoveryRollbackDir: File? = null

    val isMaintenanceActive: Boolean
        get() = _state.value != MaintenanceState.NORMAL

    val isRestartRequired: Boolean
        get() = _state.value == MaintenanceState.RESTART_REQUIRED

    val isRecoveryRequired: Boolean
        get() = _state.value == MaintenanceState.RECOVERY_REQUIRED

    fun enterRecoveryRequired(
        reason: String,
        journalFile: File? = null,
        rollbackDir: File? = null
    ) = synchronized(maintenanceAdmissionLock) {
        recoveryRequiredReason = reason
        if (journalFile != null) recoveryJournalFile = journalFile
        if (rollbackDir != null) recoveryRollbackDir = rollbackDir
        _maintenanceReason.value = reason
        _state.value = MaintenanceState.RECOVERY_REQUIRED
    }

    fun assertWritable(operation: String) {
        when (_state.value) {
            MaintenanceState.RECOVERY_REQUIRED -> {
                val reason = recoveryRequiredReason ?: _maintenanceReason.value ?: "recovery_required"
                throw DataRecoveryRequiredException(
                    reason = reason,
                    journalFile = recoveryJournalFile,
                    rollbackDir = recoveryRollbackDir,
                    message = "Cannot execute '$operation': recovery required ($reason)"
                )
            }
            MaintenanceState.RESTART_REQUIRED -> {
                val reason = restartRequiredReason ?: _maintenanceReason.value ?: "restart_required"
                throw DataMaintenanceInProgressException(
                    reason = reason,
                    message = "Cannot execute '$operation': restore completed ($reason), restart required"
                )
            }
            MaintenanceState.ENTERING_MAINTENANCE,
            MaintenanceState.QUIESCENT,
            MaintenanceState.REPLACING -> {
                val reason = _maintenanceReason.value ?: _state.value.name.lowercase()
                throw DataMaintenanceInProgressException(
                    reason = reason,
                    message = "Cannot execute '$operation': maintenance window active ($reason)"
                )
            }
            MaintenanceState.NORMAL -> Unit
        }
    }

    fun assertDatabaseOpenAllowed(operation: String) {
        assertWritable(operation)
    }

    fun <T> withWriteAccess(operation: String, block: () -> T): T {
        assertWritable(operation)
        val readLock = rwLock.readLock()
        if (!readLock.tryLock()) {
            assertWritable(operation)
            throw DataMaintenanceInProgressException(
                reason = _maintenanceReason.value ?: restartRequiredReason ?: recoveryRequiredReason ?: "exclusive_maintenance",
                message = "Cannot execute '$operation': exclusive maintenance lock is held"
            )
        }
        try {
            assertWritable(operation)
            return block()
        } finally {
            readLock.unlock()
        }
    }

    /**
     * Maintenance-aware write lease for suspend writers (such as DataStore edits) that cannot
     * hold a thread-owned [ReentrantReadWriteLock] across suspension points.
     */
    suspend fun <T> withSuspendWriteAccess(operation: String, block: suspend () -> T): T {
        val readLock = rwLock.readLock()
        if (!readLock.tryLock()) {
            assertWritable(operation)
            throw DataMaintenanceInProgressException(
                reason = _maintenanceReason.value ?: restartRequiredReason ?: recoveryRequiredReason ?: "exclusive_maintenance",
                message = "Cannot execute '$operation': exclusive maintenance lock is held"
            )
        }
        try {
            assertWritable(operation)
            activeSuspendWriteLeases.incrementAndGet()
        } finally {
            readLock.unlock()
        }
        try {
            assertWritable(operation)
            return block()
        } finally {
            activeSuspendWriteLeases.decrementAndGet()
        }
    }

    internal fun markReplacing() = synchronized(maintenanceAdmissionLock) {
        if (_state.value == MaintenanceState.QUIESCENT || _state.value == MaintenanceState.ENTERING_MAINTENANCE) {
            _state.value = MaintenanceState.REPLACING
        }
    }

    /**
     * Enters an exclusive maintenance window:
     * 1. Rejects new writers immediately via [MaintenanceState.ENTERING_MAINTENANCE].
     * 2. Acquires exclusive write lock and drains in-flight guarded writers to [MaintenanceState.QUIESCENT].
     * 3. Executes [block].
     * 4. On [RestoreRollbackIncompleteException] or unconfirmed failure/Error, locks into
     *    [MaintenanceState.RECOVERY_REQUIRED] and NEVER reopens normal writes.
     * 5. On clean success with [keepLockedAfterSuccess], locks into [MaintenanceState.RESTART_REQUIRED].
     */
    fun <T> withExclusiveMaintenance(
        reason: String,
        keepLockedAfterSuccess: Boolean = false,
        block: () -> T
    ): T {
        val (previousState, previousReason) = synchronized(maintenanceAdmissionLock) {
            // 准入与 ENTERING 必须原子化：等待写锁的第二项维护也不能覆盖当前状态，
            // 更不能在恢复已要求重启时再执行一次数据替换。
            assertWritable("exclusive_maintenance:$reason")
            val previous = _state.value to _maintenanceReason.value
            _maintenanceReason.value = reason
            _state.value = MaintenanceState.ENTERING_MAINTENANCE
            previous
        }

        val writeLock = rwLock.writeLock()
        writeLock.lock()
        var succeeded = false
        var enteredRecovery = false
        try {
            val drainDeadline = System.currentTimeMillis() + LEASE_DRAIN_TIMEOUT_MS
            while (activeSuspendWriteLeases.get() > 0 && System.currentTimeMillis() < drainDeadline) {
                try {
                    Thread.sleep(5L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            if (activeSuspendWriteLeases.get() > 0) {
                throw DataMaintenanceInProgressException(
                    reason = reason,
                    message = "Cannot enter exclusive maintenance '$reason': active writers did not drain in time"
                )
            }
            synchronized(maintenanceAdmissionLock) {
                if (_state.value == MaintenanceState.RECOVERY_REQUIRED) {
                    assertWritable("exclusive_maintenance:$reason")
                }
                _state.value = MaintenanceState.QUIESCENT
            }
            val result = block()
            synchronized(maintenanceAdmissionLock) {
                if (_state.value == MaintenanceState.RECOVERY_REQUIRED) {
                    assertWritable("exclusive_maintenance:$reason")
                }
                succeeded = true
                if (keepLockedAfterSuccess) {
                    restartRequiredReason = reason
                    _state.value = MaintenanceState.RESTART_REQUIRED
                }
            }
            return result
        } catch (incomplete: RestoreRollbackIncompleteException) {
            enteredRecovery = true
            enterRecoveryRequired(
                reason = incomplete.message ?: "incomplete_rollback:$reason",
                journalFile = incomplete.journalFile,
                rollbackDir = incomplete.rollbackDir
            )
            throw incomplete
        } catch (fatal: Error) {
            // An Error (e.g. abrupt abort mid-swap) means rollback confirmation did not run;
            // fail closed into RECOVERY_REQUIRED instead of silently reopening writes.
            enteredRecovery = true
            enterRecoveryRequired(reason = "aborted_maintenance:$reason:${fatal.javaClass.simpleName}")
            throw fatal
        } finally {
            synchronized(maintenanceAdmissionLock) {
                if (enteredRecovery || _state.value == MaintenanceState.RECOVERY_REQUIRED) {
                    // Keep RECOVERY_REQUIRED permanently until verified recovery completes.
                } else if (succeeded && keepLockedAfterSuccess) {
                    _state.value = MaintenanceState.RESTART_REQUIRED
                } else {
                    _maintenanceReason.value = previousReason
                    _state.value = if (restartRequiredReason != null) {
                        MaintenanceState.RESTART_REQUIRED
                    } else {
                        previousState
                    }
                }
            }
            writeLock.unlock()
        }
    }

    internal fun resetForTesting() {
        val writeLock = rwLock.writeLock()
        writeLock.lock()
        try {
            activeSuspendWriteLeases.set(0)
            _maintenanceReason.value = null
            restartRequiredReason = null
            recoveryRequiredReason = null
            recoveryJournalFile = null
            recoveryRollbackDir = null
            _state.value = MaintenanceState.NORMAL
        } finally {
            writeLock.unlock()
        }
    }
}

@Serializable
data class RestoreJournalEntry(
    val targetPath: String,
    val backupPath: String?,
    val existedBefore: Boolean,
    val originalSha256: String? = null,
    val originalSizeBytes: Long? = null,
    val backupVerified: Boolean = false,
    // Optional for old journals. Record additions and replacements only after source verification.
    val placedSha256: String? = null,
    val placedSizeBytes: Long? = null
)

@Serializable
data class RestoreTransactionJournal(
    val txId: String,
    val kind: String,
    val phase: String,
    val rollbackDirPath: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val entries: List<RestoreJournalEntry>,
    val lastError: String? = null
) {
    companion object {
        const val KIND_ROOM_DB = "room_db"
        const val KIND_RAW_SNAPSHOT = "raw_snapshot"

        const val PHASE_PREPARING = "preparing"
        const val PHASE_SWAPPING = "swapping"
        const val PHASE_COMMITTED = "committed"
        const val PHASE_NEEDS_RECOVERY = "needs_recovery"
    }
}

/**
 * Durable write-ahead journal and startup recovery coordinator for Room DB and RawSnapshot
 * restore transactions.
 *
 * Invariants:
 * 1. The journal is persisted durably (fsync + atomic rename) BEFORE any live file is moved,
 *    overwritten, or deleted.
 * 2. Every rollback backup copy is fsync'd before modifying the live target.
 * 3. Startup recovery returns a strongly typed [StartupRecoveryResult]. Corrupted journals or
 *    unverifiable/missing backups transition [DataMaintenanceCoordinator] to
 *    [MaintenanceState.RECOVERY_REQUIRED] so business owners cannot open mixed generations.
 * 4. A rollback directory is NEVER deleted unless the transaction reached [PHASE_COMMITTED] OR
 *    100% of previous-generation entries were restored and verified.
 */
object RestoreTransactionRecovery {
    private const val TAG = "RestoreRecovery"
    internal const val ROOM_JOURNAL_FILE_NAME = ".restore_pending_recovery.json"
    internal const val RAW_SNAPSHOT_RECOVERY_DIR_NAME = "kiyori_restore_recovery"
    internal const val RAW_SNAPSHOT_JOURNAL_FILE_NAME = "raw_snapshot_pending_recovery.json"

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    internal fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun writeJournalDurably(journalFile: File, journal: RestoreTransactionJournal) {
        val parent = journalFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmpFile = File(parent, "${journalFile.name}.${UUID.randomUUID()}.tmp")
        val payload = json.encodeToString(journal).toByteArray(Charsets.UTF_8)
        try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(payload)
                fos.flush()
                fos.fd.sync()
            }
            try {
                Files.move(
                    tmpFile.toPath(),
                    journalFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmpFile.toPath(),
                    journalFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            throw e
        }
    }

    internal sealed class JournalReadResult {
        data object Absent : JournalReadResult()
        data class Valid(val journal: RestoreTransactionJournal) : JournalReadResult()
        data class Corrupted(val reason: String, val cause: Throwable? = null) : JournalReadResult()
    }

    // 事务目录由写入端按类型和事务 ID 唯一指定，不能把日志内的任意路径当作可清理目录。
    private fun ownsRollbackDirectory(journalFile: File, journal: RestoreTransactionJournal): Boolean {
        if (!journal.txId.matches(Regex("[A-Za-z0-9_-]+"))) return false
        val expected = when (journal.kind) {
            RestoreTransactionJournal.KIND_ROOM_DB -> {
                if (journalFile.name != ROOM_JOURNAL_FILE_NAME) return false
                ".restore_rollback_${journal.txId}"
            }
            RestoreTransactionJournal.KIND_RAW_SNAPSHOT -> {
                if (journalFile.name != RAW_SNAPSHOT_JOURNAL_FILE_NAME) return false
                "rollback_${journal.txId}"
            }
            else -> return false
        }
        val directory = File(journal.rollbackDirPath)
        return directory == File(journalFile.absoluteFile.parentFile, expected) &&
            (Files.notExists(directory.toPath(), NOFOLLOW_LINKS) || Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS))
    }

    internal fun readJournalStrict(journalFile: File): JournalReadResult {
        if (Files.notExists(journalFile.toPath(), NOFOLLOW_LINKS)) return JournalReadResult.Absent
        if (!Files.isRegularFile(journalFile.toPath(), NOFOLLOW_LINKS)) {
            return JournalReadResult.Corrupted("Recovery journal path is not a regular file: ${journalFile.absolutePath}")
        }
        return try {
            val parsed = json.decodeFromString(
                RestoreTransactionJournal.serializer(),
                journalFile.readText(Charsets.UTF_8)
            )
            if (parsed.txId.isBlank() || parsed.rollbackDirPath.isBlank() || parsed.phase.isBlank()) {
                JournalReadResult.Corrupted("Recovery journal is missing required metadata fields")
            } else if (!ownsRollbackDirectory(journalFile, parsed)) {
                JournalReadResult.Corrupted("Recovery directory does not belong to this transaction")
            } else if (parsed.phase == RestoreTransactionJournal.PHASE_PREPARING &&
                parsed.entries.any { it.placedSha256 != null || it.placedSizeBytes != null }
            ) {
                JournalReadResult.Corrupted("Preparing journal cannot confirm file placements")
            } else {
                when (parsed.phase) {
                    RestoreTransactionJournal.PHASE_PREPARING,
                    RestoreTransactionJournal.PHASE_SWAPPING,
                    RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
                    RestoreTransactionJournal.PHASE_COMMITTED -> JournalReadResult.Valid(parsed)
                    else -> JournalReadResult.Corrupted("Unrecognized restore phase")
                }
            }
        } catch (err: Exception) {
            KiyoriLogger.e(TAG, "Failed to parse restore recovery journal: ${journalFile.absolutePath}", err)
            JournalReadResult.Corrupted(err.message ?: err.javaClass.simpleName, err)
        }
    }

    internal fun readJournal(journalFile: File): RestoreTransactionJournal? {
        return (readJournalStrict(journalFile) as? JournalReadResult.Valid)?.journal
    }

    /**
     * Runs early during main process startup (before AppDatabase / ObjectBox / DataStore owners open)
     * to finish rolling back any interrupted restore transaction.
     *
     * Returns the aggregate [StartupRecoveryResult]. Any [StartupRecoveryResult.RecoveryRequired]
     * or [StartupRecoveryResult.CorruptedJournal] locks [DataMaintenanceCoordinator] into
     * [MaintenanceState.RECOVERY_REQUIRED] so normal database opens are blocked.
     */
    fun runStartupRecoveryIfNeeded(context: Context): StartupRecoveryResult {
        val dbDir = context.getDatabasePath("app_database").parentFile
        var aggregate: StartupRecoveryResult = StartupRecoveryResult.NoPending
        if (dbDir != null && dbDir.isDirectory) {
            val roomResult = recoverPendingJournalStrict(File(dbDir, ROOM_JOURNAL_FILE_NAME))
            if (!roomResult.allowsNormalAccess) return roomResult
            if (roomResult is StartupRecoveryResult.Recovered) aggregate = roomResult
        }
        val rawRecoveryDir = rawSnapshotRecoveryRoot(context)
        val rawJournal = File(rawRecoveryDir, RAW_SNAPSHOT_JOURNAL_FILE_NAME)
        if (rawJournal.exists()) {
            val rawResult = recoverPendingJournalStrict(rawJournal)
            if (!rawResult.allowsNormalAccess) return rawResult
            if (rawResult is StartupRecoveryResult.Recovered) aggregate = rawResult
        }
        return aggregate
    }

    internal fun rawSnapshotRecoveryRoot(context: Context): File {
        val base = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
        return File(base, RAW_SNAPSHOT_RECOVERY_DIR_NAME)
    }

    /**
     * Strictly evaluates and recovers [journalFile], returning a typed [StartupRecoveryResult].
     *
     * Rules:
     * - Corrupted journal -> preserves file, locks [DataMaintenanceCoordinator] in
     *   [MaintenanceState.RECOVERY_REQUIRED], returns [StartupRecoveryResult.CorruptedJournal].
     * - [RestoreTransactionJournal.PHASE_COMMITTED] -> new generation already confirmed; only
     *   retries cleanup of rollback dir and journal without rolling back committed data.
     * - Interrupted swaps -> verify the entire rollback set first. Preserve matching originals.
     *   [restoreAction] copies to scratch files only. Any missing evidence or failure to verify
     *   the resulting generation locks the coordinator into [MaintenanceState.RECOVERY_REQUIRED].
     */
    internal fun recoverPendingJournalStrict(
        journalFile: File,
        restoreAction: (File, File) -> Unit = ::copyWithSync
    ): StartupRecoveryResult {
        val journal = when (val read = readJournalStrict(journalFile)) {
            JournalReadResult.Absent -> return StartupRecoveryResult.NoPending
            is JournalReadResult.Corrupted -> {
                DataMaintenanceCoordinator.enterRecoveryRequired(
                    reason = "corrupted_recovery_journal:${read.reason}",
                    journalFile = journalFile
                )
                return StartupRecoveryResult.CorruptedJournal(journalFile, read.reason)
            }
            is JournalReadResult.Valid -> read.journal
        }

        val rollbackDir = File(journal.rollbackDirPath)

        // If the swap already persisted PHASE_COMMITTED before cleanup completed, finish cleanup
        // without rolling back the committed new generation.
        if (journal.phase == RestoreTransactionJournal.PHASE_COMMITTED) {
            val cleanupOk = cleanupCommittedArtifacts(journalFile, rollbackDir)
            KiyoriLogger.i(TAG, "Finalized cleanup for committed restore ${journal.txId} (cleanupOk=$cleanupOk)")
            return StartupRecoveryResult.Recovered(journal.txId, journal.kind, cleanupOk)
        }

        val rollbackError = try {
            RestoreCommitProtocol.rollback(journal.entries, rollbackDir, copyToStage = restoreAction)
            null
        } catch (err: Exception) {
            KiyoriLogger.e(TAG, "Startup recovery failed for ${journal.txId}", err)
            err
        }

        if (rollbackError == null) {
            // DB-03: 必须先将恢复日志持久化为 PHASE_COMMITTED 再清理 rollbackDir；
            // 若日志更新失败，绝不能删除 rollbackDir 或放行正常访问，否则下次启动会看到未提交日志与缺失副本。
            try {
                writeJournalDurably(
                    journalFile,
                    journal.copy(
                        phase = RestoreTransactionJournal.PHASE_COMMITTED,
                        updatedAtMs = System.currentTimeMillis(),
                        lastError = null
                    )
                )
            } catch (journalErr: Exception) {
                val reason = "Rollback succeeded, but persisting PHASE_COMMITTED journal failed: ${journalErr.message ?: journalErr.javaClass.simpleName}"
                KiyoriLogger.e(TAG, reason, journalErr)
                DataMaintenanceCoordinator.enterRecoveryRequired(
                    reason = reason,
                    journalFile = journalFile,
                    rollbackDir = rollbackDir
                )
                return StartupRecoveryResult.RecoveryRequired(
                    journalFile = journalFile,
                    rollbackDir = rollbackDir,
                    reason = reason
                )
            }
            val cleanupOk = cleanupCommittedArtifacts(journalFile, rollbackDir)
            KiyoriLogger.i(
                TAG,
                "Recovered interrupted restore transaction ${journal.txId} (${journal.kind}, cleanupOk=$cleanupOk)"
            )
            return StartupRecoveryResult.Recovered(journal.txId, journal.kind, cleanupOk)
        }

        val failureReason = rollbackError.message ?: "Recovery incomplete for transaction ${journal.txId}"
        runCatching {
            writeJournalDurably(
                journalFile,
                journal.copy(
                    phase = RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
                    updatedAtMs = System.currentTimeMillis(),
                    lastError = failureReason
                )
            )
        }
        DataMaintenanceCoordinator.enterRecoveryRequired(
            reason = failureReason,
            journalFile = journalFile,
            rollbackDir = rollbackDir
        )
        return StartupRecoveryResult.RecoveryRequired(
            journalFile = journalFile,
            rollbackDir = rollbackDir,
            reason = failureReason
        )
    }

    internal fun recoverPendingJournal(
        journalFile: File,
        restoreAction: (File, File) -> Unit = ::copyWithSync
    ): Boolean {
        return recoverPendingJournalStrict(journalFile, restoreAction) is StartupRecoveryResult.Recovered
    }

    internal fun cleanupCommittedArtifacts(journalFile: File, rollbackDir: File): Boolean {
        // 两个写入端只创建一层普通副本。发现子目录或链接则保留已提交日志供重试。
        val directory = rollbackDir.toPath()
        val dirRemoved = when {
            Files.notExists(directory, NOFOLLOW_LINKS) -> true
            !Files.isDirectory(directory, NOFOLLOW_LINKS) -> false
            else -> rollbackDir.listFiles()?.let { files ->
                files.all { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) } &&
                    files.all { it.delete() } && rollbackDir.delete()
            } == true
        }
        val journalRemoved = dirRemoved && (Files.notExists(journalFile.toPath(), NOFOLLOW_LINKS) || journalFile.delete())
        if (!dirRemoved || !journalRemoved) {
            KiyoriLogger.w(
                TAG,
                "Restore cleanup incomplete (dirRemoved=$dirRemoved, journalRemoved=$journalRemoved)"
            )
        }
        return dirRemoved && journalRemoved
    }

    private fun cleanupRollbackArtifacts(
        journalFile: File,
        rollbackDir: File,
        journal: RestoreTransactionJournal
    ): Boolean {
        // Persist PHASE_COMMITTED before deleting rollbackDir so if journalFile deletion fails
        // after rollbackDir is removed, the next startup will only retry cleanup instead of
        // treating missing backup files as an unverified rollback failure.
        runCatching {
            writeJournalDurably(
                journalFile,
                journal.copy(
                    phase = RestoreTransactionJournal.PHASE_COMMITTED,
                    updatedAtMs = System.currentTimeMillis(),
                    lastError = null
                )
            )
        }
        return cleanupCommittedArtifacts(journalFile, rollbackDir)
    }

    internal fun copyWithSync(source: File, target: File) {
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
                output.flush()
                output.fd.sync()
            }
        }
    }
}

/**
 * Pure file-level and SQLite-engine validation usable in both JVM unit tests and Android runtime
 * before opening any live Room/SQLite connection or touching target database files.
 */
object SqliteCandidateValidator {
    internal val SQLITE_HEADER_MAGIC: ByteArray = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val WAL_MAGIC_LE: ByteArray = byteArrayOf(0x37, 0x7f, 0x06, 0x82.toByte())
    private val WAL_MAGIC_BE: ByteArray = byteArrayOf(0x37, 0x7f, 0x06, 0x83.toByte())
    private val VALID_BTREE_PAGE1_TYPES = setOf(0x05, 0x0d)

    private fun readUInt16BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun isValidSqlitePageSize(pageSize: Int): Boolean {
        return pageSize in 512..65536 && (pageSize and (pageSize - 1)) == 0
    }

    /**
     * Validates SQLite 3 database header fields, page alignment, page-1 B-tree header, and
     * (when Android SQLite native engine is available) runs an isolated `PRAGMA integrity_check`.
     */
    fun validateSqliteFileHeader(file: File, label: String = file.name) {
        if (!file.isFile || file.length() < 512L) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': file is missing or smaller than minimum SQLite page (${file.length()} bytes)"
            )
        }
        val header = ByteArray(108)
        FileInputStream(file).use { input ->
            if (input.read(header) < 108 || !header.copyOfRange(0, 16).contentEquals(SQLITE_HEADER_MAGIC)) {
                throw IllegalArgumentException(
                    "Invalid SQLite database candidate '$label': unrecognized SQLite 3 header"
                )
            }
        }

        val rawPageSize = readUInt16BE(header, 16)
        val pageSize = if (rawPageSize == 1) 65536 else rawPageSize
        if (!isValidSqlitePageSize(pageSize)) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': invalid page size $rawPageSize"
            )
        }
        val writeVersion = header[18].toInt() and 0xFF
        val readVersion = header[19].toInt() and 0xFF
        if (writeVersion !in 1..2 || readVersion !in 1..2) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': unsupported format versions ($writeVersion/$readVersion)"
            )
        }
        val maxPayload = header[21].toInt() and 0xFF
        val minPayload = header[22].toInt() and 0xFF
        val leafPayload = header[23].toInt() and 0xFF
        if (maxPayload != 64 || minPayload != 32 || leafPayload != 32) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': corrupted payload fraction constants ($maxPayload/$minPayload/$leafPayload)"
            )
        }
        val fileLen = file.length()
        if (fileLen < pageSize.toLong() || fileLen % pageSize.toLong() != 0L) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': file size $fileLen is not aligned to page size $pageSize"
            )
        }
        val declaredPages = readUInt32BE(header, 28)
        val actualPages = fileLen / pageSize.toLong()
        if (declaredPages > actualPages) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': declared page count $declaredPages exceeds file pages $actualPages"
            )
        }
        val textEncoding = readUInt32BE(header, 56)
        if (textEncoding !in 1L..3L) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': invalid text encoding $textEncoding"
            )
        }
        val page1Type = header[100].toInt() and 0xFF
        if (page1Type !in VALID_BTREE_PAGE1_TYPES) {
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': invalid sqlite_master page-1 B-tree type 0x${page1Type.toString(16)}"
            )
        }
    }

    /**
     * Runs an isolated read-only SQLite `PRAGMA integrity_check` when running with Android's
     * SQLite engine (and skips only if running on pure JVM where Android SQLite JNI is absent).
     */
    fun validateSqliteIntegrityIfEngineAvailable(file: File, label: String = file.name) {
        validateSqliteFileHeader(file, label)
        val db = try {
            SQLiteDatabase.openDatabase(
                file.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
        } catch (err: Throwable) {
            // Pure unit-test JVM without Android native SQLite stub: header+page validation already ran.
            if (err is UnsatisfiedLinkError ||
                err is NoClassDefFoundError ||
                (err is RuntimeException && err.message?.contains("not mocked", ignoreCase = true) == true)
            ) {
                return
            }
            throw IllegalArgumentException(
                "Invalid SQLite database candidate '$label': SQLite engine rejected file (${err.message})",
                err
            )
        }
        if (db == null) return
        db.use { opened ->
            val integrity = opened.rawQuery("PRAGMA integrity_check", null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (integrity != null && !integrity.equals("ok", ignoreCase = true)) {
                throw IllegalArgumentException(
                    "Invalid SQLite database candidate '$label': integrity_check failed ($integrity)"
                )
            }
            opened.rawQuery("SELECT COUNT(*) FROM sqlite_master", null)?.use { cursor ->
                cursor.moveToFirst()
            }
        }
    }

    fun validateWalFileIfPresent(walFile: File, label: String = walFile.name) {
        if (!walFile.exists()) return
        if (!walFile.isFile) {
            throw IllegalArgumentException("Invalid SQLite WAL candidate '$label': not a regular file")
        }
        val len = walFile.length()
        if (len == 0L) return
        if (len < 32L) {
            throw IllegalArgumentException(
                "Invalid SQLite WAL candidate '$label': truncated WAL header ($len bytes)"
            )
        }
        val header = ByteArray(32)
        FileInputStream(walFile).use { input ->
            if (input.read(header) != 32) {
                throw IllegalArgumentException("Invalid SQLite WAL candidate '$label': truncated WAL header")
            }
        }
        val magic = header.copyOfRange(0, 4)
        if (!magic.contentEquals(WAL_MAGIC_LE) && !magic.contentEquals(WAL_MAGIC_BE)) {
            throw IllegalArgumentException(
                "Invalid SQLite WAL candidate '$label': unrecognized WAL magic"
            )
        }
        val formatVersion = readUInt32BE(header, 4)
        if (formatVersion != 3007000L) {
            throw IllegalArgumentException(
                "Invalid SQLite WAL candidate '$label': unsupported WAL format version $formatVersion"
            )
        }
        val pageSize = readUInt32BE(header, 8).toInt()
        if (!isValidSqlitePageSize(pageSize)) {
            throw IllegalArgumentException(
                "Invalid SQLite WAL candidate '$label': invalid WAL page size $pageSize"
            )
        }
        val frameSize = 24L + pageSize.toLong()
        if ((len - 32L) % frameSize != 0L) {
            throw IllegalArgumentException(
                "Invalid SQLite WAL candidate '$label': WAL file length $len is not aligned to frame size $frameSize"
            )
        }
    }

    /**
     * Validates all candidate database files under a staged `databases/` directory.
     * Every main database file must pass full SQLite 3 structural + engine integrity checks,
     * and every `-wal` sidecar must have a valid WAL header and frame alignment.
     */
    fun validateStagedDatabasesDirectory(databasesDir: File) {
        if (!databasesDir.exists()) return
        if (!databasesDir.isDirectory) {
            throw IllegalArgumentException("Staged databases path is not a directory")
        }
        val files = databasesDir.listFiles()?.filter { it.isFile }.orEmpty()
        for (file in files) {
            val name = file.name
            when {
                name.endsWith("-shm") || name.endsWith("-journal") -> Unit
                name.endsWith("-wal") -> validateWalFileIfPresent(file, name)
                else -> validateSqliteIntegrityIfEngineAvailable(file, name)
            }
        }
    }
}
