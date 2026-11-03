package com.kiyori.platform.storage

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Android 8 起可用的定长前缀读取；调用方可多读一字节来区分恰好达标与超限。 */
internal fun InputStream.readAtMostBytes(limit: Int): ByteArray {
    require(limit >= 0)
    val buffer = ByteArray(minOf(limit, DEFAULT_BUFFER_SIZE))
    val output = ByteArrayOutputStream(buffer.size)
    while (output.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (count < 0) break
        if (count == 0) {
            // 有些 ContentProvider 的流会返回零；单字节读取避免空转，也不越过预算。
            val value = read()
            if (value < 0) break
            output.write(value)
        } else output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
