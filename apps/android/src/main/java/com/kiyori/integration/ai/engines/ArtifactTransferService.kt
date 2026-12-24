package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.ArtifactExportMode
import com.kiyori.capability.engines.ArtifactExportOutcome
import com.kiyori.capability.engines.ArtifactExportRequest
import com.kiyori.capability.engines.WorkspaceAccessGrant
import com.kiyori.capability.engines.WorkspacePermissionAction
import com.kiyori.data.engines.ArtifactIndex
import com.kiyori.data.engines.RuntimeOperationEntity
import com.kiyori.data.engines.RuntimeSupportDao
import com.kiyori.platform.storage.ResolvedWorkspaceTarget
import com.kiyori.platform.storage.WorkspaceAccessResolver
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Controlled streaming artifact export service (Chapter 06.2 / F09 / B07-03..B07-09).
 *
 * Solves the 1.2M-char Data URL problem completely:
 * - Models submit ONLY a tiny `{artifactId, rootId, path, mode, operationId}` request.
 * - Host streams raw original bytes with a constant 64 KiB buffer (NO Base64, NO re-encoding,
 *   preserving transparent PNG bit-for-bit!).
 * - Enforces internal idempotency keyed by `(subjectRef, operationId)` + canonical `argsDigest`:
 *   identical replays return the exact prior outcome (`publishCount == 1`); mismatched params
 *   return [ArtifactExportOutcome.IdempotencyConflict] with zero writes (B07-05).
 * - Default [ArtifactExportMode.CREATE_ONLY] refuses overwriting existing files and suggests an
 *   unused numbered copy name (`generated-test (1).png`) leaving both original and user file intact (B07-04).
 * - [ArtifactExportMode.REPLACE_IF_MATCH] requires explicit `REPLACE` permission and verifies
 *   target SHA-256 before atomic replacement.
 * - Readback verifies published target SHA-256 and byte count match source original.
 */
