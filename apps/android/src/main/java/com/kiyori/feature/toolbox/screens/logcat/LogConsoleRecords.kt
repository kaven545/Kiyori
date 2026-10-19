package com.kiyori.feature.toolbox.screens.logcat

internal enum class LogConsoleSource(val label: String) { APPLICATION("应用模块"), EXTENSIONS("扩展脚本") }
internal data class LogConsoleRecord(val time: String, val level: String, val module: String, val text: String)
private val applicationHeader = Regex("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}) ([VDIWEAF?])/([^:]+):? ?(.*)$")
private val packageHeader = Regex("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}) ([VDIWEAF?])/ToolPkg (.*)$")
private val packageIdentity = Regex("\\[PKG:([^]]+)]")

/** 堆栈/多行正文归入前一条记录，级别和模块筛选不能割裂异常证据。 */
internal fun parseLogConsoleRecords(lines: List<String>): List<LogConsoleRecord> = buildList {
    var current: LogConsoleRecord? = null
    for (line in lines) {
        val pkg = packageHeader.matchEntire(line)
        val app = if (pkg == null) applicationHeader.matchEntire(line) else null
        if (pkg != null || app != null) {
            current?.let(::add)
            current = if (pkg != null) LogConsoleRecord(pkg.groupValues[1], pkg.groupValues[2],
                packageIdentity.find(pkg.groupValues[3])?.groupValues?.get(1) ?: "ToolPkg", line)
            else requireNotNull(app).let { LogConsoleRecord(it.groupValues[1], it.groupValues[2], it.groupValues[3], line) }
        } else current = current?.let { it.copy(text = it.text + "\n" + line) }
            ?: LogConsoleRecord("", "?", "未分类", line)
    }
    current?.let(::add)
}

internal fun filterLogConsoleRecords(records: List<LogConsoleRecord>, query: String, module: String?, minimum: String): List<LogConsoleRecord> {
    val rank = "VDIWEAF"
    val required = rank.indexOf(minimum).coerceAtLeast(0)
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    return records.filter { record ->
        (module == null || record.module == module) &&
            (minimum == "全部" || rank.indexOf(record.level) >= required) &&
            words.all { record.text.contains(it, ignoreCase = true) }
    }
}
