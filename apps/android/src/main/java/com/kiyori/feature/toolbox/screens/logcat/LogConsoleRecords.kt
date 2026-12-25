package com.kiyori.feature.toolbox.screens.logcat

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

internal enum class LogConsoleSource(val label: String) {
    APPLICATION("应用"),
    EXTENSIONS("扩展"),
    READER("阅读"),
    READER_CRASH("阅读崩溃"),
    IMAGE_GENERATION("图片生成"),
}

internal data class LogConsoleRecord(
    val time: String,
    val level: String,
    val module: String,
    val text: String,
)

internal data class ReaderCrashLogItem(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long,
)

internal data class ImageGenerationLogSession(
    val taskId: String,
    val title: String,
    val timestamp: String,
    val status: String,
    val nodeCount: Int,
    val entryCount: Int,
    val errorCount: Int,
    val bytes: Long,
    val lastModified: Long,
    val isRunning: Boolean,
    val redactedSummary: String,
    val path: String,
)

internal data class ImageGenerationLogEntry(
    val sequence: Long,
    val time: String,
    val source: String,
    val node: String,
    val message: String,
    val isError: Boolean,
    val isWarning: Boolean,
)

internal data class ImageGenerationClearResult(
    val deletedCount: Int,
    val skippedActiveCount: Int,
    val failedCount: Int,
)

internal const val IMAGE_GENERATION_PROMPT_MASK =
    "[工作流与提示词参数已默认隐藏，避免泄露隐私内容]"

private val generationLogFilePattern = Regex("^[A-Za-z0-9._-]+\\.jsonl$")

internal fun readerExternalCacheDir(context: android.content.Context): File? =
    context.externalCacheDir?.let { File(it, "legado-md3") }

internal fun readerLogsDir(context: android.content.Context): File? =
    readerExternalCacheDir(context)?.let { File(it, "logs") }

internal fun readerCrashDir(context: android.content.Context): File? =
    readerExternalCacheDir(context)?.let { File(it, "crash") }

/** Nightmare 生图任务日志目录（仅由宿主日志中心只读检视，Nightmare 进程保留唯一写入权）。 */
internal fun imageGenerationLogsDir(context: android.content.Context): File =
    File(context.noBackupFilesDir, "nightmare/generation-logs")

internal fun readImageGenerationLogSessions(
    directory: File?,
    redact: (String) -> String = LogcatExportHelper::redactSensitiveLogText,
): List<ImageGenerationLogSession> {
    if (directory == null || !directory.isDirectory) return emptyList()
    return directory
        .listFiles { file -> file.isFile && generationLogFilePattern.matches(file.name) }
        .orEmpty()
        .sortedByDescending { it.lastModified() }
        .mapNotNull { file -> parseImageGenerationLogSession(file, redact) }
}

/**
 * 严格只读解析 Nightmare 生成日志 JSONL 会话摘要。
 * 默认对标题、节点与摘要执行脱敏，绝不将原始工作流 JSON 或提示词暴露到摘要中。
 */
