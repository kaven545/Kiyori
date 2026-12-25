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

internal data class LogExportScopePreview(
    val title: String,
    val includedSource: String,
    val includedFields: List<String>,
    val excludedSensitiveItems: List<String>,
    val summary: String,
)

object LogcatExportHelper {

    private const val REDACTED_TOKEN = "<redacted>"
    private const val REDACTED_PROMPT = "<redacted-prompt>"
    private const val REDACTED_PATH = "<redacted-path>"

    private val privateKeyPemRegex = Regex(
        "-----BEGIN [^-]*PRIVATE KEY-----[\\s\\S]*?(?:-----END [^-]*PRIVATE KEY-----|$)",
    )
    private val cliSecretArgRegex = Regex(
        """(?i)(--(?:api[-_]?key|auth[-_]?token|access[-_]?token|refresh[-_]?token|token|password|passwd|secret)(?:=|\s+))(?:"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|[^\s,;&]+)""",
    )
    private val jsonPromptRegex = Regex(
        """(?i)("(?:prompt|negative_prompt|positive_prompt|user_prompt|system_prompt|prompt_text)"\s*:\s*")((?:\\.|[^"\\])*)("|$)""",
    )
    private val kvPromptRegex = Regex(
        """(?im)\b((?:negative_prompt|positive_prompt|user_prompt|system_prompt|prompt_text|prompt)\s*[=:]\s*)([^\r\n]+)""",
    )
    private val privatePathRegex = Regex(
        """(?i)(?:/data/user/\d+/[^\s"'<>]+|/storage/emulated/\d+/[^\s"'<>]+|/sdcard/[^\s"'<>]+|/Users/[^\s"'<>]+|[A-Za-z]:\\Users\\[^\s"'<>]+)""",
    )

