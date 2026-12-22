package com.kiyori.data.engines

import com.kiyori.capability.engines.FileRead
import com.kiyori.capability.engines.WorkspaceMutationOutcome
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shared low-level file mutation coordinator enforcing per-file serialization,
 * typed [FileRead] classification, baseline SHA-256 verification, atomic temp+fsync+move
 * replacement, exclusive creation (`CREATE_NEW`), readback verification, and safe deletion.
 *
 * Manual user edits verify user-initiated target authorization while Agent writes continue
 * to verify workspace grants and approvals; the two authorization domains never cross-grant.
 */
object WorkspaceMutationCoordinator {
    private val fileLocks = ConcurrentHashMap<String, Mutex>()

    fun lockFor(file: File): Mutex {
        val key = runCatching { file.canonicalFile.absolutePath }.getOrElse { file.absolutePath }
        return fileLocks.computeIfAbsent(key) { Mutex() }
    }

    /**
     * Reads a regular local file into a typed [FileRead] without collapsing read errors,
     * binary payloads, or oversized files into empty strings.
     */
    suspend fun readLocalFileTyped(
        file: File,
        maxBytes: Long = WorkspaceGrantStore.MAX_FILE_BYTES,
        expectAbsent: Boolean = false,
    ): FileRead = withContext(Dispatchers.IO) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return@withContext if (expectAbsent) FileRead.ExpectedAbsent else FileRead.Unavailable("FILE_NOT_FOUND")
        }
        if (Files.isSymbolicLink(path)) {
            return@withContext FileRead.Unavailable("SYMLINK_BLOCKED")
        }
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            return@withContext FileRead.Unavailable("NOT_REGULAR_FILE")
        }
        val size = runCatching { Files.size(path) }.getOrElse {
            return@withContext FileRead.Unavailable("STAT_FAILED")
        }
        if (size > maxBytes) {
            return@withContext FileRead.TooLarge
        }
        val bytes = runCatching { Files.readAllBytes(path) }.getOrElse {
            return@withContext FileRead.Unavailable("READ_IO_FAILED")
        }
        if (bytes.size.toLong() > maxBytes) {
            return@withContext FileRead.TooLarge
        }
        if (WorkspaceGrantStore.looksBinary(bytes)) {
            return@withContext FileRead.Binary
        }
        val hasBom = WorkspaceGrantStore.hasUtf8Bom(bytes)
        val decoded = WorkspaceGrantStore.decodeUtf8Strict(bytes, stripBom = true).getOrElse {
            return@withContext FileRead.Unavailable("INVALID_UTF8")
        }
        val lineEnding = if (decoded.contains("\r\n")) "\r\n" else "\n"
        val endsWithNewline = decoded.endsWith("\n")
        FileRead.Text(
            value = decoded,
            digest = WorkspaceGrantStore.sha256Hex(bytes),
            complete = true,
            byteLength = bytes.size.toLong(),
            hasUtf8Bom = hasBom,
            lineEnding = lineEnding,
            endsWithNewline = endsWithNewline,
        )
    }

    /**
     * Performs a baseline-checked manual user overwrite of a local text file while preserving
     * UTF-8 BOM, CRLF/LF convention, and trailing newline semantics unless explicitly changed.
     */
    suspend fun writeVerifiedManualEdit(
        targetFile: File,
        expectedBaseDigest: String,
        newText: String,
        preserveBom: Boolean,
        lineEnding: String = "\n",
        maxBytes: Long = WorkspaceGrantStore.MAX_FILE_BYTES,
    ): WorkspaceMutationOutcome = withContext(Dispatchers.IO) {
        val mutex = lockFor(targetFile)
        mutex.withLock {
            val targetPath = targetFile.toPath()
            if (Files.isSymbolicLink(targetPath)) {
                return@withLock WorkspaceMutationOutcome.Rejected("SYMLINK_BLOCKED")
            }
            if (!Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                return@withLock WorkspaceMutationOutcome.Conflict("FILE_MISSING_OR_REPLACED")
            }
            val currentBytes = runCatching { Files.readAllBytes(targetPath) }.getOrElse {
                return@withLock WorkspaceMutationOutcome.Conflict("DISK_UNREADABLE")
            }
            val currentDigest = WorkspaceGrantStore.sha256Hex(currentBytes)
            if (currentDigest != expectedBaseDigest) {
                return@withLock WorkspaceMutationOutcome.Conflict("FILE_MODIFIED_EXTERNALLY")
            }
            val cleaned = newText.removePrefix("\uFEFF")
            val normalized = if (lineEnding == "\r\n") {
                cleaned.replace("\r\n", "\n").replace("\n", "\r\n")
            } else {
                cleaned.replace("\r\n", "\n")
            }
            val bodyBytes = normalized.toByteArray(Charsets.UTF_8)
            val targetBytes = if (preserveBom) {
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bodyBytes
            } else {
                bodyBytes
            }
            if (targetBytes.size > maxBytes) {
                return@withLock WorkspaceMutationOutcome.Rejected("FILE_TOO_LARGE")
            }
            val targetDigest = WorkspaceGrantStore.sha256Hex(targetBytes)
            val parent = targetFile.canonicalFile.parentFile
                ?: return@withLock WorkspaceMutationOutcome.Rejected("NO_PARENT_DIR")
            val tmp = try {
                File.createTempFile(".kiyori_edit_", ".tmp", parent)
            } catch (_: Exception) {
                return@withLock WorkspaceMutationOutcome.Conflict("TEMP_FILE_CREATE_FAILED")
            }
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(targetBytes)
                    out.fd.sync()
                }
                // Re-verify baseline right before atomic move.
                val preMoveDigest = runCatching {
                    WorkspaceGrantStore.sha256Hex(Files.readAllBytes(targetPath))
                }.getOrNull() ?: return@withLock WorkspaceMutationOutcome.Conflict("DISK_UNREADABLE")
                if (preMoveDigest != expectedBaseDigest) {
                    return@withLock WorkspaceMutationOutcome.Conflict("FILE_MODIFIED_EXTERNALLY")
                }
                moveTempOverTarget(tmp.toPath(), targetPath)
            } catch (_: Exception) {
                return@withLock WorkspaceMutationOutcome.Conflict("WRITEBACK_IO_ERROR")
            } finally {
                tmp.delete()
            }
            val readbackBytes = runCatching { Files.readAllBytes(targetPath) }.getOrNull()
                ?: return@withLock WorkspaceMutationOutcome.Uncertain("POST_WRITE_READBACK_UNAVAILABLE")
            val readbackDigest = WorkspaceGrantStore.sha256Hex(readbackBytes)
            if (readbackDigest != targetDigest) {
                return@withLock WorkspaceMutationOutcome.Conflict("POST_WRITE_DIGEST_MISMATCH")
            }
            WorkspaceMutationOutcome.Applied(
                verifiedDigest = readbackDigest,
                sizeBytes = readbackBytes.size.toLong(),
                fileGeneration = targetFile.lastModified(),
            )
        }
    }

    /**
     * Deletes a local workspace file under the same per-file mutex after verifying root containment,
     * non-symlink identity, and frozen baseline digest.
     */
    suspend fun deleteVerifiedLocalFile(
        rootDirectory: File,
        targetFile: File,
        expectedBaseDigest: String,
    ): WorkspaceMutationOutcome = withContext(Dispatchers.IO) {
        val mutex = lockFor(targetFile)
        mutex.withLock {
            val rootPath = runCatching { rootDirectory.canonicalFile.toPath() }.getOrElse {
                return@withLock WorkspaceMutationOutcome.Rejected("ROOT_UNAVAILABLE")
            }
            val targetPath = targetFile.toPath().normalize()
            if (!targetPath.startsWith(rootPath) || targetPath == rootPath) {
                return@withLock WorkspaceMutationOutcome.Rejected("PATH_OUTSIDE_ROOT")
            }
            if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                return@withLock WorkspaceMutationOutcome.Conflict("FILE_ALREADY_DELETED")
            }
            if (Files.isSymbolicLink(targetPath) || !Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                return@withLock WorkspaceMutationOutcome.Rejected("SYMLINK_OR_NOT_REGULAR_FILE")
            }
            val currentBytes = runCatching { Files.readAllBytes(targetPath) }.getOrElse {
                return@withLock WorkspaceMutationOutcome.Conflict("DISK_UNREADABLE")
            }
            val currentDigest = WorkspaceGrantStore.sha256Hex(currentBytes)
            if (currentDigest != expectedBaseDigest) {
                return@withLock WorkspaceMutationOutcome.Conflict("FILE_MODIFIED_EXTERNALLY")
            }
            try {
                Files.delete(targetPath)
            } catch (_: Exception) {
                return@withLock WorkspaceMutationOutcome.Conflict("DELETE_IO_FAILED")
            }
            if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                return@withLock WorkspaceMutationOutcome.Uncertain("POST_DELETE_STILL_EXISTS")
            }
            WorkspaceMutationOutcome.Applied(
                verifiedDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
                sizeBytes = 0L,
                fileGeneration = System.currentTimeMillis(),
            )
        }
    }

    /**
     * Exclusive file creation without ever overwriting an existing target.
     */
    fun createExclusiveFile(
        rootPath: Path,
        targetPath: Path,
        content: ByteArray,
    ): Boolean {
        val normalized = targetPath.normalize()
        if (!normalized.startsWith(rootPath) || normalized == rootPath) {
            throw SecurityException("OUTSIDE_ROOT")
        }
        val parentPath = requireNotNull(normalized.parent)
        ensureSafeDirectories(rootPath, parentPath)
        val canonicalParent = parentPath.toFile().canonicalFile.toPath()
        if (!canonicalParent.startsWith(rootPath) || Files.isSymbolicLink(canonicalParent)) {
            throw SecurityException("PARENT_SYMLINK_VIOLATION")
        }
        val finalTarget = canonicalParent.resolve(normalized.fileName)
        if (Files.exists(finalTarget, LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(finalTarget.toString())
        }
        val tmp = File.createTempFile(".kiyori_create_", ".tmp", canonicalParent.toFile())
        try {
            FileOutputStream(tmp).use { out ->
                out.write(content)
                out.fd.sync()
            }
            try {
                Files.createLink(finalTarget, tmp.toPath())
                return true
            } catch (exists: FileAlreadyExistsException) {
                throw exists
            } catch (_: UnsupportedOperationException) {
                // FUSE/SDCardFS fallback to CREATE_NEW below.
            } catch (_: java.io.IOException) {
                if (Files.exists(finalTarget, LinkOption.NOFOLLOW_LINKS)) {
                    throw FileAlreadyExistsException(finalTarget.toString())
                }
            }
            FileChannel.open(
                finalTarget,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE,
            ).use { ch ->
                val buf = ByteBuffer.wrap(content)
                while (buf.hasRemaining()) {
                    ch.write(buf)
                }
                ch.force(true)
            }
            return true
        } finally {
            tmp.delete()
        }
    }

    fun ensureSafeDirectories(rootPath: Path, targetDir: Path) {
        if (targetDir == rootPath) return
        val rel = rootPath.relativize(targetDir)
        var current = rootPath
        for (i in 0 until rel.nameCount) {
            val segment = rel.getName(i).toString()
            if (WorkspaceGrantStore.isSensitivePath(segment)) {
                throw SecurityException("SENSITIVE_SEGMENT")
            }
            current = current.resolve(segment)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw SecurityException("SYMLINK_OR_FILE_SEGMENT")
                }
            } else {
                Files.createDirectory(current)
            }
        }
    }

    fun moveTempOverTarget(tmpPath: Path, targetPath: Path) {
        try {
            Files.move(
                tmpPath,
                targetPath,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(
                tmpPath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }
}
