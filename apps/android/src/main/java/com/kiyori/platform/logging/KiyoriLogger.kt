package com.kiyori.platform.logging

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kiyori.platform.android.ApplicationContextAccess
import com.kiyori.platform.lifecycle.ApplicationStartupTime
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.regex.Pattern
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kiyori 进程内唯一的系统日志、应用日志文件与 ToolPkg package log 写入 owner。
 *
 * 写入状态集中在此对象，旧 Operit FQCN 只保留无状态委派，以免同一条日志进入两套 executor
 * 或两个文件引用。Provider 早于 Application 初始化时可先绑定内部日志目录；公开目录的计算
 * 仍由现有路径 owner 提供，M-05B 不复制目录规则，也不持有第二份 Android Context。
 */
object KiyoriLogger {

    const val VERBOSE: Int = Log.VERBOSE
    const val DEBUG: Int = Log.DEBUG
    const val INFO: Int = Log.INFO
    const val WARN: Int = Log.WARN
    const val ERROR: Int = Log.ERROR
    const val ASSERT: Int = Log.ASSERT

    private const val LOG_DIR_NAME = "logs"
    private const val LOG_FILE_NAME = KiyoriLogFileMigration.ACTIVE_FILE_NAME
    private const val LEGACY_LOG_FILE_NAME = KiyoriLogFileMigration.LEGACY_FILE_NAME
    private const val PACKAGE_LOG_ENABLED_KEY = "package_logging_enabled"
    private const val TOOLPKG_LOG_TAG = "ToolPkg"
    private const val MAX_LOG_MESSAGE_CHARS = 12_000
    private const val MAX_LOG_THROWABLE_CHARS = 24_000
    private const val MAX_PENDING_LOG_ENTRIES = 2_048

    private data class PendingLogEntry(
        val timestampMs: Long,
        val priority: Int,
        val tag: String,
        val normalizedMessage: String,
        val throwableText: String?,
    )

    private val pendingLock = Any()
    private val pendingEntries = ArrayDeque<PendingLogEntry>(64)
    private var drainScheduled = false
    private var droppedPendingCount = 0L

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val startupFileDateFormat = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
    private val packageIdRegexes =
        listOf(
            Pattern.compile("""\btoolPkgId=([A-Za-z0-9._:-]+)\b"""),
            Pattern.compile("""\bpackage(?:/subpackage)?=([A-Za-z0-9._:-]+)\b"""),
            Pattern.compile("""\bcontainer=([A-Za-z0-9._:-]+)\b"""),
            Pattern.compile("""\btarget=([A-Za-z0-9._:-]+)\b"""),
        )
    private val scriptRegexes =
        listOf(
            Pattern.compile("""\bscript=([^\s,]+)"""),
            Pattern.compile("""\bpath=([^\s,]+)"""),
            Pattern.compile("""\bscreen=([^\s,]+)"""),
            Pattern.compile("""\bfunction=([A-Za-z0-9_.$:-]+)\b"""),
        )
    private val pluginRegexes =
        listOf(
            Pattern.compile("""\bplugin=([A-Za-z0-9._:-]+)\b"""),
            Pattern.compile("""\bpluginId=([A-Za-z0-9._:-]+)\b"""),
            Pattern.compile("""\bhookId=([A-Za-z0-9._:-]+)\b"""),
        )

    /**
     * 关闭时只停止文件写入；所有系统 [Log] 调用与返回值保持不变。
     */
    @Volatile
    var enableFileLogging: Boolean = true

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var packageLogFile: File? = null

    @Volatile
    private var boundFilesDir: File? = null

    @Volatile
    private var packageLogRootProvider: (() -> File)? = null

    private var packageLogPreferences: SharedPreferences? = null
    private val mutablePackageLoggingEnabled = MutableStateFlow(false)
    val packageLoggingEnabled = mutablePackageLoggingEnabled.asStateFlow()

