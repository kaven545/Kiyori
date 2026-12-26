package com.kiyori.integration.ai.engines

import android.content.Context
import android.os.ParcelFileDescriptor
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeProfiles
import com.kiyori.engine.ipc.SandboxCleanupResult
import com.kiyori.engine.ipc.SandboxDirListing
import com.kiyori.engine.ipc.SandboxFilesystemContract
import com.kiyori.engine.ipc.SandboxFsOpResult
import com.kiyori.engine.ipc.SandboxPathStat
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.engine.ipc.SandboxStorageSnapshot
import java.io.OutputStream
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
) : SandboxOverviewReader {
    private val appContext = context.applicationContext
    private val codexConnector = RuntimeConnector(appContext)
    private val antigravityConnector = AntigravityRuntimeConnector(appContext)

    override suspend fun inspectAll(): List<RuntimeSandboxOverview> = coroutineScope {
        val codex = async(Dispatchers.IO) { inspect(EngineId.CODEX) }
        val antigravity = async(Dispatchers.IO) { inspect(EngineId.ANTIGRAVITY) }
        listOf(codex.await(), antigravity.await())
    }

    override suspend fun inspect(engineId: EngineId): RuntimeSandboxOverview = withContext(Dispatchers.IO) {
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

    suspend fun listDir(engineId: EngineId, virtualPath: String): Result<SandboxDirListing> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                val raw = handle.binder.listSandboxDir(handle.hello.hostEpoch, virtualPath)
                SandboxFilesystemContract.decodeDirListing(raw)
                    ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.listSandboxDir(virtualPath)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun statPath(engineId: EngineId, virtualPath: String): Result<SandboxPathStat> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                val raw = handle.binder.statSandboxPath(handle.hello.hostEpoch, virtualPath)
                SandboxFilesystemContract.decodeStat(raw)
                    ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.statSandboxPath(virtualPath)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun <T> withReadStream(
        engineId: EngineId,
        virtualPath: String,
        block: (InputStream) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                val pfd = handle.binder.openSandboxPath(handle.hello.hostEpoch, virtualPath, "r")
                    ?: throw IllegalStateException("SANDBOX_FILE_UNAVAILABLE")
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use(block)
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.withSandboxPathReadStream(virtualPath, block)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun <T> withWriteStream(
        engineId: EngineId,
        virtualPath: String,
        append: Boolean = false,
        block: (OutputStream) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                val pfd = handle.binder.openSandboxPath(handle.hello.hostEpoch, virtualPath, if (append) "wa" else "w")
                    ?: throw IllegalStateException("SANDBOX_WRITE_REJECTED")
                ParcelFileDescriptor.AutoCloseOutputStream(pfd).use(block)
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.withSandboxPathWriteStream(virtualPath, append, block)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun mkdir(engineId: EngineId, virtualPath: String): Result<SandboxFsOpResult> = withContext(Dispatchers.IO) {
        when (engineId) {
            EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                val raw = handle.binder.mkdirSandboxDir(handle.hello.hostEpoch, virtualPath)
                SandboxFilesystemContract.decodeOpResult(raw)
                    ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
            }
            EngineId.ANTIGRAVITY -> antigravityConnector.mkdirSandboxDir(virtualPath)
            else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
        }
    }

    suspend fun rename(engineId: EngineId, fromPath: String, toPath: String): Result<SandboxFsOpResult> =
        withContext(Dispatchers.IO) {
            when (engineId) {
                EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                    val raw = handle.binder.renameSandboxPath(handle.hello.hostEpoch, fromPath, toPath)
                    SandboxFilesystemContract.decodeOpResult(raw)
                        ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
                }
                EngineId.ANTIGRAVITY -> antigravityConnector.renameSandboxPath(fromPath, toPath)
                else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
            }
        }

    suspend fun deletePath(engineId: EngineId, virtualPath: String, recursive: Boolean): Result<SandboxFsOpResult> =
        withContext(Dispatchers.IO) {
            when (engineId) {
                EngineId.CODEX -> withCodexSandboxBinder(SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2) { handle ->
                    val raw = handle.binder.deleteSandboxPath(handle.hello.hostEpoch, virtualPath, recursive)
                    SandboxFilesystemContract.decodeOpResult(raw)
                        ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
                }
                EngineId.ANTIGRAVITY -> antigravityConnector.deleteSandboxPath(virtualPath, recursive)
                else -> Result.failure(IllegalArgumentException("UNSUPPORTED_SANDBOX_ENGINE"))
            }
        }

    /**
     * Copies a companion sandbox file into a private host preview staging file so image viewers,
     * media players, browsers, and FileProvider shares can read it without breaking UID isolation.
     */
    suspend fun stageReadableFile(engineId: EngineId, virtualPath: String): Result<File> = withContext(Dispatchers.IO) {
        val normalized = SandboxFilesystemContract.normalizeVirtualPath(virtualPath)
            ?: return@withContext Result.failure(IllegalArgumentException("INVALID_PATH"))
        val fileName = sanitizeExportFileName(normalized.substringAfterLast('/'))
        val digestHex = MessageDigest.getInstance("SHA-256")
            .digest("${engineId.value}:$normalized".toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
        val stageDir = File(appContext.cacheDir, "sandbox_preview/${engineId.value}/$digestHex")
        if (!stageDir.exists()) stageDir.mkdirs()
        val dst = File(stageDir, fileName)
        val tmp = File(stageDir, ".stage-${System.nanoTime()}.tmp")
        withReadStream(engineId, normalized) { input ->
            var total = 0L
            try {
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > SandboxFilesystemContract.MAX_FILE_OPEN_BYTES) {
                            throw IllegalStateException("SANDBOX_FILE_TOO_LARGE")
                        }
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
                if (dst.exists()) dst.delete()
                if (!tmp.renameTo(dst)) {
                    throw IllegalStateException("SANDBOX_STAGE_COMMIT_FAILED")
                }
                dst
            } catch (t: Throwable) {
                runCatching { tmp.delete() }
                throw t
            }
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
        requiredCapability: String = SandboxStorageContract.CAPABILITY_SANDBOX_STORAGE,
        block: (RuntimeConnector.BoundRuntimeHandle) -> T,
    ): Result<T> {
        val bound = codexConnector.bindAndHello()
            .getOrElse { return Result.failure(it) }
        return try {
            if (requiredCapability !in bound.hello.supportedCapabilities) {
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
