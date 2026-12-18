package com.kiyori.integration.http

import android.content.Context
import com.ai.assistance.operit.data.model.AttachmentInfo
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

internal data class UploadedAttachmentRecord(
    val attachment: AttachmentInfo,
    val storedFile: File,
    val createdAt: Long,
    val expiresAtMs: Long = createdAt + WebChatUploadQuotaStore.DEFAULT_UPLOAD_TTL_MS,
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

internal sealed class UploadLeaseAcquireResult {
    data class Acquired(val lease: UploadConsumerLease) : UploadLeaseAcquireResult()
    data class InvalidOrExpired(val missingIds: List<String>) : UploadLeaseAcquireResult()
}

/**
 * BRIDGE-05：跟踪单次发送新创建的持久化副本清单；仅在明确未受理或半途失败时定向回收，
 * 绝不删除已被历史引用的文件或并发其他请求的副本。
 */
internal data class DurableTurnAttachmentBatch(
    val attachments: List<AttachmentInfo>,
    val createdFiles: List<File>,
) {
    fun cleanupUnacceptedFiles() {
        createdFiles.forEach { file ->
            runCatching { file.takeIf { it.isFile }?.delete() }
        }
    }
}

/**
 * Single process-wide upload quota & storage owner for WebChat HTTP uploads (R2-21 / R3-14 / BRIDGE-05..07).
 */
internal class WebChatUploadQuotaStore internal constructor(
    private val uploadDir: File,
    private val maxActiveUploads: Int = DEFAULT_MAX_ACTIVE_UPLOADS,
    private val maxTotalUploadBytes: Long = DEFAULT_MAX_TOTAL_UPLOAD_BYTES,
    internal val uploadTtlMs: Long = DEFAULT_UPLOAD_TTL_MS,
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
            return@synchronized false
        }
        if (removedReservation < 0L) return@synchronized false
        val normalizedRecord = record.copy(expiresAtMs = record.createdAt + uploadTtlMs)
        writeSidecarMetadata(attachmentId, normalizedRecord)
        uploadsById[attachmentId] = normalizedRecord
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

    fun acquireForConsumptionDetailed(
        attachmentIds: List<String>,
        leaseTtlMs: Long = defaultLeaseTtlMs
    ): UploadLeaseAcquireResult = synchronized(lock) {
        ensureReconciledLocked()
        pruneExpiredLocked()
        if (attachmentIds.isEmpty()) {
            return@synchronized UploadLeaseAcquireResult.Acquired(
                UploadConsumerLease(
                    leaseId = UUID.randomUUID().toString(),
                    attachmentIds = emptyList(),
                    attachments = emptyList(),
                    expiresAtMs = nowProvider() + leaseTtlMs.coerceAtLeast(1L)
                )
            )
        }
        val missing = mutableListOf<String>()
        val resolved = ArrayList<AttachmentInfo>(attachmentIds.size)
        for (id in attachmentIds) {
            val rec = uploadsById[id]
            if (rec == null || !rec.storedFile.isFile) {
                missing += id
            } else {
                resolved.add(rec.attachment)
            }
        }
        if (missing.isNotEmpty()) {
            return@synchronized UploadLeaseAcquireResult.InvalidOrExpired(missing.distinct())
        }
        val lease = UploadConsumerLease(
            leaseId = UUID.randomUUID().toString(),
            attachmentIds = attachmentIds.toList(),
            attachments = resolved,
            expiresAtMs = nowProvider() + leaseTtlMs.coerceAtLeast(1L)
        )
        activeLeases[lease.leaseId] = lease
        UploadLeaseAcquireResult.Acquired(lease)
    }

    /**
     * Atomically resolves [attachmentIds] and registers a bounded [UploadConsumerLease] so TTL
     * cleanup triggered by unrelated quota queries or sibling uploads CANNOT delete the files
     * while the consuming turn is executing (R3-14).
     */
    fun acquireForConsumption(
        attachmentIds: List<String>,
        leaseTtlMs: Long = defaultLeaseTtlMs
    ): UploadConsumerLease? = when (val res = acquireForConsumptionDetailed(attachmentIds, leaseTtlMs)) {
        is UploadLeaseAcquireResult.Acquired -> res.lease
        is UploadLeaseAcquireResult.InvalidOrExpired -> null
    }

    /**
     * BRIDGE-05 / BRIDGE-07：将租约文件原子复制到回合持久化目录并返回本次新创建的文件清单；
     * 若源文件已消失或中途拷贝失败，立刻清理本次已创建的半成品副本并抛出 IOException，绝不静默放行失效路径。
     */
    fun promoteLeaseToDurableBatch(
        lease: UploadConsumerLease,
        durableDir: File
    ): DurableTurnAttachmentBatch {
        if (lease.attachments.isEmpty()) {
            return DurableTurnAttachmentBatch(emptyList(), emptyList())
        }
        if (!durableDir.exists() && !durableDir.mkdirs()) {
            throw IOException("Failed to create durable attachment directory")
        }
        val promoted = ArrayList<AttachmentInfo>(lease.attachments.size)
        val createdFiles = ArrayList<File>(lease.attachments.size)
        val usedDisplayNames = HashSet<String>(lease.attachments.size)
        try {
            for (attachment in lease.attachments) {
                val sourceFile = File(attachment.filePath)
                if (!sourceFile.isFile) {
                    throw IOException("Uploaded attachment source is missing or expired: ${attachment.fileName}")
                }
                val safeExt = sanitizeStorageExtension(attachment.fileName.ifBlank { sourceFile.name })
                val destFile = File(durableDir, "${UUID.randomUUID()}$safeExt")
                createdFiles.add(destFile)
                FileInputStream(sourceFile).use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                        output.flush()
                        output.fd.sync()
                    }
                }
                val uniqueDisplayName = deduplicateDisplayName(attachment.fileName, usedDisplayNames)
                promoted.add(
                    attachment.copy(
                        filePath = destFile.absolutePath,
                        fileName = uniqueDisplayName,
                        fileSize = destFile.length()
                    )
                )
            }
            return DurableTurnAttachmentBatch(promoted, createdFiles)
        } catch (error: Exception) {
            createdFiles.forEach { file ->
                runCatching { file.takeIf { it.isFile }?.delete() }
            }
            throw error
        }
    }

    /** 兼容既有测试入口：返回已提升的持久化附件列表（同样保证失败时回滚半成品并拒绝缺失源文件）。 */
    fun promoteLeaseToDurableDir(
        lease: UploadConsumerLease,
        durableDir: File
    ): List<AttachmentInfo> = promoteLeaseToDurableBatch(lease, durableDir).attachments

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

    private fun sidecarFileFor(attachmentId: String): File =
        File(uploadDir, "$attachmentId$META_SUFFIX")

    private fun writeSidecarMetadata(attachmentId: String, record: UploadedAttachmentRecord) {
        runCatching {
            if (!uploadDir.exists()) uploadDir.mkdirs()
            val metaFile = sidecarFileFor(attachmentId)
            val tmp = File(uploadDir, "$attachmentId$META_SUFFIX.tmp")
            val json = JSONObject().apply {
                put("attachment_id", attachmentId)
                put("file_name", record.attachment.fileName)
                put("mime_type", record.attachment.mimeType)
                put("file_size", record.attachment.fileSize)
                put("stored_name", record.storedFile.name)
                put("created_at", record.createdAt)
                put("expires_at", record.expiresAtMs)
            }
            tmp.writeText(json.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(metaFile)) {
                metaFile.writeText(json.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun readSidecarMetadata(attachmentId: String): JSONObject? {
        val metaFile = sidecarFileFor(attachmentId)
        if (!metaFile.isFile) return null
        return runCatching { JSONObject(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun ensureReconciledLocked() {
        if (reconciled) return
        reconciled = true
        if (!uploadDir.isDirectory) return
        val now = nowProvider()
        val cutoff = now - uploadTtlMs
        val allFiles = uploadDir.listFiles().orEmpty()
        val dataFiles = allFiles.filter { it.isFile && !it.name.endsWith(META_SUFFIX) && !it.name.endsWith(".tmp") }
        val activeIds = HashSet<String>(dataFiles.size)

        for (file in dataFiles) {
            val fileName = file.name
            val sep = fileName.indexOf('_')
            val dot = fileName.indexOf('.')
            val id = when {
                sep > 0 -> fileName.substring(0, sep)
                dot > 0 -> fileName.substring(0, dot)
                else -> fileName
            }
            val meta = readSidecarMetadata(id)
            val createdAt = meta?.optLong("created_at", 0L)?.takeIf { it > 0L }
                ?: file.lastModified().takeIf { it > 0L }
                ?: now
            val expiresAt = meta?.optLong("expires_at", 0L)?.takeIf { it > 0L }
                ?: (createdAt + uploadTtlMs)
            if (createdAt < cutoff || expiresAt <= now) {
                runCatching { file.delete() }
                runCatching { sidecarFileFor(id).delete() }
                continue
            }
            val displayName = meta?.optString("file_name")?.takeIf { it.isNotBlank() }
                ?: if (sep > 0 && sep + 1 < fileName.length) fileName.substring(sep + 1) else fileName
            val mimeType = meta?.optString("mime_type")?.takeIf { it.isNotBlank() }
                ?: guessMimeTypeByExtension(displayName)
            activeIds.add(id)
            uploadsById[id] = UploadedAttachmentRecord(
                attachment = AttachmentInfo(
                    filePath = file.absolutePath,
                    fileName = displayName,
                    mimeType = mimeType,
                    fileSize = file.length()
                ),
                storedFile = file,
                createdAt = createdAt,
                expiresAtMs = expiresAt,
            )
        }
        // 清理孤立的元数据旁车或临时文件
        allFiles.filter { it.isFile && (it.name.endsWith(META_SUFFIX) || it.name.endsWith(".tmp")) }.forEach { extra ->
            if (extra.name.endsWith(".tmp")) {
                runCatching { extra.delete() }
            } else {
                val id = extra.name.removeSuffix(META_SUFFIX)
                if (id !in activeIds) {
                    runCatching { extra.delete() }
                }
            }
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
                runCatching { sidecarFileFor(entry.key).delete() }
                iterator.remove()
                continue
            }
            val expired = entry.value.createdAt < cutoff || entry.value.expiresAtMs <= now
            if (expired && !isAttachmentLeasedLocked(entry.key)) {
                val deleted = runCatching { file.delete() }.getOrDefault(false)
                if (deleted || !file.exists()) {
                    runCatching { sidecarFileFor(entry.key).delete() }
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
        private const val META_SUFFIX = ".meta.json"

        private val sharedByPath = ConcurrentHashMap<String, WebChatUploadQuotaStore>()

        fun getSharedInstance(context: Context): WebChatUploadQuotaStore {
            val dir = File(context.applicationContext.cacheDir, "external_http_uploads")
            val key = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            return sharedByPath.computeIfAbsent(key) { WebChatUploadQuotaStore(dir) }
        }

        /** BRIDGE-06：保留合法 Unicode 文件名（中/日/emoji），仅剔除路径分隔符、控制字符与危险首尾点。 */
        internal fun sanitizeDisplayFilename(raw: String, fallback: String = "upload"): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
            val cleaned = buildString(base.length) {
                for (ch in base) {
                    if (ch == '\u0000' || Character.isISOControl(ch) || ch == '/' || ch == '\\') continue
                    append(ch)
                }
            }.trim().trimStart('.').take(180).trim()
            return cleaned.ifBlank { fallback }
        }

        /** BRIDGE-06：磁盘存储只使用不透明 UUID + 受控 ASCII 扩展名，彻底解耦显示名与文件系统字符集限制。 */
        internal fun sanitizeStorageExtension(fileName: String): String {
            val dot = fileName.lastIndexOf('.')
            if (dot <= 0 || dot >= fileName.length - 1) return ""
            val ext = fileName.substring(dot + 1).lowercase(Locale.US)
            if (ext.length !in 1..15 || ext.any { it !in 'a'..'z' && it !in '0'..'9' }) return ""
            return ".$ext"
        }

        internal fun deduplicateDisplayName(name: String, usedNames: MutableSet<String>): String {
            val normalized = name.ifBlank { "attachment" }
            if (usedNames.add(normalized)) return normalized
            val dot = normalized.lastIndexOf('.')
            val hasExt = dot > 0 && dot < normalized.length - 1
            val base = if (hasExt) normalized.substring(0, dot) else normalized
            val ext = if (hasExt) normalized.substring(dot) else ""
            var index = 2
            while (true) {
                val candidate = "${base}_${index}${ext}"
                if (usedNames.add(candidate)) return candidate
                index++
            }
        }

        internal fun guessMimeTypeByExtension(fileName: String): String {
            return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "svg" -> "image/svg+xml"
                "pdf" -> "application/pdf"
                "json" -> "application/json"
                "txt", "log", "md", "csv" -> "text/plain"
                "html", "htm" -> "text/html"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "mp4" -> "video/mp4"
                "zip" -> "application/zip"
                else -> "application/octet-stream"
            }
        }
    }
}
