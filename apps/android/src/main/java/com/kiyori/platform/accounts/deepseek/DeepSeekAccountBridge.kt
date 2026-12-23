package com.kiyori.platform.accounts.deepseek

import com.kiyori.capability.accounts.AttemptState
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.DeepSeekBalanceSnapshot
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.capability.accounts.ProviderConnectionOverview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DshSignInPhase {
    IDLE,
    INITIALIZING,
    WAITING_BROWSER,
    EXCHANGING,
    COMMITTING,
    SUCCEEDED,
    CANCELLED,
    EXPIRED,
    FAILED,
}

data class DshAccountHostSnapshot(
    val hostId: String,
    val hostEpoch: Long,
    val credentialStored: Boolean,
    val remoteAccepted: Boolean,
    val registrationId: String?,
    val maskedProfileLabel: String?,
    val phase: DshSignInPhase,
    val attemptId: String?,
    val authorizeUrl: String?,
    val availableModels: List<String> = emptyList(),
    val lastErrorCode: String? = null,
)

/**
 * Abstract boundary to a trusted local DSH Host (`@deepseek-ai/dsh-deepseek-account`).
 * Per official DSH contract, credentials stay strictly inside the Host; this interface only
 * receives redacted account state, profiles, and balances.
 */
data class DshSessionCapabilityProbe(
    val hostPaired: Boolean,
    val accountSignedIn: Boolean,
    val sessionProtocolSupported: Boolean,
    val protocolVersion: String? = null,
    val hostEpoch: Long = 0L,
    val availableModels: List<String> = emptyList(),
    val diagnosticCode: String = "OK",
    val hostReachable: Boolean = hostPaired,
    val catalogVerified: Boolean = availableModels.isNotEmpty(),
    val sessionTransportVerified: Boolean = sessionProtocolSupported,
    val promptVerified: Boolean = false,
)

/**
 * Tightly scoped transport granted by [LocalDshClient] to [DshSessionClient].
 * Only allowlisted session RPC methods can be invoked over the pinned loopback pairing;
 * credentials and launch tokens are never exposed.
 */
interface DshSessionTransport {
    val isHostAvailable: Boolean
    val origin: String
    val hostEpoch: Long
    suspend fun callSessionRpc(method: String, args: org.json.JSONObject): Result<Any?>
    suspend fun probeSessionCapability(): DshSessionCapabilityProbe
}

interface DshAccountRemoteClient {
    val origin: String
    suspend fun checkPairing(): Result<Unit> = getState().map { Unit }
    suspend fun pair(launch: String): Result<DshAccountHostSnapshot>
    suspend fun unpair(): Result<Unit>
    val isHostAvailable: Boolean
    suspend fun getState(): Result<DshAccountHostSnapshot>
    suspend fun startSignIn(callbackOrigin: String, clientVersion: String, localeTag: String): Result<DshAccountHostSnapshot>
    suspend fun cancelSignIn(attemptId: String): Result<DshAccountHostSnapshot>
    suspend fun getProfile(): Result<String>
    suspend fun getBalance(): Result<DeepSeekBalanceSnapshot>
    suspend fun signOut(): Result<Unit>
    fun sessionTransport(): DshSessionTransport? = null
}

object UnavailableDshHostClient : DshAccountRemoteClient {
    override val origin: String = ""
    override suspend fun pair(launch: String) = getState()
    override suspend fun unpair() = Result.success(Unit)
    override val isHostAvailable: Boolean = false
    override suspend fun getState(): Result<DshAccountHostSnapshot> = Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
    override suspend fun startSignIn(callbackOrigin: String, clientVersion: String, localeTag: String): Result<DshAccountHostSnapshot> =
        Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
    override suspend fun cancelSignIn(attemptId: String): Result<DshAccountHostSnapshot> =
        Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
    override suspend fun getProfile(): Result<String> = Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
    override suspend fun getBalance(): Result<DeepSeekBalanceSnapshot> = Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
    override suspend fun signOut(): Result<Unit> = Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
}

/**
 * Redacted Android bridge for DeepSeek Account login via a trusted local DSH Host.
 * Keeps DeepSeek Account status completely independent from DeepSeek API Key configs,
 * and honestly reports [HealthState.HOST_MISSING] when no verified DSH Host is installed.
 */