    /**
     * 统一日志导出与复制脱敏入口：
     * 复用 [KiyoriDiagnosticRedactor] 脱敏 Bearer/API Key/Authorization/Cookie/凭据字段，
     * 并进一步剔除 PEM 私钥、CLI 密钥参数、私有提示词字段与个人目录路径。
     */
    fun redactSensitiveLogText(text: String): String {
        if (text.isEmpty()) return text
        var result = KiyoriDiagnosticRedactor.redact(text)
        result = privateKeyPemRegex.replace(result, "[私钥已脱敏]")
        result = cliSecretArgRegex.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED_TOKEN"
        }
        result = jsonPromptRegex.replace(result) { match ->
            val current = match.groupValues[2]
            if (current == REDACTED_PROMPT) {
                match.value
            } else {
                "${match.groupValues[1]}$REDACTED_PROMPT${match.groupValues[3]}"
            }
        }
        result = kvPromptRegex.replace(result) { match ->
            val current = match.groupValues[2].trim()
            if (current == REDACTED_PROMPT) {
                match.value
            } else {
                "${match.groupValues[1]}$REDACTED_PROMPT"
            }
        }
        result = privatePathRegex.replace(result, REDACTED_PATH)
        return result
    }

    internal fun describeExportScope(
        source: LogConsoleSource,
        selectedImageSession: ImageGenerationLogSession? = null,
        itemCount: Int = 0,
    ): LogExportScopePreview {
        val includedSource = when {
            source == LogConsoleSource.IMAGE_GENERATION && selectedImageSession != null ->
                "图片生成任务：${selectedImageSession.title} (${selectedImageSession.taskId.take(8)})"
            source == LogConsoleSource.IMAGE_GENERATION ->
                "图片生成（共 $itemCount 个任务摘要与时间线）"
            source == LogConsoleSource.READER_CRASH ->
                "阅读崩溃（共 $itemCount 份崩溃转储文件）"
            else ->
                "${source.label}（完整来源日志快照）"
        }
        val includedFields = when (source) {
            LogConsoleSource.IMAGE_GENERATION -> listOf(
                "任务编号、开始时间、终态状态与节点数",
                "脱敏后的节点进度与错误/告警事件",
            )
            LogConsoleSource.READER_CRASH -> listOf(
                "阅读崩溃转储文件名与时间戳",
                "脱敏后的异常堆栈信息",
            )
            else -> listOf(
                "时间戳、日志级别与模块名称",
                "脱敏后的运行诊断与异常堆栈正文",
            )
        }
        val excludedSensitiveItems = listOf(
            "Authorization / Bearer / API Key / Cookie 与命令行密钥参数",
            "私有提示词参数、工作流原稿与个人存储绝对路径",
            "无痕网页内容与未主动选中的实时会话数据",
        )
        return LogExportScopePreview(
            title = "导出${source.label}日志",
            includedSource = includedSource,
            includedFields = includedFields,
            excludedSensitiveItems = excludedSensitiveItems,
            summary = "导出仅包含当前所选来源，并自动执行敏感信息脱敏。公开分享前仍请人工复核。",
        )
    }

    suspend fun exportLogs(context: Context): LogcatExportResult = exportSnapshot(context, false)
    suspend fun exportExtensionLogs(context: Context): LogcatExportResult = exportSnapshot(context, true)
    suspend fun exportReaderLogs(context: Context): LogcatExportResult =
        exportDirectoryFiles(context, readerLogsDir(context), "reader_log")
    suspend fun exportReaderCrashLogs(context: Context): LogcatExportResult =
        exportDirectoryFiles(context, readerCrashDir(context), "reader_crash")

    internal suspend fun exportImageGenerationLogs(
        context: Context,
        selectedSession: ImageGenerationLogSession? = null,
    ): LogcatExportResult = withContext(Dispatchers.IO) {
        try {
            val dir = imageGenerationLogsDir(context)
            val sessions = if (selectedSession != null) {
                listOf(selectedSession)
            } else {
                readImageGenerationLogSessions(dir)
            }
            if (sessions.isEmpty()) {
                return@withContext LogcatExportResult(
                    message = context.getString(R.string.logcat_no_logs_to_save),
                    success = false,
                )
            }
            val canonicalDir = dir.canonicalFile
            val operationContext = currentCoroutineContext()
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "kiyori_image_generation_log_$timestamp.txt"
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
                        writer.appendLine("来源：图片生成（脱敏导出，已隐藏工作流与提示词参数）")
                        writer.appendLine("任务数量：${sessions.size}")
                        writer.appendLine("===================================")
                        writer.appendLine()
                        sessions.forEach { session ->
                            operationContext.ensureActive()
                            val target = File(session.path).canonicalFile
                            if (target.parentFile != canonicalDir || !target.isFile) return@forEach
                            writer.appendLine("----- 任务 ${session.taskId} | ${redactSensitiveLogText(session.title)} -----")
                            writer.appendLine("时间：${session.timestamp} | 状态：${session.status} | 节点数：${session.nodeCount}")
                            val entries = readImageGenerationLogEntries(
                                file = target,
                                includeParameters = false,
                                redact = ::redactSensitiveLogText,
                            )
                            entries.forEach { entry ->
                                operationContext.ensureActive()
                                val levelTag = when {
                                    entry.isError -> "[ERROR]"
                                    entry.isWarning -> "[WARN]"
                                    else -> "[INFO]"
                                }
                                val nodeSuffix = if (entry.node.isNotBlank()) " (${entry.node})" else ""
                                writer.appendLine("${entry.time} $levelTag ${entry.source}$nodeSuffix: ${entry.message}")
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
            AppLogger.e("LogcatExportHelper", "Failed to export image generation logs", e)
            LogcatExportResult(
                message = context.getString(
                    R.string.logcat_save_failed,
                    e.message ?: context.getString(R.string.logcat_unknown_error),
                ),
                success = false,
            )
        }
    }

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
                                        writer.appendLine(redactSensitiveLogText(line))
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
                    writer.appendLine(redactSensitiveLogText(line))
                }
            }
        }
    }

}
