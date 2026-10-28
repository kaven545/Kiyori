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
        progress: (Long) -> Unit, connectionFactory: (URL) -> URLConnection) {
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
            check(status == HttpURLConnection.HTTP_PARTIAL) { "ANIMA_LOCAL_DOWNLOAD_HTTP_$status" }
            val length = connection.getHeaderFieldLong("Content-Length", -1)
            require(connection.url.protocol == "https" &&
                connection.getHeaderField("Content-Range") == "bytes $offset-${total - 1}/$total" &&
                connection.getHeaderField("Content-Encoding").let { it == null || it.equals("identity", true) } &&
                (length == -1L || length == total - offset)) { "ANIMA_LOCAL_DOWNLOAD_PROTOCOL_INVALID" }
            var received = offset
            // 先核对响应身份和范围再打开输出，错误响应不得截断已有断点。
            connection.inputStream.use { input ->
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
