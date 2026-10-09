package com.kiyori.platform.files

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

const val KIYORI_TEXT_DOCUMENT_LIMIT = 1024 * 1024

data class KiyoriUtf8Document(val content: String, val byteCount: Int)

/** 完整有界读取；超限、损坏编码或二进制明确失败，不返回可误认正文的截断内容。 */
fun readKiyoriUtf8Document(input: InputStream, checkActive: () -> Unit = {}): KiyoriUtf8Document {
    val bytes = ByteArray(KIYORI_TEXT_DOCUMENT_LIMIT + 1)
    var count = 0
    while (count < bytes.size) {
        checkActive()
        val read = input.read(bytes, count, minOf(8192, bytes.size - count))
        if (read < 0) break
        if (read == 0) throw IOException("Document reader made no forward progress")
        count += read
    }
    checkActive()
    require(count <= KIYORI_TEXT_DOCUMENT_LIMIT) { "文件超过 1 MiB，无法在此编辑" }
    val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, count)).toString()
    require('\u0000' !in text) { "包含二进制内容，无法作为文本编辑" }
    return KiyoriUtf8Document(text, count)
}
