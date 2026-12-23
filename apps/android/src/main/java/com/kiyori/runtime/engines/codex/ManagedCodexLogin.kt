package com.kiyori.runtime.engines.codex

import android.os.ParcelFileDescriptor
import com.kiyori.capability.accounts.IdentityRedactor
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeOpenSpec
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.RuntimeConnector
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

@kotlinx.serialization.Serializable
data class CodexRateLimitWindow(
    val usedPercent: Double?,
    val windowDurationMins: Long?,
    val resetsAtEpochSeconds: Long?,
)

@kotlinx.serialization.Serializable
data class CodexRateLimitBucket(
    val limitId: String,
    val primary: CodexRateLimitWindow?,
    val secondary: CodexRateLimitWindow?,
    val ordinaryUsageAllowed: Boolean? = null,
)

@kotlinx.serialization.Serializable
data class CodexRateLimitSnapshot(
    val limitId: String?,
    val primary: CodexRateLimitWindow?,
    val secondary: CodexRateLimitWindow?,
    val creditsBalance: String?,
    val observedAtMillis: Long,
    val ordinaryUsageAllowed: Boolean? = null,
    val bucketsByLimitId: Map<String, CodexRateLimitBucket> = emptyMap(),
    val planType: String? = null,
    val creditsUnlimited: Boolean = false,
)

data class CodexManagedAccountInfo(
    val displayLabel: String,
    val planType: String?,
    val workspaceName: String?,
)

data class CodexManagedLoginChallenge(
    val loginId: String,
    val mode: String, // "chatgpt" | "chatgptDeviceCode"
    val authUrl: String?,
    val userCode: String?,
)

/**
 * Browser / Device authorization runs in the companion app's isolated UID partition.
 * The host never reads or copies managed OAuth credentials.
 */
internal object ManagedCodexLogin {
    const val DEVICE_URL = "https://auth.openai.com/codex/device"

    fun provider(partition: String?) = if (partition == null) "openai_chatgpt_plan" else "openai"

    suspend fun readAccountInfo(peer: CodexRpcPeer): CodexManagedAccountInfo {
        val account = peer.request("account/read", JSONObject().put("refreshToken", false)).optJSONObject("account")
        check(account?.optString("type") == "chatgpt") { "CODEX_MANAGED_SIGN_IN_REQUIRED" }
        val masked = IdentityRedactor.maskEmail(account.optString("email")) ?: "ChatGPT"
        val plan = account.optString("planType").trim().take(32).takeIf { it.isNotEmpty() && !it.equals("null", true) }
        val workspaceName = account.optString("workspaceName").trim().take(64)
            .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        val label = if (plan != null) "$masked · $plan" else masked
        return CodexManagedAccountInfo(
            displayLabel = label,
            planType = plan,
            workspaceName = workspaceName,
        )
    }

    suspend fun requireAccount(peer: CodexRpcPeer): String = readAccountInfo(peer).displayLabel

    fun deviceCode(reply: JSONObject): String {
        check(
            reply.optString("type") == "chatgptDeviceCode" &&
                reply.optString("verificationUrl").trimEnd('/') == DEVICE_URL &&
                reply.optString("loginId").isNotBlank(),
        ) { "CODEX_INVALID_CHALLENGE" }
        return reply.getString("userCode").also {
            check(it.matches(Regex("[A-Za-z0-9-]{4,32}"))) { "CODEX_INVALID_CHALLENGE" }
        }
    }

    fun validateBrowserAuthorizeUrl(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: error("CODEX_INVALID_AUTH_URL")
        check(uri.scheme == "https") { "CODEX_INVALID_AUTH_URL" }
        check(uri.userInfo == null) { "CODEX_INVALID_AUTH_URL" }
        check(uri.port == -1 || uri.port == 443) { "CODEX_INVALID_AUTH_URL" }
        val host = uri.host?.lowercase().orEmpty()
        check(host == "auth.openai.com" || host == "chatgpt.com") { "CODEX_INVALID_AUTH_URL" }
        return rawUrl.trim()
    }