class DeepSeekAccountBridge(
    private val remoteClient: DshAccountRemoteClient = UnavailableDshHostClient,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val _overview = MutableStateFlow(buildInitialOverview())
    val overview: StateFlow<ProviderConnectionOverview> = _overview.asStateFlow()

    private val _lastHostBalance = MutableStateFlow<DeepSeekBalanceSnapshot?>(null)
    val lastHostBalance: StateFlow<DeepSeekBalanceSnapshot?> = _lastHostBalance.asStateFlow()

    private var latestHostEpoch: Long = 0L
    private var latestAttemptId: String? = null
    private var apiConfigCount: Int = 0

    fun sessionTransport(): DshSessionTransport? = remoteClient.sessionTransport()

    suspend fun probeSessionCapability(): DshSessionCapabilityProbe =
        remoteClient.sessionTransport()?.probeSessionCapability()
            ?: DshSessionCapabilityProbe(
                hostPaired = remoteClient.isHostAvailable,
                accountSignedIn = _overview.value.activeRegistration?.hasInferenceGrant == true,
                sessionProtocolSupported = false,
                diagnosticCode = if (remoteClient.isHostAvailable) "SESSION_PROTOCOL_UNSUPPORTED" else "HOST_NOT_PAIRED",
            )

    suspend fun pair(launch: String): Result<Unit> =
        remoteClient.pair(launch).map { applySnapshot(it) }.onFailure { _overview.value = buildUnavailableOverview() }

    suspend fun disconnectHost() {
        remoteClient.unpair()
        latestAttemptId = null
        _lastHostBalance.value = null
        _overview.value = buildUnavailableOverview()
    }

    suspend fun startLocalSignIn(version: String, locale: String) =
        startSignIn(remoteClient.origin, version, locale)

    fun updateApiConfigCount(count: Int) {
        apiConfigCount = count.coerceAtLeast(0)
        _overview.value = _overview.value.copy(apiConfigCount = apiConfigCount)
    }

    suspend fun checkPairing(): Result<Unit> = remoteClient.checkPairing().onFailure {
        if (!remoteClient.isHostAvailable) _overview.value = buildUnavailableOverview()
    }

    suspend fun syncSnapshot(): Result<DshAccountHostSnapshot> {
        if (!remoteClient.isHostAvailable) {
            _overview.value = buildUnavailableOverview()
            return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        }
        return remoteClient.getState().onSuccess { snapshot ->
            applySnapshot(snapshot)
        }.onFailure {
            if (!remoteClient.isHostAvailable) _overview.value = buildUnavailableOverview()
        }
    }

    suspend fun startSignIn(
        callbackOrigin: String,
        clientVersion: String,
        localeTag: String,
    ): Result<String> {
        if (!remoteClient.isHostAvailable) {
            _overview.value = buildUnavailableOverview()
            return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        }
        if (!callbackOrigin.startsWith("http://127.0.0.1:") || callbackOrigin != remoteClient.origin) {
            return Result.failure(IllegalStateException("DSH_HOST_CHANGED"))
        }
        var snapshot = remoteClient.startSignIn(callbackOrigin, clientVersion, localeTag).getOrElse {
            return Result.failure(it)
        }
        applySnapshot(snapshot)
        val id = snapshot.attemptId ?: return Result.failure(IllegalStateException("DSH_MISSING_ATTEMPT"))
        val start = System.nanoTime()
        while (snapshot.phase == DshSignInPhase.INITIALIZING && System.nanoTime() - start < 20_000_000_000L) {
            delay(400)
            snapshot = syncSnapshot().getOrElse { return Result.failure(it) }
        }
        if (snapshot.attemptId != id || latestAttemptId != id) return Result.failure(IllegalStateException("DSH_STALE"))
        val url = snapshot.authorizeUrl
        if (snapshot.phase != DshSignInPhase.WAITING_BROWSER || url.isNullOrBlank() || !isAllowedAuthorizeUrl(url)) {
            return Result.failure(SecurityException("UNTRUSTED_OR_MISSING_AUTHORIZE_URL"))
        }
        return Result.success(url)
    }

    suspend fun cancelSignIn(): Result<Unit> {
        val attemptId = latestAttemptId ?: return Result.success(Unit)
        return remoteClient.cancelSignIn(attemptId).map { snapshot ->
            applySnapshot(snapshot)
        }
    }

    suspend fun fetchHostBalance(): Result<DeepSeekBalanceSnapshot> {
        if (!remoteClient.isHostAvailable) {
            return Result.failure(IllegalStateException("DSH_HOST_UNAVAILABLE"))
        }
        return remoteClient.getBalance().onSuccess {
            _lastHostBalance.value = it
        }
    }

    /**
     * Handles HTTP 401 or DeepSeek business code `40003` invalidation strictly for the matching hostEpoch.
     */
    fun onHostCredentialRejected(hostEpoch: Long, errorCode: String) {
        if (hostEpoch < latestHostEpoch) return
        val current = _overview.value
        val updatedRegs = current.registrations.map { reg ->
            if (reg.grantEpoch == hostEpoch) {
                reg.copy(
                    identity = IdentityState.REAUTH_REQUIRED,
                    grant = GrantState.REVOKED,
                    health = HealthState.INVALIDATED,
                )
            } else {
                reg
            }
        }
        _overview.value = current.copy(
            registrations = updatedRegs,
            health = HealthState.INVALIDATED,
            attemptMessageCode = errorCode,
        )
    }

    suspend fun signOut(): Result<Unit> {
        if (!remoteClient.isHostAvailable) return Result.success(Unit)
        val res = remoteClient.signOut()
        if (res.isFailure) return res
        latestHostEpoch++
        _lastHostBalance.value = null
        latestAttemptId = null
        _overview.value = _overview.value.copy(
            registrations = emptyList(),
            activeConnectionId = null,
            attempt = AttemptState.IDLE,
            health = HealthState.READY,
        )
        return res
    }

    fun applySnapshot(snapshot: DshAccountHostSnapshot) {
        if (snapshot.hostEpoch < latestHostEpoch) return
        latestHostEpoch = snapshot.hostEpoch
        latestAttemptId = snapshot.attemptId

        val attemptState = when (snapshot.phase) {
            DshSignInPhase.IDLE, DshSignInPhase.SUCCEEDED -> AttemptState.IDLE
            DshSignInPhase.INITIALIZING, DshSignInPhase.WAITING_BROWSER -> AttemptState.WAITING_BROWSER
            DshSignInPhase.EXCHANGING -> AttemptState.EXCHANGING
            DshSignInPhase.COMMITTING -> AttemptState.VERIFYING
            DshSignInPhase.CANCELLED -> AttemptState.CANCELLED
            DshSignInPhase.EXPIRED, DshSignInPhase.FAILED -> AttemptState.ERROR
        }

        val regs = if (snapshot.credentialStored && !snapshot.registrationId.isNullOrBlank()) {
            listOf(
                ConnectionRegistrationSummary(
                    connectionId = ConnectionId(snapshot.registrationId),
                    provider = ConnectionProvider.DEEPSEEK,
                    displayLabel = snapshot.maskedProfileLabel ?: "DeepSeek",
                    maskedIdentity = snapshot.maskedProfileLabel,
                    workspaceLabel = snapshot.hostId,
                    identity = if (snapshot.remoteAccepted) IdentityState.VERIFIED else IdentityState.REAUTH_REQUIRED,
                    grant = if (snapshot.remoteAccepted) GrantState.GRANTED else GrantState.IDENTITY_ONLY,
                    grantedScopes = if (snapshot.remoteAccepted) setOf("deepseek-account") else emptySet(),
                    health = if (snapshot.remoteAccepted) HealthState.READY else HealthState.INVALIDATED,
                    grantEpoch = snapshot.hostEpoch,
                    lastVerifiedAtMillis = clockMillis(),
                    isActive = true,
                ),
            )
        } else {
            emptyList()
        }

        _overview.value = ProviderConnectionOverview(
            provider = ConnectionProvider.DEEPSEEK,
            registrations = regs,
            activeConnectionId = regs.firstOrNull()?.connectionId,
            attempt = attemptState,
            attemptMessageCode = snapshot.lastErrorCode,
            health = regs.firstOrNull()?.health ?: HealthState.READY,
            apiConfigCount = apiConfigCount,
            hostAvailable = true,
        )
    }

    private fun buildInitialOverview(): ProviderConnectionOverview =
        if (remoteClient.isHostAvailable) {
            ProviderConnectionOverview(
                provider = ConnectionProvider.DEEPSEEK,
                registrations = emptyList(),
                activeConnectionId = null,
                attempt = AttemptState.IDLE,
                health = HealthState.READY,
                apiConfigCount = apiConfigCount,
                hostAvailable = true,
            )
        } else {
            buildUnavailableOverview()
        }

    private fun buildUnavailableOverview(): ProviderConnectionOverview =
        ProviderConnectionOverview(
            provider = ConnectionProvider.DEEPSEEK,
            registrations = emptyList(),
            activeConnectionId = null,
            attempt = AttemptState.IDLE,
            health = HealthState.HOST_MISSING,
            apiConfigCount = apiConfigCount,
            hostAvailable = false,
        )

    companion object {
        fun isAllowedAuthorizeUrl(url: String): Boolean {
            return runCatching {
                val uri = java.net.URI(url)
                uri.scheme.equals("https", ignoreCase = true) &&
                    uri.host.equals("platform.deepseek.com", ignoreCase = true) &&
                    uri.rawPath == "/dsh/authorize" && uri.port in setOf(-1, 443) && uri.userInfo == null && uri.fragment == null
            }.getOrDefault(false)
        }
    }
}
