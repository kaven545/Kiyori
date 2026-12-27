package com.kiyori.platform.accounts.kiyori

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.ai.assistance.operit.BuildConfig
import com.kiyori.capability.entitlement.KiyoriActivationCodeFormatter
import com.kiyori.capability.entitlement.KiyoriEntitlementAccess
import com.kiyori.capability.entitlement.KiyoriEntitlementCatalog
import com.kiyori.capability.entitlement.KiyoriModuleId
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

internal const val MODEL_TOOL_ENTITLEMENT = KiyoriModuleId.TOOLBOX_MODEL
internal class AccountRequestException(val code: String) : IOException(code)

internal enum class SessionCleanup { PENDING, CLEARED, UNCONFIRMED }
internal enum class SessionRevocation { NOT_REQUESTED, PENDING, CONFIRMED, UNCONFIRMED }

internal data class AccountExit(
    val local: SessionCleanup,
    val remote: SessionRevocation,
) {
    val pending: Boolean
        get() = local == SessionCleanup.PENDING || remote == SessionRevocation.PENDING

    val state: String
        get() = when {
            local == SessionCleanup.UNCONFIRMED -> "local_cleanup_unconfirmed"
            pending -> "logout_pending"
            remote == SessionRevocation.UNCONFIRMED -> "remote_logout_unconfirmed"
            else -> "signed_out"
        }

    fun view(configured: Boolean) = AccountView(configured = configured, state = state, exit = this)
}

// 本机清理与在线注销独立结算。取消也要保留已知的本机结果，不保留用于重发的凭据。
internal suspend fun finishAccountExit(
    clear: () -> Boolean,
    revoke: (suspend () -> Unit)?,
    priorRevocation: SessionRevocation = SessionRevocation.NOT_REQUESTED,
    publish: (AccountExit) -> Unit,
) {
    var local = SessionCleanup.PENDING
    var remote = if (revoke == null) priorRevocation else SessionRevocation.PENDING
    publish(AccountExit(local, remote))
    try {
        local = try {
            if (clear()) SessionCleanup.CLEARED else SessionCleanup.UNCONFIRMED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SessionCleanup.UNCONFIRMED
        }
        if (revoke != null) {
            publish(AccountExit(local, remote))
            remote = try {
                revoke()
                SessionRevocation.CONFIRMED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SessionRevocation.UNCONFIRMED
            }
        }
    } finally {
        if (local == SessionCleanup.PENDING) local = SessionCleanup.UNCONFIRMED
        if (remote == SessionRevocation.PENDING) remote = SessionRevocation.UNCONFIRMED
        publish(AccountExit(local, remote))
    }
}

internal data class AccountView(
    val configured: Boolean,
    val nickname: String? = null,
    val uid: String? = null,
    val username: String? = null,
    val email: String? = null,
    val deviceId: String? = null,
    val state: String = "signed_out",
    val offlineUntil: Long? = null,
    val expiresAt: String? = null,
    val plan: String? = null,
    val modules: Set<String> = emptySet(),
    val exit: AccountExit? = null,
)

internal enum class RegistrationAvailability { OPEN, CLOSED, EMAIL_UNAVAILABLE, SERVER_UPGRADE_REQUIRED }

