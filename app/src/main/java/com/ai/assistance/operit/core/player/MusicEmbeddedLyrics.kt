package com.ai.assistance.operit.core.player

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 有界读取标签，不把整首音频复制到内存。支持 ID3 USLT、Vorbis/Opus comments 和 MP4 ©lyr。 */
internal fun readMusicEmbeddedLyrics(input: InputStream): String {
    val stream = input.buffered()
    stream.mark(16)
    val head = ByteArray(12)
    val count = stream.read(head)
    stream.reset()
    if (count < 4) return ""
    return when {
        head.copyOfRange(0, 3).toString(Charsets.US_ASCII) == "ID3" -> readId3Lyrics(DataInputStream(stream))
        head.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "fLaC" -> readFlacLyrics(DataInputStream(stream))
        head.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "OggS" -> readOggLyrics(DataInputStream(stream))
        count >= 8 && head.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp" -> readMp4Lyrics(DataInputStream(stream), Long.MAX_VALUE, 0)
        else -> ""
    }.trim('\u0000', '\uFEFF', ' ', '\n', '\r')
}

private const val TAG_LIMIT = 8 * 1024 * 1024
private fun DataInputStream.bytes(size: Int): ByteArray {
    require(size in 0..TAG_LIMIT) { "音乐标签超过读取限制" }
    return ByteArray(size).also(::readFully)
}
private fun synchsafe(bytes: ByteArray, offset: Int): Int {
    require((offset until offset + 4).all { bytes[it].toInt() and 128 == 0 })
    return (0..3).fold(0) { value, i -> (value shl 7) or bytes[offset + i].toInt() }
}
private fun readId3Lyrics(input: DataInputStream): String {
    val header = input.bytes(10)
    val version = header[3].toInt()
    if (version !in 3..4) return ""
    var tag = input.bytes(synchsafe(header, 6))
    if (header[5].toInt() and 128 != 0) {
        val result = ByteArrayOutputStream()
        tag.forEachIndexed { i, byte -> if (!(i > 0 && byte == 0.toByte() && tag[i - 1] == 0xff.toByte())) result.write(byte.toInt()) }
        tag = result.toByteArray()
    }
    var position = 0
    if (header[5].toInt() and 64 != 0) {
        if (tag.size < 4) return ""
        position = if (version == 4) synchsafe(tag, 0) else ByteBuffer.wrap(tag, 0, 4).int + 4
    }
    while (position >= 0 && position + 10 <= tag.size) {
        val id = tag.copyOfRange(position, position + 4).toString(Charsets.ISO_8859_1)
        val size = if (version == 4) synchsafe(tag, position + 4) else ByteBuffer.wrap(tag, position + 4, 4).int
        if (size <= 0 || size > tag.size - position - 10) break
        val flags = tag[position + 9].toInt() and 255
        if (id == "USLT" && flags == 0 && size >= 5) {
            val data = tag.copyOfRange(position + 10, position + 10 + size)
            val encoding = data[0].toInt()
            val wide = encoding == 1 || encoding == 2
            var start = 4
            while (start + (if (wide) 1 else 0) < data.size) {
                if (data[start] == 0.toByte() && (!wide || data[start + 1] == 0.toByte())) break
                start += if (wide) 2 else 1
            }
            start += if (wide) 2 else 1
            if (start < data.size) return data.copyOfRange(start, data.size).toString(when (encoding) {
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> Charsets.ISO_8859_1
            })
        }
        position += size + 10
    }
    return ""
}

private fun commentLyrics(bytes: ByteArray): String {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    fun field(): String {
        require(data.remaining() >= 4)
        val size = data.int
        require(size in 0..data.remaining())
        return ByteArray(size).also(data::get).toString(Charsets.UTF_8)
    }
    field() // vendor
    require(data.remaining() >= 4)
    val count = data.int
    require(count in 0..10000)
    repeat(count) {
        val entry = field()
        if (entry.substringBefore('=').uppercase() in setOf("LYRICS", "UNSYNCEDLYRICS")) return entry.substringAfter('=', "")
    }
    return ""
}
private fun readFlacLyrics(input: DataInputStream): String {
    input.bytes(4)
    var scanned = 0
    repeat(128) {
        val type = input.readUnsignedByte()
        val size = (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
        scanned += size
        require(scanned <= TAG_LIMIT)
        val body = input.bytes(size)
        if (type and 127 == 4) return commentLyrics(body)
        if (type and 128 != 0) return ""
    }
    return ""
}
private fun readOggLyrics(input: DataInputStream): String {
    val packet = ByteArrayOutputStream()
    var scanned = 0
    repeat(128) {
        val header = input.bytes(27)
        require(header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "OggS")
        val sizes = input.bytes(header[26].toInt() and 255)
        for (value in sizes) {
            val size = value.toInt() and 255
            scanned += size
            require(scanned <= TAG_LIMIT)
            packet.write(input.bytes(size))
            if (size < 255) {
                val data = packet.toByteArray()
                if (data.size >= 8 && data.copyOfRange(0, 8).toString(Charsets.US_ASCII) == "OpusTags") return commentLyrics(data.copyOfRange(8, data.size))
                if (data.size >= 7 && data[0] == 3.toByte() && data.copyOfRange(1, 7).toString(Charsets.US_ASCII) == "vorbis") return commentLyrics(data.copyOfRange(7, data.size))
                packet.reset()
                if (scanned > 512 * 1024) return ""
            }
        }
    }
    return ""
}

private fun readMp4Lyrics(input: DataInputStream, length: Long, depth: Int, parent: String = ""): String {
    require(depth <= 6)
    var remaining = length
    repeat(4096) {
        if (remaining < 8) return ""
        val size = try { input.readInt().toLong() and 0xffffffffL } catch (_: java.io.EOFException) { return "" }
        val type = input.bytes(4).toString(Charsets.ISO_8859_1)
        val headerSize = if (size == 1L) 16 else 8
        val total = if (size == 1L) input.readLong() else size
        if (total == 0L) return ""
        require(total >= headerSize && total <= remaining)
        val bodySize = total - headerSize
        if (type in setOf("moov", "udta", "meta", "ilst", "©lyr")) {
            // 只加载元数据容器；即使 moov 位于 mdat 之后也按 atom 长度跳过音频。
            require(bodySize <= TAG_LIMIT)
            val body = input.bytes(bodySize.toInt())
            val offset = if (type == "meta") 4 else 0
            require(body.size >= offset)
            val result = readMp4Lyrics(DataInputStream(ByteArrayInputStream(body, offset, body.size - offset)), (body.size - offset).toLong(), depth + 1, type)
            if (result.isNotEmpty()) return result
        } else if (type == "data" && parent == "©lyr") {
            require(bodySize in 8..TAG_LIMIT.toLong())
            val data = input.bytes(bodySize.toInt())
            val encoding = ByteBuffer.wrap(data, 0, 4).int and 0xffffff
            return data.copyOfRange(8, data.size).toString(if (encoding == 2) Charsets.UTF_16BE else Charsets.UTF_8)
        } else skipMusicBytes(input, bodySize)
        if (type == "©lyr") return ""
        remaining -= total
    }
    return ""
}
private fun skipMusicBytes(input: InputStream, count: Long) {
    var left = count
    while (left > 0) {
        val skipped = input.skip(left)
        if (skipped > 0) left -= skipped else { if (input.read() < 0) throw java.io.EOFException(); left-- }
    }
}
