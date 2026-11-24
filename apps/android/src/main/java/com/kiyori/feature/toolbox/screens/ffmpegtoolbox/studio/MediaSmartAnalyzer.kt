package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
                durationMs = durationMs.coerceAtLeast(200L),
                width = width.takeIf { it > 0 } ?: 1920,
                height = height.takeIf { it > 0 } ?: 1080,
                hasAudio = hasAudio,
            )
        }

    /**
     * Streams mono 4kHz PCM via FFmpeg in bounded 32KB chunks (zero whole-file readBytes OOM risk, F23/F27)
     * and supports up to 1024 bars for high-resolution beat detection and trimmed waveform slicing.
     */
    suspend fun extractWaveform(
        context: Context,
        path: String,
        barCount: Int = 96,
        trimStartMs: Long = 0L,
        trimEndMs: Long? = null,
    ): List<Float> = withContext(Dispatchers.IO) {
        val safeBars = barCount.coerceIn(16, 1024)
        val pcmFile = File(KiyoriPaths.mediaStudioCacheDir(context), "wf-${UUID.randomUUID()}.pcm")
        try {
            val args = mutableListOf("-nostdin", "-y")
            if (trimStartMs > 0L) {
                args += listOf("-ss", MediaProjectCompiler.fmtSec(trimStartMs))
            }
            if (trimEndMs != null && trimEndMs > trimStartMs + 50L) {
                args += listOf("-t", MediaProjectCompiler.fmtSec(trimEndMs - trimStartMs))
            }
            args += listOf(
                "-i", path,
                "-vn", "-ac", "1", "-ar", "4000",
                "-f", "s16le", pcmFile.absolutePath,
            )
            val response = FFmpegRuntimeClient.getInstance(context).executeArguments(args)
            if (!response.succeeded || !pcmFile.isFile || pcmFile.length() < 4L) {
                return@withContext emptyList()
            }
            computeWaveformBarsStreaming(pcmFile, safeBars)
        } finally {
            runCatching { pcmFile.delete() }
        }
    }

    internal fun computeWaveformBarsStreaming(pcmFile: File, barCount: Int): List<Float> {
        val totalSamples = pcmFile.length() / 2L
        if (totalSamples <= 0L || barCount <= 0) return emptyList()
        val sumSq = DoubleArray(barCount)
        val counts = LongArray(barCount)
        val buffer = ByteArray(32 * 1024)
        var sampleIndex = 0L

        BufferedInputStream(FileInputStream(pcmFile), 32 * 1024).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                val usable = read - (read % 2)
                var offset = 0
                while (offset < usable) {
                    val lo = buffer[offset].toInt() and 0xFF
                    val hi = buffer[offset + 1].toInt()
                    val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
                    val bar = ((sampleIndex * barCount) / totalSamples).toInt().coerceIn(0, barCount - 1)
                    sumSq[bar] += sample * sample
                    counts[bar]++
                    sampleIndex++
                    offset += 2
                }
            }
        }

        val raw = FloatArray(barCount)
        var peak = 0.0005f
        for (b in 0 until barCount) {
            val rms = if (counts[b] > 0L) sqrt(sumSq[b] / counts[b]).toFloat() else 0f
            raw[b] = rms
            if (rms > peak) peak = rms
        }
        // Keep true silence near 0 (0.01f) instead of inflating silent regions to high bars
        return raw.map { rms ->
            if (rms < 0.001f) 0.01f else (rms / peak).coerceIn(0.02f, 1f)
        }
    }

    internal fun computeWaveformBarsFromPcm16(pcmBytes: ByteArray, barCount: Int): List<Float> {
        val sampleCount = pcmBytes.size / 2
        if (sampleCount <= 0 || barCount <= 0) return emptyList()
        val buf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        val raw = FloatArray(barCount)
        val samplesPerBar = maxOf(1, sampleCount / barCount)
        var peak = 0.0005f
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
        return raw.map { rms -> if (rms < 0.001f) 0.01f else (rms / peak).coerceIn(0.02f, 1f) }
    }

    /** Detects silence segments in a clip using FFmpeg `silencedetect`; fails visibly on FFmpeg error (F23). */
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
        require(response.succeeded) {
            "FFmpeg 静音检测执行失败 (code=${response.result.returnCode})：${response.output.takeLast(240)}"
        }
        parseSilenceDetectOutput(response.output)
    }

    internal fun parseSilenceDetectOutput(output: String, fallbackEndMs: Long? = null): List<SilenceInterval> {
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
        // Handle trailing silence that runs until EOF without an explicit silence_end line
        if (pendingStart != null && fallbackEndMs != null && fallbackEndMs > pendingStart) {
            intervals += SilenceInterval(pendingStart, fallbackEndMs)
        }
        return intervals
    }

    /** Detects visual scene cut timestamps using FFmpeg; fails visibly on FFmpeg error (F23). */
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
        require(response.succeeded) {
            "FFmpeg 场景切换检测失败 (code=${response.result.returnCode})：${response.output.takeLast(240)}"
        }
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

    /**
     * High-resolution onset-flux beat detector supporting trimmed intervals & speed mapping (F23).
     * Uses positive energy flux with local adaptive windowing (no 160-bar truncation).
     */
    suspend fun detectBeats(
        context: Context,
        path: String,
        durationMs: Long,
        trimStartMs: Long = 0L,
        trimEndMs: Long? = null,
        speed: Float = 1f,
    ): List<Long> = withContext(Dispatchers.IO) {
        val sourceDurMs = ((trimEndMs ?: (trimStartMs + durationMs)) - trimStartMs).coerceAtLeast(300L)
        val windowCount = (sourceDurMs / 60L).toInt().coerceIn(32, 1024)
        val bars = extractWaveform(context, path, windowCount, trimStartMs, trimStartMs + sourceDurMs)
        detectBeatsFromEnvelope(bars, sourceDurMs, speed.coerceIn(0.25f, 4f))
    }

    internal fun detectBeatsFromEnvelope(
        bars: List<Float>,
        sourceDurationMs: Long,
        speed: Float = 1f,
    ): List<Long> {
        if (bars.size < 8 || sourceDurationMs <= 0L) return emptyList()
        // Positive energy flux (onset strength)
        val flux = FloatArray(bars.size)
        for (i in 1 until bars.size) {
            flux[i] = maxOf(0f, bars[i] - bars[i - 1])
        }
        val windowHalf = 6
        val stepSrcMs = sourceDurationMs.toDouble() / bars.size.toDouble()
        val beats = mutableListOf<Long>()
        var lastBeatTlMs = -400L

        for (i in 1 until bars.lastIndex) {
            val lo = (i - windowHalf).coerceAtLeast(0)
            val hi = (i + windowHalf).coerceAtMost(bars.lastIndex)
            var localSum = 0f
            for (k in lo..hi) localSum += flux[k]
            val localAvg = localSum / (hi - lo + 1)
            val threshold = maxOf(0.08f, localAvg * 1.85f)
            if (flux[i] >= threshold && flux[i] >= flux[i - 1] && flux[i] > flux[i + 1] && bars[i] >= 0.18f) {
                val srcMs = (i * stepSrcMs).toLong()
                val tlMs = (srcMs / speed).toLong()
                if (tlMs - lastBeatTlMs >= 320L) {
                    beats += tlMs
                    lastBeatTlMs = tlMs
                }
            }
        }
        return beats
    }

    /** Captures a raw source PNG frame from a video at [positionMs] (for Freeze Frame). */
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
        } catch (_: Exception) {
            null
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

    /** Captures the TRUE COMPOSITE frame at [atMs] including color grading, transforms, PiP & text overlays (F20). */
    suspend fun renderCompositeFrameToPng(
        context: Context,
        project: MediaProject,
        atMs: Long,
        targetFile: File,
    ): File = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        val sessionDir = File(KiyoriPaths.mediaStudioCacheDir(context), "cover-${UUID.randomUUID()}")
        sessionDir.mkdirs()
        try {
            val (outW, outH) = project.resolveCanvasDimensions(project.resolution)
            val resolved = MediaRenderPlan.resolve(project)
            val renderedTexts = if (resolved.visibleTexts.isNotEmpty()) {
                MediaOverlayRenderer.renderAll(resolved.visibleTexts, outW, outH, File(sessionDir, "txt"))
            } else emptyList()
            val renderedMasks = if (resolved.visibleOverlays.isNotEmpty()) {
                MediaOverlayRenderer.renderOverlayMasks(resolved.visibleOverlays, outW, outH, File(sessionDir, "msk"))
            } else emptyMap()
            val plan = MediaProjectCompiler.compileSingleFrame(
                project = project,
                atMs = atMs,
                outputPath = targetFile.absolutePath,
                renderedTextLayers = renderedTexts,
                renderedOverlayMasks = renderedMasks,
            )
            val response = FFmpegRuntimeClient.getInstance(context).executeArguments(plan.arguments)
            require(response.succeeded && targetFile.isFile && targetFile.length() > 0L) {
                "合成封面帧失败：${response.output.takeLast(240)}"
            }
            targetFile
        } finally {
            runCatching { sessionDir.deleteRecursively() }
        }
    }

    /**
     * Generates speech-segment-aligned subtitles from the ACTUAL mixed project timeline audio
     * (respecting all clips, trims, speeds, reverses, transitions, and active audio tracks, F22).
     * Splits timeline audio by real acoustic speech intervals via `silencedetect`, then transcribes
     * each speech segment through Kiyori's shared STT profile so timestamps match real speech boundaries.
     */
    suspend fun transcribeProjectTimelineToSubtitles(
        context: Context,
        project: MediaProject,
        rangeStartMs: Long = 0L,
        rangeEndMs: Long = project.totalDurationMs,
        language: String = "zh",
        onProgress: (Float) -> Unit = {},
    ): List<TextOverlayItem> = withContext(Dispatchers.IO) {
        val safeStart = rangeStartMs.coerceIn(0L, project.totalDurationMs)
        val safeEnd = rangeEndMs.coerceIn(safeStart + 200L, maxOf(project.totalDurationMs, safeStart + 200L))
        val spanMs = safeEnd - safeStart
        val sessionDir = File(KiyoriPaths.mediaStudioCacheDir(context), "stt-${UUID.randomUUID()}")
        sessionDir.mkdirs()
        val fullPcm = File(sessionDir, "timeline_mix_16k.pcm")

        try {
            onProgress(0.08f)
            val pcmPlan = MediaProjectCompiler.compileTimelinePcmForStt(
                project = project,
                outputPcmPath = fullPcm.absolutePath,
                rangeStartMs = safeStart,
                rangeEndMs = safeEnd,
            )
            val extract = FFmpegRuntimeClient.getInstance(context).executeArguments(pcmPlan.arguments)
            require(extract.succeeded && fullPcm.isFile && fullPcm.length() > 3200L) {
                "无法从当前工程时间轴提取有效混音用于字幕识别"
            }

            onProgress(0.18f)
            // Detect speech intervals on the mixed 16kHz PCM so subtitles align to REAL acoustic boundaries
            val silenceResp = FFmpegRuntimeClient.getInstance(context).executeArguments(
                listOf(
                    "-nostdin",
                    "-f", "s16le", "-ar", "16000", "-ac", "1", "-i", fullPcm.absolutePath,
                    "-af", "silencedetect=noise=-34dB:d=0.45",
                    "-f", "null", "-",
                ),
            )
            val silences = if (silenceResp.succeeded) {
                parseSilenceDetectOutput(silenceResp.output, fallbackEndMs = spanMs)
            } else {
                emptyList()
            }
            val speechIntervals = computeNonSilentSpans(
                trimStartMs = 0L,
                trimEndMs = spanMs,
                silences = silences,
                paddingMs = 60L,
                minClipMs = 280L,
            ).ifEmpty { listOf(0L to spanMs) }

            val prefs = SpeechServiceProfilesPreferences(context.applicationContext)
            val profile = prefs.getCurrentSttProfile()
            val speechService = SpeechServiceFactory.createSpeechService(context.applicationContext, profile)

            val results = mutableListOf<TextOverlayItem>()
            val bytesPerMs = 32L // 16000 Hz * 2 bytes / 1000 ms

            speechIntervals.forEachIndexed { segIdx, (segStartMs, segEndMs) ->
                ensureActive()
                val segFile = File(sessionDir, "seg_$segIdx.pcm")
                val byteStart = (segStartMs * bytesPerMs).coerceIn(0L, fullPcm.length())
                val byteEnd = (segEndMs * bytesPerMs).coerceIn(byteStart, fullPcm.length())
                val byteLen = (byteEnd - byteStart).toInt()
                if (byteLen < 3200) return@forEachIndexed

                FileInputStream(fullPcm).use { fis ->
                    fis.skip(byteStart)
                    val segBytes = ByteArray(byteLen)
                    var offset = 0
                    while (offset < byteLen) {
                        val r = fis.read(segBytes, offset, byteLen - offset)
                        if (r <= 0) break
                        offset += r
                    }
                    FileOutputStream(segFile).use { fos -> fos.write(segBytes, 0, offset) }
                }

                val baseProg = 0.22f + (segIdx.toFloat() / speechIntervals.size.toFloat()) * 0.72f
                val stepSpan = 0.72f / speechIntervals.size.toFloat()
                val segTranscript = runCatching {
                    speechService.transcribePcm(segFile, language) { subProg ->
                        onProgress((baseProg + subProg.coerceIn(0f, 1f) * stepSpan).coerceIn(0.22f, 0.96f))
                    }
                }.getOrDefault("").trim()
                runCatching { segFile.delete() }

                if (segTranscript.isNotBlank()) {
                    val segItems = segmentTranscriptToSubtitles(
                        transcript = segTranscript,
                        totalDurationMs = (segEndMs - segStartMs).coerceAtLeast(250L),
                        baseOffsetMs = safeStart + segStartMs,
                        timingSource = SubtitleTimingSource.SPEECH_SEGMENT_ALIGNED,
                    )
                    results += segItems
                }
            }

            require(results.isNotEmpty()) { "未在所选时间范围内识别到可生成字幕的人声内容" }
            onProgress(1f)
            results.sortedBy { it.timelineStartMs }
        } finally {
            runCatching { sessionDir.deleteRecursively() }
        }
    }

    /** Splits recognized text cleanly along punctuation boundaries bounded strictly within [baseOffsetMs, baseOffsetMs + totalDurationMs]. */
    internal fun segmentTranscriptToSubtitles(
        transcript: String,
        totalDurationMs: Long,
        baseOffsetMs: Long = 0L,
        timingSource: SubtitleTimingSource = SubtitleTimingSource.ESTIMATED,
    ): List<TextOverlayItem> {
        val normalized = transcript.trim().replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return emptyList()
        val rawSegments = normalized
            .split(Regex("(?<=[。！？!?；;\\n])|(?<=[，,])\\s*"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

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
        val safeTotalMs = totalDurationMs.coerceAtLeast(200L)
        val absEndLimit = baseOffsetMs + safeTotalMs
        var cursorMs = baseOffsetMs
        return merged.mapIndexed { idx, line ->
            val share = ((line.length.toDouble() / totalChars.toDouble()) * safeTotalMs).roundToInt().toLong()
            val endMs = if (idx == merged.lastIndex) {
                absEndLimit
            } else {
                val minRemaining = (merged.lastIndex - idx) * 120L
                val maxEnd = (absEndLimit - minRemaining).coerceAtLeast(cursorMs + 120L)
                (cursorMs + share.coerceAtLeast(180L)).coerceAtMost(maxEnd)
            }
            val item = TextOverlayItem(
                text = line,
                timelineStartMs = cursorMs.coerceAtMost(absEndLimit - 100L),
                timelineEndMs = endMs.coerceIn(cursorMs + 100L, absEndLimit.coerceAtLeast(cursorMs + 100L)),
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
                timingSource = timingSource,
            )
            cursorMs = item.timelineEndMs
            item
        }
    }

    /**
     * Computes kept clip intervals after removing silence spans.
     * Properly handles leading/trailing silence (single trimmed span) AND all-silent clips (empty list, F23).
     */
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
            .filter { it.second > it.first + 80L }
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
        return kept
    }
}