internal data class AccountCapabilities(
    val registration: RegistrationAvailability,
    val emailBinding: Boolean = false,
    val emailChange: Boolean = false,
    val selfServiceBindings: Boolean = false,
    val administratorMigration: Boolean = false,
    val accountManagement: Boolean = false,
    val emailRecovery: Boolean = false,
    val deviceManagement: Boolean = false,
    val sessionManagement: Boolean = false,
    val activityLog: Boolean = false,
    val moduleCatalog: Boolean = false,
) {
    companion object {
        fun fromRegistrationPolicy(flags: JSONObject): AccountCapabilities = AccountCapabilities(
            registration = when {
                flags.optBoolean("email_registration_enabled") -> RegistrationAvailability.OPEN
                flags.optString("registration_status") == "closed" -> RegistrationAvailability.CLOSED
                flags.has("email_registration_enabled") -> RegistrationAvailability.EMAIL_UNAVAILABLE
                else -> RegistrationAvailability.SERVER_UPGRADE_REQUIRED
            },
            emailBinding = flags.optBoolean("email_binding_enabled"),
            emailChange = flags.optBoolean("email_change_enabled"),
            selfServiceBindings = flags.optBoolean("self_service_bindings"),
            administratorMigration = !flags.has("self_service_bindings") && flags.has("registration_enabled"),
            accountManagement = flags.optBoolean("account_management_enabled"),
            emailRecovery = flags.optBoolean("email_recovery_enabled"),
            deviceManagement = flags.optBoolean("device_management_enabled"),
            sessionManagement = flags.optBoolean("session_management_enabled"),
            activityLog = flags.optBoolean("activity_log_enabled"),
            moduleCatalog = flags.optBoolean("module_catalog_enabled"),
        )
    }
}

internal data class RemoteModuleDescriptor(
    val key: String,
    val name: String,
    val enabled: Boolean,
) {
    companion object {
        fun fromJson(item: JSONObject) = RemoteModuleDescriptor(
            key = item.getString("key"),
            name = item.getString("name"),
            enabled = item.optBoolean("enabled", true),
        )
    }
}

internal data class AccountLicense(
    val id: String,
    val plan: String,
    val state: String,
    val revision: Long,
    val deviceId: String?,
    val expiresAt: Instant?,
    val availableAt: Instant?,
    val modules: List<String> = emptyList(),
    val startsAt: Instant? = null,
)

// Android JSONObject 可把显式 JSON null 转成字符串 "null"。可选时间和绑定 ID 必须保持空值。
private fun JSONObject.optionalText(field: String): String? =
    if (isNull(field)) null else getString(field).takeIf(String::isNotBlank)

internal data class AccountDevice(
    val id: String,
    val label: String,
    val bound: Boolean,
    val revoked: Boolean,
    val lastSeenAt: Instant?,
) {
    companion object {
        fun fromJson(device: JSONObject) = AccountDevice(
            id = device.getString("id"),
            label = device.getString("label"),
            bound = device.optionalText("license_id") != null,
            revoked = device.optionalText("revoked_at") != null,
            lastSeenAt = device.optionalText("last_seen_at")?.let(Instant::parse),
        )
    }
}

internal data class AccountSession(
    val id: String,
    val deviceId: String?,
    val deviceName: String,
    val kind: String,
    val current: Boolean,
    val createdAt: Instant,
    val expiresAt: Instant,
    val lastSeenAt: Instant?,
) {
    companion object {
        fun fromJson(session: JSONObject) = AccountSession(
            id = session.getString("id"),
            deviceId = session.optionalText("device_id"),
            deviceName = session.optionalText("device_name").orEmpty(),
            kind = session.optString("kind", "device"),
            current = session.optBoolean("current", false),
            createdAt = Instant.parse(session.getString("created_at")),
            expiresAt = Instant.parse(session.getString("expires_at")),
            lastSeenAt = session.optionalText("last_seen_at")?.let(Instant::parse),
        )
    }
}

