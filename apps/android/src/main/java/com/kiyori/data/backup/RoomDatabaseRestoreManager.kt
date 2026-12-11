package com.kiyori.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.platform.storage.ArchiveExtractionBudget
import com.kiyori.platform.storage.KiyoriBackupPaths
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
 * Moves live files into a rollback directory first; if any placement fails, restores
 * the entire previous generation so mixed-generation databases cannot survive.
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
        val rollbackDir = File(dir, ".restore_rollback_${UUID.randomUUID()}")
        check(rollbackDir.mkdirs()) { "Unable to create database rollback directory" }
        val backupDb = File(rollbackDir, targetDb.name)
        val backupWal = File(rollbackDir, targetWal.name)
        val backupShm = File(rollbackDir, targetShm.name)

        var movedOldDb = false
        var movedOldWal = false
        var movedOldShm = false
        var placedNewDb = false
        var placedNewWal = false

        try {
            if (targetDb.exists()) {
                replaceFile(targetDb, backupDb)
                movedOldDb = true
            }
            if (targetWal.exists()) {
                replaceFile(targetWal, backupWal)
                movedOldWal = true
            }
            if (targetShm.exists()) {
                replaceFile(targetShm, backupShm)
                movedOldShm = true
            }

            replaceFile(stagedDb, targetDb)
            placedNewDb = true

            if (stagedWal != null && stagedWal.isFile) {
                replaceFile(stagedWal, targetWal)
                placedNewWal = true
            }
            // SQLite 会在下次打开时按新 DB/WAL 重建 -shm 共享内存索引，不迁移旧 -shm。
            if (targetShm.exists()) {
                targetShm.delete()
            }
        } catch (failure: Exception) {
            if (placedNewWal) runCatching { targetWal.delete() }
            if (placedNewDb) runCatching { targetDb.delete() }
            if (movedOldDb && backupDb.exists()) {
                runCatching { replaceFile(backupDb, targetDb) }.onFailure { failure.addSuppressed(it) }
            }
            if (movedOldWal && backupWal.exists()) {
                runCatching { replaceFile(backupWal, targetWal) }.onFailure { failure.addSuppressed(it) }
            }
            if (movedOldShm && backupShm.exists()) {
                runCatching { replaceFile(backupShm, targetShm) }.onFailure { failure.addSuppressed(it) }
            }
            runCatching { rollbackDir.deleteRecursively() }
            throw failure
        }

        runCatching { rollbackDir.deleteRecursively() }
    }
}

object RoomDatabaseRestoreManager {

    private const val TAG = "RoomDbRestore"
    private const val DB_NAME = "app_database"
    private const val MAX_SUPPORTED_SCHEMA_VERSION = 26

    private const val AUTO_BACKUP_FILE_PREFIX = "room_db_backup_"
    private const val MANUAL_BACKUP_FILE_PREFIX = "room_db_manual_backup_"

    fun listRecentAutoBackups(context: Context, limit: Int = 3): List<File> {
        val newDir = KiyoriBackupPaths.roomDbPath()
        val legacyLayoutDir = KiyoriBackupPaths.kiyoriRootDir()

        val backups = sequenceOf(newDir, legacyLayoutDir)
            .flatMap { dir ->
                (dir.listFiles { f ->
                    f.isFile && f.name.startsWith(AUTO_BACKUP_FILE_PREFIX) && f.name.endsWith(".zip")
                }?.asSequence() ?: emptySequence())
            }
            .distinctBy { it.name }
            .toList()

        return backups.sortedByDescending { it.name }.take(limit)
    }

    fun listRecentBackups(context: Context, limit: Int = 3): List<File> {
        val newDir = KiyoriBackupPaths.roomDbPath()
        val legacyLayoutDir = KiyoriBackupPaths.kiyoriRootDir()

        val backups = sequenceOf(newDir, legacyLayoutDir)
            .flatMap { dir ->
                (dir.listFiles { f ->
                    f.isFile && isRoomDatabaseBackupFile(f.name)
                }?.asSequence() ?: emptySequence())
            }
            .distinctBy { it.name }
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
                            input.copyTo(output)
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

        // 先在同文件系统的隔离目录中解压并做完整 SQLite 头部/完整性/版本校验，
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
                maxSingleFileBytes = 2L * 1024L * 1024L * 1024L,
                maxTotalBytes = 2L * 1024L * 1024L * 1024L
            )
            val seenEntries = HashSet<String>()
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    budget.onEntry(name, entry.size)
                    if (!seenEntries.add(name)) {
                        throw IllegalArgumentException("Duplicate backup entry: $name")
                    }

                    when (name) {
                        DB_NAME -> {
                            writeStreamToFile(zis, stagedDb, name, entry.compressedSize, budget)
                            extractedDb = true
                        }
                        "${DB_NAME}-wal" -> {
                            writeStreamToFile(zis, stagedWal, name, entry.compressedSize, budget)
                            extractedWal = true
                        }
                        // 不直接信任备份中的 -shm 共享内存文件；SQLite 打开新 DB/WAL 时会自行重建。
                    }

                    zis.closeEntry()
                }
            }

            if (!extractedDb) {
                throw IllegalArgumentException("Invalid backup zip: missing $DB_NAME")
            }

            validateStagedSqliteDatabase(stagedDb)

            try {
                AppDatabase.closeDatabase()
            } catch (e: Exception) {
                AppLogger.w(TAG, "closeDatabase failed", e)
            }

            RoomDatabaseFileSwapTransaction.commitWithRollback(
                dir = dir,
                stagedDb = stagedDb,
                stagedWal = if (extractedWal && stagedWal.isFile) stagedWal else null,
                targetDb = targetDb,
                targetWal = targetWal,
                targetShm = targetShm
            )
        } finally {
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private fun validateStagedSqliteDatabase(stagedDb: File) {
        if (!stagedDb.isFile || stagedDb.length() < 100L) {
            throw IllegalArgumentException("Invalid backup database: file is missing or truncated")
        }
        val header = ByteArray(16)
        FileInputStream(stagedDb).use { input ->
            if (input.read(header) != 16 || !header.contentEquals(RoomDatabaseBackupManager.SQLITE_HEADER_MAGIC)) {
                throw IllegalArgumentException("Invalid backup database: unrecognized SQLite header")
            }
        }
        // 在隔离暂存目录以只读方式打开（如果含同代际 -wal 会由 SQLite 校验），防止损坏或高版本库污染线上数据。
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
        }
    }

    private fun writeStreamToFile(
        input: ZipInputStream,
        target: File,
        entryName: String,
        compressedSize: Long,
        budget: ArchiveExtractionBudget
    ) {
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        FileOutputStream(target).use { fos ->
            BufferedOutputStream(fos).use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    written += read.toLong()
                    budget.onBytesWritten(entryName, written, read, compressedSize)
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
            fos.fd.sync()
        }
    }
}
