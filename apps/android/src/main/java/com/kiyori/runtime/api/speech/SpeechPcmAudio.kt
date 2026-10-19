package com.kiyori.runtime.api.speech

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 工作台和 provider 共用的完整音频边界；超限必须报错，不能识别一个被截断的前缀。 */
internal object SpeechPcmAudio {
    const val SAMPLE_RATE = 16_000
    const val BYTES_PER_SECOND = SAMPLE_RATE * 2
    const val MAX_BYTES = 25L * 1024 * 1024
    const val MAX_RESPONSE_BYTES = 1024L * 1024

    fun validate(file: File): Long = file.length().also { size ->
        require(size > 0 && size % 2L == 0L) { "音频为空或 PCM16 数据不完整" }
        require(size <= MAX_BYTES) { "音频超过 25 MiB PCM 上限，请选择更短的音频" }
    }

    fun wavHeader(size: Long): ByteArray {
        require(size in 2..MAX_BYTES && size % 2L == 0L)
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII)); putInt((size + 36).toInt())
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII)); putInt(16)
            putShort(1); putShort(1); putInt(SAMPLE_RATE); putInt(BYTES_PER_SECOND)
            putShort(2); putShort(16); put("data".toByteArray(Charsets.US_ASCII)); putInt(size.toInt())
        }.array()
    }

    suspend fun copy(input: File, output: OutputStream) = withContext(Dispatchers.IO) {
        input.inputStream().use { source ->
            val buffer = ByteArray(8192)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = source.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
            }
        }
    }

    suspend fun <T> withWav(pcm: File, block: suspend (File) -> T): T {
        val size = validate(pcm)
        val wav = File.createTempFile("speech-", ".wav", pcm.parentFile)
        try {
            withContext(Dispatchers.IO) {
                wav.outputStream().use { output -> output.write(wavHeader(size)); copy(pcm, output) }
            }
            return block(wav)
        } finally {
            wav.delete()
        }
    }
}
