package com.kiyori.platform.logging

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.nio.file.StandardCopyOption
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 复用日志写入队列。等待已开始的文件操作结束后才返回，调用者可安全清理快照。 */
internal suspend fun <T> awaitLogFileOperation(executor: ExecutorService, operation: () -> T): T =
    withContext(Dispatchers.IO) {
        try {
            executor.submit<T> { operation() }.get()
        } catch (error: ExecutionException) {
            throw (error.cause ?: error)
        }
    }

internal fun copyApplicationLogFile(source: File, destination: File): Boolean {
    if (!Files.exists(source.toPath(), NOFOLLOW_LINKS)) return false
    require(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS)) { "Application log is not a regular file" }
    source.inputStream().use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
    return true
}

internal fun readApplicationLogTailFile(source: File, maximumBytes: Int): String {
    require(maximumBytes in 1..2 * 1024 * 1024)
    if (!Files.exists(source.toPath(), NOFOLLOW_LINKS)) return ""
    require(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS)) { "Application log is not a regular file" }
    return java.io.RandomAccessFile(source, "r").use { input ->
        val size = input.length()
        val start = (size - maximumBytes).coerceAtLeast(0)
        val boundary = start == 0L || run { input.seek(start - 1); input.read() == 10 }
        input.seek(start)
        val bytes = ByteArray((size - start).toInt())
        input.readFully(bytes)
        val text = bytes.toString(Charsets.UTF_8)
        // 任意偏移可能落在 UTF-8 字符中间；丢弃截断行后只交付完整事件。
        if (boundary) text else text.substringAfter('\n', "")
    }
}

internal fun clearApplicationLogFile(source: File) {
    if (!Files.exists(source.toPath(), NOFOLLOW_LINKS)) return
    require(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS)) { "Application log is not a regular file" }
    Files.delete(source.toPath())
}

private val applicationLogMutationLock = Any()

/** 独立锁文件不会随日志原子替换而换 inode，生成子进程的追加与主进程清理共用此锁。 */
internal fun <T> withApplicationLogLock(source: File, operation: () -> T): T = synchronized(applicationLogMutationLock) {
    val lock = File(source.parentFile, ".application-log.lock")
    require(!Files.isSymbolicLink(lock.toPath())) { "Application log lock is invalid" }
    FileChannel.open(lock.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS).use { channel ->
        channel.lock().use { operation() }
    }
}

/** 只删除 Anima 的单行结构化事件/计时，逐字节保留其他日志与最后一个无换行片段。 */
internal fun clearAnimaDiagnosticLogFile(source: File) {
    if (!Files.exists(source.toPath(), NOFOLLOW_LINKS)) return
    require(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS)) { "Application log is not a regular file" }
    val temporary = File(source.parentFile, ".anima-log-${java.util.UUID.randomUUID()}.tmp")
    val marker = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9:.]+ [VDIWEAF]/(?:AnimaDiagnostic|AnimaTiming): ")
    try {
        source.inputStream().buffered().use { input -> temporary.outputStream().buffered().use { output ->
            // 只检查行首的有界前缀；任意长消息都不累积进内存。
            var start = true
            var drop = false
            val prefix = java.io.ByteArrayOutputStream(160)
            while (true) {
                val byte = input.read()
                if (byte < 0) {
                    if (start) { val bytes = prefix.toByteArray(); if (!marker.containsMatchIn(bytes.toString(Charsets.UTF_8))) output.write(bytes) }
                    break
                }
                if (start) {
                    prefix.write(byte)
                    if (byte == 10 || prefix.size() == 160) {
                        val bytes = prefix.toByteArray()
                        drop = marker.containsMatchIn(bytes.toString(Charsets.UTF_8))
                        if (!drop) output.write(bytes)
                        start = false; prefix.reset()
                    }
                } else if (!drop) output.write(byte)
                if (byte == 10) { start = true; drop = false }
            }
        } }
        Files.move(temporary.toPath(), source.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { Files.deleteIfExists(temporary.toPath()) }
}
