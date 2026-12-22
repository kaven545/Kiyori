package com.kiyori.platform.accounts.secure

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ScopedTokenLease(
    val connectionId: ConnectionId,
    val grantEpoch: Long,
    val tokenVersion: Long,
    val accessToken: String,
    val expiresAtMillis: Long?,
)

data class TokenRefreshOutcome(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtMillis: Long?,
    val grantedScopes: List<String>? = null,
)

enum class RefreshFailureKind {
    INVALID_GRANT,
    INVALID_CLIENT,
    TRANSIENT_NETWORK,
    PERSISTENCE_FAILED,
}

sealed interface RefreshResult {
    data class Success(val lease: ScopedTokenLease) : RefreshResult
    data class Failed(val kind: RefreshFailureKind, val message: String) : RefreshResult
}

/**
 * Serializes per-registration refresh, revocation, and CAS commits while never holding a mutex
 * across network I/O or browser/UI calls. Concurrent refreshes for the same registration share
 * a single in-flight [CompletableDeferred], and sign-out increments [grantEpoch] immediately so
 * late responses cannot revive a signed-out session.
 */
class GrantCoordinator(
    private val store: DeviceRegistrationStore,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val inflightRefreshes = ConcurrentHashMap<String, InflightRefresh>()

    private data class InflightRefresh(
        val expectedGrantEpoch: Long,
        val expectedTokenVersion: Long,
        val deferred: CompletableDeferred<RefreshResult>,
    )

    private fun key(provider: ConnectionProvider, connectionId: ConnectionId): String =
        "${provider.stableId}:${connectionId.value}"

    private fun mutexFor(provider: ConnectionProvider, connectionId: ConnectionId): Mutex =
        locks.computeIfAbsent(key(provider, connectionId)) { Mutex() }

    /**
     * Acquires a valid scoped access token lease for a trusted caller, refreshing proactively
     * when within the refresh lead window (default 90s, scaled for short TTLs).
     */
    suspend fun acquireAccessToken(
        provider: ConnectionProvider,
        connectionId: ConnectionId,
        expectedGrantEpoch: Long,
        forceRefreshOnUnauthorizedTokenVersion: Long? = null,
        performNetworkRefresh: suspend (StoredRegistrationRecord) -> TokenRefreshOutcome,
    ): RefreshResult {
        val k = key(provider, connectionId)
        val mutex = mutexFor(provider, connectionId)

        val joinExisting: CompletableDeferred<RefreshResult>?
        val recordToRefresh: StoredRegistrationRecord?
        val createdDeferred: CompletableDeferred<RefreshResult>?

        mutex.withLock {
            val current = store.read(provider, connectionId)
                ?: return RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "Registration missing")
            if (current.grantEpoch != expectedGrantEpoch ||
                current.identityState == IdentityState.SIGNED_OUT.name ||
                current.grantState == GrantState.REVOKED.name
            ) {
                return RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "Grant epoch revoked or changed")
            }
            // Check active in-process refresh BEFORE the disk rotationPending guard so concurrent
            // callers coalesce onto the single in-flight refresh instead of tripping the crash-recovery
            // sentinel that the leading coroutine wrote before releasing the mutex.
            val existing = inflightRefreshes[k]
            if (existing != null &&
                existing.expectedGrantEpoch == current.grantEpoch &&
                existing.expectedTokenVersion == current.tokenVersion
            ) {
                joinExisting = existing.deferred
                recordToRefresh = null
                createdDeferred = null
            } else {
                if (current.rotationPending) {
                    return RefreshResult.Failed(RefreshFailureKind.PERSISTENCE_FAILED, "Rotation state unknown; reauth required")
                }
                val now = clockMillis()
                val needsRefresh = forceRefreshOnUnauthorizedTokenVersion == current.tokenVersion ||
                    current.accessToken.isNullOrBlank() ||
                    isExpiringSoon(current.expiresAtMillis, now)
                if (!needsRefresh) {
                    return RefreshResult.Success(
                        ScopedTokenLease(
                            connectionId = connectionId,
                            grantEpoch = current.grantEpoch,
                            tokenVersion = current.tokenVersion,
                            accessToken = requireNotNull(current.accessToken),
                            expiresAtMillis = current.expiresAtMillis,
                        ),
                    )
                }
                if (current.refreshToken.isNullOrBlank()) {
                    return RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "Refresh token unavailable")
                }

                val deferred = CompletableDeferred<RefreshResult>()
                // Mark rotation pending before releasing mutex so a crash mid-rotation blocks blind reuse.
                store.writeAtomic(provider, current.copy(rotationPending = true))
                inflightRefreshes[k] = InflightRefresh(current.grantEpoch, current.tokenVersion, deferred)
                joinExisting = null
                recordToRefresh = current
                createdDeferred = deferred
            }
        }

        if (joinExisting != null) {
            return joinExisting.await()
        }

        val snapshot = requireNotNull(recordToRefresh)
        val deferred = requireNotNull(createdDeferred)
        // Once a refresh is in flight its token may already have rotated. Keep the on-disk
        // sentinel on cancellation and finish all other waiters, even if persistence throws.
        var outcome: RefreshResult = RefreshResult.Failed(
            RefreshFailureKind.PERSISTENCE_FAILED, "Rotation outcome unknown",
        )
        try {
            outcome = try {
                val refreshed = performNetworkRefresh(snapshot)
                withContext(NonCancellable) {
                    commitRefresh(provider, connectionId, snapshot.grantEpoch, snapshot.tokenVersion, refreshed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: RefreshException) {
                handleRefreshFailure(provider, connectionId, snapshot.grantEpoch, snapshot.tokenVersion,
                    error.kind, error.message.orEmpty())
            } catch (error: Exception) {
                handleRefreshFailure(provider, connectionId, snapshot.grantEpoch, snapshot.tokenVersion,
                    RefreshFailureKind.TRANSIENT_NETWORK, error::class.java.simpleName)
            }
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (inflightRefreshes[k]?.deferred === deferred) inflightRefreshes.remove(k)
                    deferred.complete(outcome)
                }
            }
        }
        return deferred.await()
    }

    private suspend fun commitRefresh(
        provider: ConnectionProvider,
        connectionId: ConnectionId,
        expectedGrantEpoch: Long,
        expectedTokenVersion: Long,
        outcome: TokenRefreshOutcome,
    ): RefreshResult {
        val mutex = mutexFor(provider, connectionId)
        return mutex.withLock {
            val latest = store.read(provider, connectionId)
                ?: return@withLock RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "Signed out during refresh")
            if (latest.grantEpoch != expectedGrantEpoch || latest.tokenVersion != expectedTokenVersion) {
                return@withLock RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "Stale refresh discarded after epoch change")
            }
            val nextVersion = latest.tokenVersion + 1L
            val updated = latest.copy(
                accessToken = outcome.accessToken,
                refreshToken = outcome.refreshToken ?: latest.refreshToken,
                expiresAtMillis = outcome.expiresAtMillis,
                grantedScopes = outcome.grantedScopes ?: latest.grantedScopes,
                tokenVersion = nextVersion,
                rotationPending = false,
                healthState = HealthState.READY.name,
                lastVerifiedAtMillis = clockMillis(),
            )
            try {
                store.writeAtomic(provider, updated)
            } catch (error: Throwable) {
                return@withLock RefreshResult.Failed(
                    RefreshFailureKind.PERSISTENCE_FAILED,
                    error.message ?: "Failed to persist rotated token",
                )
            }
            RefreshResult.Success(
                ScopedTokenLease(
                    connectionId = connectionId,
                    grantEpoch = updated.grantEpoch,
                    tokenVersion = updated.tokenVersion,
                    accessToken = outcome.accessToken,
                    expiresAtMillis = updated.expiresAtMillis,
                ),
            )
        }
    }

    private suspend fun handleRefreshFailure(
        provider: ConnectionProvider,
        connectionId: ConnectionId,
        expectedGrantEpoch: Long,
        expectedTokenVersion: Long,
        kind: RefreshFailureKind,
        message: String,
    ): RefreshResult {
        val mutex = mutexFor(provider, connectionId)
        mutex.withLock {
            val latest = store.read(provider, connectionId) ?: return@withLock
            if (latest.grantEpoch != expectedGrantEpoch || latest.tokenVersion != expectedTokenVersion) {
                return@withLock
            }
            val updated = when (kind) {
                RefreshFailureKind.INVALID_GRANT -> latest.copy(
                    identityState = IdentityState.REAUTH_REQUIRED.name,
                    grantState = GrantState.REVOKED.name,
                    healthState = HealthState.INVALIDATED.name,
                    accessToken = null,
                    refreshToken = null,
                    rotationPending = false,
                    grantEpoch = latest.grantEpoch + 1L,
                )

                RefreshFailureKind.INVALID_CLIENT -> latest.copy(
                    healthState = HealthState.INVALIDATED.name,
                    rotationPending = false,
                )

                RefreshFailureKind.TRANSIENT_NETWORK -> latest.copy(
                    healthState = HealthState.OFFLINE.name,
                    rotationPending = false,
                )

                RefreshFailureKind.PERSISTENCE_FAILED -> latest.copy(
                    identityState = IdentityState.REAUTH_REQUIRED.name,
                    rotationPending = true,
                )
            }
            runCatching { store.writeAtomic(provider, updated) }
        }
        return RefreshResult.Failed(kind, message)
    }

    /**
     * Immediately bumps [grantEpoch] and clears local tokens before invoking optional remote revocation,
     * guaranteeing no late refresh or stale callback can re-activate the signed-out registration.
     */
    suspend fun revokeLocalGrant(
        provider: ConnectionProvider,
        connectionId: ConnectionId,
        keepIssuedClientForReauth: Boolean,
    ): String? {
        val k = key(provider, connectionId)
        val mutex = mutexFor(provider, connectionId)
        return mutex.withLock {
            inflightRefreshes.remove(k)?.deferred?.complete(
                RefreshResult.Failed(RefreshFailureKind.INVALID_GRANT, "Revoked by user"),
            )
            val current = store.read(provider, connectionId) ?: return@withLock null
            val previousRefresh = current.refreshToken
            if (keepIssuedClientForReauth && !current.issuedClientId.isNullOrBlank()) {
                store.writeAtomic(
                    provider,
                    current.copy(
                        identityState = IdentityState.SIGNED_OUT.name,
                        grantState = GrantState.REVOKED.name,
                        healthState = HealthState.INVALIDATED.name,
                        accessToken = null,
                        refreshToken = null,
                        expiresAtMillis = null,
                        rotationPending = false,
                        grantEpoch = current.grantEpoch + 1L,
                        tokenVersion = current.tokenVersion + 1L,
                        isActive = false,
                    ),
                )
            } else {
                store.delete(provider, connectionId)
            }
            previousRefresh
        }
    }

    private fun isExpiringSoon(expiresAtMillis: Long?, nowMillis: Long): Boolean {
        if (expiresAtMillis == null) return false
        val remaining = expiresAtMillis - nowMillis
        return remaining <= DEFAULT_REFRESH_LEAD_MILLIS
    }

    companion object {
        const val DEFAULT_REFRESH_LEAD_MILLIS: Long = 90_000L
    }
}

class RefreshException(
    val kind: RefreshFailureKind,
    message: String,
) : Exception(message)
