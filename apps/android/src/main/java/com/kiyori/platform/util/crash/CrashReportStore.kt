package com.kiyori.platform.util.crash

import android.content.Context
import android.os.Process
import android.util.AtomicFile
import com.ai.assistance.operit.util.crash.CrashReportCodec
import com.ai.assistance.operit.util.crash.CrashReportDraft
import com.ai.assistance.operit.util.crash.CrashReportRecord
import com.ai.assistance.operit.util.crash.CrashReportStatus
import com.ai.assistance.operit.util.crash.selectRetainedCrashReports
import com.ai.assistance.operit.util.crash.updateCrashReportStatus
import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import com.kiyori.platform.logging.KiyoriLogTextFormatter
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.UUID

internal object CrashReportStore {
    private const val DIRECTORY_NAME = "crash-reports"
    private const val LOCK_FILE_NAME = ".store.lock"
    private const val REPORT_FILE_PREFIX = "report-"
    private const val REPORT_FILE_SUFFIX = ".json"
    private const val MAX_REPORTS = 5
    private val processLocalLock = Any()

    fun createFatalReport(
        context: Context,
        thread: Thread,
        throwable: Throwable,
    ): CrashReportRecord =
        createReport(
            context,
            CrashReportDraft(
                type = CrashProcessIdentity.reportTypeForCurrentProcess(context),
                processName = CrashProcessIdentity.currentProcessName(context),
                processId = Process.myPid(),
                threadName = thread.name.take(256),
                throwableText =
                    KiyoriLogTextFormatter.format(
                        throwable,
                        CrashReportRecord.MAX_THROWABLE_CHARS,
                    ),
            ),
        )

    fun createReport(
        context: Context,
        draft: CrashReportDraft,
        createdAtEpochMs: Long = System.currentTimeMillis(),
        reportId: String = UUID.randomUUID().toString(),
    ): CrashReportRecord =
        withStoreLock(context) { directory ->
            val rawReport =
                CrashReportRecord(
                    reportId = reportId,
                    createdAtEpochMs = createdAtEpochMs,
                    type = draft.type,
                    processName = draft.processName.take(256),
                    processId = draft.processId,
                    threadName = draft.threadName?.take(256),
                    throwableText =
                        KiyoriLogTextFormatter.truncateText(
                            draft.throwableText,
                            CrashReportRecord.MAX_THROWABLE_CHARS,
                        ),
                    runtimeGeneration = draft.runtimeGeneration,
                    exitReason = draft.exitReason,
                    exitStatus = draft.exitStatus,
                    exitDescription = draft.exitDescription?.take(2_000),
                    processImportance = draft.processImportance,
                    processStateSummary = draft.processStateSummary?.take(512),
                    playerJournal =
                        KiyoriLogTextFormatter.truncateText(
                            draft.playerJournal,
                            CrashReportRecord.MAX_PLAYER_JOURNAL_CHARS,
                        ),
                    attachmentNames = draft.attachmentNames,
                )
            val report = sanitizeRecordForPersistence(rawReport)
            writeLocked(directory, report)
            pruneLocked(directory)
            report
        }

    fun readReport(context: Context, reportId: String): CrashReportRecord? {
        if (!CrashReportRecord.isValidReportId(reportId)) return null
        val file = reportFile(storeDirectory(context), reportId)
        if (!file.exists() && !backupFile(file).exists()) return null
        return readFile(file)
    }

    fun markDisplayed(context: Context, reportId: String): CrashReportRecord? =
        updateStatus(context, reportId, CrashReportStatus.DISPLAYED)

    fun markResolved(context: Context, reportId: String): CrashReportRecord? =
        updateStatus(context, reportId, CrashReportStatus.RESOLVED)

    fun updateReport(
        context: Context,
        reportId: String,
        transform: (CrashReportRecord) -> CrashReportRecord,
    ): CrashReportRecord? {
        if (!CrashReportRecord.isValidReportId(reportId)) return null
        return withStoreLock(context) { directory ->
            val file = reportFile(directory, reportId)
            if (!file.exists() && !backupFile(file).exists()) return@withStoreLock null
            val updated = sanitizeRecordForPersistence(transform(readFile(file)))
            require(updated.reportId == reportId) { "Crash report ID cannot change" }
            writeLocked(directory, updated)
            updated
        }
    }

    fun hasUnresolvedReports(context: Context): Boolean =
        withStoreLock(context) { directory ->
            readAllLocked(directory).any { report -> report.status != CrashReportStatus.RESOLVED }
        }

    fun listReports(context: Context): List<CrashReportRecord> =
        withStoreLock(context) { directory ->
            readAllLocked(directory)
                .sortedWith(
                    compareByDescending<CrashReportRecord> { it.createdAtEpochMs }
                        .thenByDescending { it.reportId },
                )
        }

