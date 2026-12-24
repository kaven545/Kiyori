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
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class AcpRpcErrorException(
    val code: Int,
    override val message: String,
    val data: Any? = null,
) : IOException("ACP_RPC_ERROR($code): $message")

class AcpDisconnectedException(
    val reason: String,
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
    private val promptProgress = AtomicLong()
    private val approvals = AtomicLong()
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
                val shouldClose = closed.compareAndSet(false, true)
                failAllPending(disconnectReason)
                if (shouldClose) runCatching { transport.close() }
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
        if (closed.get()) {
            pending.remove(id.canonicalKey)
            throw AcpDisconnectedException("CONNECTION_CLOSED")
        }
        var progress = promptProgress.get()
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
        try {
            // Only time out a stalled prompt. Long streams and pending human approvals
            // may span several intervals. Keep hard deadlines for configuration and startup.
            while (true) {
                withTimeoutOrNull(timeoutMs) { deferred.await() }?.let { return it }
                val observed = promptProgress.get()
                if (method != "session/prompt" || (progress == observed && approvals.get() == 0L)) {
                    throw AcpDisconnectedException("RPC_TIMEOUT")
                }
                progress = observed
            }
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
                if (method == "session/update") promptProgress.incrementAndGet()
                onNotification(method, params)
            }
            // Inbound server-initiated request from agent (must reply with matching ID type!)
            method != null && id != null -> {
                val params = msg.optJSONObject("params") ?: JSONObject()
                // Capture the current replay/turn phase before the reader can consume the next frame.
                scope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    val approval = method == "session/request_permission"
                    if (approval) approvals.incrementAndGet()
                    try {
                        val result = try {
                            onServerRequest(AcpIncomingRequest(id, method, params))
                        } catch (e: AcpRpcErrorException) {
                            respondError(id, e.code, e.message)
                            return@launch
                        } catch (_: Exception) {
                            respondError(id, -32603, "Internal handler error")
                            return@launch
                        }
                        if (result != null) respondResult(id, result)
                        else respondError(id, -32601, "Method not permitted or unsupported: $method")
                    } catch (_: Exception) {
                        // A broken reply pipe cannot accept a second error reply either.
                        close()
                    } finally {
                        if (approval) {
                            promptProgress.incrementAndGet()
                            approvals.decrementAndGet()
                        }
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
