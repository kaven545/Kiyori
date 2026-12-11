package com.kiyori.runtime.api.chat.llmprovider

import java.io.BufferedReader
import java.io.IOException

internal class ServerSentEventLimitException(limit: Int) :
    IllegalStateException("SSE data exceeds $limit UTF-8 bytes")

/** 只累积当前事件的 data 内容，不为心跳、未知字段或每一行再建字符串。 */
internal class ServerSentEventReader @JvmOverloads constructor(
    private val reader: BufferedReader,
    private val maxDataBytes: Int? = null,
) {
    init { require(maxDataBytes == null || maxDataBytes >= 0) }

    private var firstCharacter = true
    private var skipLf = false
    private var remaining = 0
    private var limitFailure: ServerSentEventLimitException? = null
    var pendingReadFailure: IOException? = null
        private set

    fun readData(): String? {
        limitFailure?.let { throw it }
        pendingReadFailure?.let { throw it }
        remaining = maxDataBytes ?: 0
        val data = StringBuilder()
        var hasData = false
        var matched = 0
        var inValue = false
        var skipSpace = false
        while (true) {
            val next = try {
                reader.read()
            } catch (failure: IOException) {
                // 与干净 EOF 一样先交付缓冲尾行，再传播同一个异常。成功终态仍由 Provider 校验。
                pendingReadFailure = failure
                -1
            }
            if (skipLf) {
                skipLf = false
                if (next == '\n'.code) continue
            }
            if (firstCharacter) {
                firstCharacter = false
                if (next == '\uFEFF'.code) continue
            }
            if (next < 0 || next == '\r'.code || next == '\n'.code) {
                skipLf = next == '\r'.code
                if (!inValue && matched == DATA.length) {
                    // 没有冒号的 data 也是空值，行间仍需要 LF。
                    if (hasData) appendData(data, '\n')
                    hasData = true
                }
                if (next < 0) {
                    if (hasData) return data.toString()
                    pendingReadFailure?.let { throw it }
                    return null
                }
                if (matched == 0 && hasData) return data.toString()
                matched = 0
                inValue = false
                continue
            }
            val char = next.toChar()
            when {
                inValue -> {
                    if (!skipSpace || char != ' ') appendData(data, char)
                    skipSpace = false
                }
                matched < 0 -> continue
                matched < DATA.length && char == DATA[matched] -> matched++
                matched == DATA.length && char == ':' -> {
                    if (hasData) appendData(data, '\n')
                    hasData = true
                    inValue = true
                    skipSpace = true
                }
                else -> matched = -1 // 首处不匹配即丢弃整行，直到换行或 EOF。
            }
        }
    }

    private fun appendData(data: StringBuilder, char: Char) {
        if (maxDataBytes != null) {
            // 合法代理对共四个字节，高位已计三字节。行间 LF 也属于最终交给协议层的原文。
            remaining -= when {
                char.code < 0x80 -> 1
                char.code < 0x800 -> 2
                char.isLowSurrogate() && data.isNotEmpty() && data[data.length - 1].isHighSurrogate() -> 1
                else -> 3
            }
            if (remaining < 0) {
                // 不交付前缀，后续调用也不得从超限行中间继续读取。
                throw ServerSentEventLimitException(maxDataBytes).also { limitFailure = it }
            }
        }
        data.append(char)
    }

    private companion object {
        const val DATA = "data"
    }
}
