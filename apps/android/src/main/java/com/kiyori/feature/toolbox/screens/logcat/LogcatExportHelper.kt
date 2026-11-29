package com.kiyori.feature.toolbox.screens.logcat

import android.content.Context
import com.ai.assistance.operit.R
import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import com.kiyori.platform.storage.KiyoriPublicLocation
import com.kiyori.platform.storage.KiyoriStorageService
import com.kiyori.platform.util.AppLogger
import java.io.File
import java.io.Writer
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class LogcatExportResult(
    val message: String,
    val success: Boolean
)

object LogcatExportHelper {

    suspend fun exportLogs(context: Context): LogcatExportResult = exportSnapshot(context, false)
    suspend fun exportExtensionLogs(context: Context): LogcatExportResult = exportSnapshot(context, true)
    suspend fun exportReaderLogs(context: Context): LogcatExportResult =
        exportDirectoryFiles(context, readerLogsDir(context), "reader_log")
    suspend fun exportReaderCrashLogs(context: Context): LogcatExportResult =
        exportDirectoryFiles(context, readerCrashDir(context), "reader_crash")

    private suspend fun exportDirectoryFiles(
        context: Context,
        directory: File?,
        filePrefix: String,
    ): LogcatExportResult = withContext(Dispatchers.IO) {
        try {
            val files = directory
                ?.takeIf { it.isDirectory }
                ?.listFiles { file -> file.isFile && file.length() > 0L }
                ?.sortedBy { it.lastModified() }
                .orEmpty()
            if (files.isEmpty()) {
                return@withContext LogcatExportResult(
                    message = context.getString(R.string.logcat_no_logs_to_save),
                    success = false,
                )
            }
            val operationContext = currentCoroutineContext()
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "kiyori_${filePrefix}_$timestamp.txt"
            val filePath = KiyoriStorageService.getInstance(context)
                .publicStore
                .write(
                    location = KiyoriPublicLocation.EXPORT_TOOLBOX,
                    requestedFileName = fileName,
                    mimeType = "text/plain",
                ) { output ->
                    output.bufferedWriter().use { writer ->
                        val exportTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                        writer.appendLine(context.getString(R.string.logcat_header))
                        writer.appendLine(context.getString(R.string.logcat_date, exportTime))
                        writer.appendLine("文件数量：${files.size}")
                        writer.appendLine("===================================")
                        writer.appendLine()
                        files.forEach { file ->
                            operationContext.ensureActive()
                            writer.appendLine("----- ${file.name} -----")
                            file.bufferedReader().useLines { lines ->
                                lines.forEach { line ->
                                    operationContext.ensureActive()
                                    if (line.isNotBlank()) {
                                        writer.appendLine(KiyoriDiagnosticRedactor.redact(line))
                                    }
                                }
                            }
                            writer.appendLine()
                        }
                    }
                }
                .displayPath

            LogcatExportResult(
                message = context.getString(R.string.logcat_saved_to, filePath),
                success = true,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e("LogcatExportHelper", "Failed to export $filePrefix", e)
            LogcatExportResult(
                message = context.getString(
                    R.string.logcat_save_failed,
                    e.message ?: context.getString(R.string.logcat_unknown_error),
                ),
                success = false,
            )
        }
    }

    private suspend fun exportSnapshot(context: Context, extensions: Boolean): LogcatExportResult = withContext(Dispatchers.IO) {
        val logFile = File.createTempFile("kiyori_log_", ".snapshot", context.cacheDir)
        var failure: Throwable? = null
        try {
            val copied = if (extensions) AppLogger.copyExtensionLogSnapshot(logFile)
                else AppLogger.copyApplicationLogSnapshot(logFile)
            if (!copied || logFile.length() == 0L) {
                return@withContext LogcatExportResult(
                    message = context.getString(R.string.logcat_no_logs_to_save),
                    success = false
                )
            }

            val operationContext = currentCoroutineContext()
            val checkCancelled = { operationContext.ensureActive() }
            val logLineCount = countExportableLogLines(logFile, checkCancelled)
            if (logLineCount == 0L) {
                return@withContext LogcatExportResult(
                    message = context.getString(R.string.logcat_no_logs_to_save),
                    success = false
                )
            }

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "kiyori_${if (extensions) "extensions" else "application"}_log_$timestamp.txt"
            val filePath =
                KiyoriStorageService.getInstance(context)
                    .publicStore
                    .write(
                        location = KiyoriPublicLocation.EXPORT_TOOLBOX,
                        requestedFileName = fileName,
                        mimeType = "text/plain",
                    ) { output ->
                        output.bufferedWriter().use { writer ->
                            writeLogContent(context, writer, logFile, logLineCount, checkCancelled)
                        }
                    }
                    .displayPath

            LogcatExportResult(
                message = context.getString(R.string.logcat_saved_to, filePath),
                success = true
            )
        } catch (cancelled: CancellationException) {
            failure = cancelled
            throw cancelled
        } catch (e: Exception) {
            failure = e
            AppLogger.e("LogcatExportHelper", "Failed to export logcat", e)
            LogcatExportResult(
                message = context.getString(
                    R.string.logcat_save_failed,
                    e.message ?: context.getString(R.string.logcat_unknown_error)
                ),
                success = false
            )
        } finally {
            try { Files.deleteIfExists(logFile.toPath()) }
            catch (cleanup: Exception) { if (failure != null) failure.addSuppressed(cleanup) else throw cleanup }
        }
    }

    private fun countExportableLogLines(logFile: File, checkCancelled: () -> Unit): Long {
        var count = 0L
        logFile.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                checkCancelled()
                if (line.isNotBlank()) {
                    count++
                }
            }
        }
        return count
    }

    private fun writeLogContent(
        context: Context,
        writer: Writer,
        logFile: File,
        logLineCount: Long,
        checkCancelled: () -> Unit
    ) {
        val exportTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        writer.appendLine(context.getString(R.string.logcat_header))
        writer.appendLine(context.getString(R.string.logcat_date, exportTime))
        writer.appendLine(context.getString(R.string.logcat_total_count, logLineCount))
        writer.appendLine("===================================")
        writer.appendLine()

        logFile.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                checkCancelled()
                if (line.isNotBlank()) {
                    writer.appendLine(KiyoriDiagnosticRedactor.redact(line))
                }
            }
        }
    }

}
