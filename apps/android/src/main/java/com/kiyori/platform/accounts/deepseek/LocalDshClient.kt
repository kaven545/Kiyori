package com.kiyori.platform.accounts.deepseek

import com.kiyori.capability.accounts.DeepSeekBalanceEntry
import com.kiyori.capability.accounts.DeepSeekBalanceSnapshot
import com.kiyori.capability.accounts.IdentityRedactor
import java.io.IOException
import java.net.Proxy
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Explicit dsh web pairing. No browser cookies, port discovery, redirects or disk session. */
internal class LocalDshClient(private val version: String) : DshAccountRemoteClient {
    private val mutex = Mutex()
    @Volatile private var socket: Socket? = null
    @Volatile private var session: String? = null
    @Volatile private var pairingEpoch = 0L
    @Volatile private var transportEpoch = 0L
    @Volatile private var accountRevision = 0L
    @Volatile private var snapshotRevision = 0L
    private var registration = ""
    override val isHostAvailable get() = session != null
    @Volatile override var origin = ""
        private set

    // A port can be rebound by another UID. Never forward a session on a replacement connection.
    private val http = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).retryOnConnectionFailure(false)
        .followRedirects(false).callTimeout(20, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val connection = requireNotNull(chain.connection()).socket()
            if (chain.request().method == "GET") socket = connection
            else if (connection !== socket) throw IOException("DSH_REPAIR_REQUIRED")
            chain.proceed(chain.request())
        }.build()

    private suspend fun <T> call(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is IOException || e is SecurityException) disconnect()
                Result.failure(IllegalStateException("DSH_REQUEST_FAILED"))
            }
        }
    }

    private fun disconnect() {
        session = null
        socket = null
        origin = ""
        // Always bump pairingEpoch & transportEpoch on disconnect so in-flight/queued calls fail closed.
        pairingEpoch += 1L
        transportEpoch += 1L
        http.connectionPool.evictAll()
    }

    override suspend fun unpair() = call { disconnect() }

    override suspend fun pair(launch: String) = call {
        disconnect()
        val match = requireNotNull(launchPattern.matchEntire(launch.trim()))
        val port = match.groupValues[1].toInt()
        require(port in 1024..65535)
        val authority = "127.0.0.1:$port"
        val endpoint = "http://$authority"
        val name = "dsh-auth-" + Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(authority.toByteArray()),
        )
        val request = Request.Builder().url("$endpoint/?token=${match.groupValues[2]}").build()
        val cookie = http.newCall(request).execute().use { response ->
            require(response.code in setOf(302, 303))
            Cookie.parseAll(request.url, response.headers).single {
                it.name == name && it.hostOnly && it.path == "/" && it.httpOnly && it.value.isNotBlank()
            }
        }
        origin = endpoint
        session = "${cookie.name}=${cookie.value}"
        registration = "dsh_${UUID.randomUUID()}"
        try {
            snapshot(rpc("getState") as JSONObject)
        } catch (e: Exception) {
            disconnect()
            throw e
        }
    }

    override fun sessionTransport(): DshSessionTransport = scopedSessionTransport

    fun pluginTransport(): DshPluginTransport = scopedPluginTransport

    private val scopedPluginTransport = object : DshPluginTransport {
        override val isHostAvailable: Boolean get() = this@LocalDshClient.isHostAvailable
        override val hostEpoch: Long get() = transportEpoch
        override val supportsParallelCancel: Boolean = false

        override suspend fun probePluginCapability(): DshPluginCapabilityProbe {
            val epochNow = transportEpoch
            if (!this@LocalDshClient.isHostAvailable) {
                return DshPluginCapabilityProbe(
                    hostPaired = false,
                    readSupported = false,
                    writeSupported = false,
                    supportsParallelCancel = false,
                    hostEpoch = epochNow,
                    diagnosticCode = "HOST_NOT_PAIRED",
                )
            }
            val listed = call {
                check(transportEpoch == epochNow) { "DSH_HOST_EPOCH_STALE" }
                rawRpc("plugins/listBundles", JSONObject())
            }
            if (listed.isFailure) {
                return DshPluginCapabilityProbe(
                    hostPaired = true,
                    readSupported = false,
                    writeSupported = false,
                    supportsParallelCancel = false,
                    hostEpoch = transportEpoch,
                    diagnosticCode = "PLUGIN_ENDPOINTS_UNSUPPORTED",
                )
            }
            return DshPluginCapabilityProbe(
                hostPaired = true,
                readSupported = true,
                // Single pinned HTTP/1.1 connection cannot safely multiplex a 30-min install with cancel;
                // keep host writes gated at BOTH capability probe AND inner transport layer (R10).
                writeSupported = false,
                supportsParallelCancel = false,
                hostEpoch = transportEpoch,
                diagnosticCode = "READ_ONLY_VERIFIED",
            )
        }

        override suspend fun callPluginRpc(method: String, args: JSONObject, expectedHostEpoch: Long): Result<Any?> {
            // R10: First-stage fast check + mandatory inner re-check inside mutex right before wire write.
            if (method !in ALLOWED_PLUGIN_READ_METHODS) {
                return Result.failure(SecurityException("DSH_PLUGIN_WRITE_DISABLED"))
            }
            if (expectedHostEpoch != transportEpoch) {
                return Result.failure(IllegalStateException("DSH_HOST_EPOCH_STALE"))
            }
            return call {
                // Re-verify transport epoch & read-only allowlist AFTER acquiring mutex so delayed requests
                // can never leak onto a newly paired host or execute write methods.
                if (method !in ALLOWED_PLUGIN_READ_METHODS) {
                    throw SecurityException("DSH_PLUGIN_WRITE_DISABLED")
                }
                if (expectedHostEpoch != transportEpoch || session == null) {
                    throw IllegalStateException("DSH_HOST_EPOCH_STALE")
                }
                rawRpc(method, args)
            }
        }
    }

    private val scopedSessionTransport = object : DshSessionTransport {
        override val isHostAvailable: Boolean get() = this@LocalDshClient.isHostAvailable
        override val origin: String get() = this@LocalDshClient.origin
        override val hostEpoch: Long get() = transportEpoch

        override suspend fun callSessionRpc(method: String, args: JSONObject): Result<Any?> {
            val capturedEpoch = transportEpoch
            if (method !in ALLOWED_SESSION_METHODS) {
                return Result.failure(SecurityException("DSH_SESSION_METHOD_NOT_ALLOWED"))
            }
            return call {
                if (capturedEpoch != transportEpoch || session == null) {
                    throw IllegalStateException("DSH_HOST_EPOCH_STALE")
                }
                rawRpc(method, args)
            }
        }

        override suspend fun probeSessionCapability(): DshSessionCapabilityProbe {
            if (!this@LocalDshClient.isHostAvailable) {
                return DshSessionCapabilityProbe(
                    hostPaired = false,
                    accountSignedIn = false,
                    sessionProtocolSupported = false,
                    hostEpoch = transportEpoch,
                    diagnosticCode = "HOST_NOT_PAIRED",
                    hostReachable = false,
                    catalogVerified = false,
                    sessionTransportVerified = false,
                    promptVerified = false,
                )
            }
            val accountState = getState().getOrNull()
            val signedIn = accountState?.credentialStored == true && accountState.remoteAccepted
            val capResult = call { rawRpc("session/capabilities", JSONObject()) }
            val sessionListFallback = if (capResult.isFailure) {
                call { rawRpc("session/list", JSONObject().put("limit", 1)) }
            } else {
                null
            }
            return evaluateDshSessionCapabilityProbe(
                hostPaired = true,
                accountSignedIn = signedIn,
                hostEpoch = transportEpoch,
                capabilitiesResult = capResult,
                sessionListFallbackResult = sessionListFallback,
            )
        }
    }

    private fun rpc(action: String, args: JSONObject = JSONObject()): Any? =
        rawRpc("account/$action", args)

    private fun rawRpc(method: String, args: JSONObject = JSONObject()): Any? {
        val id = UUID.randomUUID().toString()
        val envelope = JSONObject().put("type", "client-request").put("method", method).put("rpcId", id)
            .put("payload", JSONObject().put("args", args))
        val request = Request.Builder().url("$origin/api/$method")
            .header("Cookie", requireNotNull(session))
            .post(envelope.toString().toRequestBody("application/json".toMediaType())).build()
        return http.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("DSH_UNAVAILABLE_${response.code}")
            val body = response.peekBody(524289).bytes()
            require(body.size <= 524288)
            val message = JSONObject(body.toString(Charsets.UTF_8))
            if (message.getString("type") != "server-response" || message.getString("rpcId") != id) {
                throw SecurityException("DSH_RESPONSE_MISMATCH")
            }
            val result = message.getJSONObject("result")
            check(result.getBoolean("ok")) {
                result.optJSONObject("error")?.optString("code")?.takeIf { it.isNotBlank() } ?: "DSH_RPC_ERROR"
            }
            result.opt("value")
        }
    }

    private fun client(locale: String = Locale.getDefault().toLanguageTag()) = JSONObject().put(
        "client", JSONObject().put("version", version).put("locale", locale)
            .put("timezoneOffsetSeconds", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000),
    )

    private fun profile(): String? {
        val result = rpc("getProfile", client()) as? JSONObject ?: return null
        if (result.optString("status") != "ready") return null
        val id = result.getJSONObject("value").optString("id").takeIf { it.isNotBlank() && it != "null" }
        return id?.let(IdentityRedactor::maskSubject)
    }

    private fun snapshot(view: JSONObject): DshAccountHostSnapshot {
        val stored = when (view.getString("status")) {
            "signed-out" -> false
            "credential-stored" -> true
            else -> error("DSH_UNKNOWN_STATUS")
        }
        val attempt = view.optJSONObject("attempt")
        val phase = when (attempt?.getString("phase")) {
            null -> DshSignInPhase.IDLE
            "initializing" -> DshSignInPhase.INITIALIZING
            "waiting-browser" -> DshSignInPhase.WAITING_BROWSER
            "exchanging" -> DshSignInPhase.EXCHANGING
            "committing" -> DshSignInPhase.COMMITTING
            "succeeded" -> DshSignInPhase.SUCCEEDED
            "expired" -> DshSignInPhase.EXPIRED
            "cancelled" -> DshSignInPhase.CANCELLED
            "failed" -> DshSignInPhase.FAILED
            else -> error("DSH_UNKNOWN_PHASE")
        }
        val label = if (stored) profile() else null
        snapshotRevision += 1L
        return DshAccountHostSnapshot(
            hostId = "DSH", hostEpoch = transportEpoch, credentialStored = stored, remoteAccepted = label != null,
            registrationId = registration.takeIf { stored }, maskedProfileLabel = label, phase = phase,
            attemptId = attempt?.getString("id"), authorizeUrl = attempt?.optString("authorizeUrl"),
        )
    }

    // Keep the pinned connection alive without querying the external profile on every tick.
    override suspend fun checkPairing() = call {
        check(rpc("getState") is JSONObject)
    }

    override suspend fun getState() = call { snapshot(rpc("getState") as JSONObject) }

    override suspend fun startSignIn(callbackOrigin: String, clientVersion: String, localeTag: String) = call {
        require(callbackOrigin == origin && clientVersion == version)
        snapshot(rpc("startSignIn", client(localeTag).put("callbackOrigin", origin).put("loginSource", "web")) as JSONObject)
    }

    override suspend fun cancelSignIn(attemptId: String) = call {
        snapshot(rpc("cancelSignIn", JSONObject().put("attemptId", attemptId)) as JSONObject)
    }

    override suspend fun signOut() = call {
        check(rpc("hasRunningAccountTasks") == false)
        check((rpc("signOut", client()) as JSONObject).getString("status") == "signed-out")
    }

    override suspend fun getProfile() = call { requireNotNull(profile()) }

    override suspend fun getBalance() = call {
        val result = rpc("getBalance", client()) as JSONObject
        check(result.getString("status") == "ready")
        val entries = buildList {
            for (key in listOf("value", "bonusWallets")) {
                val array = result.optJSONArray(key) ?: continue
                for (i in 0 until array.length()) {
                    val wallet = array.getJSONObject(i)
                    val amount = wallet.getString("balance")
                    add(DeepSeekBalanceEntry(wallet.getString("currency"), amount,
                        if (key == "bonusWallets") amount else "", if (key == "value") amount else ""))
                }
            }
        }
        DeepSeekBalanceSnapshot("DSH", entries.isNotEmpty(), entries, System.currentTimeMillis())
    }

    companion object {
        private val launchPattern = Regex("""http://127\.0\.0\.1:([1-9][0-9]{3,4})/\?token=([A-Za-z0-9._~-]{12,512})""")
        private val ALLOWED_SESSION_METHODS = setOf(
            "models/catalog",
            "session/capabilities",
            "session/list",
            "session/state",
            "session/create",
            "session/selectModel",
            "session/get",
            "session/prompt",
            "session/cancel",
            "session/updateQueue",
            "session/follow",
            "session/watch",
            "session/events",
            "\$events/result",
        )
        // R10: Only read-only plugin discovery methods are permitted on the single pinned HTTP transport.
        private val ALLOWED_PLUGIN_READ_METHODS = setOf(
            "plugins/listBundles",
            "plugins/inspect",
        )
    }
}

