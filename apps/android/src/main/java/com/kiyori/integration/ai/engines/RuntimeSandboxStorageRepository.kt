package com.kiyori.integration.ai.engines

import android.content.Context
import android.os.ParcelFileDescriptor
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeProfiles
import com.kiyori.engine.ipc.SandboxCleanupResult
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.engine.ipc.SandboxStorageSnapshot
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.platform.engines.antigravity.AntigravityRuntimeConnector
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

enum class SandboxStorageAvailability {
    READY,
    NOT_INSTALLED,
    UPGRADE_REQUIRED,
    UNAVAILABLE,
}

data class RuntimeSandboxOverview(
    val engineId: EngineId,
    val displayName: String,
    val availability: SandboxStorageAvailability,
    val snapshot: SandboxStorageSnapshot? = null,
    val statusDetail: String? = null,
)

data class SandboxFileExportReceipt(
    val engineId: EngineId,
    val savedPath: String,
    val displayName: String,
    val sizeBytes: Long,
    val sha256: String,
)

/**
 * Sole host owner for inspecting, rescuing (exporting to Android workspace), and cleaning isolated
 * companion runtime sandbox directories across Codex and Antigravity.
 *
 * Never bypasses Android UID boundaries and never exposes companion credentials.
 */
class RuntimeSandboxStorageRepository(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val codexConnector = RuntimeConnector(appContext)
    private val antigravityConnector = AntigravityRuntimeConnector(appContext)

    suspend fun inspectAll(): List<RuntimeSandboxOverview> = coroutineScope {
        val codex = async(Dispatchers.IO) { inspect(EngineId.CODEX) }
        val antigravity = async(Dispatchers.IO) { inspect(EngineId.ANTIGRAVITY) }
        listOf(codex.await(), antigravity.await())
    }

    suspend fun inspect(engineId: EngineId): RuntimeSandboxOverview = withContext(Dispatchers.IO) {
        val profile = RuntimeProfiles.forEngine(engineId)
        when (engineId) {
            EngineId.CODEX -> inspectCodex(profile.displayName)
            EngineId.ANTIGRAVITY -> inspectAntigravity(profile.displayName)
            else -> RuntimeSandboxOverview(
                engineId = engineId,
                displayName = profile.displayName,
                availability = SandboxStorageAvailability.UNAVAILABLE,
                statusDetail = "该运行时不使用独立配套沙箱目录",
            )
        }
    }

    suspend fun exportFileToAndroidWorkspace(
        engineId: EngineId,
        bucketId: String,
        relativePath: String,
        targetBaseDir: File? = null,
    ): Result<SandboxFileExportReceipt> = withContext(Dispatchers.IO) {
        if (!SandboxStorageContract.isValidBucketId(bucketId) || !SandboxStorageContract.isSafeRelativePath(relativePath)) {
            return@withContext Result.failure(IllegalArgumentException("INVALID_SANDBOX_FILE_HANDLE"))
        }
        val workspaceRoot = targetBaseDir ?: runCatching {
            KiyoriArtifactStoragePolicy.androidAbsoluteRoot(appContext)
        }.getOrElse {
            return@withContext Result.failure(IllegalStateException("ANDROID_WORKSPACE_UNAVAILABLE"))
        }
        val exportDir = File(workspaceRoot, "sandbox-imports/${engineId.value}")
        val preferredName = relativePath.substringAfterLast('/').ifBlank { "sandbox_file" }
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder { handle ->
                val pfd = handle.binder.openSandboxFile(handle.hello.hostEpoch, bucketId, relativePath)
                    ?: throw IllegalStateException("SANDBOX_FILE_UNAVAILABLE")
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    streamSandboxInputToWorkspace(engineId, input, exportDir, preferredName)
                }
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.withSandboxFileStream(bucketId, relativePath) { input ->
                streamSandboxInputToWorkspace(engineId, input, exportDir, preferredName)
            }
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun deleteFile(
        engineId: EngineId,
        bucketId: String,
        relativePath: String,
    ): Result<SandboxCleanupResult> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder { handle ->
                val raw = handle.binder.deleteSandboxFile(handle.hello.hostEpoch, bucketId, relativePath)
                SandboxStorageContract.decodeCleanupResult(raw)
                    ?: throw IllegalStateException("SANDBOX_STORAGE_INVALID_RESPONSE")
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.deleteSandboxFile(bucketId, relativePath)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun cleanup(
        engineId: EngineId,
        bucketIds: Set<String> = emptySet(),
        olderThanMs: Long = 0L,
    ): Result<SandboxCleanupResult> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder { handle ->
                val raw = handle.binder.cleanupSandboxStorage(
                    handle.hello.hostEpoch,
                    SandboxStorageContract.encodeBucketIds(bucketIds),
                    olderThanMs,
                )
                SandboxStorageContract.decodeCleanupResult(raw)
                    ?: throw IllegalStateException("SANDBOX_STORAGE_INVALID_RESPONSE")
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.cleanupSandboxStorage(bucketIds, olderThanMs)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    private suspend fun inspectCodex(displayName: String): RuntimeSandboxOverview {
        val staticProbe = codexConnector.inspectInstalledStatic()
        if (staticProbe.diagnosticCode == "COMPANION_NOT_INSTALLED") {
            return RuntimeSandboxOverview(
                engineId = EngineId.CODEX,
                displayName = displayName,
                availability = SandboxStorageAvailability.NOT_INSTALLED,
                statusDetail = "未安装 Codex 配套组件",
            )
        }
        val res = withCodexSandboxBinder { handle ->
            val raw = handle.binder.inspectSandboxStorage(handle.hello.hostEpoch)
            SandboxStorageContract.decodeSnapshot(raw)
                ?: throw IllegalStateException("SANDBOX_STORAGE_INVALID_RESPONSE")
        }
        return mapOverview(EngineId.CODEX, displayName, res)
    }

    private suspend fun inspectAntigravity(displayName: String): RuntimeSandboxOverview {
        val res = antigravityConnector.inspectSandboxStorage()
        return mapOverview(EngineId.ANTIGRAVITY, displayName, res)
    }

    private fun mapOverview(
        engineId: EngineId,
        displayName: String,
        result: Result<SandboxStorageSnapshot>,
    ): RuntimeSandboxOverview {
        val snapshot = result.getOrNull()
        if (snapshot != null) {
            return RuntimeSandboxOverview(
                engineId = engineId,
                displayName = displayName,
                availability = SandboxStorageAvailability.READY,
                snapshot = snapshot,
            )
        }
        val msg = result.exceptionOrNull()?.message.orEmpty()
        return when {
            msg.contains("COMPONENT_UPGRADE_REQUIRED") -> RuntimeSandboxOverview(
                engineId = engineId,
                displayName = displayName,
                availability = SandboxStorageAvailability.UPGRADE_REQUIRED,
                statusDetail = "请更新 $displayName 配套组件以启用沙箱空间查看与清理",
            )
            msg.contains("安装") || msg.contains("NOT_INSTALLED") -> RuntimeSandboxOverview(
                engineId = engineId,
                displayName = displayName,
                availability = SandboxStorageAvailability.NOT_INSTALLED,
                statusDetail = "未安装 $displayName 配套组件",
            )
            else -> RuntimeSandboxOverview(
                engineId = engineId,
                displayName = displayName,
                availability = SandboxStorageAvailability.UNAVAILABLE,
                statusDetail = "当前无法连接 $displayName 配套服务（${msg.ifBlank { "未知原因" }.take(64)}）",
            )
        }
    }

    private suspend fun <T> withCodexSandboxBinder(
        block: (RuntimeConnector.BoundRuntimeHandle) -> T,
    ): Result<T> {
        val bound = codexConnector.bindAndHello()
            .getOrElse { return Result.failure(it) }
        return try {
            if (SandboxStorageContract.CAPABILITY_SANDBOX_STORAGE !in bound.hello.supportedCapabilities) {
                Result.failure(IllegalStateException("COMPONENT_UPGRADE_REQUIRED"))
            } else {
                Result.success(block(bound))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            codexConnector.release(bound)
        }
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 64 * 1024

        /**
         * Streams an authorized read-only companion FD into [exportDir] with strict size bounds,
         * filename sanitization, no-overwrite suffixing, temp-file fsync, and SHA-256 verification.
         */
        internal fun streamSandboxInputToWorkspace(
            engineId: EngineId,
            input: InputStream,
            exportDir: File,
            preferredFileName: String,
        ): SandboxFileExportReceipt {
            if (!exportDir.exists() && !exportDir.mkdirs()) {
                throw IllegalStateException("CANNOT_CREATE_EXPORT_DIR")
            }
            if (!exportDir.isDirectory) {
                throw IllegalStateException("EXPORT_DIR_NOT_DIRECTORY")
            }
            val safeName = sanitizeExportFileName(preferredFileName)
            val destination = allocateNonOverwritingFile(exportDir, safeName)
            val tmpFile = File(exportDir, ".kiyori-sandbox-import-${System.nanoTime()}.tmp")
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            try {
                FileOutputStream(tmpFile).use { out ->
                    val buf = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > SandboxStorageContract.MAX_EXPORT_FILE_BYTES) {
                            throw IllegalStateException("SANDBOX_FILE_TOO_LARGE")
                        }
                        digest.update(buf, 0, read)
                        out.write(buf, 0, read)
                    }
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                if (total <= 0L) {
                    throw IllegalStateException("SANDBOX_FILE_EMPTY")
                }
                if (!tmpFile.renameTo(destination)) {
                    throw IllegalStateException("SANDBOX_EXPORT_COMMIT_FAILED")
                }
                val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                return SandboxFileExportReceipt(
                    engineId = engineId,
                    savedPath = destination.absolutePath,
                    displayName = destination.name,
                    sizeBytes = total,
                    sha256 = sha256,
                )
            } catch (t: Throwable) {
                runCatching { tmpFile.delete() }
                throw t
            }
        }

        internal fun sanitizeExportFileName(raw: String): String {
            val cleaned = raw
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .trim()
                .trim('.')
                .take(120)
            return if (cleaned.isBlank()) "sandbox_export.bin" else cleaned
        }

        internal fun allocateNonOverwritingFile(dir: File, fileName: String): File {
            val first = File(dir, fileName)
            if (!first.exists()) return first
            val dot = fileName.lastIndexOf('.')
            val stem = if (dot > 0) fileName.substring(0, dot) else fileName
            val ext = if (dot > 0) fileName.substring(dot) else ""
            for (idx in 1..999) {
                val candidate = File(dir, "$stem ($idx)$ext")
                if (!candidate.exists()) return candidate
            }
            return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
        }
    }
}
