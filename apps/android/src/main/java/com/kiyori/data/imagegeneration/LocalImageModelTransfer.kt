package com.kiyori.data.imagegeneration

import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.CancellationException

/** 固定目录制品只接受完整匹配的 Range。复用正式代理连接工厂，不依赖历史运行时或自动重试。 */
internal object LocalImageModelTransfer {
    fun receive(url: String, output: File, offset: Long, total: Long, cancelled: () -> Boolean,
        progress: (Long) -> Unit, allowSmallFullResponse: Boolean = false, connectionFactory: (URL) -> URLConnection) {
        require(offset in 0 until total && output.length() == offset) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
        val address = URL(url)
        require(address.protocol == "https") { "ANIMA_LOCAL_DOWNLOAD_PROTOCOL_INVALID" }
        fun checkCancelled() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("ANIMA_OPERATION_CANCELLED")
        }
        checkCancelled()
        var active: HttpURLConnection? = null
        try {
            val connection = (connectionFactory(address) as HttpURLConnection).also { active = it }
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Range", "bytes=$offset-${total - 1}")
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 15_000; connection.readTimeout = 30_000
            val status = connection.responseCode
            // HF的非LFS小配置可能忽略Range并返回200。只为目录的多文件小资源接受整份响应，
            // 续传时先逐字节核对已有前缀，再追加后缀；ZIP及大权重仍要求精确206。
            val full = status == HttpURLConnection.HTTP_OK && allowSmallFullResponse && total <= 16L * 1024 * 1024
            check(status == HttpURLConnection.HTTP_PARTIAL || full) { "ANIMA_LOCAL_DOWNLOAD_HTTP_$status" }
            val length = connection.getHeaderFieldLong("Content-Length", -1)
            require(connection.url.protocol == "https" &&
                (if (full) connection.getHeaderField("Content-Range") == null else connection.getHeaderField("Content-Range") == "bytes $offset-${total - 1}/$total") &&
                connection.getHeaderField("Content-Encoding").let { it == null || it.equals("identity", true) } &&
                (length == -1L || length == if (full) total else total - offset)) { "ANIMA_LOCAL_DOWNLOAD_PROTOCOL_INVALID" }
            var received = offset
            // 先核对响应身份和范围再打开输出，错误响应不得截断已有断点。
            connection.inputStream.use { input ->
                if (full && offset > 0) output.inputStream().use { prefix ->
                    val expected = ByteArray(64 * 1024); val actual = ByteArray(expected.size); var checked = 0L
                    while (checked < offset) {
                        checkCancelled()
                        val count = minOf(expected.size.toLong(), offset - checked).toInt()
                        java.io.DataInputStream(prefix).readFully(expected, 0, count)
                        java.io.DataInputStream(input).readFully(actual, 0, count)
                        require((0 until count).all { expected[it] == actual[it] }) { "ANIMA_LOCAL_DOWNLOAD_PROTOCOL_INVALID" }
                        checked += count
                    }
                }
                FileOutputStream(output, offset > 0).use { file ->
                    file.buffered().use { stream ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkCancelled()
                            val count = input.read(buffer); if (count < 0) break
                            require(count.toLong() <= total - received) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
                            stream.write(buffer, 0, count); received += count; progress(received)
                        }
                        stream.flush()
                        if (received != total) throw EOFException("Incomplete fixed model archive")
                        file.fd.sync()
                    }
                }
            }
        } catch (failure: IOException) {
            checkCancelled()
            throw IllegalStateException("ANIMA_LOCAL_DOWNLOAD_IO_FAILED", failure)
        } finally { active?.disconnect() }
    }
}
