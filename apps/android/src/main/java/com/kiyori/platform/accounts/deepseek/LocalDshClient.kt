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
    private var generation = 0L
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

    private fun rpc(action: String, args: JSONObject = JSONObject()): Any? {
        val method = "account/$action"
        val id = UUID.randomUUID().toString()
        val envelope = JSONObject().put("type", "client-request").put("method", method).put("rpcId", id)
            .put("payload", JSONObject().put("args", args))
        val request = Request.Builder().url("$origin/api/$method")
            .header("Cookie", requireNotNull(session))
            .post(envelope.toString().toRequestBody("application/json".toMediaType())).build()
        return http.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("DSH_UNAVAILABLE")
            val body = response.peekBody(131073).bytes()
            require(body.size <= 131072)
            val message = JSONObject(body.toString(Charsets.UTF_8))
            if (message.getString("type") != "server-response" || message.getString("rpcId") != id) {
                throw SecurityException("DSH_RESPONSE_MISMATCH")
            }
            val result = message.getJSONObject("result")
            check(result.getBoolean("ok"))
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
        return DshAccountHostSnapshot(
            hostId = "DSH", hostEpoch = ++generation, credentialStored = stored, remoteAccepted = label != null,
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
    }
}
