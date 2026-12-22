package com.kiyori.platform.engines.dsh

import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.accounts.deepseek.DshSessionTransport
import org.json.JSONArray
import org.json.JSONObject

data class DshSessionCreated(
    val sessionId: String,
    val initialSeq: Long,
)

data class DshRawEvent(
    val seq: Long,
    val type: String,
    val sessionId: String,
    val payload: JSONObject,
)

data class DshWatchPage(
    val subscribed: Boolean,
    val nextSeq: Long,
    val events: List<DshRawEvent>,
    val terminalReached: Boolean,
)

data class DshPromptAck(
    val accepted: Boolean,
    val turnId: String?,
)

/**
 * Scoped session protocol client over a verified local DSH Host pairing.
 *
 * Follows the DSH session lifecycle:
 * 1. Probe host capabilities (pairing / login / session protocol checked separately).
 * 2. Create or resume a session (`session/create` or `session/get`).
 * 3. Confirm event watch subscription BEFORE submitting `session/prompt` with a stable `requestId`.
 * 4. Deduplicate events across reconnects using monotonic host sequence numbers.
 * 5. Answer host approval/question requests via `$events/result` keyed by `eventId`.
 */
class DshSessionClient(
    private val transportProvider: () -> DshSessionTransport?,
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

    suspend fun createSession(modelId: String? = null): Result<DshSessionCreated> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject().apply {
            modelId?.takeIf { it.isNotBlank() }?.let { put("model", it) }
        }
        return transport.callSessionRpc("session/create", args).mapCatching { value ->
            val obj = value as? JSONObject ?: throw IllegalStateException("DSH_INVALID_SESSION_CREATE")
            val id = obj.optString("sessionId").ifBlank { obj.optString("id") }
            check(id.isNotBlank()) { "DSH_MISSING_SESSION_ID" }
            DshSessionCreated(
                sessionId = id,
                initialSeq = obj.optLong("seq", 0L).coerceAtLeast(0L),
            )
        }
    }

    suspend fun verifySessionExists(sessionId: String): Result<Long> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        return transport.callSessionRpc("session/get", JSONObject().put("sessionId", sessionId))
            .mapCatching { value ->
                val obj = value as? JSONObject ?: throw IllegalStateException("DSH_SESSION_NOT_FOUND")
                val id = obj.optString("sessionId").ifBlank { obj.optString("id") }
                check(id == sessionId) { "DSH_SESSION_MISMATCH" }
                obj.optLong("lastSeq", obj.optLong("seq", 0L)).coerceAtLeast(0L)
            }
    }

    suspend fun pollEvents(
        sessionId: String,
        sinceSeq: Long,
        timeoutMs: Long = 10_000L,
    ): Result<DshWatchPage> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject()
            .put("sessionId", sessionId)
            .put("sinceSeq", sinceSeq)
            .put("timeoutMs", timeoutMs.coerceIn(500L, 25_000L))
        val raw = transport.callSessionRpc("session/watch", args)
            .recoverCatching {
                transport.callSessionRpc("session/events", args).getOrThrow()
            }
        return raw.mapCatching { value ->
            val obj = value as? JSONObject ?: JSONObject()
            val arr = obj.optJSONArray("events") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val ev = arr.optJSONObject(i) ?: continue
                    val seq = ev.optLong("seq", sinceSeq + i + 1L)
                    val type = ev.optString("type").ifBlank { ev.optString("kind") }
                    val evSession = ev.optString("sessionId").ifBlank { sessionId }
                    val payload = ev.optJSONObject("payload") ?: ev
                    if (type.isNotBlank()) {
                        add(DshRawEvent(seq = seq, type = type, sessionId = evSession, payload = payload))
                    }
                }
            }
            val nextSeq = obj.optLong("nextSeq", list.maxOfOrNull { it.seq } ?: sinceSeq)
            DshWatchPage(
                subscribed = obj.optBoolean("subscribed", true),
                nextSeq = maxOf(sinceSeq, nextSeq),
                events = list,
                terminalReached = obj.optBoolean("terminal", false),
            )
        }
    }

    suspend fun submitPrompt(
        sessionId: String,
        requestId: String,
        promptText: String,
        modelId: String? = null,
    ): Result<DshPromptAck> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject()
            .put("sessionId", sessionId)
            .put("requestId", requestId)
            .put("prompt", promptText)
            .apply {
                modelId?.takeIf { it.isNotBlank() }?.let { put("model", it) }
            }
        return transport.callSessionRpc("session/prompt", args).map { value ->
            val obj = value as? JSONObject
            DshPromptAck(
                accepted = obj?.optBoolean("accepted", true) ?: true,
                turnId = obj?.optString("turnId")?.takeIf { it.isNotBlank() },
            )
        }
    }

    suspend fun cancelTurn(sessionId: String, turnId: String?): Result<Boolean> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val args = JSONObject().put("sessionId", sessionId).apply {
            turnId?.takeIf { it.isNotBlank() }?.let { put("turnId", it) }
        }
        return transport.callSessionRpc("session/cancel", args).map { value ->
            (value as? JSONObject)?.optBoolean("accepted", true) ?: true
        }
    }

    suspend fun respondApproval(eventId: String, decision: String): Result<Unit> {
        val transport = transportProvider()
            ?: return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        val outcome = when (decision.lowercase()) {
            "accept", "allow", "approved" -> JSONObject().put("kind", "resolved").put("value", JSONObject().put("decision", "allow"))
            else -> JSONObject().put("kind", "resolved").put("value", JSONObject().put("decision", "deny"))
        }
        val args = JSONObject()
            .put("eventId", eventId)
            .put("outcome", outcome)
        return transport.callSessionRpc("\$events/result", args).map { Unit }
    }
}
