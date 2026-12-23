package com.kiyori.platform.engines.dsh

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

class DshProtocolConflictException(
    val code: String,
    message: String,
) : IllegalStateException("$code: $message")

data class DshModelCatalogEntry(
    val id: String,
    val displayName: String,
    val supportsReasoning: Boolean = false,
)

data class DshSelectModelResult(
    val selected: Boolean,
    val modelId: String?,
    val provider: String? = null,
)

enum class DshSurfaceOp {
    APPEND,
    REPLACE,
    CLEAR,
}

data class DshFollowSnapshot(
    val subscribed: Boolean,
    val snapshotSeq: Long,
    val surfaceOp: DshSurfaceOp,
    val events: List<DshRawEvent>,
    val nextSeq: Long,
    val terminalReached: Boolean,
    val gapRange: LongRange? = null,
    val assistantRevision: Long? = null,
)

/**
 * Strict journal decoder and sequence integrity verifier for DeepSeek Harness (DSH) Host RPCs.
 *
 * Protocol invariants enforced:
 * - Never synthesizes sequence numbers (`seq` must be explicitly present and >= 0).
 * - Never defaults `accepted` to `true` (explicit boolean `accepted == true` is mandatory).
 * - Tracks SHA-256 content digests per `(sessionId, seq)` so duplicate `seq` with differing
 *   payloads raises [DshProtocolConflictException] (`DSH_SEQ_CONTENT_CONFLICT`).
 * - Detects forward sequence gaps so the session client can issue explicit backfill reads.
 */
class DshJournalCodec {
    private val seqDigestByKey = LinkedHashMap<String, String>()

