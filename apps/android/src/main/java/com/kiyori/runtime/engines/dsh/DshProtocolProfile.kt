package com.kiyori.runtime.engines.dsh

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

/**
 * Graded capability stage for a local DeepSeek Harness (DSH) Host (Chapter 09.3 / F15 / B10-02).
 * Pairing + `getState`/`session/list` NEVER promotes to [SESSION_PROTOCOL_VERIFIED].
 */
enum class DshCapabilityStage {
    UNPAIRED,
    PAIRED_UNVERIFIED,
    SIGNED_IN_UNVERIFIED,
    CATALOG_ONLY,
    SESSION_PROTOCOL_VERIFIED,
}

/**
 * Composite model selection returned by upstream DSH `session/selectModel` (Chapter 09.3 / B10-03).
 * Never collapses server selection objects into a raw boolean!
 */
data class DshCompositeModelSelection(
    val provider: String,
    val model: String,
    val selected: Boolean,
    val serverNotice: String? = null,
)

/**
 * Validated, sanitized loopback pairing target. Never exposes raw token in `toString()`.
 */
data class ValidatedDshPairingLink(
    val host: String,
    val port: Int,
    val tokenDigestPrefix: String,
    internal val rawToken: String,
) {
    override fun toString(): String = "ValidatedDshPairingLink(http://$host:$port, token=${tokenDigestPrefix}***)"
}

/**
 * Connection-epoch guard rejecting late mux frames and stale approval events after re-pairing (B10-04).
 */
class DshConnectionEpochGuard(initialEpoch: Long = 0L) {
    @Volatile
    private var currentEpoch: Long = initialEpoch

    @Synchronized
    fun advanceEpoch(): Long {
        currentEpoch += 1L
        return currentEpoch
    }

    fun current(): Long = currentEpoch

    fun acceptsFrame(frameEpoch: Long): Boolean = frameEpoch > 0L && frameEpoch == currentEpoch
}

/**
 * Upstream-aligned DSH protocol profile, strict loopback link validator, capability grader,
 * composite selection decoder, and structured content-array prompt encoder (Chapter 09.3 / F15).
 */
object DshProtocolProfile {

    /**
     * Validates a local DSH pairing URL (`http://127.0.0.1:<port>/?token=...`).
     * Strictly rejects non-loopback hosts, HTTPS/custom schemes, missing port, credentials in
     * authority, fragments, or blank token (B10-01). Never includes the raw link in errors.
     */
    fun validatePairingLink(rawUrl: String): Result<ValidatedDshPairingLink> = runCatching {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty() && !trimmed.any { it.isISOControl() }) { "INVALID_PAIRING_LINK" }
        val uri = URI(trimmed)
        require(uri.scheme.equals("http", ignoreCase = true)) { "NON_HTTP_SCHEME_REJECTED" }
        require(uri.userInfo == null) { "USERINFO_REJECTED" }
        require(uri.host == "127.0.0.1") { "NON_LOOPBACK_HOST_REJECTED" }
        require(uri.port in 1..65535) { "INVALID_PORT_REJECTED" }
        require(uri.path.isNullOrEmpty() || uri.path == "/") { "UNEXPECTED_PATH_REJECTED" }
        require(uri.fragment == null) { "FRAGMENT_REJECTED" }

        val queryParams = uri.rawQuery.orEmpty()
            .split('&')
            .filter { it.isNotEmpty() }
            .associate { pair ->
                val idx = pair.indexOf('=')
                if (idx >= 0) pair.substring(0, idx) to pair.substring(idx + 1) else pair to ""
            }
        val token = queryParams["token"]?.trim().orEmpty()
        require(token.length in 8..512 && !token.any { it.isWhitespace() }) { "INVALID_PAIRING_TOKEN" }

        ValidatedDshPairingLink(
            host = "127.0.0.1",
            port = uri.port,
            tokenDigestPrefix = token.take(4),
            rawToken = token,
        )
    }

    /**
     * Evaluates DSH readiness strictly from observed protocol capabilities (B10-02).
     * Having `getState` and `session/list` succeed does NOT prove `session/create`, `session/follow`,
     * `session/prompt`, or `session/selectModel` work!
     */
    fun evaluateStage(
        hostPaired: Boolean,
        accountSignedIn: Boolean,
        catalogReadable: Boolean,
        sessionCreateVerified: Boolean,
        streamFollowVerified: Boolean,
        selectModelVerified: Boolean,
    ): DshCapabilityStage = when {
        !hostPaired -> DshCapabilityStage.UNPAIRED
        !accountSignedIn -> DshCapabilityStage.PAIRED_UNVERIFIED
        sessionCreateVerified && streamFollowVerified && selectModelVerified ->
            DshCapabilityStage.SESSION_PROTOCOL_VERIFIED
        catalogReadable -> DshCapabilityStage.CATALOG_ONLY
        else -> DshCapabilityStage.SIGNED_IN_UNVERIFIED
    }

    /**
     * Decodes upstream `session/selectModel` object response preserving composite `(provider, model)`
     * instead of casting to a raw boolean (B10-03).
     */
    fun decodeSelectModelObject(raw: Any?): Result<DshCompositeModelSelection> = runCatching {
        val obj = raw as? JSONObject
            ?: throw IllegalArgumentException("DSH_SELECT_MODEL_NON_OBJECT")
        val selectedObj = obj.optJSONObject("selection") ?: obj.optJSONObject("selectedModel") ?: obj
        val provider = selectedObj.optString("provider").trim()
        val model = selectedObj.optString("model").ifBlank { selectedObj.optString("modelId") }.trim()
        val explicitSelected = if (obj.has("selected")) obj.optBoolean("selected", false) else (provider.isNotEmpty() && model.isNotEmpty())
        require(model.isNotEmpty()) { "DSH_SELECT_MODEL_MISSING_MODEL" }
        DshCompositeModelSelection(
            provider = provider.ifBlank { "default" },
            model = model,
            selected = explicitSelected,
            serverNotice = obj.optString("notice").takeIf { it.isNotBlank() },
        )
    }

    /**
     * Encodes structured `args.request.content` array matching upstream DSH session-controller
     * protocol; refuses silently dropping image attachments when the peer lacks image capability.
     */
    fun encodePromptRequest(
        sessionId: String,
        requestId: String,
        text: String,
        hasImageAttachments: Boolean,
        peerSupportsImages: Boolean,
    ): Result<JSONObject> = runCatching {
        if (hasImageAttachments && !peerSupportsImages) {
            throw IllegalStateException("DSH_IMAGE_INPUT_UNSUPPORTED")
        }
        val contentBlocks = JSONArray().put(
            JSONObject()
                .put("type", "text")
                .put("text", text),
        )
        JSONObject()
            .put("sessionId", sessionId)
            .put("requestId", requestId)
            .put(
                "request",
                JSONObject().put("content", contentBlocks),
            )
    }
}
