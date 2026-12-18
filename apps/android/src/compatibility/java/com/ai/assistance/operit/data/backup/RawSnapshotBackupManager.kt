package com.ai.assistance.operit.data.backup

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.kiyori.data.backup.DataMaintenanceCoordinator
import com.kiyori.data.backup.RestoreJournalEntry
import com.kiyori.data.backup.RestoreRollbackIncompleteException
import com.kiyori.data.backup.RestoreTransactionJournal
import com.kiyori.data.backup.RestoreTransactionRecovery
import com.kiyori.data.backup.RoomDatabaseBackupManager
import com.kiyori.data.backup.RoomDatabaseRestoreManager
import com.kiyori.data.backup.SqliteCandidateValidator
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.platform.storage.ArchiveExtractionBudget
import com.kiyori.platform.storage.CountingInputStream
import com.kiyori.platform.storage.KiyoriBackupPaths
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.storage.NonClosingOutputStream
import com.kiyori.platform.util.AppLogger
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val KIYORI_SNAPSHOT_PACKAGE_NAME = "com.kiyori"
private const val OPERIT_SNAPSHOT_PACKAGE_NAME_PREFIX = "com.ai.assistance.operit"

internal fun isSupportedSnapshotPackageName(packageName: String): Boolean =
    packageName == KIYORI_SNAPSHOT_PACKAGE_NAME ||
        packageName == "com.kiyori.clone" ||
        packageName == "com.kiyori.android" ||
        packageName == "com.kiyori.android.clone" ||
        packageName == OPERIT_SNAPSHOT_PACKAGE_NAME_PREFIX ||
        packageName.startsWith("$OPERIT_SNAPSHOT_PACKAGE_NAME_PREFIX.")

/** 同时用于导出和旧快照恢复，凭据不能随快照迁移到另一安装。 */
internal fun isGitHubCredentialSnapshotEntry(path: String): Boolean =
    path.startsWith("payload/files/datastore/github_auth_preferences.preferences_pb") ||
        path.startsWith("payload/datastore/github_auth_preferences.preferences_pb")

/** 模型配置文件（含 API Key）默认不纳入整机文件快照，仅在用户显式勾选后包含（SNAP-01）。 */
internal fun isModelCredentialSnapshotEntry(path: String): Boolean =
    path.startsWith("payload/files/datastore/model_configs.preferences_pb") ||
        path.startsWith("payload/datastore/model_configs.preferences_pb")

object RawSnapshotBackupManager {

    private const val TAG = "RawSnapshotBackup"
    private const val FORMAT_VERSION = 1
    private const val MAX_SNAPSHOT_ARCHIVE_BYTES = 4L * 1024L * 1024L * 1024L // 4 GiB
    private const val MAX_SNAPSHOT_ENTRIES = 100_000
    private const val MAX_SNAPSHOT_SINGLE_FILE_BYTES = 2L * 1024L * 1024L * 1024L // 2 GiB
    private const val MAX_SNAPSHOT_TOTAL_UNCOMPRESSED_BYTES = 8L * 1024L * 1024L * 1024L // 8 GiB

    private const val ZIP_PREFIX = "operit_raw_snapshot_"

    private const val ENTRY_MANIFEST = "manifest.json"
    private const val ENTRY_PAYLOAD_PREFIX = "payload/"

    private const val ENTRY_FILES = "payload/files/"
    private const val ENTRY_EXTERNAL_FILES = "payload/external_files/"
    private const val ENTRY_SHARED_PREFS = "payload/shared_prefs/"
    private const val ENTRY_DATASTORE = "payload/datastore/"
    private const val ENTRY_DATABASES = "payload/databases/"

    private val terminalTopLevelDirNames = setOf("usr", "tmp", "bin")

    private val mutex = Mutex()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Serializable
    data class Manifest(
        val formatVersion: Int,
        val packageName: String,
        val createdAt: Long,
        val includes: List<String>,
        val includeTerminalData: Boolean = true,
        val includeModelCredentials: Boolean = true
    )

    data class SnapshotOptions(
        val includeTerminalData: Boolean = false,
        val includeModelCredentials: Boolean = false
    )

    private class ExportBudgetTracker {
        var entryCount: Int = 0
            private set
        var totalUncompressedBytes: Long = 0L
            private set

        fun recordEntry(entryName: String, fileBytes: Long) {
            entryCount++
            if (entryCount > MAX_SNAPSHOT_ENTRIES) {
                throw IOException(
                    "Raw snapshot export exceeded maximum entry count ($MAX_SNAPSHOT_ENTRIES) at $entryName"
                )
            }
            if (fileBytes > MAX_SNAPSHOT_SINGLE_FILE_BYTES) {
                throw IOException(
                    "Raw snapshot entry '$entryName' ($fileBytes bytes) exceeds single-file restore limit ($MAX_SNAPSHOT_SINGLE_FILE_BYTES bytes)"
                )
            }
            totalUncompressedBytes += fileBytes
            if (totalUncompressedBytes > MAX_SNAPSHOT_TOTAL_UNCOMPRESSED_BYTES) {
                throw IOException(
                    "Raw snapshot uncompressed total ($totalUncompressedBytes bytes) exceeds restore limit ($MAX_SNAPSHOT_TOTAL_UNCOMPRESSED_BYTES bytes)"
                )
            }
        }
    }

    enum class ExportProgress {
        PREPARING,
        SCANNING_FILES,
        ZIPPING_FILES,
        ZIPPING_EXTERNAL_FILES,
        ZIPPING_SHARED_PREFS,
        ZIPPING_DATASTORE,
        ZIPPING_DATABASES,
        FINALIZING
    }

    data class ExportProgressInfo(
        val stage: ExportProgress,
        val percent: Int? = null,
        val scannedFiles: Int? = null
    )

