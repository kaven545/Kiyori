package com.kiyori.integration.http

import android.content.Context
import com.ai.assistance.operit.data.model.AttachmentInfo
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class UploadedAttachmentRecord(
    val attachment: AttachmentInfo,
    val storedFile: File,
    val createdAt: Long
)

internal data class UploadQuotaReservation(
    val reservationId: String,
    val reservedBytes: Long
)

/**
 * Bounded consumer lease protecting accepted uploaded attachments from cache TTL deletion while
 * a chat turn is executing or before durable handoff completes (R3-14).
 */
internal data class UploadConsumerLease(
    val leaseId: String,
    val attachmentIds: List<String>,
    val attachments: List<AttachmentInfo>,
    val expiresAtMs: Long
)

/**
 * Single process-wide upload quota & storage owner for WebChat HTTP uploads (R2-21 / R3-14).
 *
 * Guarantees:
 * - Atomic in-flight reservation BEFORE `parseBody` writes temp files so concurrent uploads cannot
 *   all pass the same stale remaining-capacity check.
 * - Survives HTTP listener restarts (port/LAN switches) without losing track of existing cached
 *   upload files on disk; reconciles pre-existing cache files on startup and prunes expired ones.
 * - Consumer lease & durable handoff lifecycle (R3-14): unused uploads expire on TTL, whereas
 *   uploads acquired by an accepted chat turn via [acquireForConsumption] are protected from cache
 *   TTL pruning for the duration of their bounded lease (and can be promoted to durable storage
 *   via [promoteForTurn]) so delayed model/tool reads or history opens never lose the file.
 */
