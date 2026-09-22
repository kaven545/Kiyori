package com.ai.assistance.operit.ui.features.documents

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** 文本阅读与原生办公共用压缩包边界。只读内存/流，不解压到文件路径。 */
internal class DocumentZipArchive(file: File, private val entryLimit: Long = DOCUMENT_READ_LIMIT.toLong(),
    private val totalLimit: Long = DOCUMENT_FILE_LIMIT.toLong(), private val entriesLimit: Int = 10000) : AutoCloseable {
    private val zip = ZipFile(file)
    private var consumed = 0L

    init {
        try {
            val names = HashSet<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                require(names.size < entriesLimit) { "压缩包条目过多" }
                require(names.add(name)) { "压缩包有重复条目" }
                require(name.isNotEmpty() && !name.startsWith('/') && '\\' !in name && '\u0000' !in name &&
                    name.removeSuffix("/").split('/').none { it == ".." || it == "." || it.isEmpty() }) { "压缩包包含不安全路径" }
            }
        } catch (failure: Exception) { zip.close(); throw failure }
    }

    fun contains(path: String): Boolean = zip.getEntry(path) != null

    /** 小说正文走流式解码；完整消费后验证实际长度和 CRC，不能相信 ZIP 的声明。 */
    fun open(path: String): java.io.InputStream {
        val entry = requireNotNull(zip.getEntry(path)) { "文档缺少必要内容：$path" }
        require(!entry.isDirectory && entry.size >= 0 && entry.crc >= 0) { "文档条目不是有效文件" }
        return object : java.io.FilterInputStream(zip.getInputStream(entry)) {
            private val crc = CRC32()
            private var size = 0L
            private fun received(count: Int) {
                if (count < 0) require(size == entry.size && crc.value == entry.crc) { "压缩包条目已损坏，长度或 CRC 不匹配" }
                else {
                    size += count; consumed += count
                    require(size <= entryLimit && consumed <= totalLimit) { "文档解压内容超过读取上限" }
                }
            }
            override fun read(): Int {
                val value = `in`.read()
                if (value >= 0) crc.update(value)
                received(if (value < 0) -1 else 1)
                return value
            }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                val count = `in`.read(bytes, offset, length)
                if (count > 0) crc.update(bytes, offset, count)
                received(count)
                return count
            }
        }
    }

    fun read(path: String, limit: Int = DOCUMENT_READ_LIMIT): ByteArray {
        val entry = requireNotNull(zip.getEntry(path)) { "文档缺少必要内容：$path" }
        require(!entry.isDirectory && entry.size in 0..minOf(limit.toLong(), entryLimit)) { "文档条目超过读取上限或不是文件" }
        val output = ByteArrayOutputStream()
        readEntry(entry) { buffer, size ->
            require(output.size().toLong() + size <= limit) { "文档条目超过读取上限" }
            output.write(buffer, 0, size)
        }
        return output.toByteArray()
    }

    fun verifyAll() {
        val entries = zip.entries()
        while (entries.hasMoreElements()) readEntry(entries.nextElement()) { _, _ -> }
    }

    private fun readEntry(entry: ZipEntry, consume: (ByteArray, Int) -> Unit) {
        require(entry.size in 0..entryLimit && entry.crc >= 0) { "文档条目大小或校验信息无效" }
        var actual = 0L
        val crc = CRC32()
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                actual += size
                consumed += size
                require(actual <= entryLimit && consumed <= totalLimit) { "文档解压内容超过读取上限" }
                crc.update(buffer, 0, size)
                consume(buffer, size)
            }
        }
        require(actual == entry.size && crc.value == entry.crc) { "压缩包条目已损坏，长度或 CRC 不匹配" }
    }

    override fun close() = zip.close()
}