internal fun parseImageGenerationLogSession(
    file: File,
    redact: (String) -> String = LogcatExportHelper::redactSensitiveLogText,
): ImageGenerationLogSession? {
    if (!file.isFile) return null
    val taskId = file.nameWithoutExtension
    var title = "图片生成任务"
    var timestamp = ""
    var terminalStatus: String? = null
    var hasTaskStart = false
    var entryCount = 0
    var errorCount = 0
    var latestNote = ""
    val distinctNodes = LinkedHashSet<String>()

    runCatching {
        file.useLines(Charsets.UTF_8) { lines ->
            lines.forEach { rawLine ->
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) return@forEach
                val json = try {
                    JSONObject(trimmed)
                } catch (_: JSONException) {
                    entryCount++
                    errorCount++
                    return@forEach
                }
                entryCount++
                val source = json.optString("source").trim()
                val time = json.optString("time").trim()
                val node = redact(json.optString("node").trim())
                val rawMessage = json.optString("message").trim()
                val isError = json.optBoolean("error", false)
                if (isError) errorCount++
                if (timestamp.isEmpty() && time.isNotEmpty()) {
                    timestamp = time
                }
                if (node.isNotEmpty()) {
                    distinctNodes += node
                }
                when (source) {
                    "任务" -> {
                        hasTaskStart = true
                        val cleanedTitle = redact(rawMessage.removePrefix("开始 · ").trim())
                        if (cleanedTitle.isNotEmpty()) {
                            title = cleanedTitle
                        }
                    }
                    "终态" -> {
                        val cleaned = redact(rawMessage)
                        terminalStatus = cleaned.substringBefore(" · ").trim().ifEmpty { "已结束" }
                        latestNote = cleaned
                    }
                    "参数" -> {
                        // 提示词与完整工作流参数不进入摘要，防止隐私内容泄露。
                    }
                    else -> {
                        if (rawMessage.isNotEmpty()) {
                            latestNote = redact(rawMessage)
                        }
                    }
                }
            }
        }
    }

    val isRunning = terminalStatus == null && (hasTaskStart || entryCount > 0)
    val resolvedStatus = when {
        terminalStatus != null -> terminalStatus!!
        isRunning -> "运行中"
        else -> "空记录"
    }
    val resolvedTimestamp = timestamp.ifEmpty {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(file.lastModified()))
    }
    val summaryParts = buildList {
        add(resolvedStatus)
        add("${distinctNodes.size} 节点")
        add("$entryCount 条事件")
        if (errorCount > 0) add("$errorCount 错误")
        if (latestNote.isNotEmpty() && !latestNote.equals(resolvedStatus, ignoreCase = true)) {
            add(latestNote.take(80))
        }
    }
    return ImageGenerationLogSession(
        taskId = taskId,
        title = title,
        timestamp = resolvedTimestamp,
        status = resolvedStatus,
        nodeCount = distinctNodes.size,
        entryCount = entryCount,
        errorCount = errorCount,
        bytes = file.length(),
        lastModified = file.lastModified(),
        isRunning = isRunning,
        redactedSummary = summaryParts.joinToString(" · "),
        path = file.absolutePath,
    )
}

/** 严格只读读取单次图片生成任务时间线；默认隐藏原始工作流/提示词参数。 */
internal fun readImageGenerationLogEntries(
    file: File,
    includeParameters: Boolean = false,
    redact: (String) -> String = LogcatExportHelper::redactSensitiveLogText,
): List<ImageGenerationLogEntry> {
    if (!file.isFile) return emptyList()
    val result = mutableListOf<ImageGenerationLogEntry>()
    file.useLines(Charsets.UTF_8) { lines ->
        lines.forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed
            val json = try {
                JSONObject(trimmed)
            } catch (_: JSONException) {
                result += ImageGenerationLogEntry(
                    sequence = -(index + 1L),
                    time = "时间未知",
                    source = "记录错误",
                    node = "",
                    message = "日志第 ${index + 1} 行不完整或损坏，已跳过该行。",
                    isError = true,
                    isWarning = false,
                )
                return@forEachIndexed
            }
            val source = json.optString("source").ifBlank { "事件" }
            val node = redact(json.optString("node").trim())
            val rawMessage = json.optString("message").trim()
            val displayMessage = if (source == "参数" && !includeParameters) {
                IMAGE_GENERATION_PROMPT_MASK
            } else {
                redact(rawMessage)
            }
            if (displayMessage.isNotBlank()) {
                result += ImageGenerationLogEntry(
                    sequence = json.optLong("sequence", index + 1L),
                    time = json.optString("time").trim(),
                    source = source,
                    node = node,
                    message = displayMessage,
                    isError = json.optBoolean("error", false),
                    isWarning = json.optBoolean("warning", false),
                )
            }
        }
    }
    return result
}

/**
 * 按范围清理已归档的图片生成日志，严格保护仍在运行中的任务（[ImageGenerationLogSession.isRunning]）。
 */