    private val fileLogExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "KiyoriAppLogger").apply {
                isDaemon = true
            }
        }

    @JvmStatic
    @Synchronized
    fun bindContext(
        context: Context,
        packageLogRootProvider: () -> File,
    ) {
        if (boundFilesDir == null) {
            boundFilesDir = context.applicationContext.filesDir
        }
        if (this.packageLogRootProvider == null) {
            this.packageLogRootProvider = packageLogRootProvider
        }
        if (packageLogPreferences == null) {
            val preferences = context.applicationContext.getSharedPreferences("kiyori_diagnostics", Context.MODE_PRIVATE)
            packageLogPreferences = preferences
            mutablePackageLoggingEnabled.value = preferences.getBoolean(PACKAGE_LOG_ENABLED_KEY, false)
        }
    }

    /** 配置和写入排在同一队列；关闭成功返回后，已排队日志也不会继续写公共副本。 */
    suspend fun setPackageLoggingEnabled(enabled: Boolean) = awaitLogFileOperation(fileLogExecutor) {
        drainPendingLogsSync()
        val preferences = requireNotNull(packageLogPreferences) { "Logger is not initialized" }
        if (!preferences.edit().putBoolean(PACKAGE_LOG_ENABLED_KEY, enabled).commit()) {
            // SharedPreferences 提交失败也可能已更改内存值；恢复失败必须明确报告未知磁盘状态。
            val restored = preferences.edit()
                .putBoolean(PACKAGE_LOG_ENABLED_KEY, mutablePackageLoggingEnabled.value).commit()
            throw IOException(if (restored) "扩展日志设置保存失败，已恢复原设置，请重试"
                else "扩展日志设置及恢复均失败，磁盘状态未确认，请重试")
        }
        mutablePackageLoggingEnabled.value = enabled
        packageLogFile = null
    }

    @JvmStatic
    fun v(tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(VERBOSE, tag, safe, null)
        return Log.v(tag, safe)
    }

    @JvmStatic
    fun v(tag: String, msg: String, tr: Throwable): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(VERBOSE, tag, safe, tr)
        return Log.v(tag, systemLogMessage(safe, tr))
    }

    @JvmStatic
    fun d(tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(DEBUG, tag, safe, null)
        return Log.d(tag, safe)
    }

    @JvmStatic
    fun d(tag: String, msg: String, tr: Throwable): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(DEBUG, tag, safe, tr)
        return Log.d(tag, systemLogMessage(safe, tr))
    }

    @JvmStatic
    fun i(tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(INFO, tag, safe, null)
        return Log.i(tag, safe)
    }

    @JvmStatic
    fun i(tag: String, msg: String, tr: Throwable): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(INFO, tag, safe, tr)
        return Log.i(tag, systemLogMessage(safe, tr))
    }

    @JvmStatic
    fun w(tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(WARN, tag, safe, null)
        return Log.w(tag, safe)
    }

    @JvmStatic
    fun w(tag: String, msg: String, tr: Throwable): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(WARN, tag, safe, tr)
        return Log.w(tag, systemLogMessage(safe, tr))
    }

    @JvmStatic
    fun w(tag: String, tr: Throwable): Int {
        writeToFile(WARN, tag, "", tr)
        return Log.w(tag, getStackTraceString(tr))
    }

    @JvmStatic
    fun e(tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(ERROR, tag, safe, null)
        return Log.e(tag, safe)
    }

    @JvmStatic
    fun e(tag: String, msg: String, tr: Throwable): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(ERROR, tag, safe, tr)
        return Log.e(tag, systemLogMessage(safe, tr))
    }

    @JvmStatic
    fun wtf(tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(ASSERT, tag, safe, null)
        return Log.wtf(tag, safe)
    }

    @JvmStatic
    fun wtf(tag: String, msg: String, tr: Throwable): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(ASSERT, tag, safe, tr)
        return Log.wtf(tag, systemLogMessage(safe, tr))
    }

    @JvmStatic
    fun wtf(tag: String, tr: Throwable): Int {
        writeToFile(ASSERT, tag, "", tr)
        return Log.wtf(tag, getStackTraceString(tr))
    }

    @JvmStatic
    fun isLoggable(tag: String, level: Int): Boolean = Log.isLoggable(tag, level)

    @JvmStatic
    fun println(priority: Int, tag: String, msg: String): Int {
        val safe = KiyoriLogRedactor.redact(msg)
        writeToFile(priority, tag, safe, null)
        return Log.println(priority, tag, safe)
    }

    @JvmStatic
    fun getStackTraceString(tr: Throwable): String =
        KiyoriLogRedactor.redact(KiyoriLogTextFormatter.format(tr, MAX_LOG_THROWABLE_CHARS))

    // Android 的 Throwable 重载会自行打印原始 message/cause/suppressed，绕过消息脱敏。
    // 两种日志出口复用同一有界格式化器，保留诊断栈，但不把原始异常交给 Logcat。
    private fun systemLogMessage(safeMessage: String, tr: Throwable): String =
        "$safeMessage\n${getStackTraceString(tr)}"

    @JvmStatic
    fun getLogFile(): File? = resolveLogFile()

    /** 排在已有写入之后读取有界尾部；调用方过滤自己的事件，不复制整个应用日志。 */
    suspend fun readApplicationLogTail(maximumBytes: Int = 1024 * 1024): String = awaitLogFileOperation(fileLogExecutor) {
        require(maximumBytes in 1..2 * 1024 * 1024)
        drainPendingLogsSync()
        val file = resolveLogFile()
        if (file == null) "" else withApplicationLogLock(file) { readApplicationLogTailFile(file, maximumBytes) }
    }

    /** 倒序读取最新扩展日志的有界尾部，避免预览时把全部扩展日志整份复制到临时文件。 */
    suspend fun readExtensionLogTail(maximumBytes: Int = 128 * 1024): String = awaitLogFileOperation(fileLogExecutor) {
        require(maximumBytes in 1..2 * 1024 * 1024)
        drainPendingLogsSync()
        val root = requireNotNull(packageLogRootProvider) { "Logger is not initialized" }.invoke()
        val files = KiyoriPackageLogFiles.managedFiles(root)
        if (files.isEmpty()) return@awaitLogFileOperation ""
        var remaining = maximumBytes
        val chunks = ArrayDeque<String>()
        for (index in files.indices.reversed()) {
            if (remaining <= 0) break
            val file = files[index]
            val part = readApplicationLogTailFile(file, remaining)
            if (part.isNotEmpty()) {
                chunks.addFirst(part)
                remaining -= part.toByteArray(Charsets.UTF_8).size
            }
        }
        chunks.joinToString("\n")
    }

    /** 用户操作与已排队写入有明确先后；启动时的容错重置不作为UI清除结果。 */
    suspend fun clearApplicationLog() = awaitLogFileOperation(fileLogExecutor) {
        drainPendingLogsSync()
        val file = requireNotNull(resolveLogFile()) { "Application log is unavailable" }
        withApplicationLogLock(file) { clearApplicationLogFile(file) }
        logFile = null
    }

    suspend fun clearAnimaDiagnosticLog() = awaitLogFileOperation(fileLogExecutor) {
        drainPendingLogsSync()
        val file = requireNotNull(resolveLogFile()) { "Application log is unavailable" }
        withApplicationLogLock(file) { clearAnimaDiagnosticLogFile(file) }
    }

    /** 快照完成后再交给导出端，公开文件写入不会长时间占住日志队列。 */
    suspend fun copyApplicationLogSnapshot(destination: File): Boolean = awaitLogFileOperation(fileLogExecutor) {
        drainPendingLogsSync()
        val file = requireNotNull(resolveLogFile()) { "Application log is unavailable" }
        withApplicationLogLock(file) { copyApplicationLogFile(file, destination) }
    }

    /** 读取/清理都排入原日志队列；只处理 owner 命名的普通文件，不跟随链接。 */
    suspend fun copyExtensionLogSnapshot(destination: File): Boolean = awaitLogFileOperation(fileLogExecutor) {
        drainPendingLogsSync()
        val root = requireNotNull(packageLogRootProvider) { "Logger is not initialized" }.invoke()
        val files = KiyoriPackageLogFiles.managedFiles(root)
        destination.outputStream().use { output ->
            files.forEach { file -> file.inputStream().use { it.copyTo(output) }; output.write(10) }
        }
        files.isNotEmpty()
    }

    suspend fun clearExtensionLogs() = awaitLogFileOperation(fileLogExecutor) {
        drainPendingLogsSync()
        val root = requireNotNull(packageLogRootProvider) { "Logger is not initialized" }.invoke()
        KiyoriPackageLogFiles.managedFiles(root).forEach { java.nio.file.Files.delete(it.toPath()) }
        packageLogFile = null
    }

    @JvmStatic
    fun resetLogFile() {
        try {
            val appContext: Context = ApplicationContextAccess.current
            val dir = File(appContext.filesDir, LOG_DIR_NAME)
            require(dir.mkdirs() || dir.isDirectory) { "Application log directory is unavailable" }
            val file = File(dir, LOG_FILE_NAME)
            val legacyFile = File(dir, LEGACY_LOG_FILE_NAME)
            withApplicationLogLock(file) {
                if (legacyFile.exists()) {
                    // 首次升级保留经迁移核对的内容；后续冷启动沿用原会话重置行为。
                    KiyoriLogFileMigration.migrate(dir)
                } else if (file.exists()) {
                    file.delete()
                }
            }
            logFile = null
            packageLogFile = null
        } catch (_: Throwable) {
            // 启动阶段的日志清理不得阻断 Application 初始化。
        }
    }

    private fun resolveLogFile(): File? {
        val existing = logFile
        if (existing != null) {
            return existing
        }

        return try {
            val filesDir = resolveFilesDir() ?: return null
            val dir = File(filesDir, LOG_DIR_NAME)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            val file = File(dir, LOG_FILE_NAME)
            // 迁移也会原子替换活动文件，必须与子进程追加、用户清理使用同一个锁。
            withApplicationLogLock(file) { KiyoriLogFileMigration.resolve(dir) }
            file.also { file ->
                logFile = file
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolvePackageLogFile(): File? {
        val existing = packageLogFile
        if (existing != null) {
            return existing
        }

        return try {
            resolveFilesDir() ?: return null
            val rootProvider = packageLogRootProvider ?: return null
            val dir = rootProvider()
            val startupMs =
                ApplicationStartupTime.epochMillis.takeIf { it > 0L }
                    ?: System.currentTimeMillis()
            val fileName = startupFileDateFormat.format(Date(startupMs)) + ".log"
            File(dir, fileName).also { file ->
                packageLogFile = file
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveFilesDir(): File? =
        try {
            ApplicationContextAccess.current.filesDir
        } catch (_: Throwable) {
            boundFilesDir
        }

    private fun writeToFile(
        priority: Int,
        tag: String,
        msg: String,
        tr: Throwable?,
    ) {
        if (!enableFileLogging) {
            return
        }
        // 入队前先按上限截断超大消息并格式化异常，防止无界大字符串滞留在排队队列中。
        val entry = PendingLogEntry(
            timestampMs = System.currentTimeMillis(),
            priority = priority,
            tag = tag,
            normalizedMessage = normalizeLogMessage(msg),
            throwableText = tr?.let {
                KiyoriLogRedactor.redact(KiyoriLogTextFormatter.format(it, MAX_LOG_THROWABLE_CHARS))
            },
        )
        val shouldSchedule: Boolean
        synchronized(pendingLock) {
            if (pendingEntries.size >= MAX_PENDING_LOG_ENTRIES) {
                if (priority < WARN) {
                    droppedPendingCount++
                    return
                }
                // 高优先级告警/错误优先保留：先淘汰队列中最早的低优先级条目。
                val lowIdx = pendingEntries.indexOfFirst { it.priority < WARN }
                if (lowIdx >= 0) {
                    pendingEntries.removeAt(lowIdx)
                } else {
                    pendingEntries.removeFirst()
                }
                droppedPendingCount++
            }
            pendingEntries.addLast(entry)
            shouldSchedule = !drainScheduled
            if (shouldSchedule) {
                drainScheduled = true
            }
        }
        if (shouldSchedule) {
            try {
                fileLogExecutor.execute { drainPendingLogsSync() }
            } catch (_: RejectedExecutionException) {
                synchronized(pendingLock) { drainScheduled = false }
            }
        }
    }

    /** 将队列中累积的日志合并为单次跨进程锁与单次 FileWriter 追加，显著降低高并发日志 IO/争锁开销。 */
    private fun drainPendingLogsSync() {
        while (true) {
            val batch: List<PendingLogEntry>
            val dropped: Long
            synchronized(pendingLock) {
                if (pendingEntries.isEmpty() && droppedPendingCount == 0L) {
                    drainScheduled = false
                    return
                }
                batch = ArrayList(pendingEntries)
                pendingEntries.clear()
                dropped = droppedPendingCount
                droppedPendingCount = 0L
            }
            if (!enableFileLogging) {
                continue
            }
            val file = resolveLogFile() ?: continue
            val appBuffer = StringBuilder(batch.size * 96 + 128)
            val packageBuffer = if (packageLoggingEnabled.value) StringBuilder() else null

            if (dropped > 0L) {
                val time = dateFormat.format(Date())
                appBuffer.append(time)
                    .append(" W/KiyoriLogger: 日志写入队列达到上限(")
                    .append(MAX_PENDING_LOG_ENTRIES)
                    .append(")，已丢弃 ")
                    .append(dropped)
                    .append(" 条低优先级日志\n")
            }

            for (entry in batch) {
                val time = dateFormat.format(Date(entry.timestampMs))
                val levelChar =
                    when (entry.priority) {
                        VERBOSE -> 'V'
                        DEBUG -> 'D'
                        INFO -> 'I'
                        WARN -> 'W'
                        ERROR -> 'E'
                        ASSERT -> 'A'
                        else -> '?'
                    }
                appBuffer.append(time)
                    .append(' ')
                    .append(levelChar)
                    .append('/')
                    .append(entry.tag)
                    .append(": ")
                    .append(entry.normalizedMessage)
                if (entry.throwableText != null) {
                    appBuffer.append('\n').append(entry.throwableText)
                }
                appBuffer.append('\n')

                if (packageBuffer != null && shouldMirrorToPackageLog(entry.tag, entry.normalizedMessage)) {
                    appendPackageLogLine(
                        builder = packageBuffer,
                        msg = entry.normalizedMessage,
                        throwableText = entry.throwableText,
                        time = time,
                        levelChar = levelChar,
                    )
                }
            }

            if (appBuffer.isNotEmpty()) {
                try {
                    withApplicationLogLock(file) {
                        FileWriter(file, true).use { writer -> writer.write(appBuffer.toString()) }
                    }
                } catch (_: IOException) {
                    // 文件写入失败不能递归调用 logger，否则会形成无限日志链。
                }
            }

            if (packageBuffer != null && packageBuffer.isNotEmpty()) {
                val pkgFile = resolvePackageLogFile()
                if (pkgFile != null) {
                    try {
                        packageLogFile = KiyoriPackageLogFiles.append(pkgFile, packageBuffer.toString())
                    } catch (failure: Exception) {
                        // 不能递归调用本 logger；系统日志保留失败事实，不改写到其他目录。
                        Log.e("KiyoriLogger", systemLogMessage("Cannot write package diagnostics", failure))
                    }
                }
            }
        }
    }

    private fun appendPackageLogLine(
        builder: StringBuilder,
        msg: String,
        throwableText: String?,
        time: String,
        levelChar: Char,
    ) {
        val packageId = extractFirstMatch(msg, packageIdRegexes)
        val scriptId = extractFirstMatch(msg, scriptRegexes)
        val pluginId = extractFirstMatch(msg, pluginRegexes)

        builder
            .append(time)
            .append(" ")
            .append(levelChar)
            .append("/")
            .append(TOOLPKG_LOG_TAG)
            .append(" ")

        if (!packageId.isNullOrBlank()) {
            builder.append("[PKG:").append(packageId).append("]")
        }
        if (!scriptId.isNullOrBlank()) {
            builder.append("[SCRIPT:").append(scriptId).append("]")
        }
        if (!pluginId.isNullOrBlank()) {
            builder.append("[PLUGIN:").append(pluginId).append("]")
        }
        if (builder.isNotEmpty() && builder[builder.length - 1] != ' ') {
            builder.append(" ")
        }
        builder.append(msg)
        if (throwableText != null) {
            builder.append("\n").append(throwableText)
        }
        builder.append('\n')
    }

    private fun shouldMirrorToPackageLog(
        tag: String,
        @Suppress("UNUSED_PARAMETER") msg: String,
    ): Boolean = tag.equals(TOOLPKG_LOG_TAG, ignoreCase = true)

    private fun normalizeLogMessage(msg: String): String =
        KiyoriLogTextFormatter.truncateText(KiyoriLogRedactor.redact(msg), MAX_LOG_MESSAGE_CHARS)

    private fun extractFirstMatch(
        text: String,
        patterns: List<Pattern>,
    ): String? {
        for (pattern in patterns) {
            val matcher = pattern.matcher(text)
            if (matcher.find()) {
                val value = matcher.group(1)?.trim().orEmpty()
                if (value.isNotEmpty()) {
                    return value
                }
            }
        }
        return null
    }
}
