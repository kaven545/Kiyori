package com.kiyori.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ai.assistance.operit.data.db.AppDatabase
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

object RoomDatabaseBackupManager {

    private const val TAG = "RoomDbBackup"
    private const val DB_NAME = "app_database"
    private const val MAX_BACKUP_ARCHIVE_BYTES = 2L * 1024L * 1024L * 1024L
    private const val AUTO_BACKUP_FILE_PREFIX = "room_db_backup_"
    private const val MANUAL_BACKUP_FILE_PREFIX = "room_db_manual_backup_"

    data class BackupResult(
        val performed: Boolean,
        val backupFile: File? = null,
        val skippedReason: String? = null
    )

    suspend fun pruneExcessBackups(context: Context) {
        RoomDatabaseBackupRestoreLock.mutex.withLock {
            val preferences = RoomDatabaseBackupPreferences.getInstance(context)
            val maxBackupCount = preferences.getMaxBackupCount()
            enforceMaxBackupCount(context, keepLatest = maxBackupCount)
        }
    }

    suspend fun backupIfNeeded(context: Context, force: Boolean): BackupResult {
        return RoomDatabaseBackupRestoreLock.mutex.withLock {
            val preferences = RoomDatabaseBackupPreferences.getInstance(context)
            val enabled = preferences.isDailyBackupEnabled()
            val maxBackupCount = preferences.getMaxBackupCount()
            if (!enabled && !force) {
                return@withLock BackupResult(performed = false, skippedReason = "disabled")
            }

            if (force) {
                val backupFile = createManualBackup(context)
                preferences.markManualSuccess(System.currentTimeMillis())
                enforceMaxBackupCount(context, keepLatest = maxBackupCount, protectedFile = backupFile)
                if (!backupFile.isFile) {
                    throw IOException("Newly created manual backup file is missing after retention sweep: ${backupFile.absolutePath}")
                }
                return@withLock BackupResult(performed = true, backupFile = backupFile)
            }

            val today = LocalDate.now().format(DateTimeFormatter.ISO_DATE)
            val lastValue = preferences.lastBackupDayFlow.first()
            if (lastValue == today) {
                return@withLock BackupResult(performed = false, skippedReason = "already_backed_up_today")
            }

            val backupFile = createOrReplaceAutoBackup(context, today)
            preferences.markSuccess(today, System.currentTimeMillis())
            enforceMaxBackupCount(context, keepLatest = maxBackupCount, protectedFile = backupFile)
            if (!backupFile.isFile) {
                throw IOException("Newly created auto backup file is missing after retention sweep: ${backupFile.absolutePath}")
            }
            BackupResult(performed = true, backupFile = backupFile)
        }
    }

    private suspend fun createOrReplaceAutoBackup(context: Context, day: String): File {
        val operitDir = KiyoriBackupPaths.roomDbDir()
        val targetFile = File(operitDir, "${AUTO_BACKUP_FILE_PREFIX}${day}.zip")
        return createConsistentBackupZip(context, targetFile, allowOverwrite = true)
    }

    private suspend fun createManualBackup(context: Context): File {
        val operitDir = KiyoriBackupPaths.roomDbDir()
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss_SSS"))
        val suffix = UUID.randomUUID().toString().substring(0, 4)
        val targetFile = File(operitDir, "${MANUAL_BACKUP_FILE_PREFIX}${timestamp}_${suffix}.zip")
        return createConsistentBackupZip(context, targetFile, allowOverwrite = false)
    }

    /**
     * Generates a consistent, integrity-verified single-file SQLite snapshot of `app_database`
     * into [snapshotDbFile] so RawSnapshot export can reuse the exact same consistency barrier.
     */
    fun captureConsistentSnapshotToFile(context: Context, snapshotDbFile: File) {
        val dbFile = context.getDatabasePath(DB_NAME)
        if (!dbFile.exists()) {
            throw IllegalStateException("Database file not found: ${dbFile.absolutePath}")
        }
        snapshotDbFile.parentFile?.mkdirs()
        val sqliteDb: SupportSQLiteDatabase = AppDatabase.getDatabase(context).openHelper.writableDatabase
        captureConsistentSnapshot(sqliteDb, dbFile, snapshotDbFile)
        verifySqliteSnapshotIntegrity(snapshotDbFile)
    }

