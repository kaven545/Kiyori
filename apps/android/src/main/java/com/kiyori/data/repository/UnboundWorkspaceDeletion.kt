package com.kiyori.data.repository

import java.io.File
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

internal data class UnboundWorkspaceDeletionResult(
    val deletedPaths: Set<String>,
    val failedPaths: Set<String>,
)

/**
 * 列表快照不代表删除时仍未绑定。只允许删除工作区根下的直接子目录，并重新核对当前绑定；
 * canonical 路径检查也会拒绝指向根外的链接。失败项必须交还页面，不能当作成功移除。
 */
internal fun deleteUnboundWorkspaceDirectories(
    selectedPaths: Set<String>,
    workspaceRoots: List<File>,
    boundPaths: List<String>,
): UnboundWorkspaceDeletionResult {
    val roots = workspaceRoots.map { it.canonicalFile }.toSet()
    val bound = boundPaths.map { File(it).canonicalFile.toPath() }.toSet()
    val deleted = mutableSetOf<String>()
    val failed = mutableSetOf<String>()
    selectedPaths.forEach { path ->
        try {
            val directoryPath = File(path).toPath().toAbsolutePath().normalize()
            val parent = directoryPath.parent?.toFile()?.canonicalFile
            val canonicalDirectory = directoryPath.toFile().canonicalFile.toPath()
            if (parent == null || parent !in roots ||
                bound.any { it.startsWith(canonicalDirectory) || canonicalDirectory.startsWith(it) }
            ) {
                failed += path
                return@forEach
            }

            val attributes = try {
                Files.readAttributes(directoryPath, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                // 目录已从磁盘移除，可以同步移除页面中的旧记录。
                deleted += path
                return@forEach
            }
            if (!attributes.isDirectory) {
                failed += path
            } else {
                // 不跟随目录内部链接，避免递归删除穿越到其他工作区或外部目录。
                Files.walkFileTree(directoryPath, object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        Files.delete(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                        if (exc != null) throw exc
                        Files.delete(dir)
                        return FileVisitResult.CONTINUE
                    }
                })
                deleted += path
            }
        } catch (_: Exception) {
            // 逐项目返回失败；调用方保留该项并显示可重试错误，不吞成整批成功。
            failed += path
        }
    }
    return UnboundWorkspaceDeletionResult(deleted, failed)
}
