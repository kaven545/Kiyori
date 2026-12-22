package com.kiyori.runtime.engines.codex

import android.os.ParcelFileDescriptor
import com.kiyori.capability.accounts.IdentityRedactor
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeOpenSpec
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.RuntimeConnector
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** Device authorization runs in the companion. The host never reads the managed OAuth credentials. */
internal object ManagedCodexLogin {
    const val DEVICE_URL = "https://auth.openai.com/codex/device"

    fun provider(partition: String?) = if (partition == null) "openai_chatgpt_plan" else "openai"

    suspend fun requireAccount(peer: CodexRpcPeer): String {
        val account = peer.request("account/read", JSONObject().put("refreshToken", false)).optJSONObject("account")
        check(account?.optString("type") == "chatgpt") { "CODEX_MANAGED_SIGN_IN_REQUIRED" }
        val label = IdentityRedactor.maskEmail(account.optString("email")) ?: "ChatGPT"
        return "$label · ${account.optString("planType").take(32)}"
    }

    fun deviceCode(reply: JSONObject): String {
        check(reply.optString("type") == "chatgptDeviceCode" &&
            reply.optString("verificationUrl").trimEnd('/') == DEVICE_URL &&
            reply.optString("loginId").isNotBlank()) { "CODEX_INVALID_CHALLENGE" }
        return reply.getString("userCode").also {
            check(it.matches(Regex("[A-Za-z0-9-]{4,32}"))) { "CODEX_INVALID_CHALLENGE" }
        }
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
            val completion = CompletableDeferred<JSONObject>()
            lateinit var peer: CodexRpcPeer
            peer = CodexRpcPeer(
                hostEpoch = bound.hello.hostEpoch,
                input = ParcelFileDescriptor.AutoCloseInputStream(requireNotNull(opened.protocolReadFd)),
                output = ParcelFileDescriptor.AutoCloseOutputStream(requireNotNull(opened.protocolWriteFd)),
                scope = scope,
                onNotification = {
                    if (it.method == "account/login/completed") completion.complete(it.params)
                },
                onServerRequest = { peer.respondErrorToServerRequest(it.rawId, -32601, "Unsupported") },
                onDisconnected = { completion.completeExceptionally(IllegalStateException("CODEX_DISCONNECTED")) },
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
                onChallenge(deviceCode(challenge))
                val result = withTimeout(15 * 60_000L) { completion.await() }
                check(result.optString("loginId") == challenge.getString("loginId") && result.optBoolean("success")) {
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
