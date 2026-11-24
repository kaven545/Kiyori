package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class RenderedTextLayer(
    val item: TextOverlayItem,
    val imagePath: String,
    val xPx: Int,
    val yPx: Int,
)

internal data class RenderedOverlayMask(
    val overlayId: String,
    val maskPath: String,
    val widthPx: Int,
    val heightPx: Int,
)

internal data class CompiledFfmpegPlan(
    val arguments: List<String>,
    val outputWidth: Int,
    val outputHeight: Int,
    val expectedDurationMs: Long,
    val description: String,
    val effectiveSpec: EffectiveExportSpec? = null,
)

/**
 * Pure deterministic FFmpeg n9.0.1/n9.0.2 compiler for Kiyori Media Studio.
 * Consumes [MediaRenderPlan] as the single source of truth for timeline spans, transition overlaps,
 * project tail duration, color parameters, text layout/animation, keyframes, and speed curves.
 * Respects Kiyori's native codec contract (`libopenh264` + `aac` / `libmp3lame` / `pcm_s16le`).
 */
internal object MediaProjectCompiler {

    fun compile(
        project: MediaProject,
        settings: ExportSettings,
        outputPath: String,
        renderedTextLayers: List<RenderedTextLayer> = emptyList(),
        renderedOverlayMasks: Map<String, RenderedOverlayMask> = emptyMap(),
        progressFilePath: String? = null,
    ): CompiledFfmpegPlan {
        require(outputPath.isNotBlank()) { "输出路径不能为空" }
        val resolved = MediaRenderPlan.resolve(project)
        val totalDurationMs = resolved.totalDurationMs
        require(totalDurationMs > 0L) { "工程时间轴为空，请先添加视频、图片或音频素材" }

        val spec = MediaRenderPlan.resolveEffectiveExportSpec(project, settings)

        if (settings.format.audioOnly) {
            return compileAudioOnly(
                project = project,
                resolved = resolved,
                settings = settings,
                spec = spec,
                outputPath = outputPath,
                progressFilePath = progressFilePath,
            )
        }

        val includeAudio = settings.format != ExportFormat.GIF
        val fps = if (settings.format == ExportFormat.GIF) spec.fps else settings.fps.coerceIn(15, 60)
        val (outW, outH) = project.resolveCanvasDimensions(settings.resolution)

        val args = mutableListOf<String>()
        args += "-nostdin"
        args += "-y"
        if (!progressFilePath.isNullOrBlank()) {
            args += listOf("-progress", progressFilePath, "-stats_period", "0.25")
        }

        val filters = mutableListOf<String>()
        val bgHex = formatRgbHex(project.canvasBackgroundColor)
        var inputCursor = 0

        // 1. Add main video/image clip inputs
        val mainInputIndices = IntArray(project.videoClips.size)
        project.videoClips.forEachIndexed { idx, clip ->
            mainInputIndices[idx] = inputCursor++
            if (clip.mediaType == MediaAssetType.IMAGE) {
                args += listOf("-loop", "1", "-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
            } else {
                if (clip.trimStartMs > 0L) {
                    args += listOf("-ss", fmtSec(clip.trimStartMs))
                }
                args += listOf("-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
            }
        }

        // 2. Add visible PiP overlay inputs (+ optional alpha mask PNG inputs)
        val pipInputIndices = IntArray(resolved.visibleOverlays.size)
        val pipMaskInputIndices = IntArray(resolved.visibleOverlays.size) { -1 }
        resolved.visibleOverlays.forEachIndexed { idx, overlay ->
            pipInputIndices[idx] = inputCursor++
            if (overlay.mediaType == MediaAssetType.IMAGE) {
                args += listOf("-loop", "1", "-t", fmtSec(overlay.timelineDurationMs), "-i", overlay.sourcePath)
            } else {
                if (overlay.trimStartMs > 0L) {
                    args += listOf("-ss", fmtSec(overlay.trimStartMs))
                }
                args += listOf("-t", fmtSec(overlay.timelineDurationMs), "-i", overlay.sourcePath)
            }
            val mask = renderedOverlayMasks[overlay.id]
            if (mask != null) {
                pipMaskInputIndices[idx] = inputCursor++
                args += listOf("-loop", "1", "-t", fmtSec(overlay.timelineDurationMs), "-r", fps.toString(), "-i", mask.maskPath)
            }
        }

        // 3. Add pre-rendered WYSIWYG text/subtitle PNG inputs as timed RGBA streams (for FADE/POP/SLIDE_UP)
        val visibleTextIds = resolved.visibleTexts.map { it.id }.toSet()
        val effectiveTextLayers = renderedTextLayers.filter { it.item.id in visibleTextIds }
        val textInputIndices = IntArray(effectiveTextLayers.size)
        effectiveTextLayers.forEachIndexed { idx, layer ->
            textInputIndices[idx] = inputCursor++
            args += listOf(
                "-loop", "1",
                "-r", fps.toString(),
                "-t", fmtSec(layer.item.durationMs),
                "-i", layer.imagePath,
            )
        }

        // 4. Add active standalone audio track inputs ONLY when format includes audio (fixes F01 GIF bug!)
        val activeAudioClips = if (includeAudio) resolved.activeAudioClips else emptyList()
        val audioInputIndices = IntArray(activeAudioClips.size)
        activeAudioClips.forEachIndexed { idx, clip ->
            audioInputIndices[idx] = inputCursor++
            if (clip.trimStartMs > 0L) {
                args += listOf("-ss", fmtSec(clip.trimStartMs))
            }
            args += listOf("-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
        }

        val mainTrackHidden = project.isTrackHidden(TrackId.V1)
        val mainAudioAudible = includeAudio && project.isTrackAudible(TrackId.V1)

        // 5. Build main video track (+ main audio track when includeAudio == true)
        var currentVideoLabel: String
        var currentMainAudioLabel: String? = null

        if (project.videoClips.isEmpty()) {
            // Audio/text/PiP-only project exported as video or GIF: synthesize full-length canvas base
            filters += "color=c=$bgHex:s=${outW}x${outH}:r=$fps:d=${fmtSec(totalDurationMs)},setsar=1,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[vmain]"
            currentVideoLabel = "vmain"
            if (includeAudio) {
                filters += "anullsrc=r=48000:cl=stereo:d=${fmtSec(totalDurationMs)},aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[amain]"
                currentMainAudioLabel = "amain"
            }
        } else {
            project.videoClips.forEachIndexed { index, clip ->
                filters += buildVideoClipFilterChain(
                    inputIndex = mainInputIndices[index],
                    clipIndex = index,
                    clip = clip,
                    outW = outW,
                    outH = outH,
                    fps = fps,
                    bgHex = bgHex,
                    blurBackground = project.canvasBlurBackground,
                    hidden = mainTrackHidden,
                )
                if (includeAudio) {
                    filters += buildVideoClipAudioChain(
                        inputIndex = mainInputIndices[index],
                        clip = clip,
                        trackAudible = mainAudioAudible,
                        outputLabel = "a$index",
                    )
                }
            }

            currentVideoLabel = appendMainTrackVideoStitch(
                resolved = resolved,
                fps = fps,
                filters = filters,
            )
            if (includeAudio) {
                currentMainAudioLabel = appendMainTrackAudioStitch(
                    resolved = resolved,
                    clipLabelPrefix = "a",
                    outputLabel = "amain",
                    filters = filters,
                )
            }

            // Extend main track with canvas background + silence if trailing audio/PiP/text exceeds main track (fixes F05!)
            if (resolved.tailExtensionMs > 0L) {
                filters += "color=c=$bgHex:s=${outW}x${outH}:r=$fps:d=${fmtSec(resolved.tailExtensionMs)},setsar=1,fps=$fps,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[vtail]"
                filters += "[$currentVideoLabel][vtail]concat=n=2:v=1:a=0,fps=$fps,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[vmain_ext]"
                currentVideoLabel = "vmain_ext"

                if (includeAudio && currentMainAudioLabel != null) {
                    filters += "anullsrc=r=48000:cl=stereo:d=${fmtSec(resolved.tailExtensionMs)},aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[atail]"
                    filters += "[$currentMainAudioLabel][atail]concat=n=2:v=0:a=1,aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[amain_ext]"
                    currentMainAudioLabel = "amain_ext"
                }
            }
        }

        // 6. Apply Picture-in-Picture overlays (with mask, rounded corners, rotation, blend mode, keyframes)
        resolved.visibleOverlays.forEachIndexed { idx, overlay ->
            val inputIndex = pipInputIndices[idx]
            val maskInputIndex = pipMaskInputIndices[idx]
            val pipW = CanvasAspectRatio.evenDim((outW * overlay.widthFraction.coerceIn(0.1f, 1f)).roundToInt())
            val pipH = CanvasAspectRatio.evenDim((pipW / overlay.aspectRatio).roundToInt().coerceIn(16, outH))
            val pipPrepLabel = "pip_p$idx"
            val pipParts = mutableListOf<String>()
            pipParts += "scale=$pipW:$pipH:force_original_aspect_ratio=increase,crop=$pipW:$pipH"
            pipParts += "setsar=1,fps=$fps,settb=1/$fps,format=rgba"

            if (maskInputIndex < 0) {
                // Deterministic FFmpeg geometric mask when Android Canvas mask PNG isn't supplied (F10)
                buildInlinePipMaskFilter(overlay, pipW, pipH)?.let { pipParts += it }
            }

            if (abs(overlay.rotationDegrees) > 0.1f) {
                val rad = overlay.rotationDegrees.toDouble() * PI / 180.0
                pipParts += "rotate=${fmtDouble(rad)}:c=none:ow=rotw(iw):oh=roth(ih)"
            }

            val hasOpacityKf = overlay.keyframes.any { it.property == KeyframeProperty.OPACITY }
            if (hasOpacityKf) {
                val opExpr = KeyframeEvaluator.buildFfmpegExpression(
                    keyframes = overlay.keyframes,
                    property = KeyframeProperty.OPACITY,
                    defaultValue = overlay.opacity.coerceIn(0.05f, 1f),
                    timelineStartSec = 0.0,
                )
                pipParts += "geq=r='r(X,Y)':g='g(X,Y)':b='b(X,Y)':a='alpha(X,Y)*clip($opExpr,0,1)'"
            } else if (overlay.opacity < 0.995f) {
                pipParts += "colorchannelmixer=aa=${fmtFloat(overlay.opacity.coerceIn(0.05f, 1f))}"
            }

            filters += "[$inputIndex:v]${pipParts.joinToString(",")}[$pipPrepLabel]"

            val pipMaskedLabel = if (maskInputIndex >= 0) {
                val mLabel = "pip_m$idx"
                filters += "[$maskInputIndex:v]scale=$pipW:$pipH,format=gray,fps=$fps,settb=1/$fps[pip_mk$idx]"
                filters += "[$pipPrepLabel][pip_mk$idx]alphamerge[$mLabel]"
                mLabel
            } else {
                pipPrepLabel
            }

            val pipTimedLabel = "pip_t$idx"
            filters += "[$pipMaskedLabel]setpts=PTS-STARTPTS+${fmtSec(overlay.timelineStartMs)}/TB[$pipTimedLabel]"

            val nextLabel = "v_pip$idx"
            val startSec = fmtSec(overlay.timelineStartMs)
            val endSec = fmtSec(overlay.timelineEndMs)
            val xNormExpr = if (overlay.keyframes.any { it.property == KeyframeProperty.OFFSET_X }) {
                KeyframeEvaluator.buildFfmpegExpression(
                    keyframes = overlay.keyframes,
                    property = KeyframeProperty.OFFSET_X,
                    defaultValue = overlay.normalizedX.coerceIn(0f, 1f),
                    timelineStartSec = overlay.timelineStartMs / 1000.0,
                )
            } else {
                fmtFloat(overlay.normalizedX.coerceIn(0f, 1f))
            }
            val yNormExpr = if (overlay.keyframes.any { it.property == KeyframeProperty.OFFSET_Y }) {
                KeyframeEvaluator.buildFfmpegExpression(
                    keyframes = overlay.keyframes,
                    property = KeyframeProperty.OFFSET_Y,
                    defaultValue = overlay.normalizedY.coerceIn(0f, 1f),
                    timelineStartSec = overlay.timelineStartMs / 1000.0,
                )
            } else {
                fmtFloat(overlay.normalizedY.coerceIn(0f, 1f))
            }
            val xExpr = "(($xNormExpr)*W-w/2)"
            val yExpr = "(($yNormExpr)*H-h/2)"

            if (overlay.blendMode == LayerBlendMode.NORMAL) {
                filters += "[$currentVideoLabel][$pipTimedLabel]overlay=x='$xExpr':y='$yExpr':enable='between(t,$startSec,$endSec)':eof_action=pass[$nextLabel]"
            } else {
                // True blend mode composition over full canvas size
                val canvasPip = "v_cp$idx"
                filters += "color=c=black@0.0:s=${outW}x${outH}:r=$fps:d=${fmtSec(totalDurationMs)},format=rgba[pip_bg$idx]"
                filters += "[pip_bg$idx][$pipTimedLabel]overlay=x='$xExpr':y='$yExpr':enable='between(t,$startSec,$endSec)':eof_action=pass,format=yuv420p[$canvasPip]"
                filters += "[$currentVideoLabel][$canvasPip]blend=all_mode=${overlay.blendMode.ffmpegMode}:all_opacity=${fmtFloat(overlay.opacity.coerceIn(0.05f, 1f))}:enable='between(t,$startSec,$endSec)'[$nextLabel]"
            }
            currentVideoLabel = nextLabel
        }

        // 7. Apply WYSIWYG Text/Subtitle PNG layers with full unified animations (FADE / POP / SLIDE_UP) (fixes F07!)
        val textScaleFactor = StudioTextLayoutContract.scaleFactor(outW.toFloat(), outH.toFloat())
        effectiveTextLayers.forEachIndexed { idx, layer ->
            val inputIndex = textInputIndices[idx]
            val item = layer.item
            val durSec = (item.durationMs / 1000.0).coerceAtLeast(0.1)
            val startSec = fmtSec(item.timelineStartMs)
            val endSec = fmtSec(item.timelineEndMs)
            val txtPrepared = "txt_p$idx"

            val txtParts = mutableListOf<String>()
            txtParts += "format=rgba"
            when (item.animation) {
                TextAnimation.NONE -> Unit
                TextAnimation.FADE -> {
                    val fadeDur = minOf(StudioTextLayoutContract.FADE_DURATION_MS / 1000.0, durSec * 0.45)
                    val fadeOutSt = (durSec - fadeDur).coerceAtLeast(0.0)
                    txtParts += "fade=t=in:st=0:d=${fmtDouble(fadeDur)}:alpha=1"
                    txtParts += "fade=t=out:st=${fmtDouble(fadeOutSt)}:d=${fmtDouble(fadeDur)}:alpha=1"
                }
                TextAnimation.POP -> {
                    val popDur = minOf(StudioTextLayoutContract.POP_DURATION_MS / 1000.0, durSec * 0.5)
                    txtParts += "fade=t=in:st=0:d=${fmtDouble(popDur * 0.72)}:alpha=1"
                }
                TextAnimation.SLIDE_UP -> {
                    val slideDur = minOf(StudioTextLayoutContract.SLIDE_UP_DURATION_MS / 1000.0, durSec * 0.5)
                    txtParts += "fade=t=in:st=0:d=${fmtDouble(slideDur)}:alpha=1"
                }
            }
            txtParts += "setpts=PTS-STARTPTS+$startSec/TB"
            filters += "[$inputIndex:v]${txtParts.joinToString(",")}[$txtPrepared]"

            val yExpr = when (item.animation) {
                TextAnimation.SLIDE_UP -> {
                    val slideDur = minOf(StudioTextLayoutContract.SLIDE_UP_DURATION_MS / 1000.0, durSec * 0.5)
                    val dist = (StudioTextLayoutContract.SLIDE_UP_BASE_OFFSET_PX * textScaleFactor).toDouble()
                    "${layer.yPx}+pow(max(0\\,1-(t-$startSec)/${fmtDouble(slideDur)})\\,2)*${fmtDouble(dist)}"
                }
                TextAnimation.POP -> {
                    val popDur = minOf(StudioTextLayoutContract.POP_DURATION_MS / 1000.0, durSec * 0.5)
                    val lift = 10.0 * textScaleFactor
                    "${layer.yPx}+pow(max(0\\,1-(t-$startSec)/${fmtDouble(popDur)})\\,3)*${fmtDouble(lift)}"
                }
                else -> "${layer.yPx}"
            }

            val nextLabel = "v_txt$idx"
            filters += "[$currentVideoLabel][$txtPrepared]overlay=x=${layer.xPx}:y='$yExpr':enable='between(t,$startSec,$endSec)':eof_action=pass[$nextLabel]"
            currentVideoLabel = nextLabel
        }

        // 8. Final GIF branch (ZERO audio labels in graph -> fixes F01!)
        if (settings.format == ExportFormat.GIF) {
            val gifFps = spec.fps
            val gifW = spec.outputWidth
            val gifH = spec.outputHeight
            filters += "[$currentVideoLabel]fps=$gifFps,scale=$gifW:$gifH:flags=lanczos,split[gif_s0][gif_s1]"
            filters += "[gif_s0]palettegen=stats_mode=diff[gif_pal]"
            filters += "[gif_s1][gif_pal]paletteuse=dither=bayer:bayer_scale=3[vout]"
            args += listOf("-filter_complex", filters.joinToString(";"))
            args += listOf("-map", "[vout]", "-an", outputPath)
            return CompiledFfmpegPlan(
                arguments = args,
                outputWidth = gifW,
                outputHeight = gifH,
                expectedDurationMs = totalDurationMs,
                description = "GIF ${gifW}×${gifH} @ ${gifFps}fps",
                effectiveSpec = spec,
            )
        }

        // 9. Final video formatting for libopenh264 (strict yuv420p)
        filters += "[$currentVideoLabel]format=yuv420p[vout]"

        // 10. Mix multi-track audio (Main track + A1/A2 standalone audio + unmuted PiP video audio + dynamic sidechain ducking)
        val pipAudioEntries = resolved.visibleOverlays.mapIndexedNotNull { idx, ov ->
            if (ov.effectiveAudioActive && project.isTrackAudible(TrackId.V2)) {
                pipInputIndices[idx] to ov
            } else null
        }

        val finalAudioLabel = appendUnifiedAudioMix(
            baseAudioLabel = requireNotNull(currentMainAudioLabel),
            activeAudioClips = activeAudioClips,
            audioInputIndices = audioInputIndices,
            pipAudioEntries = pipAudioEntries,
            totalDurationMs = totalDurationMs,
            filters = filters,
        )

        args += listOf("-filter_complex", filters.joinToString(";"))
        args += listOf(
            "-map", "[vout]",
            "-map", "[$finalAudioLabel]",
            "-c:v", "libopenh264",
            "-profile:v", "constrained_baseline",
            "-pix_fmt", "yuv420p",
            "-b:v", "${spec.videoBitrateMbps}M",
            "-r", fps.toString(),
            "-c:a", "aac",
            "-b:a", "${spec.audioBitrateKbps}k",
            "-ar", "48000",
            "-ac", "2",
            "-movflags", "+faststart",
            outputPath,
        )

        return CompiledFfmpegPlan(
            arguments = args,
            outputWidth = outW,
            outputHeight = outH,
            expectedDurationMs = totalDurationMs,
            description = "${settings.format.label} ${outW}x${outH} @ ${fps}fps",
            effectiveSpec = spec,
        )
    }

    /**
     * Compiles a single composite PNG frame at [atMs] through the exact same filter graph
     * so Cover Capture includes color grading, transforms, PiP, and text overlays (F20).
     */
    fun compileSingleFrame(
        project: MediaProject,
        atMs: Long,
        outputPath: String,
        renderedTextLayers: List<RenderedTextLayer> = emptyList(),
        renderedOverlayMasks: Map<String, RenderedOverlayMask> = emptyMap(),
    ): CompiledFfmpegPlan {
        val resolved = MediaRenderPlan.resolve(project)
        require(resolved.totalDurationMs > 0L) { "当前工程没有可截帧的内容" }
        val clampedMs = atMs.coerceIn(0L, (resolved.totalDurationMs - 1L).coerceAtLeast(0L))
        return compileVideoOnlyFrameArgs(
            project = project,
            atMs = clampedMs,
            outputPath = outputPath,
            renderedTextLayers = renderedTextLayers,
            renderedOverlayMasks = renderedOverlayMasks,
        )
    }

    private fun compileVideoOnlyFrameArgs(
        project: MediaProject,
        atMs: Long,
        outputPath: String,
        renderedTextLayers: List<RenderedTextLayer>,
        renderedOverlayMasks: Map<String, RenderedOverlayMask>,
    ): CompiledFfmpegPlan {
        val resolved = MediaRenderPlan.resolve(project)
        val gifPlan = compile(
            project = project,
            settings = ExportSettings(format = ExportFormat.GIF, resolution = project.resolution, fps = project.fps),
            outputPath = outputPath,
            renderedTextLayers = renderedTextLayers,
            renderedOverlayMasks = renderedOverlayMasks,
        )
        // Replace final palettegen/paletteuse stage with full-res RGB24 single PNG frame at exact playhead
        val filterIdx = gifPlan.arguments.indexOf("-filter_complex")
        val rawGraph = gifPlan.arguments[filterIdx + 1]
        val (outW, outH) = project.resolveCanvasDimensions(project.resolution)
        val gifSplitIdx = rawGraph.lastIndexOf(",split[gif_s0][gif_s1]")
        val baseGraph = if (gifSplitIdx > 0) {
            val beforeSplit = rawGraph.substring(0, gifSplitIdx)
            val chainStart = beforeSplit.lastIndexOf(';')
            val upstreamGraph = rawGraph.substring(0, chainStart)
            val tailPrefix = rawGraph.substring(chainStart + 1, gifSplitIdx)
            val srcLabel = tailPrefix.substringAfter('[').substringBefore(']')
            "$upstreamGraph;[$srcLabel]format=rgb24[vout]"
        } else {
            rawGraph
        }
        val args = gifPlan.arguments.subList(0, filterIdx).toMutableList()
        args += listOf("-filter_complex", baseGraph)
        args += listOf("-map", "[vout]", "-an", "-ss", fmtSec(atMs), "-frames:v", "1", outputPath)
        return CompiledFfmpegPlan(
            arguments = args,
            outputWidth = outW,
            outputHeight = outH,
            expectedDurationMs = resolved.totalDurationMs,
            description = "合成封面帧 ${outW}x${outH}",
        )
    }

    /**
     * Compiles the EXACT mixed project timeline audio (respecting all clips, trims, speeds, reverses,
     * transitions, and active audio tracks) into 16kHz mono PCM for accurate multi-clip STT (F22).
     */
    fun compileTimelinePcmForStt(
        project: MediaProject,
        outputPcmPath: String,
        rangeStartMs: Long = 0L,
        rangeEndMs: Long = project.totalDurationMs,
    ): CompiledFfmpegPlan {
        val resolved = MediaRenderPlan.resolve(project)
        val safeStart = rangeStartMs.coerceIn(0L, resolved.totalDurationMs)
        val safeEnd = rangeEndMs.coerceIn(safeStart + 100L, maxOf(resolved.totalDurationMs, safeStart + 100L))
        val wavPlan = compileAudioOnly(
            project = project,
            resolved = resolved,
            settings = ExportSettings(format = ExportFormat.WAV),
            spec = MediaRenderPlan.resolveEffectiveExportSpec(project, ExportSettings(format = ExportFormat.WAV)),
            outputPath = outputPcmPath,
            progressFilePath = null,
        )
        // Replace final codec/output options with 16kHz mono s16le PCM trimmed to [safeStart, safeEnd]
        val filterIdx = wavPlan.arguments.indexOf("-filter_complex")
        val mapIdx = wavPlan.arguments.indexOf("-map")
        val baseArgs = wavPlan.arguments.subList(0, mapIdx + 2).toMutableList()
        val mappedLabel = wavPlan.arguments[mapIdx + 1]
        val graph = wavPlan.arguments[filterIdx + 1]
        val trimmedGraph = "$graph;${mappedLabel}atrim=start=${fmtSec(safeStart)}:end=${fmtSec(safeEnd)},asetpts=PTS-STARTPTS[stt_out]"
        baseArgs[filterIdx + 1] = trimmedGraph
        baseArgs[mapIdx + 1] = "[stt_out]"
        baseArgs += listOf("-vn", "-ac", "1", "-ar", "16000", "-f", "s16le", outputPcmPath)
        return CompiledFfmpegPlan(
            arguments = baseArgs,
            outputWidth = 0,
            outputHeight = 0,
            expectedDurationMs = safeEnd - safeStart,
            description = "STT 16kHz 单声道混音 (${fmtSec(safeEnd - safeStart)}s)",
        )
    }

    private fun compileAudioOnly(
        project: MediaProject,
        resolved: ResolvedTimeline,
        settings: ExportSettings,
        spec: EffectiveExportSpec,
        outputPath: String,
        progressFilePath: String?,
    ): CompiledFfmpegPlan {
        val mainAudioAudible = project.isTrackAudible(TrackId.V1)
        val videoAudioActive = mainAudioAudible && project.videoClips.any { it.effectiveAudioActive }
        val activeAudioClips = resolved.activeAudioClips
        val activePipAudio = resolved.activeOverlayAudioClips
        require(videoAudioActive || activeAudioClips.isNotEmpty() || activePipAudio.isNotEmpty()) {
            "当前工程没有可导出的音轨（请取消静音或添加音频）"
        }

        val args = mutableListOf<String>()
        args += "-nostdin"
        args += "-y"
        if (!progressFilePath.isNullOrBlank()) {
            args += listOf("-progress", progressFilePath, "-stats_period", "0.25")
        }

        val filters = mutableListOf<String>()
        var inputCursor = 0

        // Main track audio stitched with the EXACT SAME transitions/acrossfade as video export (fixes F04!)
        val baseAudioLabel: String
        if (project.videoClips.isNotEmpty() && videoAudioActive) {
            project.videoClips.forEachIndexed { idx, clip ->
                if (clip.mediaType == MediaAssetType.IMAGE) {
                    args += listOf("-loop", "1", "-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
                } else {
                    if (clip.trimStartMs > 0L) args += listOf("-ss", fmtSec(clip.trimStartMs))
                    args += listOf("-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
                }
                filters += buildVideoClipAudioChain(
                    inputIndex = inputCursor,
                    clip = clip,
                    trackAudible = mainAudioAudible,
                    outputLabel = "va_$idx",
                )
                inputCursor++
            }
            val stitchedMain = appendMainTrackAudioStitch(
                resolved = resolved,
                clipLabelPrefix = "va_",
                outputLabel = "va_main",
                filters = filters,
            )
            if (resolved.tailExtensionMs > 0L) {
                filters += "anullsrc=r=48000:cl=stereo:d=${fmtSec(resolved.tailExtensionMs)},aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[va_tail]"
                filters += "[$stitchedMain][va_tail]concat=n=2:v=0:a=1,aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[va_ext]"
                baseAudioLabel = "va_ext"
            } else {
                baseAudioLabel = stitchedMain
            }
        } else {
            filters += "anullsrc=r=48000:cl=stereo:d=${fmtSec(resolved.totalDurationMs)},aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[va_base]"
            baseAudioLabel = "va_base"
        }

        val audioInputIndices = IntArray(activeAudioClips.size)
        activeAudioClips.forEachIndexed { idx, clip ->
            audioInputIndices[idx] = inputCursor++
            if (clip.trimStartMs > 0L) args += listOf("-ss", fmtSec(clip.trimStartMs))
            args += listOf("-t", fmtSec(clip.sourceSpanMs), "-i", clip.sourcePath)
        }

        val pipAudioEntries = activePipAudio.map { ov ->
            val idx = inputCursor++
            if (ov.trimStartMs > 0L) args += listOf("-ss", fmtSec(ov.trimStartMs))
            args += listOf("-t", fmtSec(ov.timelineDurationMs), "-i", ov.sourcePath)
            idx to ov
        }

        val finalLabel = appendUnifiedAudioMix(
            baseAudioLabel = baseAudioLabel,
            activeAudioClips = activeAudioClips,
            audioInputIndices = audioInputIndices,
            pipAudioEntries = pipAudioEntries,
            totalDurationMs = resolved.totalDurationMs,
            filters = filters,
        )

        args += listOf("-filter_complex", filters.joinToString(";"))
        args += listOf("-map", "[$finalLabel]", "-vn")
        when (settings.format) {
            ExportFormat.MP3 -> args += listOf("-c:a", "libmp3lame", "-b:a", "${spec.audioBitrateKbps}k")
            ExportFormat.WAV -> args += listOf("-c:a", "pcm_s16le")
            else -> args += listOf("-c:a", "aac", "-b:a", "${spec.audioBitrateKbps}k")
        }
        args += listOf("-ar", "48000", "-ac", "2", outputPath)

        return CompiledFfmpegPlan(
            arguments = args,
            outputWidth = 0,
            outputHeight = 0,
            expectedDurationMs = resolved.totalDurationMs,
            description = spec.summaryLine,
            effectiveSpec = spec,
        )
    }

    private fun buildVideoClipFilterChain(
        inputIndex: Int,
        clipIndex: Int,
        clip: VideoClip,
        outW: Int,
        outH: Int,
        fps: Int,
        bgHex: String,
        blurBackground: Boolean,
        hidden: Boolean,
    ): String {
        if (hidden) {
            return "color=c=$bgHex:s=${outW}x${outH}:r=$fps:d=${fmtSec(clip.timelineDurationMs)},setsar=1,fps=$fps,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[v$clipIndex]"
        }

        val transform = clip.transform.normalized()
        val preParts = mutableListOf<String>()

        // 1. Source crop
        transform.crop?.let { crop ->
            val wFrac = (crop.right - crop.left).coerceIn(0.1f, 1f)
            val hFrac = (crop.bottom - crop.top).coerceIn(0.1f, 1f)
            preParts += "crop=iw*${fmtFloat(wFrac)}:ih*${fmtFloat(hFrac)}:iw*${fmtFloat(crop.left)}:ih*${fmtFloat(crop.top)}"
        }

        // 2. Rotation & Flip
        when (transform.rotationDegrees) {
            90 -> preParts += "transpose=1"
            180 -> preParts += "transpose=1,transpose=1"
            270 -> preParts += "transpose=2"
        }
        if (transform.flipHorizontal) preParts += "hflip"
        if (transform.flipVertical) preParts += "vflip"

        // 3. Speed / Speed Curve & Reverse
        val speedStageChains = mutableListOf<String>()
        val sourceStreamLabel: String
        if (clip.mediaType == MediaAssetType.VIDEO && clip.hasSpeedCurve) {
            val segments = SpeedCurveMapper.discretizeSegments(0L, clip.sourceSpanMs, clip.effectiveSpeedCurve)
            val prePrefix = if (preParts.isNotEmpty()) preParts.joinToString(",") + "," else ""
            val splitLabels = segments.indices.joinToString("") { "[scv_${clipIndex}_$it]" }
            speedStageChains += "[$inputIndex:v]${prePrefix}setpts=PTS-STARTPTS,split=${segments.size}$splitLabels"
            segments.forEachIndexed { sIdx, seg ->
                val st = fmtSec(seg.sourceStartMs)
                val en = fmtSec(seg.sourceEndMs)
                speedStageChains += "[scv_${clipIndex}_$sIdx]trim=start=$st:end=$en,setpts=(PTS-STARTPTS)*${fmtDouble(1.0 / seg.averageSpeed)},fps=$fps[scvo_${clipIndex}_$sIdx]"
            }
            val concatIn = segments.indices.joinToString("") { "[scvo_${clipIndex}_$it]" }
            val revSuffix = if (clip.reverse) ",reverse" else ""
            speedStageChains += "${concatIn}concat=n=${segments.size}:v=1:a=0${revSuffix},setpts=PTS-STARTPTS[vpre_$clipIndex]"
            sourceStreamLabel = "vpre_$clipIndex"
        } else {
            if (clip.mediaType == MediaAssetType.VIDEO) {
                if (abs(clip.safeSpeed - 1f) > 0.01f) {
                    preParts += "setpts=${fmtDouble(1.0 / clip.safeSpeed)}*PTS"
                }
                if (clip.reverse) {
                    preParts += "reverse"
                }
            }
            preParts += "fps=$fps"
            preParts += "setpts=PTS-STARTPTS"
            speedStageChains += "[$inputIndex:v]${preParts.joinToString(",")}[vpre_$clipIndex]"
            sourceStreamLabel = "vpre_$clipIndex"
        }

        // 4. Unified Geometry & Background Compositing (handles scale<1, scale==1, scale>1, offsetX/Y, solid & blur identically! Fixes F06!)
        val scaledW = CanvasAspectRatio.evenDim((outW * transform.scale).roundToInt().coerceIn(16, MAX_ENCODER_DIMENSION))
        val scaledH = CanvasAspectRatio.evenDim((outH * transform.scale).roundToInt().coerceIn(16, MAX_ENCODER_DIMENSION))
        val bgChain = if (blurBackground) {
            "[bg_$clipIndex]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,boxblur=20:5,setsar=1[bgc_$clipIndex]"
        } else {
            "[bg_$clipIndex]scale=$outW:$outH,setsar=1,drawbox=x=0:y=0:w=iw:h=ih:color=$bgHex:t=fill[bgc_$clipIndex]"
        }

        val fgExtras = mutableListOf("scale=$scaledW:$scaledH:force_original_aspect_ratio=decrease", "setsar=1")
        if (clip.opacity < 0.995f) {
            fgExtras += "format=rgba"
            fgExtras += "colorchannelmixer=aa=${fmtFloat(clip.opacity.coerceIn(0.05f, 1f))}"
        }
        val fgChain = "[fg_$clipIndex]${fgExtras.joinToString(",")}[fgc_$clipIndex]"

        val xExpr = if (clip.keyframes.any { it.property == KeyframeProperty.OFFSET_X }) {
            val expr = KeyframeEvaluator.buildFfmpegExpression(clip.keyframes, KeyframeProperty.OFFSET_X, transform.offsetX)
            "(W-w)/2+($expr)*W"
        } else {
            val offX = (transform.offsetX * outW).roundToInt()
            "(W-w)/2+$offX"
        }
        val yExpr = if (clip.keyframes.any { it.property == KeyframeProperty.OFFSET_Y }) {
            val expr = KeyframeEvaluator.buildFfmpegExpression(clip.keyframes, KeyframeProperty.OFFSET_Y, transform.offsetY)
            "(H-h)/2+($expr)*H"
        } else {
            val offY = (transform.offsetY * outH).roundToInt()
            "(H-h)/2+$offY"
        }

        // 5. Color Grading + Filter Preset + Video Fade + Strict Timebase Normalization (fixes F02 & F11!)
        val postParts = mutableListOf<String>()
        buildColorAndFilterFragments(clip.colorGrade.clamped(), clip.filterPreset, clip.filterIntensity)
            .forEach { postParts += it }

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

        postParts += "setsar=1"
        postParts += "fps=$fps"
        postParts += "settb=1/$fps"
        postParts += "format=yuv420p"
        postParts += "setpts=PTS-STARTPTS"

        val prefixChains = speedStageChains.joinToString(";")
        return "$prefixChains;" +
            "[$sourceStreamLabel]split[bg_$clipIndex][fg_$clipIndex];" +
            "$bgChain;" +
            "$fgChain;" +
            "[bgc_$clipIndex][fgc_$clipIndex]overlay=x='$xExpr':y='$yExpr':shortest=1,${postParts.joinToString(",")}[v$clipIndex]"
    }

    private fun buildVideoClipAudioChain(
        inputIndex: Int,
        clip: VideoClip,
        trackAudible: Boolean = true,
        outputLabel: String = "a$inputIndex",
    ): String {
        if (!trackAudible || !clip.effectiveAudioActive) {
            return "anullsrc=r=48000:cl=stereo:d=${fmtSec(clip.timelineDurationMs)},aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[$outputLabel]"
        }

        val postParts = mutableListOf<String>()
        val hasVolKf = clip.keyframes.any { it.property == KeyframeProperty.VOLUME }
        if (hasVolKf) {
            val volExpr = KeyframeEvaluator.buildFfmpegExpression(clip.keyframes, KeyframeProperty.VOLUME, clip.volume.coerceIn(0f, 2f))
            postParts += "volume='clip($volExpr,0,2)':eval=frame"
        } else if (abs(clip.volume - 1f) > 0.01f) {
            postParts += "volume=${fmtFloat(clip.volume.coerceIn(0f, 2f))}"
        }

        val durSec = clip.timelineDurationMs / 1000.0
        if (clip.fadeInMs > 0L) {
            val fadeIn = minOf(clip.fadeInMs / 1000.0, durSec * 0.5)
            if (fadeIn >= 0.02) postParts += "afade=t=in:st=0:d=${fmtDouble(fadeIn)}"
        }
        if (clip.fadeOutMs > 0L) {
            val fadeOut = minOf(clip.fadeOutMs / 1000.0, durSec * 0.5)
            if (fadeOut >= 0.02) {
                val startOut = (durSec - fadeOut).coerceAtLeast(0.0)
                postParts += "afade=t=out:st=${fmtDouble(startOut)}:d=${fmtDouble(fadeOut)}"
            }
        }
        postParts += "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo"
        postParts += "asetpts=PTS-STARTPTS"

        if (clip.hasSpeedCurve) {
            val segments = SpeedCurveMapper.discretizeSegments(0L, clip.sourceSpanMs, clip.effectiveSpeedCurve)
            val chains = mutableListOf<String>()
            val splitLabels = segments.indices.joinToString("") { "[sca_${outputLabel}_$it]" }
            chains += "[$inputIndex:a]asetpts=PTS-STARTPTS,asplit=${segments.size}$splitLabels"
            segments.forEachIndexed { sIdx, seg ->
                val st = fmtSec(seg.sourceStartMs)
                val en = fmtSec(seg.sourceEndMs)
                chains += "[sca_${outputLabel}_$sIdx]atrim=start=$st:end=$en,asetpts=PTS-STARTPTS,${buildAtempoChain(seg.averageSpeed)}[scao_${outputLabel}_$sIdx]"
            }
            val concatIn = segments.indices.joinToString("") { "[scao_${outputLabel}_$it]" }
            val revPart = if (clip.reverse) ",areverse" else ""
            chains += "${concatIn}concat=n=${segments.size}:v=0:a=1${revPart},${postParts.joinToString(",")}[$outputLabel]"
            return chains.joinToString(";")
        }

        val parts = mutableListOf<String>()
        if (abs(clip.safeSpeed - 1f) > 0.01f) {
            parts += buildAtempoChain(clip.safeSpeed)
        }
        if (clip.reverse) {
            parts += "areverse"
        }
        parts += postParts
        return "[$inputIndex:a]${parts.joinToString(",")}[$outputLabel]"
    }

    private fun appendMainTrackVideoStitch(
        resolved: ResolvedTimeline,
        fps: Int,
        filters: MutableList<String>,
    ): String {
        val spans = resolved.spans
        if (spans.size == 1) return "v0"

        val transitionsByFrom = resolved.transitions.associateBy { it.fromIndex }
        if (transitionsByFrom.isEmpty()) {
            val inputs = spans.indices.joinToString("") { "[v$it]" }
            filters += "${inputs}concat=n=${spans.size}:v=1:a=0,fps=$fps,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[vmain]"
            return "vmain"
        }

        var currentV = "v0"
        var runningDurationMs = spans[0].durationMs

        for (i in 0 until spans.lastIndex) {
            val nextV = "v${i + 1}"
            val outV = if (i == spans.lastIndex - 1) "vmain" else "vm_$i"
            val trans = transitionsByFrom[i]

            if (trans != null && trans.overlapMs >= 100L) {
                val offsetMs = (runningDurationMs - trans.overlapMs).coerceAtLeast(0L)
                filters += "[$currentV][$nextV]xfade=transition=${trans.transition.xfadeName}:duration=${fmtSec(trans.overlapMs)}:offset=${fmtSec(offsetMs)},fps=$fps,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[$outV]"
                runningDurationMs = runningDurationMs + spans[i + 1].durationMs - trans.overlapMs
            } else {
                filters += "[$currentV][$nextV]concat=n=2:v=1:a=0,fps=$fps,settb=1/$fps,format=yuv420p,setpts=PTS-STARTPTS[$outV]"
                runningDurationMs += spans[i + 1].durationMs
            }
            currentV = outV
        }
        return currentV
    }

    /**
     * Shared main-track audio stitcher used by BOTH video+audio export AND audio-only export (fixes F04!).
     */
    private fun appendMainTrackAudioStitch(
        resolved: ResolvedTimeline,
        clipLabelPrefix: String,
        outputLabel: String,
        filters: MutableList<String>,
    ): String {
        val spans = resolved.spans
        if (spans.size == 1) return "${clipLabelPrefix}0"

        val transitionsByFrom = resolved.transitions.associateBy { it.fromIndex }
        if (transitionsByFrom.isEmpty()) {
            val inputs = spans.indices.joinToString("") { "[${clipLabelPrefix}$it]" }
            filters += "${inputs}concat=n=${spans.size}:v=0:a=1,aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[$outputLabel]"
            return outputLabel
        }

        var currentA = "${clipLabelPrefix}0"
        for (i in 0 until spans.lastIndex) {
            val nextA = "${clipLabelPrefix}${i + 1}"
            val outA = if (i == spans.lastIndex - 1) outputLabel else "${outputLabel}_m$i"
            val trans = transitionsByFrom[i]
            if (trans != null && trans.overlapMs >= 100L) {
                filters += "[$currentA][$nextA]acrossfade=d=${fmtSec(trans.overlapMs)}:c1=tri:c2=tri,aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[$outA]"
            } else {
                filters += "[$currentA][$nextA]concat=n=2:v=0:a=1,aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[$outA]"
            }
            currentA = outA
        }
        return currentA
    }

    private fun appendUnifiedAudioMix(
        baseAudioLabel: String,
        activeAudioClips: List<AudioClip>,
        audioInputIndices: IntArray,
        pipAudioEntries: List<Pair<Int, OverlayClip>>,
        totalDurationMs: Long,
        filters: MutableList<String>,
    ): String {
        if (activeAudioClips.isEmpty() && pipAudioEntries.isEmpty()) {
            filters += "[$baseAudioLabel]atrim=0:${fmtSec(totalDurationMs)},asetpts=PTS-STARTPTS[aout]"
            return "aout"
        }

        val voiceClips = activeAudioClips.withIndex().filter { it.value.trackIndex != 0 }
        val bgmDuckTargets = activeAudioClips.withIndex().filter { it.value.trackIndex == 0 && it.value.duckingEnabled }
        val useSidechainDuck = bgmDuckTargets.isNotEmpty() && voiceClips.isNotEmpty()

        val mixInputs = mutableListOf("[$baseAudioLabel]")
        val voiceLabelsForSidechain = mutableListOf<String>()

        activeAudioClips.forEachIndexed { idx, clip ->
            val inputIndex = audioInputIndices[idx]
            val label = "aud_$idx"
            filters += buildStandaloneAudioClipFilter(inputIndex, clip, label)
            if (useSidechainDuck && clip.trackIndex != 0) {
                filters += "[$label]asplit[${label}_mix][${label}_sc]"
                mixInputs += "[${label}_mix]"
                voiceLabelsForSidechain += "[${label}_sc]"
            } else if (!useSidechainDuck || !(clip.trackIndex == 0 && clip.duckingEnabled)) {
                mixInputs += "[$label]"
            }
        }

        if (useSidechainDuck) {
            val scBus = if (voiceLabelsForSidechain.size == 1) {
                voiceLabelsForSidechain.single().removeSurrounding("[", "]")
            } else {
                filters += "${voiceLabelsForSidechain.joinToString("")}amix=inputs=${voiceLabelsForSidechain.size}:duration=longest:normalize=0[sc_voice_bus]"
                "sc_voice_bus"
            }
            if (bgmDuckTargets.size == 1) {
                val idx = bgmDuckTargets.single().index
                filters += "[aud_$idx][$scBus]sidechaincompress=threshold=0.04:ratio=6:attack=25:release=320[aud_duck_$idx]"
                mixInputs += "[aud_duck_$idx]"
            } else {
                val scSplits = bgmDuckTargets.indices.joinToString("") { "[sc_v_$it]" }
                filters += "[$scBus]asplit=${bgmDuckTargets.size}$scSplits"
                bgmDuckTargets.forEachIndexed { sIdx, indexed ->
                    filters += "[aud_${indexed.index}][sc_v_$sIdx]sidechaincompress=threshold=0.04:ratio=6:attack=25:release=320[aud_duck_${indexed.index}]"
                    mixInputs += "[aud_duck_${indexed.index}]"
                }
            }
        }

        pipAudioEntries.forEachIndexed { idx, (inputIndex, ov) ->
            val label = "pip_a$idx"
            val parts = mutableListOf<String>()
            if (abs(ov.volume - 1f) > 0.01f) {
                parts += "volume=${fmtFloat(ov.volume.coerceIn(0f, 2f))}"
            }
            parts += "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo"
            if (ov.timelineStartMs > 0L) {
                parts += "adelay=${ov.timelineStartMs}|${ov.timelineStartMs}"
            }
            filters += "[$inputIndex:a]${parts.joinToString(",")}[$label]"
            mixInputs += "[$label]"
        }

        filters += "${mixInputs.joinToString("")}amix=inputs=${mixInputs.size}:duration=first:dropout_transition=2:normalize=0,atrim=0:${fmtSec(totalDurationMs)},alimiter=limit=0.95[aout]"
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
        if (clip.reverse) {
            parts += "areverse"
        }
        if (clip.voiceEnhance) {
            parts += "highpass=f=85"
            parts += "lowpass=f=11500"
            parts += "acompressor=threshold=-18dB:ratio=3:attack=5:release=60"
        }
        if (clip.loudnessNormalize) {
            parts += "loudnorm=I=-16:TP=-1.5:LRA=11"
        }
        val hasVolKf = clip.keyframes.any { it.property == KeyframeProperty.VOLUME }
        if (hasVolKf) {
            val volExpr = KeyframeEvaluator.buildFfmpegExpression(clip.keyframes, KeyframeProperty.VOLUME, clip.volume.coerceIn(0f, 2f))
            parts += "volume='clip($volExpr,0,2)':eval=frame"
        } else if (abs(clip.volume - 1f) > 0.01f) {
            parts += "volume=${fmtFloat(clip.volume.coerceIn(0f, 2f))}"
        }
        if (abs(clip.pan) > 0.02f) {
            val p = clip.pan.coerceIn(-1f, 1f)
            val leftGain = (1f - maxOf(0f, p)).coerceIn(0f, 1f)
            val rightGain = (1f + minOf(0f, p)).coerceIn(0f, 1f)
            parts += "pan=stereo|c0=${fmtFloat(leftGain)}*c0|c1=${fmtFloat(rightGain)}*c1"
        }
        val durSec = clip.timelineDurationMs / 1000.0
        if (clip.fadeInMs > 0L) {
            val fadeIn = minOf(clip.fadeInMs / 1000.0, durSec * 0.5)
            if (fadeIn >= 0.02) parts += "afade=t=in:st=0:d=${fmtDouble(fadeIn)}"
        }
        if (clip.fadeOutMs > 0L) {
            val fadeOut = minOf(clip.fadeOutMs / 1000.0, durSec * 0.5)
            if (fadeOut >= 0.02) {
                val startOut = (durSec - fadeOut).coerceAtLeast(0.0)
                parts += "afade=t=out:st=${fmtDouble(startOut)}:d=${fmtDouble(fadeOut)}"
            }
        }
        parts += "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo"
        if (clip.timelineStartMs > 0L) {
            parts += "adelay=${clip.timelineStartMs}|${clip.timelineStartMs}"
        }
        return "[$inputIndex:a]${parts.joinToString(",")}[$outputLabel]"
    }

    private fun buildInlinePipMaskFilter(overlay: OverlayClip, width: Int, height: Int): String? {
        val shape = overlay.maskShape
        val inv = overlay.maskInvert
        return when (shape) {
            LayerMaskShape.NONE -> null
            LayerMaskShape.ROUNDED_RECT -> {
                val r = (minOf(width, height) * overlay.cornerRadiusFraction.coerceIn(0f, 0.5f)).roundToInt()
                if (r < 2 && !inv) return null
                val cond = "lte(hypot(max(0,max($r-X,X-(W-1-$r))),max(0,max($r-Y,Y-(H-1-$r)))),$r)"
                val aExpr = if (inv) "if($cond,0,alpha(X,Y))" else "if($cond,alpha(X,Y),0)"
                "geq=r='r(X,Y)':g='g(X,Y)':b='b(X,Y)':a='$aExpr'"
            }
            LayerMaskShape.CIRCLE -> {
                val cond = "lte(hypot((X-W/2)/(W/2),(Y-H/2)/(H/2)),1)"
                val aExpr = if (inv) "if($cond,0,alpha(X,Y))" else "if($cond,alpha(X,Y),0)"
                "geq=r='r(X,Y)':g='g(X,Y)':b='b(X,Y)':a='$aExpr'"
            }
            LayerMaskShape.RECT -> {
                val margin = 0.08
                val cond = "between(X,W*$margin,W*(1-$margin))*between(Y,H*$margin,H*(1-$margin))"
                val aExpr = if (inv) "if($cond,0,alpha(X,Y))" else "if($cond,alpha(X,Y),0)"
                "geq=r='r(X,Y)':g='g(X,Y)':b='b(X,Y)':a='$aExpr'"
            }
            LayerMaskShape.LINEAR -> {
                val feather = overlay.maskFeather.coerceIn(0.05f, 0.9f)
                val ramp = "clip((1-Y/H)/${fmtFloat(feather)},0,1)"
                val aExpr = if (inv) "alpha(X,Y)*(1-$ramp)" else "alpha(X,Y)*$ramp"
                "geq=r='r(X,Y)':g='g(X,Y)':b='b(X,Y)':a='$aExpr'"
            }
        }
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
        val resolved = MediaRenderPlan.resolveColor(grade, preset, intensity)
        val list = mutableListOf<String>()
        if (abs(resolved.brightness) > 0.005f || abs(resolved.contrast - 1f) > 0.005f || abs(resolved.saturation - 1f) > 0.005f) {
            list += "eq=brightness=${fmtFloat(resolved.brightness)}" +
                ":contrast=${fmtFloat(resolved.contrast)}" +
                ":saturation=${fmtFloat(resolved.saturation)}"
        }
        if (!resolved.isIdentityMatrix) {
            list += "colorchannelmixer=" +
                "rr=${fmtFloat(resolved.rr)}:rg=${fmtFloat(resolved.rg)}:rb=${fmtFloat(resolved.rb)}:" +
                "gr=${fmtFloat(resolved.gr)}:gg=${fmtFloat(resolved.gg)}:gb=${fmtFloat(resolved.gb)}:" +
                "br=${fmtFloat(resolved.br)}:bg=${fmtFloat(resolved.bg)}:bb=${fmtFloat(resolved.bb)}"
        }
        if (resolved.sharpen > 0.02f) {
            val amt = (resolved.sharpen * 1.5f).coerceIn(0.1f, 1.5f)
            list += "unsharp=5:5:${fmtFloat(amt)}:5:5:0.0"
        }
        if (resolved.blur > 0.02f) {
            val radius = (resolved.blur * 12f).roundToInt().coerceIn(1, 12)
            list += "boxblur=$radius:1"
        }
        if (resolved.vignette > 0.02f) {
            val angle = (0.35 + resolved.vignette.coerceIn(0f, 1f) * 0.85)
            list += "vignette=angle=${fmtDouble(angle)}"
        }
        return list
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
