package com.kiyori.codexruntime

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.kiyori.engine.ipc.SandboxBucketRoot
import com.kiyori.engine.ipc.SandboxBucketSpec
import com.kiyori.engine.ipc.SandboxCleanupResult
import com.kiyori.engine.ipc.SandboxDirListing
import com.kiyori.engine.ipc.SandboxFilesystemEngine
import com.kiyori.engine.ipc.SandboxFsOpResult
import com.kiyori.engine.ipc.SandboxPathStat
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.engine.ipc.SandboxStorageEngine
import com.kiyori.engine.ipc.SandboxStorageSnapshot
import java.io.File
import java.nio.file.Files

/**
 * Companion-owned allowlisted sandbox storage manager for Codex.
 *
 * Security invariants:
 * - Credentials & configuration under `codex_managed/<partition>/codex_home/` and
 *   `codex_partitions/<partition>/codex_home/` are NEVER included in any bucket and cannot be
 *   listed, opened, or deleted.
 * - Only partition `work/`, partition `tmp/`, `codex_probe/`, and `cacheDir/` are managed.
 * - Any partition currently backing an active Codex session is protected (`inUse = true`).
 */
internal class CodexSandboxStorage(
    private val noBackupFilesDir: File,
    private val cacheDir: File,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val safeSegment = Regex("^[A-Za-z0-9._-]{1,128}$")

    fun bucketSpecs(activePartitionRoot: File?): List<SandboxBucketSpec> {
        val activeCanonical = activePartitionRoot?.let { runCatching { it.canonicalFile }.getOrNull() }
        val workRoots = mutableListOf<SandboxBucketRoot>()
        val tempRoots = mutableListOf<SandboxBucketRoot>()

        listOf("codex_managed" to "managed", "codex_partitions" to "legacy").forEach { (groupDirName, prefixGroup) ->
            val groupDir = File(noBackupFilesDir, groupDirName)
            if (!groupDir.isDirectory || isSymlink(groupDir)) return@forEach
            groupDir.listFiles()?.forEach { partitionDir ->
                if (!partitionDir.isDirectory || isSymlink(partitionDir) || !safeSegment.matches(partitionDir.name)) return@forEach
                val inUse = activeCanonical != null &&
                    runCatching { partitionDir.canonicalFile }.getOrNull() == activeCanonical
                val workDir = File(partitionDir, "work")
                if (workDir.isDirectory && !isSymlink(workDir)) {
                    workRoots.add(
                        SandboxBucketRoot(
                            rootDir = workDir,
                            prefix = "$prefixGroup/${partitionDir.name}",
                            inUse = inUse,
                        ),
                    )
                }
                val tmpDir = File(partitionDir, "tmp")
                if (tmpDir.isDirectory && !isSymlink(tmpDir)) {
                    tempRoots.add(
                        SandboxBucketRoot(
                            rootDir = tmpDir,
                            prefix = "$prefixGroup/${partitionDir.name}",
                            inUse = inUse,
                        ),
                    )
                }
            }
        }

        val probeRoots = listOf(
            SandboxBucketRoot(rootDir = File(noBackupFilesDir, "codex_probe"), prefix = "probe", inUse = false),
            SandboxBucketRoot(rootDir = cacheDir, prefix = "cache", inUse = false),
        )

        return listOf(
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_CODEX_WORK,
                label = "沙箱工作目录",
                description = "Codex 配套进程工作区残留文件（不影响账号凭据，非活动目录满 7 天自动回收）",
                listUserFiles = true,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_WORKSPACE_RETENTION_MS,
                roots = workRoots,
            ),
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_CODEX_TEMP,
                label = "进程临时文件",
                description = "Codex 运行期 TMPDIR 临时文件（满 24 小时自动清理）",
                listUserFiles = false,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_TEMP_RETENTION_MS,
                roots = tempRoots,
            ),
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_CODEX_PROBE,
                label = "探针与系统缓存",
                description = "启动自检目录与配套缓存（满 24 小时自动清理）",
                listUserFiles = false,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_TEMP_RETENTION_MS,
                roots = probeRoots,
            ),
        )
    }

    fun inspect(activePartitionRoot: File?): SandboxStorageSnapshot =
        SandboxStorageEngine.inspect(
            runtimeId = "codex-app-server",
            specs = bucketSpecs(activePartitionRoot),
            clockMillis = clockMillis,
        )

    fun openReadOnlyFd(
        activePartitionRoot: File?,
        bucketId: String,
        relativePath: String,
    ): ParcelFileDescriptor? {
        val specs = bucketSpecs(activePartitionRoot)
        val resolved = SandboxStorageEngine.resolveRegularFile(specs, bucketId, relativePath, allowInUse = true)
            ?: return null
        val target = resolved.file ?: return null
        return runCatching {
            val fd = Os.open(
                target.path,
                OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK,
                0,
            )
            try {
                val stat = Os.fstat(fd)
                if (!OsConstants.S_ISREG(stat.st_mode) ||
                    stat.st_size !in 1L..SandboxStorageContract.MAX_EXPORT_FILE_BYTES ||
                    stat.st_nlink != 1L
                ) {
                    null
                } else {
                    val rechecked = SandboxStorageEngine.resolveRegularFile(specs, bucketId, relativePath, allowInUse = true)?.file
                        ?: return@runCatching null
                    val located = Os.lstat(rechecked.path)
                    if (located.st_dev == stat.st_dev &&
                        located.st_ino == stat.st_ino &&
                        located.st_nlink == 1L &&
                        OsConstants.S_ISREG(located.st_mode)
                    ) {
                        ParcelFileDescriptor.dup(fd)
                    } else {
                        null
                    }
                }
            } finally {
                Os.close(fd)
            }
        }.getOrNull()
    }

    fun deleteFile(
        activePartitionRoot: File?,
        bucketId: String,
        relativePath: String,
    ): SandboxCleanupResult =
        SandboxStorageEngine.deleteSingleFile(
            specs = bucketSpecs(activePartitionRoot),
            bucketId = bucketId,
            relativePath = relativePath,
        )

    fun cleanup(
        activePartitionRoot: File?,
        bucketIds: Set<String>,
        olderThanMs: Long,
    ): SandboxCleanupResult =
        SandboxStorageEngine.cleanup(
            specs = bucketSpecs(activePartitionRoot),
            targetBucketIds = bucketIds,
            olderThanMs = olderThanMs,
            clockMillis = clockMillis,
        )

    fun runAutomaticGc(activePartitionRoot: File?): SandboxCleanupResult =
        SandboxStorageEngine.runAutomaticGc(
            specs = bucketSpecs(activePartitionRoot),
            clockMillis = clockMillis,
        )

    fun listDir(activePartitionRoot: File?, virtualPath: String): SandboxDirListing =
        SandboxFilesystemEngine.listDir(bucketSpecs(activePartitionRoot), virtualPath)

    fun statPath(activePartitionRoot: File?, virtualPath: String): SandboxPathStat =
        SandboxFilesystemEngine.statPath(bucketSpecs(activePartitionRoot), virtualPath)

    fun openPath(activePartitionRoot: File?, virtualPath: String, mode: String): ParcelFileDescriptor? =
        SandboxFilesystemEngine.openFile(bucketSpecs(activePartitionRoot), virtualPath, mode)

    fun mkdir(activePartitionRoot: File?, virtualPath: String): SandboxFsOpResult =
        SandboxFilesystemEngine.mkdir(bucketSpecs(activePartitionRoot), virtualPath)

    fun rename(activePartitionRoot: File?, fromPath: String, toPath: String): SandboxFsOpResult =
        SandboxFilesystemEngine.rename(bucketSpecs(activePartitionRoot), fromPath, toPath)

    fun deletePath(activePartitionRoot: File?, virtualPath: String, recursive: Boolean): SandboxFsOpResult =
        SandboxFilesystemEngine.delete(bucketSpecs(activePartitionRoot), virtualPath, recursive)

    private fun isSymlink(file: File): Boolean =
        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(true)
}
