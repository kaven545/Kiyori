package com.kiyori.data.engines

import com.kiyori.capability.engines.WorkspaceGrantSummary
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class GrantedFileEntry(
    val fileRef: String,
    val relativePath: String,
    val canonicalFile: File,
    val sizeBytes: Long,
    val sha256: String,
    val lineEnding: String,
    val hasUtf8Bom: Boolean,
    val endsWithNewline: Boolean,
    val baseExists: Boolean = true,
)

data class ExcludedFileNotice(
    val relativePath: String,
    val reasonCode: String,
)

data class WorkspaceGrantRecord(
    val grantId: String,
    val chatId: String,
    val rootAlias: String,
    val rootDirectory: File,
    val grantEpoch: Long,
    val workspaceRevision: Long,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val files: List<GrantedFileEntry>,
    val excluded: List<ExcludedFileNotice>,
    @Volatile var revoked: Boolean = false,
) {
    fun toSummary(nowMillis: Long = System.currentTimeMillis()): WorkspaceGrantSummary =
        WorkspaceGrantSummary(
            grantId = grantId,
            chatId = chatId,
            rootAlias = rootAlias,
            fileCount = files.size,
            totalBytes = files.sumOf { it.sizeBytes },
            excludedCount = excluded.size,
            grantEpoch = grantEpoch,
            workspaceRevision = workspaceRevision,
            valid = !revoked && nowMillis <= expiresAtMillis,
        )
}

/**
 * Owns device-private explicit workspace grants. Enforces hard file count/size caps,
 * rejects symlinks/path traversal/binary files/sensitive dotfiles (`.env`, `.git`, `.codex`, keys),
 * and binds every granted file to its baseline SHA-256 digest.
 */
