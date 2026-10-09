package com.kiyori.runtime.tools.system

import java.io.InputStream
import java.security.MessageDigest

/** 只计算输入内容的身份；安装、缓存及权限仍由原调用方持有。 */
internal object BundledApkIdentity {
    fun sha256(input: InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > 0) digest.update(buffer, 0, count)
        }
        return digest.digest()
    }
}
