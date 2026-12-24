package com.kiyori.platform.engines.acp

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/**
 * Preserves exact JSON-RPC 2.0 ID wire type (integer vs string) so responses never silently
 * coerce numeric IDs into strings or vice versa.
 */
sealed class AcpRpcId {
    abstract val canonicalKey: String
    abstract fun putInto(obj: JSONObject, field: String = "id"): JSONObject

    data class IntId(val value: Long) : AcpRpcId() {
        override val canonicalKey: String = "n:$value"
        override fun putInto(obj: JSONObject, field: String): JSONObject = obj.put(field, value)
    }

    data class StringId(val value: String) : AcpRpcId() {
        override val canonicalKey: String = "s:$value"
        override fun putInto(obj: JSONObject, field: String): JSONObject = obj.put(field, value)
    }

    companion object {
        fun fromJson(obj: JSONObject, field: String = "id"): AcpRpcId? {
            if (!obj.has(field) || obj.isNull(field)) return null
            return when (val raw = obj.opt(field)) {
                is Number -> IntId(raw.toLong())
                is String -> StringId(raw)
                else -> null
            }
        }
    }
}

class AcpFrameTooLargeException(val limitBytes: Int) : IOException("ACP_FRAME_EXCEEDS_$limitBytes")

/**
 * Bounded newline-delimited JSON-RPC 2.0 transport for ACP v1 over stdio pipes.
 *
 * Guarantees:
 * - Enforces [maxFrameBytes] (default 4 MiB) fail-closed before materializing Strings.
 * - Synchronized flush on write; never writes partial frames.
 * - Captures bounded, sanitized stderr lines for diagnostics without leaking tokens.
 */
class AcpStdioTransport(
    private val input: InputStream,
    private val output: OutputStream,
    private val maxFrameBytes: Int = DEFAULT_MAX_FRAME_BYTES,
) : Closeable {
    private val buffer = ByteArray(16 * 1024)
    private var offset = 0
    private var limit = 0
    private val writeLock = Any()
    private val closed = AtomicBoolean(false)
    private val stderrLines = ArrayDeque<String>()

    fun recordStderrLine(rawLine: String) {
        val sanitized = sanitizeStderr(rawLine)
        synchronized(stderrLines) {
            if (stderrLines.size >= MAX_STDERR_LINES) stderrLines.removeFirst()
            stderrLines.addLast(sanitized)
        }
    }

    fun recentStderr(): List<String> = synchronized(stderrLines) { stderrLines.toList() }

    /**
     * Reads the next newline-delimited JSON frame. Returns null on clean EOF.
     * Throws [AcpFrameTooLargeException] if a single frame exceeds [maxFrameBytes].
     */
    @Throws(IOException::class)
    fun readMessage(): JSONObject? {
        // Keep bytes after LF for the next frame. Per-byte synchronized reads
        // and writes stalled the only ACP reader on large tool/image payloads.
        val frame = ByteArrayOutputStream(256)
        while (true) {
            if (offset == limit) {
                val count = input.read(buffer)
                if (count < 0) {
                    val text = frame.toString(Charsets.UTF_8.name()).trim()
                    return if (text.isEmpty()) null else JSONObject(text)
                }
                offset = 0
                limit = count
            }
            val start = offset
            while (offset < limit && buffer[offset] != '\n'.code.toByte() && buffer[offset] != '\r'.code.toByte()) {
                offset++
            }
            val size = offset - start
            if (size > maxFrameBytes - frame.size()) throw AcpFrameTooLargeException(maxFrameBytes)
            frame.write(buffer, start, size)
            if (offset == limit || buffer[offset++] == '\r'.code.toByte()) continue
            val text = frame.toString(Charsets.UTF_8.name()).trim()
            if (text.isNotEmpty()) return JSONObject(text)
            frame.reset()
        }
    }

    @Throws(IOException::class)
    fun writeMessage(message: JSONObject) {
        val encoded = (message.toString() + "\n").toByteArray(Charsets.UTF_8)
        if (encoded.size > maxFrameBytes) {
            throw AcpFrameTooLargeException(maxFrameBytes)
        }
        synchronized(writeLock) {
            if (closed.get()) throw IOException("ACP_TRANSPORT_CLOSED")
            output.write(encoded)
            output.flush()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { output.close() }
        runCatching { input.close() }
    }

    companion object {
        const val DEFAULT_MAX_FRAME_BYTES: Int = 4 * 1024 * 1024
        private const val MAX_STDERR_LINES: Int = 64

        internal fun sanitizeStderr(line: String): String =
            line.replace(Regex("(Bearer\\s+)[A-Za-z0-9._~+/=-]+", RegexOption.IGNORE_CASE), "$1[REDACTED]")
                .replace(Regex("(sk-[A-Za-z0-9_-]{8,})"), "[REDACTED_KEY]")
                .take(300)
    }
}
