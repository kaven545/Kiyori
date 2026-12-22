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
    private val nextId = AtomicLong(1L)
    private val closed = AtomicBoolean(false)
    private val pendingResponses = ConcurrentHashMap<String, CompletableDeferred<CodexInboundMessage.Response>>()
    private val highPriorityOutbound = Channel<ByteArray>(capacity = 64)
    private val normalOutbound = Channel<ByteArray>(capacity = 256)
    private var readerJob: Job? = null
    private var writerJob: Job? = null

    fun start() {
        writerJob = scope.launch(Dispatchers.IO) {
            try {
                while (!closed.get()) {
                    val frame = select<ByteArray?> {
                        highPriorityOutbound.onReceiveCatching { it.getOrNull() }
                        normalOutbound.onReceiveCatching { it.getOrNull() }
                    } ?: break
                    output.write(frame)
                    output.flush()
                }
            } catch (error: Throwable) {
                if (!closed.get()) {
                    failAllPending(error)
                }
            }
        }
        readerJob = scope.launch(Dispatchers.IO) {
            var disconnectError: Throwable? = null
            try {
                readLoop()
            } catch (error: Throwable) {
                disconnectError = error
            } finally {
                failAllPending(disconnectError ?: IllegalStateException("CODEX_RPC_EOF"))
                onDisconnected(disconnectError)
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
        enqueueFrame(payload, highPriority)
        return try {
            val response = withTimeout(timeoutMillis) { deferred.await() }
            if (response.error != null) {
                val code = response.error.optInt("code", -1)
                val msg = response.error.optString("message", "CODEX_RPC_ERROR")
                throw CodexRpcException(code, msg)
            }
            response.result ?: JSONObject()
        } finally {
            pendingResponses.remove(idKey)
        }
    }

    suspend fun notify(method: String, params: JSONObject = JSONObject()) {
        if (closed.get()) throw IllegalStateException("CODEX_RPC_CLOSED")
        val payload = JSONObject()
            .put("method", method)
            .put("params", params)
        enqueueFrame(payload, highPriority = false)
    }

    suspend fun respondToServerRequest(rawId: Any, result: JSONObject) {
        if (closed.get()) return
        val payload = JSONObject()
            .put("id", rawId)
            .put("result", result)
        enqueueFrame(payload, highPriority = true)
    }

    suspend fun respondErrorToServerRequest(rawId: Any, code: Int, message: String) {
        if (closed.get()) return
        val payload = JSONObject()
            .put("id", rawId)
            .put("error", JSONObject().put("code", code).put("message", message))
        enqueueFrame(payload, highPriority = true)
    }

    private suspend fun enqueueFrame(payload: JSONObject, highPriority: Boolean) {
        val bytes = (payload.toString() + "\n").toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= maxFrameBytes) { "OUTBOUND_FRAME_EXCEEDS_LIMIT" }
        if (highPriority) {
            highPriorityOutbound.send(bytes)
        } else {
            normalOutbound.send(bytes)
        }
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

    private fun failAllPending(error: Throwable) {
        val entries = pendingResponses.entries.toList()
        pendingResponses.clear()
        entries.forEach { (_, deferred) -> deferred.completeExceptionally(error) }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        highPriorityOutbound.close()
        normalOutbound.close()
        readerJob?.cancel()
        writerJob?.cancel()
        runCatching { input.close() }
        runCatching { output.close() }
        failAllPending(IllegalStateException("CODEX_RPC_CLOSED"))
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
