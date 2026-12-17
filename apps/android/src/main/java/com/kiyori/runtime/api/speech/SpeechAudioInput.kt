package com.kiyori.runtime.api.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal object SpeechAudioInput {
    @SuppressLint("MissingPermission")
    suspend fun record(
        output: File,
        stopped: AtomicBoolean,
        audioSource: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION,
        onAudio: suspend (ByteArray) -> Unit = {},
        onLevel: (Float, Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val minimum = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "无法初始化麦克风缓冲区" }
        val voiceCallActive = SpeechVoiceCallAudioPolicy.isVoiceCallActive
        val effectiveAudioSource =
            if (voiceCallActive && audioSource == MediaRecorder.AudioSource.VOICE_RECOGNITION) {
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            } else {
                audioSource
            }
        val recorder = AudioRecord(
            effectiveAudioSource,
            16_000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimum * 2, 6400),
        )
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        var agc: AutomaticGainControl? = null
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "麦克风不可用或正在被占用" }
            if (voiceCallActive) {
                val sessionId = recorder.audioSessionId
                runCatching {
                    if (AcousticEchoCanceler.isAvailable()) {
                        aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                    }
                }
                runCatching {
                    if (NoiseSuppressor.isAvailable()) {
                        ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                    }
                }
                runCatching {
                    if (AutomaticGainControl.isAvailable()) {
                        agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                    }
                }
            }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "无法开始录音" }
            output.outputStream().use { stream ->
                val buffer = ShortArray(1600)
                val bytes = ByteArray(buffer.size * 2)
                var size = 0L
                while (!stopped.get()) {
                    currentCoroutineContext().ensureActive()
                    // 非阻塞读取使取消无需等待 AudioRecord 的阻塞 read，也无需跨线程 release。
                    val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
                    check(count >= 0) { "麦克风读取失败（$count）" }
                    if (count == 0) { delay(10); continue }
                    check(size + count * 2 <= SpeechPcmAudio.MAX_BYTES) { "录音超过 25 MiB PCM 上限" }
                    var sum = 0.0
                    repeat(count) { index ->
                        val sample = buffer[index].toInt()
                        bytes[index * 2] = sample.toByte()
                        bytes[index * 2 + 1] = (sample shr 8).toByte()
                        sum += (sample / 32768.0) * (sample / 32768.0)
                    }
                    stream.write(bytes, 0, count * 2)
                    onAudio(bytes.copyOf(count * 2))
                    size += count * 2
                    onLevel((sqrt(sum / count) * 5).toFloat().coerceIn(0f, 1f), size / 32)
                }
            }
            SpeechPcmAudio.validate(output)
        } finally {
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { agc?.release() }
            try { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() }
            finally { recorder.release() }
        }
    }

    suspend fun decode(context: Context, uri: Uri, directory: File): File = withContext(Dispatchers.IO) {
        val source = File(directory, "selected-audio")
        context.contentResolver.openInputStream(uri)?.use { input ->
            source.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var size = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    require(size <= SpeechPcmAudio.MAX_BYTES) { "原音频文件超过 25 MiB，请选择更小的文件" }
                    output.write(buffer, 0, count)
                }
                require(size > 0) { "音频文件为空" }
            }
        } ?: error("无法读取所选音频，请重新选择")
        val pcm = File(directory, "audio.pcm")
        // 多解码一秒作为超限哨兵。达到上限即拒绝，绝不把限时解码的前缀交付给 provider。
        val limitSeconds = SpeechPcmAudio.MAX_BYTES / SpeechPcmAudio.BYTES_PER_SECOND + 1
        val response = FFmpegRuntimeClient.getInstance(context).executeArguments(listOf(
            "-nostdin", "-v", "error", "-protocol_whitelist", "file,pipe", "-i", source.absolutePath,
            "-map", "0:a:0", "-vn", "-t", limitSeconds.toString(), "-ac", "1", "-ar", "16000",
            "-c:a", "pcm_s16le", "-f", "s16le", "-y", pcm.absolutePath,
        ))
        check(response.succeeded) { "无法解码所选音频，请确认文件完整且包含音轨" }
        SpeechPcmAudio.validate(pcm)
        source.delete()
        pcm
    }
}
