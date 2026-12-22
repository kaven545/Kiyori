package com.kiyori.platform.accounts.chatgpt

import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.AttemptState
import com.kiyori.capability.accounts.ChatGptEligibilityMode
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityRedactor
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.capability.accounts.ProviderConnectionOverview
import com.kiyori.platform.accounts.secure.DeviceRegistrationStore
import com.kiyori.platform.accounts.secure.GrantCoordinator
import com.kiyori.platform.accounts.secure.RefreshException
import com.kiyori.platform.accounts.secure.RefreshFailureKind
import com.kiyori.platform.accounts.secure.RefreshResult
import com.kiyori.platform.accounts.secure.StoredRegistrationRecord
import com.kiyori.platform.accounts.secure.TokenRefreshOutcome
import com.kiyori.platform.accounts.secure.OidcSignatures
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class VerifiedChatGptIdentity(
    val subject: String,
    val email: String?,
    val workspaceLabel: String?,
    val displayName: String?,
)

fun interface ChatGptIdTokenValidator {
    fun verify(idToken: String, expectedAudience: String, expectedNonce: String): Result<VerifiedChatGptIdentity>
}

class DefaultChatGptIdTokenValidator(
    private val signatureVerifier: (String) -> Boolean = OidcSignatures::openAi,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
) : ChatGptIdTokenValidator {
    override fun verify(idToken: String, expectedAudience: String, expectedNonce: String): Result<VerifiedChatGptIdentity> {
        val parts = idToken.split('.')
        if (parts.size != 3) return Result.failure(IllegalArgumentException("INVALID_ID_TOKEN"))
        if (!signatureVerifier(idToken)) return Result.failure(SecurityException("ID_TOKEN_SIGNATURE_FAILED"))
        val payload = runCatching {
            JSONObject(String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8))
        }.getOrElse { return Result.failure(it) }
        val iss = payload.optString("iss").trim()
        if (iss != "https://auth.openai.com") {
            return Result.failure(SecurityException("UNEXPECTED_ISSUER"))
        }
        val audValid = when (val rawAud = payload.opt("aud")) {
            is String -> rawAud == expectedAudience
            is org.json.JSONArray -> (0 until rawAud.length()).any { rawAud.optString(it) == expectedAudience } &&
                (rawAud.length() == 1 || payload.optString("azp") == expectedAudience)
            else -> false
        }
        if (!audValid || expectedAudience.isBlank() || expectedNonce.isBlank() ||
            (payload.has("azp") && payload.optString("azp") != expectedAudience)) return Result.failure(SecurityException("AUDIENCE_MISMATCH"))
        if (payload.optString("nonce") != expectedNonce) {
            return Result.failure(SecurityException("NONCE_MISMATCH"))
        }
        val exp = payload.optLong("exp", 0L)
        if (exp <= clockSeconds()) return Result.failure(SecurityException("ID_TOKEN_EXPIRED"))
        val sub = (payload.opt("sub") as? String).orEmpty().trim()
        if (sub.isEmpty()) return Result.failure(SecurityException("MISSING_SUBJECT"))
        val email = payload.optString("email").takeIf { it.isNotBlank() }
        val workspace = payload.optString("workspace_name").takeIf { it.isNotBlank() }
            ?: payload.optString("org_name").takeIf { it.isNotBlank() }
        val name = payload.optString("name").takeIf { it.isNotBlank() }
        return Result.success(VerifiedChatGptIdentity(sub, email, workspace, name))
    }
}

/**
 * Sole owner for ChatGPT OAuth registrations, multi-workspace isolation, token rotation,
 * and model catalog caching. Raw access tokens are ONLY exposed internally via [acquireScopedLease].
 */
