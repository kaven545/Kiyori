package com.kiyori.runtime.tools.builtin.standard

import com.kiyori.platform.util.prefixWithin
import com.kiyori.runtime.tools.ToolExecutionLimits
import java.io.InputStream
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/** startIndex 是从 0 开始的首行；endLine 是实际展示的最后一行（1-based），不是请求的结束行。 */
internal data class FileTextWindow(
    val startIndex: Int,
    val totalLines: Int,
    val lines: List<String>,
    val truncated: Boolean,
) {
    val endLine: Int get() = startIndex + lines.size

    companion object {
        fun requestEnd(start: Int, end: Int?): Int =
            end?.coerceAtLeast(start) ?: (start.toLong() + ToolExecutionLimits.DEFAULT_FILE_READ_PART_LINES - 1)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        /**
         * 一次扫描得到选区与总行数。即使遇到无换行的超长文件也只保留预算内字符。
         * 首行超出 EOF 时沿用旧接口的末行钳制语义，扫描前段时只复用一个行缓冲区。
         */
        fun read(
            reader: Reader,
            requestedStart: Int,
            requestedEnd: Int?,
            limit: Int = ToolExecutionLimits.MAX_FILE_READ_BYTES,
            checkActive: () -> Unit = {},
        ): FileTextWindow {
            require(limit > 0)
            val start = maxOf(1, requestedStart)
            val end = requestEnd(start, requestedEnd)
            val selected = ArrayList<String>()
            val buffer = CharArray(8192)
            val line = StringBuilder()
            var total = 0
            var remaining = limit
            var clipped = false
            var truncated = false
            var previousCR = false
            var activeLine = false

            fun finishLine() {
                check(total < Int.MAX_VALUE) { "File has too many lines" }
                total++
                if (total in start..end && !truncated) {
                    val available = remaining - if (selected.isEmpty()) 0 else 1
                    val value = line.toString()
                    val piece = value.prefixWithin(available.coerceAtLeast(0))
                    if (available >= 0 && (piece.isNotEmpty() || value.isEmpty())) {
                        selected.add(piece)
                        remaining = available - piece.length
                    }
                    truncated = clipped || available < 0 || piece.length < value.length
                }
                activeLine = false
            }

            while (true) {
                checkActive()
                val count = reader.read(buffer)
                if (count < 0) break
                for (index in 0 until count) {
                    val ch = buffer[index]
                    if (previousCR && ch == '\n') {
                        previousCR = false
                        continue
                    }
                    previousCR = ch == '\r'
                    if (!activeLine) {
                        activeLine = true
                        line.setLength(0)
                        clipped = false
                    }
                    if (previousCR || ch == '\n') {
                        finishLine()
                    } else if (total < end && !truncated) {
                        // 多保留一个字符，判断截断位置是否位于代理对中间。
                        if (line.length <= limit) line.append(ch) else clipped = true
                    }
                }
            }
            if (activeLine) finishLine()
            if (total in 1 until start) {
                selected.add(line.toString().prefixWithin(limit))
                truncated = clipped || line.length > limit
            }
            return FileTextWindow(minOf(start, maxOf(1, total)) - 1, total, selected, truncated)
        }

        /** 本地 provider 无结尾分隔符，SSH 可能多附加一个。只在确知缺一行时还原真空行。 */
        fun providerLines(content: String, expected: Int, limit: Int): Pair<List<String>, Boolean> {
            if (expected <= 0) return emptyList<String>() to false
            val window = read(content.reader(), 1, expected, limit)
            if (!window.truncated && window.totalLines == expected - 1 &&
                (content.isEmpty() || content.last() == '\r' || content.last() == '\n')
            ) {
                return bound(window.lines + "", limit)
            }
            return window.lines to (window.truncated || window.totalLines > expected)
        }

        fun bound(lines: List<String>, limit: Int): Pair<List<String>, Boolean> {
            val selected = ArrayList<String>()
            var available = limit
            for (line in lines) {
                if (selected.isNotEmpty()) available--
                if (available < 0) return selected to true
                val piece = line.prefixWithin(available)
                if (piece.isNotEmpty() || line.isEmpty()) selected.add(piece)
                if (piece.length < line.length) return selected to true
                available -= piece.length
            }
            return selected to false
        }

        /** 前缀上限以原文件字节计，短读不等于 EOF，额外一个字节仅用于判断是否截断。 */
        fun readPrefix(input: InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
            require(maxBytes in 1 until Int.MAX_VALUE)
            val bytes = ByteArray(maxBytes + 1)
            var used = 0
            while (used < bytes.size) {
                val read = input.read(bytes, used, bytes.size - used)
                if (read < 0) break
                if (read == 0) throw java.io.IOException("No progress reading file")
                used += read
            }
            return bytes.copyOf(minOf(used, maxBytes)) to (used > maxBytes)
        }

        /** 非 EOF 时让解码器保留末尾未完成的序列，文件内部的非法字节仍按原合同显示替换字符。 */
        fun decodePrefix(bytes: ByteArray, truncated: Boolean): String {
            if (!truncated) return bytes.toString(Charsets.UTF_8)
            val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
            val output = CharBuffer.allocate(bytes.size)
            val status = decoder.decode(ByteBuffer.wrap(bytes), output, false)
            check(status.isUnderflow)
            output.flip()
            return output.toString()
        }
    }
}
