package com.kiyori.runtime.api.voice.relay

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.provider.Settings
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfilesSnapshot
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

enum class TtsRelaySource(val label: String) {
    SYSTEM_TTS("系统 TTS"),
    HTTP_RELAY("HTTP 中转"),
    READER("内置阅读"),
    PREVIEW("试听测试"),
}

data class TtsRelayLogEntry(
    val id: Long,
    val timestampMs: Long,
    val source: TtsRelaySource,
    val profileName: String,
    val charCount: Int,
    val latencyMs: Long,
    val succeeded: Boolean,
    val errorSummary: String? = null,
)

data class KiyoriTtsRelayTelemetry(
    val httpServerRunning: Boolean = false,
    val httpPort: Int = KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT,
    val httpError: String? = null,
    val totalRequests: Long = 0L,
    val successRequests: Long = 0L,
    val failedRequests: Long = 0L,
    val totalLatencyMs: Long = 0L,
    val recentLogs: List<TtsRelayLogEntry> = emptyList(),
) {
    val averageLatencyMs: Long
        get() = if (successRequests > 0L) totalLatencyMs / successRequests else 0L
}

data class RelaySynthesisResult(
    val file: File,
    val mimeType: String,
    val profile: TtsProfile,
    val latencyMs: Long,
)

/**
 * Kiyori 统一 TTS 中转核心：
 * - 被 Android 系统 [KiyoriTtsRelayService]、本地 HTTP 中转 [KiyoriHttpTtsRelayServer]
 *   与 `:reader` 同 UID 桥接 [KiyoriTtsBridgeProvider] 共同复用；
 * - 唯一事实源仍为 [SpeechServiceProfilesPreferences] 与 [VoiceServiceFactory]；
 * - 统一处理文本清洗、防自递归检测、音频解码及脱敏遥测。
 */
object KiyoriTtsRelayEngine {
    private const val TAG = "KiyoriTtsRelayEngine"
    const val VOICE_NAME_PREFIX = "kiyori-profile-"
    internal const val DEFAULT_VOICE_NAME = "kiyori-default-zh-cn"
    private const val MAX_LOG_ENTRIES = 30
    private const val SYNTHESIS_TIMEOUT_MS = 90_000L

    private val logIdGen = AtomicLong(1L)
    private val _telemetry = MutableStateFlow(KiyoriTtsRelayTelemetry())
    val telemetry: StateFlow<KiyoriTtsRelayTelemetry> = _telemetry.asStateFlow()

