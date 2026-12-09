package com.kiyori.platform.accounts.kiyori

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.ai.assistance.operit.BuildConfig
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

internal const val MODEL_TOOL_ENTITLEMENT = "toolbox.model"
internal class AccountRequestException(val code: String) : IOException(code)

internal data class AccountView(
    val configured: Boolean,
    val nickname: String? = null,
    val uid: String? = null,
    val deviceId: String? = null,
    val state: String = "signed_out",
    val offlineUntil: Long? = null,
    val expiresAt: String? = null,
    val plan: String? = null,
    val modules: Set<String> = emptySet(),
)

internal class KiyoriAccountRepository private constructor(private val context: Context) {
    private val mutex = Mutex()
    private val store = EncryptedKiyoriAccount(context)
    private val origin = BuildConfig.KIYORI_ACCOUNT_ORIGIN.toHttpUrlOrNull()?.takeIf {
        it.encodedPath == "/" && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null &&
            (it.isHttps || BuildConfig.DEBUG && it.host in setOf("localhost", "127.0.0.1", "::1", "10.0.2.2"))
    }
    private val verifier by lazy { KiyoriTicketVerifier(BuildConfig.KIYORI_ACCOUNT_TICKET_KEYS) }
    private val transport by lazy {
        KiyoriNetworkProxyManager.getInstance(context).applyDynamicRoute(
            OkHttpClient.Builder()
                .callTimeout(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false),
            KiyoriNetworkModule.APP_SERVICES,
        ).build()
    }
    private val mutableView = MutableStateFlow(AccountView(origin != null))
    val view: StateFlow<AccountView> = mutableView
    @Volatile private var loaded = false
    @Volatile private var gate: Pair<JSONObject, VerifiedEntitlement>? = null
    private var cache: JSONObject? = null
    private var verified: VerifiedEntitlement? = null

    suspend fun initialize() = serialized { loadLocked() }

    suspend fun refreshLocalState() = serialized {
        loadLocked()
        val (session, ticket) = gate ?: return@serialized
        val error = localEntitlementError(session, ticket) ?: return@serialized
        verified = null
        render(error)
    }

    suspend fun registrationEnabled(): Boolean = json("auth/registration").getBoolean("registration_enabled")

    suspend fun login(login: String, password: String) = serialized {
        loadLocked()
        val tokens = post("auth/login", JSONObject().put("login", login).put("password", password))
        val profile = tokens.getJSONObject("profile")
        try {
            val key = AccountDeviceKey(profile.getString("id"))
            val label = listOf(Build.MANUFACTURER, Build.MODEL).filter(String::isNotBlank)
                .joinToString(" ").take(64).ifBlank { "Android" }
            val proof = proof(key, tokens, "register", label, accountEncode(key.publicKey(create = true).encoded))
            val device = post("devices/register", JSONObject().put("label", label).put("proof", proof), tokens)
            tokens.put("device_id", device.getString("device_id")).put("origin", origin.toString())
            writeLocked(tokens)
            try {
                refreshEntitlementLocked()
            } catch (error: AccountRequestException) {
                if (error.code !in absentEntitlement) throw error
            }
        } catch (error: Exception) {
            if (cache !== tokens) {
                try { post("auth/logout", JSONObject(), tokens) } catch (_: IOException) { /* session is short-lived */ }
            }
            throw error
        }
    }

    suspend fun register(login: String, password: String, nickname: String, invitation: String) {
        post("auth/register", JSONObject().put("login", login).put("password", password)
            .put("nickname", nickname).put("invitation", invitation))
        this.login(login, password)
    }

    suspend fun logout() = serialized {
        loadLocked()
        val session = cache
        gate = null
        store.clear()
        cache = null
        verified = null
        render("signed_out")
        if (session != null) {
            try { post("auth/logout", JSONObject(), session) } catch (_: IOException) { /* local logout remains authoritative */ }
        }
    }

    suspend fun updateNickname(value: String) = serialized {
        val session = currentSessionLocked()
        val profile = json("me", "PATCH", JSONObject().put("nickname", value.trim()), session)
        writeLocked(JSONObject(session.toString()).put("profile", profile))
    }

    suspend fun refreshEntitlement() = serialized {
        loadLocked()
        refreshEntitlementLocked()
    }

    suspend fun redeem(raw: String) = serialized {
        if (raw.trim().any { it.code > 127 }) throw AccountRequestException("code_unavailable")
        val code = raw.trim().uppercase(java.util.Locale.ROOT)
        if (!code.matches(codePattern)) throw AccountRequestException("code_unavailable")
        var session = currentSessionLocked()
        val fingerprint = accountDigest(code)
        val pending = session.optJSONObject("pending")
        val requestKey = if (pending?.optString("digest") == fingerprint) pending.getString("key") else UUID.randomUUID().toString()
        session = JSONObject(session.toString()).put("pending", JSONObject().put("digest", fingerprint).put("key", requestKey))
        writeLocked(session)
        val key = keyFor(session)
        val proof = proof(key, session, "redeem", "$code\n$requestKey")
        val response = post("licenses/redeem", JSONObject().put("code", code).put("request_key", requestKey).put("proof", proof), session)
        acceptLocked(session, response, key, removePending = true)
    }

