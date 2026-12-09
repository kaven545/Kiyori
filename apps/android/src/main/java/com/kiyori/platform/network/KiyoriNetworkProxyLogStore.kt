package com.kiyori.platform.network

import java.net.URI
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class KiyoriNetworkProxyLogLevel {
    INFO,
    WARNING,
    ERROR,
}

internal fun isCancelledNetworkRequest(callCancelled: Boolean, error: IOException): Boolean =
    callCancelled && generateSequence<Throwable>(error) { it.cause }.take(8)
        .none { it is InterruptedIOException }

data class KiyoriNetworkProxyLogEntry(
    val id: Long,
    val timestampEpochMillis: Long,
    val level: KiyoriNetworkProxyLogLevel,
    val source: String,
    val message: String,
    /** Total occurrences, including the first event, inside the fixed one-second window. */
    val repeatCount: Int = 1,
    val lastTimestampEpochMillis: Long = timestampEpochMillis,
)

/** 仅持有日志窗口，由 LogStore 的锁保护；注入时钟以确定性验证窗口边界。 */
internal class KiyoriNetworkProxyLogBuffer(
    private val capacity: Int = 1_000,
    private val wallTimeMillis: () -> Long = System::currentTimeMillis,
    private val monotonicNanos: () -> Long = System::nanoTime,
) {
    private data class Record(
        val entry: KiyoriNetworkProxyLogEntry,
        val firstNanos: Long,
        val mergeKey: String?,
    )

    private val records = LinkedHashMap<Long, Record>()
    private var nextId = 1L
    var droppedEntryCount: Long = 0L
        private set
    val entries: List<KiyoriNetworkProxyLogEntry>
        get() = records.values.map { it.entry }

    init { require(capacity > 0) }

    fun append(level: KiyoriNetworkProxyLogLevel, source: String, message: String, mergeKey: String? = null) {
        val wallTime = wallTimeMillis()
        val nowNanos = monotonicNanos()
        // 从首次事件起计时，合并不会延长窗口；交错事件仍保持各自首次出现的位置。
        val previous = if (mergeKey == null) null else records.values.lastOrNull {
            it.mergeKey == mergeKey && it.entry.level == level && it.entry.source == source &&
                nowNanos - it.firstNanos in 0 until 1_000_000_000L &&
                it.entry.repeatCount < Int.MAX_VALUE
        }
        if (previous != null) {
            records[previous.entry.id] = previous.copy(
                entry = previous.entry.copy(
                    repeatCount = previous.entry.repeatCount + 1,
                    lastTimestampEpochMillis = wallTime,
                ),
            )
            return
        }
        val entry = KiyoriNetworkProxyLogEntry(nextId++, wallTime, level, source, message)
        records[entry.id] = Record(entry, nowNanos, mergeKey)
        if (records.size > capacity) {
            val iterator = records.entries.iterator()
            iterator.next()
            iterator.remove()
            droppedEntryCount++
        }
    }

    fun clear() {
        records.clear()
        droppedEntryCount = 0L
    }
}

internal fun KiyoriNetworkProxyLogEntry.exportLine(): String = buildString {
    append("${Instant.ofEpochMilli(timestampEpochMillis)} [${level.name}] [$source] $message")
    if (repeatCount > 1) {
        append(" repeatCount=$repeatCount lastSeen=${Instant.ofEpochMilli(lastTimestampEpochMillis)}")
    }
}

data class KiyoriNetworkProxyProcessContext(
    val processName: String,
    val processId: Int,
)

/**
 * Process-local diagnostic history for the single Kiyori proxy owner.
 *
 * Core output is useful only when its rejection reason survives, but the same line can contain
 * connection credentials or private paths. Every entry therefore passes one strict redaction
 * boundary before it reaches observable state, clipboard, or SAF export.
 */
object KiyoriNetworkProxyLogStore {
    private const val MAX_ENTRIES = 1_000
    private const val MAX_SOURCE_CHARS = 48
    private const val MAX_MESSAGE_CHARS = 1_000
    private const val MAX_RAW_MESSAGE_CHARS = 4_000

