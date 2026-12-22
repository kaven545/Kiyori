package com.kiyori.platform.accounts.google

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.kiyori.platform.accounts.secure.OidcSignatures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.pm.PackageManager
import com.kiyori.capability.accounts.AttemptState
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
import com.kiyori.platform.accounts.secure.StoredRegistrationRecord
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class GoogleIdTokenClaims(
    val issuer: String,
    val subject: String,
    val audience: String,
    val authorizedParty: String?,
    val nonce: String?,
    val email: String?,
    val emailVerified: Boolean,
    val displayName: String?,
    val expiresAtEpochSeconds: Long,
)

interface GoogleIdTokenVerifier {
    fun verify(
        rawIdToken: String,
        expectedAudience: String,
        expectedNonce: String,
        nowEpochSeconds: Long,
    ): Result<GoogleIdTokenClaims>
}

/**
 * Validates OIDC ID token claims strictly (issuer, audience, expiry, nonce, non-blank sub)
 * after signature verification by the injected cryptographic verifier.
 */
class StrictGoogleIdTokenValidator(
    private val signatureVerifier: (rawIdToken: String) -> Boolean = OidcSignatures::google,
) : GoogleIdTokenVerifier {
    override fun verify(
        rawIdToken: String,
        expectedAudience: String,
        expectedNonce: String,
        nowEpochSeconds: Long,
    ): Result<GoogleIdTokenClaims> {
        val parts = rawIdToken.split('.')
        if (parts.size != 3) return Result.failure(IllegalArgumentException("INVALID_JWT_FORMAT"))
        if (!signatureVerifier(rawIdToken)) {
            return Result.failure(SecurityException("ID_TOKEN_SIGNATURE_UNVERIFIED"))
        }
        val payloadJson = runCatching {
            val decoded = Base64.getUrlDecoder().decode(parts[1])
            JSONObject(String(decoded, StandardCharsets.UTF_8))
        }.getOrElse {
            return Result.failure(IllegalArgumentException("INVALID_JWT_PAYLOAD"))
        }
        val iss = payloadJson.optString("iss").trim()
        if (iss != "https://accounts.google.com" && iss != "accounts.google.com") {
            return Result.failure(SecurityException("UNEXPECTED_ISSUER"))
        }
        val aud = payloadJson.optString("aud").trim()
        if (expectedAudience.isBlank() || aud != expectedAudience) {
            return Result.failure(SecurityException("AUDIENCE_MISMATCH"))
        }
        val nonce = payloadJson.optString("nonce").takeIf { it.isNotBlank() }
        if (nonce != expectedNonce) {
            return Result.failure(SecurityException("NONCE_MISMATCH"))
        }
        val exp = payloadJson.optLong("exp", 0L)
        if (exp <= nowEpochSeconds) {
            return Result.failure(SecurityException("ID_TOKEN_EXPIRED"))
        }
        val sub = (payloadJson.opt("sub") as? String).orEmpty().trim()
        if (sub.isEmpty()) {
            return Result.failure(SecurityException("MISSING_SUBJECT"))
        }
        return Result.success(
            GoogleIdTokenClaims(
                issuer = iss,
                subject = sub,
                audience = aud,
                authorizedParty = payloadJson.optString("azp").takeIf { it.isNotBlank() },
                nonce = nonce,
                email = payloadJson.optString("email").takeIf { it.isNotBlank() },
                emailVerified = payloadJson.optBoolean("email_verified", false),
                displayName = payloadJson.optString("name").takeIf { it.isNotBlank() },
                expiresAtEpochSeconds = exp,
            ),
        )
    }
}

/**
 * Sole owner for Google device identity connection & optional Drive appData scope tracking.
 * Never grants Gemini subscription quota and never imports browser WebView cookies.
 */
