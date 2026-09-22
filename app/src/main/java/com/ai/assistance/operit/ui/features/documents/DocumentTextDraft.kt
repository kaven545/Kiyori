package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

internal data class DocumentTextDraft(val metadata: JSONObject, val text: String, val saved: String)

private val draftMagic = byteArrayOf(75, 73, 89, 79, 82, 73, 50, 10) // KIYORI2 + LF

/**
 * AtomicFile 外层仍持有事务。版本 2 流式写 UTF-16，避免 JSON 转义、全文 UTF-8 数组和复制。
 * 文件名保留 draft.json 以兼容既有恢复发现路径；旧 JSON 只读兼容，成功保存后使用版本 2。
 */
internal fun writeDocumentTextDraft(output: OutputStream, draft: DocumentTextDraft, checkActive: () -> Unit = {}) {
    val data = DataOutputStream(output.buffered())
    data.write(draftMagic)
    val metadata = draft.metadata.toString().toByteArray(Charsets.UTF_8)
    require(metadata.size <= DOCUMENT_EDIT_LIMIT) { "草稿元数据过大" }
    data.writeInt(metadata.size); data.write(metadata)
    for (text in listOf(draft.text, draft.saved)) {
        data.writeLong(text.length.toLong())
        var offset = 0
        val bytes = ByteArray(16_384)
        while (offset < text.length) {
            checkActive()
            val count = minOf(bytes.size / 2, text.length - offset)
            repeat(count) { index ->
                val value = text[offset + index].code
                bytes[index * 2] = (value ushr 8).toByte(); bytes[index * 2 + 1] = value.toByte()
            }
            data.write(bytes, 0, count * 2); offset += count
        }
    }
    data.flush()
}

internal fun readDocumentTextDraft(input: InputStream, checkActive: () -> Unit = {}): DocumentTextDraft {
    val buffered = input.buffered()
    buffered.mark(draftMagic.size)
    val prefix = ByteArray(draftMagic.size)
    var size = 0
    while (size < prefix.size) { val count = buffered.read(prefix, size, prefix.size - size); if (count < 0) break; size += count }
    if (!prefix.contentEquals(draftMagic)) {
        buffered.reset()
        val json = JSONObject(buffered.reader(Charsets.UTF_8).readText())
        return DocumentTextDraft(json, json.getString("text"), json.getString("savedText"))
    }
    val data = DataInputStream(buffered)
    val metadataSize = data.readInt()
    require(metadataSize in 0..DOCUMENT_EDIT_LIMIT) { "草稿元数据损坏" }
    val metadata = JSONObject(String(ByteArray(metadataSize).also(data::readFully), Charsets.UTF_8))
    fun readText(): String {
        val length = data.readLong()
        require(length in 0..Int.MAX_VALUE.toLong()) { "草稿字符长度无效" }
        val result = StringBuilder(minOf(length, 65_536L).toInt())
        var remaining = length
        val bytes = ByteArray(16_384)
        val chars = CharArray(bytes.size / 2)
        while (remaining > 0) {
            checkActive()
            val count = minOf(chars.size.toLong(), remaining).toInt()
            data.readFully(bytes, 0, count * 2)
            repeat(count) { chars[it] = (((bytes[it * 2].toInt() and 255) shl 8) or (bytes[it * 2 + 1].toInt() and 255)).toChar() }
            result.append(chars, 0, count); remaining -= count
        }
        return result.toString()
    }
    val text = readText()
    val saved = readText()
    require(data.read() == -1) { "草稿包含异常尾部数据" }
    return DocumentTextDraft(metadata, text, saved)
}