    /**
     * Generates a transactionally consistent, integrity-verified single-file SQLite snapshot
     * before publishing the backup archive atomically. Never deletes the last good backup
     * until the new archive is completely written and verified.
     */
    private fun createConsistentBackupZip(
        context: Context,
        targetFile: File,
        allowOverwrite: Boolean
    ): File {
        val dbFile = context.getDatabasePath(DB_NAME)
        if (!dbFile.exists()) {
            throw IllegalStateException("Database file not found: ${dbFile.absolutePath}")
        }

        val stagingDir = File(context.cacheDir, "room_db_backup_stage_${UUID.randomUUID()}").apply {
            check(mkdirs()) { "Unable to create database backup staging directory" }
        }
        val snapshotDbFile = File(stagingDir, DB_NAME)
        val tmpZipFile = File(targetFile.parentFile, "${targetFile.name}.${UUID.randomUUID()}.tmp")

        try {
            val sqliteDb: SupportSQLiteDatabase = AppDatabase.getDatabase(context).openHelper.writableDatabase
            captureConsistentSnapshot(sqliteDb, dbFile, snapshotDbFile)
            verifySqliteSnapshotIntegrity(snapshotDbFile)

            writeZip(tmpZipFile, mapOf(DB_NAME to snapshotDbFile))
            verifyBackupArchiveBeforePublish(tmpZipFile)
            publishFileAtomically(tmpZipFile, targetFile, allowOverwrite = allowOverwrite)
            return targetFile
        } finally {
            runCatching { tmpZipFile.delete() }
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private fun verifyBackupArchiveBeforePublish(zipFile: File) {
        if (!zipFile.isFile || zipFile.length() <= 0L) {
            throw IOException("Generated database backup archive is missing or empty")
        }
        if (zipFile.length() > MAX_BACKUP_ARCHIVE_BYTES) {
            throw IOException(
                "Generated database backup archive (${zipFile.length()} bytes) exceeds restore limit ($MAX_BACKUP_ARCHIVE_BYTES bytes)"
            )
        }
        ZipFile(zipFile).use { zf ->
            val entry = zf.getEntry(DB_NAME)
                ?: throw IOException("Generated database backup archive is missing $DB_NAME entry")
            if (entry.size <= 0L) {
                throw IOException("Generated database backup archive contains empty $DB_NAME entry")
            }
        }
    }

    private fun captureConsistentSnapshot(
        sqliteDb: SupportSQLiteDatabase,
        liveDbFile: File,
        snapshotDbFile: File
    ) {
        if (snapshotDbFile.exists()) {
            snapshotDbFile.delete()
        }
        val sqliteVersion = readSqliteVersion(sqliteDb)
        if (supportsVacuumInto(sqliteVersion)) {
            // VACUUM INTO creates a transactionally consistent, self-contained single-file SQLite
            // database snapshot without capturing mixed DB/WAL states from concurrent writers.
            val escapedPath = snapshotDbFile.absolutePath.replace("'", "''")
            sqliteDb.execSQL("VACUUM INTO '$escapedPath'")
            return
        }

        // Older Android SQLite (< 3.27.0): NEVER call PRAGMA wal_checkpoint(TRUNCATE) inside a write
        // transaction on the same connection (SQLite returns SQLITE_LOCKED). Instead, enter the
        // process-wide maintenance barrier to pause application writers, run TRUNCATE checkpoint
        // outside any transaction, verify busy == 0 and all pages checkpointed, copy the quiescent
        // database file, and re-verify that no WAL frames were appended during the copy window.
        DataMaintenanceCoordinator.withExclusiveMaintenance("room_db_legacy_snapshot") {
            captureLegacyQuiescentSnapshot(
                liveDbFile = liveDbFile,
                snapshotDbFile = snapshotDbFile,
                isInTransaction = { sqliteDb.inTransaction() },
                runWalTruncateCheckpoint = {
                    var busy = -1
                    var logPages = -1
                    var checkpointedPages = -1
                    sqliteDb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
                        if (cursor.moveToFirst()) {
                            busy = cursor.getInt(0)
                            logPages = cursor.getInt(1)
                            checkpointedPages = cursor.getInt(2)
                        }
                    }
                    Triple(busy, logPages, checkpointedPages)
                }
            )
        }
    }

    internal fun captureLegacyQuiescentSnapshot(
        liveDbFile: File,
        snapshotDbFile: File,
        isInTransaction: () -> Boolean,
        runWalTruncateCheckpoint: () -> Triple<Int, Int, Int>,
        maxAttempts: Int = 3
    ) {
        if (isInTransaction()) {
            throw IOException("Cannot run legacy WAL checkpoint while a SQLite transaction is active on this connection")
        }
        var lastResult = Triple(-1, -1, -1)
        var checkpointed = false
        for (attempt in 1..maxAttempts) {
            val result = runWalTruncateCheckpoint()
            lastResult = result
            val (busy, logPages, checkpointedPages) = result
            if (busy == 0 && logPages >= 0 && checkpointedPages >= 0 && logPages == checkpointedPages) {
                checkpointed = true
                break
            }
            if (attempt < maxAttempts) {
                Thread.sleep(50L * attempt)
            }
        }
        if (!checkpointed) {
            val (busy, logPages, checkpointedPages) = lastResult
            throw IOException(
                "Database WAL checkpoint incomplete (busy=$busy, log=$logPages, checkpointed=$checkpointedPages)"
            )
        }

        val liveWalFile = File(liveDbFile.absolutePath + "-wal")
        val preCopyWalLength = if (liveWalFile.isFile) liveWalFile.length() else 0L
        if (preCopyWalLength > 0L) {
            throw IOException("Live WAL file is non-empty ($preCopyWalLength bytes) after TRUNCATE checkpoint")
        }

        liveDbFile.inputStream().use { input ->
            FileOutputStream(snapshotDbFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
                output.flush()
                output.fd.sync()
            }
        }

        val postCopyWalLength = if (liveWalFile.isFile) liveWalFile.length() else 0L
        if (postCopyWalLength > 0L) {
            runCatching { snapshotDbFile.delete() }
            throw IOException(
                "Concurrent database write detected during legacy snapshot copy (WAL grew to $postCopyWalLength bytes)"
            )
        }
    }

    private fun readSqliteVersion(sqliteDb: SupportSQLiteDatabase): String {
        return try {
            sqliteDb.query("SELECT sqlite_version()").use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Unable to query sqlite_version()", e)
            ""
        }
    }

    internal fun supportsVacuumInto(versionString: String): Boolean {
        val parts = versionString.trim().split('.')
        if (parts.size < 2) return false
        val major = parts[0].toIntOrNull() ?: return false
        val minor = parts[1].toIntOrNull() ?: return false
        return major > 3 || (major == 3 && minor >= 27)
    }

    internal fun verifySqliteSnapshotIntegrity(snapshotDbFile: File) {
        if (!snapshotDbFile.isFile || snapshotDbFile.length() < 100L) {
            throw IOException("Snapshot database file is missing or truncated")
        }
        val header = ByteArray(16)
        FileInputStream(snapshotDbFile).use { input ->
            if (input.read(header) != 16 || !header.contentEquals(SQLITE_HEADER_MAGIC)) {
                throw IOException("Snapshot database header is not a valid SQLite 3 file")
            }
        }
        SQLiteDatabase.openDatabase(
            snapshotDbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        ).use { db ->
            val integrity = db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (!integrity.equals("ok", ignoreCase = true)) {
                throw IOException("Snapshot SQLite integrity_check failed: $integrity")
            }
            val userVersion = db.rawQuery("PRAGMA user_version", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            if (userVersion <= 0) {
                throw IOException("Snapshot database has invalid schema version: $userVersion")
            }
        }
    }

    private fun publishFileAtomically(tmpFile: File, targetFile: File, allowOverwrite: Boolean = true) {
        if (!allowOverwrite && targetFile.exists()) {
            throw IOException("Backup target already exists and cannot be overwritten: ${targetFile.absolutePath}")
        }
        val options = if (allowOverwrite) {
            arrayOf(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } else {
            arrayOf(StandardCopyOption.ATOMIC_MOVE)
        }
        try {
            Files.move(tmpFile.toPath(), targetFile.toPath(), *options)
        } catch (_: AtomicMoveNotSupportedException) {
            if (allowOverwrite) {
                Files.move(tmpFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.move(tmpFile.toPath(), targetFile.toPath())
            }
        }
    }

    private fun enforceMaxBackupCount(
        context: Context,
        keepLatest: Int,
        protectedFile: File? = null
    ) {
        val safeKeepLatest = keepLatest.coerceIn(1, 100)
        val protectedCanonical = protectedFile?.let { f ->
            runCatching { f.canonicalPath }.getOrElse { f.absolutePath }
        }

        val newDir = KiyoriBackupPaths.roomDbPath()
        val legacyLayoutDir = KiyoriBackupPaths.kiyoriRootPath()
        val dirs = listOf(newDir, legacyLayoutDir).filter { it.isDirectory }

        val candidates = dirs
            .flatMap { dir ->
                dir.listFiles { f ->
                    f.isFile && isRoomDatabaseBackupFileName(f.name)
                }?.toList() ?: emptyList()
            }
            .distinctBy { file -> runCatching { file.canonicalPath }.getOrElse { file.absolutePath } }

        if (candidates.isEmpty()) return

        // DB-05 / DB-06: 不再按跨目录同名直接删除不同内容备份，也不允许裁剪刚生成的新备份。
        val sorted = candidates.sortedWith(
            compareByDescending<File> { file ->
                val canon = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                if (protectedCanonical != null && canon == protectedCanonical) 1 else 0
            }
                .thenByDescending { it.lastModified() }
                .thenByDescending { it.name }
                .thenByDescending { it.absolutePath }
        )
        sorted.drop(safeKeepLatest).forEach { candidate ->
            val canon = runCatching { candidate.canonicalPath }.getOrElse { candidate.absolutePath }
            if (protectedCanonical != null && canon == protectedCanonical) {
                return@forEach
            }
            if (!candidate.delete()) {
                AppLogger.w(TAG, "Failed to prune expired room DB backup: ${candidate.absolutePath}")
            }
        }
    }

    private fun isRoomDatabaseBackupFileName(name: String): Boolean {
        return (name.startsWith(AUTO_BACKUP_FILE_PREFIX) || name.startsWith(MANUAL_BACKUP_FILE_PREFIX)) &&
            name.endsWith(".zip")
    }

    private fun writeZip(outputFile: File, entries: Map<String, File>) {
        if (entries.isEmpty()) {
            throw IOException("Cannot create database backup zip without entries")
        }
        val buffer = ByteArray(64 * 1024)
        FileOutputStream(outputFile).use { fos ->
            // NonClosingOutputStream lets ZipOutputStream.use() emit the central directory,
            // flush BufferedOutputStream, and release the native Deflater WITHOUT closing fos,
            // so fos.fd.sync() executes while the file descriptor is still open.
            ZipOutputStream(BufferedOutputStream(NonClosingOutputStream(fos))).use { zos ->
                entries.forEach { (entryName, file) ->
                    if (!file.exists() || !file.isFile) {
                        throw IOException("Required backup entry file is missing: $entryName (${file.absolutePath})")
                    }

                    zos.putNextEntry(ZipEntry(entryName))
                    BufferedInputStream(FileInputStream(file)).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()
                }
                zos.finish()
                zos.flush()
            }
            fos.flush()
            fos.fd.sync()
        }
    }

    internal val SQLITE_HEADER_MAGIC: ByteArray = SqliteCandidateValidator.SQLITE_HEADER_MAGIC
}