class GoogleConnectionOwner(
    private val store: DeviceRegistrationStore,
    private val grantCoordinator: GrantCoordinator,
    private val serverClientId: String,
    private val gmsAvailableProvider: () -> Boolean,
    private val idTokenVerifier: GoogleIdTokenVerifier = StrictGoogleIdTokenValidator(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val secureRandom = SecureRandom()
    @Volatile
    private var pendingNonce: String? = null
    private val _overview = MutableStateFlow(loadOverview(AttemptState.IDLE, null))
    val overview: StateFlow<ProviderConnectionOverview> = _overview.asStateFlow()

    val isConfigured: Boolean
        get() = serverClientId.isNotBlank()

    fun isGmsAvailable(): Boolean = gmsAvailableProvider()

    suspend fun signIn(activity: Activity) {
        val nonce = withContext(Dispatchers.IO) { beginSignInAttempt() }.getOrNull() ?: return
        try {
            val option = GetSignInWithGoogleOption.Builder(serverClientId).setNonce(nonce).build()
            val response = CredentialManager.create(activity).getCredential(
                activity, GetCredentialRequest.Builder().addCredentialOption(option).build(),
            )
            val credential = response.credential as CustomCredential
            require(credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
            withContext(Dispatchers.IO) { completeSignInWithIdToken(token, nonce) }
        } catch (e: Exception) {
            synchronized(this) {
                if (pendingNonce == nonce) {
                    pendingNonce = null
                    val cancelled = e is GetCredentialCancellationException || e is CancellationException
                    _overview.value = overview.value.copy(
                        attempt = if (cancelled) AttemptState.CANCELLED else AttemptState.ERROR,
                        attemptMessageCode = if (e is NoCredentialException) "NO_CREDENTIAL" else "GOOGLE_FAILED",
                    )
                }
            }
            if (e is CancellationException) throw e
        }
    }

    suspend fun disconnect(context: Context, id: ConnectionId) {
        withContext(Dispatchers.IO) { signOut(id) }
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: androidx.credentials.exceptions.ClearCredentialException) {
            _overview.value = overview.value.copy(attempt = AttemptState.ERROR, attemptMessageCode = "CLEAR_FAILED")
        }
    }

    @Synchronized
    fun beginSignInAttempt(): Result<String> {
        if (!gmsAvailableProvider()) {
            _overview.value = loadOverview(AttemptState.ERROR, "GMS_UNAVAILABLE")
            return Result.failure(IllegalStateException("GMS_UNAVAILABLE"))
        }
        if (!isConfigured) {
            _overview.value = loadOverview(AttemptState.ERROR, "GOOGLE_CLIENT_NOT_CONFIGURED")
            return Result.failure(IllegalStateException("GOOGLE_CLIENT_NOT_CONFIGURED"))
        }
        val nonceBytes = ByteArray(24).also(secureRandom::nextBytes)
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes)
        pendingNonce = nonce
        _overview.value = loadOverview(AttemptState.WAITING_BROWSER, null)
        return Result.success(nonce)
    }

    @Synchronized
    fun cancelSignInAttempt() {
        pendingNonce = null
        // Cancellation preserves any existing active registration.
        _overview.value = loadOverview(AttemptState.CANCELLED, "USER_CANCELLED")
    }

    @Synchronized
    fun completeSignInWithIdToken(rawIdToken: String, attemptNonce: String? = pendingNonce): Result<ConnectionRegistrationSummary> {
        val expectedNonce = pendingNonce
            ?: return Result.failure(IllegalStateException("NO_ACTIVE_ATTEMPT"))
        if (expectedNonce != attemptNonce) return Result.failure(IllegalStateException("STALE_ATTEMPT"))
        pendingNonce = null
        _overview.value = loadOverview(AttemptState.VERIFYING, null)

        val verified = idTokenVerifier.verify(
            rawIdToken = rawIdToken,
            expectedAudience = serverClientId,
            expectedNonce = expectedNonce,
            nowEpochSeconds = clockMillis() / 1000L,
        ).getOrElse { error ->
            _overview.value = loadOverview(AttemptState.ERROR, error.message ?: "VERIFICATION_FAILED")
            return Result.failure(error)
        }

        val existing = store.listByProvider(ConnectionProvider.GOOGLE)
        val matched = existing.firstOrNull { it.subject == verified.subject }
        val connectionId = matched?.connectionId ?: "goog_${UUID.randomUUID()}"
        val nextEpoch = (matched?.grantEpoch ?: 0L) + 1L
        val record = StoredRegistrationRecord(
            connectionId = connectionId,
            providerId = ConnectionProvider.GOOGLE.stableId,
            subject = verified.subject,
            displayLabel = verified.displayName ?: IdentityRedactor.maskEmail(verified.email) ?: "Google",
            maskedIdentity = IdentityRedactor.maskEmail(verified.email) ?: IdentityRedactor.maskSubject(verified.subject),
            identityState = IdentityState.VERIFIED.name,
            grantState = GrantState.IDENTITY_ONLY.name,
            grantedScopes = listOf("openid", "profile", "email"),
            healthState = HealthState.READY.name,
            grantEpoch = nextEpoch,
            tokenVersion = (matched?.tokenVersion ?: 0L) + 1L,
            lastVerifiedAtMillis = clockMillis(),
            isActive = true,
        )
        // Deactivate any other Google device identity so single active identity invariant holds.
        existing.filter { it.connectionId != connectionId && it.isActive }.forEach { other ->
            store.writeAtomic(ConnectionProvider.GOOGLE, other.copy(isActive = false))
        }
        store.writeAtomic(ConnectionProvider.GOOGLE, record)
        _overview.value = loadOverview(AttemptState.IDLE, null)
        return Result.success(record.toSummary())
    }

    /**
     * Records Drive `drive.appdata` authorization ONLY when the authorized account matches the
     * active Google identity subject. Rejecting or mismatching never revokes the base Google identity.
     */
    @Synchronized
    fun recordDriveAuthorization(
        connectionId: ConnectionId,
        authorizedSubject: String?,
        granted: Boolean,
    ): Result<Boolean> {
        val current = store.read(ConnectionProvider.GOOGLE, connectionId)
            ?: return Result.failure(IllegalStateException("GOOGLE_NOT_CONNECTED"))
        if (!granted) {
            return Result.success(false)
        }
        if (authorizedSubject.isNullOrBlank() || authorizedSubject != current.subject) {
            return Result.failure(SecurityException("DRIVE_ACCOUNT_SUBJECT_MISMATCH"))
        }
        val scopes = (current.grantedScopes + DRIVE_APPDATA_SCOPE).distinct()
        store.writeAtomic(
            ConnectionProvider.GOOGLE,
            current.copy(
                grantState = GrantState.GRANTED.name,
                grantedScopes = scopes,
                lastVerifiedAtMillis = clockMillis(),
            ),
        )
        _overview.value = loadOverview(AttemptState.IDLE, null)
        return Result.success(true)
    }

    suspend fun selectActive(connectionId: ConnectionId) {
        val records = store.listByProvider(ConnectionProvider.GOOGLE)
        if (records.none { it.connectionId == connectionId.value }) return
        records.forEach { rec ->
            val shouldBeActive = rec.connectionId == connectionId.value
            if (rec.isActive != shouldBeActive) {
                store.writeAtomic(ConnectionProvider.GOOGLE, rec.copy(isActive = shouldBeActive))
            }
        }
        _overview.value = loadOverview(AttemptState.IDLE, null)
    }

    suspend fun signOut(connectionId: ConnectionId) {
        grantCoordinator.revokeLocalGrant(
            provider = ConnectionProvider.GOOGLE,
            connectionId = connectionId,
            keepIssuedClientForReauth = false,
        )
        _overview.value = loadOverview(AttemptState.IDLE, null)
    }

    fun refreshLocalSnapshot() {
        _overview.value = loadOverview(AttemptState.IDLE, null)
    }

    private fun loadOverview(attempt: AttemptState, messageCode: String?): ProviderConnectionOverview {
        val records = store.listByProvider(ConnectionProvider.GOOGLE)
        val summaries = records.map { it.toSummary() }
        val active = summaries.firstOrNull { it.isActive }
        val gmsReady = gmsAvailableProvider()
        val health = when {
            !gmsReady -> HealthState.HOST_MISSING
            active != null -> active.health
            !isConfigured -> HealthState.UNKNOWN
            else -> HealthState.READY
        }
        return ProviderConnectionOverview(
            provider = ConnectionProvider.GOOGLE,
            registrations = summaries,
            activeConnectionId = active?.connectionId,
            attempt = attempt,
            attemptMessageCode = messageCode,
            health = health,
            driveGranted = active?.grantedScopes?.contains(DRIVE_APPDATA_SCOPE) == true,
            hostAvailable = gmsReady,
        )
    }

    private fun StoredRegistrationRecord.toSummary(): ConnectionRegistrationSummary =
        ConnectionRegistrationSummary(
            connectionId = ConnectionId(connectionId),
            provider = ConnectionProvider.GOOGLE,
            displayLabel = displayLabel,
            maskedIdentity = maskedIdentity,
            workspaceLabel = null,
            identity = runCatching { IdentityState.valueOf(identityState) }.getOrDefault(IdentityState.UNKNOWN),
            grant = runCatching { GrantState.valueOf(grantState) }.getOrDefault(GrantState.NONE),
            grantedScopes = grantedScopes.toSet(),
            health = runCatching { HealthState.valueOf(healthState) }.getOrDefault(HealthState.UNKNOWN),
            grantEpoch = grantEpoch,
            lastVerifiedAtMillis = lastVerifiedAtMillis,
            isActive = isActive,
        )

    companion object {
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

        fun isPlayServicesInstalled(context: Context): Boolean {
            return runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo("com.google.android.gms", PackageManager.GET_ACTIVITIES)
                true
            }.getOrDefault(false)
        }
    }
}