internal fun clearArchivedImageGenerationLogs(
    directory: File?,
    targetTaskId: String? = null,
    redact: (String) -> String = LogcatExportHelper::redactSensitiveLogText,
): ImageGenerationClearResult {
    if (directory == null || !directory.isDirectory) {
        return ImageGenerationClearResult(deletedCount = 0, skippedActiveCount = 0, failedCount = 0)
    }
    val canonicalDir = directory.canonicalFile
    val candidates = directory
        .listFiles { file -> file.isFile && generationLogFilePattern.matches(file.name) }
        .orEmpty()
        .filter { file ->
            targetTaskId == null || file.nameWithoutExtension == targetTaskId
        }
    var deleted = 0
    var skippedActive = 0
    var failed = 0
    for (file in candidates) {
        val canonicalFile = file.canonicalFile
        if (canonicalFile.parentFile != canonicalDir) continue
        val session = parseImageGenerationLogSession(canonicalFile, redact)
        if (session?.isRunning == true) {
            skippedActive++
            continue
        }
        if (canonicalFile.delete()) {
            deleted++
        } else {
            failed++
        }
    }
    return ImageGenerationClearResult(
        deletedCount = deleted,
        skippedActiveCount = skippedActive,
        failedCount = failed,
    )
}

private val applicationHeader =
    Regex("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}) ([VDIWEAF?])/([^:]+):? ?(.*)$")
private val packageHeader =
    Regex("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}) ([VDIWEAF?])/ToolPkg (.*)$")
private val readerLogHeader =
    Regex("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(?:\\.\\d{3})?)\\s+(?:\\[?([VDIWEAF])\\]?[/:\\s]+)?(?:([^:\\s]+):\\s*)?(.*)$")
private val packageIdentity = Regex("\\[PKG:([^]]+)]")

/** 堆栈/多行正文归入前一条记录，级别和模块筛选不能割裂异常证据。 */
internal fun parseLogConsoleRecords(lines: List<String>): List<LogConsoleRecord> = buildList {
    var current: LogConsoleRecord? = null
    for (line in lines) {
        val pkg = packageHeader.matchEntire(line)
        val app = if (pkg == null) applicationHeader.matchEntire(line) else null
        val reader = if (pkg == null && app == null) readerLogHeader.matchEntire(line) else null
        if (pkg != null || app != null) {
            current?.let(::add)
            current = if (pkg != null) {
                LogConsoleRecord(
                    pkg.groupValues[1],
                    pkg.groupValues[2],
                    packageIdentity.find(pkg.groupValues[3])?.groupValues?.get(1) ?: "ToolPkg",
                    line,
                )
            } else {
                requireNotNull(app).let {
                    LogConsoleRecord(it.groupValues[1], it.groupValues[2], it.groupValues[3], line)
                }
            }
        } else if (reader != null) {
            current?.let(::add)
            val inferredLevel = reader.groupValues[2].ifBlank {
                when {
                    line.contains("Exception", ignoreCase = true) ||
                        line.contains("Error", ignoreCase = true) ||
                        line.contains("失败") -> "E"
                    line.contains("Warn", ignoreCase = true) ||
                        line.contains("警告") -> "W"
                    else -> "I"
                }
            }
            val inferredModule = reader.groupValues[3].ifBlank { "Reader" }
            current = LogConsoleRecord(
                time = reader.groupValues[1],
                level = inferredLevel,
                module = inferredModule,
                text = line,
            )
        } else {
            current = current?.let { it.copy(text = it.text + "\n" + line) }
                ?: LogConsoleRecord("", "?", "未分类", line)
        }
    }
    current?.let(::add)
}

internal fun filterLogConsoleRecords(
    records: List<LogConsoleRecord>,
    query: String,
    module: String?,
    minimum: String,
): List<LogConsoleRecord> {
    val rank = "VDIWEAF"
    val required = rank.indexOf(minimum).coerceAtLeast(0)
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    return records.filter { record ->
        (module == null || record.module == module) &&
            (minimum == "全部" || rank.indexOf(record.level) >= required) &&
            words.all { record.text.contains(it, ignoreCase = true) }
    }
}
