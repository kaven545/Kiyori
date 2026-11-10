package io.legado.app.help

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

/** 文件型书源 API 只接收阅读缓存内的相对路径；保留旧接口返回的前导 `/`。 */
internal fun readerScriptFile(root: File, path: String): File {
    val relative = path.trimStart('/')
    if (relative.isEmpty() || relative.any { it == '\\' || it == ':' || it.isISOControl() } ||
        relative.split('/').any { it.isEmpty() || it == "." || it == ".." }
    ) throw SecurityException("书源文件路径不合法")

    val base = root.canonicalFile.toPath()
    var resolved = base
    for (segment in relative.split('/')) {
        val candidate = resolved.resolve(segment)
        // 待创建的末级文件不一定存在。逐级解析现有目录，避免漏掉前面的链接。
        resolved = try {
            candidate.toRealPath()
        } catch (_: NoSuchFileException) {
            try {
                Files.readAttributes(candidate, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                throw SecurityException("书源文件包含失效的链接")
            } catch (_: NoSuchFileException) {
                candidate
            }
        }
        // Path.startsWith 按路径段判断；/cacheX 不是 /cache 的子目录。
        if (resolved == base || !resolved.startsWith(base)) throw SecurityException("书源文件超出缓存目录")
    }
    return resolved.toFile()
}

/** 压缩包允许常见的 `./` 路径标记，但不能提供绝对路径或上级目录。 */
internal fun readerArchiveEntry(root: File, name: String): File? {
    if (name.startsWith('/')) throw SecurityException("压缩文件不能使用绝对路径")
    val relative = name.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")
    return relative.takeIf { it.isNotEmpty() }?.let { readerScriptFile(root, it) }
}
