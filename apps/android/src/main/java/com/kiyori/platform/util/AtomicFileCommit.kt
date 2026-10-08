package com.kiyori.platform.util

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

private const val ATOMIC_FILE_COMMIT_LOCK_STRIPES = 64
private val atomicFileCommitLocks = Array(ATOMIC_FILE_COMMIT_LOCK_STRIPES) { Any() }

internal fun commitFileAtomicallyWithoutReplacement(
    stagedFile: File,
    targetFile: File,
    commitWithoutReplacement: (Path, Path) -> Unit,
) {
    val stagedParent = requireNotNull(stagedFile.parentFile).canonicalFile
    val targetParent = requireNotNull(targetFile.parentFile).canonicalFile
    require(stagedParent == targetParent) {
        "Atomic commit requires source and target in the same directory"
    }
    val canonicalTargetPath = targetFile.canonicalPath
    val commitLock =
        atomicFileCommitLocks[
            Math.floorMod(
                canonicalTargetPath.hashCode(),
                atomicFileCommitLocks.size,
            )
        ]

    synchronized(commitLock) {
        require(Files.isRegularFile(stagedFile.toPath(), LinkOption.NOFOLLOW_LINKS) && stagedFile.length() > 0L) {
            "Atomic commit source is missing or empty: ${stagedFile.path}"
        }
        require(!Files.exists(targetFile.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "Atomic commit target already exists: ${targetFile.path}"
        }

        // 存在性预检查与进程内锁都不能阻止外部进程抢占目标；Java ATOMIC_MOVE 也可能覆盖。
        // 调用方必须提供原子不覆盖提交能力，不支持时明确失败，不能退回复制或普通 rename。
        // 注入能力使 platform 不反向依赖 Android runtime 中已有的唯一 JNI 文件系统原语。
        commitWithoutReplacement(stagedFile.toPath(), targetFile.toPath())
        check(targetFile.isFile && targetFile.length() > 0L && !stagedFile.exists()) {
            "Atomic commit did not produce the expected target"
        }
    }
}
