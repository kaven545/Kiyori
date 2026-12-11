package com.webtoapp.core.webview

import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.net.ssl.SSLSocket

/** 同一 TLS 桥的 ALPN 接线：API 29 使用公开 API，23–28 使用系统 Conscrypt 的既有接口。 */
internal object TlsAlpnCompat {
    fun configure(socket: SSLSocket, protocols: Array<String>) {
        try {
            val encoded = encodeProtocols(protocols)
            if (Build.VERSION.SDK_INT >= 29) {
                val parameters = socket.sslParameters
                parameters.applicationProtocols = protocols
                socket.sslParameters = parameters
            } else {
                socket.javaClass.getMethod("setAlpnProtocols", ByteArray::class.java).invoke(socket, encoded)
            }
        } catch (error: Exception) {
            failSocket(socket, "TLS provider cannot configure ALPN on this Android version", error)
        }
    }

    fun selectedProtocol(socket: SSLSocket): String? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            socket.applicationProtocol?.takeIf(String::isNotEmpty)
        } else {
            val value = socket.javaClass.getMethod("getAlpnSelectedProtocol").invoke(socket) as? ByteArray
            value?.toString(Charsets.US_ASCII)?.takeIf(String::isNotEmpty)
        }
    } catch (error: Exception) {
        failSocket(socket, "TLS provider cannot report negotiated ALPN on this Android version", error)
    }

    private fun failSocket(socket: SSLSocket, message: String, error: Exception): Nothing {
        // 配置失败的套接字不能继续转发，也不能泄漏已经建立的连接。
        try { socket.close() } catch (closeError: Exception) { error.addSuppressed(closeError) }
        throw IOException(message, error)
    }

    internal fun encodeProtocols(protocols: Array<String>): ByteArray {
        val output = ByteArrayOutputStream()
        protocols.forEach { protocol ->
            require(protocol.isNotEmpty() && protocol.length <= 255 && protocol.all { it.code in 1..127 }) {
                "ALPN protocol names must contain 1–255 ASCII bytes"
            }
            output.write(protocol.length)
            output.write(protocol.toByteArray(Charsets.US_ASCII))
        }
        return output.toByteArray()
    }
}
