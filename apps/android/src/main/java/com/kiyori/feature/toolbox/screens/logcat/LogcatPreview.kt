package com.kiyori.feature.toolbox.screens.logcat

import java.io.File
import java.io.RandomAccessFile

/** 只展示有界尾部快照；完整历史继续由原日志 owner 和导出入口持有。 */
internal fun readLogTail(file: File, maxBytes: Int = 128 * 1024, maxLines: Int = 500): List<String> {
    require(maxBytes > 0 && maxLines > 0)
    RandomAccessFile(file, "r").use { input ->
        val start = (input.length() - maxBytes).coerceAtLeast(0)
        val startsAtLineBoundary = start == 0L || run { input.seek(start - 1); input.read() == 10 }
        input.seek(start)
        val bytes = ByteArray((input.length() - start).toInt())
        input.readFully(bytes)
        // 边界可能落在 UTF-8 字符或一行中间，丢掉首个不完整行，不能把乱码作为日志事实。
        val body = if (startsAtLineBoundary) bytes.toString(Charsets.UTF_8) else {
            val newline = bytes.indexOf(10)
            if (newline < 0) "" else bytes.copyOfRange(newline + 1, bytes.size).toString(Charsets.UTF_8)
        }
        return body.lineSequence().filter(String::isNotBlank).toList().takeLast(maxLines)
            .map(com.kiyori.platform.logging.KiyoriDiagnosticRedactor::redact)
    }
}