internal class WebChatUploadQuotaStore internal constructor(
    private val uploadDir: File,
    private val maxActiveUploads: Int = DEFAULT_MAX_ACTIVE_UPLOADS,
    private val maxTotalUploadBytes: Long = DEFAULT_MAX_TOTAL_UPLOAD_BYTES,
    private val uploadTtlMs: Long = DEFAULT_UPLOAD_TTL_MS,
    private val defaultLeaseTtlMs: Long = DEFAULT_CONSUMER_LEASE_TTL_MS,
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val uploadsById = LinkedHashMap<String, UploadedAttachmentRecord>()
    private val inFlightReservations = LinkedHashMap<String, Long>()
    private val activeLeases = LinkedHashMap<String, UploadConsumerLease>()
    private var reconciled = false

    fun tryReserve(declaredBytes: Long): UploadQuotaReservation? = synchronized(lock) {
        ensureReconciledLocked()
        pruneExpiredLocked()
        if (declaredBytes < 0L) return@synchronized null
        val totalCount = uploadsById.size + inFlightReservations.size
        val storedBytes = uploadsById.values.sumOf { it.attachment.fileSize }
        val reservedBytes = inFlightReservations.values.sum()
        if (totalCount >= maxActiveUploads || storedBytes + reservedBytes + declaredBytes > maxTotalUploadBytes) {
            return@synchronized null
        }
        val reservationId = UUID.randomUUID().toString()
        inFlightReservations[reservationId] = declaredBytes
        UploadQuotaReservation(reservationId = reservationId, reservedBytes = declaredBytes)
    }

    fun commit(
        reservation: UploadQuotaReservation,
        attachmentId: String,
        record: UploadedAttachmentRecord
    ): Boolean = synchronized(lock) {
        ensureReconciledLocked()
        val removedReservation = inFlightReservations.remove(reservation.reservationId) ?: return@synchronized false
        val storedBytes = uploadsById.values.sumOf { it.attachment.fileSize }
        val otherReservedBytes = inFlightReservations.values.sum()
        val actualSize = record.attachment.fileSize
        // Double-check against actual extracted file size in case multipart overhead differed.
        if (uploadsById.size + inFlightReservations.size >= maxActiveUploads ||
            storedBytes + otherReservedBytes + actualSize > maxTotalUploadBytes
        ) {
            // Re-check failed; caller must delete the uncommitted stored file.
            return@synchronized false
        }
        if (removedReservation < 0L) return@synchronized false
        uploadsById[attachmentId] = record
        true
    }

    fun release(reservation: UploadQuotaReservation) = synchronized(lock) {
        inFlightReservations.remove(reservation.reservationId)
    }

    fun get(attachmentId: String): UploadedAttachmentRecord? = synchronized(lock) {
        ensureReconciledLocked()
        pruneExpiredLocked()
        uploadsById[attachmentId]
    }

    /**
     * Atomically resolves [attachmentIds] and registers a bounded [UploadConsumerLease] so TTL
     * cleanup triggered by unrelated quota queries or sibling uploads CANNOT delete the files
     * while the consuming turn is executing (R3-14).
     */
    fun acquireForConsumption(
        attachmentIds: List<String>,
        leaseTtlMs: Long = defaultLeaseTtlMs
    ): UploadConsumerLease? = synchronized(lock) {
        ensureReconciledLocked()
        pruneExpiredLocked()
        if (attachmentIds.isEmpty()) {
            return@synchronized UploadConsumerLease(
                leaseId = UUID.randomUUID().toString(),
                attachmentIds = emptyList(),
                attachments = emptyList(),
                expiresAtMs = nowProvider() + leaseTtlMs.coerceAtLeast(1L)
            )
        }
        val resolved = ArrayList<AttachmentInfo>(attachmentIds.size)
        for (id in attachmentIds) {
            val rec = uploadsById[id] ?: return@synchronized null
            if (!rec.storedFile.isFile) return@synchronized null
            resolved.add(rec.attachment)
        }
        val lease = UploadConsumerLease(
            leaseId = UUID.randomUUID().toString(),
            attachmentIds = attachmentIds.toList(),
            attachments = resolved,
            expiresAtMs = nowProvider() + leaseTtlMs.coerceAtLeast(1L)
        )
        activeLeases[lease.leaseId] = lease
        lease
    }

    /**
     * Promotes a leased upload set into durable turn-owned storage [durableDir] (with `fsync`)
     * so persisted chat history attachments remain readable even after the upload cache lease is
     * released and cache entries expire (R3-14).
     */
    fun promoteLeaseToDurableDir(
        lease: UploadConsumerLease,
        durableDir: File
    ): List<AttachmentInfo> {
        if (lease.attachments.isEmpty()) return emptyList()
        if (!durableDir.exists()) {
            durableDir.mkdirs()
        }
        val promoted = ArrayList<AttachmentInfo>(lease.attachments.size)
        for (attachment in lease.attachments) {
            val sourceFile = File(attachment.filePath)
            if (!sourceFile.isFile) {
                promoted.add(attachment)
                continue
            }
            val safeName = sourceFile.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destFile = File(durableDir, "${UUID.randomUUID()}_$safeName")
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.flush()
                    output.fd.sync()
                }
            }
            promoted.add(attachment.copy(filePath = destFile.absolutePath, fileSize = destFile.length()))
        }
        return promoted
    }

    fun releaseLease(lease: UploadConsumerLease) = synchronized(lock) {
        activeLeases.remove(lease.leaseId)
        pruneExpiredLocked()
    }

    fun activeLeaseCount(): Int = synchronized(lock) {
        pruneExpiredLeasesLocked(nowProvider())
        activeLeases.size
    }

    fun currentOccupiedBytes(): Long = synchronized(lock) {
        ensureReconciledLocked()
        pruneExpiredLocked()
        uploadsById.values.sumOf { it.attachment.fileSize } + inFlightReservations.values.sum()
    }

    fun currentOccupiedCount(): Int = synchronized(lock) {
        ensureReconciledLocked()
        pruneExpiredLocked()
        uploadsById.size + inFlightReservations.size
    }

    private fun ensureReconciledLocked() {
        if (reconciled) return
        reconciled = true
        if (!uploadDir.isDirectory) return
        val now = nowProvider()
        val cutoff = now - uploadTtlMs
        uploadDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val lastMod = file.lastModified().takeIf { it > 0L } ?: now
            if (lastMod < cutoff) {
                runCatching { file.delete() }
                return@forEach
            }
            val fileName = file.name
            val sep = fileName.indexOf('_')
            val id = if (sep > 0) fileName.substring(0, sep) else fileName
            val displayName = if (sep > 0 && sep + 1 < fileName.length) fileName.substring(sep + 1) else fileName
            uploadsById[id] = UploadedAttachmentRecord(
                attachment = AttachmentInfo(
                    filePath = file.absolutePath,
                    fileName = displayName,
                    mimeType = "application/octet-stream",
                    fileSize = file.length()
                ),
                storedFile = file,
                createdAt = lastMod
            )
        }
    }

    private fun pruneExpiredLeasesLocked(now: Long) {
        val leaseIter = activeLeases.entries.iterator()
        while (leaseIter.hasNext()) {
            if (leaseIter.next().value.expiresAtMs <= now) {
                leaseIter.remove()
            }
        }
    }

    private fun isAttachmentLeasedLocked(attachmentId: String): Boolean {
        return activeLeases.values.any { attachmentId in it.attachmentIds }
    }

    private fun pruneExpiredLocked() {
        val now = nowProvider()
        pruneExpiredLeasesLocked(now)
        val cutoff = now - uploadTtlMs
        val iterator = uploadsById.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val file = entry.value.storedFile
            if (!file.isFile) {
                iterator.remove()
                continue
            }
            if (entry.value.createdAt < cutoff && !isAttachmentLeasedLocked(entry.key)) {
                val deleted = runCatching { file.delete() }.getOrDefault(false)
                if (deleted || !file.exists()) {
                    iterator.remove()
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_ACTIVE_UPLOADS = 64
        const val DEFAULT_MAX_TOTAL_UPLOAD_BYTES = 128L * 1024L * 1024L
        const val DEFAULT_UPLOAD_TTL_MS = 30L * 60L * 1000L
        const val DEFAULT_CONSUMER_LEASE_TTL_MS = 2L * 60L * 60L * 1000L

        private val sharedByPath = ConcurrentHashMap<String, WebChatUploadQuotaStore>()

        fun getSharedInstance(context: Context): WebChatUploadQuotaStore {
            val dir = File(context.applicationContext.cacheDir, "external_http_uploads")
            val key = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            return sharedByPath.computeIfAbsent(key) { WebChatUploadQuotaStore(dir) }
        }
    }
}
