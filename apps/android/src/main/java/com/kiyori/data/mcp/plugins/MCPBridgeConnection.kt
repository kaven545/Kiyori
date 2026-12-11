package com.kiyori.data.mcp.plugins

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Socket
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject

/** 单条 JSON 行连接的资源；共享调用顺序仍由 MCPBridge 的连接锁管理。 */
internal class MCPBridgeConnection(
    private val host: String,
    private val port: Int,
    private val socket: Socket = Socket(),
    private val readTimeoutMs: Int = 180000,
    private val onCloseFailure: (IOException) -> Unit,
) : Closeable {
    private class Streams(val writer: BufferedWriter, val reader: BufferedReader)
    private var streams: Streams? = null

    fun canReuse(host: String, port: Int): Boolean =
        this.host == host && this.port == port && streams != null && socket.isConnected &&
            !socket.isClosed && !socket.isInputShutdown && !socket.isOutputShutdown

    suspend fun exchange(command: JSONObject): JSONObject = suspendCancellableCoroutine { continuation ->
        // readLine 持有 reader 锁；取消只关闭 Socket，不能在回调中等待 reader.close()。
        continuation.invokeOnCancellation { close() }
        if (!continuation.isActive) return@suspendCancellableCoroutine
        try {
            // 宿主命令使用字符串 ID，发送前固定预期值，避免挂起期间重新读取可变对象。
            val expectedId = command.opt("id")
            if (expectedId != null && (expectedId !is String || expectedId.isBlank())) {
                throw ProtocolException("MCP_INVALID_COMMAND_ID")
            }
            val io = streams ?: run {
                socket.reuseAddress = true
                socket.soTimeout = readTimeoutMs
                socket.connect(InetSocketAddress(host, port), 5000)
                Streams(
                    OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8).buffered(),
                    InputStreamReader(socket.getInputStream(), Charsets.UTF_8).buffered(),
                ).also { streams = it }
            }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            // BufferedWriter 直接传播写入异常，不能使用隐藏错误的 PrintWriter。
            io.writer.write(command.toString())
            io.writer.newLine()
            io.writer.flush()
            val response = io.reader.readLine()
            if (response.isNullOrBlank()) throw EOFException("Bridge returned no response")
            val reply = JSONObject(response)
            // 同一连接串行复用。旧命令的迟到回包不能证明当前命令成功，也不能重发当前命令。
            if (expectedId != null && reply.opt("id") != expectedId) {
                throw ProtocolException("MCP_RESPONSE_ID_MISMATCH")
            }
            continuation.resume(reply)
        } catch (error: Exception) {
            close()
            continuation.resumeWithException(error)
        }
    }

    override fun close() {
        try {
            socket.close()
        } catch (error: IOException) {
            onCloseFailure(error)
        }
    }
}