    suspend fun devices(): JSONArray = serialized {
        JSONArray(call("devices", "GET", null, currentSessionLocked()))
    }

    suspend fun requestMigration(source: String, reason: String) = serialized {
        require(source.matches(Regex("[0-9a-f-]{36}")))
        val session = currentSessionLocked()
        val value = reason.trim()
        val proof = proof(keyFor(session), session, "migrate", "$source\n$value")
        post("devices/$source/migration-requests", JSONObject().put("reason", value).put("proof", proof), session)
        Unit
    }

    suspend fun requireEntitlement(module: String): Boolean = withContext(Dispatchers.IO) {
        if (!loaded) initialize()
        // Refresh can wait on the network. A verified, unexpired local ticket remains usable.
        val active = gate ?: return@withContext false
        val (session, ticket) = active
        module in ticket.modules && localEntitlementError(session, ticket) == null && gate === active
    }

    private fun localEntitlementError(session: JSONObject, ticket: VerifiedEntitlement): String? {
        val now = trustedTime(session) ?: return "license_expired"
        if (now >= ticket.validUntil) return "license_expired"
        val currentThumbprint = try {
            accountEncode(accountDigest(keyFor(session).publicKey(create = false).encoded))
        } catch (_: Exception) {
            return "device_key_missing"
        }
        return if (currentThumbprint == ticket.deviceThumbprint) null else "device_key_missing"
    }

    private suspend fun refreshEntitlementLocked() {
        try {
            val session = currentSessionLocked()
            val key = keyFor(session)
            val proof = proof(key, session, "ticket", "")
            acceptLocked(session, post("entitlements/refresh", JSONObject().put("proof", proof), session), key)
        } catch (error: AccountRequestException) {
            if (error.code in absentEntitlement || error.code in setOf("account_blocked", "device_revoked", "device_key_missing", "invalid_ticket")) {
                gate = null
                val replacement = cache?.let { JSONObject(it.toString()) }
                replacement?.remove("ticket")
                if (error.code == "license_missing") {
                    replacement?.remove("plan")
                    replacement?.remove("licenseExpiry")
                }
                if (replacement != null) writeLocked(replacement)
                verified = null
                render(error.code)
            }
            throw error
        } catch (error: IOException) {
            render(if (verified != null) "active_offline" else "network_error")
            throw error
        }
    }

    private suspend fun currentSessionLocked(): JSONObject {
        loadLocked()
        val session = cache ?: throw AccountRequestException("signed_out")
        val expiresAt = Instant.parse(session.getString("expires_at")).epochSecond
        val time = trustedTime(session) ?: Instant.now().epochSecond
        if (expiresAt - time > 30 && (!session.has("serverTime") || trustedTime(session) != null)) return session
        val token = session.getString("refresh_token")
        val input = JSONObject().put("refresh_token", token)
        val challenge = post("auth/refresh/challenge", input)
        val proof = keyFor(session).proof(challenge, "refresh", accountDigest(token))
        val rotated = post("auth/refresh", input.put("proof", proof))
        require(rotated.getJSONObject("profile").getString("id") == session.getJSONObject("profile").getString("id"))
        require(rotated.getString("device_id") == session.getString("device_id"))
        val next = JSONObject(session.toString())
        for (field in listOf("access_token", "refresh_token", "expires_at", "profile")) next.put(field, rotated.get(field))
        writeLocked(next)
        return next
    }

    private suspend fun proof(key: AccountDeviceKey, session: JSONObject, purpose: String, subject: String, public: String? = null): JSONObject {
        val digest = accountDigest(subject)
        val input = JSONObject().put("purpose", purpose).put("payload", digest)
        if (public != null) input.put("public_key", public)
        return key.proof(post("devices/challenge", input, session), purpose, digest)
    }

    private fun acceptLocked(session: JSONObject, response: JSONObject, key: AccountDeviceKey, removePending: Boolean = false) {
        val candidate = JSONObject(session.toString())
        candidate.put("ticket", response.getString("ticket"))
        val license = response.getJSONObject("license")
        candidate.put("plan", license.getString("plan"))
        candidate.put("licenseExpiry", license.optString("expires_at", "").takeUnless { license.isNull("expires_at") })
        candidate.put("serverTime", Instant.parse(response.getString("server_time")).epochSecond)
        candidate.put("clockElapsed", SystemClock.elapsedRealtime())
        candidate.put("clockWall", System.currentTimeMillis())
        candidate.put("bootCount", bootCount())
        val checked = try {
            verify(candidate, key)
        } catch (_: Exception) {
            gate = null
            val invalid = JSONObject(session.toString())
            invalid.remove("ticket")
            writeLocked(invalid)
            verified = null
            render("invalid_ticket")
            throw AccountRequestException("invalid_ticket")
        }
        candidate.put("seenLicense", checked.license).put("seenRevision", checked.revision)
        if (removePending) candidate.remove("pending")
        writeLocked(candidate)
        verified = checked
        render("active_online")
    }

