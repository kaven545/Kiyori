package com.kiyori.platform.engines.acp

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class AcpRpcErrorException(
    val code: Int,
    override val message: String,
    val data: Any? = null,
) : IOException("ACP_RPC_ERROR($code): $message")

class AcpDisconnectedException(
    reason: String,
    cause: Throwable? = null,
) : IOException("ACP_DISCONNECTED: $reason", cause)

data class AcpIncomingRequest(
    val id: AcpRpcId,
    val method: String,
    val params: JSONObject,
)

/**
 * Bidirectional ACP v1 JSON-RPC 2.0 connection.
 *
 * Guarantees:
 * - Preserves exact JSON-RPC ID wire types (integer vs string) on responses.
 * - Fails all in-flight outbound requests immediately on EOF, read error, or frame overflow.
 * - Routes inbound server requests (`session/request_permission`, etc.) to a dedicated handler
 *   and returns JSON-RPC `-32601` (Method not found) for unpermitted/unknown client methods.
 */
class AcpConnection(
    private val transport: AcpStdioTransport,
    private val scope: CoroutineScope,
    private val onNotification: suspend (method: String, params: JSONObject) -> Unit,
    private val onServerRequest: suspend (AcpIncomingRequest) -> JSONObject?,
    private val onDisconnected: (reason: String) -> Unit = {},
) : Closeable {
    private val nextRequestId = AtomicLong(1L)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var readerJob: Job? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        readerJob = scope.launch(Dispatchers.IO) {
            var disconnectReason = "EOF"
            try {
                while (!closed.get()) {
                    val msg = transport.readMessage() ?: break
                    handleIncoming(msg)
                }
            } catch (cancel: CancellationException) {
                disconnectReason = "CANCELLED"
                throw cancel
            } catch (e: AcpFrameTooLargeException) {
                disconnectReason = "FRAME_TOO_LARGE"
            } catch (e: Throwable) {
                disconnectReason = e.javaClass.simpleName
            } finally {
                failAllPending(disconnectReason)
                if (closed.compareAndSet(false, true)) {
                    runCatching { transport.close() }
                }
                onDisconnected(disconnectReason)
            }
        }
    }

    suspend fun request(
        method: String,
        params: JSONObject = JSONObject(),
        timeoutMs: Long = 30_000L,
    ): JSONObject {
        if (closed.get()) throw AcpDisconnectedException("CONNECTION_CLOSED")
        val id = AcpRpcId.IntId(nextRequestId.getAndIncrement())
        val deferred = CompletableDeferred<JSONObject>()
        pending[id.canonicalKey] = deferred
        val envelope = JSONObject()
            .put("jsonrpc", "2.0")
            .put("method", method)
            .put("params", params)
        id.putInto(envelope)
        try {
            transport.writeMessage(envelope)
        } catch (e: Throwable) {
            pending.remove(id.canonicalKey)
            throw AcpDisconnectedException("WRITE_FAILED", e)
        }
        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: Throwable) {
            pending.remove(id.canonicalKey)
            throw e
        }
    }

    fun notify(method: String, params: JSONObject = JSONObject()) {
        if (closed.get()) throw AcpDisconnectedException("CONNECTION_CLOSED")
        val envelope = JSONObject()
            .put("jsonrpc", "2.0")
            .put("method", method)
            .put("params", params)
        transport.writeMessage(envelope)
    }

    fun respondResult(id: AcpRpcId, result: JSONObject) {
        val envelope = JSONObject()
            .put("jsonrpc", "2.0")
            .put("result", result)
        id.putInto(envelope)
        transport.writeMessage(envelope)
    }

    fun respondError(id: AcpRpcId, code: Int, message: String) {
        val envelope = JSONObject()
            .put("jsonrpc", "2.0")
            .put(
                "error",
                JSONObject()
                    .put("code", code)
                    .put("message", message),
            )
        id.putInto(envelope)
        transport.writeMessage(envelope)
    }

    private suspend fun handleIncoming(msg: JSONObject) {
        val method = msg.optString("method").takeIf { it.isNotBlank() }
        val id = AcpRpcId.fromJson(msg)
        when {
            // Response to an outbound request
            method == null && id != null -> {
                val waiter = pending.remove(id.canonicalKey) ?: return
                val errorObj = msg.optJSONObject("error")
                if (errorObj != null) {
                    waiter.completeExceptionally(
                        AcpRpcErrorException(
                            code = errorObj.optInt("code", -32000),
                            message = errorObj.optString("message", "Unknown ACP RPC error"),
                            data = errorObj.opt("data"),
                        ),
                    )
                } else {
                    val resultObj = msg.optJSONObject("result") ?: JSONObject()
                    waiter.complete(resultObj)
                }
            }
            // Inbound notification from agent
            method != null && id == null -> {
                val params = msg.optJSONObject("params") ?: JSONObject()
                onNotification(method, params)
            }
            // Inbound server-initiated request from agent (must reply with matching ID type!)
            method != null && id != null -> {
                val params = msg.optJSONObject("params") ?: JSONObject()
                scope.launch(Dispatchers.IO) {
                    try {
                        val result = onServerRequest(AcpIncomingRequest(id = id, method = method, params = params))
                        if (result != null) {
                            respondResult(id, result)
                        } else {
                            respondError(id, -32601, "Method not permitted or unsupported: $method")
                        }
                    } catch (e: AcpRpcErrorException) {
                        runCatching { respondError(id, e.code, e.message) }
                    } catch (e: Throwable) {
                        runCatching { respondError(id, -32603, e.message ?: "Internal handler error") }
                    }
                }
            }
        }
    }

    private fun failAllPending(reason: String) {
        val err = AcpDisconnectedException(reason)
        val keys = pending.keys.toList()
        for (k in keys) {
            pending.remove(k)?.completeExceptionally(err)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        readerJob?.cancel()
        failAllPending("CLOSED")
        runCatching { transport.close() }
    }
}
