package com.kiyori.integration.ai.accounts

import android.os.SystemClock
import com.kiyori.capability.engines.ManagedCodexConnectionSnapshot
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.ManagedCodexConnectionRecord
import com.kiyori.runtime.engines.codex.CodexManagedAccountInfo
import com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot
import com.kiyori.runtime.engines.codex.CodexRuntimeModelMetadata
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ManagedCodexAttemptState {
    IDLE,
    REQUESTING_CODE,
    WAITING_DEVICE_CODE,
    VERIFYING,
    CHECKING,
    LOGGING_OUT,
    CANCELLED,
    ERROR,
}

data class ManagedCodexCatalogCache(
    val partitionId: String,
    val grantEpoch: Long,
    val models: List<CodexRuntimeModelMetadata>,
    val complete: Boolean,
    val fetchedAtMillis: Long,
    val errorCode: String? = null,
)

data class ManagedCodexOverview(
    val active: ManagedCodexConnectionRecord? = null,
    val attemptState: ManagedCodexAttemptState = ManagedCodexAttemptState.IDLE,
    val activeAttemptId: String? = null,
    val pendingUserCode: String? = null,
    val verificationUrl: String = "https://auth.openai.com/codex/device",
    val codeDeadlineElapsedMs: Long = 0L,
    val attemptErrorCode: String? = null,
    val rateLimits: CodexRateLimitSnapshot? = null,
    val rateLimitsErrorCode: String? = null,
    val catalog: ManagedCodexCatalogCache? = null,
    val lastCheckedAtMillis: Long? = null,
) {
    val isConnected: Boolean
        get() = active != null && active.active && !active.logoutPendingRemoteConfirm

    val isBusy: Boolean
        get() = attemptState == ManagedCodexAttemptState.REQUESTING_CODE ||
            attemptState == ManagedCodexAttemptState.WAITING_DEVICE_CODE ||
            attemptState == ManagedCodexAttemptState.VERIFYING ||
            attemptState == ManagedCodexAttemptState.CHECKING ||
            attemptState == ManagedCodexAttemptState.LOGGING_OUT
}

/**
 * Process-scoped owner for Codex Official Login (`codex_managed`), holding device-code attempts,
 * active partition metadata, model catalog cache, rate-limits cache, and clean logout/revocation.
 *
 * Narrow callback dependencies prevent circular initialization between `DefaultConnectionDirectory`
 * and `EngineAssembly`. Raw credentials stay strictly inside the companion app's isolated UID partition;
 * temporary device codes exist in memory only and are never persisted to disk or logs.
 */