    /**
     * Parses v2 `GetAccountRateLimitsResponse` including three-state `ordinaryUsageAllowed`,
     * `rateLimitsByLimitId`, and primary/secondary windows without inventing 0% for missing fields.
     */
    fun parseRateLimits(response: JSONObject, nowMillis: Long = System.currentTimeMillis()): CodexRateLimitSnapshot {
        fun optDoubleAny(obj: JSONObject, vararg keys: String): Double? {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.optDouble(k)
                    if (!v.isNaN()) return v
                }
            }
            return null
        }

        fun optLongAny(obj: JSONObject, vararg keys: String): Long? {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.optLong(k, Long.MIN_VALUE)
                    if (v != Long.MIN_VALUE && v > 0L) return v
                }
            }
            return null
        }

        fun optStringAny(obj: JSONObject, vararg keys: String): String? {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val s = obj.optString(k).trim()
                    if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
                }
            }
            return null
        }

        fun parseWindow(obj: JSONObject?): CodexRateLimitWindow? {
            if (obj == null) return null
            val used = optDoubleAny(obj, "usedPercent", "used_percent")
            val mins = optLongAny(obj, "windowDurationMins", "window_duration_mins", "windowMinutes", "window_minutes")
            val resets = optLongAny(obj, "resetsAt", "resets_at")
            if (used == null && mins == null && resets == null) return null
            return CodexRateLimitWindow(used, mins, resets)
        }

        fun parseAllowed(obj: JSONObject?): Boolean? {
            if (obj == null) return null
            for (k in listOf("ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed")) {
                if (obj.has(k) && !obj.isNull(k)) {
                    return obj.optBoolean(k)
                }
            }
            return null
        }

        val root = response.optJSONObject("rateLimits")
            ?: response.optJSONObject("rate_limits")
            ?: response
        val buckets = LinkedHashMap<String, CodexRateLimitBucket>()
        val byId = response.optJSONObject("rateLimitsByLimitId")
            ?: response.optJSONObject("rate_limits_by_limit_id")
            ?: root.optJSONObject("rateLimitsByLimitId")
            ?: root.optJSONObject("rate_limits_by_limit_id")
        if (byId != null) {
            val keys = byId.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val bucketObj = byId.optJSONObject(key) ?: continue
                buckets[key] = CodexRateLimitBucket(
                    limitId = optStringAny(bucketObj, "limitId", "limit_id") ?: key,
                    primary = parseWindow(bucketObj.optJSONObject("primary")),
                    secondary = parseWindow(bucketObj.optJSONObject("secondary")),
                    ordinaryUsageAllowed = parseAllowed(bucketObj),
                )
            }
        }

        val creditsObj = root.optJSONObject("credits") ?: response.optJSONObject("credits")
        val creditsUnlimited = creditsObj?.optBoolean("unlimited", false) == true
        val creditsText = creditsObj?.let { optStringAny(it, "balance") }
            ?: if (creditsUnlimited) "unlimited" else null
        val allowed = parseAllowed(response) ?: parseAllowed(root)
        val planType = optStringAny(root, "planType", "plan_type")
            ?: optStringAny(response, "planType", "plan_type")
        return CodexRateLimitSnapshot(
            limitId = optStringAny(root, "limitId", "limit_id"),
            primary = parseWindow(root.optJSONObject("primary")),
            secondary = parseWindow(root.optJSONObject("secondary")),
            creditsBalance = creditsText,
            observedAtMillis = nowMillis,
            ordinaryUsageAllowed = allowed,
            bucketsByLimitId = buckets,
            planType = planType,
            creditsUnlimited = creditsUnlimited,
        )
    }

    suspend fun readRateLimits(peer: CodexRpcPeer): CodexRateLimitSnapshot {
        val resp = peer.request("account/rateLimits/read", JSONObject(), timeoutMillis = 12_000L)
        return parseRateLimits(resp)
    }

    /**
     * Cancels an active login attempt cleanly inside `NonCancellable` with an explicit timeout
     * so cancellation from a cancelled coroutine scope still reaches the companion.
     */
    suspend fun cancelLogin(peer: CodexRpcPeer, loginId: String): Boolean {
        if (loginId.isBlank()) return false
        return withContext(NonCancellable) {
            withTimeoutOrNull(6_000L) {
                runCatching {
                    peer.request(
                        method = "account/login/cancel",
                        params = JSONObject().put("loginId", loginId),
                        timeoutMillis = 5_000L,
                        highPriority = true,
                    )
                    true
                }.getOrDefault(false)
            } ?: false
        }
    }

    /**
     * Race-free `account/login/completed` matcher (Section 4.4 / G4).
     *
     * Protects `expected`, `claimed`, and `early` under one short lock so early notifications
     * arriving concurrently with `bindExpectedLoginId` can NEVER be lost, caps early buffering at
     * 8 entries (`LOGIN_EARLY_OVERFLOW`), and always completes the `CompletableDeferred` outside
     * the lock.
     */
    internal class LoginCompletionMatcher {
        private val lock = Any()
        private var expected: String? = null
        private var claimed = false
        private val early = LinkedHashMap<String, JSONObject>()
        private val done = CompletableDeferred<JSONObject>()

        private fun claimLocked(r: Result<JSONObject>): Result<JSONObject>? {
            if (claimed) return null
            claimed = true
            early.clear()
            return r
        }

        private fun publish(result: Result<JSONObject>?) {
            result?.fold(
                onSuccess = { done.complete(it) },
                onFailure = { done.completeExceptionally(it) },
            )
        }

        fun onNotification(params: JSONObject) {
            val id = (params.opt("loginId") as? String)?.trim().orEmpty()
            if (id.isEmpty()) return
            // Retain only minimal safe protocol fields.
            val sanitized = JSONObject()
                .put("loginId", id)
                .put("success", params.optBoolean("success", false))
                .apply {
                    val err = params.optString("error").trim()
                    if (err.isNotEmpty()) put("error", err.take(128))
                }
            publish(
                synchronized(lock) {
                    when {
                        claimed -> null
                        expected == id -> claimLocked(Result.success(sanitized))
                        expected != null || id in early -> null
                        early.size >= MAX_EARLY_BUFFER ->
                            claimLocked(Result.failure(IllegalStateException("LOGIN_EARLY_OVERFLOW")))
                        else -> {
                            early[id] = sanitized
                            null
                        }
                    }
                },
            )
        }

        fun bindExpectedLoginId(rawId: String) {
            val id = rawId.trim()
            require(id.isNotEmpty()) { "EMPTY_LOGIN_ID" }
            publish(
                synchronized(lock) {
                    check(expected == null) { "LOGIN_ID_ALREADY_BOUND" }
                    expected = id
                    val pending = early[id]
                    early.clear()
                    pending?.let { claimLocked(Result.success(it)) }
                },
            )
        }

        fun fail(cause: Throwable) {
            publish(synchronized(lock) { claimLocked(Result.failure(cause)) })
        }

        suspend fun await(): JSONObject = done.await()

        companion object {
            const val MAX_EARLY_BUFFER = 8
        }
    }

    suspend fun run(
        connector: RuntimeConnector,
        relayFactory: () -> HostCodexProxyRelay?,
        partition: String,
        logout: Boolean,
        onChallenge: suspend (String) -> Unit,
    ): String = runDetailed(connector, relayFactory, partition, logout, onChallenge)?.displayLabel.orEmpty()

    suspend fun runDetailed(
        connector: RuntimeConnector,
        relayFactory: () -> HostCodexProxyRelay?,
        partition: String,
        logout: Boolean,
        onChallenge: suspend (String) -> Unit,
    ): CodexManagedAccountInfo? {
        require(UUID.fromString(partition).toString() == partition)
        val bound = connector.bindAndHello().getOrThrow()
        val session = "login_${UUID.randomUUID()}"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var relay: HostCodexProxyRelay? = null
        var channel: RuntimeChannel? = null
        try {
            check("codex_managed" in bound.hello.supportedCapabilities) { "CODEX_UPDATE_REQUIRED" }
            relay = requireNotNull(relayFactory())
            val opened = bound.openChannel(
                spec = RuntimeOpenSpec(
                    sessionId = session,
                    hostEpoch = bound.hello.hostEpoch,
                    registrationPartitionId = partition,
                    fundingMode = "codex_managed",
                    securityLevel = "L1",
                    enableWorkspaceTools = false,
                ),
                accessToken = "",
                proxyRelay = relay,
                approvalPolicy = "never",
                sandboxMode = "read-only",
                codeMode = false,
            )
            channel = opened
            check(opened.accepted) { "CODEX_OPEN_REJECTED" }
            val matcher = LoginCompletionMatcher()
            lateinit var peer: CodexRpcPeer
            peer = CodexRpcPeer(
                hostEpoch = bound.hello.hostEpoch,
                input = ParcelFileDescriptor.AutoCloseInputStream(requireNotNull(opened.protocolReadFd)),
                output = ParcelFileDescriptor.AutoCloseOutputStream(requireNotNull(opened.protocolWriteFd)),
                scope = scope,
                onNotification = {
                    if (it.method == "account/login/completed") matcher.onNotification(it.params)
                },
                onServerRequest = { peer.respondErrorToServerRequest(it.rawId, -32601, "Unsupported") },
                onDisconnected = { matcher.fail(IllegalStateException("CODEX_DISCONNECTED")) },
            )
            peer.use {
                peer.start()
                peer.request(
                    "initialize",
                    JSONObject().put(
                        "clientInfo",
                        JSONObject().put("name", "Kiyori").put("version", "0.1.0"),
                    ),
                )
                peer.notify("initialized")
                if (logout) {
                    peer.request("account/logout")
                    return null
                }
                val challenge = peer.request("account/login/start", JSONObject().put("type", "chatgptDeviceCode"), 30_000)
                val loginId = challenge.optString("loginId").trim()
                val userCode = try {
                    deviceCode(challenge)
                } catch (invalid: Throwable) {
                    if (loginId.isNotEmpty()) cancelLogin(peer, loginId)
                    throw invalid
                }
                matcher.bindExpectedLoginId(loginId)
                onChallenge(userCode)
                val result = try {
                    withTimeout(15 * 60_000L) { matcher.await() }
                } catch (cancel: CancellationException) {
                    cancelLogin(peer, loginId)
                    throw cancel
                } catch (timeout: Throwable) {
                    cancelLogin(peer, loginId)
                    throw timeout
                }
                check(result.optString("loginId") == loginId && result.optBoolean("success")) {
                    "CODEX_LOGIN_FAILED"
                }
                return readAccountInfo(peer)
            }
        } finally {
            scope.cancel()
            withContext(NonCancellable) {
                runCatching { bound.binder.close(session, bound.hello.hostEpoch) }
                runCatching { channel?.close() }
                runCatching { relay?.close() }
                connector.release(bound)
            }
        }
    }
}