    fun decodeModelsCatalog(raw: Any?): List<DshModelCatalogEntry> {
        val obj = raw as? JSONObject
            ?: throw DshProtocolConflictException("DSH_INVALID_CATALOG", "models/catalog did not return JSONObject")
        val arr = obj.optJSONArray("models") ?: obj.optJSONArray("data") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                when (val entry = arr.opt(i)) {
                    is String -> {
                        val trimmed = entry.trim()
                        if (trimmed.isNotEmpty()) add(DshModelCatalogEntry(id = trimmed, displayName = trimmed))
                    }
                    is JSONObject -> {
                        val id = entry.optString("id").ifBlank { entry.optString("model") }.trim()
                        if (id.isNotEmpty()) {
                            add(
                                DshModelCatalogEntry(
                                    id = id,
                                    displayName = entry.optString("displayName").ifBlank { id }.trim(),
                                    supportsReasoning = entry.optBoolean("supportsReasoning", false),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun decodeSessionCreate(raw: Any?): DshSessionCreated {
        val obj = raw as? JSONObject
            ?: throw DshProtocolConflictException("DSH_INVALID_SESSION_CREATE", "session/create did not return JSONObject")
        val id = obj.optString("sessionId").ifBlank { obj.optString("id") }.trim()
        if (id.isEmpty()) {
            throw DshProtocolConflictException("DSH_MISSING_SESSION_ID", "session/create returned blank sessionId")
        }
        val initialSeq = if (obj.has("seq") && !obj.isNull("seq")) {
            obj.optLong("seq", -1L).also {
                if (it < -1L) throw DshProtocolConflictException("DSH_INVALID_SEQ", "Invalid initial seq")
            }
        } else {
            -1L
        }
        return DshSessionCreated(sessionId = id, initialSeq = initialSeq)
    }

    fun decodeSelectModel(raw: Any?): DshSelectModelResult {
        val obj = raw as? JSONObject
            ?: throw DshProtocolConflictException("DSH_INVALID_SELECT_MODEL", "session/selectModel did not return JSONObject")
        if (!obj.has("selected") || obj.isNull("selected")) {
            throw DshProtocolConflictException("DSH_MISSING_SELECTED_FLAG", "session/selectModel missing explicit selected field")
        }
        return when (val selectedField = obj.opt("selected")) {
            is JSONObject -> {
                // Official upstream DSH returns `selected: { provider, model }` object
                val provider = selectedField.optString("provider").trim().takeIf { it.isNotEmpty() }
                val model = selectedField.optString("model").ifBlank { selectedField.optString("modelId") }.trim()
                if (model.isEmpty()) {
                    throw DshProtocolConflictException("DSH_INVALID_SELECT_MODEL", "selected object missing model")
                }
                DshSelectModelResult(selected = true, modelId = model, provider = provider)
            }
            is Boolean -> {
                val modelId = obj.optString("model").ifBlank { obj.optString("modelId") }.trim().takeIf { it.isNotEmpty() }
                val provider = obj.optString("provider").trim().takeIf { it.isNotEmpty() }
                DshSelectModelResult(selected = selectedField, modelId = modelId, provider = provider)
            }
            else -> throw DshProtocolConflictException("DSH_INVALID_SELECT_MODEL", "selected field must be object or boolean")
        }
    }

    fun decodePromptAck(raw: Any?): DshPromptAck {
        val obj = raw as? JSONObject
            ?: throw DshProtocolConflictException("DSH_INVALID_PROMPT_ACK", "session/prompt did not return JSONObject")
        if (!obj.has("accepted") || obj.isNull("accepted")) {
            throw DshProtocolConflictException("DSH_MISSING_ACCEPTED_FLAG", "session/prompt missing explicit accepted boolean")
        }
        return DshPromptAck(
            accepted = obj.optBoolean("accepted", false),
            turnId = obj.optString("turnId").trim().takeIf { it.isNotEmpty() },
        )
    }

    fun decodeCancelAck(raw: Any?): Boolean {
        val obj = raw as? JSONObject
            ?: throw DshProtocolConflictException("DSH_INVALID_CANCEL_ACK", "session/cancel did not return JSONObject")
        if (!obj.has("accepted") || obj.isNull("accepted")) {
            throw DshProtocolConflictException("DSH_MISSING_CANCEL_ACCEPTED", "session/cancel missing explicit accepted boolean")
        }
        return obj.optBoolean("accepted", false)
    }

    @Synchronized
    fun decodeFollowPage(
        expectedSessionId: String,
        sinceSeq: Long,
        raw: Any?,
    ): DshFollowSnapshot {
        val obj = raw as? JSONObject
            ?: throw DshProtocolConflictException("DSH_INVALID_FOLLOW", "session/follow did not return JSONObject")
        if (obj.has("subscribed") && !obj.isNull("subscribed") && !obj.optBoolean("subscribed", false)) {
            return DshFollowSnapshot(
                subscribed = false,
                snapshotSeq = sinceSeq,
                surfaceOp = DshSurfaceOp.APPEND,
                events = emptyList(),
                nextSeq = sinceSeq,
                terminalReached = false,
            )
        }
        val surfaceOp = when (obj.optString("surfaceOp").trim().lowercase()) {
            "replace" -> DshSurfaceOp.REPLACE
            "clear" -> DshSurfaceOp.CLEAR
            else -> DshSurfaceOp.APPEND
        }
        val snapshotObj = obj.optJSONObject("snapshot")
        val snapshotSeq = when {
            obj.has("snapshotSeq") && !obj.isNull("snapshotSeq") -> obj.optLong("snapshotSeq", sinceSeq)
            snapshotObj != null && snapshotObj.has("seq") && !snapshotObj.isNull("seq") ->
                snapshotObj.optLong("seq", sinceSeq)
            else -> sinceSeq
        }.coerceAtLeast(-1L)
        val assistantRevision = when {
            obj.has("assistantRevision") && !obj.isNull("assistantRevision") -> obj.optLong("assistantRevision")
            snapshotObj != null && snapshotObj.has("assistantRevision") && !snapshotObj.isNull("assistantRevision") ->
                snapshotObj.optLong("assistantRevision")
            else -> null
        }
        val arr = obj.optJSONArray("events") ?: obj.optJSONArray("records") ?: JSONArray()
        val parsed = ArrayList<DshRawEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val ev = arr.optJSONObject(i)
                ?: throw DshProtocolConflictException("DSH_MALFORMED_EVENT", "Event at index $i is not a JSONObject")
            if (!ev.has("seq") || ev.isNull("seq")) {
                throw DshProtocolConflictException("DSH_MISSING_SEQ", "Event at index $i missing mandatory seq")
            }
            val seq = ev.optLong("seq", -1L)
            if (seq < 0L) {
                throw DshProtocolConflictException("DSH_INVALID_SEQ", "Event at index $i has negative seq $seq")
            }
            val type = ev.optString("type").ifBlank { ev.optString("kind") }.trim()
            if (type.isEmpty()) {
                throw DshProtocolConflictException("DSH_MISSING_EVENT_TYPE", "Event seq=$seq missing type")
            }
            val evSession = ev.optString("sessionId").trim().ifEmpty { expectedSessionId }
            val payload = ev.optJSONObject("payload") ?: ev
            verifySeqDigest(evSession, seq, type, payload)
            parsed += DshRawEvent(seq = seq, type = type, sessionId = evSession, payload = payload)
        }
        val sorted = parsed.sortedBy { it.seq }
        val firstRelevantSeq = sorted.firstOrNull { it.sessionId == expectedSessionId }?.seq
        val expectedNextSeq = if (sinceSeq < 0L) 0L else sinceSeq + 1L
        val gapRange = if (surfaceOp == DshSurfaceOp.APPEND && firstRelevantSeq != null && firstRelevantSeq > expectedNextSeq) {
            expectedNextSeq until firstRelevantSeq
        } else {
            null
        }
        val highestSeq = sorted.maxOfOrNull { it.seq } ?: snapshotSeq
        val explicitNext = when {
            obj.has("nextSeq") && !obj.isNull("nextSeq") -> obj.optLong("nextSeq", highestSeq)
            obj.has("cursor") && !obj.isNull("cursor") -> obj.optLong("cursor", highestSeq)
            else -> highestSeq
        }
        return DshFollowSnapshot(
            subscribed = obj.optBoolean("subscribed", true),
            snapshotSeq = snapshotSeq,
            surfaceOp = surfaceOp,
            events = sorted,
            nextSeq = maxOf(sinceSeq, highestSeq, explicitNext),
            terminalReached = obj.optBoolean("terminal", false),
            gapRange = gapRange,
            assistantRevision = assistantRevision,
        )
    }

    @Synchronized
    fun verifySeqDigest(sessionId: String, seq: Long, type: String, payload: JSONObject) {
        val key = "$sessionId:$seq"
        val canonical = "$type|${canonicalizeJson(payload)}"
        val digest = sha256Hex(canonical)
        val existing = seqDigestByKey[key]
        if (existing != null && existing != digest) {
            throw DshProtocolConflictException(
                "DSH_SEQ_CONTENT_CONFLICT",
                "Conflicting payload for session=$sessionId seq=$seq",
            )
        }
        seqDigestByKey[key] = digest
    }

    private fun canonicalizeJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = value.keys().asSequence().toList().sorted()
            keys.joinToString(prefix = "{", postfix = "}") { k ->
                "${JSONObject.quote(k)}:${canonicalizeJson(value.opt(k))}"
            }
        }
        is JSONArray -> {
            (0 until value.length()).joinToString(prefix = "[", postfix = "]") { idx ->
                canonicalizeJson(value.opt(idx))
            }
        }
        is String -> JSONObject.quote(value)
        else -> value.toString()
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
