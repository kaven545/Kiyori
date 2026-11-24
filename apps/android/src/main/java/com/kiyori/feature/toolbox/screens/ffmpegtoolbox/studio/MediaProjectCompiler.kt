package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class RenderedTextLayer(
    val item: TextOverlayItem,
    val imagePath: String,
    val xPx: Int,
    val yPx: Int,
)

internal data class CompiledFfmpegPlan(
    val arguments: List<String>,
    val outputWidth: Int,
    val outputHeight: Int,
    val expectedDurationMs: Long,
    val description: String,
)

/**
 * Pure deterministic FFmpeg n9.0.1 compiler for Kiyori Media Studio.
 * Respects Kiyori's native codec contract (`libopenh264` + `aac` / `libmp3lame` / `pcm_s16le`).
 */
internal object MediaProjectCompiler {

    fun compile(
        project: MediaProject,
        settings: ExportSettings,
        outputPath: String,
        renderedTextLayers: List<RenderedTextLayer> = emptyList(),
        progressFilePath: String? = null,
    ): CompiledFfmpegPlan {
        require(outputPath.isNotBlank()) { "输出路径不能为空" }
        val totalDurationMs = project.totalDurationMs
        require(totalDurationMs > 0L) { "工程时间轴为空，请先添加视频、图片或音频素材" }

        val fps = settings.fps.coerceIn(15, 60)
        val (outW, outH) = project.resolveCanvasDimensions(settings.resolution)

        if (settings.format.audioOnly) {
            return compileAudioOnly(
                project = project,
                settings = settings,
                outputPath = outputPath,
                progressFilePath = progressFilePath,
                totalDurationMs = totalDurationMs,
            )
        }

        require(project.videoClips.isNotEmpty()) { "导出视频或动图至少需要一个主轨视频或图片片段" }

        val args = mutableListOf<String>()
        args += "-nostdin"
        args += "-y"
        if (!progressFilePath.isNullOrBlank()) {
            args += listOf("-progress", progressFilePath, "-stats_period", "0.25")
        }

        // 1. Add main video/image clip inputs
        project.videoClips.forEach { clip ->
            if (clip.mediaType == MediaAssetType.IMAGE) {
                args += listOf("-loop", "1", "-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
            } else {
                if (clip.trimStartMs > 0L) {
                    args += listOf("-ss", fmtSec(clip.trimStartMs))
                }
                args += listOf("-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
            }
        }

        // 2. Add PiP overlay inputs
        val pipStartInputIndex = project.videoClips.size
        project.overlayClips.forEach { overlay ->
            if (overlay.mediaType == MediaAssetType.IMAGE) {
                args += listOf("-loop", "1", "-t", fmtSec(overlay.timelineDurationMs), "-i", overlay.sourcePath)
            } else {
                if (overlay.trimStartMs > 0L) {
                    args += listOf("-ss", fmtSec(overlay.trimStartMs))
                }
                args += listOf("-t", fmtSec(overlay.timelineDurationMs), "-i", overlay.sourcePath)
            }
        }

        // 3. Add pre-rendered WYSIWYG text/subtitle PNG inputs (static RGBA frames)
        val textStartInputIndex = pipStartInputIndex + project.overlayClips.size
        renderedTextLayers.forEach { layer ->
            args += listOf("-i", layer.imagePath)
        }

        // 4. Add active audio track inputs
        val activeAudioClips = project.audioClips.filter { !it.muted && it.volume > 0.001f }
        val audioStartInputIndex = textStartInputIndex + renderedTextLayers.size
        activeAudioClips.forEach { clip ->
            if (clip.trimStartMs > 0L) {
                args += listOf("-ss", fmtSec(clip.trimStartMs))
            }
            val spanMs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(100L)
            args += listOf("-t", fmtSec(spanMs), "-i", clip.sourcePath)
        }

        val filters = mutableListOf<String>()
        val bgHex = formatRgbHex(project.canvasBackgroundColor)

        // Build per-clip video + audio chains
        project.videoClips.forEachIndexed { index, clip ->
            filters += buildVideoClipFilterChain(
                inputIndex = index,
                clip = clip,
                outW = outW,
                outH = outH,
                fps = fps,
                bgHex = bgHex,
                blurBackground = project.canvasBlurBackground,
            )
            filters += buildVideoClipAudioChain(
                inputIndex = index,
                clip = clip,
            )
        }

        // Stitch main video + main audio track (supporting transitions!)
        val (mergedVideoLabel, mergedMainAudioLabel) = appendMainTrackStitch(
            clips = project.videoClips,
            filters = filters,
        )

        var currentVideoLabel = mergedVideoLabel

        // Apply Picture-in-Picture overlays
        project.overlayClips.forEachIndexed { idx, overlay ->
            val inputIndex = pipStartInputIndex + idx
            val pipW = CanvasAspectRatio.evenDim((outW * overlay.widthFraction.coerceIn(0.1f, 1f)).roundToInt())
            val pipScaledLabel = "pip_s$idx"
            val pipChain = buildList {
                add("scale=$pipW:-2")
                add("format=rgba")
                if (overlay.opacity < 0.995f) {
                    add("colorchannelmixer=aa=${fmtFloat(overlay.opacity.coerceIn(0.05f, 1f))}")
                }
                add("setpts=PTS-STARTPTS+${fmtSec(overlay.timelineStartMs)}/TB")
            }.joinToString(",")
            filters += "[$inputIndex:v]$pipChain[$pipScaledLabel]"
            val nextLabel = "v_pip$idx"
            val startSec = fmtSec(overlay.timelineStartMs)
            val endSec = fmtSec(overlay.timelineEndMs)
            val xExpr = "(${fmtFloat(overlay.normalizedX.coerceIn(0f, 1f))}*W-w/2)"
            val yExpr = "(${fmtFloat(overlay.normalizedY.coerceIn(0f, 1f))}*H-h/2)"
            filters += "[$currentVideoLabel][$pipScaledLabel]overlay=x='$xExpr':y='$yExpr':enable='between(t,$startSec,$endSec)':eof_action=pass[$nextLabel]"
            currentVideoLabel = nextLabel
        }

        // Apply WYSIWYG Text/Subtitle PNG layers
        renderedTextLayers.forEachIndexed { idx, layer ->
            val inputIndex = textStartInputIndex + idx
            val nextLabel = "v_txt$idx"
            val startSec = fmtSec(layer.item.timelineStartMs)
            val endSec = fmtSec(layer.item.timelineEndMs)
            val yExpr = when (layer.item.animation) {
                TextAnimation.SLIDE_UP -> {
                    val animDur = minOf(0.35, layer.item.durationMs / 2000.0)
                    val s = fmtSec(layer.item.timelineStartMs)
                    "${layer.yPx}+max(0\\,(1-(t-$s)/${fmtDouble(animDur)})*28)"
                }
                else -> "${layer.yPx}"
            }
            filters += "[$currentVideoLabel][$inputIndex:v]overlay=x=${layer.xPx}:y='$yExpr':enable='between(t,$startSec,$endSec)'[$nextLabel]"
            currentVideoLabel = nextLabel
        }

        // Final video formatting or GIF palette
        if (settings.format == ExportFormat.GIF) {
            val gifFps = minOf(15, fps)
            val gifW = minOf(480, outW)
            filters += "[$currentVideoLabel]fps=$gifFps,scale=$gifW:-1:flags=lanczos,split[gif_s0][gif_s1]"
            filters += "[gif_s0]palettegen=stats_mode=diff[gif_pal]"
            filters += "[gif_s1][gif_pal]paletteuse=dither=bayer:bayer_scale=3[vout]"
            args += listOf("-filter_complex", filters.joinToString(";"))
            args += listOf("-map", "[vout]", "-an", outputPath)
            return CompiledFfmpegPlan(
                arguments = args,
                outputWidth = gifW,
                outputHeight = (gifW.toDouble() * outH / outW).roundToInt(),
                expectedDurationMs = project.mainTrackSpans().lastOrNull()?.endMs ?: totalDurationMs,
                description = "GIF ${gifW}px @ ${gifFps}fps",
            )
        }

        // Ensure strict yuv420p output for libopenh264
        filters += "[$currentVideoLabel]format=yuv420p[vout]"

        // Mix multi-track audio
        val finalAudioLabel = appendAudioMix(
            baseAudioLabel = mergedMainAudioLabel,
            activeAudioClips = activeAudioClips,
            audioStartInputIndex = audioStartInputIndex,
            filters = filters,
        )

        args += listOf("-filter_complex", filters.joinToString(";"))
        args += listOf(
            "-map", "[vout]",
            "-map", "[$finalAudioLabel]",
            "-c:v", "libopenh264",
            "-profile:v", "constrained_baseline",
            "-pix_fmt", "yuv420p",
            "-b:v", "${settings.videoBitrateMbps.coerceIn(1, 40)}M",
            "-r", fps.toString(),
            "-c:a", "aac",
            "-b:a", "${settings.audioBitrateKbps.coerceIn(64, 320)}k",
            "-ar", "48000",
            "-ac", "2",
            "-movflags", "+faststart",
            outputPath,
        )

        return CompiledFfmpegPlan(
            arguments = args,
            outputWidth = outW,
            outputHeight = outH,
            expectedDurationMs = project.mainTrackSpans().lastOrNull()?.endMs ?: totalDurationMs,
            description = "${settings.format.label} ${outW}x${outH} @ ${fps}fps",
        )
    }

    private fun compileAudioOnly(
        project: MediaProject,
        settings: ExportSettings,
        outputPath: String,
        progressFilePath: String?,
        totalDurationMs: Long,
    ): CompiledFfmpegPlan {
        val videoAudioClips = project.videoClips.filter { it.effectiveAudioActive }
        val activeAudioClips = project.audioClips.filter { !it.muted && it.volume > 0.001f }
        require(videoAudioClips.isNotEmpty() || activeAudioClips.isNotEmpty()) {
            "当前工程没有可导出的音轨（请取消静音或添加音频）"
        }

        val args = mutableListOf<String>()
        args += "-nostdin"
        args += "-y"
        if (!progressFilePath.isNullOrBlank()) {
            args += listOf("-progress", progressFilePath, "-stats_period", "0.25")
        }

        val filters = mutableListOf<String>()
        val mixLabels = mutableListOf<String>()
        var inputCursor = 0

        if (project.videoClips.isNotEmpty() && videoAudioClips.isNotEmpty()) {
            project.videoClips.forEachIndexed { idx, clip ->
                if (clip.mediaType == MediaAssetType.IMAGE) {
                    args += listOf("-loop", "1", "-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
                } else {
                    if (clip.trimStartMs > 0L) args += listOf("-ss", fmtSec(clip.trimStartMs))
                    args += listOf("-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
                }
                filters += buildVideoClipAudioChain(inputCursor, clip, outputLabel = "va_$idx")
                inputCursor++
            }
            if (project.videoClips.size == 1) {
                mixLabels += "va_0"
            } else {
                val concatInputs = project.videoClips.indices.joinToString("") { "[va_$it]" }
                filters += "${concatInputs}concat=n=${project.videoClips.size}:v=0:a=1[va_main]"
                mixLabels += "va_main"
            }
        }

        activeAudioClips.forEachIndexed { idx, clip ->
            if (clip.trimStartMs > 0L) args += listOf("-ss", fmtSec(clip.trimStartMs))
            val spanMs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(100L)
            args += listOf("-t", fmtSec(spanMs), "-i", clip.sourcePath)
            val label = "aud_$idx"
            filters += buildStandaloneAudioClipFilter(inputCursor, clip, label)
            mixLabels += label
            inputCursor++
        }

        val finalLabel = if (mixLabels.size == 1) {
            mixLabels.single()
        } else {
            val inputs = mixLabels.joinToString("") { "[$it]" }
            filters += "${inputs}amix=inputs=${mixLabels.size}:duration=longest:dropout_transition=2:normalize=0,alimiter=limit=0.95[aout]"
            "aout"
        }

        args += listOf("-filter_complex", filters.joinToString(";"))
        args += listOf("-map", "[$finalLabel]", "-vn")
        when (settings.format) {
            ExportFormat.MP3 -> args += listOf("-c:a", "libmp3lame", "-b:a", "${settings.audioBitrateKbps.coerceIn(96, 320)}k")
            ExportFormat.WAV -> args += listOf("-c:a", "pcm_s16le")
            else -> args += listOf("-c:a", "aac", "-b:a", "${settings.audioBitrateKbps.coerceIn(64, 320)}k")
        }
        args += listOf("-ar", "48000", "-ac", "2", outputPath)

        return CompiledFfmpegPlan(
            arguments = args,
            outputWidth = 0,
            outputHeight = 0,
            expectedDurationMs = totalDurationMs,
            description = "${settings.format.label} ${settings.audioBitrateKbps}kbps",
        )
    }

    private fun buildVideoClipFilterChain(
        inputIndex: Int,
        clip: VideoClip,
        outW: Int,
        outH: Int,
        fps: Int,
        bgHex: String,
        blurBackground: Boolean,
    ): String {
        val preParts = mutableListOf<String>()
        val transform = clip.transform.normalized()

        transform.crop?.let { crop ->
            val wFrac = (crop.right - crop.left).coerceIn(0.1f, 1f)
            val hFrac = (crop.bottom - crop.top).coerceIn(0.1f, 1f)
            preParts += "crop=iw*${fmtFloat(wFrac)}:ih*${fmtFloat(hFrac)}:iw*${fmtFloat(crop.left)}:ih*${fmtFloat(crop.top)}"
        }

        when (transform.rotationDegrees) {
            90 -> preParts += "transpose=1"
            180 -> preParts += "transpose=1,transpose=1"
            270 -> preParts += "transpose=2"
        }
        if (transform.flipHorizontal) preParts += "hflip"
        if (transform.flipVertical) preParts += "vflip"

        val postParts = mutableListOf<String>()
        postParts += "setsar=1"
        postParts += "fps=$fps"

        // Filter preset + Color grading
        buildColorAndFilterFragments(clip.colorGrade.clamped(), clip.filterPreset, clip.filterIntensity)
            .forEach { postParts += it }

        // Speed & Reverse for video
        if (clip.mediaType == MediaAssetType.VIDEO) {
            if (abs(clip.safeSpeed - 1f) > 0.01f) {
                postParts += "setpts=${fmtDouble(1.0 / clip.safeSpeed)}*PTS"
            }
            if (clip.reverse) {
                postParts += "reverse"
            }
        }
        postParts += "format=yuv420p"
        postParts += "setpts=PTS-STARTPTS"

        // Video fade-in / fade-out (applied in timeline time after speed/reverse normalization)
        val clipDurSec = clip.timelineDurationMs / 1000.0
        if (clip.videoFadeInMs > 0L) {
            val fadeInSec = minOf(clip.videoFadeInMs / 1000.0, clipDurSec * 0.5)
            if (fadeInSec >= 0.05) {
                postParts += "fade=t=in:st=0:d=${fmtDouble(fadeInSec)}"
            }
        }
        if (clip.videoFadeOutMs > 0L) {
            val fadeOutSec = minOf(clip.videoFadeOutMs / 1000.0, clipDurSec * 0.5)
            if (fadeOutSec >= 0.05) {
                val startOut = (clipDurSec - fadeOutSec).coerceAtLeast(0.0)
                postParts += "fade=t=out:st=${fmtDouble(startOut)}:d=${fmtDouble(fadeOutSec)}"
            }
        }

        val prefix = if (preParts.isNotEmpty()) preParts.joinToString(",") + "," else ""
        val suffix = postParts.joinToString(",")

        return if (blurBackground) {
            val fgW = CanvasAspectRatio.evenDim((outW * transform.scale.coerceAtMost(1f)).roundToInt())
            val fgH = CanvasAspectRatio.evenDim((outH * transform.scale.coerceAtMost(1f)).roundToInt())
            val offX = (transform.offsetX * outW).roundToInt()
            val offY = (transform.offsetY * outH).roundToInt()
            "[$inputIndex:v]${prefix}split[bg_$inputIndex][fg_$inputIndex];" +
                "[bg_$inputIndex]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,boxblur=20:5[bgb_$inputIndex];" +
                "[fg_$inputIndex]scale=$fgW:$fgH:force_original_aspect_ratio=decrease[fgs_$inputIndex];" +
                "[bgb_$inputIndex][fgs_$inputIndex]overlay=(W-w)/2+$offX:(H-h)/2+$offY,$suffix[v$inputIndex]"
        } else {
            val fitStage = if (abs(transform.scale - 1f) > 0.02f) {
                val scaledW = CanvasAspectRatio.evenDim((outW * transform.scale).roundToInt())
                val scaledH = CanvasAspectRatio.evenDim((outH * transform.scale).roundToInt())
                if (transform.scale > 1f) {
                    val cropX = (((scaledW - outW) / 2f) - transform.offsetX * outW).roundToInt().coerceIn(0, (scaledW - outW).coerceAtLeast(0))
                    val cropY = (((scaledH - outH) / 2f) - transform.offsetY * outH).roundToInt().coerceIn(0, (scaledH - outH).coerceAtLeast(0))
                    "scale=$scaledW:$scaledH:force_original_aspect_ratio=decrease," +
                        "pad=$scaledW:$scaledH:(ow-iw)/2:(oh-ih)/2:color=$bgHex," +
                        "crop=$outW:$outH:$cropX:$cropY"
                } else {
                    val padX = (((outW - scaledW) / 2f) + transform.offsetX * outW).roundToInt().coerceIn(0, (outW - scaledW).coerceAtLeast(0))
                    val padY = (((outH - scaledH) / 2f) + transform.offsetY * outH).roundToInt().coerceIn(0, (outH - scaledH).coerceAtLeast(0))
                    "scale=$scaledW:$scaledH:force_original_aspect_ratio=decrease," +
                        "pad=$outW:$outH:$padX:$padY:color=$bgHex"
                }
            } else {
                "scale=$outW:$outH:force_original_aspect_ratio=decrease," +
                    "pad=$outW:$outH:(ow-iw)/2:(oh-ih)/2:color=$bgHex"
            }
            "[$inputIndex:v]${prefix}$fitStage,$suffix[v$inputIndex]"
        }
    }

    private fun buildVideoClipAudioChain(
        inputIndex: Int,
        clip: VideoClip,
        outputLabel: String = "a$inputIndex",
    ): String {
        if (!clip.effectiveAudioActive) {
            return "anullsrc=r=48000:cl=stereo:d=${fmtSec(clip.timelineDurationMs)},aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo[$outputLabel]"
        }
        val parts = mutableListOf<String>()
        if (abs(clip.safeSpeed - 1f) > 0.01f) {
            parts += buildAtempoChain(clip.safeSpeed)
        }
        if (clip.reverse) {
            parts += "areverse"
        }
        if (abs(clip.volume - 1f) > 0.01f) {
            parts += "volume=${fmtFloat(clip.volume.coerceIn(0f, 2f))}"
        }
        val durSec = clip.timelineDurationMs / 1000.0
        if (clip.fadeInMs > 0L) {
            val fadeIn = minOf(clip.fadeInMs / 1000.0, durSec * 0.5)
            parts += "afade=t=in:st=0:d=${fmtDouble(fadeIn)}"
        }
        if (clip.fadeOutMs > 0L) {
            val fadeOut = minOf(clip.fadeOutMs / 1000.0, durSec * 0.5)
            val startOut = (durSec - fadeOut).coerceAtLeast(0.0)
            parts += "afade=t=out:st=${fmtDouble(startOut)}:d=${fmtDouble(fadeOut)}"
        }
        parts += "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo"
        parts += "asetpts=PTS-STARTPTS"
        return "[$inputIndex:a]${parts.joinToString(",")}[$outputLabel]"
    }

    private fun appendMainTrackStitch(
        clips: List<VideoClip>,
        filters: MutableList<String>,
    ): Pair<String, String> {
        if (clips.size == 1) return "v0" to "a0"

        val hasAnyTransition = clips.dropLast(1).any { it.transitionOut != ClipTransition.NONE }
        if (!hasAnyTransition) {
            val inputs = clips.indices.joinToString("") { "[v$it][a$it]" }
            filters += "${inputs}concat=n=${clips.size}:v=1:a=1[vmain][amain]"
            return "vmain" to "amain"
        }

        var currentV = "v0"
        var currentA = "a0"
        var mergedDurationMs = clips[0].timelineDurationMs

        for (i in 0 until clips.lastIndex) {
            val currentClip = clips[i]
            val nextClip = clips[i + 1]
            val nextV = "v${i + 1}"
            val nextA = "a${i + 1}"
            val outV = if (i == clips.lastIndex - 1) "vmain" else "vm_$i"
            val outA = if (i == clips.lastIndex - 1) "amain" else "am_$i"

            val transition = currentClip.transitionOut
            val maxOverlap = (minOf(mergedDurationMs, nextClip.timelineDurationMs) * 0.45).toLong().coerceAtLeast(0L)
            val overlapMs = if (transition != ClipTransition.NONE) {
                currentClip.transitionDurationMs.coerceIn(100L, maxOverlap.coerceAtLeast(100L)).coerceAtMost(maxOverlap)
            } else {
                0L
            }

            if (transition != ClipTransition.NONE && overlapMs >= 100L) {
                val offsetMs = (mergedDurationMs - overlapMs).coerceAtLeast(0L)
                filters += "[$currentV][$nextV]xfade=transition=${transition.xfadeName}:duration=${fmtSec(overlapMs)}:offset=${fmtSec(offsetMs)}[$outV]"
                filters += "[$currentA][$nextA]acrossfade=d=${fmtSec(overlapMs)}:c1=tri:c2=tri[$outA]"
                mergedDurationMs = mergedDurationMs + nextClip.timelineDurationMs - overlapMs
            } else {
                filters += "[$currentV][$currentA][$nextV][$nextA]concat=n=2:v=1:a=1[$outV][$outA]"
                mergedDurationMs += nextClip.timelineDurationMs
            }

            currentV = outV
            currentA = outA
        }

        return currentV to currentA
    }

    private fun appendAudioMix(
        baseAudioLabel: String,
        activeAudioClips: List<AudioClip>,
        audioStartInputIndex: Int,
        filters: MutableList<String>,
    ): String {
        if (activeAudioClips.isEmpty()) return baseAudioLabel

        val mixInputs = mutableListOf("[$baseAudioLabel]")
        activeAudioClips.forEachIndexed { idx, clip ->
            val inputIndex = audioStartInputIndex + idx
            val label = "aud_$idx"
            filters += buildStandaloneAudioClipFilter(inputIndex, clip, label)
            mixInputs += "[$label]"
        }
        filters += "${mixInputs.joinToString("")}amix=inputs=${mixInputs.size}:duration=first:dropout_transition=2:normalize=0,alimiter=limit=0.95[aout]"
        return "aout"
    }

    private fun buildStandaloneAudioClipFilter(
        inputIndex: Int,
        clip: AudioClip,
        outputLabel: String,
    ): String {
        val parts = mutableListOf<String>()
        if (abs(clip.safeSpeed - 1f) > 0.01f) {
            parts += buildAtempoChain(clip.safeSpeed)
        }
        if (clip.voiceEnhance) {
            parts += "highpass=f=85"
            parts += "lowpass=f=11500"
            parts += "acompressor=threshold=-18dB:ratio=3:attack=5:release=60"
        }
        if (clip.loudnessNormalize) {
            parts += "loudnorm=I=-16:TP=-1.5:LRA=11"
        }
        if (abs(clip.volume - 1f) > 0.01f) {
            parts += "volume=${fmtFloat(clip.volume.coerceIn(0f, 2f))}"
        }
        val durSec = clip.timelineDurationMs / 1000.0
        if (clip.fadeInMs > 0L) {
            val fadeIn = minOf(clip.fadeInMs / 1000.0, durSec * 0.5)
            parts += "afade=t=in:st=0:d=${fmtDouble(fadeIn)}"
        }
        if (clip.fadeOutMs > 0L) {
            val fadeOut = minOf(clip.fadeOutMs / 1000.0, durSec * 0.5)
            val startOut = (durSec - fadeOut).coerceAtLeast(0.0)
            parts += "afade=t=out:st=${fmtDouble(startOut)}:d=${fmtDouble(fadeOut)}"
        }
        parts += "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo"
        if (clip.timelineStartMs > 0L) {
            parts += "adelay=${clip.timelineStartMs}|${clip.timelineStartMs}"
        }
        return "[$inputIndex:a]${parts.joinToString(",")}[$outputLabel]"
    }

    internal fun buildAtempoChain(speed: Float): String {
        val clamped = speed.coerceIn(0.25f, 4f).toDouble()
        val stages = mutableListOf<Double>()
        var remaining = clamped
        while (remaining > 2.0) {
            stages += 2.0
            remaining /= 2.0
        }
        while (remaining < 0.5) {
            stages += 0.5
            remaining /= 0.5
        }
        stages += remaining
        return stages.joinToString(",") { "atempo=${fmtDouble(it)}" }
    }

    internal fun buildColorAndFilterFragments(
        grade: ColorGrade,
        preset: FilterPreset,
        intensity: Float,
    ): List<String> {
        val t = intensity.coerceIn(0f, 1f)
        var brightness = grade.brightness + grade.exposure * 0.6f
        var contrast = grade.contrast
        var saturation = grade.saturation
        var temp = grade.temperature
        var vignette = grade.vignette
        var mixer: String? = null

        when (preset) {
            FilterPreset.NONE -> Unit
            FilterPreset.CINEMATIC -> {
                contrast += 0.14f * t
                saturation -= 0.12f * t
                vignette = maxOf(vignette, 0.35f * t)
                mixer = blendIdentityMixer(1.06f, 0.02f, 0f, 0f, 1.0f, 0.02f, 0f, 0.04f, 0.96f, t)
            }
            FilterPreset.WARM_SUNSET -> {
                brightness += 0.03f * t
                saturation += 0.22f * t
                temp += 0.45f * t
            }
            FilterPreset.COOL_CYBER -> {
                contrast += 0.16f * t
                saturation += 0.15f * t
                temp -= 0.55f * t
            }
            FilterPreset.VINTAGE_FILM -> {
                contrast -= 0.08f * t
                saturation -= 0.25f * t
                vignette = maxOf(vignette, 0.42f * t)
                mixer = blendIdentityMixer(0.95f, 0.12f, 0.05f, 0.05f, 0.92f, 0.06f, 0.02f, 0.08f, 0.80f, t)
            }
            FilterPreset.BW_NOIR -> {
                saturation = (saturation * (1f - t)).coerceAtLeast(0f)
                contrast += 0.22f * t
                vignette = maxOf(vignette, 0.35f * t)
            }
            FilterPreset.FRESH_VLOG -> {
                brightness += 0.05f * t
                contrast += 0.06f * t
                saturation += 0.18f * t
            }
            FilterPreset.VIVID_HDR -> {
                contrast += 0.24f * t
                saturation += 0.38f * t
            }
            FilterPreset.JAPANESE_SOFT -> {
                brightness += 0.06f * t
                contrast -= 0.12f * t
                saturation -= 0.15f * t
                temp -= 0.12f * t
            }
            FilterPreset.MOODY_DARK -> {
                brightness -= 0.08f * t
                contrast += 0.20f * t
                saturation -= 0.20f * t
                vignette = maxOf(vignette, 0.50f * t)
            }
            FilterPreset.BLACK_GOLD -> {
                brightness -= 0.05f * t
                contrast += 0.28f * t
                saturation -= 0.30f * t
                vignette = maxOf(vignette, 0.45f * t)
                mixer = blendIdentityMixer(1.14f, 0.04f, 0f, 0.03f, 1.04f, 0f, 0f, 0.02f, 0.82f, t)
            }
            FilterPreset.TEAL_FILM -> {
                contrast += 0.12f * t
                saturation += 0.08f * t
                vignette = maxOf(vignette, 0.22f * t)
                mixer = blendIdentityMixer(0.95f, 0.02f, 0f, 0f, 1.07f, 0.03f, 0f, 0.05f, 1.10f, t)
            }
        }

        val list = mutableListOf<String>()
        if (abs(brightness) > 0.005f || abs(contrast - 1f) > 0.005f || abs(saturation - 1f) > 0.005f) {
            list += "eq=brightness=${fmtFloat(brightness.coerceIn(-0.6f, 0.6f))}" +
                ":contrast=${fmtFloat(contrast.coerceIn(0.2f, 2.5f))}" +
                ":saturation=${fmtFloat(saturation.coerceIn(0f, 3f))}"
        }
        if (mixer != null) {
            list += mixer
        } else if (abs(temp) > 0.02f) {
            val clampedTemp = temp.coerceIn(-1f, 1f)
            val rr = (1f + clampedTemp * 0.14f).coerceIn(0.75f, 1.25f)
            val bb = (1f - clampedTemp * 0.14f).coerceIn(0.75f, 1.25f)
            list += "colorchannelmixer=rr=${fmtFloat(rr)}:gg=1.000:bb=${fmtFloat(bb)}"
        }
        if (grade.sharpen > 0.02f) {
            val amt = (grade.sharpen * 1.5f).coerceIn(0.1f, 1.5f)
            list += "unsharp=5:5:${fmtFloat(amt)}:5:5:0.0"
        }
        if (grade.blur > 0.02f) {
            val radius = (grade.blur * 12f).roundToInt().coerceIn(1, 12)
            list += "boxblur=$radius:1"
        }
        if (vignette > 0.02f) {
            val angle = (0.35 + vignette.coerceIn(0f, 1f) * 0.85)
            list += "vignette=angle=${fmtDouble(angle)}"
        }
        return list
    }

    private fun blendIdentityMixer(
        rr: Float, rg: Float, rb: Float,
        gr: Float, gg: Float, gb: Float,
        br: Float, bg: Float, bb: Float,
        t: Float,
    ): String {
        fun lerp(a: Float, b: Float) = a + (b - a) * t
        return "colorchannelmixer=" +
            "rr=${fmtFloat(lerp(1f, rr))}:rg=${fmtFloat(lerp(0f, rg))}:rb=${fmtFloat(lerp(0f, rb))}:" +
            "gr=${fmtFloat(lerp(0f, gr))}:gg=${fmtFloat(lerp(1f, gg))}:gb=${fmtFloat(lerp(0f, gb))}:" +
            "br=${fmtFloat(lerp(0f, br))}:bg=${fmtFloat(lerp(0f, bg))}:bb=${fmtFloat(lerp(1f, bb))}"
    }

    internal fun formatRgbHex(argb: Long): String {
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b)
    }

    internal fun fmtSec(ms: Long): String = fmtDouble(ms.coerceAtLeast(0L) / 1000.0)
    private fun fmtFloat(value: Float): String = String.format(Locale.ROOT, "%.3f", value)
    private fun fmtDouble(value: Double): String = String.format(Locale.ROOT, "%.3f", value)
}
