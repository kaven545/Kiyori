package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.core.tools.defaultTool.standard.NativeNoReplaceCommit
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFileAttributeView

/** 新正文完整落盘后才替换目标；编码、磁盘满或取消不能先截空用户原文件。 */
internal fun writeLocalTextStaged(
    file: File,
    content: String,
    expectedContent: String? = null,
    createOnly: Boolean = false,
    checkActive: () -> Unit = {},
    commit: (Path, Path) -> Unit = { source, target ->
        if (createOnly) NativeNoReplaceCommit.commit(source, target)
        else Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING)
        Unit
    },
) {
    // 与原 writeText 一样写符号链接所指文件，但不把链接本身替换成普通文件。
    val target = file.canonicalFile.toPath()
    val before = if (Files.exists(target, NOFOLLOW_LINKS))
        Files.readAttributes(target, BasicFileAttributes::class.java, NOFOLLOW_LINKS) else null
    require(before == null || before.isRegularFile) { "Target is not a regular file" }
    check(!createOnly || before == null) { "File already exists; create will not overwrite it" }
    if (expectedContent != null) {
        check(before != null && target.toFile().readText(Charsets.UTF_8) == expectedContent) {
            "File changed since it was read; original file was retained"
        }
    }
    val staging = Files.createTempFile(target.parent, ".kiyori-write-", ".tmp")
    try {
        OutputStreamWriter(
            FileOutputStream(staging.toFile()),
            Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT),
        ).use { writer ->
            // 分段编码避免为长文件同时持有完整 UTF-8 字节副本；边界取消发生在提交之前。
            var offset = 0
            while (offset < content.length) {
                checkActive()
                val count = minOf(8192, content.length - offset)
                writer.write(content, offset, count)
                offset += count
            }
            writer.flush()
        }
        // close 完成编码器尾部校验；未配对的 UTF-16 代理项不能被静默截掉后提交。
        FileChannel.open(staging, WRITE).use { it.force(true) }
        if (before != null) {
            Files.getFileAttributeView(target, PosixFileAttributeView::class.java)?.let { attributes ->
                val permissions = attributes.readAttributes().permissions()
                // Android 共享存储由挂载层合成权限，两个文件权限一致时不执行不必要的 chmod。
                if (Files.getPosixFilePermissions(staging) != permissions) {
                    Files.setPosixFilePermissions(staging, permissions)
                }
            }
            val current = Files.readAttributes(target, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            check(current.isRegularFile && current.fileKey() == before.fileKey() &&
                current.size() == before.size() && current.lastModifiedTime() == before.lastModifiedTime()) {
                "File changed while preparing the write; original file was retained"
            }
        } else {
            check(!Files.exists(target, NOFOLLOW_LINKS)) { "File appeared while preparing the write" }
        }
        checkActive()
        commit(staging, target)
    } finally {
        Files.deleteIfExists(staging)
    }
}
