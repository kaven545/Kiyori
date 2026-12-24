package com.kiyori.data.engines

import com.kiyori.capability.engines.ArtifactHandle
import com.kiyori.capability.engines.ArtifactKind
import com.kiyori.capability.engines.ArtifactState
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified managed artifact registry backed by Room 37 `artifact_objects` & `artifact_links`
 * plus controlled private file storage (Chapter 06.1 / B07-01 / B07-02 / B07-10 / B07-11).
 *
 * Guarantees:
 * - Works identically for Kiyori native generation (no fake `engine_runs` foreign key needed, B07-02)
 *   and external Codex/DSH runs.
 * - Deduplicates repeated native item deliveries by unique `(turnKey, originKey)` (B07-01).
 * - Validates magic bytes, size cap (<= 24 MiB), and non-empty streams before marking `READY` (B07-11).
 * - Enforces strict per-chat scope isolation: another chat guessing an `artifactId` gets `null`
 *   without leaking existence (B07-10).
 * - Deleting a chat cleans up ONLY private managed originals, NEVER touching user-exported workspace copies (B07-09).
 */
class ArtifactIndex(
    private val storageRootDir: File,
    private val runtimeSupportDao: RuntimeSupportDao? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val maxArtifactBytes: Long = 24L * 1024L * 1024L,
) {
    private val random = SecureRandom()
    private val handlesById = ConcurrentHashMap<String, ArtifactHandle>()
    private val idByTurnAndOrigin = ConcurrentHashMap<String, String>()
    private val filesById = ConcurrentHashMap<String, File>()

    /**
     * Streams raw bytes into controlled private storage, verifies magic bytes + non-empty + size
     * cap, computes SHA-256 on the fly, and atomically publishes `READY`.
     * Replaying the same `(turnKey, originKey)` returns the existing verified [ArtifactHandle] (B07-01).
     */
    suspend fun registerStream(
        chatId: String,
        turnKey: String,
        originKey: String,
        kind: ArtifactKind,
        declaredMime: String,
        inputStream: InputStream,
        width: Int? = null,
        height: Int? = null,
    ): Result<ArtifactHandle> = runCatching {
        val dedupKey = "$turnKey|$originKey"
        idByTurnAndOrigin[dedupKey]?.let { existingId ->
            handlesById[existingId]?.let {
                require(it.chatId == chatId && it.turnKey == turnKey && it.originKey == originKey)
                check(filesById[existingId]?.isFile == true)
                return Result.success(it)
            }
        }
        runtimeSupportDao?.getArtifactObjectByOrigin(turnKey, originKey)?.let { row ->
            require(row.chatId == chatId)
            if (row.state == ArtifactState.READY.name && row.digestRef != null) {
                val existingFile = File(storageRootDir, row.payloadRef)
                if (existingFile.isFile) {
                    val handle = row.toHandle(width, height)
                    filesById[handle.artifactId] = existingFile
                    handlesById[handle.artifactId] = handle
                    idByTurnAndOrigin[dedupKey] = handle.artifactId
                    return Result.success(handle)
                }
            }
        }

        val artifactId = generateArtifactId()
        val now = clockMillis()
        storageRootDir.mkdirs()
        val tmpFile = File(storageRootDir, "$artifactId.staging")

        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        val headerBuf = ByteArray(16)
        var headerRead = 0

        try {
            FileOutputStream(tmpFile).use { fos ->
                val buffer = ByteArray(64 * 1024)
                DigestInputStream(inputStream, digest).use { dis ->
                    while (true) {
                        val n = dis.read(buffer)
                        if (n <= 0) break
                        if (headerRead < headerBuf.size) {
                            val toCopy = minOf(n, headerBuf.size - headerRead)
                            System.arraycopy(buffer, 0, headerBuf, headerRead, toCopy)
                            headerRead += toCopy
                        }
                        totalBytes += n
                        require(totalBytes <= maxArtifactBytes) { "ARTIFACT_TOO_LARGE" }
                        fos.write(buffer, 0, n)
                    }
                }
                fos.fd.sync()
            }

            require(totalBytes > 0L) { "ARTIFACT_EMPTY" }

            // B07-11: Verify real magic bytes for image artifacts (never trust fake extension/MIME!)
            val canonicalMime = if (kind == ArtifactKind.GENERATED_IMAGE || declaredMime.startsWith("image/")) {
                detectImageMime(headerBuf, headerRead)
                    ?: throw IllegalArgumentException("INVALID_IMAGE_MAGIC")
            } else {
                declaredMime.ifBlank { "application/octet-stream" }
            }
            if (width != null && height != null) {
                require(width in 1..8192 && height in 1..8192) { "IMAGE_DIMENSIONS_OUT_OF_RANGE" }
            }

            val ext = extensionForMime(canonicalMime)
            val relativePayloadRef = "${sanitizeSegment(chatId)}/$artifactId.$ext"
            val finalFile = File(storageRootDir, relativePayloadRef)
            finalFile.parentFile?.mkdirs()
            Files.move(
                tmpFile.toPath(),
                finalFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )

            val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
            val entity = ArtifactObjectEntity(
                artifactId = artifactId,
                chatId = chatId,
                turnKey = turnKey,
                originKey = originKey,
                kind = kind.name,
                payloadRef = relativePayloadRef,
                mime = canonicalMime,
                byteCount = totalBytes,
                digestRef = sha256Hex,
                state = ArtifactState.READY.name,
                createdAt = now,
                updatedAt = now,
            )

            val inserted = runtimeSupportDao?.insertArtifactObjectIgnoring(entity) ?: 1L
            if (inserted == -1L && runtimeSupportDao != null) {
                // Concurrent duplicate insert lost race: clean up our file and return winner!
                runCatching { Files.deleteIfExists(finalFile.toPath()) }
                val winner = runtimeSupportDao.getArtifactObjectByOrigin(turnKey, originKey)
                    ?: error("CONCURRENT_ARTIFACT_MISSING")
                require(winner.chatId == chatId && winner.state == ArtifactState.READY.name &&
                    winner.digestRef != null && File(storageRootDir, winner.payloadRef).isFile)
                val winnerHandle = winner.toHandle(width, height)
                filesById[winnerHandle.artifactId] = File(storageRootDir, winner.payloadRef)
                handlesById[winnerHandle.artifactId] = winnerHandle
                idByTurnAndOrigin[dedupKey] = winnerHandle.artifactId
                return Result.success(winnerHandle)
            }

            val handle = ArtifactHandle(
                artifactId = artifactId,
                chatId = chatId,
                turnKey = turnKey,
                originKey = originKey,
                kind = kind,
                mime = canonicalMime,
                width = width,
                height = height,
                byteCount = totalBytes,
                sha256 = sha256Hex,
                state = ArtifactState.READY,
                createdAtMillis = now,
            )
            // Publish the readable file before a parallel list/stat can observe its handle.
            filesById[artifactId] = finalFile
            handlesById[artifactId] = handle
            idByTurnAndOrigin[dedupKey] = artifactId
            handle
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmpFile.toPath()) }
            throw t
        }
    }

    /**
     * Scoped lookup: returns [ArtifactHandle] ONLY when `chatId` owns the artifact (B07-10).
     * Never reveals whether an `artifactId` belongs to another chat.
     */
    suspend fun getForChat(chatId: String, artifactId: String): ArtifactHandle? {
        handlesById[artifactId]?.let { h ->
            return if (h.chatId == chatId && h.state == ArtifactState.READY) h else null
        }
        val row = runtimeSupportDao?.getArtifactObject(artifactId) ?: return null
        if (row.chatId != chatId || row.state != ArtifactState.READY.name) return null
        val handle = row.toHandle(null, null)
        filesById[handle.artifactId] = File(storageRootDir, row.payloadRef)
        handlesById[handle.artifactId] = handle
        return handle
    }

    /**
     * Paginated scoped listing for `kiyori_artifact_list` (default limit 10, max 50).
     */
    suspend fun listForTurn(
        chatId: String,
        turnKey: String?,
        cursor: String? = null,
        limit: Int = 10,
    ): Pair<List<ArtifactHandle>, String?> {
        val safeLimit = limit.coerceIn(1, 50)
        val all: List<ArtifactHandle> = if (runtimeSupportDao != null) {
            val rows = if (turnKey != null) {
                runtimeSupportDao.getReadyArtifactsForTurn(chatId, turnKey)
            } else {
                runtimeSupportDao.getArtifactObjectsForChat(chatId, ArtifactState.READY.name)
            }
            rows.map { it.toHandle(null, null) }
        } else {
            handlesById.values
                .filter { it.chatId == chatId && it.state == ArtifactState.READY && (turnKey == null || it.turnKey == turnKey) }
                .sortedBy { it.createdAtMillis }
        }
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val page = all.drop(offset).take(safeLimit)
        val nextOffset = offset + page.size
        val nextCursor = if (nextOffset < all.size) nextOffset.toString() else null
        return page to nextCursor
    }

    /**
     * Opens a controlled read-only input stream ONLY for the owning chat (B07-10).
     */
    suspend fun openControlledStream(chatId: String, artifactId: String): Pair<ArtifactHandle, InputStream>? {
        val (handle, file) = getReadableFileForChat(chatId, artifactId) ?: return null
        return handle to FileInputStream(file)
    }

    /**
     * Resolves the controlled private original [File] ONLY for the owning chat (used by vision codec).
     */
    suspend fun getReadableFileForChat(chatId: String, artifactId: String): Pair<ArtifactHandle, File>? {
        val handle = getForChat(chatId, artifactId) ?: return null
        val file = filesById[artifactId] ?: return null
        if (!file.isFile) return null
        return handle to file
    }

    /**
     * Records an export/share relation link in `artifact_links`.
     */
    suspend fun recordLink(
        artifactId: String,
        targetTurnKey: String,
        actionKey: String,
        relation: String,
        receiptId: String?,
        targetRef: String?,
        state: String = "PUBLISHED",
    ) {
        runtimeSupportDao?.insertArtifactLinkIgnoring(
            ArtifactLinkEntity(
                linkId = "lnk_${generateArtifactId()}",
                artifactId = artifactId,
                targetTurnKey = targetTurnKey,
                actionKey = actionKey,
                receiptId = receiptId,
                relation = relation,
                targetRef = targetRef,
                state = state,
                createdAt = clockMillis(),
            ),
        )
    }

    /**
     * Cleans up private managed originals belonging to [chatId] on chat deletion.
     * NEVER deletes user-owned workspace export copies (B07-09).
     */
    suspend fun onChatDeleted(chatId: String) {
        val refs = runtimeSupportDao?.getArtifactPayloadRefsForChat(chatId).orEmpty()
        for (ref in refs) {
            runCatching { Files.deleteIfExists(File(storageRootDir, ref).toPath()) }
        }
        runtimeSupportDao?.deleteArtifactObjectsForChat(chatId)
        val matchingIds = handlesById.values.filter { it.chatId == chatId }.map { it.artifactId }
        for (id in matchingIds) {
            handlesById.remove(id)
            filesById.remove(id)?.let { runCatching { Files.deleteIfExists(it.toPath()) } }
        }
        idByTurnAndOrigin.entries.removeIf { it.value in matchingIds }
    }

    private fun ArtifactObjectEntity.toHandle(w: Int?, h: Int?) = ArtifactHandle(
        artifactId = artifactId,
        chatId = chatId,
        turnKey = turnKey,
        originKey = originKey,
        kind = runCatching { ArtifactKind.valueOf(kind) }.getOrDefault(ArtifactKind.GENERATED_IMAGE),
        mime = mime,
        width = w,
        height = h,
        byteCount = byteCount,
        sha256 = digestRef.orEmpty(),
        state = runCatching { ArtifactState.valueOf(state) }.getOrDefault(ArtifactState.FAILED),
        createdAtMillis = createdAt,
    )

    private fun generateArtifactId(): String {
        val b = ByteArray(8)
        random.nextBytes(b)
        return "art_" + b.joinToString("") { "%02x".format(it) }
    }

    private fun sanitizeSegment(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)

    companion object {
        fun detectImageMime(header: ByteArray, length: Int): String? {
            if (length < 12) return null
            // PNG: 89 50 4E 47 0D 0A 1A 0A
            if (header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
                header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() &&
                header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte()
            ) return "image/png"
            // JPEG: FF D8 FF
            if ((header[0].toInt() and 0xFF) == 0xFF &&
                (header[1].toInt() and 0xFF) == 0xD8 &&
                (header[2].toInt() and 0xFF) == 0xFF
            ) return "image/jpeg"
            // WEBP: RIFF....WEBP
            if (header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
            ) return "image/webp"
            return null
        }

        fun extensionForMime(mime: String): String = when (mime.lowercase()) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "text/plain" -> "txt"
            "application/json" -> "json"
            else -> "bin"
        }
    }
}