class CodexManagedConnectionOwner(
    private val linkStore: LocalEngineLinkStore,
    private val runDeviceLogin: suspend (partitionId: String, onCode: suspend (String) -> Unit) -> CodexManagedAccountInfo,
    private val runDeviceLogout: suspend (partitionId: String) -> Boolean,
    private val fetchCatalog: suspend (partitionId: String) -> Pair<List<CodexRuntimeModelMetadata>, Boolean>,
    private val fetchRateLimits: suspend (partitionId: String) -> CodexRateLimitSnapshot?,
    private val isRuntimeBusy: () -> Boolean = { false },
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val elapsedClockMillis: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeJob: Job? = null
    private var currentAttemptId: String? = null

    private val _overview = MutableStateFlow(
        run {
            val activeRec = linkStore.readManagedCodexConnection()
            ManagedCodexOverview(
                active = activeRec,
                rateLimits = if (activeRec != null && activeRec.active && !activeRec.logoutPendingRemoteConfirm) {
                    linkStore.readCodexRateLimits()
                } else {
                    null
                },
            )
        },
    )
    val overview: StateFlow<ManagedCodexOverview> = _overview.asStateFlow()

    /**
     * Records a live `account/rateLimits/updated` snapshot observed during an active Codex turn
     * and persists it so 5-hour & weekly quota displays stay fresh across app restarts.
     */
    fun recordObservedRateLimits(snapshot: CodexRateLimitSnapshot) {
        runCatching { linkStore.saveCodexRateLimits(snapshot) }
        synchronized(lock) {
            _overview.value = _overview.value.copy(
                rateLimits = snapshot,
                rateLimitsErrorCode = null,
            )
        }
    }

    fun isPartitionAuthorized(partitionId: String, expectedEpoch: Long): Boolean {
        val rec = _overview.value.active ?: linkStore.readManagedCodexConnection() ?: return false
        return rec.active && !rec.logoutPendingRemoteConfirm &&
            rec.partitionId == partitionId &&
            rec.grantEpoch == expectedEpoch
    }

    fun toConnectionSnapshot(): ManagedCodexConnectionSnapshot? {
        val state = _overview.value
        val rec = state.active?.takeIf { it.active && !it.logoutPendingRemoteConfirm } ?: return null
        val catalogForActive = state.catalog?.takeIf {
            it.partitionId == rec.partitionId && it.grantEpoch == rec.grantEpoch
        }
        return ManagedCodexConnectionSnapshot(
            partitionId = rec.partitionId,
            grantEpoch = rec.grantEpoch,
            displayLabel = rec.displayLabel,
            workspaceName = rec.workspaceName,
            ready = true,
            catalogComplete = catalogForActive?.complete ?: true,
            modelIds = catalogForActive?.models?.map { it.id }?.toSet().orEmpty(),
            serviceTiersByModel = catalogForActive?.models?.associate { it.id to it.serviceTiers.toSet() }.orEmpty(),
            lastVerifiedAtMillis = rec.lastVerifiedAtMillis,
        )
    }

    /** Starts a process-owned device-code login attempt on a fresh candidate partition. */
    fun startDeviceCodeLogin(): Boolean {
        val attemptId: String
        val candidatePartition: String
        synchronized(lock) {
            if (activeJob?.isActive == true) return false
            if (isRuntimeBusy()) {
                _overview.value = _overview.value.copy(
                    attemptState = ManagedCodexAttemptState.ERROR,
                    attemptErrorCode = "CODEX_RUNTIME_BUSY",
                )
                return false
            }
            attemptId = "mlogin_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            candidatePartition = UUID.randomUUID().toString()
            currentAttemptId = attemptId
            _overview.value = _overview.value.copy(
                attemptState = ManagedCodexAttemptState.REQUESTING_CODE,
                activeAttemptId = attemptId,
                pendingUserCode = null,
                codeDeadlineElapsedMs = 0L,
                attemptErrorCode = null,
            )
            activeJob = scope.launch {
                try {
                    val info = runDeviceLogin(candidatePartition) { userCode ->
                        synchronized(lock) {
                            if (currentAttemptId == attemptId) {
                                _overview.value = _overview.value.copy(
                                    attemptState = ManagedCodexAttemptState.WAITING_DEVICE_CODE,
                                    pendingUserCode = userCode,
                                    codeDeadlineElapsedMs = elapsedClockMillis() + 15L * 60_000L,
                                )
                            }
                        }
                    }
                    val committed = synchronized(lock) {
                        if (currentAttemptId != attemptId) return@synchronized null
                        val prev = _overview.value.active
                        val nextEpoch = (prev?.grantEpoch ?: 0L) + 1L
                        val nextRecord = ManagedCodexConnectionRecord(
                            partitionId = candidatePartition,
                            grantEpoch = nextEpoch,
                            displayLabel = info.displayLabel,
                            workspaceName = info.workspaceName,
                            lastVerifiedAtMillis = clockMillis(),
                            active = true,
                            logoutPendingRemoteConfirm = false,
                        )
                        linkStore.saveManagedCodexConnection(nextRecord)
                        currentAttemptId = null
                        _overview.value = ManagedCodexOverview(
                            active = nextRecord,
                            attemptState = ManagedCodexAttemptState.IDLE,
                            lastCheckedAtMillis = nextRecord.lastVerifiedAtMillis,
                        )
                        nextRecord
                    }
                    if (committed != null) {
                        refreshCatalogAndRateLimits(committed.partitionId, committed.grantEpoch)
                    }
                } catch (_: CancellationException) {
                    synchronized(lock) {
                        if (currentAttemptId == attemptId) {
                            currentAttemptId = null
                            _overview.value = _overview.value.copy(
                                attemptState = ManagedCodexAttemptState.CANCELLED,
                                activeAttemptId = null,
                                pendingUserCode = null,
                                codeDeadlineElapsedMs = 0L,
                                attemptErrorCode = "USER_CANCELLED",
                            )
                        }
                    }
                } catch (err: Throwable) {
                    val code = err.message?.takeIf { it.matches(Regex("[A-Z0-9_]{3,64}")) } ?: "CODEX_LOGIN_FAILED"
                    synchronized(lock) {
                        if (currentAttemptId == attemptId) {
                            currentAttemptId = null
                            _overview.value = _overview.value.copy(
                                attemptState = ManagedCodexAttemptState.ERROR,
                                activeAttemptId = null,
                                pendingUserCode = null,
                                codeDeadlineElapsedMs = 0L,
                                attemptErrorCode = code,
                            )
                        }
                    }
                }
            }
            return true
        }
    }

    fun cancelActiveAttempt() {
        synchronized(lock) {
            currentAttemptId = null
            activeJob?.cancel()
            activeJob = null
            _overview.value = _overview.value.copy(
                attemptState = ManagedCodexAttemptState.CANCELLED,
                activeAttemptId = null,
                pendingUserCode = null,
                codeDeadlineElapsedMs = 0L,
                attemptErrorCode = "USER_CANCELLED",
            )
        }
    }

    /** Refreshes catalog & rate limits for the active managed partition without touching credentials on failure. */
    suspend fun checkConnection(): Boolean {
        val rec = _overview.value.active?.takeIf { it.active } ?: return false
        synchronized(lock) {
            if (_overview.value.attemptState == ManagedCodexAttemptState.REQUESTING_CODE ||
                _overview.value.attemptState == ManagedCodexAttemptState.WAITING_DEVICE_CODE
            ) return false
            _overview.value = _overview.value.copy(
                attemptState = ManagedCodexAttemptState.CHECKING,
                attemptErrorCode = null,
            )
        }
        val ok = refreshCatalogAndRateLimits(rec.partitionId, rec.grantEpoch)
        synchronized(lock) {
            if (_overview.value.attemptState == ManagedCodexAttemptState.CHECKING) {
                _overview.value = _overview.value.copy(
                    attemptState = ManagedCodexAttemptState.IDLE,
                    lastCheckedAtMillis = clockMillis(),
                )
            }
        }
        return ok
    }

    private suspend fun refreshCatalogAndRateLimits(partitionId: String, expectedEpoch: Long): Boolean {
        val catalogResult = runCatching { fetchCatalog(partitionId) }
        val limitsResult = runCatching { fetchRateLimits(partitionId) }
        val now = clockMillis()
        synchronized(lock) {
            val active = _overview.value.active
            if (active == null || active.partitionId != partitionId || active.grantEpoch != expectedEpoch) {
                return false
            }
            val nextCatalog = catalogResult.getOrNull()?.let { (models, complete) ->
                ManagedCodexCatalogCache(
                    partitionId = partitionId,
                    grantEpoch = expectedEpoch,
                    models = models,
                    complete = complete,
                    fetchedAtMillis = now,
                )
            } ?: _overview.value.catalog?.copy(errorCode = "CATALOG_REFRESH_FAILED")
            val nextLimits = limitsResult.getOrNull()?.also { fresh ->
                runCatching { linkStore.saveCodexRateLimits(fresh) }
            } ?: _overview.value.rateLimits
            val limitsErr = if (limitsResult.isFailure) "RATE_LIMITS_UNAVAILABLE" else null
            _overview.value = _overview.value.copy(
                catalog = nextCatalog,
                rateLimits = nextLimits,
                rateLimitsErrorCode = limitsErr,
                lastCheckedAtMillis = now,
            )
        }
        return catalogResult.isSuccess
    }

    /**
     * Disables local authorization immediately, invalidates bindings for this partition,
     * and requests remote `account/logout` on the original partition. Distinguishes local
     * deactivation from unconfirmed remote logout without deleting chat history or files.
     */
    suspend fun logout(): Boolean {
        val rec = synchronized(lock) {
            currentAttemptId = null
            activeJob?.cancel()
            activeJob = null
            val current = _overview.value.active ?: return false
            // Immediately disable local authorization and bump epoch so in-flight uses fail closed.
            val deactivated = current.copy(
                active = false,
                grantEpoch = current.grantEpoch + 1L,
                logoutPendingRemoteConfirm = true,
            )
            linkStore.saveManagedCodexConnection(deactivated)
            linkStore.invalidateLinksForManagedPartition(current.partitionId)
            _overview.value = ManagedCodexOverview(
                active = deactivated,
                attemptState = ManagedCodexAttemptState.LOGGING_OUT,
            )
            current
        }
        val remoteOk = runCatching { runDeviceLogout(rec.partitionId) }.getOrDefault(false)
        synchronized(lock) {
            if (remoteOk) {
                linkStore.clearManagedCodexConnection()
                _overview.value = ManagedCodexOverview(
                    active = null,
                    attemptState = ManagedCodexAttemptState.IDLE,
                )
            } else {
                // Local access is disabled; keep minimal record indicating remote logout needs confirmation.
                _overview.value = _overview.value.copy(
                    attemptState = ManagedCodexAttemptState.ERROR,
                    attemptErrorCode = "REMOTE_LOGOUT_UNCONFIRMED",
                )
            }
        }
        return remoteOk
    }
}
