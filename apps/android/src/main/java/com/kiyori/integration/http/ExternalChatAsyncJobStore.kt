package com.kiyori.integration.http

import android.content.Context
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.platform.util.AppLogger
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ExternalChatAsyncJobRecord(
    val requestId: String,
    val status: String,
    val callbackUrl: String,
    val callbackStatus: String = CALLBACK_PENDING,
    val callbackAttempts: Int = 0,
    val lastCallbackError: String? = null,
    val result: ExternalChatResult? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_ACCEPTED = "accepted"
        const val STATUS_RUNNING = "running"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
        const val STATUS_INTERRUPTED = "interrupted"

        const val CALLBACK_PENDING = "pending"
        const val CALLBACK_DELIVERED = "delivered"
        const val CALLBACK_FAILED = "failed"
    }
}

sealed class AsyncJobAcceptResult {
    data class NewlyAccepted(val record: ExternalChatAsyncJobRecord) : AsyncJobAcceptResult()
    data class Duplicate(val existing: ExternalChatAsyncJobRecord) : AsyncJobAcceptResult()
}

/**
 * Durable idempotency & callback outbox store for async external-chat jobs (HTTP 202).
 *
 * Guarantees:
 * - Same `requestId` is never executed twice.
 * - Execution result is persisted before callback delivery so retries only re-deliver the
 *   stored result and never re-run the AI turn.
 * - Jobs still marked accepted/running across process restart transition to `interrupted`
 *   so callers can observe unknown execution outcome without silent re-execution.
 */
internal class ExternalChatAsyncJobStore internal constructor(
    private val storeFile: File,
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, STORE_FILE_NAME)
    )

    private val lock = Any()
    private val jobs = LinkedHashMap<String, ExternalChatAsyncJobRecord>()
    private var loaded = false

    fun tryAccept(requestId: String, callbackUrl: String): AsyncJobAcceptResult = synchronized(lock) {
        ensureLoadedLocked()
        pruneLocked()
        val existing = jobs[requestId]
        if (existing != null) {
            return@synchronized AsyncJobAcceptResult.Duplicate(existing)
        }
        val now = nowProvider()
        val record = ExternalChatAsyncJobRecord(
            requestId = requestId,
            status = ExternalChatAsyncJobRecord.STATUS_ACCEPTED,
            callbackUrl = callbackUrl,
            callbackStatus = ExternalChatAsyncJobRecord.CALLBACK_PENDING,
            createdAtMs = now,
            updatedAtMs = now
        )
        jobs[requestId] = record
        persistLocked()
        AsyncJobAcceptResult.NewlyAccepted(record)
    }

    fun markRunning(requestId: String): ExternalChatAsyncJobRecord? = synchronized(lock) {
        ensureLoadedLocked()
        val current = jobs[requestId] ?: return@synchronized null
        val updated = current.copy(
            status = ExternalChatAsyncJobRecord.STATUS_RUNNING,
            updatedAtMs = nowProvider()
        )
        jobs[requestId] = updated
        persistLocked()
        updated
    }

    fun recordResult(requestId: String, result: ExternalChatResult): ExternalChatAsyncJobRecord? = synchronized(lock) {
        ensureLoadedLocked()
        val current = jobs[requestId] ?: return@synchronized null
        val updated = current.copy(
            status = if (result.success) {
                ExternalChatAsyncJobRecord.STATUS_COMPLETED
            } else {
                ExternalChatAsyncJobRecord.STATUS_FAILED
            },
            result = result,
            updatedAtMs = nowProvider()
        )
        jobs[requestId] = updated
        persistLocked()
        updated
    }

    fun recordCallbackOutcome(
        requestId: String,
        delivered: Boolean,
        attempts: Int,
        error: String? = null
    ): ExternalChatAsyncJobRecord? = synchronized(lock) {
        ensureLoadedLocked()
        val current = jobs[requestId] ?: return@synchronized null
        val updated = current.copy(
            callbackStatus = if (delivered) {
                ExternalChatAsyncJobRecord.CALLBACK_DELIVERED
            } else {
                ExternalChatAsyncJobRecord.CALLBACK_FAILED
            },
            callbackAttempts = attempts,
            lastCallbackError = if (delivered) null else error,
            updatedAtMs = nowProvider()
        )
        jobs[requestId] = updated
        persistLocked()
        updated
    }

    fun getJob(requestId: String): ExternalChatAsyncJobRecord? = synchronized(lock) {
        ensureLoadedLocked()
        pruneLocked()
        jobs[requestId]
    }

    fun pendingRedeliveryJobs(): List<ExternalChatAsyncJobRecord> = synchronized(lock) {
        ensureLoadedLocked()
        pruneLocked()
        jobs.values.filter {
            it.result != null && it.callbackStatus == ExternalChatAsyncJobRecord.CALLBACK_PENDING
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!storeFile.isFile) {
            return
        }
        try {
            val raw = storeFile.readText(Charsets.UTF_8)
            val persisted = json.decodeFromString<List<ExternalChatAsyncJobRecord>>(raw)
            var mutated = false
            val now = nowProvider()
            for (item in persisted) {
                val recovered = if (
                    item.status == ExternalChatAsyncJobRecord.STATUS_ACCEPTED ||
                    item.status == ExternalChatAsyncJobRecord.STATUS_RUNNING
                ) {
                    mutated = true
                    item.copy(
                        status = ExternalChatAsyncJobRecord.STATUS_INTERRUPTED,
                        updatedAtMs = now
                    )
                } else {
                    item
                }
                jobs[recovered.requestId] = recovered
            }
            pruneLocked()
            if (mutated) {
                persistLocked()
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load async external chat job store", e)
        }
    }

    private fun pruneLocked() {
        val cutoff = nowProvider() - JOB_RETENTION_MS
        val iterator = jobs.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.updatedAtMs < cutoff) {
                iterator.remove()
            }
        }
        while (jobs.size > MAX_STORED_JOBS) {
            val firstKey = jobs.keys.firstOrNull() ?: break
            jobs.remove(firstKey)
        }
    }

    private fun persistLocked() {
        val serialized = json.encodeToString(jobs.values.toList()).toByteArray(Charsets.UTF_8)
        storeFile.parentFile?.mkdirs()
        val tmpFile = File(storeFile.parentFile, "${storeFile.name}.tmp")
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
            AppLogger.e(TAG, "Failed to persist async external chat job store", e)
        }
    }

    companion object {
        private const val TAG = "ExternalChatAsyncJobs"
        private const val STORE_FILE_NAME = "external_chat_async_jobs.v1.json"
        private const val MAX_STORED_JOBS = 128
        private const val JOB_RETENTION_MS = 24L * 60L * 60L * 1000L
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
