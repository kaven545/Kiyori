package com.kiyori.runtime.engines.codex

import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

sealed interface CodexInboundMessage {
    data class Response(val idKey: String, val result: JSONObject?, val error: JSONObject?) : CodexInboundMessage
    data class Notification(val method: String, val params: JSONObject) : CodexInboundMessage
    data class ServerRequest(val idKey: String, val rawId: Any, val method: String, val params: JSONObject) : CodexInboundMessage
}

class CodexRpcException(
    val code: Int,
    override val message: String,
) : Exception(message)

/**
 * Bidirectional, newline-delimited UTF-8 JSON-RPC-style peer for `codex app-server --listen stdio://`.
 *
 * Guarantees:
 * - Byte-buffered newline framing so multi-byte UTF-8 sequences split across `read()` calls never corrupt.
 * - 4 MiB cap by default. Only opted-in native image completions can use the larger inbound limit.
 * - Prioritized single writer coroutine so `turn/interrupt` and approval replies overtake ordinary RPCs.
 * - Read loop runs independently of UI/approval waits so approvals and terminal events are never deadlocked.
 */
class CodexRpcPeer(
    val hostEpoch: Long,
    private val input: InputStream,
    private val output: OutputStream,
    private val scope: CoroutineScope,
    private val maxFrameBytes: Int = AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES,
    private val onNotification: suspend (CodexInboundMessage.Notification) -> Unit,
    private val onServerRequest: suspend (CodexInboundMessage.ServerRequest) -> Unit,
    private val onDisconnected: suspend (Throwable?) -> Unit,
    private val allowImageResults: Boolean = false,
) : AutoCloseable {
    private enum class FrameCategory {
        CONTROL_HIGH,
        TOOL_REPLY_HIGH,
        REQUEST_NORMAL,
        NOTIFY_NORMAL,
    }

    private data class OutboundFrame(
        val seq: Long,
        val category: FrameCategory,
        val bytes: ByteArray,
        val flushed: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    private val nextId = AtomicLong(1L)
    private val nextFrameSeq = AtomicLong(1L)
    private val closed = AtomicBoolean(false)
    private val disconnectNotified = AtomicBoolean(false)
    private val pendingResponses = ConcurrentHashMap<String, CompletableDeferred<CodexInboundMessage.Response>>()
    private val highPriorityOutbound = Channel<OutboundFrame>(capacity = 64)
    private val normalOutbound = Channel<OutboundFrame>(capacity = 256)
    @Volatile private var readerJob: Job? = null
    @Volatile private var writerJob: Job? = null

    fun start() {
        writerJob = scope.launch(Dispatchers.IO) {
            try {
                while (!closed.get()) {
                    val frame = select<OutboundFrame?> {
                        highPriorityOutbound.onReceiveCatching { it.getOrNull() }
                        normalOutbound.onReceiveCatching { it.getOrNull() }
                    } ?: break
                    try {
                        output.write(frame.bytes)
                        output.flush()
                        frame.flushed.complete(Unit)
                    } catch (writeErr: Throwable) {
                        frame.flushed.completeExceptionally(writeErr)
                        throw writeErr
                    }
                }
            } catch (error: Throwable) {
                terminate(error, notifyDisconnect = true)
            }
        }
        readerJob = scope.launch(Dispatchers.IO) {
            var disconnectError: Throwable? = null
            try {
                readLoop()
            } catch (error: Throwable) {
                disconnectError = error
            } finally {
                terminate(disconnectError ?: IllegalStateException("CODEX_RPC_EOF"), notifyDisconnect = true)
            }
        }
    }

    suspend fun request(
        method: String,
        params: JSONObject = JSONObject(),
        timeoutMillis: Long = 15_000L,
        highPriority: Boolean = false,
    ): JSONObject {
        if (closed.get()) throw IllegalStateException("CODEX_RPC_CLOSED")
        val id = nextId.getAndIncrement()
        val idKey = canonicalIdKey(id)
        val deferred = CompletableDeferred<CodexInboundMessage.Response>()
        pendingResponses[idKey] = deferred
        val payload = JSONObject()
            .put("id", id)
            .put("method", method)
            .put("params", params)
        return try {
            val response = withTimeout(timeoutMillis) {
                val frame = enqueueFrame(
                    payload = payload,
                    category = if (highPriority) FrameCategory.CONTROL_HIGH else FrameCategory.REQUEST_NORMAL,
                    highPriority = highPriority,
                )
                frame.flushed.await()
                deferred.await()
            }
            if (response.error != null) {
                val code = response.error.optInt("code", -1)
                val msg = response.error.optString("message", "CODEX_RPC_ERROR")
                throw CodexRpcException(code, msg)
            }
            response.result ?: JSONObject()
        } finally {
            pendingResponses.remove(idKey, deferred)
        }
    }

    suspend fun notify(method: String, params: JSONObject = JSONObject(), timeoutMillis: Long = 10_000L) {
        if (closed.get()) throw IllegalStateException("CODEX_RPC_CLOSED")
        val payload = JSONObject()
            .put("method", method)
            .put("params", params)
        withTimeout(timeoutMillis) {
            val frame = enqueueFrame(payload, FrameCategory.NOTIFY_NORMAL, highPriority = false)
            frame.flushed.await()
        }
    }

    suspend fun respondToServerRequest(rawId: Any, result: JSONObject) {
        respondToServerRequestConfirmed(rawId, result)
    }

    /**
     * Enqueues a server-request reply on the high-priority lane and awaits actual pipe flush
     * within [timeoutMillis]. Returns true only after bytes are written and flushed.
     */
    suspend fun respondToServerRequestConfirmed(
        rawId: Any,
        result: JSONObject,
        timeoutMillis: Long = 10_000L,
    ): Boolean {
        if (closed.get()) return false
        val payload = JSONObject()
            .put("id", rawId)
            .put("result", result)
        return try {
            withTimeout(timeoutMillis) {
                val frame = enqueueFrame(payload, FrameCategory.TOOL_REPLY_HIGH, highPriority = true)
                frame.flushed.await()
            }
            true
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException && !closed.get()) {
                throw error
            }
            false
        }
    }

    suspend fun respondErrorToServerRequest(rawId: Any, code: Int, message: String, timeoutMillis: Long = 10_000L): Boolean {
        if (closed.get()) return false
        val payload = JSONObject()
            .put("id", rawId)
            .put("error", JSONObject().put("code", code).put("message", message))
        return try {
            withTimeout(timeoutMillis) {
                val frame = enqueueFrame(payload, FrameCategory.CONTROL_HIGH, highPriority = true)
                frame.flushed.await()
            }
            true
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException && !closed.get()) {
                throw error
            }
            false
        }
    }

    fun failAndDisconnect(reason: Throwable) {
        terminate(reason, notifyDisconnect = true)
    }

    fun isClosed(): Boolean = closed.get()

    internal fun pendingCountForTest(): Int = pendingResponses.size

    private suspend fun enqueueFrame(payload: JSONObject, category: FrameCategory, highPriority: Boolean): OutboundFrame {
        if (closed.get()) throw IllegalStateException("CODEX_RPC_CLOSED")
        val bytes = (payload.toString() + "\n").toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= maxFrameBytes) { "OUTBOUND_FRAME_EXCEEDS_LIMIT" }
        val frame = OutboundFrame(
            seq = nextFrameSeq.getAndIncrement(),
            category = category,
            bytes = bytes,
        )
        try {
            if (highPriority) {
                highPriorityOutbound.send(frame)
            } else {
                normalOutbound.send(frame)
            }
        } catch (sendErr: Throwable) {
            frame.flushed.completeExceptionally(sendErr)
            throw sendErr
        }
        if (closed.get() && !frame.flushed.isCompleted) {
            frame.flushed.completeExceptionally(IllegalStateException("CODEX_RPC_CLOSED"))
        }
        return frame
    }

    private suspend fun readLoop() {
        val limit = if (allowImageResults) 16 * 1024 * 1024 else maxFrameBytes
        var lineBuffer = ByteArrayOutputStream(4096)
        val chunk = ByteArray(8192)
        while (!closed.get()) {
            val read = input.read(chunk)
            if (read == -1) break
            var start = 0
            // Bulk writes avoid millions of synchronized single-byte writes on a base64 frame.
            for (i in 0..read) {
                if (i < read && chunk[i] != '\n'.code.toByte()) continue
                if (i - start > limit - lineBuffer.size()) error("INBOUND_FRAME_EXCEEDS_LIMIT")
                lineBuffer.write(chunk, start, i - start)
                if (i == read) break
                start = i + 1
                if (lineBuffer.size() == 0) continue
                val frame = lineBuffer.toByteArray()
                if (frame.size > maxFrameBytes) lineBuffer = ByteArrayOutputStream(4096) else lineBuffer.reset()
                dispatchFrame(frame)
            }
        }
        if (lineBuffer.size() > 0 && !closed.get()) {
            dispatchFrame(lineBuffer.toByteArray())
        }
    }

    private suspend fun dispatchFrame(frameBytes: ByteArray) {
        val text = String(frameBytes, StandardCharsets.UTF_8).trim()
        if (text.isEmpty()) return
        val json = JSONObject(text)
        val hasId = json.has("id") && !json.isNull("id")
        if (frameBytes.size > maxFrameBytes) {
            val item = json.optJSONObject("params")?.optJSONObject("item")
            check(allowImageResults && !hasId && json.optString("method") == "item/completed" &&
                item?.optString("type") == "imageGeneration" && item.opt("result") is String
            ) { "INBOUND_FRAME_EXCEEDS_LIMIT" }
        }
        val hasMethod = json.has("method") && !json.isNull("method")
        when {
            hasId && hasMethod -> {
                val rawId = json.get("id")
                val req = CodexInboundMessage.ServerRequest(
                    idKey = canonicalIdKey(rawId),
                    rawId = rawId,
                    method = json.getString("method"),
                    params = json.optJSONObject("params") ?: JSONObject(),
                )
                onServerRequest(req)
            }

            hasId && !hasMethod -> {
                val rawId = json.get("id")
                val idKey = canonicalIdKey(rawId)
                val response = CodexInboundMessage.Response(
                    idKey = idKey,
                    result = json.optJSONObject("result"),
                    error = json.optJSONObject("error"),
                )
                pendingResponses.remove(idKey)?.complete(response)
            }

            hasMethod -> {
                onNotification(
                    CodexInboundMessage.Notification(
                        method = json.getString("method"),
                        params = json.optJSONObject("params") ?: JSONObject(),
                    ),
                )
            }
        }
    }

    private fun drainAndFailChannels(error: Throwable) {
        highPriorityOutbound.close(error)
        normalOutbound.close(error)
        while (true) {
            val frame = highPriorityOutbound.tryReceive().getOrNull() ?: break
            frame.flushed.completeExceptionally(error)
        }
        while (true) {
            val frame = normalOutbound.tryReceive().getOrNull() ?: break
            frame.flushed.completeExceptionally(error)
        }
    }

    private fun failAllPending(error: Throwable) {
        val entries = pendingResponses.entries.toList()
        pendingResponses.clear()
        entries.forEach { (_, deferred) -> deferred.completeExceptionally(error) }
    }

    /**
     * Single unified termination arbitrator shared by reader EOF/error, writer error,
     * reply-flush timeout, and explicit close(). Closes streams to unblock kernel I/O,
     * fails all pending RPC and flush waiters, and delivers onDisconnected at most once.
     */
    private fun terminate(reason: Throwable?, notifyDisconnect: Boolean) {
        val firstClose = closed.compareAndSet(false, true)
        val effectiveError = reason ?: IllegalStateException("CODEX_RPC_CLOSED")
        drainAndFailChannels(effectiveError)
        failAllPending(effectiveError)
        // Close FDs before cancelling jobs so blocking InputStream.read/OutputStream.write wake promptly.
        runCatching { input.close() }
        runCatching { output.close() }
        if (firstClose) {
            readerJob?.cancel()
            writerJob?.cancel()
        }
        if (notifyDisconnect && disconnectNotified.compareAndSet(false, true)) {
            scope.launch(Dispatchers.IO) {
                runCatching { onDisconnected(reason) }
            }
        }
    }

    override fun close() {
        terminate(IllegalStateException("CODEX_RPC_CLOSED"), notifyDisconnect = false)
    }

    companion object {
        /** Preserves string vs integer JSON-RPC ID distinction (`"1"` != `1`). */
        fun canonicalIdKey(rawId: Any): String =
            when (rawId) {
                is Number -> "n:${rawId.toLong()}"
                else -> "s:$rawId"
            }
    }
}