    private val lock = Any()
    private val buffer = KiyoriNetworkProxyLogBuffer(capacity = MAX_ENTRIES)
    private val mutableEntries = MutableStateFlow<List<KiyoriNetworkProxyLogEntry>>(emptyList())
    val entries: StateFlow<List<KiyoriNetworkProxyLogEntry>> = mutableEntries.asStateFlow()
    private val mutableDroppedEntryCount = MutableStateFlow(0L)
    val droppedEntryCount: StateFlow<Long> = mutableDroppedEntryCount.asStateFlow()
    private var processContext = KiyoriNetworkProxyProcessContext("unknown", 0)

    internal fun setProcessContext(processName: String, processId: Int) {
        val normalizedName =
            processName
                .replace(CONTROL_CHARACTERS, " ")
                .trim()
                .take(MAX_PROCESS_NAME_CHARS)
                .ifBlank { "unknown" }
        synchronized(lock) {
            processContext =
                KiyoriNetworkProxyProcessContext(
                    processName = normalizedName,
                    processId = processId.coerceAtLeast(0),
                )
        }
    }

    fun info(source: String, message: String) {
        append(KiyoriNetworkProxyLogLevel.INFO, source, message)
    }

    fun warning(source: String, message: String) {
        append(KiyoriNetworkProxyLogLevel.WARNING, source, message)
    }

    fun error(source: String, message: String) {
        append(KiyoriNetworkProxyLogLevel.ERROR, source, message)
    }

    internal fun requestFailure(callCancelled: Boolean, error: IOException, message: String) {
        append(
            // OkHttp 的 call timeout 也会取消 Call；超时仍是网络失败，不能一并降为取消。
            if (isCancelledNetworkRequest(callCancelled, error)) KiyoriNetworkProxyLogLevel.INFO else KiyoriNetworkProxyLogLevel.ERROR,
            "网络请求",
            message,
        )
    }

