package com.kiyori.platform.engines.dsh

import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.accounts.deepseek.DshSessionTransport
import org.json.JSONArray
import org.json.JSONObject

/**
 * Upstream DeepSeek Harness WebSocket multiplex subscription frame (`/api/remote.mux`)
 * replacing HTTP polling for real streaming `session/follow` subscriptions.
 */
data class DshMuxSubscribeFrame(
    val streamId: String,
    val method: String = "session/follow",
    val sessionId: String,
    val sinceSeq: Long,
    val assistantStream: Boolean = true,
) {
    fun toWireJson(): JSONObject = JSONObject()
        .put("op", "subscribe")
        .put("streamId", streamId)
        .put("method", method)
        .put(
            "params",
            JSONObject()
                .put("address", JSONObject().put("sessionId", sessionId))
                .put("sinceSeq", sinceSeq)
                .put("assistantStream", assistantStream),
        )

    companion object {
        const val MUX_ENDPOINT_PATH = "/api/remote.mux"
    }
}

/**
 * Native DeepSeek Harness (DSH) Host gateway aligned to upstream DSH Web Host RPC contracts:
 * - `models/catalog`
 * - `session/create` (with `workspaceId` / `cwd`)
 * - `session/selectModel` (supports composite `(provider, model)` + decodes object or boolean `selected`)
 * - `session/follow` (opening snapshot + monotonic `seq` + `surfaceOp` + gap detection; `/api/remote.mux` framing ready)
 * - `session/events` (explicit gap backfill range query ONLY)
 * - `session/prompt` (official structured `request.content` blocks + persisted `requestId` + `mode` + explicit `accepted == true`)
 * - `session/cancel` (honest session-scoped cancel)
 * - `$events/result` (peer-authority-validated approval resolution)
 */
class DshGatewayTransport(
    private val transportProvider: () -> DshSessionTransport?,
    val codec: DshJournalCodec = DshJournalCodec(),
) {
    val hostEpoch: Long
        get() = transportProvider()?.hostEpoch ?: 0L

    suspend fun probeCapability(): DshSessionCapabilityProbe {
        val transport = transportProvider()
            ?: return DshSessionCapabilityProbe(
                hostPaired = false,
                accountSignedIn = false,
                sessionProtocolSupported = false,
                diagnosticCode = "HOST_NOT_PAIRED",
            )
        return transport.probeSessionCapability()
    }

    suspend fun fetchModelsCatalog(): Result<List<DshModelCatalogEntry>> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        return transport.callSessionRpc("models/catalog", JSONObject()).mapCatching { raw ->
            codec.decodeModelsCatalog(raw)
        }
    }

    suspend fun createSession(
        workspaceId: String? = null,
        cwd: String? = null,
    ): Result<DshSessionCreated> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject().apply {
            workspaceId?.takeIf { it.isNotBlank() }?.let { put("workspaceId", it) }
            cwd?.takeIf { it.isNotBlank() }?.let { put("cwd", it) }
        }
        return transport.callSessionRpc("session/create", args).mapCatching { raw ->
            codec.decodeSessionCreate(raw)
        }
    }

    suspend fun selectModel(
        sessionId: String,
        modelId: String,
        provider: String? = null,
    ): Result<DshSelectModelResult> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject()
            .put("sessionId", sessionId)
            .put("model", modelId)
            .apply {
                provider?.takeIf { it.isNotBlank() }?.let { put("provider", it) }
            }
        return transport.callSessionRpc("session/selectModel", args).mapCatching { raw ->
            codec.decodeSelectModel(raw)
        }
    }

    suspend fun verifySessionExists(sessionId: String): Result<Long> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        return transport.callSessionRpc("session/get", JSONObject().put("sessionId", sessionId))
            .mapCatching { value ->
                val obj = value as? JSONObject
                    ?: throw DshProtocolConflictException("DSH_SESSION_NOT_FOUND", "session/get returned non-object")
                val id = obj.optString("sessionId").ifBlank { obj.optString("id") }
                if (id != sessionId) {
                    throw DshProtocolConflictException("DSH_SESSION_MISMATCH", "Expected $sessionId, got $id")
                }
                obj.optLong("lastSeq", obj.optLong("seq", 0L)).coerceAtLeast(0L)
            }
    }

    suspend fun followSession(
        sessionId: String,
        sinceSeq: Long,
        timeoutMs: Long = 10_000L,
    ): Result<DshFollowSnapshot> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject()
            .put("sessionId", sessionId)
            .put("sinceSeq", sinceSeq)
            .put("timeoutMs", timeoutMs.coerceIn(500L, 25_000L))
        return transport.callSessionRpc("session/follow", args).mapCatching { raw ->
            codec.decodeFollowPage(expectedSessionId = sessionId, sinceSeq = sinceSeq, raw = raw)
        }
    }

    /**
     * Explicit gap backfill call used ONLY when [followSession] reports a non-null `gapRange`.
     */
    suspend fun backfillEvents(
        sessionId: String,
        fromSeq: Long,
        toSeq: Long,
    ): Result<DshFollowSnapshot> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject()
            .put("sessionId", sessionId)
            .put("fromSeq", fromSeq)
            .put("toSeq", toSeq)
        return transport.callSessionRpc("session/events", args).mapCatching { raw ->
            codec.decodeFollowPage(expectedSessionId = sessionId, sinceSeq = (fromSeq - 1L).coerceAtLeast(-1L), raw = raw)
        }
    }

    suspend fun submitPrompt(
        sessionId: String,
        requestId: String,
        promptText: String,
        mode: String = "queue",
    ): Result<DshPromptAck> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val contentBlocks = JSONArray().put(
            JSONObject()
                .put("type", "text")
                .put("text", promptText),
        )
        val requestObj = JSONObject()
            .put("sessionId", sessionId)
            .put("requestId", requestId)
            .put("mode", mode)
            .put("content", contentBlocks)
        // Official upstream DSH Gateway shape nests `request: { sessionId, requestId, mode, content[] }`;
        // top-level `sessionId` / `requestId` / `mode` are retained for strict envelope tracing.
        val args = JSONObject()
            .put("request", requestObj)
            .put("sessionId", sessionId)
            .put("requestId", requestId)
            .put("mode", mode)
        return transport.callSessionRpc("session/prompt", args).mapCatching { raw ->
            codec.decodePromptAck(raw)
        }
    }

    suspend fun cancelSession(sessionId: String): Result<Boolean> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        return transport.callSessionRpc("session/cancel", JSONObject().put("sessionId", sessionId))
            .mapCatching { raw -> codec.decodeCancelAck(raw) }
    }

    suspend fun respondApproval(
        sessionId: String,
        eventId: String,
        decision: String,
    ): Result<Unit> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val outcome = when (decision.lowercase()) {
            "accept", "allow", "approved" -> JSONObject()
                .put("kind", "resolved")
                .put("value", JSONObject().put("decision", "allow"))
            else -> JSONObject()
                .put("kind", "resolved")
                .put("value", JSONObject().put("decision", "deny"))
        }
        val args = JSONObject()
            .put("sessionId", sessionId)
            .put("eventId", eventId)
            .put("outcome", outcome)
        return transport.callSessionRpc("\$events/result", args).map { Unit }
    }
}