class ChatGptConnectionOwner(
    private val store: DeviceRegistrationStore,
    private val grantCoordinator: GrantCoordinator,
    private val eligibilityMode: ChatGptEligibilityMode,
    private val approvedPrivateClientId: String?,
    private val oauthClient: ChatGptOAuthHttpClient = OkHttpChatGptOAuthClient(),
    private val catalogClient: ChatGptCatalogClient = ChatGptCatalogClient(),
    private val idTokenValidator: ChatGptIdTokenValidator = DefaultChatGptIdTokenValidator(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val _overview = MutableStateFlow(loadOverview(AttemptState.IDLE, null))
    val overview: StateFlow<ProviderConnectionOverview> = _overview.asStateFlow()

    @Volatile
    private var activeAttempt: ChatGptAuthRequestParams? = null

    private val loginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var login: Job? = null
    @Volatile private var listener: LoopbackCallbackReceiver? = null
    @Volatile var deadlineMillis: Long = 0L
        private set

    // The process owns this transaction. Activity recreation must not rotate PKCE or close the port.
    @Synchronized
    fun connect(id: ConnectionId?, openBrowser: (String) -> Unit) {
        if (login?.isCompleted == false || eligibilityMode != ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS) return
        login = loginScope.launch {
            try {
                LoopbackCallbackReceiver().use { receiver ->
                    listener = receiver
                    ensureActive()
                    deadlineMillis = clockMillis() + 180_000
                    val request = createLoginAttempt(receiver.redirectUri, id).getOrThrow()
                    withContext(Dispatchers.Main) { openBrowser(request.authorizeUrl) }
                    val payload = receiver.awaitCallback(request.state).getOrThrow()
                    ensureActive()
                    completeCallback(payload, id).getOrThrow()
                }
            } catch (e: Exception) {
                activeAttempt = null
                val cancelled = !coroutineContext[Job]!!.isActive || overview.value.attempt == AttemptState.CANCELLED
                val safeCode = when {
                    cancelled -> "USER_CANCELLED"
                    e.message == "CALLBACK_TIMEOUT_OR_CANCELLED" -> "TIMEOUT"
                    e is android.content.ActivityNotFoundException -> "BROWSER_MISSING"
                    e.message in setOf(
                        "STATE_MISMATCH",
                        "MISSING_AUTH_CODE",
                        "MISSING_ID_TOKEN",
                        "RELOGIN_SUBJECT_MISMATCH",
                        "STALE_ATTEMPT",
                        "REGISTRATION_NOT_FOUND",
                        "ISSUED_CLIENT_ID_MISMATCH",
                        "TOKEN_EXCHANGE_FAILED",
                        "ID_TOKEN_VERIFICATION_FAILED",
                    ) -> e.message
                    else -> "AUTH_FAILED"
                }
                _overview.value = overview.value.copy(
                    attempt = if (cancelled) AttemptState.CANCELLED else AttemptState.ERROR,
                    attemptMessageCode = safeCode,
                )
            } finally {
                listener = null
                deadlineMillis = 0
            }
        }
    }

    fun createLoginAttempt(
        redirectUri: String,
        reloginConnectionId: ConnectionId? = null,
        requestPlanScope: Boolean = true,
    ): Result<ChatGptAuthRequestParams> {
        val existingClientId = reloginConnectionId?.let {
            store.read(ConnectionProvider.CHATGPT, it)?.issuedClientId
        }
        if (reloginConnectionId != null && existingClientId.isNullOrBlank()) {
            return Result.failure(IllegalStateException("REGISTRATION_NOT_FOUND"))
        }
        val hostId = store.getOrCreateInstallHostId()
        val request = ChatGptLoginTransport.buildAuthorizationRequest(
            mode = eligibilityMode,
            installHostId = hostId,
            redirectUri = redirectUri,
            existingIssuedClientId = existingClientId,
            approvedPrivateClientId = approvedPrivateClientId,
            requestPlanScope = requestPlanScope,
        )
        request.onSuccess {
            activeAttempt = it
            _overview.value = loadOverview(AttemptState.WAITING_BROWSER,
                if (reloginConnectionId == null) "ADD_ACCOUNT" else "REAUTHORIZE")
        }.onFailure { err ->
            _overview.value = loadOverview(AttemptState.ERROR, err.message)
        }
        return request
    }

    @Synchronized
    fun cancelActiveAttempt() {
        login?.cancel()
        listener?.close()
        activeAttempt = null
        _overview.value = overview.value.copy(attempt = AttemptState.CANCELLED, attemptMessageCode = "USER_CANCELLED")
    }

    suspend fun completeCallback(
        payload: LoopbackCallbackPayload,
        reloginConnectionId: ConnectionId? = null,
        workspaceAliasHint: String? = null,
    ): Result<ConnectionRegistrationSummary> {
        val attempt = activeAttempt
            ?: return Result.failure(IllegalStateException("NO_ACTIVE_ATTEMPT"))
        if (payload.state != attempt.state) {
            return Result.failure(SecurityException("STATE_MISMATCH"))
        }
        activeAttempt = null
        if (!payload.error.isNullOrBlank()) {
            _overview.value = loadOverview(AttemptState.CANCELLED, payload.error)
            return Result.failure(IllegalStateException(payload.error))
        }
        val code = payload.code?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalArgumentException("MISSING_AUTH_CODE"))

        val validatedClientId = ChatGptLoginTransport.validateCallbackClientId(attempt, payload.issuedClientId)
            .getOrElse { error ->
                _overview.value = loadOverview(AttemptState.ERROR, error.message)
                return Result.failure(error)
            }

        _overview.value = loadOverview(AttemptState.EXCHANGING, null)
        val exchanged = oauthClient.exchangeAuthorizationCode(
            tokenEndpoint = ChatGptLoginTransport.TOKEN_ENDPOINT,
            clientId = validatedClientId,
            code = code,
            redirectUri = attempt.redirectUri,
            codeVerifier = attempt.codeVerifier,
            resource = ChatGptLoginTransport.RESOURCE_OPENAI_V1,
        ).getOrElse { error ->
            _overview.value = loadOverview(AttemptState.ERROR, error.message)
            return Result.failure(error)
        }

        _overview.value = loadOverview(AttemptState.VERIFYING, null)
        val idToken = exchanged.idToken
        if (idToken.isNullOrBlank()) {
            _overview.value = loadOverview(AttemptState.ERROR, "MISSING_ID_TOKEN")
            return Result.failure(SecurityException("MISSING_ID_TOKEN"))
        }
        val verifiedIdentity = idTokenValidator.verify(idToken, validatedClientId, attempt.nonce)
            .getOrElse { error ->
                _overview.value = loadOverview(AttemptState.ERROR, error.message)
                return Result.failure(error)
            }

        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return synchronized(this) {
            if (overview.value.attempt != AttemptState.VERIFYING) {
                return Result.failure(IllegalStateException("STALE_ATTEMPT"))
            }
            commitIdentity(reloginConnectionId, validatedClientId, verifiedIdentity, exchanged, workspaceAliasHint)
        }
    }

    private fun commitIdentity(
        reloginConnectionId: ConnectionId?,
        validatedClientId: String,
        verifiedIdentity: VerifiedChatGptIdentity,
        exchanged: ChatGptTokenExchangeResponse,
        workspaceAliasHint: String?,
    ): Result<ConnectionRegistrationSummary> {
        val existing = store.listByProvider(ConnectionProvider.CHATGPT)
        // Uniqueness key: (provider, issuedClientId, verified sub) — same email in different workspaces stays distinct!
        val matched = reloginConnectionId?.let { id -> existing.firstOrNull { it.connectionId == id.value } }
            ?: existing.firstOrNull { it.issuedClientId == validatedClientId && it.subject == verifiedIdentity.subject }

        if (reloginConnectionId != null && (matched?.subject != verifiedIdentity.subject ||
                matched.issuedClientId != validatedClientId || matched.connectionId != reloginConnectionId.value)) {
            _overview.value = loadOverview(AttemptState.ERROR, "RELOGIN_SUBJECT_MISMATCH")
            return Result.failure(SecurityException("RELOGIN_SUBJECT_MISMATCH"))
        }

        val hasPlanScope = ChatGptLoginTransport.SCOPE_DIRECT_TOKENS in exchanged.grantedScopes
        val connectionId = matched?.connectionId ?: "cgpt_${UUID.randomUUID()}"
        val nextEpoch = (matched?.grantEpoch ?: 0L) + 1L
        val now = clockMillis()
        val expiresAt = exchanged.expiresInSeconds?.let { now + it * 1000L }

        val record = StoredRegistrationRecord(
            connectionId = connectionId,
            providerId = ConnectionProvider.CHATGPT.stableId,
            subject = verifiedIdentity.subject,
            displayLabel = verifiedIdentity.displayName
                ?: IdentityRedactor.maskEmail(verifiedIdentity.email)
                ?: "ChatGPT",
            maskedIdentity = IdentityRedactor.maskEmail(verifiedIdentity.email)
                ?: IdentityRedactor.maskSubject(verifiedIdentity.subject),
            workspaceLabel = verifiedIdentity.workspaceLabel ?: workspaceAliasHint ?: matched?.workspaceLabel,
            issuedClientId = validatedClientId,
            identityState = IdentityState.VERIFIED.name,
            grantState = if (hasPlanScope) GrantState.GRANTED.name else GrantState.IDENTITY_ONLY.name,
            grantedScopes = exchanged.grantedScopes.sorted(),
            healthState = HealthState.READY.name,
            grantEpoch = nextEpoch,
            tokenVersion = (matched?.tokenVersion ?: 0L) + 1L,
            accessToken = exchanged.accessToken,
            refreshToken = exchanged.refreshToken,
            expiresAtMillis = expiresAt,
            rotationPending = false,
            lastVerifiedAtMillis = now,
            isActive = true,
        )
        // Candidate-first activation: write the new active record FIRST so a write failure
        // never leaves the user with zero active accounts; then deactivate older siblings.
        store.writeAtomic(ConnectionProvider.CHATGPT, record)
        existing.filter { it.connectionId != connectionId && it.isActive }.forEach { other ->
            runCatching { store.writeAtomic(ConnectionProvider.CHATGPT, other.copy(isActive = false)) }
        }
        catalogClient.invalidate(ConnectionId(connectionId))
        _overview.value = loadOverview(AttemptState.IDLE, null)
        return Result.success(record.toSummary())
    }

    internal suspend fun acquireScopedLease(
        connectionId: ConnectionId,
        expectedGrantEpoch: Long,
        forceRefreshTokenVersion: Long? = null,
    ): RefreshResult {
        val grant = store.read(ConnectionProvider.CHATGPT, connectionId)
        if (grant?.grantState != GrantState.GRANTED.name || grant.grantEpoch != expectedGrantEpoch ||
            ChatGptLoginTransport.SCOPE_DIRECT_TOKENS !in grant.grantedScopes
        ) return RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "PLAN_SCOPE_NOT_GRANTED")
        return grantCoordinator.acquireAccessToken(
            provider = ConnectionProvider.CHATGPT,
            connectionId = connectionId,
            expectedGrantEpoch = expectedGrantEpoch,
            forceRefreshOnUnauthorizedTokenVersion = forceRefreshTokenVersion,
        ) { record ->
            val clientId = record.issuedClientId
                ?: throw RefreshException(RefreshFailureKind.INVALID_CLIENT, "Missing issued client_id")
            val refresh = record.refreshToken
                ?: throw RefreshException(RefreshFailureKind.INVALID_GRANT, "Missing refresh_token")
            val response = oauthClient.refreshToken(
                tokenEndpoint = ChatGptLoginTransport.TOKEN_ENDPOINT,
                clientId = clientId,
                refreshToken = refresh,
                resource = ChatGptLoginTransport.RESOURCE_OPENAI_V1,
            ).getOrElse { error ->
                val kind = when ((error as? ChatGptOAuthError)?.errorCode) {
                    "invalid_grant" -> RefreshFailureKind.INVALID_GRANT
                    "invalid_client" -> RefreshFailureKind.INVALID_CLIENT
                    else -> RefreshFailureKind.TRANSIENT_NETWORK
                }
                throw RefreshException(kind, error.message ?: "Refresh failed")
            }
            if (response.grantedScopes.isNotEmpty() && ChatGptLoginTransport.SCOPE_DIRECT_TOKENS !in response.grantedScopes) {
                throw RefreshException(RefreshFailureKind.INVALID_GRANT, "PLAN_SCOPE_REVOKED")
            }
            val now = clockMillis()
            TokenRefreshOutcome(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                expiresAtMillis = response.expiresInSeconds?.let { now + it * 1000L },
                grantedScopes = response.grantedScopes.takeIf { it.isNotEmpty() }?.sorted(),
            )
        }.also {
            _overview.value = loadOverview(overview.value.attempt, overview.value.attemptMessageCode)
        }
    }

    suspend fun refreshCatalog(connectionId: ConnectionId): Result<AccountModelCatalog> {
        val record = store.read(ConnectionProvider.CHATGPT, connectionId)
            ?: return Result.failure(IllegalStateException("REGISTRATION_NOT_FOUND"))
        if (record.grantState != GrantState.GRANTED.name) {
            return Result.failure(IllegalStateException("PLAN_SCOPE_NOT_GRANTED"))
        }
        val lease = when (val res = acquireScopedLease(connectionId, record.grantEpoch)) {
            is RefreshResult.Success -> res.lease
            is RefreshResult.Failed -> return Result.failure(IllegalStateException(res.message))
        }
        return catalogClient.fetchModels(connectionId, lease.grantEpoch, lease.accessToken)
    }

    fun getCachedCatalog(connectionId: ConnectionId): AccountModelCatalog? {
        val record = store.read(ConnectionProvider.CHATGPT, connectionId) ?: return null
        return catalogClient.getCached(connectionId, record.grantEpoch)
    }

    fun markHealth(connectionId: ConnectionId, expectedGrantEpoch: Long, health: HealthState) {
        val record = store.read(ConnectionProvider.CHATGPT, connectionId) ?: return
        if (record.grantEpoch != expectedGrantEpoch) return
        store.writeAtomic(ConnectionProvider.CHATGPT, record.copy(healthState = health.name))
        _overview.value = loadOverview(AttemptState.IDLE, null)
    }

    fun recordLastReportedUsage(connectionId: ConnectionId, expectedGrantEpoch: Long, summary: String) {
        // A late token event may race sign-out or token rotation. Never rewrite a stale grant.
        synchronized(store) {
            val record = store.read(ConnectionProvider.CHATGPT, connectionId) ?: return
            if (record.grantEpoch != expectedGrantEpoch) return
            store.writeAtomic(
                ConnectionProvider.CHATGPT,
                record.copy(lastReportedUsageSummary = summary.take(160)),
            )
        }
        _overview.value = loadOverview(overview.value.attempt, overview.value.attemptMessageCode)
    }

    suspend fun selectActive(connectionId: ConnectionId) {
        val records = store.listByProvider(ConnectionProvider.CHATGPT)
        if (records.none { it.connectionId == connectionId.value }) return
        records.forEach { rec ->
            val nextActive = rec.connectionId == connectionId.value
            if (rec.isActive != nextActive) {
                store.writeAtomic(ConnectionProvider.CHATGPT, rec.copy(isActive = nextActive))
            }
        }
        _overview.value = loadOverview(AttemptState.IDLE, null)
    }

    suspend fun signOut(connectionId: ConnectionId): Boolean {
        val record = store.read(ConnectionProvider.CHATGPT, connectionId)
        val refreshToRevoke = grantCoordinator.revokeLocalGrant(
            provider = ConnectionProvider.CHATGPT,
            connectionId = connectionId,
            keepIssuedClientForReauth = true,
        )
        catalogClient.invalidate(connectionId)
        _overview.value = loadOverview(AttemptState.IDLE, null)
        val clientId = record?.issuedClientId
        return if (!refreshToRevoke.isNullOrBlank() && !clientId.isNullOrBlank()) {
            oauthClient.revokeRefreshToken(ChatGptLoginTransport.REVOCATION_ENDPOINT, clientId, refreshToRevoke)
        } else {
            false
        }
    }

    suspend fun removeFromDevice(connectionId: ConnectionId) {
        val record = store.read(ConnectionProvider.CHATGPT, connectionId)
        val refreshToRevoke = grantCoordinator.revokeLocalGrant(
            provider = ConnectionProvider.CHATGPT,
            connectionId = connectionId,
            keepIssuedClientForReauth = false,
        )
        catalogClient.invalidate(connectionId)
        _overview.value = loadOverview(AttemptState.IDLE, null)
        val clientId = record?.issuedClientId
        if (!refreshToRevoke.isNullOrBlank() && !clientId.isNullOrBlank()) {
            runCatching {
                oauthClient.revokeRefreshToken(ChatGptLoginTransport.REVOCATION_ENDPOINT, clientId, refreshToRevoke)
            }
        }
    }

    private fun loadOverview(attempt: AttemptState, messageCode: String?): ProviderConnectionOverview {
        val records = store.listByProvider(ConnectionProvider.CHATGPT)
        val summaries = records.map { it.toSummary() }
        val active = summaries.firstOrNull { it.isActive }
        val health = when {
            eligibilityMode == ChatGptEligibilityMode.DISABLED -> HealthState.LIMITED
            active != null -> active.health
            else -> HealthState.READY
        }
        return ProviderConnectionOverview(
            provider = ConnectionProvider.CHATGPT,
            registrations = summaries,
            activeConnectionId = active?.connectionId,
            attempt = attempt,
            attemptMessageCode = messageCode,
            health = health,
            eligibilityMode = eligibilityMode,
            hostAvailable = eligibilityMode != ChatGptEligibilityMode.DISABLED,
        )
    }

    private fun StoredRegistrationRecord.toSummary(): ConnectionRegistrationSummary =
        ConnectionRegistrationSummary(
            connectionId = ConnectionId(connectionId),
            provider = ConnectionProvider.CHATGPT,
            displayLabel = displayLabel,
            maskedIdentity = maskedIdentity,
            workspaceLabel = workspaceLabel,
            identity = runCatching { IdentityState.valueOf(identityState) }.getOrDefault(IdentityState.UNKNOWN),
            grant = runCatching { GrantState.valueOf(grantState) }.getOrDefault(GrantState.NONE),
            grantedScopes = grantedScopes.toSet(),
            health = runCatching { HealthState.valueOf(healthState) }.getOrDefault(HealthState.UNKNOWN),
            grantEpoch = grantEpoch,
            lastVerifiedAtMillis = lastVerifiedAtMillis,
            isActive = isActive,
            lastReportedUsageSummary = lastReportedUsageSummary,
        )
}