class ArtifactTransferService(
    private val artifactIndex: ArtifactIndex,
    private val accessResolver: WorkspaceAccessResolver,
    private val runtimeSupportDao: RuntimeSupportDao? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    // Serialize identical operation IDs even when the second request names a
    // different target. Directory locks also cover competing auto-rename choices.
    private val operations = Array(64) { Mutex() }
    private val directories = Array(64) { Mutex() }
    private fun Array<Mutex>.forKey(key: String) = this[Math.floorMod(key.hashCode(), size)]
    private val opJournal = ConcurrentHashMap<String, Pair<String, ArtifactExportOutcome.Exported>>()

    private suspend fun withExportLocks(
        key: String, directory: String, block: suspend () -> ArtifactExportOutcome,
    ) = operations.forKey(key).withLock { directories.forKey(directory).withLock { block() } }

    suspend fun exportToWorkspace(
        subjectRef: String,
        chatId: String,
        turnKey: String,
        environmentKey: String,
        request: ArtifactExportRequest,
        grant: WorkspaceAccessGrant?,
    ): ArtifactExportOutcome {
        val opKey = "export:$subjectRef:${request.operationId}"
        val argsDigest = computeArgsDigest(request)

        // Replays still require the current chat's artifact and a live workspace grant.
        val handle = artifactIndex.getForChat(chatId, request.artifactId)
            ?: return ArtifactExportOutcome.AccessDenied(
                code = "ARTIFACT_NOT_FOUND",
                safeMessage = "找不到当前对话已授权的产物。",
            )
        val requiredAction = when (request.mode) {
            ArtifactExportMode.REPLACE_IF_MATCH -> WorkspacePermissionAction.REPLACE
            ArtifactExportMode.CREATE_ONLY, ArtifactExportMode.AUTO_RENAME -> WorkspacePermissionAction.CREATE
        }
        fun resolve(path: String) = accessResolver.resolve(
            subjectRef = subjectRef,
            chatId = chatId,
            rootKey = request.rootId,
            environmentKey = environmentKey,
            rawRelativePath = path,
            action = requiredAction,
            grant = grant,
        )
        val resolved = resolve(request.path)
        val localTarget = when (resolved) {
            is ResolvedWorkspaceTarget.Denied -> return ArtifactExportOutcome.AccessDenied(resolved.code, resolved.safeMessage)
            is ResolvedWorkspaceTarget.LocalFile -> resolved
            is ResolvedWorkspaceTarget.SafHandle ->
                return ArtifactExportOutcome.Failed("SAF_EXPORT_REQUIRES_RESOLVER", "SAF 目录导出需经系统文档流完成。")
            is ResolvedWorkspaceTarget.RemoteHandle ->
                return ArtifactExportOutcome.Failed("REMOTE_EXPORT_UNSUPPORTED", "当前版本不支持向远程主机自动导出。")
        }

        return withExportLocks(opKey, localTarget.file.parent.orEmpty()) {
            opJournal[opKey]?.let { (digest, outcome) ->
                if (digest != argsDigest) return@withExportLocks ArtifactExportOutcome.IdempotencyConflict(request.operationId)
                val previous = resolve(outcome.relativePath) as? ResolvedWorkspaceTarget.LocalFile
                return@withExportLocks if (previous != null && matchesDigest(previous.file, handle.sha256)) outcome
                else unverified()
            }
            runtimeSupportDao?.getOperation(opKey)?.let { persisted ->
                if (persisted.scopeRef != "chat:$chatId" || persisted.argsDigest != argsDigest) {
                    return@withExportLocks ArtifactExportOutcome.IdempotencyConflict(request.operationId)
                }
                // Never repeat a prior publication after process death (especially auto_rename).
                val link = runtimeSupportDao.getLinksForArtifact(handle.artifactId).singleOrNull {
                    persisted.stage == "DONE" && it.receiptId == persisted.payloadRef &&
                        it.actionKey == request.operationId && it.relation == "EXPORTED_TO" && it.state == "PUBLISHED"
                }
                val ref = link?.targetRef
                if (ref != null && ref.startsWith("${localTarget.rootKey}:") && link.receiptId != null) {
                    val relative = ref.substringAfter(':')
                    val previous = resolve(relative) as? ResolvedWorkspaceTarget.LocalFile
                    if (previous != null && matchesDigest(previous.file, handle.sha256)) {
                        return@withExportLocks ArtifactExportOutcome.Exported(
                            link.receiptId, previous.rootKey, previous.relativePath, handle.byteCount,
                            handle.sha256, true, previous.relativePath != localTarget.relativePath,
                        )
                    }
                }
                return@withExportLocks unverified()
            }
            val now = clockMillis()

            val destFile = localTarget.file
            if (request.mode == ArtifactExportMode.REPLACE_IF_MATCH && !destFile.isFile) {
                return@withExportLocks ArtifactExportOutcome.TargetChanged()
            }

            // Handle existing file according to mode
            var effectiveRelPath = localTarget.relativePath
            var effectiveFile = destFile
            var wasAutoRenamed = false

            if (effectiveFile.exists()) {
                when (request.mode) {
                    ArtifactExportMode.CREATE_ONLY -> {
                        val suggestion = suggestAlternativeRelativePath(effectiveRelPath, effectiveFile.parentFile!!)
                        return@withExportLocks ArtifactExportOutcome.TargetExists(
                            rootKey = localTarget.rootKey,
                            relativePath = effectiveRelPath,
                            suggestedAlternativePath = suggestion,
                        )
                    }

                    ArtifactExportMode.AUTO_RENAME -> {
                        effectiveRelPath = suggestAlternativeRelativePath(effectiveRelPath, effectiveFile.parentFile!!)
                        effectiveFile = File(effectiveFile.parentFile, effectiveRelPath.substringAfterLast('/'))
                        wasAutoRenamed = true
                    }

                    ArtifactExportMode.REPLACE_IF_MATCH -> {
                        val expected = request.expectedTargetDigest?.takeIf { it.isNotBlank() }
                            ?: return@withExportLocks ArtifactExportOutcome.TargetChanged("条件覆盖必须提供目标原文件摘要。")
                        if (!matchesDigest(effectiveFile, expected)) {
                            return@withExportLocks ArtifactExportOutcome.TargetChanged()
                        }
                    }
                }
            }

            if ((resolve(effectiveRelPath) as? ResolvedWorkspaceTarget.LocalFile)?.file != effectiveFile) {
                return@withExportLocks ArtifactExportOutcome.TargetChanged()
            }
            effectiveFile.parentFile?.mkdirs()
            val (_, freshStream) = artifactIndex.openControlledStream(chatId, request.artifactId)
                ?: return@withExportLocks ArtifactExportOutcome.SourceChanged()

            val tmpFile = File(effectiveFile.parentFile, ".kiyori-export-${UUID.randomUUID()}.tmp")
            try {
                val copyDigest = MessageDigest.getInstance("SHA-256")
                var copiedBytes = 0L
                freshStream.use { input ->
                    FileOutputStream(tmpFile).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        DigestInputStream(input, copyDigest).use { dis ->
                            while (true) {
                                val n = dis.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                                copiedBytes += n
                            }
                        }
                        fos.fd.sync()
                    }
                }
                val copiedSha = copyDigest.digest().joinToString("") { "%02x".format(it) }
                if (copiedBytes != handle.byteCount || !copiedSha.equals(handle.sha256, ignoreCase = true)) {
                    return@withExportLocks ArtifactExportOutcome.SourceChanged()
                }

                // Check the actual destination again after streaming. A missing
                // conditional target must never silently become a new file.
                if ((resolve(effectiveRelPath) as? ResolvedWorkspaceTarget.LocalFile)?.file != effectiveFile ||
                    (request.mode == ArtifactExportMode.REPLACE_IF_MATCH &&
                        !matchesDigest(effectiveFile, request.expectedTargetDigest.orEmpty()))
                ) return@withExportLocks ArtifactExportOutcome.TargetChanged()
                val inserted = runtimeSupportDao?.insertOperationIgnoring(
                    RuntimeOperationEntity(
                        opKey = opKey, scopeRef = "chat:$chatId", turnKey = turnKey, kind = "ARTIFACT_EXPORT",
                        argsDigest = argsDigest, stage = "INTENT", payloadRef = handle.artifactId,
                        revision = 1L, attempts = 1, updatedAt = now,
                    ),
                )
                if (inserted == -1L) return@withExportLocks unverified()
                if (request.mode == ArtifactExportMode.REPLACE_IF_MATCH) {
                    Files.move(tmpFile.toPath(), effectiveFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } else {
                    try {
                        // No empty placeholder and no permission to replace a competing creator.
                        Files.move(tmpFile.toPath(), effectiveFile.toPath())
                    } catch (_: FileAlreadyExistsException) {
                        val suggestion = suggestAlternativeRelativePath(effectiveRelPath, effectiveFile.parentFile!!)
                        return@withExportLocks ArtifactExportOutcome.TargetExists(
                            rootKey = localTarget.rootKey,
                            relativePath = effectiveRelPath,
                            suggestedAlternativePath = suggestion,
                        )
                    }
                }

                // Readback verify published bytes bit-for-bit
                val readbackSha = computeFileSha256(effectiveFile)
                val readbackSize = effectiveFile.length()
                val verified = readbackSize == handle.byteCount && readbackSha.equals(handle.sha256, ignoreCase = true)

                val receiptId = "exp_${UUID.randomUUID().toString().take(12)}"
                artifactIndex.recordLink(
                    artifactId = handle.artifactId,
                    targetTurnKey = turnKey,
                    actionKey = request.operationId,
                    relation = "EXPORTED_TO",
                    receiptId = receiptId,
                    targetRef = "${localTarget.rootKey}:$effectiveRelPath",
                    state = if (verified) "PUBLISHED" else "UNVERIFIED",
                )
                val advanced = runtimeSupportDao?.advanceOperationCas(
                    opKey = opKey,
                    expectedRevision = 1L,
                    nextStage = if (verified) "DONE" else "UNKNOWN",
                    payloadRef = receiptId,
                    attemptDelta = 0,
                    nextCheckAt = null,
                    updatedAt = clockMillis(),
                )
                if (!verified || advanced == 0) return@withExportLocks unverified()

                val outcome = ArtifactExportOutcome.Exported(
                    receiptId = receiptId,
                    rootKey = localTarget.rootKey,
                    relativePath = effectiveRelPath,
                    sizeBytes = readbackSize,
                    sha256 = readbackSha,
                    verifiedReadback = verified,
                    wasAutoRenamed = wasAutoRenamed,
                )
                if (runtimeSupportDao == null) opJournal[opKey] = argsDigest to outcome
                outcome
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                unverified()
            } finally {
                runCatching { Files.deleteIfExists(tmpFile.toPath()) }
            }
        }
    }

    private fun unverified() = ArtifactExportOutcome.Failed(
        "EXPORT_UNVERIFIED", "无法确认保存结果，请先核对目标文件。",
    )

    private fun matchesDigest(file: File, digest: String) = runCatching {
        Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
            computeFileSha256(file).equals(digest, ignoreCase = true)
    }.getOrDefault(false)

    private fun suggestAlternativeRelativePath(relPath: String, parentDir: File): String {
        val dirPrefix = relPath.substringBeforeLast('/', missingDelimiterValue = "")
        val fileName = relPath.substringAfterLast('/')
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        for (i in 1..999) {
            val candidateName = "$stem ($i)$ext"
            if (!File(parentDir, candidateName).exists()) {
                return if (dirPrefix.isEmpty()) candidateName else "$dirPrefix/$candidateName"
            }
        }
        val fallback = "${stem}_${UUID.randomUUID().toString().take(6)}$ext"
        return if (dirPrefix.isEmpty()) fallback else "$dirPrefix/$fallback"
    }

    private fun computeFileSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun computeArgsDigest(req: ArtifactExportRequest): String {
        val canonical = "${req.artifactId}|${req.rootId}|${req.path}|${req.mode.wireValue}|${req.expectedTargetDigest.orEmpty()}"
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
