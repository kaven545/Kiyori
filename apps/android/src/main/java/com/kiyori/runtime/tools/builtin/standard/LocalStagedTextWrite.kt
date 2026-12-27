package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.core.tools.defaultTool.standard.NativeNoReplaceCommit
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFileAttributeView

private fun strictUtf8Encoder() = Charsets.UTF_8.newEncoder()
    .onMalformedInput(CodingErrorAction.REPORT)
    .onUnmappableCharacter(CodingErrorAction.REPORT)

private fun checkOriginalAttributes(target: Path, before: BasicFileAttributes) {
    val current = Files.readAttributes(target, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    check(current.isRegularFile && current.fileKey() == before.fileKey() &&
        current.size() == before.size() && current.lastModifiedTime() == before.lastModifiedTime()) {
        "File changed during the operation; original file was retained"
    }
}

/** 补丁需要完整、可还原的原文。沿用同一解码器跨块读取，不做行尾转换或文件管理器限长。 */
internal fun readLocalPatchOriginal(file: File, checkActive: () -> Unit = {}): String {
    val target = file.canonicalFile.toPath()
    val before = Files.readAttributes(target, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    require(before.isRegularFile) { "Target is not a regular file" }
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    val text = StringBuilder()
    val chars = CharArray(8192)
    InputStreamReader(Files.newInputStream(target, READ, NOFOLLOW_LINKS), decoder).use { reader ->
        while (true) {
            checkActive()
            val count = reader.read(chars)
            if (count < 0) break
            check(count > 0) { "File read made no forward progress" }
            for (i in 0 until count) require(chars[i] != '\u0000') { "Cannot edit binary content" }
            text.append(chars, 0, count)
        }
    }
    checkActive()
    checkOriginalAttributes(target, before)
    return text.toString()
}

/** 严格编码完整原文，与文件逐字节比较。分块保留跨界代理对，避免再分配整份字节副本。 */
private fun verifyOriginalBytes(target: Path, expectedContent: String, checkActive: () -> Unit) {
    val changed = "File changed since it was read; original file was retained"
    val encoder = strictUtf8Encoder()
    val chars = CharBuffer.wrap(expectedContent)
    val expected = ByteBuffer.allocate(8192)
    val actual = ByteBuffer.allocate(8192)
    FileChannel.open(target, READ, NOFOLLOW_LINKS).use { source ->
        while (true) {
            checkActive()
            expected.clear()
            val result = encoder.encode(chars, expected, true)
            if (result.isError) result.throwException()
            if (result.isUnderflow) check(encoder.flush(expected).isUnderflow)
            expected.flip()
            actual.clear()
            actual.limit(expected.remaining())
            while (actual.hasRemaining()) {
                checkActive()
                check(source.read(actual) > 0) { changed }
            }
            actual.flip()
            check(actual == expected) { changed }
            if (result.isUnderflow) break
        }
        // 前缀完全相等时也要拒绝目标新增的尾部，包括原文为空的情况。
        actual.clear()
        actual.limit(1)
        check(source.read(actual) == -1) { changed }
    }
}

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
        check(before != null) { "File changed since it was read; original file was retained" }
        checkActive()
        require('\u0000' !in expectedContent) { "Cannot edit binary content" }
        verifyOriginalBytes(target, expectedContent, checkActive)
    }
    val staging = Files.createTempFile(target.parent, ".kiyori-write-", ".tmp")
    try {
        OutputStreamWriter(
            FileOutputStream(staging.toFile()),
            strictUtf8Encoder(),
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
            checkOriginalAttributes(target, before)
            if (expectedContent != null) {
                // 先拒绝已换成非普通文件的目标，再检查同身份、等长、同修改时间的外部改写。
                verifyOriginalBytes(target, expectedContent, checkActive)
                checkOriginalAttributes(target, before)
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