internal data class AccountActivityEvent(
    val id: String,
    val action: String,
    val actorKind: String,
    val at: Instant,
) {
    companion object {
        fun fromJson(event: JSONObject) = AccountActivityEvent(
            id = event.getString("id"),
            action = event.getString("action"),
            actorKind = event.optString("actor_kind", "user"),
            at = Instant.parse(event.getString("at")),
        )
    }
}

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
    private val mutableModuleCatalogNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val moduleCatalogNames: StateFlow<Map<String, String>> = mutableModuleCatalogNames
    @Volatile private var loaded = false
    @Volatile private var gate: Pair<JSONObject, VerifiedEntitlement>? = null
    private var cache: JSONObject? = null
    private var verified: VerifiedEntitlement? = null

    val originUrl: String?
        get() = origin?.toString()?.trimEnd('/')

    /** 基于当前已验证快照评估指定模块的实时准入状态，供任意 UI 响应式消费。 */
    fun evaluateEntitlement(moduleKey: String): KiyoriEntitlementAccess {
        val current = mutableView.value
        val key = moduleKey.trim()
        if (!current.configured) return KiyoriEntitlementAccess.Unconfigured(key)
        if (key in current.modules) {
            return when (current.state) {
                "active_online" -> KiyoriEntitlementAccess.GrantedOnline(key, current.plan, current.offlineUntil)
                "active_offline" -> KiyoriEntitlementAccess.GrantedOffline(key, current.plan, current.offlineUntil)
                else -> KiyoriEntitlementAccess.Locked(key, current.state)
            }
        }
        return when (current.state) {
            "ticket_transfer_pending" -> KiyoriEntitlementAccess.TransferPending(key, null)
            else -> KiyoriEntitlementAccess.Locked(key, current.state)
        }
    }

    /** 动态同步服务端启用的模块目录展示名称；旧服务端或离线时静默保持本地内置映射。 */
    suspend fun fetchModuleCatalog(): List<RemoteModuleDescriptor> {
        val payload = json("catalog/modules")
        val array = payload.optJSONArray("modules") ?: return emptyList()
        val items = List(array.length()) { RemoteModuleDescriptor.fromJson(array.getJSONObject(it)) }
        mutableModuleCatalogNames.value =
            items.filter(RemoteModuleDescriptor::enabled).associate { it.key to it.name }
        return items
    }

    suspend fun initialize() = serialized { loadLocked() }

    suspend fun refreshLocalState() = serialized {
        loadLocked()
        val (session, ticket) = gate ?: return@serialized
        val error = localEntitlementError(session, ticket) ?: return@serialized
        verified = null
        render(error)
    }

    suspend fun capabilities(): AccountCapabilities = AccountCapabilities.fromRegistrationPolicy(json("auth/registration"))

    suspend fun login(login: String, password: String) = serialized {
        loadLocked()
        if (mutableView.value.exit?.local == SessionCleanup.UNCONFIRMED) {
            throw AccountRequestException("local_cleanup_unconfirmed")
        }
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

    suspend fun sendRegistrationCode(email: String) {
        post("auth/registration/code", JSONObject().put("email", email.trim()))
    }

    suspend fun register(login: String, email: String, code: String, password: String) {
        post("auth/register", JSONObject().put("login", login).put("password", password)
            .put("email", email.trim()).put("email_code", code))
    }

    suspend fun sendRecoveryCode(email: String) {
        post("auth/recovery/code", JSONObject().put("email", email.trim()))
    }

    suspend fun recoverAccount(email: String, code: String, newPassword: String?): String {
        val body = JSONObject().put("email", email.trim()).put("email_code", code)
        if (newPassword != null) body.put("new_password", newPassword)
        val response = post("auth/recovery", body)
        check(response.getBoolean("password_reset") == (newPassword != null))
        return response.getString("login")
    }

    suspend fun sendBindingCode(email: String) = serialized {
        post("me/email/code", JSONObject().put("email", email.trim()), currentSessionLocked())
        Unit
    }

    suspend fun bindEmail(email: String, code: String, password: String) = serialized {
        val session = currentSessionLocked()
        val body = JSONObject().put("email", email.trim()).put("email_code", code).put("password", password)
        val profile = json("me/email", "PUT", body, session)
        writeLocked(JSONObject(session.toString()).put("profile", profile))
    }

    suspend fun refreshProfile() = serialized {
        val session = currentSessionLocked()
        val profile = json("me", session = session)
        writeLocked(JSONObject(session.toString()).put("profile", profile))
    }

    suspend fun changeUsername(username: String, currentPassword: String) = serialized {
        val session = currentSessionLocked()
        val body = JSONObject().put("login", username.trim()).put("current_password", currentPassword)
        val profile = json("me/username", "PUT", body, session)
        writeLocked(JSONObject(session.toString()).put("profile", profile))
    }

    suspend fun changePassword(currentPassword: String, newPassword: String) = serialized {
        val session = currentSessionLocked()
        val body = JSONObject().put("current_password", currentPassword).put("new_password", newPassword)
        json("me/password", "PUT", body, session)
        clearLocalSession()
    }

    suspend fun logout() = serialized {
        loadLocked()
        val session = cache ?: return@serialized
        clearLocalSession { post("auth/logout", JSONObject(), session) }
    }

    suspend fun retryLocalCleanup() = serialized {
        val exit = mutableView.value.exit ?: return@serialized
        if (cache != null || exit.local != SessionCleanup.UNCONFIRMED) return@serialized
        clearLocalSession(priorRevocation = exit.remote)
    }

    private suspend fun clearLocalSession(
        priorRevocation: SessionRevocation = SessionRevocation.NOT_REQUESTED,
        revoke: (suspend () -> Unit)? = null,
    ) {
        gate = null
        cache = null
        verified = null
        finishAccountExit(store::clear, revoke, priorRevocation) { exit ->
            // 立即撤下旧 UID、模块和票据投影，不等待存储或网络。
            mutableView.value = exit.view(configured = origin != null)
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
        val code = KiyoriActivationCodeFormatter.normalize(raw)
        if (code.any { it.code > 127 } || !code.matches(codePattern)) throw AccountRequestException("code_unavailable")
        var session = currentSessionLocked()
        val fingerprint = accountDigest(code)
        val pending = session.optJSONObject("pending")
        val requestKey = if (pending?.optString("digest") == fingerprint) pending.getString("key") else UUID.randomUUID().toString()
        session = JSONObject(session.toString()).put("pending", JSONObject().put("digest", fingerprint).put("key", requestKey))
        writeLocked(session)
        val key = keyFor(session)
        val proof = proof(key, session, "redeem", "$code\n$requestKey")
        val body = JSONObject().put("code", code).put("request_key", requestKey).put("proof", proof)
        requestTicketLocked("licenses/redeem", body, session, key, removePending = true)
    }

    suspend fun devices(): List<AccountDevice> = serialized {
        val items = JSONArray(call("devices", "GET", null, currentSessionLocked()))
        List(items.length()) { AccountDevice.fromJson(items.getJSONObject(it)) }
    }

    suspend fun renameDevice(deviceId: String, label: String): AccountDevice = serialized {
        require(deviceId.matches(uuidPattern))
        val updated = json("devices/$deviceId", "PATCH", JSONObject().put("label", label.trim()), currentSessionLocked())
        AccountDevice.fromJson(updated)
    }

    suspend fun revokeOwnDevice(deviceId: String, currentPassword: String) = serialized {
        require(deviceId.matches(uuidPattern))
        post("devices/$deviceId/revoke", JSONObject().put("current_password", currentPassword), currentSessionLocked())
        Unit
    }

    suspend fun sessions(): List<AccountSession> = serialized {
        val items = JSONArray(call("sessions", "GET", null, currentSessionLocked()))
        List(items.length()) { AccountSession.fromJson(items.getJSONObject(it)) }
    }

    suspend fun revokeSession(sessionId: String) = serialized {
        require(sessionId.matches(uuidPattern))
        call("sessions/$sessionId", "DELETE", null, currentSessionLocked())
        Unit
    }

    suspend fun revokeOtherSessions(): Int = serialized {
        val response = post("sessions/revoke-others", JSONObject(), currentSessionLocked())
        response.optInt("revoked", 0)
    }

    suspend fun activity(): List<AccountActivityEvent> = serialized {
        val items = JSONArray(call("me/activity", "GET", null, currentSessionLocked()))
        List(items.length()) { AccountActivityEvent.fromJson(items.getJSONObject(it)) }
    }

    suspend fun licenses(): List<AccountLicense> = serialized {
        val items = JSONArray(call("licenses", "GET", null, currentSessionLocked()))
        List(items.length()) { index ->
            val license = items.getJSONObject(index)
            val moduleArray = license.optJSONArray("modules")
            val modules = if (moduleArray != null) {
                List(moduleArray.length()) { moduleArray.getString(it) }
            } else {
                emptyList()
            }
            AccountLicense(
                id = license.getString("id"),
                plan = license.getString("plan"),
                state = license.getString("state"),
                revision = license.getLong("revision"),
                deviceId = license.optionalText("device_id"),
                expiresAt = license.optionalText("expires_at")?.let(Instant::parse),
                availableAt = license.optionalText("available_at")?.let(Instant::parse),
                modules = modules,
                startsAt = license.optionalText("starts_at")?.let(Instant::parse),
            )
        }
    }

    suspend fun changeBinding(license: AccountLicense, bind: Boolean) = serialized {
        require(license.id.matches(uuidPattern))
        val session = currentSessionLocked()
        val subject = "${license.id}\n${license.revision}\n$bind"
        val proof = proof(keyFor(session), session, "binding", subject)
        val body = JSONObject().put("revision", license.revision).put("bind", bind).put("proof", proof)
        json("licenses/${license.id}/binding", "PUT", body, session)
        if (!bind && license.deviceId == session.getString("device_id")) {
            val replacement = JSONObject(session.toString())
            replacement.remove("ticket")
            replacement.remove("plan")
            replacement.remove("licenseExpiry")
            gate = null
            verified = null
            writeLocked(replacement)
            render("license_missing")
        }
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
        val normalized = module.trim()
        if (!KiyoriModuleId.isValidKey(normalized)) return@withContext false
        // 当前未对任何模块启用本地激活码准入限制，未绑定激活码时直接放行；
        // 保留下方票据校验链路，后续需要按模块启用时只需开启目录中的 enforcedLocally。
        if (!KiyoriEntitlementCatalog.isEnforcedLocally(normalized)) return@withContext true
        if (!loaded) initialize()
        // Refresh can wait on the network. A verified, unexpired local ticket remains usable.
        val active = gate ?: return@withContext false
        val (session, ticket) = active
        normalized in ticket.modules && localEntitlementError(session, ticket) == null && gate === active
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
            requestTicketLocked("entitlements/refresh", JSONObject().put("proof", proof), session, key)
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

    private suspend fun requestTicketLocked(
        path: String,
        body: JSONObject,
        session: JSONObject,
        key: AccountDeviceKey,
        removePending: Boolean = false,
    ) {
        val startedElapsed = SystemClock.elapsedRealtime()
        val startedWall = System.currentTimeMillis()
        val response = post(path, body, session)
        val candidate = JSONObject(session.toString())
        candidate.put("ticket", response.getString("ticket"))
        val license = response.getJSONObject("license")
        candidate.put("plan", license.getString("plan"))
        candidate.put("licenseExpiry", license.optString("expires_at", "").takeUnless { license.isNull("expires_at") })
        // Anchor to request start so network transit cannot extend offline access.
        candidate.put("serverTime", Instant.parse(response.getString("server_time")).epochSecond + 1)
        candidate.put("clockElapsed", startedElapsed)
        candidate.put("clockWall", startedWall)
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
            username = profile?.optionalText("login"),
            email = profile?.optionalText("email"),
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
        private val uuidPattern = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        private val absentEntitlement = setOf("license_missing", "license_expired", "license_unavailable", "ticket_transfer_pending")

        fun getInstance(context: Context): KiyoriAccountRepository = instance ?: synchronized(this) {
            instance ?: KiyoriAccountRepository(context.applicationContext).also { instance = it }
        }
    }
}
