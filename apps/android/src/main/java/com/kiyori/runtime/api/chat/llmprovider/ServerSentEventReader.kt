package com.kiyori.runtime.api.chat.llmprovider

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException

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
            } catch (cut: InterruptedUtf8Read) {
                // 传输中断时已有未解码字节。不能把码点之前的 JSON 当成完整尾行。
                pendingReadFailure = cut.original
                throw cut.original
            } catch (failure: CharacterCodingException) {
                // 不能把错误字节前碰巧完整的 JSON 当成可提交的尾帧。
                pendingReadFailure = failure
                throw failure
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

    companion object {
        private const val DATA = "data"

        fun strictUtf8(input: InputStream): BufferedReader = StrictSseUtf8Reader(input).buffered()
    }
}

private class InterruptedUtf8Read(val original: IOException) : IOException(original)

/**
 * 只用于持久 Responses。对同一批字节先交付错误位置之前的字符，使已闭合事件不受
 * TCP 分片影响。普通 charStream 会替换非法字节，直接使用 REPORT 的 InputStreamReader
 * 又可能在批量读取抛错时丢失同批中更早的事件。
 */
private class StrictSseUtf8Reader(private val input: InputStream) : Reader() {
    private val decoder = Charsets.UTF_8.newDecoder()
    private val bytes = ByteBuffer.allocate(8192).apply { limit(0) }
    private var atEnd = false
    private var pendingChar: Char? = null

    override fun read(target: CharArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        pendingChar?.let {
            target[offset] = it
            pendingChar = null
            return 1
        }
        if (length == 1) {
            // UTF-8 解码器需要同时输出一对代理项。
            val pair = CharArray(2)
            val count = read(pair, 0, 2)
            if (count < 0) return -1
            target[offset] = pair[0]
            if (count == 2) pendingChar = pair[1]
            return 1
        }
        val output = CharBuffer.wrap(target, offset, length)
        while (true) {
            val result = decoder.decode(bytes, output, atEnd)
            val produced = output.position() - offset
            if (produced > 0) return produced
            if (result.isError) result.throwException()
            if (atEnd) return -1
            bytes.compact()
            val undecoded = bytes.position()
            val count = try {
                input.read(bytes.array(), undecoded, bytes.remaining())
            } catch (failure: IOException) {
                if (undecoded != 0) throw InterruptedUtf8Read(failure)
                throw failure
            }
            if (count < 0) atEnd = true else bytes.position(bytes.position() + count)
            bytes.flip()
        }
    }

    override fun close() = input.close()
}
