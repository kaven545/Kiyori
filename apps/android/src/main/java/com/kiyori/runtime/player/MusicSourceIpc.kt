package com.kiyori.runtime.player

import java.io.ByteArrayOutputStream

/**
 * 音源隔离服务 IPC 分片编解码。
 * Android Messenger 使用 oneway Binder 事务，异步缓冲区仅约 508 KiB；
 * Bundle.putString 会按 UTF-16 翻倍编码，超过 ~250 KiB 的脚本（如 ikun v5 ~288 KiB）
 * 直接发送会触发 TransactionTooLargeException 导致隔离服务断连。
 * 统一改为 UTF-8 字节分片（单片 <= 64 KiB）并逐片确认，规避异步 Binder 事务上限。
 */
internal object MusicSourceIpc {
    const val MSG_INIT = 1
    const val MSG_REPLY = 2
    const val MSG_ACTION = 3
    const val MSG_POLL = 4
    const val MSG_UPLOAD_CHUNK = 5
    const val MSG_PULL_STATE_CHUNK = 6

    const val MSG_STATE = 10
    const val MSG_FAILURE = 11
    const val MSG_UPLOAD_ACK = 12
    const val MSG_STATE_CHUNK = 13

    const val MAX_SCRIPT_BYTES = 512 * 1024
    const val MAX_PAYLOAD_BYTES = 1024 * 1024
    const val CHUNK_BYTES = 64 * 1024
    const val MAX_CHUNKS = MAX_PAYLOAD_BYTES / CHUNK_BYTES

    fun splitUtf8(text: String, maxBytes: Int = MAX_PAYLOAD_BYTES, chunkBytes: Int = CHUNK_BYTES): List<ByteArray> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxBytes) { "IPC payload exceeds limit" }
        require(chunkBytes > 0)
        if (bytes.isEmpty()) return listOf(ByteArray(0))
        val chunks = ArrayList<ByteArray>((bytes.size + chunkBytes - 1) / chunkBytes)
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + chunkBytes, bytes.size)
            chunks.add(bytes.copyOfRange(offset, end))
            offset = end
        }
        return chunks
    }
}

internal class MusicSourceIpcAssembler(
    private val maxBytes: Int = MusicSourceIpc.MAX_PAYLOAD_BYTES,
    private val maxChunkBytes: Int = MusicSourceIpc.CHUNK_BYTES,
) {
    private var activeId: Int = -1
    private var expectedIndex: Int = 0
    private var totalChunks: Int = 0
    private var buffer: ByteArrayOutputStream? = null
    private var completedId: Int = -1
    private var completedBytes: ByteArray? = null

    fun reset() {
        activeId = -1
        expectedIndex = 0
        totalChunks = 0
        buffer = null
        completedId = -1
        completedBytes = null
    }

    fun append(payloadId: Int, index: Int, total: Int, chunk: ByteArray): Boolean {
        require(payloadId > 0) { "Invalid payloadId" }
        require(total in 1..MusicSourceIpc.MAX_CHUNKS) { "Invalid chunk total" }
        require(chunk.size <= maxChunkBytes) { "Chunk exceeds limit" }
        if (index == 0) {
            activeId = payloadId
            expectedIndex = 0
            totalChunks = total
            buffer = ByteArrayOutputStream(minOf(maxBytes, total * maxChunkBytes))
            completedId = -1
            completedBytes = null
        }
        require(payloadId == activeId && index == expectedIndex && total == totalChunks) { "Unexpected chunk sequence" }
        val out = checkNotNull(buffer) { "Missing chunk buffer" }
        require(out.size() + chunk.size <= maxBytes) { "Payload exceeds limit" }
        out.write(chunk)
        expectedIndex++
        if (expectedIndex == totalChunks) {
            completedId = payloadId
            completedBytes = out.toByteArray()
            activeId = -1
            expectedIndex = 0
            totalChunks = 0
            buffer = null
            return true
        }
        return false
    }

    fun consumeUtf8(payloadId: Int): String {
        require(payloadId > 0 && payloadId == completedId && completedBytes != null) { "Missing completed payload" }
        val bytes = completedBytes!!
        completedId = -1
        completedBytes = null
        return bytes.toString(Charsets.UTF_8)
    }
}
