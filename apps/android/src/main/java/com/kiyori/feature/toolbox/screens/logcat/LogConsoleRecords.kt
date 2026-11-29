package com.kiyori.feature.toolbox.screens.logcat

import java.io.File

internal enum class LogConsoleSource(val label: String) {
    APPLICATION("应用"),
    EXTENSIONS("扩展"),
    READER("阅读"),
    READER_CRASH("崩溃"),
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

internal fun readerExternalCacheDir(context: android.content.Context): File? =
    context.externalCacheDir?.let { File(it, "legado-md3") }

internal fun readerLogsDir(context: android.content.Context): File? =
    readerExternalCacheDir(context)?.let { File(it, "logs") }

internal fun readerCrashDir(context: android.content.Context): File? =
    readerExternalCacheDir(context)?.let { File(it, "crash") }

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
