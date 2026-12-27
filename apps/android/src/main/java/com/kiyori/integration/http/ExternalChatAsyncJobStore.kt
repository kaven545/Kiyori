package com.kiyori.integration.http

import android.content.Context
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.data.backup.DataMaintenanceCoordinator
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AsyncJobPersistenceException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

class AsyncJobStoreCorruptedException(
    val storeFile: File,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

open class AsyncJobCapacityExceededException(
    val maxActiveJobs: Int,
    message: String = "Active async job capacity exceeded (max=$maxActiveJobs)"
) : IllegalStateException(message)

class AsyncJobOutboxCapacityExceededException(
    val maxPendingOutboxJobs: Int,
    val maxPendingOutboxBytes: Long,
    message: String = "Async job outbox capacity exceeded (maxJobs=$maxPendingOutboxJobs, maxBytes=$maxPendingOutboxBytes)"
) : AsyncJobCapacityExceededException(maxActiveJobs = maxPendingOutboxJobs, message = message)

@Serializable
data class ExternalChatAsyncJobRecord(
    val requestId: String,
    val status: String,
    val callbackUrl: String,
    val deliveryId: String = requestId,
    val callbackStatus: String = CALLBACK_PENDING,
    val callbackAttempts: Int = 0,
    val callbackMaxAttempts: Int = DEFAULT_MAX_CALLBACK_ATTEMPTS,
    val callbackNextAttemptAtMs: Long? = null,
    val lastCallbackError: String? = null,
    val result: ExternalChatResult? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val isExecutionActive: Boolean
        get() = status == STATUS_ACCEPTED || status == STATUS_RUNNING

    val isResultPendingCommit: Boolean
        get() = status == STATUS_RESULT_PENDING_COMMIT

    val isCallbackPendingOrRetryable: Boolean
        get() = result != null && (
            callbackStatus == CALLBACK_PENDING ||
                callbackStatus == CALLBACK_RETRY_WAIT
            )

    /**
     * Records that are still executing, awaiting durable result commit, or still waiting in the
     * active callback outbox MUST NOT be evicted by terminal history retention limits.
     */
    val isProtectedFromEviction: Boolean
        get() = isExecutionActive || isResultPendingCommit || isCallbackPendingOrRetryable

    companion object {
        const val STATUS_ACCEPTED = "accepted"
        const val STATUS_RUNNING = "running"
        const val STATUS_RESULT_PENDING_COMMIT = "result_pending_commit"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
        const val STATUS_INTERRUPTED = "interrupted"

        const val CALLBACK_PENDING = "pending"
        const val CALLBACK_RETRY_WAIT = "retry_wait"
        const val CALLBACK_DELIVERED = "delivered"
        const val CALLBACK_FAILED = "failed"
        const val CALLBACK_PERMANENT_FAILED = "permanent_failed"

        const val DEFAULT_MAX_CALLBACK_ATTEMPTS = 6
    }
}

sealed class AsyncJobAcceptResult {
    data class NewlyAccepted(val record: ExternalChatAsyncJobRecord) : AsyncJobAcceptResult()
    data class Duplicate(val existing: ExternalChatAsyncJobRecord) : AsyncJobAcceptResult()
}

/**
 * Durable idempotency & callback outbox store for async external-chat jobs (HTTP 202).
 *
 * Guarantees (R2-06..R2-09, R3-05, R3-06):
 * - Single process-wide owner via [getSharedInstance] so HTTP listener restarts never create
 *   competing store owners or falsely mark live coroutines as `interrupted`.
 * - Write-ahead durability: state transitions are persisted (`fd.sync()` + unique tmp + atomic move)
 *   BEFORE mutating committed disk state. Any persistence failure throws [AsyncJobPersistenceException].
 * - Pending-commit durability owner (R3-05): if persisting a completed execution result or callback
 *   outcome fails (e.g. transient disk/path/maintenance failure), the sole store retains the exact
 *   uncommitted record in memory, exposes [ExternalChatAsyncJobRecord.STATUS_RESULT_PENDING_COMMIT]
 *   (never leaving the job stuck as `running` with `result=null`), blocks new acceptance until
 *   storage recovers, and flushes the exact original result + outbox on [flushPendingCommits]
 *   without ever re-executing the turn.
 * - Bounded outbox admission budget (R3-06): [tryAccept] enforces both active concurrency
 *   ([maxActiveJobs]) and total pending outbox entries/bytes ([maxPendingOutboxJobs],
 *   [maxPendingOutboxBytes]) BEFORE admitting new work, without evicting accepted deliveries.
 */
internal class ExternalChatAsyncJobStore internal constructor(
    private val storeFile: File,
    private val nowProvider: () -> Long = System::currentTimeMillis,
    private val maxActiveJobs: Int = DEFAULT_MAX_ACTIVE_JOBS,
    private val maxTerminalHistoryJobs: Int = DEFAULT_MAX_TERMINAL_HISTORY_JOBS,
    private val maxPendingOutboxJobs: Int = minOf(DEFAULT_MAX_PENDING_OUTBOX_JOBS, maxActiveJobs + maxTerminalHistoryJobs),
    private val maxPendingOutboxBytes: Long = DEFAULT_MAX_PENDING_OUTBOX_BYTES
) {
    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, STORE_FILE_NAME)
    )

    private val lock = Any()
    private val jobs = LinkedHashMap<String, ExternalChatAsyncJobRecord>()
    /** Completed execution results or callback state updates awaiting disk recovery (R3-05). */
    private val pendingDurableCommits = LinkedHashMap<String, ExternalChatAsyncJobRecord>()
    private val deliveryLock = Any()
    private val inFlightDeliveries = mutableMapOf<String, DeliveryLease>()
    private val revision = MutableStateFlow(0L)
    val outboxRevision = revision.asStateFlow()

    // 只传递复查意图。回调内容和重试资格始终由耐久记录决定。
    fun signalOutbox() = revision.update { it + 1 }

    fun deliveryDelayMillis(record: ExternalChatAsyncJobRecord): Long =
        record.callbackNextAttemptAtMs?.let { it - nowProvider() } ?: 0L

    private var loaded = false
    private var corruptedError: AsyncJobStoreCorruptedException? = null

    fun hasPendingCommits(): Boolean = synchronized(lock) {
        pendingDurableCommits.isNotEmpty()
    }

    fun pendingCommitRequestIds(): Set<String> = synchronized(lock) {
        pendingDurableCommits.keys.toSet()
    }

    /**
     * Attempts to durably flush all uncommitted completed results and callback state updates
     * retained during transient persistence faults (R3-05).
     *
     * Returns the list of requestIds whose completed results/callback states are now durably
     * persisted on disk and ready for outbox delivery. Throws [AsyncJobPersistenceException] if
     * storage is still unavailable.
     */
    fun flushPendingCommits(): List<String> =
        DataMaintenanceCoordinator.withWriteAccess("async_job_flush_pending") {
            synchronized(lock) {
                ensureLoadedLocked()
                flushPendingCommitsLocked()
            }
        }

    fun tryAccept(requestId: String, callbackUrl: String): AsyncJobAcceptResult =
        DataMaintenanceCoordinator.withWriteAccess("async_job_try_accept") {
            synchronized(lock) {
                ensureLoadedLocked()
                // If earlier completed results are awaiting durable commit, flush them first;
                // if storage is still unhealthy, reject new acceptance with explicit 503 fault.
                if (pendingDurableCommits.isNotEmpty()) {
                    flushPendingCommitsLocked()
                }
                val existing = jobs[requestId]
                if (existing != null) {
                    return@synchronized AsyncJobAcceptResult.Duplicate(existing)
                }

                val activeCount = jobs.values.count { it.isExecutionActive }
                if (activeCount >= maxActiveJobs) {
                    throw AsyncJobCapacityExceededException(maxActiveJobs)
                }

                // R3-06: Enforce total outbox entry & byte budgets BEFORE accepting new work.
                // Every active job will enter the outbox upon completion, so count active + pending.
                val pendingOutboxRecords = jobs.values.filter { it.isCallbackPendingOrRetryable }
                val reservedOutboxEntries = activeCount + pendingOutboxRecords.size
                if (reservedOutboxEntries >= maxPendingOutboxJobs) {
                    throw AsyncJobOutboxCapacityExceededException(
                        maxPendingOutboxJobs = maxPendingOutboxJobs,
                        maxPendingOutboxBytes = maxPendingOutboxBytes,
                        message = "Async job outbox entry budget reached ($reservedOutboxEntries/$maxPendingOutboxJobs)"
                    )
                }
                val currentOutboxBytes = estimateOutboxBytes(pendingOutboxRecords)
                if (currentOutboxBytes >= maxPendingOutboxBytes) {
                    throw AsyncJobOutboxCapacityExceededException(
                        maxPendingOutboxJobs = maxPendingOutboxJobs,
                        maxPendingOutboxBytes = maxPendingOutboxBytes,
                        message = "Async job outbox byte budget reached ($currentOutboxBytes/$maxPendingOutboxBytes bytes)"
                    )
                }

                val now = nowProvider()
                val record = ExternalChatAsyncJobRecord(
                    requestId = requestId,
                    status = ExternalChatAsyncJobRecord.STATUS_ACCEPTED,
                    callbackUrl = callbackUrl,
                    deliveryId = UUID.randomUUID().toString(),
                    callbackStatus = ExternalChatAsyncJobRecord.CALLBACK_PENDING,
                    callbackNextAttemptAtMs = now,
                    createdAtMs = now,
                    updatedAtMs = now
                )
                val candidate = LinkedHashMap(jobs)
                pruneTerminalHistoryLocked(candidate)
                candidate[requestId] = record

                // Persist BEFORE committing to in-memory state so callers never get a fake 202.
                persistCandidateLocked(candidate)
                replaceInMemoryLocked(candidate)
                AsyncJobAcceptResult.NewlyAccepted(record)
            }
        }

    fun markRunning(requestId: String): ExternalChatAsyncJobRecord? =
        DataMaintenanceCoordinator.withWriteAccess("async_job_mark_running") {
            synchronized(lock) {
                ensureLoadedLocked()
                val current = jobs[requestId] ?: return@synchronized null
                if (!current.isExecutionActive) return@synchronized current
                val updated = current.copy(
                    status = ExternalChatAsyncJobRecord.STATUS_RUNNING,
                    updatedAtMs = nowProvider()
                )
                commitUpdateLocked(requestId, updated)
            }
        }

    fun recordResult(requestId: String, result: ExternalChatResult): ExternalChatAsyncJobRecord? =
        synchronized(lock) {
            ensureLoadedLocked()
            val current = pendingDurableCommits[requestId] ?: jobs[requestId] ?: return@synchronized null
            val now = nowProvider()
            val targetRecord = current.copy(
                status = if (result.success) {
                    ExternalChatAsyncJobRecord.STATUS_COMPLETED
                } else {
                    ExternalChatAsyncJobRecord.STATUS_FAILED
                },
                result = result,
                callbackStatus = ExternalChatAsyncJobRecord.CALLBACK_PENDING,
                callbackNextAttemptAtMs = now,
                updatedAtMs = now
            )
            try {
                DataMaintenanceCoordinator.withWriteAccess("async_job_record_result") {
                    val candidate = buildCandidateWithPendingLocked(requestId, targetRecord)
                    persistCandidateLocked(candidate)
                    pendingDurableCommits.clear()
                    replaceInMemoryLocked(candidate)
                    targetRecord
                }
            } catch (err: Exception) {
                // R3-05: Retain the exact completed result inside the sole store owner so it is
                // NEVER lost or left stuck as `running`, and rethrow so persistence fault is explicit.
                pendingDurableCommits[requestId] = targetRecord
                signalOutbox()
                if (err is AsyncJobPersistenceException) {
                    throw err
                }
                throw AsyncJobPersistenceException(
                    "Completed result for $requestId retained pending durable commit: ${err.message}",
                    err
                )
            }
        }

    fun recordCallbackOutcome(
        requestId: String,
        delivered: Boolean,
        attempts: Int,
        error: String? = null,
        retryable: Boolean = false,
        nextAttemptAtMs: Long? = null
    ): ExternalChatAsyncJobRecord? =
        synchronized(lock) {
            ensureLoadedLocked()
            val current = pendingDurableCommits[requestId] ?: jobs[requestId] ?: return@synchronized null
            val now = nowProvider()
            val nextStatus = when {
                delivered -> ExternalChatAsyncJobRecord.CALLBACK_DELIVERED
                retryable && attempts < current.callbackMaxAttempts ->
                    ExternalChatAsyncJobRecord.CALLBACK_RETRY_WAIT
                retryable -> ExternalChatAsyncJobRecord.CALLBACK_FAILED
                else -> ExternalChatAsyncJobRecord.CALLBACK_PERMANENT_FAILED
            }
            val updated = current.copy(
                callbackStatus = nextStatus,
                callbackAttempts = maxOf(current.callbackAttempts, attempts),
                callbackNextAttemptAtMs = when (nextStatus) {
                    ExternalChatAsyncJobRecord.CALLBACK_RETRY_WAIT ->
                        nextAttemptAtMs ?: (now + computeBackoffDelayMs(attempts))
                    else -> null
                },
                lastCallbackError = if (delivered) null else error,
                updatedAtMs = now
            )
            try {
                DataMaintenanceCoordinator.withWriteAccess("async_job_record_callback") {
                    val candidate = buildCandidateWithPendingLocked(requestId, updated)
                    persistCandidateLocked(candidate)
                    pendingDurableCommits.clear()
                    replaceInMemoryLocked(candidate)
                    updated
                }
            } catch (err: Exception) {
                pendingDurableCommits[requestId] = updated
                signalOutbox()
                if (err is AsyncJobPersistenceException) {
                    throw err
                }
                throw AsyncJobPersistenceException(
                    "Callback state for $requestId retained pending durable commit: ${err.message}",
                    err
                )
            }
        }

    /**
     * Explicitly re-enqueues a FAILED callback record for another outbox cycle (e.g. when a caller
     * replays the same `requestId`), preserving cumulative attempt count rather than resetting it.
     */
    fun scheduleManualRedelivery(requestId: String): ExternalChatAsyncJobRecord? =
        DataMaintenanceCoordinator.withWriteAccess("async_job_manual_redelivery") {
            synchronized(lock) {
                ensureLoadedLocked()
                if (pendingDurableCommits.isNotEmpty()) {
                    flushPendingCommitsLocked()
                }
                val current = jobs[requestId] ?: return@synchronized null
                if (current.result == null ||
                    current.callbackStatus == ExternalChatAsyncJobRecord.CALLBACK_DELIVERED ||
                    current.callbackStatus == ExternalChatAsyncJobRecord.CALLBACK_PERMANENT_FAILED
                ) {
                    return@synchronized current
                }
                val now = nowProvider()
                val updated = current.copy(
                    callbackStatus = ExternalChatAsyncJobRecord.CALLBACK_RETRY_WAIT,
                    callbackMaxAttempts = maxOf(current.callbackMaxAttempts, current.callbackAttempts + 3),
                    callbackNextAttemptAtMs = now,
                    updatedAtMs = now
                )
                commitUpdateLocked(requestId, updated)
            }
        }

    fun getJob(requestId: String): ExternalChatAsyncJobRecord? = synchronized(lock) {
        ensureLoadedLocked()
        if (pendingDurableCommits.isNotEmpty()) {
            // Best-effort durable flush on read when storage has recovered.
            runCatching {
                DataMaintenanceCoordinator.withWriteAccess("async_job_read_flush") {
                    flushPendingCommitsLocked()
                }
            }
        }
        val pending = pendingDurableCommits[requestId]
        if (pending != null) {
            return@synchronized pending.copy(status = ExternalChatAsyncJobRecord.STATUS_RESULT_PENDING_COMMIT)
        }
        jobs[requestId]
    }

    /**
     * Returns all jobs whose result is ready and whose callback is still pending or waiting for retry
     * in the persistent outbox (including across restarts). Automatically flushes recovered pending
     * commits first so completed results become deliverable immediately after storage recovers.
     */
    fun pendingRedeliveryJobs(includeFutureScheduled: Boolean = true): List<ExternalChatAsyncJobRecord> =
        synchronized(lock) {
            ensureLoadedLocked()
            if (pendingDurableCommits.isNotEmpty()) {
                runCatching {
                    DataMaintenanceCoordinator.withWriteAccess("async_job_outbox_flush") {
                        flushPendingCommitsLocked()
                    }
                }
            }
            val now = nowProvider()
            jobs.values.filter { record ->
                record.requestId !in pendingDurableCommits && record.isCallbackPendingOrRetryable && (
                    includeFutureScheduled ||
                        (record.callbackNextAttemptAtMs ?: 0L) <= now
                    )
            }
        }

    class DeliveryLease(val requestId: String, val deliveryId: String?, val attempts: Int) {
        var rescan = false
    }

    fun claimDelivery(record: ExternalChatAsyncJobRecord): DeliveryLease? =
        synchronized(deliveryLock) {
            val current = inFlightDeliveries[record.requestId]
            if (current != null) {
                current.rescan = true
                return@synchronized null
            }
            DeliveryLease(record.requestId, record.deliveryId, record.callbackAttempts).also {
                inFlightDeliveries[record.requestId] = it
            }
        }

    fun currentDelivery(lease: DeliveryLease): ExternalChatAsyncJobRecord? = synchronized(lock) {
        if (lease.requestId in pendingDurableCommits) return@synchronized null
        jobs[lease.requestId]?.takeIf {
            it.deliveryId == lease.deliveryId && it.callbackAttempts == lease.attempts &&
                it.isCallbackPendingOrRetryable &&
                synchronized(deliveryLock) { inFlightDeliveries[lease.requestId] === lease }
        }
    }

    fun releaseDelivery(lease: DeliveryLease) {
        // 完成监听可能在取消发起线程上执行，不等文件锁、不做磁盘操作。
        val rescan = synchronized(deliveryLock) {
            inFlightDeliveries.remove(lease.requestId, lease) && lease.rescan
        }
        if (rescan) signalOutbox()
    }

    // 原有按请求号领取的调用方只能释放自己这一类租约。
    fun tryAcquireDeliveryLease(requestId: String): Boolean = synchronized(deliveryLock) {
        if (requestId in inFlightDeliveries) return@synchronized false
        inFlightDeliveries[requestId] = DeliveryLease(requestId, null, 0)
        true
    }

    fun releaseDeliveryLease(requestId: String) {
        val legacy = synchronized(deliveryLock) { inFlightDeliveries[requestId] }
        if (legacy != null && legacy.deliveryId == null) releaseDelivery(legacy)
    }

    /**
     * Explicit operator recovery for a corrupted store file: moves the broken file aside for
     * forensic inspection before resetting the store to an empty durable state.
     */
    fun quarantineCorruptedStoreAndReset(): File? = synchronized(lock) {
        val quarantineFile = if (storeFile.isFile) {
            val target = File(storeFile.parentFile, "${storeFile.name}.corrupt.${nowProvider()}")
            try {
                Files.move(storeFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                storeFile.copyTo(target, overwrite = true)
                storeFile.delete()
            }
            target
        } else {
            null
        }
        jobs.clear()
        pendingDurableCommits.clear()
        corruptedError = null
        loaded = true
        persistCandidateLocked(jobs)
        signalOutbox()
        quarantineFile
    }

    private fun buildCandidateWithPendingLocked(
        requestId: String,
        updated: ExternalChatAsyncJobRecord
    ): LinkedHashMap<String, ExternalChatAsyncJobRecord> {
        val candidate = LinkedHashMap(jobs)
        for ((pendingId, pendingRecord) in pendingDurableCommits) {
            candidate[pendingId] = pendingRecord
        }
        candidate[requestId] = updated
        pruneTerminalHistoryLocked(candidate)
        return candidate
    }

    private fun flushPendingCommitsLocked(): List<String> {
        if (pendingDurableCommits.isEmpty()) return emptyList()
        val flushedIds = pendingDurableCommits.keys.toList()
        val candidate = LinkedHashMap(jobs)
        for ((pendingId, pendingRecord) in pendingDurableCommits) {
            candidate[pendingId] = pendingRecord
        }
        pruneTerminalHistoryLocked(candidate)
        persistCandidateLocked(candidate)
        pendingDurableCommits.clear()
        replaceInMemoryLocked(candidate)
        return flushedIds
    }

    private fun estimateOutboxBytes(records: Collection<ExternalChatAsyncJobRecord>): Long {
        if (records.isEmpty()) return 0L
        return json.encodeToString(records.toList()).toByteArray(Charsets.UTF_8).size.toLong()
    }

    private fun commitUpdateLocked(
        requestId: String,
        updated: ExternalChatAsyncJobRecord
    ): ExternalChatAsyncJobRecord {
        val candidate = buildCandidateWithPendingLocked(requestId, updated)
        persistCandidateLocked(candidate)
        pendingDurableCommits.clear()
        replaceInMemoryLocked(candidate)
        return updated
    }

    private fun replaceInMemoryLocked(candidate: LinkedHashMap<String, ExternalChatAsyncJobRecord>) {
        // 查询、其他任务的提交和显式补写都能一起提交早先的结果。
        val wake = candidate.values.any { it.isCallbackPendingOrRetryable && jobs[it.requestId] != it }
        jobs.clear()
        jobs.putAll(candidate)
        if (wake) signalOutbox()
    }

    private fun ensureLoadedLocked() {
        corruptedError?.let { throw it }
        if (loaded) return
        if (!storeFile.isFile) {
            loaded = true
            return
        }
        val raw = try {
            storeFile.readText(Charsets.UTF_8)
        } catch (failure: IOException) {
            throw AsyncJobPersistenceException("Unable to read async job store", failure)
        }
        val persisted = try {
            json.decodeFromString<List<ExternalChatAsyncJobRecord>>(raw)
        } catch (e: Exception) {
            val err = AsyncJobStoreCorruptedException(
                storeFile = storeFile,
                message = "Async job store is corrupted and cannot accept requests until recovered: ${storeFile.name}",
                cause = e
            )
            corruptedError = err
            KiyoriLogger.e(TAG, err.message ?: "Corrupted async job store", e)
            throw err
        }

        val candidate = LinkedHashMap<String, ExternalChatAsyncJobRecord>()
        var mutated = false
        val now = nowProvider()
        for (item in persisted) {
            val recovered = if (
                item.status == ExternalChatAsyncJobRecord.STATUS_ACCEPTED ||
                item.status == ExternalChatAsyncJobRecord.STATUS_RUNNING
            ) {
                mutated = true
                // Generate an explicit interrupted outcome result so callers both see `interrupted`
                // on status queries AND receive outbox callback notification of unknown outcome.
                val interruptedResult = item.result ?: ExternalChatResult(
                    requestId = item.requestId,
                    success = false,
                    error = "Async job execution was interrupted by process restart; outcome unknown"
                )
                item.copy(
                    status = ExternalChatAsyncJobRecord.STATUS_INTERRUPTED,
                    result = interruptedResult,
                    callbackStatus = if (item.callbackStatus == ExternalChatAsyncJobRecord.CALLBACK_DELIVERED) {
                        ExternalChatAsyncJobRecord.CALLBACK_DELIVERED
                    } else {
                        ExternalChatAsyncJobRecord.CALLBACK_PENDING
                    },
                    callbackNextAttemptAtMs = now,
                    updatedAtMs = now
                )
            } else {
                item
            }
            candidate[recovered.requestId] = recovered
        }
        pruneTerminalHistoryLocked(candidate)
        if (mutated) {
            DataMaintenanceCoordinator.withWriteAccess("async_job_recover_interrupted") {
                persistCandidateLocked(candidate)
            }
        }
        replaceInMemoryLocked(candidate)
        loaded = true
    }

    /**
     * Prunes ONLY non-protected terminal history records (completed/failed/interrupted whose
     * callbacks are already finalized). Never evicts active executing jobs or pending outbox items.
     */
    private fun pruneTerminalHistoryLocked(target: LinkedHashMap<String, ExternalChatAsyncJobRecord>) {
        val cutoff = nowProvider() - JOB_RETENTION_MS
        val iterator = target.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!entry.value.isProtectedFromEviction && entry.value.updatedAtMs < cutoff) {
                iterator.remove()
            }
        }

        val terminalRecords = target.values
            .filter { !it.isProtectedFromEviction }
            .sortedBy { it.updatedAtMs }
        val excess = terminalRecords.size - maxTerminalHistoryJobs
        if (excess > 0) {
            for (record in terminalRecords.take(excess)) {
                target.remove(record.requestId)
            }
        }
    }

    private fun persistCandidateLocked(candidate: Map<String, ExternalChatAsyncJobRecord>) {
        val serialized = json.encodeToString(candidate.values.toList()).toByteArray(Charsets.UTF_8)
        val parentDir = storeFile.parentFile
            ?: throw AsyncJobPersistenceException("Async job store parent directory is null: ${storeFile.absolutePath}")
        if (parentDir.exists() && !parentDir.isDirectory) {
            throw AsyncJobPersistenceException("Async job store parent path is not a directory: ${parentDir.absolutePath}")
        }
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw AsyncJobPersistenceException("Unable to create async job store directory: ${parentDir.absolutePath}")
        }
        val tmpFile = File(parentDir, "${storeFile.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(serialized)
                fos.flush()
                fos.fd.sync()
            }
            try {
                Files.move(
                    tmpFile.toPath(),
                    storeFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmpFile.toPath(),
                    storeFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            KiyoriLogger.e(TAG, "Failed to persist async external chat job store", e)
            throw AsyncJobPersistenceException("Failed to persist async job store: ${e.message}", e)
        }
    }

    companion object {
        private const val TAG = "ExternalChatAsyncJobs"
        private const val STORE_FILE_NAME = "external_chat_async_jobs.v1.json"
        const val DEFAULT_MAX_ACTIVE_JOBS = 32
        const val DEFAULT_MAX_TERMINAL_HISTORY_JOBS = 128
        const val DEFAULT_MAX_PENDING_OUTBOX_JOBS = 64
        const val DEFAULT_MAX_PENDING_OUTBOX_BYTES = 16L * 1024L * 1024L
        private const val JOB_RETENTION_MS = 24L * 60L * 60L * 1000L

        private val sharedInstances = ConcurrentHashMap<String, ExternalChatAsyncJobStore>()
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /**
         * Returns the sole process-wide store owner for [context] (keyed by canonical file path)
         * so listener restarts in [ExternalChatHttpServer] never create competing store owners.
         */
        fun getSharedInstance(context: Context): ExternalChatAsyncJobStore {
            val file = File(context.applicationContext.filesDir, STORE_FILE_NAME)
            return getSharedInstance(file)
        }

        internal fun getSharedInstance(storeFile: File): ExternalChatAsyncJobStore {
            val key = runCatching { storeFile.canonicalPath }.getOrElse { storeFile.absolutePath }
            return sharedInstances.computeIfAbsent(key) {
                ExternalChatAsyncJobStore(storeFile)
            }
        }

        internal fun clearSharedInstanceForTesting(storeFile: File) {
            val key = runCatching { storeFile.canonicalPath }.getOrElse { storeFile.absolutePath }
            sharedInstances.remove(key)
        }

        fun computeBackoffDelayMs(attemptNumber: Int): Long {
            val clamped = attemptNumber.coerceIn(1, 10)
            // 1s, 2s, 4s, 8s, 16s, 30s (capped at 60s)
            val base = 1_000L shl (clamped - 1).coerceAtMost(5)
            return base.coerceAtMost(60_000L)
        }
    }
}
