package com.kiyori.runtime.engines.codex

import android.os.ParcelFileDescriptor
import com.kiyori.capability.accounts.IdentityRedactor
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeOpenSpec
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.RuntimeConnector
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class CodexRateLimitWindow(
    val usedPercent: Double?,
    val windowDurationMins: Long?,
    val resetsAtEpochSeconds: Long?,
)

data class CodexRateLimitSnapshot(
    val limitId: String?,
    val primary: CodexRateLimitWindow?,
    val secondary: CodexRateLimitWindow?,
    val creditsBalance: String?,
    val observedAtMillis: Long,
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

    suspend fun requireAccount(peer: CodexRpcPeer): String {
        val account = peer.request("account/read", JSONObject().put("refreshToken", false)).optJSONObject("account")
        check(account?.optString("type") == "chatgpt") { "CODEX_MANAGED_SIGN_IN_REQUIRED" }
        val label = IdentityRedactor.maskEmail(account.optString("email")) ?: "ChatGPT"
        val plan = account.optString("planType").trim().take(32)
        return if (plan.isNotEmpty()) "$label · $plan" else label
    }

    fun deviceCode(reply: JSONObject): String {
        check(reply.optString("type") == "chatgptDeviceCode" &&
            reply.optString("verificationUrl").trimEnd('/') == DEVICE_URL &&
            reply.optString("loginId").isNotBlank()) { "CODEX_INVALID_CHALLENGE" }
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

    fun parseRateLimits(response: JSONObject, nowMillis: Long = System.currentTimeMillis()): CodexRateLimitSnapshot {
        val root = response.optJSONObject("rateLimits") ?: response
        fun parseWindow(obj: JSONObject?): CodexRateLimitWindow? {
            if (obj == null) return null
            val used = if (obj.has("usedPercent") && !obj.isNull("usedPercent")) obj.optDouble("usedPercent").takeIf { !it.isNaN() } else null
            val mins = if (obj.has("windowDurationMins") && !obj.isNull("windowDurationMins")) obj.optLong("windowDurationMins").takeIf { it > 0L } else null
            val resets = if (obj.has("resetsAt") && !obj.isNull("resetsAt")) obj.optLong("resetsAt").takeIf { it > 0L } else null
            if (used == null && mins == null && resets == null) return null
            return CodexRateLimitWindow(used, mins, resets)
        }
        val creditsObj = root.optJSONObject("credits")
        val creditsText = creditsObj?.optString("balance")?.takeIf { it.isNotBlank() && it != "null" }
            ?: if (creditsObj?.optBoolean("unlimited", false) == true) "unlimited" else null
        return CodexRateLimitSnapshot(
            limitId = root.optString("limitId").takeIf { it.isNotBlank() && it != "null" },
            primary = parseWindow(root.optJSONObject("primary")),
            secondary = parseWindow(root.optJSONObject("secondary")),
            creditsBalance = creditsText,
            observedAtMillis = nowMillis,
        )
    }

    suspend fun readRateLimits(peer: CodexRpcPeer): CodexRateLimitSnapshot {
        val resp = peer.request("account/rateLimits/read", JSONObject(), timeoutMillis = 12_000L)
        return parseRateLimits(resp)
    }

    suspend fun cancelLogin(peer: CodexRpcPeer, loginId: String) {
        if (loginId.isBlank()) return
        runCatching {
            peer.request("account/login/cancel", JSONObject().put("loginId", loginId), timeoutMillis = 6_000L, highPriority = true)
        }
    }

    /**
     * Matches `account/login/completed` strictly by `loginId`, buffering notifications that arrive
     * BEFORE `account/login/start` returns so early completions are never dropped and unrelated
     * loginIds can never hijack an active login attempt.
     */
    internal class LoginCompletionMatcher {
        private val earlyByLoginId = ConcurrentHashMap<String, JSONObject>()
        @Volatile private var expectedLoginId: String? = null
        private val deferred = CompletableDeferred<JSONObject>()

        fun onNotification(params: JSONObject) {
            val id = params.optString("loginId").trim()
            if (id.isEmpty()) return
            val target = expectedLoginId
            if (target != null) {
                if (id == target) deferred.complete(params)
            } else {
                earlyByLoginId[id] = params
            }
        }

        fun bindExpectedLoginId(loginId: String) {
            expectedLoginId = loginId
            earlyByLoginId.remove(loginId)?.let { deferred.complete(it) }
        }

        fun fail(error: Throwable) {
            deferred.completeExceptionally(error)
        }

        suspend fun await(): JSONObject = deferred.await()
    }

    suspend fun run(
        connector: RuntimeConnector,
        relayFactory: () -> HostCodexProxyRelay?,
        partition: String,
        logout: Boolean,
        onChallenge: suspend (String) -> Unit,
    ): String {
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
                peer.request("initialize", JSONObject().put("clientInfo",
                    JSONObject().put("name", "Kiyori").put("version", "0.1.0")))
                peer.notify("initialized")
                if (logout) {
                    peer.request("account/logout")
                    return ""
                }
                val challenge = peer.request("account/login/start", JSONObject().put("type", "chatgptDeviceCode"), 30_000)
                val loginId = challenge.getString("loginId")
                matcher.bindExpectedLoginId(loginId)
                onChallenge(deviceCode(challenge))
                val result = try {
                    withTimeout(15 * 60_000L) { matcher.await() }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    cancelLogin(peer, loginId)
                    throw cancel
                }
                check(result.optString("loginId") == loginId && result.optBoolean("success")) {
                    "CODEX_LOGIN_FAILED"
                }
                return requireAccount(peer)
            }
        } finally {
            scope.cancel()
            runCatching { bound.binder.close(session, bound.hello.hostEpoch) }
            runCatching { channel?.close() }
            runCatching { relay?.close() }
            connector.release(bound)
        }
    }
}
