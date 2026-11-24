package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ProbedMediaInfo(
    val path: String,
    val displayName: String,
    val mediaType: MediaAssetType,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean,
)

internal data class SilenceInterval(
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

internal object MediaSmartAnalyzer {

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif")
    private val SILENCE_START_REGEX = Regex("""silence_start:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val SILENCE_END_REGEX = Regex("""silence_end:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val SHOWINFO_PTS_REGEX = Regex("""pts_time:([0-9]+(?:\.[0-9]+)?)""")

    suspend fun probeMedia(context: Context, path: String, displayNameOverride: String? = null): ProbedMediaInfo =
        withContext(Dispatchers.IO) {
            val file = File(path)
            require(file.isFile) { "文件不存在：$path" }
            val name = displayNameOverride?.takeIf { it.isNotBlank() } ?: file.name
            val ext = file.extension.lowercase()
            if (ext in IMAGE_EXTENSIONS) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, opts)
                return@withContext ProbedMediaInfo(
                    path = path,
                    displayName = name,
                    mediaType = MediaAssetType.IMAGE,
                    durationMs = 4_000L,
                    width = opts.outWidth.takeIf { it > 0 } ?: 1920,
                    height = opts.outHeight.takeIf { it > 0 } ?: 1080,
                    hasAudio = false,
                )
            }

            // Try MediaMetadataRetriever first for instant metadata; refine with FFprobe if missing.
            var durationMs = 0L
            var width = 0
            var height = 0
            var hasAudio = false
            var rotation = 0
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
            } catch (_: Exception) {
                // Fall through to FFprobe
            } finally {
                runCatching { retriever.release() }
            }

            if (rotation == 90 || rotation == 270) {
                val tmp = width
                width = height
                height = tmp
            }

            if (durationMs <= 0L || (width <= 0 && !hasAudio)) {
                val probed = runCatching {
                    FFmpegRuntimeClient.getInstance(context).probeMedia(path)
                }.getOrNull()
                val info = probed?.result?.mediaInformation
                if (info != null) {
                    val durSec = info.duration?.toDoubleOrNull()
                    if (durSec != null && durSec > 0.0) {
                        durationMs = (durSec * 1000.0).toLong()
                    }
                    val vStream = info.streams.firstOrNull { it.type.equals("video", ignoreCase = true) }
                    if (vStream != null) {
                        if ((vStream.width ?: 0) > 0) width = vStream.width!!
                        if ((vStream.height ?: 0) > 0) height = vStream.height!!
                    }
                    if (info.streams.any { it.type.equals("audio", ignoreCase = true) }) {
                        hasAudio = true
                    }
                }
            }

            ProbedMediaInfo(
                path = path,
                displayName = name,
                mediaType = MediaAssetType.VIDEO,
                durationMs = durationMs.coerceAtLeast(500L),
                width = width.takeIf { it > 0 } ?: 1920,
                height = height.takeIf { it > 0 } ?: 1080,
                hasAudio = hasAudio,
            )
        }

    /** Decodes mono 4kHz PCM via FFmpeg to generate real normalized RMS waveform bars for the timeline. */
    suspend fun extractWaveform(context: Context, path: String, barCount: Int = 64): List<Float> =
        withContext(Dispatchers.IO) {
            val safeBars = barCount.coerceIn(16, 160)
            val pcmFile = File(KiyoriPaths.mediaStudioCacheDir(context), "wf-${UUID.randomUUID()}.pcm")
            try {
                val response = FFmpegRuntimeClient.getInstance(context).executeArguments(
                    listOf(
                        "-nostdin", "-y",
                        "-i", path,
                        "-vn", "-ac", "1", "-ar", "4000",
                        "-f", "s16le", pcmFile.absolutePath,
                    ),
                )
                if (!response.succeeded || !pcmFile.isFile || pcmFile.length() < 4L) {
                    return@withContext emptyList()
                }
                val bytes = pcmFile.readBytes()
                computeWaveformBarsFromPcm16(bytes, safeBars)
            } finally {
                pcmFile.delete()
            }
        }

    internal fun computeWaveformBarsFromPcm16(pcmBytes: ByteArray, barCount: Int): List<Float> {
        val sampleCount = pcmBytes.size / 2
        if (sampleCount <= 0 || barCount <= 0) return emptyList()
        val buf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        val raw = FloatArray(barCount)
        val samplesPerBar = maxOf(1, sampleCount / barCount)
        var peak = 0.001f
        for (bar in 0 until barCount) {
            val start = bar * samplesPerBar
            val end = if (bar == barCount - 1) sampleCount else minOf(sampleCount, start + samplesPerBar)
            if (start >= sampleCount) break
            var sumSq = 0.0
            var count = 0
            for (i in start until end) {
                val sample = buf.getShort(i * 2).toFloat() / 32768f
                sumSq += (sample * sample).toDouble()
                count++
            }
            val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
            raw[bar] = rms
            if (rms > peak) peak = rms
        }
        return raw.map { (it / peak).coerceIn(0.06f, 1f) }
    }

    /** Detects silence segments in a clip using FFmpeg `silencedetect`. */
    suspend fun detectSilences(
        context: Context,
        path: String,
        noiseDb: Int = -34,
        minDurationSec: Double = 0.55,
    ): List<SilenceInterval> = withContext(Dispatchers.IO) {
        val response = FFmpegRuntimeClient.getInstance(context).executeArguments(
            listOf(
                "-nostdin",
                "-i", path,
                "-af", "silencedetect=noise=${noiseDb}dB:d=$minDurationSec",
                "-f", "null", "-",
            ),
        )
        parseSilenceDetectOutput(response.output)
    }

    internal fun parseSilenceDetectOutput(output: String): List<SilenceInterval> {
        val intervals = mutableListOf<SilenceInterval>()
        var pendingStart: Long? = null
        for (line in output.lineSequence()) {
            val startMatch = SILENCE_START_REGEX.find(line)
            if (startMatch != null) {
                pendingStart = (startMatch.groupValues[1].toDouble() * 1000.0).toLong()
            }
            val endMatch = SILENCE_END_REGEX.find(line)
            if (endMatch != null && pendingStart != null) {
                val endMs = (endMatch.groupValues[1].toDouble() * 1000.0).toLong()
                if (endMs > pendingStart) {
                    intervals += SilenceInterval(pendingStart, endMs)
                }
                pendingStart = null
            }
        }
        return intervals
    }

    /** Detects visual scene cut timestamps using FFmpeg `select='gt(scene,threshold)',showinfo`. */
    suspend fun detectSceneCuts(
        context: Context,
        path: String,
        threshold: Float = 0.35f,
    ): List<Long> = withContext(Dispatchers.IO) {
        val safeThreshold = threshold.coerceIn(0.15f, 0.85f)
        val response = FFmpegRuntimeClient.getInstance(context).executeArguments(
            listOf(
                "-nostdin",
                "-i", path,
                "-vf", "select='gt(scene,$safeThreshold)',showinfo",
                "-vsync", "vfr",
                "-f", "null", "-",
            ),
        )
        parseSceneCutOutput(response.output)
    }

    internal fun parseSceneCutOutput(output: String): List<Long> =
        output.lineSequence()
            .filter { it.contains("Parsed_showinfo") && it.contains("pts_time:") }
            .mapNotNull { line ->
                SHOWINFO_PTS_REGEX.find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { sec ->
                    (sec * 1000.0).toLong()
                }
            }
            .distinct()
            .sorted()
            .toList()

    /** Analyzes audio energy peaks to locate rhythmic beat timestamps for beat-synced editing. */
    suspend fun detectBeats(
        context: Context,
        path: String,
        durationMs: Long,
    ): List<Long> = withContext(Dispatchers.IO) {
        val windowCount = (durationMs / 120L).toInt().coerceIn(24, 300)
        val bars = extractWaveform(context, path, windowCount)
        if (bars.size < 6) return@withContext emptyList()
        val avg = bars.average().toFloat()
        val threshold = (avg * 1.38f).coerceIn(0.32f, 0.85f)
        val stepMs = durationMs.toDouble() / bars.size.toDouble()
        val beats = mutableListOf<Long>()
        var lastBeatMs = -500L
        for (i in 1 until bars.lastIndex) {
            if (bars[i] >= threshold && bars[i] >= bars[i - 1] && bars[i] > bars[i + 1]) {
                val ts = (i * stepMs).toLong()
                if (ts - lastBeatMs >= 380L) {
                    beats += ts
                    lastBeatMs = ts
                }
            }
        }
        beats
    }

    /** Captures a crisp PNG frame from a video at [positionMs] (for Freeze Frame or Cover Image). */
    suspend fun extractFrameToPng(
        context: Context,
        videoPath: String,
        positionMs: Long,
        targetFile: File,
    ): File = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        val retriever = MediaMetadataRetriever()
        val bitmap = try {
            retriever.setDataSource(videoPath)
            retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { retriever.release() }
        }
        if (bitmap != null) {
            FileOutputStream(targetFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
            }
            bitmap.recycle()
            return@withContext targetFile
        }
        // Fallback to FFmpeg frame extraction
        val response = FFmpegRuntimeClient.getInstance(context).executeArguments(
            listOf(
                "-nostdin", "-y",
                "-ss", MediaProjectCompiler.fmtSec(positionMs),
                "-i", videoPath,
                "-frames:v", "1",
                targetFile.absolutePath,
            ),
        )
        require(response.succeeded && targetFile.isFile && targetFile.length() > 0L) {
            "无法提取当前画面帧"
        }
        targetFile
    }

    /**
     * Generates timed subtitles from a media file using Kiyori's shared STT profile
     * (local Sherpa NCNN or user-configured online STT service).
     */
    suspend fun transcribeToSubtitles(
        context: Context,
        sourcePath: String,
        durationMs: Long,
        language: String = "zh",
        onProgress: (Float) -> Unit = {},
    ): List<TextOverlayItem> = withContext(Dispatchers.IO) {
        val pcmFile = File(KiyoriPaths.mediaStudioCacheDir(context), "stt-${UUID.randomUUID()}.pcm")
        try {
            onProgress(0.1f)
            val extract = FFmpegRuntimeClient.getInstance(context).executeArguments(
                listOf(
                    "-nostdin", "-y",
                    "-i", sourcePath,
                    "-vn", "-ac", "1", "-ar", "16000",
                    "-f", "s16le", pcmFile.absolutePath,
                ),
            )
            require(extract.succeeded && pcmFile.isFile && pcmFile.length() > 3200L) {
                "无法从素材提取有效音频进行字幕识别"
            }
            onProgress(0.25f)
            val prefs = SpeechServiceProfilesPreferences(context.applicationContext)
            val profile = prefs.getCurrentSttProfile()
            val speechService = SpeechServiceFactory.createSpeechService(context.applicationContext, profile)
            val transcript = speechService.transcribePcm(pcmFile, language) { sttProg ->
                onProgress(0.25f + sttProg.coerceIn(0f, 1f) * 0.7f)
            }
            require(transcript.isNotBlank()) { "未识别到可生成字幕的语音内容" }
            onProgress(1f)
            segmentTranscriptToSubtitles(transcript, durationMs)
        } finally {
            pcmFile.delete()
        }
    }

    /** Splits recognized text cleanly along punctuation boundaries proportional to character length. */
    internal fun segmentTranscriptToSubtitles(transcript: String, totalDurationMs: Long): List<TextOverlayItem> {
        val normalized = transcript.trim().replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return emptyList()
        val rawSegments = normalized
            .split(Regex("(?<=[。！？!?；;\\n])|(?<=[，,])\\s*"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        // Merge ultra-short fragments and wrap overly long lines
        val merged = mutableListOf<String>()
        for (seg in rawSegments) {
            val prev = merged.lastOrNull()
            if (prev != null && prev.length + seg.length <= 16 && !prev.endsWith("。") && !prev.endsWith("！") && !prev.endsWith("？")) {
                merged[merged.lastIndex] = prev + seg
            } else if (seg.length > 22) {
                seg.chunked(18).forEach { merged += it }
            } else {
                merged += seg
            }
        }

        val totalChars = merged.sumOf { it.length }.coerceAtLeast(1)
        val safeTotalMs = totalDurationMs.coerceAtLeast(merged.size * 800L)
        var cursorMs = 0L
        return merged.mapIndexed { idx, line ->
            val share = ((line.length.toDouble() / totalChars.toDouble()) * safeTotalMs).roundToInt().toLong()
            val endMs = if (idx == merged.lastIndex) safeTotalMs else (cursorMs + share.coerceAtLeast(600L)).coerceAtMost(safeTotalMs)
            val item = TextOverlayItem(
                text = line,
                timelineStartMs = cursorMs,
                timelineEndMs = endMs.coerceAtLeast(cursorMs + 300L),
                normalizedX = 0.5f,
                normalizedY = 0.86f,
                fontSizeSp = 32f,
                stylePreset = TextStylePreset.SUBTITLE_CLASSIC,
                textColorArgb = TextStylePreset.SUBTITLE_CLASSIC.textColorArgb,
                strokeColorArgb = TextStylePreset.SUBTITLE_CLASSIC.strokeColorArgb,
                strokeWidthPx = TextStylePreset.SUBTITLE_CLASSIC.strokeWidthPx,
                backgroundColorArgb = TextStylePreset.SUBTITLE_CLASSIC.backgroundColorArgb,
                animation = TextAnimation.FADE,
                isSubtitle = true,
            )
            cursorMs = endMs
            item
        }
    }

    /** Computes kept clip intervals after removing silence spans (for 1-tap "去气口" jump-cutting). */
    internal fun computeNonSilentSpans(
        trimStartMs: Long,
        trimEndMs: Long,
        silences: List<SilenceInterval>,
        paddingMs: Long = 80L,
        minClipMs: Long = 220L,
    ): List<Pair<Long, Long>> {
        if (silences.isEmpty()) return listOf(trimStartMs to trimEndMs)
        val sorted = silences
            .map { (it.startMs + paddingMs).coerceAtLeast(trimStartMs) to (it.endMs - paddingMs).coerceAtMost(trimEndMs) }
            .filter { it.second > it.first + 100L }
            .sortedBy { it.first }
        if (sorted.isEmpty()) return listOf(trimStartMs to trimEndMs)

        val kept = mutableListOf<Pair<Long, Long>>()
        var cursor = trimStartMs
        for ((sStart, sEnd) in sorted) {
            if (sStart - cursor >= minClipMs) {
                kept += cursor to sStart
            }
            cursor = maxOf(cursor, sEnd)
        }
        if (trimEndMs - cursor >= minClipMs) {
            kept += cursor to trimEndMs
        }
        return kept.ifEmpty { listOf(trimStartMs to trimEndMs) }
    }
}
