package com.kiyori.antigravityruntime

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
 * Companion-owned allowlisted sandbox storage manager for Antigravity.
 *
 * Security invariants:
 * - Credentials (`antigravity_identity.json`, `official/` OAuth tokens, `last-verified-process`)
 *   are NEVER part of any bucket and cannot be listed, opened, or deleted.
 * - Only `sessions/<digest>/empty-workspace`, `official/.gemini/antigravity-cli/brain/<sessionId>`,
 *   and `cacheDir/{tmp,usage-tmp}` are managed.
 * - Active session directories are marked `inUse = true` and protected from deletion.
 */
internal class AntigravitySandboxStorage(
    private val noBackupFilesDir: File,
    private val cacheDir: File,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val safeSegment = Regex("^[A-Za-z0-9._-]{1,128}$")

    fun bucketSpecs(activeWorkspace: File?, hasActiveTurn: Boolean): List<SandboxBucketSpec> {
        val activeWorkspaceCanonical = activeWorkspace?.let { runCatching { it.canonicalFile }.getOrNull() }

        val sessionRoots = buildList {
            val sessionsDir = File(noBackupFilesDir, "sessions")
            if (sessionsDir.isDirectory && !isSymlink(sessionsDir)) {
                sessionsDir.listFiles()?.forEach { digestDir ->
                    if (!digestDir.isDirectory || isSymlink(digestDir) || !safeSegment.matches(digestDir.name)) return@forEach
                    val emptyWs = File(digestDir, "empty-workspace")
                    if (!emptyWs.isDirectory || isSymlink(emptyWs)) return@forEach
                    val inUse = activeWorkspaceCanonical != null &&
                        runCatching { emptyWs.canonicalFile }.getOrNull() == activeWorkspaceCanonical
                    add(
                        SandboxBucketRoot(
                            rootDir = emptyWs,
                            prefix = digestDir.name,
                            inUse = inUse,
                        ),
                    )
                }
            }
        }

        val brainRoots = buildList {
            val brainBase = File(noBackupFilesDir, "official/.gemini/antigravity-cli/brain")
            if (brainBase.isDirectory && !isSymlink(brainBase)) {
                brainBase.listFiles()?.forEach { sessionDir ->
                    if (!sessionDir.isDirectory || isSymlink(sessionDir) || !safeSegment.matches(sessionDir.name)) return@forEach
                    add(
                        SandboxBucketRoot(
                            rootDir = sessionDir,
                            prefix = sessionDir.name,
                            // Protect brain artifacts while any Antigravity turn is actively running.
                            inUse = hasActiveTurn,
                        ),
                    )
                }
            }
        }

        val tempRoots = listOf(
            SandboxBucketRoot(rootDir = File(cacheDir, "tmp"), prefix = "tmp", inUse = hasActiveTurn),
            SandboxBucketRoot(rootDir = File(cacheDir, "usage-tmp"), prefix = "usage-tmp", inUse = hasActiveTurn),
        )

        return listOf(
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_AGY_SESSIONS,
                label = "会话沙箱工作区",
                description = "原生工具在隔离工作区生成的临时文件（非活动目录满 7 天自动回收）",
                listUserFiles = true,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_WORKSPACE_RETENTION_MS,
                roots = sessionRoots,
            ),
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_AGY_BRAIN,
                label = "会话脑区产物",
                description = "Antigravity 生图原件与临时记录（非活动目录满 7 天自动回收）",
                listUserFiles = true,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_WORKSPACE_RETENTION_MS,
                roots = brainRoots,
            ),
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_AGY_TEMP,
                label = "临时运行缓存",
                description = "CLI 临时文件与额度查询缓存（满 24 小时自动清理）",
                listUserFiles = false,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_TEMP_RETENTION_MS,
                roots = tempRoots,
            ),
        )
    }

    fun inspect(activeWorkspace: File?, hasActiveTurn: Boolean): SandboxStorageSnapshot =
        SandboxStorageEngine.inspect(
            runtimeId = "acp:antigravity",
            specs = bucketSpecs(activeWorkspace, hasActiveTurn),
            clockMillis = clockMillis,
        )

    fun openReadOnlyFd(
        activeWorkspace: File?,
        hasActiveTurn: Boolean,
        bucketId: String,
        relativePath: String,
    ): ParcelFileDescriptor? {
        val specs = bucketSpecs(activeWorkspace, hasActiveTurn)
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
        activeWorkspace: File?,
        hasActiveTurn: Boolean,
        bucketId: String,
        relativePath: String,
    ): SandboxCleanupResult =
        SandboxStorageEngine.deleteSingleFile(
            specs = bucketSpecs(activeWorkspace, hasActiveTurn),
            bucketId = bucketId,
            relativePath = relativePath,
        )

    fun cleanup(
        activeWorkspace: File?,
        hasActiveTurn: Boolean,
        bucketIds: Set<String>,
        olderThanMs: Long,
    ): SandboxCleanupResult =
        SandboxStorageEngine.cleanup(
            specs = bucketSpecs(activeWorkspace, hasActiveTurn),
            targetBucketIds = bucketIds,
            olderThanMs = olderThanMs,
            clockMillis = clockMillis,
        )

    fun runAutomaticGc(activeWorkspace: File?, hasActiveTurn: Boolean): SandboxCleanupResult =
        SandboxStorageEngine.runAutomaticGc(
            specs = bucketSpecs(activeWorkspace, hasActiveTurn),
            clockMillis = clockMillis,
        )

    fun listDir(activeWorkspace: File?, hasActiveTurn: Boolean, virtualPath: String): SandboxDirListing =
        SandboxFilesystemEngine.listDir(bucketSpecs(activeWorkspace, hasActiveTurn), virtualPath)

    fun statPath(activeWorkspace: File?, hasActiveTurn: Boolean, virtualPath: String): SandboxPathStat =
        SandboxFilesystemEngine.statPath(bucketSpecs(activeWorkspace, hasActiveTurn), virtualPath)

    fun openPath(activeWorkspace: File?, hasActiveTurn: Boolean, virtualPath: String, mode: String): ParcelFileDescriptor? =
        SandboxFilesystemEngine.openFile(bucketSpecs(activeWorkspace, hasActiveTurn), virtualPath, mode)

    fun mkdir(activeWorkspace: File?, hasActiveTurn: Boolean, virtualPath: String): SandboxFsOpResult =
        SandboxFilesystemEngine.mkdir(bucketSpecs(activeWorkspace, hasActiveTurn), virtualPath)

    fun rename(activeWorkspace: File?, hasActiveTurn: Boolean, fromPath: String, toPath: String): SandboxFsOpResult =
        SandboxFilesystemEngine.rename(bucketSpecs(activeWorkspace, hasActiveTurn), fromPath, toPath)

    fun deletePath(activeWorkspace: File?, hasActiveTurn: Boolean, virtualPath: String, recursive: Boolean): SandboxFsOpResult =
        SandboxFilesystemEngine.delete(bucketSpecs(activeWorkspace, hasActiveTurn), virtualPath, recursive)

    private fun isSymlink(file: File): Boolean =
        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(true)
}