    fun deleteAllForTest(context: Context) {
        withStoreLock(context) { directory ->
            directory.listFiles()
                .orEmpty()
                .filter { file ->
                    file.name.startsWith(REPORT_FILE_PREFIX) ||
                        file.name.endsWith(REPORT_FILE_SUFFIX + ".bak")
                }
                .forEach(File::delete)
        }
    }

    private fun updateStatus(
        context: Context,
        reportId: String,
        status: CrashReportStatus,
    ): CrashReportRecord? {
        if (!CrashReportRecord.isValidReportId(reportId)) return null
        return withStoreLock(context) { directory ->
            val file = reportFile(directory, reportId)
            if (!file.exists() && !backupFile(file).exists()) return@withStoreLock null
            val current = readFile(file)
            val updated = updateCrashReportStatus(current, status)
            if (updated !== current) writeLocked(directory, updated)
            updated
        }
    }

    private fun pruneLocked(directory: File) {
        val reports = readAllLocked(directory)
        val retainedIds =
            selectRetainedCrashReports(reports, MAX_REPORTS).mapTo(HashSet()) { it.reportId }
        reports
            .filterNot { report -> report.reportId in retainedIds }
            .forEach { report ->
                AtomicFile(reportFile(directory, report.reportId)).delete()
            }
    }

    private fun readAllLocked(directory: File): List<CrashReportRecord> =
        directory.listFiles { file ->
            file.isFile &&
                file.name.startsWith(REPORT_FILE_PREFIX) &&
                file.name.endsWith(REPORT_FILE_SUFFIX)
        }
            .orEmpty()
            .mapNotNull { file -> runCatching { readFile(file) }.getOrNull() }

    private fun readFile(file: File): CrashReportRecord {
        val text =
            AtomicFile(file)
                .openRead()
                .use { input -> input.readBytes().toString(StandardCharsets.UTF_8) }
        return CrashReportCodec.decode(text)
    }

    /**
     * Unified persistence-boundary redaction contract (R3-16): sanitizes all diagnostic text fields
     * BEFORE any crash report is serialized to disk, preserving exception types, stack frames, and
     * correlation metadata while preventing raw credentials from ever hitting files/crash-reports.
     */
    internal fun sanitizeRecordForPersistence(report: CrashReportRecord): CrashReportRecord {
        return report.copy(
            processName = KiyoriDiagnosticRedactor.redact(report.processName).take(256),
            threadName = report.threadName?.let { KiyoriDiagnosticRedactor.redact(it).take(256) },
            throwableText = KiyoriLogTextFormatter.truncateText(
                KiyoriDiagnosticRedactor.redact(report.throwableText),
                CrashReportRecord.MAX_THROWABLE_CHARS,
            ),
            exitDescription = report.exitDescription?.let { KiyoriDiagnosticRedactor.redact(it).take(2_000) },
            processStateSummary = report.processStateSummary?.let { KiyoriDiagnosticRedactor.redact(it).take(512) },
            playerJournal = KiyoriLogTextFormatter.truncateText(
                KiyoriDiagnosticRedactor.redact(report.playerJournal),
                CrashReportRecord.MAX_PLAYER_JOURNAL_CHARS,
            ),
            attachmentNames = report.attachmentNames.map { KiyoriDiagnosticRedactor.redact(it) },
        )
    }

    private fun writeLocked(
        directory: File,
        report: CrashReportRecord,
    ) {
        val sanitized = sanitizeRecordForPersistence(report)
        val atomicFile = AtomicFile(reportFile(directory, sanitized.reportId))
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            output.write(CrashReportCodec.encode(sanitized).toByteArray(StandardCharsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (error: Throwable) {
            output?.let(atomicFile::failWrite)
            throw error
        }
    }

    private inline fun <T> withStoreLock(
        context: Context,
        block: (File) -> T,
    ): T =
        synchronized(processLocalLock) {
            val directory = storeDirectory(context)
            require(directory.isDirectory || directory.mkdirs()) {
                "Unable to create crash report directory"
            }
            RandomAccessFile(File(directory, LOCK_FILE_NAME), "rw").use { randomAccess ->
                randomAccess.channel.use { channel ->
                    channel.lock().use {
                        block(directory)
                    }
                }
            }
        }

    private fun storeDirectory(context: Context): File =
        File(context.applicationContext.filesDir, DIRECTORY_NAME)

    private fun reportFile(
        directory: File,
        reportId: String,
    ): File = File(directory, "$REPORT_FILE_PREFIX$reportId$REPORT_FILE_SUFFIX")

    private fun backupFile(file: File): File = File(file.parentFile, "${file.name}.bak")
}
