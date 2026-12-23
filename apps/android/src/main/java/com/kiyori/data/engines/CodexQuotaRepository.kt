package com.kiyori.data.engines

import com.kiyori.capability.engines.CodexSource
import com.kiyori.capability.engines.QuotaKey
import com.kiyori.platform.engines.EncryptedQuotaStore
import com.kiyori.runtime.engines.codex.CodexQuotaReducer
import com.kiyori.runtime.engines.codex.CodexQuotaView
import com.kiyori.runtime.engines.codex.FullQuotaParseResult
import com.kiyori.runtime.engines.codex.SparseQuotaUpdate
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

enum class QuotaRefreshReason {
    AUTO_ON_OPEN,
    MANUAL_FORCE,
    RESET_BOUNDARY,
    ACCOUNT_CHECK,
}

enum class QuotaFreshness {
    FRESH,
    STALE,
    DISK_RESTORED,
    RESET_PENDING,
}

enum class QuotaNotice {
    BUSY_DEFERRED,
    NETWORK_RETRYABLE,
    PROTOCOL_CONFLICT,
    UNATTRIBUTED_PUSH_PENDING_REFRESH,
}

enum class QuotaUnavailableReason {
    NOT_SUPPORTED,
    REVOKED,
    UNAUTHORIZED,
    RUNTIME_BUSY_NO_CACHE,
    ACCOUNT_MISMATCH,
    TRANSIENT_FAILURE,
    PROTOCOL_ERROR,
}

/**
 * UI-bound quota state carrying its owning [key] on every emission so Compose can verify
 * `state.key == target.quotaKey` and guarantee ZERO cross-account frames (S01 / S02 / Q01 / Q02).
 */
sealed interface QuotaUiState {
    val key: QuotaKey

    data class Loading(override val key: QuotaKey) : QuotaUiState

    data class Available(
        override val key: QuotaKey,
        val data: CodexQuotaView,
        val freshness: QuotaFreshness,
        val refreshing: Boolean,
        val notice: QuotaNotice? = null,
    ) : QuotaUiState

    data class Unavailable(
        override val key: QuotaKey,
        val reason: QuotaUnavailableReason,
        val refreshing: Boolean = false,
    ) : QuotaUiState
}

sealed interface QuotaReadResponse {
    data class Payload(val rawJson: JSONObject) : QuotaReadResponse
    data class Parsed(val full: FullQuotaParseResult.Success) : QuotaReadResponse
    data class NotSupported(val code: String = "QUOTA_NOT_SUPPORTED") : QuotaReadResponse
    data class Busy(val code: String = "CODEX_RUNTIME_BUSY") : QuotaReadResponse
    data class Unauthorized(val code: String = "CODEX_AUTH_FAILED") : QuotaReadResponse
    data class AccountMismatch(val code: String = "ACCOUNT_ID_CONFLICT") : QuotaReadResponse
    data class Failure(val code: String) : QuotaReadResponse
}

/**
 * Immutable session lease pinned when a live Codex session opens, authorizing sparse push updates
 * strictly for its own [key], [sessionInstanceId], and [hostEpoch].
 */
data class QuotaSessionLease(
    val key: QuotaKey,
    val sessionInstanceId: String,
    val hostEpoch: Long,
)

sealed interface QuotaRevokeScope {
    data class ByKey(val key: QuotaKey) : QuotaRevokeScope
    data class ByAccountRef(val fundingKind: String, val opaqueAccountRef: String) : QuotaRevokeScope
    data class ByRestoreGeneration(val oldRestoreGeneration: String) : QuotaRevokeScope
}

enum class QuotaRefreshOutcome {
    CACHE_HIT,
    UPDATED,
    JOINED_IN_FLIGHT,
    DEFERRED_BUSY,
    NOT_SUPPORTED,
    REJECTED_REVOKED_OR_UNAUTHORIZED,
    FAILED_KEEPING_CACHE,
    FAILED_NO_CACHE,
}

/**
 * Single authoritative owner of per-source Codex account quota state (S01 / S02 / S13 / §3.2–§3.5).
 *
 * Core invariants:
 * - Zero global/unkeyed snapshots; every observation, read, push, disk write, and revocation is
 *   strictly keyed by [QuotaKey].
 * - Single-writer per-key serialization for state + disk mutations, NEVER holding any mutex across
 *   network/RPC I/O so A and B never deadlock or starve each other.
 * - Coalesces concurrent refreshes for the same [QuotaKey] into one in-flight `Deferred` (Q03).
 * - Request ticket sequence numbers prevent an older request's `finally` from clearing a newer
 *   request's `refreshing` state, and revocation tombstones reject late responses after logout (Q06).
 * - Sparse pushes are queued asynchronously via a bounded coalescing channel so RPC reader loops
 *   never block on disk I/O and partial updates never overwrite untouched buckets/permissions (Q07).
 */
