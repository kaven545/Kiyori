package com.kiyori.platform.logging

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** 仅由 KiyoriLogger 的单写入队列调用；只轮转本功能命名的日志，不碰旧目录或用户文件。 */
internal object KiyoriPackageLogFiles {
    const val MAX_FILE_BYTES = 2 * 1024 * 1024
    const val MAX_FILES = 5
    private val managedName = Regex("\\d{8}_\\d{6}_\\d{3}(?:-\\d+)?\\.log")

    fun managedFiles(directory: File): List<File> {
        if (!directory.exists()) return emptyList()
        require(Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) { "Package log directory is unavailable" }
        return (directory.listFiles() ?: throw IOException("Cannot list package logs"))
            .filter { managedName.matches(it.name) && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }
            .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
    }

    fun append(current: File, text: String, maxBytes: Int = MAX_FILE_BYTES, maxFiles: Int = MAX_FILES): File {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxBytes && maxFiles > 0) { "Package log record exceeds file limit" }
        val directory = requireNotNull(current.parentFile)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create package log directory")
        require(managedName.matches(current.name)) { "Invalid package log filename" }
        var target = current
        if (Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
            require(Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) { "Package log is not a regular file" }
            if (target.length() + bytes.size > maxBytes) {
                val base = current.nameWithoutExtension.substringBefore('-')
                var index = 1
                do {
                    target = File(directory, "$base-${index++}.log")
                } while (Files.exists(target.toPath(), NOFOLLOW_LINKS))
            }
        }
        // 先成功清理额度，再追加；删除失败不能继续无限增长。
        val others = directory.listFiles()?.filter {
            it != target && managedName.matches(it.name) && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS)
        } ?: throw IOException("Cannot list package logs")
        others.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .drop(maxFiles - 1).forEach { Files.delete(it.toPath()) }
        target.appendBytes(bytes)
        return target
    }
}
