package com.kiyori.integration.ai.accounts

import android.os.SystemClock
import com.kiyori.platform.engines.ManagedCodexDirectory
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val directory: ManagedCodexDirectory = ManagedCodexDirectory(emptyList(), null),
    val catalogs: Map<String, ManagedCodexCatalogCache> = emptyMap(),
    val rateLimitsByPartition: Map<String, Pair<Long, CodexRateLimitSnapshot>> = emptyMap(),
    val storageFailed: Boolean = false,
    val attemptState: ManagedCodexAttemptState = ManagedCodexAttemptState.IDLE,
    val activeAttemptId: String? = null,
    val pendingUserCode: String? = null,
    val verificationUrl: String = "https://auth.openai.com/codex/device",
    val codeDeadlineElapsedMs: Long = 0L,
    val attemptErrorCode: String? = null,
    val rateLimitsErrorCode: String? = null,

    val lastCheckedAtMillis: Long? = null,
) {
    val active get() = directory.find(directory.defaultId)
    val isConnected get() = active?.authorized == true
    val catalog get() = catalogFor(directory.defaultId)
    val rateLimits: CodexRateLimitSnapshot? get() = rateLimitsFor(directory.defaultId)

    fun catalogFor(id: String?): ManagedCodexCatalogCache? {
        val rec = directory.find(id)?.takeIf { it.authorized } ?: return null
        return catalogs[rec.partitionId]?.takeIf { it.grantEpoch == rec.grantEpoch }
    }

    fun rateLimitsFor(id: String?): CodexRateLimitSnapshot? {
        val rec = directory.find(id)?.takeIf { it.authorized } ?: return null
        val entry = rateLimitsByPartition[rec.partitionId] ?: return null
        return entry.second.takeIf { entry.first == rec.grantEpoch }
    }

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
    private val onPartitionRevoked: (suspend (partitionId: String, oldEpoch: Long) -> Unit)? = null,
    private val onPartitionActivated: (suspend (partitionId: String, newEpoch: Long) -> Unit)? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val elapsedClockMillis: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeJob: Job? = null
    private var currentAttemptId: String? = null

    private val refreshLock = Mutex()
    private val _overview = MutableStateFlow(
        runCatching { ManagedCodexOverview(directory = linkStore.readManagedDirectory()) }
            .getOrElse { ManagedCodexOverview(storageFailed = true) },
    )
    val overview: StateFlow<ManagedCodexOverview> = _overview.asStateFlow()

    /**
     * Updates the in-memory read-only rate-limit projection strictly for the exact authorized
     * `(partitionId, grantEpoch)` so another account's push can NEVER contaminate a sibling (S02).
     */
    fun recordObservedRateLimitsForPartition(
        partitionId: String,
        grantEpoch: Long,
        snapshot: CodexRateLimitSnapshot,
    ) {
        synchronized(lock) {
            if (!isPartitionAuthorized(partitionId, grantEpoch)) return
            val state = _overview.value
            _overview.value = state.copy(
                rateLimitsByPartition = state.rateLimitsByPartition + (partitionId to (grantEpoch to snapshot)),
                rateLimitsErrorCode = if (state.directory.defaultId == partitionId) null else state.rateLimitsErrorCode,
            )
        }
    }

    fun isPartitionAuthorized(partitionId: String, expectedEpoch: Long): Boolean {
        val rec = _overview.value.directory.find(partitionId) ?: return false
        return rec.authorized && rec.grantEpoch == expectedEpoch
    }

    fun toConnectionSnapshot(partitionId: String): ManagedCodexConnectionSnapshot? {
        val state = _overview.value
        val rec = state.directory.find(partitionId)?.takeIf { it.authorized } ?: return null
        val catalogForActive = state.catalogFor(partitionId) ?: return null
        return ManagedCodexConnectionSnapshot(
            partitionId = rec.partitionId,
            grantEpoch = rec.grantEpoch,
            displayLabel = rec.displayLabel,
            workspaceName = rec.workspaceName,
            ready = true,
            catalogComplete = catalogForActive.complete,
            modelIds = catalogForActive.models.map { it.model }.toSet(),
            serviceTiersByModel = catalogForActive.models.associate { it.model to it.serviceTiers.toSet() },
            lastVerifiedAtMillis = rec.lastVerifiedAtMillis,
        )
    }

    /** Starts a process-owned device-code login attempt on a fresh candidate partition. */
    fun startDeviceCodeLogin(): Boolean {
        val attemptId: String
        val candidatePartition: String
        synchronized(lock) {
            if (_overview.value.storageFailed || _overview.value.isBusy || activeJob?.isActive == true) return false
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
                var candidateAuthorized = false
                var saved = false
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
                    candidateAuthorized = true
                    val committed = synchronized(lock) {
                        if (currentAttemptId != attemptId) return@synchronized null
                        val previous = _overview.value
                        val nextEpoch = (previous.directory.records.maxOfOrNull { it.grantEpoch } ?: 0L) + 1L
                        val nextRecord = ManagedCodexConnectionRecord(
                            partitionId = candidatePartition,
                            grantEpoch = nextEpoch,
                            displayLabel = info.displayLabel,
                            workspaceName = info.workspaceName,
                            lastVerifiedAtMillis = clockMillis(),
                            active = true,
                            logoutPendingRemoteConfirm = false,
                        )
                        val updated = previous.directory.replace(nextRecord)
                        linkStore.saveManagedDirectory(updated)
                        saved = true
                        currentAttemptId = null
                        _overview.value = previous.copy(
                            directory = updated,
                            attemptState = ManagedCodexAttemptState.IDLE,
                            activeAttemptId = null,
                            pendingUserCode = null,
                            codeDeadlineElapsedMs = 0L,
                        )
                        nextRecord
                    }
                    if (committed != null) {
                        runCatching { onPartitionActivated?.invoke(committed.partitionId, committed.grantEpoch) }
                        checkConnection(committed.partitionId)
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
                } finally {
                    // A cancel or failed disk commit can race a successful device challenge.
                    // Only clean up the fresh, uncommitted partition, never the previous default.
                    if (candidateAuthorized && !saved) withContext(NonCancellable) {
                        runCatching { runDeviceLogout(candidatePartition) }
                    }
                }
            }
            return true
        }
    }

    fun cancelActiveAttempt() {
        synchronized(lock) {
            if (currentAttemptId == null) return
            currentAttemptId = null
            activeJob?.cancel()
            _overview.value = _overview.value.copy(
                attemptState = ManagedCodexAttemptState.CANCELLED,
                activeAttemptId = null,
                pendingUserCode = null,
                codeDeadlineElapsedMs = 0L,
                attemptErrorCode = "USER_CANCELLED",
            )
        }
    }

    private fun edit(transform: (ManagedCodexDirectory) -> ManagedCodexDirectory) = synchronized(lock) {
        val state = _overview.value
        check(!state.storageFailed && !state.isBusy)
        val updated = transform(state.directory)
        linkStore.saveManagedDirectory(updated)
        _overview.value = state.copy(
            directory = updated,
            rateLimitsErrorCode = null,
            attemptErrorCode = null,
        )
    }

    fun setDefault(id: String) = edit { it.copy(defaultId = id) }

    fun rename(id: String, note: String) = edit {
        it.replace(requireNotNull(it.find(id)).copy(note = note.trim().take(40)))
    }

    suspend fun checkConnection(partitionId: String? = _overview.value.directory.defaultId): Boolean =
        refreshLock.withLock {
            val rec = synchronized(lock) {
                val state = _overview.value
                if (state.isBusy || isRuntimeBusy()) return@withLock false
                val target = state.directory.find(partitionId)?.takeIf { it.authorized } ?: return@withLock false
                _overview.value = state.copy(
                    attemptState = ManagedCodexAttemptState.CHECKING,
                    attemptErrorCode = null,
                )
                target
            }
            try {
                val result = runCatching { fetchCatalog(rec.partitionId) }
                    .onFailure { if (it is CancellationException) throw it }
                val limits = runCatching { fetchRateLimits(rec.partitionId) }
                    .onFailure { if (it is CancellationException) throw it }
                synchronized(lock) {
                    if (!isPartitionAuthorized(rec.partitionId, rec.grantEpoch)) return@withLock false
                    val state = _overview.value
                    val now = clockMillis()
                    val catalog = result.getOrNull()?.let { (models, complete) ->
                        ManagedCodexCatalogCache(rec.partitionId, rec.grantEpoch, models, complete, now)
                    }
                    val isDefault = rec.partitionId == state.directory.defaultId
                    val fetchedLimits = limits.getOrNull()
                    val updatedLimits = if (fetchedLimits != null) {
                        state.rateLimitsByPartition + (rec.partitionId to (rec.grantEpoch to fetchedLimits))
                    } else {
                        state.rateLimitsByPartition
                    }
                    _overview.value = state.copy(
                        catalogs = if (catalog == null) state.catalogs - rec.partitionId
                            else state.catalogs + (rec.partitionId to catalog),
                        rateLimitsByPartition = updatedLimits,
                        rateLimitsErrorCode = if (isDefault && limits.isFailure) "RATE_LIMITS_UNAVAILABLE" else null,
                        lastCheckedAtMillis = now,
                        attemptErrorCode = if (catalog == null) "CATALOG_REFRESH_FAILED" else null,
                    )
                    catalog != null
                }
            } finally {
                synchronized(lock) {
                    _overview.value = _overview.value.copy(attemptState = ManagedCodexAttemptState.IDLE)
                }
            }
        }

    /** Persist denial before remote I/O. An interrupted logout remains retryable and cannot
     * be removed until the companion acknowledges credential destruction. */
    suspend fun disconnect(id: String, remove: Boolean): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val rec = synchronized(lock) {
            val state = _overview.value
            check(!state.isBusy && !isRuntimeBusy() && !state.storageFailed)
            val current = requireNotNull(state.directory.find(id))
            if (!current.active && !current.logoutPendingRemoteConfirm) {
                if (remove) edit { it.remove(id) }
                return@withContext true
            }
            val disabled = if (!current.active) current else current.copy(
                active = false, grantEpoch = current.grantEpoch + 1, logoutPendingRemoteConfirm = true,
            )
            val updated = state.directory.replace(disabled)
            linkStore.saveManagedDirectory(updated)
            _overview.value = state.copy(
                directory = updated,
                catalogs = state.catalogs - id,
                rateLimitsByPartition = state.rateLimitsByPartition - id,
                attemptState = ManagedCodexAttemptState.LOGGING_OUT,
                attemptErrorCode = null,
            )
            current
        }
        val confirmed = runCatching {
            linkStore.invalidateLinksForManagedPartition(id)
            onPartitionRevoked?.invoke(id, rec.grantEpoch)
            check(runDeviceLogout(id))
            synchronized(lock) {
                val directory = _overview.value.directory
                val signedOut = directory.replace(requireNotNull(directory.find(id)).copy(logoutPendingRemoteConfirm = false))
                val updated = if (remove) signedOut.remove(id) else signedOut
                linkStore.saveManagedDirectory(updated)
                _overview.value = _overview.value.copy(directory = updated)
            }
        }.isSuccess
        synchronized(lock) {
            _overview.value = _overview.value.copy(
                attemptState = if (confirmed) ManagedCodexAttemptState.IDLE else ManagedCodexAttemptState.ERROR,
                attemptErrorCode = if (confirmed) null else "REMOTE_LOGOUT_UNCONFIRMED",
            )
        }
        confirmed
    }
}