    fun isKiyoriDefaultSystemTts(context: Context): Boolean {
        val defaultEngine = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH)
        }.getOrNull().orEmpty()
        return defaultEngine == context.packageName
    }

    fun voiceNameForProfile(profileId: String): String = "$VOICE_NAME_PREFIX$profileId"

    fun profileIdFromVoiceName(voiceName: String?): String? {
        val raw = voiceName?.trim().orEmpty()
        if (!raw.startsWith(VOICE_NAME_PREFIX)) return null
        return raw.removePrefix(VOICE_NAME_PREFIX).takeIf { it.isNotBlank() }
    }

    internal fun updateHttpServerState(running: Boolean, port: Int, error: String? = null) {
        _telemetry.update {
            it.copy(
                httpServerRunning = running,
                httpPort = port,
                httpError = error,
            )
        }
    }

    fun clearLogs() {
        _telemetry.update {
            it.copy(
                totalRequests = 0L,
                successRequests = 0L,
                failedRequests = 0L,
                totalLatencyMs = 0L,
                recentLogs = emptyList(),
            )
        }
    }

    suspend fun resolveProfile(
        context: Context,
        requestedProfileHint: String? = null,
        rejectSimpleTtsRecursion: Boolean = false,
    ): TtsProfile = resolveSynthesisProfile(
        context, TtsRelaySource.HTTP_RELAY, requestedProfileHint, rejectSimpleTtsRecursion,
    )

    internal fun configuredProfile(snapshot: TtsProfilesSnapshot, relayProfileId: String): TtsProfile? =
        if (relayProfileId.isBlank()) snapshot.current else snapshot.profiles.firstOrNull { it.id == relayProfileId }

    internal fun selectProfile(
        snapshot: TtsProfilesSnapshot,
        relayProfileId: String,
        source: TtsRelaySource,
        requestedProfileHint: String?,
    ): TtsProfile {
        val hint = requestedProfileHint?.trim().orEmpty()
        val profiles = snapshot.profiles
        if (hint.isEmpty() || (source == TtsRelaySource.SYSTEM_TTS && hint == DEFAULT_VOICE_NAME)) {
            return checkNotNull(configuredProfile(snapshot, relayProfileId)) {
                "固定的中转语音配置已失效，请重新选择。"
            }
        }

        // 阅读和试听传入的是固定 ID。失效后不能把同名配置或音色当成原目标。
        val profile = when {
            source == TtsRelaySource.READER || source == TtsRelaySource.PREVIEW ->
                profiles.firstOrNull { it.id == hint }
            hint.startsWith(VOICE_NAME_PREFIX) -> profileIdFromVoiceName(hint)?.let { id ->
                profiles.firstOrNull { it.id == id }
            }
            source == TtsRelaySource.HTTP_RELAY ->
                profiles.firstOrNull { it.id == hint }
                    ?: profiles.firstOrNull { it.name.equals(hint, ignoreCase = true) }
                    ?: profiles.firstOrNull { it.httpConfig.voiceId.equals(hint, ignoreCase = true) }
            else -> null
        }
        return requireNotNull(profile) { "指定的中转语音配置不存在，请检查语音目标。" }
    }

    private suspend fun resolveSynthesisProfile(
        context: Context,
        source: TtsRelaySource,
        requestedProfileHint: String?,
        rejectSimpleTtsRecursion: Boolean,
    ): TtsProfile {
        val appContext = context.applicationContext
        val snapshot = SpeechServiceProfilesPreferences(appContext).ttsProfilesSnapshotFlow.first()
        val relayConfig = KiyoriTtsRelayPreferences(appContext).getConfig()
        val resolved = selectProfile(snapshot, relayConfig.relayProfileId, source, requestedProfileHint)

        if (rejectSimpleTtsRecursion &&
            resolved.serviceType == VoiceServiceType.SIMPLE_TTS &&
            isKiyoriDefaultSystemTts(appContext)
        ) {
            throw IllegalStateException(
                "当前语音配置「${resolved.name}」使用系统 TTS，而 Kiyori 已被设为系统默认 TTS 引擎；" +
                    "继续中转会形成递归死循环，请切换为云端、自定义 HTTP 或本地 VITS 配置。",
            )
        }
        return resolved
    }

    fun applyCleanerRegexes(text: String, regexes: List<String>): String {
        var cleaned = text
        regexes.forEach { pattern ->
            if (pattern.isNotBlank()) {
                runCatching { cleaned = cleaned.replace(Regex(pattern), "") }
            }
        }
        return cleaned.trim()
    }

    suspend fun synthesizeToAudioFile(
        context: Context,
        rawText: String,
        source: TtsRelaySource,
        profileHint: String? = null,
        rateOverride: Float? = null,
        pitchOverride: Float? = null,
        outputFile: File,
        preferMp3: Boolean = false,
        rejectSimpleTtsRecursion: Boolean = false,
    ): RelaySynthesisResult = withContext(Dispatchers.IO) {
        val start = SystemClock.elapsedRealtime()
        var resolvedProfileName = "未解析"
        try {
            val profile = resolveSynthesisProfile(context, source, profileHint, rejectSimpleTtsRecursion)
            resolvedProfileName = "${profile.name} (${OfficialTtsPresets.title(profile.serviceType)})"
            val cleaned = applyCleanerRegexes(rawText, profile.cleanerRegexs)
            require(cleaned.isNotBlank()) { "待合成文本为空" }

            val rate = (rateOverride ?: profile.speechRate).coerceIn(0.4f, 3.0f)
            val pitch = (pitchOverride ?: profile.pitch).coerceIn(0.4f, 2.5f)

            outputFile.parentFile?.mkdirs()
            val rawOut = if (preferMp3) {
                File(outputFile.parentFile, "relay-raw-${UUID.randomUUID()}.audio")
            } else {
                outputFile
            }
            val engine = VoiceServiceFactory.createVoiceService(context.applicationContext, profile)
            try {
                check(withTimeout(30_000L) { engine.initialize() }) {
                    "语音引擎「${profile.name}」初始化失败"
                }
                withTimeout(SYNTHESIS_TIMEOUT_MS) {
                    engine.synthesizeToFile(cleaned, rawOut, rate, pitch)
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    runCatching { engine.shutdown() }
                }
            }

            check(rawOut.exists() && rawOut.length() > 0L) { "语音引擎未返回有效音频" }
            val detectedMime = detectAudioMime(rawOut)
            val finalMime = if (preferMp3 && detectedMime != "audio/mpeg") {
                try {
                    val encoded = FFmpegRuntimeClient.getInstance(context.applicationContext).executeArguments(
                        listOf(
                            "-nostdin", "-v", "error", "-i", rawOut.absolutePath,
                            "-c:a", "libmp3lame", "-b:a", "128k", "-y", outputFile.absolutePath,
                        ),
                    )
                    check(encoded.succeeded && outputFile.length() > 0L) { "MP3 转码失败" }
                    "audio/mpeg"
                } finally {
                    rawOut.delete()
                }
            } else {
                if (rawOut != outputFile) {
                    if (outputFile.exists()) outputFile.delete()
                    check(rawOut.renameTo(outputFile)) { "音频输出保存失败" }
                }
                detectedMime
            }

            val elapsed = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            recordLog(
                source = source,
                profileName = resolvedProfileName,
                charCount = cleaned.length,
                latencyMs = elapsed,
                succeeded = true,
            )
            RelaySynthesisResult(
                file = outputFile,
                mimeType = finalMime,
                profile = profile,
                latencyMs = elapsed,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val elapsed = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            val safeError = sanitizeError(error)
            KiyoriLogger.w(TAG, "TTS relay synthesis failed [$source]: $safeError")
            recordLog(
                source = source,
                profileName = resolvedProfileName,
                charCount = rawText.length,
                latencyMs = elapsed,
                succeeded = false,
                errorSummary = safeError,
            )
            throw error
        }
    }

    /**
     * 将合成后的音频文件（WAV / MP3 / AAC / OGG / M4A 等）解码为 16-bit PCM 流，
     * 供 Android [android.speech.tts.TextToSpeechService] 直接喂给 `SynthesisCallback`。
     */
    fun decodeAudioFileToPcm16(
        audioFile: File,
        isCancelled: () -> Boolean,
        onFormat: (sampleRate: Int, channelCount: Int) -> Unit,
        onPcmChunk: (buffer: ByteArray, length: Int) -> Unit,
    ) {
        if (tryStreamWavPcm16(audioFile, isCancelled, onFormat, onPcmChunk)) {
            return
        }
        decodeWithMediaCodec(audioFile, isCancelled, onFormat, onPcmChunk)
    }

    internal fun tryStreamWavPcm16(
        file: File,
        isCancelled: () -> Boolean,
        onFormat: (sampleRate: Int, channelCount: Int) -> Unit,
        onPcmChunk: (buffer: ByteArray, length: Int) -> Unit,
    ): Boolean {
        if (file.length() < 44L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val riffHeader = ByteArray(12)
                if (raf.read(riffHeader) != 12) return false
                if (String(riffHeader, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(riffHeader, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) {
                    return false
                }
                var audioFormat = -1
                var channels = 0
                var sampleRate = 0
                var bitsPerSample = 0
                var dataOffset = -1L
                var dataSize = -1L
                val chunkHeader = ByteArray(8)
                while (raf.filePointer + 8 <= raf.length()) {
                    if (raf.read(chunkHeader) != 8) break
                    val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                    val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .int
                        .toLong() and 0xFFFFFFFFL
                    when (chunkId) {
                        "fmt " -> {
                            if (chunkSize < 16L) return false
                            val fmtBytes = ByteArray(16)
                            if (raf.read(fmtBytes) != 16) return false
                            val buf = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                            audioFormat = buf.short.toInt() and 0xFFFF
                            channels = buf.short.toInt() and 0xFFFF
                            sampleRate = buf.int
                            buf.int // byteRate
                            buf.short // blockAlign
                            bitsPerSample = buf.short.toInt() and 0xFFFF
                            val remaining = chunkSize - 16L
                            if (remaining > 0L) raf.seek(raf.filePointer + remaining)
                        }
                        "data" -> {
                            dataOffset = raf.filePointer
                            dataSize = chunkSize.coerceAtMost(raf.length() - dataOffset)
                            break
                        }
                        else -> {
                            val padded = chunkSize + (chunkSize and 1L)
                            raf.seek((raf.filePointer + padded).coerceAtMost(raf.length()))
                        }
                    }
                }
                if (audioFormat != 1 || bitsPerSample != 16 || channels !in 1..2 ||
                    sampleRate !in 8_000..96_000 || dataOffset < 0L || dataSize <= 0L
                ) {
                    return false
                }
                onFormat(sampleRate, channels)
                raf.seek(dataOffset)
                var remaining = dataSize
                val chunk = ByteArray(8192)
                while (remaining > 0L && !isCancelled()) {
                    val toRead = minOf(chunk.size.toLong(), remaining).toInt()
                    val count = raf.read(chunk, 0, toRead)
                    if (count <= 0) break
                    onPcmChunk(chunk, count)
                    remaining -= count
                }
                true
            }
        }.getOrDefault(false)
    }

    private fun decodeWithMediaCodec(
        file: File,
        isCancelled: () -> Boolean,
        onFormat: (sampleRate: Int, channelCount: Int) -> Unit,
        onPcmChunk: (buffer: ByteArray, length: Int) -> Unit,
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = format
                    break
                }
            }
            check(trackIndex >= 0 && trackFormat != null) { "音频文件不包含可解码音轨" }
            extractor.selectTrack(trackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var startedCallback = false

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && !isCancelled()) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)!!
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (!startedCallback) {
                            onFormat(sampleRate, channelCount)
                            startedCallback = true
                        }
                    }
                    outputIndex >= 0 -> {
                        if (!startedCallback) {
                            onFormat(sampleRate, channelCount)
                            startedCallback = true
                        }
                        val outBuffer = codec.getOutputBuffer(outputIndex)
                        if (outBuffer != null && bufferInfo.size > 0 && !isCancelled()) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val pcm = ByteArray(bufferInfo.size)
                            outBuffer.get(pcm)
                            onPcmChunk(pcm, pcm.size)
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    internal fun detectAudioMime(file: File): String {
        val header = ByteArray(12)
        val count = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
        if (count >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'A'.code.toByte()
        ) {
            return "audio/wav"
        }
        if (count >= 4 &&
            header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
        ) {
            return "audio/ogg"
        }
        if (count >= 4 &&
            header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
        ) {
            return "audio/flac"
        }
        if (count >= 3 &&
            ((header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) ||
                (header[0] == 0xFF.toByte() && (header[1].toInt() and 0xE0) == 0xE0))
        ) {
            return "audio/mpeg"
        }
        return when (file.extension.lowercase()) {
            "wav" -> "audio/wav"
            "mp3" -> "audio/mpeg"
            "ogg", "opus" -> "audio/ogg"
            "m4a", "aac" -> "audio/mp4"
            else -> "audio/mpeg"
        }
    }

    private fun recordLog(
        source: TtsRelaySource,
        profileName: String,
        charCount: Int,
        latencyMs: Long,
        succeeded: Boolean,
        errorSummary: String? = null,
    ) {
        val entry = TtsRelayLogEntry(
            id = logIdGen.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            source = source,
            profileName = profileName,
            charCount = charCount,
            latencyMs = latencyMs,
            succeeded = succeeded,
            errorSummary = errorSummary,
        )
        _telemetry.update { state ->
            state.copy(
                totalRequests = state.totalRequests + 1L,
                successRequests = state.successRequests + if (succeeded) 1L else 0L,
                failedRequests = state.failedRequests + if (succeeded) 0L else 1L,
                totalLatencyMs = state.totalLatencyMs + if (succeeded) latencyMs else 0L,
                recentLogs = (listOf(entry) + state.recentLogs).take(MAX_LOG_ENTRIES),
            )
        }
    }

    internal fun sanitizeError(error: Throwable): String {
        val raw = error.message?.trim().orEmpty()
        if (raw.isEmpty()) return error::class.java.simpleName
        val cleaned = raw
            .replace(Regex("Bearer\\s+[A-Za-z0-9._\\-]+", RegexOption.IGNORE_CASE), "Bearer ***")
            .replace(Regex("https?://\\S+", RegexOption.IGNORE_CASE), "[URL]")
        return cleaned.take(160)
    }
}