data class DshPluginCapabilityProbe(
    val hostPaired: Boolean,
    val readSupported: Boolean,
    val writeSupported: Boolean,
    val supportsParallelCancel: Boolean,
    val hostEpoch: Long,
    val diagnosticCode: String,
)

interface DshPluginTransport {
    val isHostAvailable: Boolean
    val hostEpoch: Long
    val supportsParallelCancel: Boolean
    suspend fun probePluginCapability(): DshPluginCapabilityProbe
    suspend fun callPluginRpc(method: String, args: JSONObject = JSONObject(), expectedHostEpoch: Long = hostEpoch): Result<Any?>
}

/**
 * Pure S14 / X01 session capability probe evaluator.
 *
 * When `session/capabilities` fails and only `session/list` responds, the host is still paired
 * and account/balance features remain usable, but `sessionProtocolSupported` and
 * `sessionTransportVerified` MUST remain `false` with `diagnosticCode = "SESSION_TRANSPORT_UNVERIFIED"`
 * rather than falsely advertising session protocol readiness.
 */
internal fun evaluateDshSessionCapabilityProbe(
    hostPaired: Boolean,
    accountSignedIn: Boolean,
    hostEpoch: Long,
    capabilitiesResult: Result<Any?>,
    sessionListFallbackResult: Result<Any?>?,
): DshSessionCapabilityProbe {
    if (!hostPaired) {
        return DshSessionCapabilityProbe(
            hostPaired = false,
            accountSignedIn = false,
            sessionProtocolSupported = false,
            hostEpoch = hostEpoch,
            diagnosticCode = "HOST_NOT_PAIRED",
            hostReachable = false,
            catalogVerified = false,
            sessionTransportVerified = false,
            promptVerified = false,
        )
    }
    if (capabilitiesResult.isFailure) {
        val listReachable = sessionListFallbackResult?.isSuccess == true
        return DshSessionCapabilityProbe(
            hostPaired = true,
            accountSignedIn = accountSignedIn,
            sessionProtocolSupported = false,
            hostEpoch = hostEpoch,
            diagnosticCode = when {
                !accountSignedIn -> "ACCOUNT_SIGNED_OUT"
                listReachable -> "SESSION_TRANSPORT_UNVERIFIED"
                else -> "SESSION_PROTOCOL_UNSUPPORTED"
            },
            hostReachable = true,
            catalogVerified = false,
            sessionTransportVerified = false,
            promptVerified = false,
        )
    }
    val capObj = capabilitiesResult.getOrNull() as? JSONObject
    if (capObj == null) {
        return DshSessionCapabilityProbe(
            hostPaired = true,
            accountSignedIn = accountSignedIn,
            sessionProtocolSupported = false,
            hostEpoch = hostEpoch,
            diagnosticCode = if (accountSignedIn) "SESSION_TRANSPORT_UNVERIFIED" else "ACCOUNT_SIGNED_OUT",
            hostReachable = true,
            catalogVerified = false,
            sessionTransportVerified = false,
            promptVerified = false,
        )
    }
    val explicitTransport = when {
        capObj.has("sessionTransportVerified") -> capObj.optBoolean("sessionTransportVerified", false)
        capObj.has("sessionProtocolSupported") -> capObj.optBoolean("sessionProtocolSupported", false)
        else -> true
    }
    val protocolVer = capObj.optString("protocolVersion").takeIf { it.isNotBlank() } ?: "v1"
    val models = buildList {
        val arr = capObj.optJSONArray("models")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                val id = when (item) {
                    is String -> item.trim()
                    is JSONObject -> item.optString("id").ifBlank { item.optString("model") }.trim()
                    else -> ""
                }
                if (id.isNotEmpty()) add(id)
            }
        }
    }
    return DshSessionCapabilityProbe(
        hostPaired = true,
        accountSignedIn = accountSignedIn,
        sessionProtocolSupported = explicitTransport,
        protocolVersion = protocolVer,
        hostEpoch = hostEpoch,
        availableModels = models,
        diagnosticCode = when {
            !accountSignedIn -> "ACCOUNT_SIGNED_OUT"
            !explicitTransport -> "SESSION_TRANSPORT_UNVERIFIED"
            else -> "READY"
        },
        hostReachable = true,
        catalogVerified = models.isNotEmpty(),
        sessionTransportVerified = explicitTransport,
        promptVerified = capObj.optBoolean("promptVerified", false),
    )
}
