package com.ai.assistance.operit.api.voice

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** 同一次响应按解码需求写入临时文件；回读不重发合成，内存固定 16KiB，首批字节即能播放。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class TtsStreamingAudio(private val response: Response, val file: File) : AutoCloseable {
    private val input = response.body?.byteStream() ?: throw IOException("语音响应为空")
    private val disk = RandomAccessFile(file, "rw")
    private val buffer = ByteArray(16 * 1024)
    private var length = 0L
    private var ended = false
    @Volatile private var closed = false

    @Synchronized internal fun readAt(position: Long, target: ByteArray, offset: Int, count: Int): Int {
        require(position >= 0 && count >= 0 && offset >= 0 && offset + count <= target.size)
        if (count == 0) return 0
        if (closed) throw IOException("语音流已关闭")
        while (position >= length && !ended) {
            val received = input.read(buffer)
            if (received < 0) ended = true
            else if (received > 0) { disk.seek(length); disk.write(buffer, 0, received); length += received }
        }
        if (position >= length) return C.RESULT_END_OF_INPUT
        disk.seek(position)
        return disk.read(target, offset, minOf(count.toLong(), length - position).toInt())
    }

    fun factory() = DataSource.Factory {
        object : BaseDataSource(true) {
            private var position = 0L
            private var opened = false
            override fun open(dataSpec: DataSpec): Long {
                transferInitializing(dataSpec)
                position = dataSpec.position; opened = true; transferStarted(dataSpec)
                return C.LENGTH_UNSET.toLong()
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                val count = this@TtsStreamingAudio.readAt(position, buffer, offset, length)
                if (count > 0) { position += count; bytesTransferred(count) }
                return count
            }
            override fun getUri(): Uri = Uri.fromFile(file)
            override fun close() { if (opened) { opened = false; transferEnded() } }
        }
    }

    override fun close() {
        // 先关闭网络解除阻塞，再取得文件锁；停止不能等待网络超时。
        closed = true
        response.close()
        synchronized(this) { disk.close(); file.delete() }
    }
}
