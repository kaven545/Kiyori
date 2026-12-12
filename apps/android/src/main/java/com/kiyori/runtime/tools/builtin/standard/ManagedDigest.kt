package com.kiyori.runtime.tools.builtin.standard

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

internal fun sameEntry(a: BasicFileAttributes, b: BasicFileAttributes): Boolean =
    a.isDirectory == b.isDirectory && a.isRegularFile == b.isRegularFile && a.fileKey() == b.fileKey() &&
        a.creationTime() == b.creationTime() && a.size() == b.size() && a.lastModifiedTime() == b.lastModifiedTime()

internal fun managedSha256(path: Path, checkActive: () -> Unit = {}, maxBytes: Long = Long.MAX_VALUE): String =
    readAndDigest(path, checkActive, maxBytes) { _, _ -> }

// 正文与版本必须来自同一个流。调用者只在身份与长度最终复核通过后才可发布缓冲内容。
internal fun readAndDigest(
    path: Path, checkActive: () -> Unit, maxBytes: Long, consume: (ByteArray, Int) -> Unit,
): String {
    val before = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    require(before.isRegularFile) { "SHA-256 仅适用于普通文件" }
    require(before.size() <= maxBytes)
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(path, READ, NOFOLLOW_LINKS).use { input ->
        val buffer = ByteArray(64 * 1024)
        var bytes = 0L
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) break
            bytes += count
            check(bytes <= before.size())
            digest.update(buffer, 0, count)
            consume(buffer, count)
        }
        check(bytes == before.size())
    }
    check(sameEntry(before, Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS))) { "计算期间文件发生变化" }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