    internal fun core(source: String, message: String): String? =
        append(levelForCoreLine(message), source, message, mergeConsoleEvent = true)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            mutableDroppedEntryCount.value = 0L
            mutableEntries.value = emptyList()
        }
    }

    fun exportText(): String =
        synchronized(lock) {
            buildString {
                appendLine("Kiyori network proxy log")
                appendLine("Generated: ${Instant.now()}")
                appendLine("Scope: current application process; sensitive values are redacted")
                appendLine(
                    "Process: ${processContext.processName} pid=${processContext.processId}",
                )
                val entries = buffer.entries
                appendLine("Entries: ${entries.size} dropped=${buffer.droppedEntryCount}")
                appendLine()
                entries.forEach { appendLine(it.exportLine()) }
            }
        }

    internal fun redact(rawMessage: String): String =
        redactMessage(rawMessage.take(MAX_RAW_MESSAGE_CHARS)).take(MAX_MESSAGE_CHARS)

    private fun append(
        level: KiyoriNetworkProxyLogLevel,
        rawSource: String,
        rawMessage: String,
        mergeConsoleEvent: Boolean = false,
    ): String? {
        val source = rawSource.replace(CONTROL_CHARACTERS, " ").trim().take(MAX_SOURCE_CHARS)
        val message = redact(rawMessage)
        if (source.isEmpty() || message.isEmpty()) return null
        // 只合并核心控制台输出。HTTP/TLS 请求失败具有独立身份，不能因脱敏后相同而合并。
        // 指纹在脱敏前生成且不保存原文，避免不同私密路径或凭据被误认为同一个事件。
        val mergeKey = if (mergeConsoleEvent && rawMessage.length <= MAX_RAW_MESSAGE_CHARS) {
            consoleMergeKey(rawMessage)
        } else null
        synchronized(lock) {
            buffer.append(level, source, message, mergeKey)
            mutableDroppedEntryCount.value = buffer.droppedEntryCount
            mutableEntries.value = buffer.entries
        }
        return message
    }

    private fun redactMessage(rawMessage: String): String {
        var message = rawMessage.replace(CONTROL_CHARACTERS, " ").trim()
        message = PROXY_URI.replace(message, "[proxy-uri-redacted]")
        message = HTTP_URL.replace(message) { match ->
            val scheme = match.groups[1]?.value?.lowercase().orEmpty()
            val authority = match.groups[2]?.value.orEmpty()
            val host =
                runCatching { URI("$scheme://$authority").host }
                    .getOrNull()
                    ?.takeIf(String::isNotBlank)
                    ?: "host"
            "$scheme://$host/[redacted]"
        }
        message = BEARER.replace(message, "Bearer [redacted]")
        message = SECRET_ASSIGNMENT.replace(message) { match ->
            "${match.groups[1]?.value}${match.groups[2]?.value}[redacted]"
        }
        message = UUID.replace(message, "[uuid-redacted]")
        message = ANDROID_PRIVATE_PATH.replace(message, "[private-path]")
        message = WINDOWS_PRIVATE_PATH.replace(message, "[private-path]")
        message = LONG_CREDENTIAL.replace(message, "[credential-redacted]")
        return message.replace(REPEATED_WHITESPACE, " ").trim()
    }

    internal fun consoleMergeKey(line: String): String {
        val content = CORE_TIMESTAMP.replaceFirst(line.trim(), "")
        return MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    internal fun levelForCoreLine(line: String): KiyoriNetworkProxyLogLevel {
        val normalized = line.lowercase()
        // 核心的结构化级别优先，避免域名或正文中的 error/warn 污染分类。
        CORE_LEVEL.find(normalized)?.groupValues?.get(1)?.let { level ->
            return when (level) {
                "error", "fatal", "panic" -> KiyoriNetworkProxyLogLevel.ERROR
                "warn", "warning" -> KiyoriNetworkProxyLogLevel.WARNING
                else -> KiyoriNetworkProxyLogLevel.INFO
            }
        }
        if ("[kiyori relay]" in normalized) {
            RELAY_RESULT.find(normalized)?.groupValues?.get(1)?.let { result ->
                return when (result) {
                    "copy_complete", "closed" -> KiyoriNetworkProxyLogLevel.INFO
                    "unexpected_eof", "connection_reset", "broken_pipe", "deadline", "interrupted" ->
                        KiyoriNetworkProxyLogLevel.WARNING
                    else -> KiyoriNetworkProxyLogLevel.ERROR
                }
            }
        }
        return when {
            "error" in normalized || "fatal" in normalized || "failed" in normalized ->
                KiyoriNetworkProxyLogLevel.ERROR
            "warn" in normalized -> KiyoriNetworkProxyLogLevel.WARNING
            else -> KiyoriNetworkProxyLogLevel.INFO
        }
    }

    private const val MAX_PROCESS_NAME_CHARS = 96
    private val CORE_TIMESTAMP = Regex("^(?:time=\"[^\"]+\"\\s+|\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\s+)")
    private val CORE_LEVEL = Regex("(?:^|\\s)level=(info|debug|trace|warn|warning|error|fatal|panic)(?:\\s|$)")
    private val RELAY_RESULT = Regex("\\bresult=([a-z_]+)(?:\\s|$)")
    private val CONTROL_CHARACTERS = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F\\r\\n\\t]+")
    private val REPEATED_WHITESPACE = Regex(" {2,}")
    private val PROXY_URI =
        Regex("(?i)\\b(?:ss|ssr|vmess|vless|trojan|hysteria2?|tuic|wireguard)://\\S+")
    private val HTTP_URL =
        Regex("(?i)\\b(https?)://(?:[^@/\\s]+@)?([^/\\s?#]+)(?:[/?#][^\\s]*)?")
    private val BEARER = Regex("(?i)\\bBearer\\s+[^\\s,;]+")
    private val SECRET_ASSIGNMENT =
        Regex(
            "(?i)\\b(password|passwd|secret|token|authorization|uuid|private-key|public-key|short-id|psk)" +
                "(\\s*[:=]\\s*)(?:\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,}\\]]+)",
        )
    private val UUID =
        Regex("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\b")
    private val ANDROID_PRIVATE_PATH = Regex("/(?:data|storage|sdcard)/(?:[^\\s,;]+)")
    private val WINDOWS_PRIVATE_PATH = Regex("(?i)\\b[A-Z]:\\\\[^\\s,;]+")
    private val LONG_CREDENTIAL = Regex("(?i)\\b[A-Za-z0-9_+/-]{40,}={0,2}\\b")
}
