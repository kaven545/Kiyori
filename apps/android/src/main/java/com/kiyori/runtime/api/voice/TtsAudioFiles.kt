package com.kiyori.runtime.api.voice

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object TtsAudioFiles {
    const val MAX_TEXT_CHARS = 50_000
    const val MAX_AUDIO_BYTES = 256L * 1024 * 1024
    const val SAMPLE_RATE = 24_000

    /** 不 trim、不丢标点，UTF-16 边界不能拆开代理对。平台请求保持小于共同上限。 */
    fun segments(text: String, limit: Int = 400): List<String> {
        require(limit >= 2)
        require(text.isNotBlank()) { "请输入需要合成的文字" }
        require(text.length <= MAX_TEXT_CHARS) { "文本超过 50,000 字符上限，请拆分文件" }
        val result = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + limit, text.length)
            if (end < text.length && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
            if (end < text.length) {
                val boundary = (end - 1 downTo start + limit / 2).firstOrNull { text[it] in "。！？；.!?;\n" }
                if (boundary != null) end = boundary + 1
            }
            result.add(text.substring(start, end)); start = end
        }
        return result
    }

    fun writeHeader(output: OutputStream, bytes: Long, sampleRate: Int = SAMPLE_RATE) {
        require(bytes in 0..MAX_AUDIO_BYTES && bytes % 2 == 0L)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt((36 + bytes).toInt()).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes.toInt())
        output.write(header.array())
    }

    fun writeWav(output: File, samples: ShortArray, sampleRate: Int) {
        output.outputStream().buffered().use { stream ->
            writeHeader(stream, samples.size.toLong() * 2, sampleRate)
            val buffer = ByteArray(8192)
            var offset = 0
            while (offset < samples.size) {
                val count = minOf(buffer.size / 2, samples.size - offset)
                repeat(count) { index ->
                    val sample = samples[offset + index].toInt()
                    buffer[index * 2] = sample.toByte(); buffer[index * 2 + 1] = (sample shr 8).toByte()
                }
                stream.write(buffer, 0, count * 2); offset += count
            }
        }
    }
}