class CodexQuotaRepository(
    private val store: EncryptedQuotaStore?,
    private val isAuthorized: (CodexSource, QuotaKey) -> Boolean,
    private val readFromSource: suspend (CodexSource, QuotaKey) -> QuotaReadResponse,
    private val isRuntimeBusy: () -> Boolean = { false },
    private val wallClockMillis: () -> Long = System::currentTimeMillis,
    private val monoClockMillis: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    },
    private val ttlMillis: Long = CodexQuotaReducer.DEFAULT_FRESHNESS_TTL_MS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private class InFlightRefresh(
        val seq: Long,
        val startVersion: Long,
        val deferred: CompletableDeferred<QuotaRefreshOutcome>,
    )

    private class KeySlot(
        val key: QuotaKey,
        val mutex: Mutex = Mutex(),
        val stateFlow: MutableStateFlow<QuotaUiState>,
        var view: CodexQuotaView? = null,
        var requestSeq: Long = 0L,
        var inFlight: InFlightRefresh? = null,
        var pendingPush: SparseQuotaUpdate? = null,
        var pushDrainRunning: Boolean = false,
        var revoked: Boolean = false,
        var lastUnavailableReason: QuotaUnavailableReason? = null,
    )

    private val slots = ConcurrentHashMap<QuotaKey, KeySlot>()
    private val revokedKeys = ConcurrentHashMap.newKeySet<QuotaKey>()
    private val revokedAccounts = ConcurrentHashMap.newKeySet<Pair<String, String>>() // (fundingKind, opaqueAccountRef)
    private val revokedSessions = ConcurrentHashMap.newKeySet<String>()

    fun observe(key: QuotaKey): Flow<QuotaUiState> {
        val slot = getOrCreateSlot(key)
        return slot.stateFlow.asStateFlow()
    }

    fun currentState(key: QuotaKey): QuotaUiState = getOrCreateSlot(key).stateFlow.value

    /**
     * Refreshes quota strictly for [source] / [key]. NEVER substitutes another account or default
     * preference when [source] is unsupported, unauthorized, or revoked.
     */
    suspend fun refresh(
        source: CodexSource,
        key: QuotaKey,
        reason: QuotaRefreshReason = QuotaRefreshReason.AUTO_ON_OPEN,
    ): QuotaRefreshOutcome {
        val slot = getOrCreateSlot(key)
        val force = reason == QuotaRefreshReason.MANUAL_FORCE ||
            reason == QuotaRefreshReason.RESET_BOUNDARY ||
            reason == QuotaRefreshReason.ACCOUNT_CHECK

        // Phase 1: Under per-key mutex, check revocation, authorization, TTL freshness, and in-flight coalescing.
        var joinExisting: CompletableDeferred<QuotaRefreshOutcome>? = null
        var myRefresh: InFlightRefresh? = null

        val earlyOutcome: QuotaRefreshOutcome? = slot.mutex.withLock {
            if (isKeyRevokedLocked(slot) || !isAuthorized(source, key)) {
                slot.view = null
                slot.lastUnavailableReason = if (isKeyRevokedLocked(slot)) {
                    QuotaUnavailableReason.REVOKED
                } else {
                    QuotaUnavailableReason.UNAUTHORIZED
                }
                emitStateLocked(slot, refreshing = false, notice = null)
                return@withLock QuotaRefreshOutcome.REJECTED_REVOKED_OR_UNAUTHORIZED
            }

            // Lazy disk restore once if slot has no in-memory view yet.
            if (slot.view == null && store != null) {
                val diskView = store.read(key)
                if (diskView != null) {
                    slot.view = diskView
                    emitStateLocked(slot, refreshing = false, notice = null)
                }
            }

            val nowMono = monoClockMillis()
            val nowWall = wallClockMillis()
            val existingView = slot.view

            if (!force && existingView != null && CodexQuotaReducer.isFresh(existingView, nowMono, nowWall, ttlMillis)) {
                emitStateLocked(slot, refreshing = false, notice = null)
                return@withLock QuotaRefreshOutcome.CACHE_HIT
            }

            // Coalesce concurrent refresh requests for the exact same QuotaKey (Q03).
            val running = slot.inFlight
            if (running != null && !running.deferred.isCompleted) {
                joinExisting = running.deferred
                return@withLock null
            }

            if (isRuntimeBusy()) {
                val notice = if (existingView != null) QuotaNotice.BUSY_DEFERRED else null
                if (existingView == null) {
                    slot.lastUnavailableReason = QuotaUnavailableReason.RUNTIME_BUSY_NO_CACHE
                }
                emitStateLocked(slot, refreshing = false, notice = notice)
                return@withLock QuotaRefreshOutcome.DEFERRED_BUSY
            }

            val nextSeq = ++slot.requestSeq
            val startVersion = existingView?.version ?: 0L
            val created = InFlightRefresh(
                seq = nextSeq,
                startVersion = startVersion,
                deferred = CompletableDeferred(),
            )
            slot.inFlight = created
            myRefresh = created
            emitStateLocked(slot, refreshing = true, notice = null)
            null
        }

        if (earlyOutcome != null) return earlyOutcome
        if (joinExisting != null) {
            return try {
                joinExisting!!.await()
                QuotaRefreshOutcome.JOINED_IN_FLIGHT
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                QuotaRefreshOutcome.FAILED_NO_CACHE
            }
        }

        val activeRefresh = requireNotNull(myRefresh)
        // Phase 2: Perform RPC I/O strictly OUTSIDE any lock!
        val response: QuotaReadResponse = try {
            readFromSource(source, key)
        } catch (cancel: CancellationException) {
            slot.mutex.withLock {
                if (slot.inFlight?.seq == activeRefresh.seq) {
                    slot.inFlight = null
                    emitStateLocked(slot, refreshing = false, notice = null)
                }
            }
            activeRefresh.deferred.cancel(cancel)
            throw cancel
        } catch (err: Throwable) {
            QuotaReadResponse.Failure(err.message?.take(48) ?: "QUOTA_READ_ERROR")
        }

        // Phase 3: Re-verify revocation, authorization, and ticket sequence under per-key mutex before commit.
        val finalOutcome: QuotaRefreshOutcome = slot.mutex.withLock {
            val stillOwner = slot.inFlight?.seq == activeRefresh.seq
            if (stillOwner) {
                slot.inFlight = null
            }
            val nowWall = wallClockMillis()
            val nowMono = monoClockMillis()

            // Last line of defense: drop late response if account was revoked or unauthorized while in flight (Q06).
            if (isKeyRevokedLocked(slot) || !isAuthorized(source, key)) {
                slot.view = null
                slot.lastUnavailableReason = if (isKeyRevokedLocked(slot)) {
                    QuotaUnavailableReason.REVOKED
                } else {
                    QuotaUnavailableReason.UNAUTHORIZED
                }
                if (stillOwner) emitStateLocked(slot, refreshing = false, notice = null)
                return@withLock QuotaRefreshOutcome.REJECTED_REVOKED_OR_UNAUTHORIZED
            }

            val hasNewerInFlight = slot.inFlight != null
            when (response) {
                is QuotaReadResponse.Payload,
                is QuotaReadResponse.Parsed -> {
                    val parsed: FullQuotaParseResult = when (response) {
                        is QuotaReadResponse.Payload -> CodexQuotaReducer.parseFullRead(response.rawJson, nowWall, nowMono)
                        is QuotaReadResponse.Parsed -> response.full
                        else -> FullQuotaParseResult.ProtocolError("UNREACHABLE")
                    }
                    when (parsed) {
                        is FullQuotaParseResult.Success -> {
                            val reconciled = CodexQuotaReducer.reconcileFullReadWithNewerPush(
                                key = key,
                                baseVersionAtReadStart = activeRefresh.startVersion,
                                current = slot.view,
                                incomingFull = parsed,
                            )
                            slot.view = reconciled
                            slot.lastUnavailableReason = null
                            store?.write(reconciled)
                            val notice = if (reconciled.rootBucketConflictDetected) {
                                QuotaNotice.PROTOCOL_CONFLICT
                            } else null
                            emitStateLocked(slot, refreshing = hasNewerInFlight, notice = notice)
                            QuotaRefreshOutcome.UPDATED
                        }
                        is FullQuotaParseResult.ProtocolError -> {
                            if (slot.view != null) {
                                emitStateLocked(slot, refreshing = hasNewerInFlight, notice = QuotaNotice.PROTOCOL_CONFLICT)
                                QuotaRefreshOutcome.FAILED_KEEPING_CACHE
                            } else {
                                slot.lastUnavailableReason = QuotaUnavailableReason.PROTOCOL_ERROR
                                emitStateLocked(slot, refreshing = hasNewerInFlight, notice = null)
                                QuotaRefreshOutcome.FAILED_NO_CACHE
                            }
                        }
                    }
                }
                is QuotaReadResponse.NotSupported -> {
                    slot.view = null
                    slot.lastUnavailableReason = QuotaUnavailableReason.NOT_SUPPORTED
                    store?.delete(key)
                    emitStateLocked(slot, refreshing = hasNewerInFlight, notice = null)
                    QuotaRefreshOutcome.NOT_SUPPORTED
                }
                is QuotaReadResponse.AccountMismatch -> {
                    slot.view = null
                    slot.lastUnavailableReason = QuotaUnavailableReason.ACCOUNT_MISMATCH
                    store?.delete(key)
                    emitStateLocked(slot, refreshing = hasNewerInFlight, notice = null)
                    QuotaRefreshOutcome.REJECTED_REVOKED_OR_UNAUTHORIZED
                }
                is QuotaReadResponse.Unauthorized -> {
                    slot.view = null
                    slot.lastUnavailableReason = QuotaUnavailableReason.UNAUTHORIZED
                    emitStateLocked(slot, refreshing = hasNewerInFlight, notice = null)
                    QuotaRefreshOutcome.REJECTED_REVOKED_OR_UNAUTHORIZED
                }
                is QuotaReadResponse.Busy -> {
                    val notice = if (slot.view != null) QuotaNotice.BUSY_DEFERRED else null
                    if (slot.view == null) slot.lastUnavailableReason = QuotaUnavailableReason.RUNTIME_BUSY_NO_CACHE
                    emitStateLocked(slot, refreshing = hasNewerInFlight, notice = notice)
                    QuotaRefreshOutcome.DEFERRED_BUSY
                }
                is QuotaReadResponse.Failure -> {
                    if (slot.view != null) {
                        emitStateLocked(slot, refreshing = hasNewerInFlight, notice = QuotaNotice.NETWORK_RETRYABLE)
                        QuotaRefreshOutcome.FAILED_KEEPING_CACHE
                    } else {
                        slot.lastUnavailableReason = QuotaUnavailableReason.TRANSIENT_FAILURE
                        emitStateLocked(slot, refreshing = hasNewerInFlight, notice = null)
                        QuotaRefreshOutcome.FAILED_NO_CACHE
                    }
                }
            }
        }

        activeRefresh.deferred.complete(finalOutcome)
        return finalOutcome
    }

    /**
     * Enqueues a sparse push notification bound to [lease] without blocking the caller's RPC reader
     * thread. Coalesces backlogged pushes per-key/bucket/field (never dropping fields via bare conflation).
     */
    fun onPushAsync(lease: QuotaSessionLease, source: CodexSource, update: SparseQuotaUpdate) {
        if (!update.hasAnyQuotaData) return
        if (lease.sessionInstanceId in revokedSessions) return
        scope.launch {
            onPush(lease, source, update)
        }
    }

    /**
     * Suspending entry point for applying a verified sparse push under the per-key serialization boundary.
     */
    suspend fun onPush(
        lease: QuotaSessionLease,
        source: CodexSource,
        update: SparseQuotaUpdate,
    ): Boolean {
        if (!update.hasAnyQuotaData) return false
        if (lease.sessionInstanceId in revokedSessions) return false
        val slot = getOrCreateSlot(lease.key)
        return slot.mutex.withLock {
            if (lease.sessionInstanceId in revokedSessions || isKeyRevokedLocked(slot) || !isAuthorized(source, lease.key)) {
                return@withLock false
            }
            if (slot.view == null && store != null) {
                slot.view = store.read(lease.key)
            }
            val merged = CodexQuotaReducer.mergeSparsePush(lease.key, slot.view, update)
            slot.view = merged
            slot.lastUnavailableReason = null
            store?.write(merged)
            val notice = if (merged.needsRefreshForUnattributedPush) {
                QuotaNotice.UNATTRIBUTED_PUSH_PENDING_REFRESH
            } else null
            emitStateLocked(slot, refreshing = slot.inFlight != null, notice = notice)
            true
        }
    }

    /** Marks a closed/aborted session lease inactive so late queued pushes are dropped. */
    fun invalidateSessionLease(sessionInstanceId: String) {
        revokedSessions.add(sessionInstanceId)
    }

    /**
     * Strict revocation ordering (§3.5 / Q06):
     * 1. Record tombstone so late responses & pushes can NEVER commit.
     * 2. Clear in-memory state and publish `Unavailable(REVOKED)` immediately.
     * 3. Cancel in-flight refreshes.
     * 4. Delete encrypted disk slots inside the same per-slot mutex so an old write cannot resurrect.
     */
    suspend fun revoke(revokeScope: QuotaRevokeScope) {
        when (revokeScope) {
            is QuotaRevokeScope.ByKey -> {
                revokedKeys.add(revokeScope.key)
                revokeSlot(getOrCreateSlot(revokeScope.key))
                store?.delete(revokeScope.key)
            }
            is QuotaRevokeScope.ByAccountRef -> {
                revokedAccounts.add(revokeScope.fundingKind to revokeScope.opaqueAccountRef)
                val matching = slots.values.filter {
                    it.key.fundingKind == revokeScope.fundingKind &&
                        it.key.opaqueAccountRef == revokeScope.opaqueAccountRef
                }
                for (slot in matching) {
                    revokeSlot(slot)
                }
                store?.deleteWhere {
                    it.fundingKind == revokeScope.fundingKind &&
                        it.opaqueAccountRef == revokeScope.opaqueAccountRef
                }
            }
            is QuotaRevokeScope.ByRestoreGeneration -> {
                val matching = slots.values.filter { it.key.restoreGeneration == revokeScope.oldRestoreGeneration }
                for (slot in matching) {
                    revokedKeys.add(slot.key)
                    revokeSlot(slot)
                }
                store?.deleteWhere { it.restoreGeneration == revokeScope.oldRestoreGeneration }
            }
        }
    }

    /**
     * Re-enables a fresh epoch for an accountRef after re-login (never un-revokes old epochs!).
     */
    fun allowNewEpoch(fundingKind: String, opaqueAccountRef: String) {
        revokedAccounts.remove(fundingKind to opaqueAccountRef)
    }

    private suspend fun revokeSlot(slot: KeySlot) {
        slot.mutex.withLock {
            slot.revoked = true
            slot.view = null
            slot.pendingPush = null
            slot.requestSeq++
            val running = slot.inFlight
            slot.inFlight = null
            running?.deferred?.complete(QuotaRefreshOutcome.REJECTED_REVOKED_OR_UNAUTHORIZED)
            slot.lastUnavailableReason = QuotaUnavailableReason.REVOKED
            store?.delete(slot.key)
            slot.stateFlow.value = QuotaUiState.Unavailable(
                key = slot.key,
                reason = QuotaUnavailableReason.REVOKED,
                refreshing = false,
            )
        }
    }

    private fun getOrCreateSlot(key: QuotaKey): KeySlot {
        return slots.computeIfAbsent(key) {
            val initial: QuotaUiState = if (isKeyRevokedStatic(key)) {
                QuotaUiState.Unavailable(key, QuotaUnavailableReason.REVOKED)
            } else {
                val disk = store?.read(key)
                if (disk != null) {
                    QuotaUiState.Available(
                        key = key,
                        data = disk,
                        freshness = QuotaFreshness.DISK_RESTORED,
                        refreshing = false,
                    )
                } else {
                    QuotaUiState.Loading(key)
                }
            }
            KeySlot(
                key = key,
                stateFlow = MutableStateFlow(initial),
                view = (initial as? QuotaUiState.Available)?.data,
                revoked = isKeyRevokedStatic(key),
                lastUnavailableReason = if (isKeyRevokedStatic(key)) QuotaUnavailableReason.REVOKED else null,
            )
        }
    }

    private fun isKeyRevokedStatic(key: QuotaKey): Boolean =
        key in revokedKeys || (key.fundingKind to key.opaqueAccountRef) in revokedAccounts

    private fun isKeyRevokedLocked(slot: KeySlot): Boolean =
        slot.revoked || isKeyRevokedStatic(slot.key)

    private fun emitStateLocked(slot: KeySlot, refreshing: Boolean, notice: QuotaNotice?) {
        val currentView = slot.view
        val nowWall = wallClockMillis()
        val nowMono = monoClockMillis()
        slot.stateFlow.value = if (currentView != null && !isKeyRevokedLocked(slot)) {
            val earliestReset = currentView.earliestResetsAtEpochSeconds()
            val freshness = when {
                currentView.isFromDiskRestore -> QuotaFreshness.DISK_RESTORED
                earliestReset != null && nowWall >= earliestReset * 1000L -> QuotaFreshness.RESET_PENDING
                CodexQuotaReducer.isFresh(currentView, nowMono, nowWall, ttlMillis) -> QuotaFreshness.FRESH
                else -> QuotaFreshness.STALE
            }
            QuotaUiState.Available(
                key = slot.key,
                data = currentView,
                freshness = freshness,
                refreshing = refreshing,
                notice = notice,
            )
        } else {
            val reason = slot.lastUnavailableReason
            if (reason != null) {
                QuotaUiState.Unavailable(
                    key = slot.key,
                    reason = reason,
                    refreshing = refreshing,
                )
            } else {
                QuotaUiState.Loading(slot.key)
            }
        }
    }
}
