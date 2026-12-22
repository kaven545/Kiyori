package com.kiyori.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.platform.storage.ArchiveExtractionBudget
import com.kiyori.platform.storage.CountingInputStream
import com.kiyori.platform.storage.KiyoriBackupPaths
import com.kiyori.platform.storage.NonClosingOutputStream
import com.kiyori.platform.util.AppLogger
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun atomicallyReplaceDatabaseFile(from: File, to: File) {
    try {
        Files.move(
            from.toPath(),
            to.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } catch (error: AtomicMoveNotSupportedException) {
        throw IOException("Atomic database replacement is unavailable: ${from.name}", error)
    }
}

/**
 * Pure transactional replacement coordinator for SQLite DB + WAL + SHM files.
 *
 * Guarantees:
 * - Persists a durable recovery journal before swapping live files so crash recovery can restore
 *   the previous generation on next startup.
 * - Moves live files into a rollback directory first; if any placement fails, attempts to restore
 *   the entire previous generation.
 * - NEVER deletes [rollbackDir] or the recovery journal if rollback itself fails or is incomplete;
 *   only deletes them after either full commit OR 100% verified rollback.
 */
internal object RoomDatabaseFileSwapTransaction {
    fun commitWithRollback(
        dir: File,
        stagedDb: File,
        stagedWal: File?,
        targetDb: File,
        targetWal: File,
        targetShm: File,
        replaceFile: (File, File) -> Unit = ::atomicallyReplaceDatabaseFile
    ) {
        val txId = UUID.randomUUID().toString()
        val rollbackDir = File(dir, ".restore_rollback_$txId")
        check(rollbackDir.mkdirs()) { "Unable to create database rollback directory" }
        val journalFile = File(dir, RestoreTransactionRecovery.ROOM_JOURNAL_FILE_NAME)
        val backupDb = File(rollbackDir, targetDb.name)
        val backupWal = File(rollbackDir, targetWal.name)
        val backupShm = File(rollbackDir, targetShm.name)

        val now = System.currentTimeMillis()
        val plannedEntries = listOf(
            targetDb to backupDb,
            targetWal to backupWal,
            targetShm to backupShm
        ).map { (target, backup) ->
            if (target.isFile) {
                RestoreJournalEntry(
                    targetPath = target.absolutePath,
                    backupPath = backup.absolutePath,
                    existedBefore = true,
                    originalSha256 = RestoreTransactionRecovery.sha256Hex(target),
                    originalSizeBytes = target.length(),
                    backupVerified = false
                )
            } else {
                RestoreJournalEntry(
                    targetPath = target.absolutePath,
                    backupPath = null,
                    existedBefore = false
                )
            }
        }
        val journalEntries = plannedEntries.toMutableList()

        var movedOldDb = false
        var movedOldWal = false
        var movedOldShm = false
        var placedNewDb = false
        var placedNewWal = false

        fun persistJournal(phase: String, lastError: String? = null) {
            RestoreTransactionRecovery.writeJournalDurably(
                journalFile,
                RestoreTransactionJournal(
                    txId = txId,
                    kind = RestoreTransactionJournal.KIND_ROOM_DB,
                    phase = phase,
                    rollbackDirPath = rollbackDir.absolutePath,
                    createdAtMs = now,
                    updatedAtMs = System.currentTimeMillis(),
                    entries = journalEntries.toList(),
                    lastError = lastError
                )
            )
        }

        // Write-ahead invariant (R3-02): persist the durable journal BEFORE moving or modifying
        // ANY live database file so abrupt termination after the first move is still recoverable.
        persistJournal(RestoreTransactionJournal.PHASE_PREPARING)
        DataMaintenanceCoordinator.markReplacing()

        try {
            if (plannedEntries[0].existedBefore && targetDb.exists()) {
                replaceFile(targetDb, backupDb)
                movedOldDb = true
                journalEntries[0] = journalEntries[0].copy(backupVerified = true)
            }
            if (plannedEntries[1].existedBefore && targetWal.exists()) {
                replaceFile(targetWal, backupWal)
                movedOldWal = true
                journalEntries[1] = journalEntries[1].copy(backupVerified = true)
            }
            if (plannedEntries[2].existedBefore && targetShm.exists()) {
                replaceFile(targetShm, backupShm)
                movedOldShm = true
                journalEntries[2] = journalEntries[2].copy(backupVerified = true)
            }

            // Record that previous-generation backups are in place before placing new files.
            persistJournal(RestoreTransactionJournal.PHASE_SWAPPING)

            replaceFile(stagedDb, targetDb)
            placedNewDb = true

            if (stagedWal != null && stagedWal.isFile) {
                replaceFile(stagedWal, targetWal)
                placedNewWal = true
            }
            // SQLite 会在下次打开时按新 DB/WAL 重建 -shm 共享内存索引，不迁移旧 -shm。
            if (targetShm.exists() && !targetShm.delete()) {
                throw IOException("Failed to remove stale -shm sidecar after database replacement: ${targetShm.absolutePath}")
            }
        } catch (failure: Exception) {
            var rollbackComplete = true

            if (placedNewWal && targetWal.exists()) {
                if (!targetWal.delete()) {
                    rollbackComplete = false
                    failure.addSuppressed(IOException("Failed to remove partial new WAL during rollback"))
                }
            }
            if (placedNewDb && targetDb.exists()) {
                if (!targetDb.delete()) {
                    rollbackComplete = false
                    failure.addSuppressed(IOException("Failed to remove partial new DB during rollback"))
                }
            }
            if (movedOldDb && backupDb.exists()) {
                runCatching { replaceFile(backupDb, targetDb) }.onFailure { err ->
                    rollbackComplete = false
                    failure.addSuppressed(err)
                }
            }
            if (movedOldWal && backupWal.exists()) {
                runCatching { replaceFile(backupWal, targetWal) }.onFailure { err ->
                    rollbackComplete = false
                    failure.addSuppressed(err)
                }
            }
            if (movedOldShm && backupShm.exists()) {
                runCatching { replaceFile(backupShm, targetShm) }.onFailure { err ->
                    rollbackComplete = false
                    failure.addSuppressed(err)
                }
            }

            // Verify every pre-existing live file was restored with matching digest.
            if (rollbackComplete) {
                for (entry in journalEntries) {
                    val target = File(entry.targetPath)
                    if (entry.existedBefore) {
                        val hashOk = target.isFile && (
                            entry.originalSha256 == null ||
                                RestoreTransactionRecovery.sha256Hex(target) == entry.originalSha256
                        )
                        if (!hashOk) {
                            rollbackComplete = false
                            failure.addSuppressed(
                                IOException("Rollback verification failed for ${target.absolutePath}")
                            )
                        }
                    } else if (target.isFile) {
                        rollbackComplete = false
                        failure.addSuppressed(
                            IOException("Rollback left unexpected file ${target.absolutePath}")
                        )
                    }
                }
            }

            if (rollbackComplete) {
                // DB-03: 先确认 PHASE_COMMITTED 落盘成功，再清理回滚目录；否则保留回滚目录并进入 RECOVERY_REQUIRED。
                try {
                    persistJournal(RestoreTransactionJournal.PHASE_COMMITTED)
                } catch (journalErr: Exception) {
                    failure.addSuppressed(journalErr)
                    throw RestoreRollbackIncompleteException(
                        rollbackDir = rollbackDir,
                        journalFile = journalFile,
                        message = "Database rollback verified, but persisting PHASE_COMMITTED journal failed; rollback artifacts preserved at ${rollbackDir.absolutePath}",
                        cause = failure
                    )
                }
                RestoreTransactionRecovery.cleanupCommittedArtifacts(journalFile, rollbackDir)
                throw failure
            } else {
                // Critical data-safety invariant (R2-02 / R3-01): NEVER delete rollbackDir or journal
                // when rollback was incomplete. Preserve previous generation and lock coordinator.
                runCatching {
                    persistJournal(
                        phase = RestoreTransactionJournal.PHASE_NEEDS_RECOVERY,
                        lastError = failure.message ?: failure.javaClass.simpleName
                    )
                }.onFailure { journalErr ->
                    failure.addSuppressed(journalErr)
                }
                throw RestoreRollbackIncompleteException(
                    rollbackDir = rollbackDir,
                    journalFile = journalFile,
                    message = "Database restore failed and rollback was incomplete; previous generation preserved at ${rollbackDir.absolutePath}",
                    cause = failure
                )
            }
        }

        // DB-01: 线上库文件已切换，若最终写入 PHASE_COMMITTED 失败，绝不能按普通异常退出维护锁并放回 NORMAL；
        // 必须转为 RestoreRollbackIncompleteException 让 DataMaintenanceCoordinator 锁死在 RECOVERY_REQUIRED。
        try {
            persistJournal(RestoreTransactionJournal.PHASE_COMMITTED)
        } catch (journalErr: Exception) {
            throw RestoreRollbackIncompleteException(
                rollbackDir = rollbackDir,
                journalFile = journalFile,
                message = "Database files were replaced, but confirming PHASE_COMMITTED journal failed; rollback artifacts preserved at ${rollbackDir.absolutePath}",
                cause = journalErr
            )
        }
        RestoreTransactionRecovery.cleanupCommittedArtifacts(journalFile, rollbackDir)
    }
}

object RoomDatabaseRestoreManager {

    private const val TAG = "RoomDbRestore"
    private const val DB_NAME = "app_database"
    private const val MAX_SUPPORTED_SCHEMA_VERSION = AppDatabase.CURRENT_SCHEMA_VERSION
    private const val MAX_BACKUP_ARCHIVE_BYTES = 2L * 1024L * 1024L * 1024L

    private const val AUTO_BACKUP_FILE_PREFIX = "room_db_backup_"
    private const val MANUAL_BACKUP_FILE_PREFIX = "room_db_manual_backup_"

    fun listRecentAutoBackups(context: Context, limit: Int = 3): List<File> {
        val newDir = KiyoriBackupPaths.roomDbPath()
        val legacyLayoutDir = KiyoriBackupPaths.kiyoriRootPath()

        val backups = sequenceOf(newDir, legacyLayoutDir)
            .filter { it.isDirectory }
            .flatMap { dir ->
                (dir.listFiles { f ->
                    f.isFile && f.name.startsWith(AUTO_BACKUP_FILE_PREFIX) && f.name.endsWith(".zip")
                }?.asSequence() ?: emptySequence())
            }
            .distinctBy { file -> runCatching { file.canonicalPath }.getOrElse { file.absolutePath } }
            .toList()

        return backups
            .sortedWith(compareByDescending<File> { it.name }.thenByDescending { it.lastModified() })
            .take(limit)
    }

    fun listRecentBackups(context: Context, limit: Int = 3): List<File> {
        val newDir = KiyoriBackupPaths.roomDbPath()
        val legacyLayoutDir = KiyoriBackupPaths.kiyoriRootPath()

        val backups = sequenceOf(newDir, legacyLayoutDir)
            .filter { it.isDirectory }
            .flatMap { dir ->
                (dir.listFiles { f ->
                    f.isFile && isRoomDatabaseBackupFile(f.name)
                }?.asSequence() ?: emptySequence())
            }
            .distinctBy { file -> runCatching { file.canonicalPath }.getOrElse { file.absolutePath } }
            .toList()

        return backups
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .take(limit)
    }

    fun isRoomDatabaseBackupFile(name: String): Boolean {
        return (name.startsWith(AUTO_BACKUP_FILE_PREFIX) || name.startsWith(MANUAL_BACKUP_FILE_PREFIX)) &&
            name.endsWith(".zip")
    }

    suspend fun restoreFromBackupUri(context: Context, uri: Uri) {
        withContext(Dispatchers.IO) {
            RoomDatabaseBackupRestoreLock.mutex.withLock {
                val cacheFile = File.createTempFile("room_db_restore_", ".zip", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(cacheFile).use { output ->
                            ArchiveExtractionBudget.copyStreamWithLimit(
                                input = input,
                                output = output,
                                maxBytes = MAX_BACKUP_ARCHIVE_BYTES
                            )
                            output.flush()
                            output.fd.sync()
                        }
                    } ?: throw IllegalStateException("Failed to open uri")

                    restoreFromBackupFileInternal(context, cacheFile)
                } finally {
                    cacheFile.delete()
                }
            }
        }
    }

    suspend fun restoreFromBackupFile(context: Context, zipFile: File) {
        withContext(Dispatchers.IO) {
            RoomDatabaseBackupRestoreLock.mutex.withLock {
                restoreFromBackupFileInternal(context, zipFile)
            }
        }
    }

    private fun restoreFromBackupFileInternal(context: Context, zipFile: File) {
        if (!zipFile.exists() || !zipFile.isFile) {
            throw IllegalArgumentException("Backup file not found: ${zipFile.absolutePath}")
        }

        val targetDb = context.getDatabasePath(DB_NAME)
        val targetWal = File(targetDb.absolutePath + "-wal")
        val targetShm = File(targetDb.absolutePath + "-shm")
        val dir = targetDb.parentFile ?: throw IllegalStateException("Database dir not found")
        if (!dir.exists()) {
            dir.mkdirs()
        }

        // 先在同文件系统的隔离目录中解压并做完整 SQLite + Room 应用级兼容/迁移校验，
        // 校验全部通过之前绝不关闭或改动线上数据库文件。
        val stagingDir = File(dir, ".restore_stage_${UUID.randomUUID()}")
        check(stagingDir.mkdirs()) { "Unable to create database restore staging directory" }
        val stagedDb = File(stagingDir, DB_NAME)
        val stagedWal = File(stagingDir, "${DB_NAME}-wal")

        var extractedDb = false
        var extractedWal = false

        try {
            val budget = ArchiveExtractionBudget(
                maxEntries = 32,
                maxSingleFileBytes = MAX_BACKUP_ARCHIVE_BYTES,
                maxTotalBytes = MAX_BACKUP_ARCHIVE_BYTES,
                maxCompressedInputBytes = MAX_BACKUP_ARCHIVE_BYTES
            )
            budget.validateCompressedInputSize(zipFile.length())
            val seenEntries = HashSet<String>()
            val countingStream = CountingInputStream(BufferedInputStream(FileInputStream(zipFile)))
            ZipInputStream(countingStream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    val compressedStart = countingStream.bytesRead
                    budget.onEntry(name, entry.size)
                    if (!seenEntries.add(name)) {
                        throw IllegalArgumentException("Duplicate backup entry: $name")
                    }

                    when (name) {
                        DB_NAME -> {
                            writeStreamToFile(zis, stagedDb, name, entry.compressedSize, budget, countingStream, compressedStart)
                            budget.onEntryFinished(
                                entryName = name,
                                entryBytesWritten = stagedDb.length(),
                                finalCompressedSize = entry.compressedSize,
                                observedCompressedBytes = (countingStream.bytesRead - compressedStart).coerceAtLeast(1L)
                            )
                            extractedDb = true
                        }
                        "${DB_NAME}-wal" -> {
                            writeStreamToFile(zis, stagedWal, name, entry.compressedSize, budget, countingStream, compressedStart)
                            budget.onEntryFinished(
                                entryName = name,
                                entryBytesWritten = stagedWal.length(),
                                finalCompressedSize = entry.compressedSize,
                                observedCompressedBytes = (countingStream.bytesRead - compressedStart).coerceAtLeast(1L)
                            )
                            extractedWal = true
                        }
                        else -> {
                            // 未知/忽略条目也按预算有界排空，防止 closeEntry() 触发无界解压 CPU 消耗。
                            ArchiveExtractionBudget.drainSkippedEntry(
                                zis = zis,
                                entryName = name,
                                declaredCompressedSize = entry.compressedSize,
                                budget = budget,
                                compressedCounter = countingStream,
                                compressedStartOffset = compressedStart
                            )
                        }
                    }

                    zis.closeEntry()
                }
            }

            if (!extractedDb) {
                throw IllegalArgumentException("Invalid backup zip: missing $DB_NAME")
            }

            validateStagedSqliteDatabase(
                context = context,
                stagedDb = stagedDb,
                stagedWal = if (extractedWal && stagedWal.isFile) stagedWal else null
            )

            // 进入维护窗口，排空已接入维护屏障的写操作并锁定至重启，避免重启前脏写覆盖恢复结果。
            DataMaintenanceCoordinator.withExclusiveMaintenance(
                reason = "room_db_restore",
                keepLockedAfterSuccess = true
            ) {
                // DB-02: 关闭线上数据库失败时禁止继续文件替换，避免活跃连接写入导致混合代际损坏。
                try {
                    AppDatabase.closeDatabase()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "closeDatabase failed; aborting restore before file swap", e)
                    throw IOException("Failed to close live AppDatabase before restore: ${e.message ?: e.javaClass.simpleName}", e)
                }

                RoomDatabaseFileSwapTransaction.commitWithRollback(
                    dir = dir,
                    stagedDb = stagedDb,
                    stagedWal = if (extractedWal && stagedWal.isFile) stagedWal else null,
                    targetDb = targetDb,
                    targetWal = targetWal,
                    targetShm = targetShm
                )
                // 恢复数据库后立即轮换本机引擎映射代际，防止旧快照误连此前的活动 thread 或工作区授权。
                runCatching {
                    com.kiyori.platform.engines.LocalEngineLinkStore(context.applicationContext)
                        .rotateRestoreGeneration()
                }
            }
        } finally {
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    internal fun validateStagedSqliteDatabase(
        context: Context?,
        stagedDb: File,
        stagedWal: File? = null
    ) {
        SqliteCandidateValidator.validateSqliteFileHeader(stagedDb, DB_NAME)
        if (stagedWal != null) {
            SqliteCandidateValidator.validateWalFileIfPresent(stagedWal, "${DB_NAME}-wal")
        }

        // 第一层：只读 SQLite 物理完整性、schema 版本、Room master 表及核心业务表校验。
        SQLiteDatabase.openDatabase(
            stagedDb.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        ).use { db ->
            val integrity = db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (!integrity.equals("ok", ignoreCase = true)) {
                throw IllegalArgumentException("Backup database failed integrity_check: $integrity")
            }
            val version = db.rawQuery("PRAGMA user_version", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            if (version <= 0 || version > MAX_SUPPORTED_SCHEMA_VERSION) {
                throw IllegalArgumentException(
                    "Backup database schema version $version is incompatible with current runtime (1..$MAX_SUPPORTED_SCHEMA_VERSION)"
                )
            }
            val tables = HashSet<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
                while (cursor.moveToNext()) {
                    tables.add(cursor.getString(0))
                }
            }
            if ("room_master_table" !in tables) {
                throw IllegalArgumentException("Backup database is missing Room metadata table (room_master_table)")
            }
            if ("chats" !in tables || "messages" !in tables) {
                throw IllegalArgumentException("Backup database is missing required application tables (chats/messages)")
            }
            val identityHash = db.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42 LIMIT 1", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (identityHash.isNullOrBlank()) {
                throw IllegalArgumentException("Backup database has missing or blank Room identity_hash")
            }
            if (version >= 33) {
                // 同版本 identity_match 不会触发 Room 重建表结构，必须显式触碰新增列/表与谱系外键。
                if ("subagent_sessions" !in tables) {
                    throw IllegalArgumentException("Backup database is missing subagent_sessions")
                }
                db.rawQuery(
                    "SELECT subagentModeEnabled, isSubagent FROM chats LIMIT 0",
                    null,
                ).use { }
                db.rawQuery(
                    "SELECT childChatId, parentChatId, rootChatId, depth, mode, spawnType, taskLabel, status, readOnlyTools, settledDurationMs, activeTurnStartedAt, createdAt, updatedAt FROM subagent_sessions LIMIT 0",
                    null,
                ).use { }
                db.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
                    if (cursor.moveToFirst()) {
                        throw IllegalArgumentException("Backup database failed foreign_key_check")
                    }
                }
            }
            if (version >= 34) {
                if ("conversation_turn_steps" !in tables) {
                    throw IllegalArgumentException("Backup database is missing conversation_turn_steps")
                }
                db.rawQuery(
                    "SELECT permissionProfile, approvalMode, allowedToolsJson, deniedToolsJson FROM subagent_sessions LIMIT 0",
                    null,
                ).use { }
                db.rawQuery(
                    "SELECT stepId, chatId, turnIndex, stepIndex, triggerMessageTimestamp, stepType, startedAt, completedAt, contextTokens, outputTokens, modelDurationMs, toolDurationMs, totalDurationMs FROM conversation_turn_steps LIMIT 0",
                    null,
                ).use { }
            }
        }

        // 第二层：在独立临时副本上用真实 Room + ALL_MIGRATIONS 打开并验证迁移链与编译期 schema 身份匹配，
        // 避免不兼容的旧版本或伪造 schema 直到替换正式库后才在下次启动崩溃。
        if (context != null) {
            val probeDir = File(stagedDb.parentFile, ".room_verify_${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val probeDb = File(probeDir, DB_NAME)
                stagedDb.copyTo(probeDb, overwrite = true)
                if (stagedWal != null && stagedWal.isFile) {
                    stagedWal.copyTo(File(probeDir, "${DB_NAME}-wal"), overwrite = true)
                }
                AppDatabase.validateStagedRoomMigrationCopy(context, probeDb)
            } finally {
                runCatching { probeDir.deleteRecursively() }
            }
        }
    }

    private fun writeStreamToFile(
        input: ZipInputStream,
        target: File,
        entryName: String,
        compressedSize: Long,
        budget: ArchiveExtractionBudget,
        compressedCounter: CountingInputStream? = null,
        compressedStartOffset: Long = 0L
    ) {
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        FileOutputStream(target).use { fos ->
            // NonClosingOutputStream flushes BufferedOutputStream on close WITHOUT closing fos,
            // so fos.fd.sync() runs against a live file descriptor before outer fos.use closes it.
            BufferedOutputStream(NonClosingOutputStream(fos)).use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    written += read.toLong()
                    val observedCompressed = compressedCounter?.let {
                        (it.bytesRead - compressedStartOffset).coerceAtLeast(1L)
                    } ?: -1L
                    budget.onBytesWritten(
                        entryName = entryName,
                        entryBytesSoFar = written,
                        deltaBytes = read,
                        compressedSize = compressedSize,
                        observedCompressedDeltaBytes = observedCompressed
                    )
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
            fos.flush()
            fos.fd.sync()
        }
    }
}
