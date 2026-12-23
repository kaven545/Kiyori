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
import java.nio.file.StandardOpenOption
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
    private val targetLocks = ConcurrentHashMap<String, Mutex>()
    private val opJournal = ConcurrentHashMap<String, Pair<String, ArtifactExportOutcome>>()

    private fun lockFor(key: String): Mutex = targetLocks.computeIfAbsent(key) { Mutex() }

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

        // 1. Idempotency check BEFORE touching disk (B07-05)
        opJournal[opKey]?.let { (recordedDigest, recordedOutcome) ->
            return if (recordedDigest == argsDigest) {
                recordedOutcome
            } else {
                ArtifactExportOutcome.IdempotencyConflict(request.operationId)
            }
        }
        runtimeSupportDao?.getOperation(opKey)?.let { persisted ->
            if (persisted.argsDigest != argsDigest) {
                return ArtifactExportOutcome.IdempotencyConflict(request.operationId)
            }
        }

        // 2. Verify scoped artifact ownership (B07-10: never leaks existence across chats)
        val (handle, sourceStream) = artifactIndex.openControlledStream(chatId, request.artifactId)
            ?: return ArtifactExportOutcome.AccessDenied(
                code = "ARTIFACT_NOT_FOUND",
                safeMessage = "找不到当前对话已授权的产物。",
            )

        // 3. Resolve & authorize workspace destination
        val requiredAction = when (request.mode) {
            ArtifactExportMode.REPLACE_IF_MATCH -> WorkspacePermissionAction.REPLACE
            ArtifactExportMode.CREATE_ONLY, ArtifactExportMode.AUTO_RENAME -> WorkspacePermissionAction.CREATE
        }
        val resolved = sourceStream.use {
            accessResolver.resolve(
                subjectRef = subjectRef,
                chatId = chatId,
                rootKey = request.rootId,
                environmentKey = environmentKey,
                rawRelativePath = request.path,
                action = requiredAction,
                grant = grant,
            )
        }
        val localTarget = when (resolved) {
            is ResolvedWorkspaceTarget.Denied -> return ArtifactExportOutcome.AccessDenied(resolved.code, resolved.safeMessage)
            is ResolvedWorkspaceTarget.LocalFile -> resolved
            is ResolvedWorkspaceTarget.SafHandle ->
                return ArtifactExportOutcome.Failed("SAF_EXPORT_REQUIRES_RESOLVER", "SAF 目录导出需经系统文档流完成。")
            is ResolvedWorkspaceTarget.RemoteHandle ->
                return ArtifactExportOutcome.Failed("REMOTE_EXPORT_UNSUPPORTED", "当前版本不支持向远程主机自动导出。")
        }

        val lockKey = "${localTarget.rootKey}|${localTarget.relativePath}"
        return lockFor(lockKey).withLock {
            // Double-check idempotency inside lock
            opJournal[opKey]?.let { (recordedDigest, recordedOutcome) ->
                return@withLock if (recordedDigest == argsDigest) {
                    recordedOutcome
                } else {
                    ArtifactExportOutcome.IdempotencyConflict(request.operationId)
                }
            }

            // Record durable INTENT in runtime_operations
            val now = clockMillis()
            runtimeSupportDao?.insertOperationIgnoring(
                RuntimeOperationEntity(
                    opKey = opKey,
                    scopeRef = "chat:$chatId",
                    turnKey = turnKey,
                    kind = "ARTIFACT_EXPORT",
                    argsDigest = argsDigest,
                    stage = "INTENT",
                    payloadRef = handle.artifactId,
                    revision = 1L,
                    attempts = 1,
                    updatedAt = now,
                ),
            )

            val destFile = localTarget.file
            destFile.parentFile?.mkdirs()

            // Handle existing file according to mode
            var effectiveRelPath = localTarget.relativePath
            var effectiveFile = destFile
            var wasAutoRenamed = false

            if (effectiveFile.exists()) {
                when (request.mode) {
                    ArtifactExportMode.CREATE_ONLY -> {
                        val suggestion = suggestAlternativeRelativePath(effectiveRelPath, effectiveFile.parentFile!!)
                        return@withLock ArtifactExportOutcome.TargetExists(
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
                            ?: return@withLock ArtifactExportOutcome.TargetChanged("条件覆盖必须提供目标原文件摘要。")
                        val actualTargetDigest = computeFileSha256(effectiveFile)
                        if (!actualTargetDigest.equals(expected, ignoreCase = true)) {
                            return@withLock ArtifactExportOutcome.TargetChanged()
                        }
                    }
                }
            }

            // Stream raw bytes with constant 64 KiB buffer -> temp file -> verify -> atomic publish
            val (_, freshStream) = artifactIndex.openControlledStream(chatId, request.artifactId)
                ?: return@withLock ArtifactExportOutcome.SourceChanged()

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
                    return@withLock ArtifactExportOutcome.SourceChanged()
                }

                // Publish atomically: CREATE_ONLY/AUTO_RENAME refuse clobbering a racing file!
                if (request.mode == ArtifactExportMode.REPLACE_IF_MATCH) {
                    Files.move(
                        tmpFile.toPath(),
                        effectiveFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } else {
                    try {
                        // Exclusive link/create prevents clobbering concurrent creator
                        Files.newByteChannel(
                            effectiveFile.toPath(),
                            StandardOpenOption.CREATE_NEW,
                            StandardOpenOption.WRITE,
                        ).close()
                        Files.move(
                            tmpFile.toPath(),
                            effectiveFile.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                    } catch (_: FileAlreadyExistsException) {
                        val suggestion = suggestAlternativeRelativePath(effectiveRelPath, effectiveFile.parentFile!!)
                        return@withLock ArtifactExportOutcome.TargetExists(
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
                runtimeSupportDao?.advanceOperationCas(
                    opKey = opKey,
                    expectedRevision = 1L,
                    nextStage = "DONE",
                    payloadRef = receiptId,
                    attemptDelta = 0,
                    nextCheckAt = null,
                    updatedAt = clockMillis(),
                )

                val outcome = ArtifactExportOutcome.Exported(
                    receiptId = receiptId,
                    rootKey = localTarget.rootKey,
                    relativePath = effectiveRelPath,
                    sizeBytes = readbackSize,
                    sha256 = readbackSha,
                    verifiedReadback = verified,
                    wasAutoRenamed = wasAutoRenamed,
                )
                opJournal[opKey] = argsDigest to outcome
                outcome
            } catch (t: Throwable) {
                ArtifactExportOutcome.Failed("EXPORT_IO_FAILED", "保存文件失败，聊天原图已保留，可重试保存。")
            } finally {
                runCatching { Files.deleteIfExists(tmpFile.toPath()) }
            }
        }
    }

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