class WorkspaceGrantStore(
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val grants = ConcurrentHashMap<String, WorkspaceGrantRecord>()

    fun createGrant(
        chatId: String,
        rootDirectory: File,
        rootAlias: String,
        selectedRelativePaths: List<String>,
        grantEpoch: Long,
        workspaceRevision: Long,
        ttlMillis: Long = DEFAULT_GRANT_TTL_MILLIS,
    ): WorkspaceGrantRecord {
        val canonicalRoot = rootDirectory.canonicalFile
        val rootPath = canonicalRoot.toPath()
        val accepted = mutableListOf<GrantedFileEntry>()
        val excluded = mutableListOf<ExcludedFileNotice>()
        var totalBytes = 0L

        for (rawRelative in selectedRelativePaths.distinct()) {
            val normalized = rawRelative.replace('\\', '/').trim()
            if (normalized.isEmpty() || normalized.contains("..") || normalized.startsWith("/") || normalized.contains(":")) {
                excluded += ExcludedFileNotice(rawRelative, "PATH_TRAVERSAL")
                continue
            }
            if (isSensitivePath(normalized)) {
                excluded += ExcludedFileNotice(normalized, "SENSITIVE_PATH_EXCLUDED")
                continue
            }
            val targetPath = rootPath.resolve(normalized)
            if (Files.isSymbolicLink(targetPath) || hasSymlinkSegment(rootPath, targetPath)) {
                excluded += ExcludedFileNotice(normalized, "SYMLINK_REJECTED")
                continue
            }
            val file = targetPath.toFile()
            val canonicalTarget = runCatching { file.canonicalFile }.getOrNull()
            if (canonicalTarget == null || !canonicalTarget.toPath().startsWith(rootPath) || !canonicalTarget.isFile) {
                excluded += ExcludedFileNotice(normalized, "OUTSIDE_ROOT_OR_MISSING")
                continue
            }
            if (accepted.size >= MAX_FILES) {
                excluded += ExcludedFileNotice(normalized, "FILE_COUNT_LIMIT")
                continue
            }
            val size = canonicalTarget.length()
            if (size > MAX_FILE_BYTES) {
                excluded += ExcludedFileNotice(normalized, "FILE_TOO_LARGE")
                continue
            }
            if (totalBytes + size > MAX_TOTAL_BYTES) {
                excluded += ExcludedFileNotice(normalized, "TOTAL_SIZE_LIMIT")
                continue
            }
            val bytes = runCatching { readRegular(canonicalTarget) }.getOrNull()
            if (bytes == null) {
                excluded += ExcludedFileNotice(normalized, "UNREADABLE")
                continue
            }
            if (looksBinary(bytes)) {
                excluded += ExcludedFileNotice(normalized, "BINARY_FILE_EXCLUDED")
                continue
            }
            val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
            val text = String(bytes, if (hasBom) 3 else 0, bytes.size - if (hasBom) 3 else 0, Charsets.UTF_8)
            val lineEnding = if (text.contains("\r\n")) "\r\n" else "\n"
            val endsWithNewline = text.endsWith("\n")
            totalBytes += size
            accepted += GrantedFileEntry(
                fileRef = "f_${accepted.size + 1}_${UUID.randomUUID().toString().take(8)}",
                relativePath = normalized,
                canonicalFile = canonicalTarget,
                sizeBytes = size,
                sha256 = sha256Hex(bytes),
                lineEnding = lineEnding,
                hasUtf8Bom = hasBom,
                endsWithNewline = endsWithNewline,
            )
        }

        val now = clockMillis()
        val record = WorkspaceGrantRecord(
            grantId = "wg_${UUID.randomUUID()}",
            chatId = chatId,
            rootAlias = rootAlias,
            rootDirectory = canonicalRoot,
            grantEpoch = grantEpoch,
            workspaceRevision = workspaceRevision,
            createdAtMillis = now,
            expiresAtMillis = now + ttlMillis,
            files = accepted,
            excluded = excluded,
        )
        grants[record.grantId] = record
        return record
    }

    /**
     * Creates a single-target write grant for either an existing file (verifying its frozen baseline
     * SHA-256) or a brand-new file creation intent without writing any placeholder or mutating
     * directories on disk.
     */
    fun createWriteGrant(
        chatId: String,
        rootDirectory: File,
        rootAlias: String,
        relativePath: String,
        grantEpoch: Long,
        workspaceRevision: Long,
        allowCreate: Boolean,
        expectedBaseDigest: String? = null,
        ttlMillis: Long = DEFAULT_GRANT_TTL_MILLIS,
    ): Result<WorkspaceGrantRecord> {
        val canonicalRoot = runCatching { rootDirectory.canonicalFile }.getOrElse {
            return Result.failure(IllegalStateException("ROOT_UNRESOLVABLE"))
        }
        val rootPath = canonicalRoot.toPath()
        if (!canonicalRoot.isDirectory || Files.isSymbolicLink(rootPath)) {
            return Result.failure(IllegalStateException("ROOT_INVALID"))
        }
        val normalized = relativePath.replace('\\', '/').trim()
        if (normalized.isEmpty() || normalized.contains("..") || normalized.startsWith("/") || normalized.contains(":")) {
            return Result.failure(IllegalArgumentException("PATH_TRAVERSAL"))
        }
        if (isSensitivePath(normalized)) {
            return Result.failure(SecurityException("SENSITIVE_PATH_EXCLUDED"))
        }
        val targetPath = rootPath.resolve(normalized).normalize()
        if (!targetPath.startsWith(rootPath) || targetPath == rootPath) {
            return Result.failure(IllegalArgumentException("OUTSIDE_ROOT"))
        }
        if (hasSymlinkSegment(rootPath, targetPath)) {
            return Result.failure(SecurityException("SYMLINK_REJECTED"))
        }

        val existsOnDisk = Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)
        val entry = if (existsOnDisk) {
            if (allowCreate && expectedBaseDigest == ABSENT_BASE_DIGEST) {
                return Result.failure(IllegalStateException("FILE_ALREADY_EXISTS"))
            }
            if (Files.isSymbolicLink(targetPath) || !Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                return Result.failure(IllegalStateException("TARGET_NOT_REGULAR_FILE"))
            }
            val canonicalTarget = runCatching { targetPath.toFile().canonicalFile }.getOrElse {
                return Result.failure(IllegalStateException("TARGET_UNRESOLVABLE"))
            }
            if (!canonicalTarget.toPath().startsWith(rootPath)) {
                return Result.failure(SecurityException("OUTSIDE_ROOT"))
            }
            val size = canonicalTarget.length()
            if (size > MAX_FILE_BYTES) {
                return Result.failure(IllegalArgumentException("FILE_TOO_LARGE"))
            }
            val bytes = runCatching { readRegular(canonicalTarget) }.getOrElse {
                return Result.failure(IllegalStateException("UNREADABLE"))
            }
            if (looksBinary(bytes)) {
                return Result.failure(IllegalArgumentException("BINARY_FILE_EXCLUDED"))
            }
            val actualDigest = sha256Hex(bytes)
            if (expectedBaseDigest != null && actualDigest != expectedBaseDigest) {
                return Result.failure(IllegalStateException("BASELINE_DIGEST_MISMATCH"))
            }
            val hasBom = hasUtf8Bom(bytes)
            val text = decodeUtf8Strict(bytes, stripBom = true).getOrElse {
                return Result.failure(IllegalArgumentException("INVALID_UTF8"))
            }
            GrantedFileEntry(
                fileRef = "f_1_${UUID.randomUUID().toString().take(8)}",
                relativePath = normalized,
                canonicalFile = canonicalTarget,
                sizeBytes = size,
                sha256 = actualDigest,
                lineEnding = if (text.contains("\r\n")) "\r\n" else "\n",
                hasUtf8Bom = hasBom,
                endsWithNewline = text.endsWith("\n"),
                baseExists = true,
            )
        } else {
            if (!allowCreate) {
                return Result.failure(IllegalStateException("FILE_NOT_FOUND"))
            }
            if (expectedBaseDigest != null && expectedBaseDigest != ABSENT_BASE_DIGEST) {
                return Result.failure(IllegalStateException("BASELINE_DIGEST_MISMATCH"))
            }
            // Verify nearest existing ancestor is a real directory inside root without symlinks.
            var ancestor = targetPath.parent
            while (ancestor != null && !Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
                if (ancestor == rootPath) break
                ancestor = ancestor.parent
            }
            if (ancestor == null || !ancestor.startsWith(rootPath) ||
                Files.isSymbolicLink(ancestor) || !Files.isDirectory(ancestor, LinkOption.NOFOLLOW_LINKS)
            ) {
                return Result.failure(SecurityException("PARENT_INVALID"))
            }
            val canonicalAncestor = runCatching { ancestor.toFile().canonicalFile }.getOrElse {
                return Result.failure(IllegalStateException("PARENT_UNRESOLVABLE"))
            }
            if (!canonicalAncestor.toPath().startsWith(rootPath)) {
                return Result.failure(SecurityException("OUTSIDE_ROOT"))
            }
            val remainingRelative = ancestor.relativize(targetPath)
            val resolvedFile = canonicalAncestor.toPath().resolve(remainingRelative).normalize().toFile()
            if (!resolvedFile.toPath().startsWith(rootPath)) {
                return Result.failure(SecurityException("OUTSIDE_ROOT"))
            }
            GrantedFileEntry(
                fileRef = "f_create_${UUID.randomUUID().toString().take(8)}",
                relativePath = normalized,
                canonicalFile = resolvedFile,
                sizeBytes = 0L,
                sha256 = ABSENT_BASE_DIGEST,
                lineEnding = "\n",
                hasUtf8Bom = false,
                endsWithNewline = false,
                baseExists = false,
            )
        }

        val now = clockMillis()
        val record = WorkspaceGrantRecord(
            grantId = "wg_${UUID.randomUUID()}",
            chatId = chatId,
            rootAlias = rootAlias,
            rootDirectory = canonicalRoot,
            grantEpoch = grantEpoch,
            workspaceRevision = workspaceRevision,
            createdAtMillis = now,
            expiresAtMillis = now + ttlMillis,
            files = listOf(entry),
            excluded = emptyList(),
        )
        grants[record.grantId] = record
        return Result.success(record)
    }

    fun getValidGrant(grantId: String): WorkspaceGrantRecord? {
        val record = grants[grantId] ?: return null
        if (record.revoked || clockMillis() > record.expiresAtMillis) return null
        return record
    }

    fun revokeGrant(grantId: String) {
        grants[grantId]?.revoked = true
    }

    fun revokeAllForChat(chatId: String) {
        grants.values.filter { it.chatId == chatId }.forEach { it.revoked = true }
    }

    private fun hasSymlinkSegment(rootPath: java.nio.file.Path, targetPath: java.nio.file.Path): Boolean {
        var current: java.nio.file.Path? = targetPath
        while (current != null && current != rootPath) {
            if (Files.isSymbolicLink(current)) return true
            current = current.parent
        }
        return Files.isSymbolicLink(rootPath)
    }

    companion object {
        const val MAX_FILES = 100
        const val MAX_FILE_BYTES = 1L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 10L * 1024 * 1024
        const val DEFAULT_GRANT_TTL_MILLIS = 60L * 60 * 1000L
        const val ABSENT_BASE_DIGEST = "ABSENT"

        private val forbiddenSegments = setOf(
            ".git", ".codex", ".ssh", ".gnupg", ".aws", ".gradle", "build", "node_modules", ".venv",
        )
        private val forbiddenFileNames = setOf(
            "local.properties", "keystore.jks", "auth.json", "id_rsa", "id_ed25519",
        )
        private val forbiddenExtensions = setOf(
            ".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".kdbx", ".env",
        )

        fun isSensitivePath(normalizedRelativePath: String): Boolean {
            val segments = normalizedRelativePath.split('/').filter { it.isNotEmpty() }
            if (segments.any { it.lowercase() in forbiddenSegments }) return true
            val fileName = segments.lastOrNull()?.lowercase().orEmpty()
            if (fileName == ".env" || fileName.startsWith(".env.") || fileName in forbiddenFileNames) return true
            if (forbiddenExtensions.any { fileName.endsWith(it) }) return true
            return false
        }

        fun looksBinary(bytes: ByteArray): Boolean {
            val sampleLen = minOf(bytes.size, 8192)
            for (i in 0 until sampleLen) {
                if (bytes[i] == 0.toByte()) return true
            }
            return false
        }

        /** Check the canonical path on every use. A grant never authorizes a replacement symlink. */
        fun readRegular(file: File): ByteArray {
            require(file.canonicalFile == file && Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
            val size = file.length()
            require(size in 0..MAX_FILE_BYTES)
            val bytes = ByteArray(size.toInt())
            java.io.DataInputStream(Files.newInputStream(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)).use {
                it.readFully(bytes)
                check(it.read() == -1)
            }
            return bytes
        }

        fun hasUtf8Bom(bytes: ByteArray): Boolean =
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()

        fun decodeUtf8Strict(bytes: ByteArray, stripBom: Boolean = false): Result<String> = runCatching {
            val offset = if (stripBom && hasUtf8Bom(bytes)) 3 else 0
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            decoder.decode(java.nio.ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