    enum class RestoreProgress {
        PREPARING,
        READING_ZIP,
        EXTRACTING,
        REPLACING_FILES,
        REPLACING_EXTERNAL_FILES,
        REPLACING_SHARED_PREFS,
        REPLACING_DATASTORE,
        REPLACING_DATABASES,
        FINALIZING
    }

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun exportToBackupDir(
        context: Context,
        options: SnapshotOptions = SnapshotOptions(),
        onProgress: ((ExportProgressInfo) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            AppLogger.i(
                TAG,
                "export start (includeTerminalData=${options.includeTerminalData}, includeModelCredentials=${options.includeModelCredentials})"
            )
            withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.PREPARING)) }
            val exportDir = KiyoriBackupPaths.rawSnapshotDir()
            val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss_SSS"))
            val uniqueSuffix = UUID.randomUUID().toString().substring(0, 4)
            val outFile = File(exportDir, "$ZIP_PREFIX${timestamp}_${uniqueSuffix}.zip")
            val tmpFile = File(exportDir, "${outFile.name}.${UUID.randomUUID()}.tmp")
            val dbStagingDir = File(context.cacheDir, "raw_snapshot_db_stage_${UUID.randomUUID()}").apply {
                check(mkdirs()) { "Unable to create raw snapshot DB staging dir" }
            }

            try {
                val dataDir = context.dataDir
                val externalFilesDir = requireNotNull(context.getExternalFilesDir(null)) {
                    "External files dir is unavailable"
                }
                val sharedPrefsDir = File(dataDir, "shared_prefs")
                val datastoreDir = File(dataDir, "datastore")
                val databasesDir = File(dataDir, "databases")

                // SNAP-02: 使用 RoomDatabaseBackupManager 同一一致性快照路径导出 app_database，
                // 避免并发写入期间只做非严格 checkpoint 导致 DB/WAL 撕裂。
                val liveAppDb = context.getDatabasePath("app_database")
                val stagedAppDb = File(dbStagingDir, "app_database")
                val hasConsistentAppDb = if (liveAppDb.isFile) {
                    RoomDatabaseBackupManager.captureConsistentSnapshotToFile(context, stagedAppDb)
                    true
                } else {
                    false
                }

                // 尽量对题库 SQLite 触发 TRUNCATE checkpoint（忽略不存在情况）。
                val liveQbDir = File(context.filesDir, "Kiyori/question-bank")
                if (liveQbDir.isDirectory) {
                    for (qbName in listOf("catalog.sqlite3", "study_state.sqlite3")) {
                        val qbFile = File(liveQbDir, qbName)
                        if (qbFile.isFile) {
                            runCatching {
                                android.database.sqlite.SQLiteDatabase.openDatabase(
                                    qbFile.absolutePath,
                                    null,
                                    android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
                                ).use { db ->
                                    db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
                                        cursor.moveToFirst()
                                    }
                                }
                            }.onFailure { err ->
                                AppLogger.w(TAG, "QuestionBank checkpoint skipped for $qbName: ${err.message}")
                            }
                        }
                    }
                }

                val includes = listOf(
                    ENTRY_FILES,
                    ENTRY_EXTERNAL_FILES,
                    ENTRY_SHARED_PREFS,
                    ENTRY_DATASTORE,
                    ENTRY_DATABASES
                )
                val manifest = Manifest(
                    formatVersion = FORMAT_VERSION,
                    packageName = context.packageName,
                    createdAt = System.currentTimeMillis(),
                    includes = includes,
                    includeTerminalData = options.includeTerminalData,
                    includeModelCredentials = options.includeModelCredentials
                )
                val exportBudget = ExportBudgetTracker()

                // SNAP-09: NonClosingOutputStream + fos.fd.sync() 保证完整落盘后再原子发布。
                FileOutputStream(tmpFile).use { fos ->
                    ZipOutputStream(BufferedOutputStream(NonClosingOutputStream(fos))).use { zos ->
                        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
                        exportBudget.recordEntry(ENTRY_MANIFEST, manifestBytes.size.toLong())
                        zos.putNextEntry(ZipEntry(ENTRY_MANIFEST))
                        zos.write(manifestBytes)
                        zos.closeEntry()

                        val alwaysExcluded = KiyoriPaths.rawSnapshotExcludedFilesTopLevelDirNames()
                        val excludedNames = if (options.includeTerminalData) {
                            alwaysExcluded
                        } else {
                            alwaysExcluded + terminalTopLevelDirNames
                        }
                        withContext(Dispatchers.Main) {
                            onProgress?.invoke(ExportProgressInfo(stage = ExportProgress.SCANNING_FILES, scannedFiles = 0))
                        }
                        val filesTotalCount = totalFilesForZip(
                            dir = context.filesDir,
                            entryPrefix = ENTRY_FILES,
                            excludedTopLevelDirNames = excludedNames,
                            includeModelCredentials = options.includeModelCredentials,
                            onScannedCountChanged = { scanned ->
                                if (onProgress != null) {
                                    mainHandler.post {
                                        onProgress.invoke(
                                            ExportProgressInfo(stage = ExportProgress.SCANNING_FILES, scannedFiles = scanned)
                                        )
                                    }
                                }
                            }
                        )
                        withContext(Dispatchers.Main) {
                            onProgress?.invoke(
                                ExportProgressInfo(stage = ExportProgress.SCANNING_FILES, scannedFiles = filesTotalCount)
                            )
                        }
                        withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_FILES, 0)) }
                        val filesMs = measureTimeMillis {
                            addDirToZip(
                                zos = zos,
                                dir = context.filesDir,
                                entryPrefix = ENTRY_FILES,
                                excludedTopLevelDirNames = excludedNames,
                                includeModelCredentials = options.includeModelCredentials,
                                exportBudget = exportBudget,
                                totalFiles = filesTotalCount,
                                onPercentChanged = { percent ->
                                    if (onProgress != null) {
                                        mainHandler.post {
                                            onProgress.invoke(ExportProgressInfo(ExportProgress.ZIPPING_FILES, percent))
                                        }
                                    }
                                }
                            )
                        }
                        withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_FILES, 100)) }
                        AppLogger.i(TAG, "export add files done in ${filesMs}ms (excludedTopLevel=${excludedNames.size})")

                        val externalFilesTotalCount = totalFilesForZip(
                            dir = externalFilesDir,
                            entryPrefix = ENTRY_EXTERNAL_FILES,
                            excludedTopLevelDirNames = emptySet(),
                            includeModelCredentials = options.includeModelCredentials
                        )
                        withContext(Dispatchers.Main) {
                            onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_EXTERNAL_FILES, 0))
                        }
                        val externalFilesMs = measureTimeMillis {
                            addDirToZip(
                                zos = zos,
                                dir = externalFilesDir,
                                entryPrefix = ENTRY_EXTERNAL_FILES,
                                includeModelCredentials = options.includeModelCredentials,
                                exportBudget = exportBudget,
                                totalFiles = externalFilesTotalCount,
                                onPercentChanged = { percent ->
                                    if (onProgress != null) {
                                        mainHandler.post {
                                            onProgress.invoke(
                                                ExportProgressInfo(ExportProgress.ZIPPING_EXTERNAL_FILES, percent)
                                            )
                                        }
                                    }
                                }
                            )
                        }
                        withContext(Dispatchers.Main) {
                            onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_EXTERNAL_FILES, 100))
                        }
                        AppLogger.i(TAG, "export add external_files done in ${externalFilesMs}ms")

                        withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_SHARED_PREFS)) }
                        val sharedPrefsMs = measureTimeMillis {
                            addDirToZip(
                                zos = zos,
                                dir = sharedPrefsDir,
                                entryPrefix = ENTRY_SHARED_PREFS,
                                includeModelCredentials = options.includeModelCredentials,
                                exportBudget = exportBudget
                            )
                        }
                        AppLogger.i(TAG, "export add shared_prefs done in ${sharedPrefsMs}ms")

                        withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_DATASTORE)) }
                        val datastoreMs = measureTimeMillis {
                            addDirToZip(
                                zos = zos,
                                dir = datastoreDir,
                                entryPrefix = ENTRY_DATASTORE,
                                includeModelCredentials = options.includeModelCredentials,
                                exportBudget = exportBudget
                            )
                        }
                        AppLogger.i(TAG, "export add datastore done in ${datastoreMs}ms")

                        withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.ZIPPING_DATABASES)) }
                        val databasesMs = measureTimeMillis {
                            val skipNames = if (hasConsistentAppDb) {
                                setOf("app_database", "app_database-wal", "app_database-shm", "app_database-journal")
                            } else {
                                emptySet()
                            }
                            if (hasConsistentAppDb && stagedAppDb.isFile) {
                                addSingleFileToZip(zos, stagedAppDb, ENTRY_DATABASES + "app_database", exportBudget)
                            }
                            addDirToZip(
                                zos = zos,
                                dir = databasesDir,
                                entryPrefix = ENTRY_DATABASES,
                                excludedExactFileNames = skipNames,
                                includeModelCredentials = options.includeModelCredentials,
                                exportBudget = exportBudget
                            )
                        }
                        AppLogger.i(TAG, "export add databases done in ${databasesMs}ms")
                        zos.finish()
                        zos.flush()
                    }
                    fos.flush()
                    fos.fd.sync()
                }

                // SNAP-08: 导出后校验归档大小不超过恢复上限，拒绝生成无法恢复的超大快照。
                if (!tmpFile.isFile || tmpFile.length() <= 0L) {
                    throw IOException("Generated raw snapshot archive is missing or empty")
                }
                if (tmpFile.length() > MAX_SNAPSHOT_ARCHIVE_BYTES) {
                    throw IOException(
                        "Generated raw snapshot archive (${tmpFile.length()} bytes) exceeds restore limit ($MAX_SNAPSHOT_ARCHIVE_BYTES bytes)"
                    )
                }

                withContext(Dispatchers.Main) { onProgress?.invoke(ExportProgressInfo(ExportProgress.FINALIZING)) }
                if (outFile.exists()) {
                    throw IOException("Raw snapshot output file already exists: ${outFile.absolutePath}")
                }
                try {
                    Files.move(tmpFile.toPath(), outFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmpFile.toPath(), outFile.toPath())
                }

                AppLogger.i(TAG, "export done: ${outFile.absolutePath} (${outFile.length()} bytes)")
                outFile
            } finally {
                runCatching { tmpFile.delete() }
                runCatching { dbStagingDir.deleteRecursively() }
            }
        }
    }

    suspend fun restoreFromBackupUri(
        context: Context,
        uri: Uri,
        onProgress: ((RestoreProgress) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cacheZip = File.createTempFile("raw_snapshot_restore_", ".zip", context.cacheDir)
            // SNAP-05: 每次恢复使用独立隔离工作目录，防止固定路径残留或竞态污染。
            val workDir = File(context.cacheDir, "raw_snapshot_restore_work_${UUID.randomUUID()}").apply {
                check(mkdirs()) { "Unable to create raw snapshot restore work directory" }
            }

            try {
                AppLogger.i(TAG, "restore start uri=$uri")
                withContext(Dispatchers.Main) { onProgress?.invoke(RestoreProgress.PREPARING) }
                withContext(Dispatchers.Main) { onProgress?.invoke(RestoreProgress.READING_ZIP) }
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(cacheZip).use { output ->
                        ArchiveExtractionBudget.copyStreamWithLimit(
                            input = input,
                            output = output,
                            maxBytes = MAX_SNAPSHOT_ARCHIVE_BYTES
                        )
                        output.flush()
                        output.fd.sync()
                    }
                } ?: throw IllegalStateException("Failed to open uri")

                AppLogger.i(TAG, "restore cached zip: ${cacheZip.absolutePath} (${cacheZip.length()} bytes)")

                // 先在隔离暂存目录完成带预算解压、清单校验以及全部候选数据库的应用级校验，
                // 全部通过之前绝不进入维护窗口、绝不关闭或修改线上数据。
                withContext(Dispatchers.Main) { onProgress?.invoke(RestoreProgress.EXTRACTING) }
                val manifest = extractZipToWorkDir(cacheZip, workDir)

                val payloadDir = File(workDir, "payload")
                val databasesPayloadDir = File(payloadDir, "databases")
                // R3-04: 对 payload/databases/ 下全部 SQLite 候选做完整头结构、页对齐、B-tree 与只读 integrity_check 校验，
                // 不再只对非 app_database 文件检查 16 字节魔数。
                if (databasesPayloadDir.exists()) {
                    SqliteCandidateValidator.validateStagedDatabasesDirectory(databasesPayloadDir)
                }
                val stagedAppDb = File(databasesPayloadDir, "app_database")
                if (stagedAppDb.isFile) {
                    val stagedAppWal = File(databasesPayloadDir, "app_database-wal").takeIf { it.isFile }
                    RoomDatabaseRestoreManager.validateStagedSqliteDatabase(
                        context = context,
                        stagedDb = stagedAppDb,
                        stagedWal = stagedAppWal
                    )
                }
                // 同时校验 payload/files 下题库 SQLite 候选文件（若存在）。
                val stagedQuestionBankDir = File(payloadDir, "files/Kiyori/question-bank")
                if (stagedQuestionBankDir.isDirectory) {
                    for (qbName in listOf("catalog.sqlite3", "study_state.sqlite3")) {
                        val qbDb = File(stagedQuestionBankDir, qbName)
                        if (qbDb.isFile) {
                            SqliteCandidateValidator.validateSqliteIntegrityIfEngineAvailable(qbDb, qbName)
                            val qbWal = File(stagedQuestionBankDir, "$qbName-wal")
                            SqliteCandidateValidator.validateWalFileIfPresent(qbWal, "$qbName-wal")
                        }
                    }
                }

                val externalFilesPayloadDir = File(payloadDir, "external_files")

                val alwaysExcluded = KiyoriPaths.rawSnapshotExcludedFilesTopLevelDirNames()

                val preserveTerminal = !manifest.includeTerminalData
                val preservedTerminalNames = if (preserveTerminal) terminalTopLevelDirNames else emptySet()
                val preservedAlwaysExcludedNames = alwaysExcluded.filterNot { dirName ->
                    File(payloadDir, "files/$dirName").exists()
                }.toSet()
                val preservedNames = preservedTerminalNames + preservedAlwaysExcludedNames

                AppLogger.i(
                    TAG,
                    "restore manifest ok (formatVersion=${manifest.formatVersion}, includeTerminalData=${manifest.includeTerminalData})"
                )

                val txId = java.util.UUID.randomUUID().toString()
                val recoveryRoot = RestoreTransactionRecovery.rawSnapshotRecoveryRoot(context).apply { mkdirs() }
                val rollbackDir = File(recoveryRoot, "rollback_$txId").apply { mkdirs() }
                val journalFile = File(recoveryRoot, RestoreTransactionRecovery.RAW_SNAPSHOT_JOURNAL_FILE_NAME)
                val rollbackEntries = mutableListOf<RestoreJournalEntry>()
                val createdAtMs = System.currentTimeMillis()

                fun persistJournal(phase: String, lastError: String? = null) {
                    RestoreTransactionRecovery.writeJournalDurably(
                        journalFile,
                        RestoreTransactionJournal(
                            txId = txId,
                            kind = RestoreTransactionJournal.KIND_RAW_SNAPSHOT,
                            phase = phase,
                            rollbackDirPath = rollbackDir.absolutePath,
                            createdAtMs = createdAtMs,
                            updatedAtMs = System.currentTimeMillis(),
                            entries = rollbackEntries.toList(),
                            lastError = lastError
                        )
                    )
                }

                // 在全局维护窗口屏障内关闭已知数据 owner 并执行替换；成功后保持维护锁直至进程重启，
                // 防止用户在点击重启前后台协程或设置收集器把旧内存状态写回已恢复的目录。
                var committedOrRolledBackCleanly = false
                fun notifyRestoreStage(stage: RestoreProgress) {
                    if (onProgress != null) {
                        mainHandler.post { onProgress.invoke(stage) }
                    }
                }
                DataMaintenanceCoordinator.withExclusiveMaintenance(
                    reason = "raw_snapshot_restore",
                    keepLockedAfterSuccess = true
                ) {
                    AppDatabase.closeDatabase()
                    ObjectBoxManager.closeAll()
                    // SNAP-03: 同步关闭题库活动 SQLite 连接，防止替换 files/Kiyori/question-bank 期间并发写入。
                    QuestionBankWorkspace.closeActiveInstanceForMaintenance()
                    AppLogger.i(TAG, "restore closed databases (room + objectbox + questionbank) under maintenance barrier")

                    try {
                        AppLogger.i(TAG, "restore replace dirs (preserveTerminalTopLevel=${preservedNames.isNotEmpty()})")

                        persistJournal(RestoreTransactionJournal.PHASE_PREPARING)
                        DataMaintenanceCoordinator.markReplacing()

                        // SNAP-04: 题库目录内 SQLite 同样需要清理过期 -wal/-shm/-journal sidecar。
                        if (stagedQuestionBankDir.isDirectory) {
                            cleanupStaleDatabaseSidecarsWithRollback(
                                payloadDatabasesDir = stagedQuestionBankDir,
                                liveDatabasesDir = File(context.filesDir, "Kiyori/question-bank"),
                                rollbackDir = rollbackDir,
                                rollbackEntries = rollbackEntries,
                                persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) }
                            )
                        }

                        notifyRestoreStage(RestoreProgress.REPLACING_FILES)
                        replaceDirContentsWithRollback(
                            fromDir = File(payloadDir, "files"),
                            toDir = context.filesDir,
                            rollbackDir = rollbackDir,
                            rollbackEntries = rollbackEntries,
                            persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) },
                            preservedTopLevelDirNames = preservedNames
                        )

                        if (externalFilesPayloadDir.exists()) {
                            notifyRestoreStage(RestoreProgress.REPLACING_EXTERNAL_FILES)
                            val externalFilesDir = requireNotNull(context.getExternalFilesDir(null)) {
                                "External files dir is unavailable"
                            }
                            replaceDirContentsWithRollback(
                                fromDir = externalFilesPayloadDir,
                                toDir = externalFilesDir,
                                rollbackDir = rollbackDir,
                                rollbackEntries = rollbackEntries,
                                persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) }
                            )
                        }

                        notifyRestoreStage(RestoreProgress.REPLACING_SHARED_PREFS)
                        replaceDirContentsWithRollback(
                            fromDir = File(payloadDir, "shared_prefs"),
                            toDir = File(context.dataDir, "shared_prefs"),
                            rollbackDir = rollbackDir,
                            rollbackEntries = rollbackEntries,
                            persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) }
                        )

                        notifyRestoreStage(RestoreProgress.REPLACING_DATASTORE)
                        replaceDirContentsWithRollback(
                            fromDir = File(payloadDir, "datastore"),
                            toDir = File(context.dataDir, "datastore"),
                            rollbackDir = rollbackDir,
                            rollbackEntries = rollbackEntries,
                            persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) }
                        )

                        notifyRestoreStage(RestoreProgress.REPLACING_DATABASES)
                        val liveDatabasesDir = File(context.dataDir, "databases")
                        cleanupStaleDatabaseSidecarsWithRollback(
                            payloadDatabasesDir = databasesPayloadDir,
                            liveDatabasesDir = liveDatabasesDir,
                            rollbackDir = rollbackDir,
                            rollbackEntries = rollbackEntries,
                            persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) }
                        )
                        replaceDirContentsWithRollback(
                            fromDir = databasesPayloadDir,
                            toDir = liveDatabasesDir,
                            rollbackDir = rollbackDir,
                            rollbackEntries = rollbackEntries,
                            persistBeforeMutation = { persistJournal(RestoreTransactionJournal.PHASE_SWAPPING) }
                        )
                        try {
                            persistJournal(RestoreTransactionJournal.PHASE_COMMITTED)
                        } catch (journalErr: Exception) {
                            throw RestoreRollbackIncompleteException(
                                rollbackDir = rollbackDir,
                                journalFile = journalFile,
                                message = "Raw snapshot files were replaced, but confirming PHASE_COMMITTED journal failed; rollback artifacts preserved at ${rollbackDir.absolutePath}",
                                cause = journalErr
                            )
                        }
                        committedOrRolledBackCleanly = true
                    } catch (incomplete: RestoreRollbackIncompleteException) {
                        throw incomplete
                    } catch (failure: Exception) {
                        AppLogger.e(TAG, "Raw snapshot replace failed; rolling back ${rollbackEntries.size} entries", failure)
                        val rollbackComplete = rollbackRecordedChanges(rollbackEntries, failure)
                        if (rollbackComplete) {
                            try {
                                persistJournal(RestoreTransactionJournal.PHASE_COMMITTED)
                            } catch (journalErr: Exception) {
                                failure.addSuppressed(journalErr)
                                throw RestoreRollbackIncompleteException(
                                    rollbackDir = rollbackDir,
                                    journalFile = journalFile,
                                    message = "Raw snapshot rollback verified, but confirming PHASE_COMMITTED journal failed; rollback artifacts preserved at ${rollbackDir.absolutePath}",
                                    cause = failure
                                )
                            }
                            committedOrRolledBackCleanly = true
                            throw failure
                        } else {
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
                                message = "Raw snapshot restore failed and rollback was incomplete; previous generation preserved at ${rollbackDir.absolutePath}",
                                cause = failure
                            )
                        }
                    } finally {
                        // 仅在提交成功或 100% 完整回滚成功时才清理回滚副本与恢复日志；
                        // 若回滚失败，必须完整保留 rollbackDir 与 journalFile 供下次启动恢复。
                        if (committedOrRolledBackCleanly) {
                            RestoreTransactionRecovery.cleanupCommittedArtifacts(journalFile, rollbackDir)
                        }
                    }
                }

                withContext(Dispatchers.Main) { onProgress?.invoke(RestoreProgress.FINALIZING) }
                AppLogger.i(TAG, "restore done: ${manifest.packageName}")
            } catch (e: Exception) {
                AppLogger.e(TAG, "restore failed", e)
                throw e
            } finally {
                try {
                    cacheZip.delete()
                } catch (_: Exception) {
                }
                try {
                    workDir.deleteRecursively()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun extractZipToWorkDir(zipFile: File, workDir: File): Manifest {
        val payloadRoot = File(workDir, "payload")
        payloadRoot.mkdirs()

        val budget = ArchiveExtractionBudget(
            maxEntries = MAX_SNAPSHOT_ENTRIES,
            maxSingleFileBytes = MAX_SNAPSHOT_SINGLE_FILE_BYTES,
            maxTotalBytes = MAX_SNAPSHOT_TOTAL_UNCOMPRESSED_BYTES,
            maxCompressedInputBytes = MAX_SNAPSHOT_ARCHIVE_BYTES
        )
        budget.validateCompressedInputSize(zipFile.length())

        var manifestText: String? = null
        var extractedPayloadFiles = 0
        val seenEntries = HashSet<String>()

        val buffer = ByteArray(64 * 1024)
        val extractMs = measureTimeMillis {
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

                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }

                    if (name == ENTRY_MANIFEST) {
                        val bytes = zis.readBytesSafely(maxBytes = 512 * 1024)
                        budget.onBytesWritten(
                            entryName = name,
                            entryBytesSoFar = bytes.size.toLong(),
                            deltaBytes = bytes.size,
                            compressedSize = entry.compressedSize,
                            observedCompressedDeltaBytes = (countingStream.bytesRead - compressedStart).coerceAtLeast(1L)
                        )
                        manifestText = bytes.toString(Charsets.UTF_8)
                        zis.closeEntry()
                        continue
                    }

                    if (!name.startsWith(ENTRY_PAYLOAD_PREFIX)) {
                        ArchiveExtractionBudget.drainSkippedEntry(
                            zis = zis,
                            entryName = name,
                            declaredCompressedSize = entry.compressedSize,
                            budget = budget,
                            compressedCounter = countingStream,
                            compressedStartOffset = compressedStart
                        )
                        zis.closeEntry()
                        continue
                    }

                    val target = File(workDir, name)
                    val workCanonical = workDir.canonicalFile
                    val targetCanonical = target.canonicalFile
                    if (!targetCanonical.path.startsWith(workCanonical.path + File.separator)) {
                        zis.closeEntry()
                        throw IllegalArgumentException("Invalid zip entry path: $name")
                    }

                    val normalizedName = targetCanonical.relativeTo(workCanonical).invariantSeparatorsPath
                    if (isGitHubCredentialSnapshotEntry(normalizedName)) {
                        ArchiveExtractionBudget.drainSkippedEntry(
                            zis = zis,
                            entryName = name,
                            declaredCompressedSize = entry.compressedSize,
                            budget = budget,
                            compressedCounter = countingStream,
                            compressedStartOffset = compressedStart
                        )
                        zis.closeEntry()
                        continue
                    }

                    target.parentFile?.mkdirs()
                    var entryBytes = 0L
                    FileOutputStream(target).use { fos ->
                        BufferedOutputStream(NonClosingOutputStream(fos)).use { output ->
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                entryBytes += read.toLong()
                                val observedCompressed = (countingStream.bytesRead - compressedStart).coerceAtLeast(1L)
                                budget.onBytesWritten(
                                    entryName = name,
                                    entryBytesSoFar = entryBytes,
                                    deltaBytes = read,
                                    compressedSize = entry.compressedSize,
                                    observedCompressedDeltaBytes = observedCompressed
                                )
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                        fos.flush()
                    }
                    budget.onEntryFinished(
                        entryName = name,
                        entryBytesWritten = entryBytes,
                        finalCompressedSize = entry.compressedSize,
                        observedCompressedBytes = (countingStream.bytesRead - compressedStart).coerceAtLeast(1L)
                    )

                    extractedPayloadFiles++

                    zis.closeEntry()
                }
            }
        }

        AppLogger.i(TAG, "restore extract done in ${extractMs}ms (payloadFiles=$extractedPayloadFiles)")

        val manifest = manifestText?.let { json.decodeFromString(Manifest.serializer(), it) }
            ?: throw IllegalArgumentException("Invalid backup zip: missing $ENTRY_MANIFEST")

        if (manifest.formatVersion != FORMAT_VERSION) {
            throw IllegalArgumentException("Unsupported backup version: ${manifest.formatVersion}")
        }

        if (!isSupportedSnapshotPackageName(manifest.packageName)) {
            throw IllegalArgumentException("Backup package mismatch: ${manifest.packageName}")
        }

        // SNAP-06: 拒绝仅含 manifest 的空快照包，避免无意义关闭数据库并触发进程重启。
        if (extractedPayloadFiles <= 0) {
            throw IllegalArgumentException("Invalid backup zip: archive contains no restorable payload files")
        }

        // 在替换任何线上文件之前校验 payload/databases 下所有候选数据库（拒绝非 SQLite/损坏 WAL）。
        SqliteCandidateValidator.validateStagedDatabasesDirectory(File(payloadRoot, "databases"))

        return manifest
    }

    private fun addSingleFileToZip(
        zos: ZipOutputStream,
        file: File,
        entryName: String,
        exportBudget: ExportBudgetTracker
    ) {
        exportBudget.recordEntry(entryName, file.length())
        val buffer = ByteArray(64 * 1024)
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

    private fun addDirToZip(
        zos: ZipOutputStream,
        dir: File,
        entryPrefix: String,
        excludedTopLevelDirNames: Set<String> = emptySet(),
        excludedExactFileNames: Set<String> = emptySet(),
        includeModelCredentials: Boolean = false,
        exportBudget: ExportBudgetTracker,
        totalFiles: Int = 0,
        onPercentChanged: ((Int) -> Unit)? = null
    ) {
        if (!dir.exists() || !dir.isDirectory) return

        val baseCanonical = dir.canonicalFile
        val buffer = ByteArray(64 * 1024)
        val writtenEntryNames = HashSet<String>()

        var processedFiles = 0
        var lastPercent = -1

        dir.walkTopDown().onEnter { currentDir ->
            !shouldPruneDirForZip(currentDir, dir, entryPrefix, excludedTopLevelDirNames)
        }.forEach { f ->
            if (!f.isFile) return@forEach

            val canonical = f.canonicalFile
            if (excludedExactFileNames.contains(canonical.name)) {
                return@forEach
            }
            if (shouldSkipForZip(canonical, baseCanonical, entryPrefix, excludedTopLevelDirNames, includeModelCredentials)) {
                if (canonical.name == "lock.mdb" && canonical.parentFile?.name?.startsWith("objectbox") == true) {
                    AppLogger.w(TAG, "export skip objectbox lock file: ${canonical.absolutePath}")
                }
                return@forEach
            }

            val rel = canonical.path.substring(baseCanonical.path.length + 1)
            val entryName = entryPrefix + rel.replace(File.separatorChar, '/')

            if (!writtenEntryNames.add(entryName)) {
                AppLogger.w(TAG, "export skip duplicate entry: $entryName")
                return@forEach
            }

            exportBudget.recordEntry(entryName, canonical.length())
            zos.putNextEntry(ZipEntry(entryName))
            BufferedInputStream(FileInputStream(canonical)).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    zos.write(buffer, 0, read)
                }
            }
            zos.closeEntry()

            if (totalFiles > 0 && onPercentChanged != null) {
                processedFiles++
                val percent = ((processedFiles * 100) / totalFiles).coerceIn(0, 100)
                if (percent != lastPercent) {
                    lastPercent = percent
                    onPercentChanged(percent)
                }
            }
        }
    }

    private fun shouldPruneDirForZip(
        currentDir: File,
        baseDir: File,
        entryPrefix: String,
        excludedTopLevelDirNames: Set<String>
    ): Boolean {
        if (currentDir == baseDir) return false
        val parent = currentDir.parentFile ?: return false
        if (parent != baseDir) return false

        val name = currentDir.name
        if (excludedTopLevelDirNames.contains(name)) return true

        if (entryPrefix == ENTRY_FILES) {
            if (name.startsWith("sherpa-ncnn-")) return true
        }

        return false
    }

    private fun shouldSkipForZip(
        canonical: File,
        baseCanonical: File,
        entryPrefix: String,
        excludedTopLevelDirNames: Set<String>,
        includeModelCredentials: Boolean = false
    ): Boolean {
        if (!canonical.path.startsWith(baseCanonical.path + File.separator)) return true

        if (canonical.name == "lock.mdb" && canonical.parentFile?.name?.startsWith("objectbox") == true) {
            return true
        }

        val rel = canonical.path.substring(baseCanonical.path.length + 1)
        val relNormalized = rel.replace(File.separatorChar, '/')
        val top = relNormalized.substringBefore('/', missingDelimiterValue = relNormalized)
        // 迁移可能尚未触发，旧的 GitHub 凭据文件及其临时文件也不能导出。
        if (isGitHubCredentialSnapshotEntry(entryPrefix + relNormalized)) {
            return true
        }
        if (!includeModelCredentials && isModelCredentialSnapshotEntry(entryPrefix + relNormalized)) {
            return true
        }
        if (excludedTopLevelDirNames.isNotEmpty() && excludedTopLevelDirNames.contains(top)) {
            return true
        }

        if (entryPrefix == ENTRY_FILES) {
            if (top.startsWith("sherpa-ncnn-")) {
                return true
            }

            // Exclude Ubuntu rootfs package (very large). Stored as a top-level file in filesDir.
            if (!relNormalized.contains('/')) {
                val name = relNormalized
                if (name.startsWith("ubuntu-", ignoreCase = true) && name.endsWith(".tar.xz", ignoreCase = true)) {
                    return true
                }
            }

            if (!relNormalized.contains('/')) {
                if (relNormalized.startsWith("memory_hnsw_") && relNormalized.endsWith(".idx")) {
                    return true
                }
                if (relNormalized.startsWith("doc_index_") && relNormalized.endsWith(".hnsw")) {
                    return true
                }
            }
        }

        return false
    }

    private fun totalFilesForZip(
        dir: File,
        entryPrefix: String,
        excludedTopLevelDirNames: Set<String>,
        includeModelCredentials: Boolean = false,
        onScannedCountChanged: ((Int) -> Unit)? = null
    ): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        val baseCanonical = dir.canonicalFile
        var total = 0

        var lastReported = 0
        var lastReportAtMs = 0L
        dir.walkTopDown().onEnter { currentDir ->
            !shouldPruneDirForZip(currentDir, dir, entryPrefix, excludedTopLevelDirNames)
        }.forEach { f ->
            if (!f.isFile) return@forEach
            val canonical = f.canonicalFile
            if (shouldSkipForZip(canonical, baseCanonical, entryPrefix, excludedTopLevelDirNames, includeModelCredentials)) return@forEach
            total++

            if (onScannedCountChanged != null) {
                val now = System.currentTimeMillis()
                if (total == 1 || total - lastReported >= 200 || now - lastReportAtMs >= 250L) {
                    lastReported = total
                    lastReportAtMs = now
                    onScannedCountChanged(total)
                }
            }
        }
        return total
    }

    /**
     * If a snapshot restores a SQLite database file without matching -wal/-shm sidecars,
     * back up and remove stale live -wal/-shm files so SQLite cannot replay pre-restore WAL frames
     * onto the newly restored database.
     */
    private fun cleanupStaleDatabaseSidecarsWithRollback(
        payloadDatabasesDir: File,
        liveDatabasesDir: File,
        rollbackDir: File,
        rollbackEntries: MutableList<RestoreJournalEntry>,
        persistBeforeMutation: () -> Unit
    ) {
        if (!payloadDatabasesDir.isDirectory || !liveDatabasesDir.isDirectory) return
        val payloadFiles = payloadDatabasesDir.listFiles()?.filter { it.isFile }.orEmpty()
        val payloadNames = payloadFiles.map { it.name }.toSet()
        val sidecarsToDelete = mutableListOf<File>()
        for (payloadFile in payloadFiles) {
            val name = payloadFile.name
            if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) continue
            for (suffix in listOf("-wal", "-shm", "-journal")) {
                val sidecarName = "$name$suffix"
                if (sidecarName !in payloadNames) {
                    val liveSidecar = File(liveDatabasesDir, sidecarName)
                    if (liveSidecar.isFile) {
                        val backupCopy = File(rollbackDir, "rb_${rollbackEntries.size}_${liveSidecar.name}")
                        val sha = RestoreTransactionRecovery.sha256Hex(liveSidecar)
                        RestoreTransactionRecovery.copyWithSync(liveSidecar, backupCopy)
                        // SNAP-11: 落盘后必须回读校验 SHA-256，确认回滚副本未损坏再标记 backupVerified。
                        if (!backupCopy.isFile || RestoreTransactionRecovery.sha256Hex(backupCopy) != sha) {
                            throw IOException("Rollback backup copy verification failed for ${liveSidecar.absolutePath}")
                        }
                        rollbackEntries.add(
                            RestoreJournalEntry(
                                targetPath = liveSidecar.absolutePath,
                                backupPath = backupCopy.absolutePath,
                                existedBefore = true,
                                originalSha256 = sha,
                                originalSizeBytes = liveSidecar.length(),
                                backupVerified = true
                            )
                        )
                        sidecarsToDelete.add(liveSidecar)
                    }
                }
            }
        }
        if (sidecarsToDelete.isNotEmpty()) {
            // Write-ahead: persist all planned sidecar deletions AFTER fsyncing backups and BEFORE deleting live files.
            persistBeforeMutation()
            for (liveSidecar in sidecarsToDelete) {
                if (liveSidecar.exists() && !liveSidecar.delete()) {
                    throw IOException("Failed to remove stale database sidecar: ${liveSidecar.absolutePath}")
                }
            }
        }
    }

    private fun replaceDirContentsWithRollback(
        fromDir: File,
        toDir: File,
        rollbackDir: File,
        rollbackEntries: MutableList<RestoreJournalEntry>,
        persistBeforeMutation: () -> Unit,
        preservedTopLevelDirNames: Set<String> = emptySet()
    ) {
        if (!toDir.exists()) {
            toDir.mkdirs()
        }
        if (!fromDir.exists() || !fromDir.isDirectory) return
        val baseCanonical = fromDir.canonicalFile
        val plannedFiles = mutableListOf<Pair<File, File>>()
        val plannedDirs = mutableListOf<File>()

        fromDir.walkTopDown().forEach { f ->
            val canonical = f.canonicalFile
            if (!canonical.path.startsWith(baseCanonical.path + File.separator) && canonical != baseCanonical) {
                return@forEach
            }
            if (canonical == baseCanonical) return@forEach

            val rel = canonical.path.substring(baseCanonical.path.length + 1)
            if (preservedTopLevelDirNames.isNotEmpty()) {
                val relNormalized = rel.replace(File.separatorChar, '/')
                val top = relNormalized.substringBefore('/', missingDelimiterValue = relNormalized)
                if (preservedTopLevelDirNames.contains(top)) {
                    return@forEach
                }
            }
            val target = File(toDir, rel)
            if (canonical.isDirectory) {
                plannedDirs.add(target)
            } else if (canonical.isFile) {
                plannedFiles.add(canonical to target)
            }
        }

        // Phase A (write-ahead): durably copy & fsync EVERY pre-existing live target into rollbackDir
        // and persist the updated recovery journal BEFORE overwriting ANY live file in this directory.
        for ((_, target) in plannedFiles) {
            if (target.isFile) {
                val sha = RestoreTransactionRecovery.sha256Hex(target)
                val backupCopy = File(rollbackDir, "rb_${rollbackEntries.size}_${target.name}")
                RestoreTransactionRecovery.copyWithSync(target, backupCopy)
                // SNAP-11: 落盘后回读校验 SHA-256，防止坏副本导致回滚不可恢复。
                if (!backupCopy.isFile || RestoreTransactionRecovery.sha256Hex(backupCopy) != sha) {
                    throw IOException("Rollback backup copy verification failed for ${target.absolutePath}")
                }
                rollbackEntries.add(
                    RestoreJournalEntry(
                        targetPath = target.absolutePath,
                        backupPath = backupCopy.absolutePath,
                        existedBefore = true,
                        originalSha256 = sha,
                        originalSizeBytes = target.length(),
                        backupVerified = true
                    )
                )
            } else {
                rollbackEntries.add(
                    RestoreJournalEntry(
                        targetPath = target.absolutePath,
                        backupPath = null,
                        existedBefore = false
                    )
                )
            }
        }
        if (plannedFiles.isNotEmpty()) {
            persistBeforeMutation()
        }

        // Phase B: apply directories and overwrite targets with fsync.
        for (dir in plannedDirs) {
            dir.mkdirs()
        }
        for ((source, target) in plannedFiles) {
            target.parentFile?.mkdirs()
            RestoreTransactionRecovery.copyWithSync(source, target)
        }
    }

    private fun rollbackRecordedChanges(
        rollbackEntries: List<RestoreJournalEntry>,
        cause: Exception
    ): Boolean {
        var allSucceeded = true
        for (entry in rollbackEntries.asReversed()) {
            val target = File(entry.targetPath)
            val backupCopy = entry.backupPath?.let { File(it) }
            runCatching {
                if (entry.existedBefore) {
                    if (backupCopy != null && backupCopy.isFile) {
                        target.parentFile?.mkdirs()
                        RestoreTransactionRecovery.copyWithSync(backupCopy, target)
                        if (entry.originalSha256 != null &&
                            RestoreTransactionRecovery.sha256Hex(target) != entry.originalSha256
                        ) {
                            throw java.io.IOException("Rollback hash verification failed for ${target.absolutePath}")
                        }
                    } else if (!(target.isFile && entry.originalSha256 != null &&
                            RestoreTransactionRecovery.sha256Hex(target) == entry.originalSha256)
                    ) {
                        throw java.io.IOException("Missing rollback backup for ${target.absolutePath}")
                    }
                } else if (target.isFile) {
                    if (!target.delete()) {
                        throw java.io.IOException("Failed to delete newly created file during rollback: ${target.absolutePath}")
                    }
                }
            }.onFailure { restoreErr ->
                allSucceeded = false
                cause.addSuppressed(restoreErr)
            }
        }
        return allSucceeded
    }

    private fun ZipInputStream.readBytesSafely(maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = read(buffer)
            if (read <= 0) break
            if (out.size() + read > maxBytes) {
                throw IllegalArgumentException("Zip entry too large")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
