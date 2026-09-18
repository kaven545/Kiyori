package com.ai.assistance.operit.ui.features.documents

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Paths
import java.nio.file.StandardOpenOption.READ
import java.security.MessageDigest

/** 使用固定输出的字节身份验证整个交付，不把 flush/close 成功误认为 provider 已完整存储。 */
internal fun transferDocumentOfficeOutput(output: DocumentOfficeExport,
    openOutput: () -> OutputStream, openReadBack: () -> InputStream) {
    require(output.bytes in 1..DOCUMENT_FILE_LIMIT.toLong() && output.sha256.matches(Regex("[0-9a-f]{64}")))
    Files.newInputStream(Paths.get(output.path), READ, NOFOLLOW_LINKS).use { source ->
        openOutput().use { target ->
            consumeOfficeTransfer(source, output) { buffer, count -> target.write(buffer, 0, count) }
            target.flush()
        }
    }
    openReadBack().use { target -> consumeOfficeTransfer(target, output) { _, _ -> } }
}

private fun consumeOfficeTransfer(input: InputStream, output: DocumentOfficeExport,
    consume: (ByteArray, Int) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    var bytes = 0L
    while (true) {
        var count = input.read(buffer)
        if (count < 0) break
        // 对返回 0 的 stream 至少读取一个字节，避免无进展的忙循环。
        if (count == 0) {
            val single = input.read()
            if (single < 0) break
            buffer[0] = single.toByte(); count = 1
        }
        bytes += count
        check(bytes <= output.bytes) { "办公交付文件超出已验证长度" }
        digest.update(buffer, 0, count)
        consume(buffer, count)
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    check(bytes == output.bytes && hash == output.sha256) { "办公交付文件与已验证副本不一致" }
}