    private fun verify(session: JSONObject, key: AccountDeviceKey): VerifiedEntitlement = verifier.verify(
        session.getString("ticket"), session.getJSONObject("profile").getString("id"), session.getString("device_id"),
        accountEncode(accountDigest(key.publicKey(create = false).encoded)),
        requireNotNull(trustedTime(session)), session.optString("seenLicense"), session.optLong("seenRevision"),
    )

    private fun trustedTime(record: JSONObject): Long? {
        if (!record.has("serverTime") || record.optInt("bootCount", -1) == -1 || record.optInt("bootCount") != bootCount()) return null
        val elapsed = SystemClock.elapsedRealtime() - record.getLong("clockElapsed")
        if (elapsed < 0 || System.currentTimeMillis() + 120_000 < record.getLong("clockWall") + elapsed) return null
        return record.getLong("serverTime") + elapsed / 1_000
    }

    private fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private fun keyFor(session: JSONObject) = AccountDeviceKey(session.getJSONObject("profile").getString("id"))

    private fun writeLocked(record: JSONObject) {
        store.write(record)
        val previousUser = cache?.optJSONObject("profile")?.optString("id")
        val nextUser = record.optJSONObject("profile")?.optString("id")
        if (previousUser != nextUser || cache?.optString("device_id") != record.optString("device_id") || !record.has("ticket")) verified = null
        cache = record
        render(if (verified == null) "license_missing" else mutableView.value.state)
    }

    private fun loadLocked() {
        if (loaded) return
        try {
            if (origin == null) return
            cache = store.read()?.takeIf { it.optString("origin") == origin.toString() }
            val session = cache ?: return
            if (session.has("ticket")) {
                if (trustedTime(session) == null) render("license_expired")
                else {
                    verified = verify(session, keyFor(session))
                    render("active_offline")
                }
            } else render("license_missing")
        } catch (error: Exception) {
            verified = null
            render(if (error is AccountRequestException) error.code else "account_cache_invalid")
        } finally {
            loaded = true
        }
    }

    private fun render(status: String) {
        val session = cache
        val profile = session?.optJSONObject("profile")
        val ticket = verified
        gate = if (session != null && ticket != null) {
            gate?.takeIf { it.first === session && it.second === ticket } ?: (session to ticket)
        } else {
            null
        }
        mutableView.value = AccountView(
            configured = origin != null, nickname = profile?.optString("nickname"), uid = profile?.optString("uid"),
            deviceId = session?.optString("device_id"), state = status, offlineUntil = ticket?.validUntil,
            expiresAt = session?.optString("licenseExpiry")?.takeIf(String::isNotBlank),
            plan = session?.optString("plan")?.takeIf(String::isNotBlank), modules = ticket?.modules.orEmpty(),
        )
    }

    private suspend fun <T> serialized(block: suspend () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private suspend fun json(path: String, method: String = "GET", body: JSONObject? = null, session: JSONObject? = null): JSONObject {
        val response = call(path, method, body, session)
        return if (response.isEmpty()) JSONObject() else JSONObject(response)
    }

    private suspend fun post(path: String, body: JSONObject, session: JSONObject? = null) = json(path, "POST", body, session)

    private suspend fun call(path: String, method: String, body: JSONObject?, session: JSONObject?): String =
        suspendCancellableCoroutine { continuation ->
            val address = origin
            if (address == null) {
                continuation.resumeWithException(AccountRequestException("account_unconfigured"))
                return@suspendCancellableCoroutine
            }
            val url = address.newBuilder().addPathSegments("api/v1/$path").build()
            val request = Request.Builder().url(url).method(method, body?.toString()?.toRequestBody(jsonMime)).apply {
                if (session != null) header("Authorization", "Bearer ${session.getString("access_token")}")
            }.build()
            val call = transport.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val output = response.use {
                            val source = it.body.source()
                            if (source.request(96_001)) throw AccountRequestException("response_too_large")
                            val text = source.readUtf8()
                            if (!it.isSuccessful) {
                                val code = runCatching { JSONObject(text).getString("code") }.getOrDefault("network_error")
                                throw AccountRequestException(code)
                            }
                            text
                        }
                        continuation.resume(output)
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            })
        }

    companion object {
        @Volatile private var instance: KiyoriAccountRepository? = null
        private val jsonMime = "application/json".toMediaType()
        private val codePattern = Regex("[A-Z][A-Z0-9]{1,11}(-[A-Z2-7]{5}){4}-[A-Z2-7]{6}")
        private val absentEntitlement = setOf("license_missing", "license_expired", "license_unavailable")

        fun getInstance(context: Context): KiyoriAccountRepository = instance ?: synchronized(this) {
            instance ?: KiyoriAccountRepository(context.applicationContext).also { instance = it }
        }
    }
}
