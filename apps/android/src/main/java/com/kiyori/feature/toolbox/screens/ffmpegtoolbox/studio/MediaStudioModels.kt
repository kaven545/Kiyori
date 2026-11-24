package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable

internal fun newStudioId(prefix: String): String =
    "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(10)}"

@Serializable
enum class MediaAssetType {
    VIDEO,
    IMAGE,
}

@Serializable
enum class CanvasAspectRatio(
    val label: String,
    val ratioWidth: Int,
    val ratioHeight: Int,
) {
    RATIO_16_9("16:9", 16, 9),
    RATIO_9_16("9:16", 9, 16),
    RATIO_1_1("1:1", 1, 1),
    RATIO_4_3("4:3", 4, 3),
    RATIO_3_4("3:4", 3, 4),
    RATIO_21_9("21:9", 21, 9),
    ORIGINAL("原始", 0, 0);

    fun resolveDimensions(
        baseShortSide: Int,
        sourceWidth: Int = 1920,
        sourceHeight: Int = 1080,
    ): Pair<Int, Int> {
        val safeShort = baseShortSide.coerceIn(360, 2160)
        if (this == ORIGINAL) {
            val w = sourceWidth.coerceAtLeast(16)
            val h = sourceHeight.coerceAtLeast(16)
            val scale = if (minOf(w, h) > safeShort) safeShort.toDouble() / minOf(w, h) else 1.0
            return evenDim((w * scale).toInt()) to evenDim((h * scale).toInt())
        }
        val (w, h) = if (ratioWidth >= ratioHeight) {
            val height = safeShort
            val width = (safeShort.toDouble() * ratioWidth / ratioHeight).toInt()
            width to height
        } else {
            val width = safeShort
            val height = (safeShort.toDouble() * ratioHeight / ratioWidth).toInt()
            width to height
        }
        return evenDim(w) to evenDim(h)
    }

    companion object {
        fun evenDim(value: Int): Int = ((value.coerceIn(16, 4096) + 1) / 2) * 2

        fun fromWire(value: String?): CanvasAspectRatio? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return when (clean) {
                "16:9", "RATIO_16_9", "LANDSCAPE" -> RATIO_16_9
                "9:16", "RATIO_9_16", "PORTRAIT", "VERTICAL" -> RATIO_9_16
                "1:1", "RATIO_1_1", "SQUARE" -> RATIO_1_1
                "4:3", "RATIO_4_3" -> RATIO_4_3
                "3:4", "RATIO_3_4" -> RATIO_3_4
                "21:9", "RATIO_21_9", "CINEMA" -> RATIO_21_9
                "ORIGINAL", "AUTO" -> ORIGINAL
                else -> entries.firstOrNull { it.name == clean || it.label == clean }
            }
        }
    }
}

@Serializable
enum class ExportResolution(val label: String, val shortSide: Int, val defaultBitrateMbps: Int) {
    P480("480P", 480, 2),
    P720("720P", 720, 4),
    P1080("1080P", 1080, 8),
    P2K("2K", 1440, 14),
    P4K("4K", 2160, 24);

    companion object {
        fun fromWire(value: String?): ExportResolution? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label == clean || "${it.shortSide}P" == clean }
        }
    }
}

@Serializable
enum class ExportFormat(val label: String, val extension: String, val mimeType: String, val audioOnly: Boolean = false) {
    MP4("MP4 视频", "mp4", "video/mp4"),
    MOV("MOV 视频", "mov", "video/quicktime"),
    GIF("GIF 动图", "gif", "image/gif"),
    M4A("M4A 音频", "m4a", "audio/mp4", audioOnly = true),
    MP3("MP3 音频", "mp3", "audio/mpeg", audioOnly = true),
    WAV("WAV 无损音频", "wav", "audio/wav", audioOnly = true),
    SRT("SRT 字幕", "srt", "application/x-subrip", audioOnly = true);

    companion object {
        fun fromWire(value: String?): ExportFormat? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.extension.uppercase(Locale.ROOT) == clean }
        }
    }
}

@Serializable
enum class FilterPreset(val label: String, val badge: String) {
    NONE("原图", "无"),
    CINEMATIC("电影青橙", "电影"),
    WARM_SUNSET("日落暖调", "暖调"),
    COOL_CYBER("赛博冷蓝", "冷蓝"),
    VINTAGE_FILM("复古胶片", "胶片"),
    BW_NOIR("黑白质感", "黑白"),
    FRESH_VLOG("清新 Vlog", "清新"),
    VIVID_HDR("鲜艳 HDR", "鲜艳"),
    JAPANESE_SOFT("日系柔和", "日系"),
    MOODY_DARK("暗调情绪", "暗调"),
    BLACK_GOLD("黑金夜景", "黑金"),
    TEAL_FILM("青绿胶片", "青绿");

    companion object {
        fun fromWire(value: String?): FilterPreset? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label.equals(value.trim(), ignoreCase = true) }
        }
    }
}

@Serializable
enum class ClipTransition(val label: String, val xfadeName: String) {
    NONE("无转场", ""),
    FADE("叠化淡入", "fade"),
    DISSOLVE("柔和溶解", "dissolve"),
    WIPE_LEFT("向左擦除", "wipeleft"),
    WIPE_RIGHT("向右擦除", "wiperight"),
    SLIDE_UP("上滑切入", "slideup"),
    SLIDE_LEFT("左滑推入", "slideleft"),
    ZOOM_IN("缩放推进", "zoomin"),
    CIRCLE_OPEN("圆形展开", "circleopen"),
    RADIAL("径向扫描", "radial");

    companion object {
        fun fromWire(value: String?): ClipTransition? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull {
                it.name == clean ||
                    it.xfadeName.equals(value.trim(), ignoreCase = true) ||
                    it.label.equals(value.trim(), ignoreCase = true)
            }
        }
    }
}

@Serializable
enum class TextStylePreset(
    val label: String,
    val textColorArgb: Long,
    val strokeColorArgb: Long,
    val strokeWidthPx: Float,
    val backgroundColorArgb: Long,
    val bold: Boolean,
) {
    SUBTITLE_CLASSIC("经典字幕", 0xFFFFFFFF, 0xCC000000, 4f, 0x00000000, false),
    SUBTITLE_PILL("黑底胶囊", 0xFFFFFFFF, 0x00000000, 0f, 0xB8141418, false),
    TITLE_CINEMA("电影大片", 0xFFFDF7E3, 0x80000000, 3f, 0x00000000, true),
    VLOG_YELLOW("活力黄字", 0xFFFFE066, 0xEE18181B, 6f, 0x00000000, true),
    BADGE_ACCENT("醒目标签", 0xFFFFFFFF, 0x00000000, 0f, 0xE62563EB, true),
    MINIMAL_LIGHT("极简白卡", 0xFF18181B, 0x00000000, 0f, 0xE6FFFFFF, true),
    NEON_CYAN("霓虹青蓝", 0xFF7DF9FF, 0xDD0B1C2C, 5f, 0x00000000, true),
    KINETIC_RED("热力红标", 0xFFFFFFFF, 0x00000000, 0f, 0xEBDC2626, true);

    companion object {
        fun fromWire(value: String?): TextStylePreset? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label.equals(value.trim(), ignoreCase = true) }
        }
    }
}

@Serializable
enum class TextAnimation(val label: String) {
    NONE("无动效"),
    FADE("淡入淡出"),
    POP("弹跳出现"),
    SLIDE_UP("上浮显现");

    companion object {
        fun fromWire(value: String?): TextAnimation? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label.equals(value.trim(), ignoreCase = true) }
        }
    }
}

@Serializable
data class ColorGrade(
    val brightness: Float = 0f,   // -0.5 .. 0.5
    val contrast: Float = 1f,     // 0.2 .. 2.0
    val saturation: Float = 1f,   // 0.0 .. 2.5
    val exposure: Float = 0f,     // -0.5 .. 0.5
    val temperature: Float = 0f,  // -1.0 (cool) .. 1.0 (warm)
    val vignette: Float = 0f,     // 0.0 .. 1.0
    val sharpen: Float = 0f,      // 0.0 .. 1.0
    val blur: Float = 0f,         // 0.0 .. 1.0
) {
    val isNeutral: Boolean
        get() = brightness == 0f &&
            contrast == 1f &&
            saturation == 1f &&
            exposure == 0f &&
            temperature == 0f &&
            vignette == 0f &&
            sharpen == 0f &&
            blur == 0f

    fun clamped(): ColorGrade = copy(
        brightness = brightness.coerceIn(-0.5f, 0.5f),
        contrast = contrast.coerceIn(0.2f, 2.0f),
        saturation = saturation.coerceIn(0f, 2.5f),
        exposure = exposure.coerceIn(-0.5f, 0.5f),
        temperature = temperature.coerceIn(-1f, 1f),
        vignette = vignette.coerceIn(0f, 1f),
        sharpen = sharpen.coerceIn(0f, 1f),
        blur = blur.coerceIn(0f, 1f),
    )
}

@Serializable
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    fun normalized(): CropRect {
        val l = left.coerceIn(0f, 0.9f)
        val t = top.coerceIn(0f, 0.9f)
        val r = right.coerceIn(l + 0.1f, 1f)
        val b = bottom.coerceIn(t + 0.1f, 1f)
        return CropRect(l, t, r, b)
    }

    val isFull: Boolean
        get() = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f
}

@Serializable
data class ClipTransform(
    val rotationDegrees: Int = 0, // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val scale: Float = 1f,        // 0.5 .. 3.0
    val offsetX: Float = 0f,      // -0.5 .. 0.5
    val offsetY: Float = 0f,      // -0.5 .. 0.5
    val crop: CropRect? = null,
) {
    fun normalized(): ClipTransform = copy(
        rotationDegrees = ((rotationDegrees % 360) + 360) % 360,
        scale = scale.coerceIn(0.5f, 3f),
        offsetX = offsetX.coerceIn(-0.5f, 0.5f),
        offsetY = offsetY.coerceIn(-0.5f, 0.5f),
        crop = crop?.normalized()?.takeUnless { it.isFull },
    )
}

@Serializable
data class VideoClip(
    val id: String = newStudioId("clip"),
    val sourcePath: String,
    val displayName: String,
    val mediaType: MediaAssetType = MediaAssetType.VIDEO,
    val sourceDurationMs: Long = 5_000L,
    val width: Int = 1920,
    val height: Int = 1080,
    val hasAudio: Boolean = true,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val speed: Float = 1f,
    val reverse: Boolean = false,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val videoFadeInMs: Long = 0L,
    val videoFadeOutMs: Long = 0L,
    val audioSeparated: Boolean = false,
    val colorGrade: ColorGrade = ColorGrade(),
    val filterPreset: FilterPreset = FilterPreset.NONE,
    val filterIntensity: Float = 0.85f,
    val transform: ClipTransform = ClipTransform(),
    val transitionOut: ClipTransition = ClipTransition.NONE,
    val transitionDurationMs: Long = 500L,
    val isFreezeFrame: Boolean = false,
) {
    val safeSpeed: Float get() = speed.coerceIn(0.25f, 4f)

    val sourceSpanMs: Long
        get() = (trimEndMs.coerceAtMost(sourceDurationMs.coerceAtLeast(100L)) - trimStartMs.coerceAtLeast(0L))
            .coerceAtLeast(100L)

    /** Effective playback duration on the timeline after trimming and speed scaling. */
    val timelineDurationMs: Long
        get() = if (mediaType == MediaAssetType.IMAGE) {
            sourceSpanMs
        } else {
            (sourceSpanMs / safeSpeed).toLong().coerceAtLeast(100L)
        }

    val effectiveAudioActive: Boolean
        get() = mediaType == MediaAssetType.VIDEO && hasAudio && !muted && !audioSeparated && volume > 0.001f
}

@Serializable
data class OverlayClip(
    val id: String = newStudioId("pip"),
    val sourcePath: String,
    val displayName: String,
    val mediaType: MediaAssetType = MediaAssetType.IMAGE,
    val sourceDurationMs: Long = 4_000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val timelineStartMs: Long = 0L,
    val normalizedX: Float = 0.72f, // center X in 0..1
    val normalizedY: Float = 0.24f, // center Y in 0..1
    val widthFraction: Float = 0.34f, // 0.1..1.0 of output canvas width
    val width: Int = 16,
    val height: Int = 9,
    val cornerRadiusFraction: Float = 0.06f,
    val opacity: Float = 1f,
    val muted: Boolean = true,
) {
    val aspectRatio: Float
        get() = if (width > 0 && height > 0) (width.toFloat() / height.toFloat()).coerceIn(0.35f, 3.0f) else 16f / 9f

    val timelineDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(200L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs
}

@Serializable
data class AudioClip(
    val id: String = newStudioId("aud"),
    val sourcePath: String,
    val displayName: String,
    val trackIndex: Int = 0, // 0 = BGM, 1 = Voice/SFX
    val sourceDurationMs: Long = 10_000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val timelineStartMs: Long = 0L,
    val volume: Float = 0.85f,
    val muted: Boolean = false,
    val speed: Float = 1f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val voiceEnhance: Boolean = false,
    val loudnessNormalize: Boolean = false,
    val waveform: List<Float> = emptyList(),
) {
    val safeSpeed: Float get() = speed.coerceIn(0.5f, 2f)

    val timelineDurationMs: Long
        get() = ((trimEndMs - trimStartMs).coerceAtLeast(100L) / safeSpeed).toLong().coerceAtLeast(100L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs
}

@Serializable
data class TextOverlayItem(
    val id: String = newStudioId("txt"),
    val text: String,
    val timelineStartMs: Long = 0L,
    val timelineEndMs: Long = 3_000L,
    val normalizedX: Float = 0.5f,
    val normalizedY: Float = 0.82f,
    val fontSizeSp: Float = 36f,
    val scale: Float = 1f,
    val rotationDegrees: Float = 0f,
    val textColorArgb: Long = TextStylePreset.SUBTITLE_CLASSIC.textColorArgb,
    val strokeColorArgb: Long = TextStylePreset.SUBTITLE_CLASSIC.strokeColorArgb,
    val strokeWidthPx: Float = TextStylePreset.SUBTITLE_CLASSIC.strokeWidthPx,
    val backgroundColorArgb: Long = TextStylePreset.SUBTITLE_CLASSIC.backgroundColorArgb,
    val bold: Boolean = false,
    val stylePreset: TextStylePreset = TextStylePreset.SUBTITLE_CLASSIC,
    val animation: TextAnimation = TextAnimation.FADE,
    val isSubtitle: Boolean = false,
) {
    val durationMs: Long get() = (timelineEndMs - timelineStartMs).coerceAtLeast(200L)
}

@Serializable
data class TimelineMarker(
    val id: String = newStudioId("mrk"),
    val positionMs: Long,
    val label: String,
    val kind: String = "manual", // manual, beat, scene, silence, ai
)

@Serializable
data class ExportSettings(
    val format: ExportFormat = ExportFormat.MP4,
    val resolution: ExportResolution = ExportResolution.P1080,
    val fps: Int = 30,
    val videoBitrateMbps: Int = 8,
    val audioBitrateKbps: Int = 192,
    val outputFileName: String = "",
    val exportToPublicDownloads: Boolean = true,
)

@Serializable
enum class CollabActor {
    HUMAN,
    AI,
    SYSTEM,
}

@Serializable
data class AiCollabEvent(
    val id: String = newStudioId("evt"),
    val timestampMs: Long = System.currentTimeMillis(),
    val actor: CollabActor,
    val summary: String,
)

@Serializable
data class MediaProject(
    val id: String = newStudioId("proj"),
    val name: String = "未命名剪辑",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val canvasAspect: CanvasAspectRatio = CanvasAspectRatio.RATIO_16_9,
    val canvasBackgroundColor: Long = 0xFF0B0C10,
    val canvasBlurBackground: Boolean = false,
    val fps: Int = 30,
    val resolution: ExportResolution = ExportResolution.P1080,
    val videoClips: List<VideoClip> = emptyList(),
    val overlayClips: List<OverlayClip> = emptyList(),
    val audioClips: List<AudioClip> = emptyList(),
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val markers: List<TimelineMarker> = emptyList(),
) {
    /** Computed start/end ranges on the timeline for each main-track video clip, accounting for transition overlap. */
    fun mainTrackSpans(): List<ClipTimelineSpan> {
        if (videoClips.isEmpty()) return emptyList()
        val spans = ArrayList<ClipTimelineSpan>(videoClips.size)
        var cursor = 0L
        videoClips.forEachIndexed { index, clip ->
            val duration = clip.timelineDurationMs
            val start = cursor
            val end = start + duration
            spans += ClipTimelineSpan(index = index, clip = clip, startMs = start, endMs = end)
            val next = videoClips.getOrNull(index + 1)
            val overlap = if (next != null && clip.transitionOut != ClipTransition.NONE) {
                val maxAllowed = (minOf(duration, next.timelineDurationMs) * 0.45).toLong().coerceAtLeast(0L)
                clip.transitionDurationMs.coerceIn(0L, maxAllowed)
            } else {
                0L
            }
            cursor = (end - overlap).coerceAtLeast(start + 100L)
        }
        return spans
    }

    val totalDurationMs: Long
        get() {
            val videoEnd = mainTrackSpans().lastOrNull()?.endMs ?: 0L
            val audioEnd = audioClips.maxOfOrNull { it.timelineEndMs } ?: 0L
            val textEnd = textOverlays.maxOfOrNull { it.timelineEndMs } ?: 0L
            val pipEnd = overlayClips.maxOfOrNull { it.timelineEndMs } ?: 0L
            return maxOf(videoEnd, audioEnd, textEnd, pipEnd)
        }

    fun resolveVideoAt(playheadMs: Long): ActiveClipFrame? {
        val spans = mainTrackSpans()
        if (spans.isEmpty()) return null
        val clamped = playheadMs.coerceIn(0L, (spans.last().endMs - 1L).coerceAtLeast(0L))
        // Prefer the later clip during transition overlap so preview shows incoming cut smoothly.
        val span = spans.lastOrNull { clamped in it.startMs until it.endMs } ?: spans.last()
        val offsetTimelineMs = (clamped - span.startMs).coerceIn(0L, span.clip.timelineDurationMs)
        val rawSourceOffset = (offsetTimelineMs * span.clip.safeSpeed).toLong()
        val sourcePosMs = if (span.clip.reverse) {
            (span.clip.trimEndMs - rawSourceOffset).coerceIn(span.clip.trimStartMs, span.clip.trimEndMs)
        } else {
            (span.clip.trimStartMs + rawSourceOffset).coerceIn(span.clip.trimStartMs, span.clip.trimEndMs)
        }
        return ActiveClipFrame(
            span = span,
            offsetInClipMs = offsetTimelineMs,
            sourcePositionMs = sourcePosMs,
        )
    }

    /** Resolves an active inter-clip transition at [playheadMs] for live preview animation. */
    fun resolveActiveTransitionAt(playheadMs: Long): ActiveTransitionState? {
        val spans = mainTrackSpans()
        if (spans.size < 2) return null
        for (i in 0 until spans.lastIndex) {
            val outSpan = spans[i]
            val inSpan = spans[i + 1]
            val trans = outSpan.clip.transitionOut
            if (trans == ClipTransition.NONE) continue
            val overlapStart = inSpan.startMs
            val overlapEnd = outSpan.endMs
            if (overlapEnd > overlapStart && playheadMs in overlapStart..overlapEnd) {
                val progress = ((playheadMs - overlapStart).toFloat() / (overlapEnd - overlapStart).toFloat())
                    .coerceIn(0f, 1f)
                return ActiveTransitionState(
                    transition = trans,
                    progress = progress,
                    outgoingClip = outSpan.clip,
                    incomingClip = inSpan.clip,
                )
            }
        }
        return null
    }

    fun resolveCanvasDimensions(overrideResolution: ExportResolution = resolution): Pair<Int, Int> {
        val first = videoClips.firstOrNull()
        return canvasAspect.resolveDimensions(
            baseShortSide = overrideResolution.shortSide,
            sourceWidth = first?.width ?: 1920,
            sourceHeight = first?.height ?: 1080,
        )
    }
}

data class ClipTimelineSpan(
    val index: Int,
    val clip: VideoClip,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class ActiveClipFrame(
    val span: ClipTimelineSpan,
    val offsetInClipMs: Long,
    val sourcePositionMs: Long,
)

data class ActiveTransitionState(
    val transition: ClipTransition,
    val progress: Float,
    val outgoingClip: VideoClip,
    val incomingClip: VideoClip,
)

@Serializable
data class ProjectSummary(
    val id: String,
    val name: String,
    val updatedAtMs: Long,
    val clipCount: Int,
    val durationMs: Long,
    val canvasAspect: CanvasAspectRatio,
    val coverPath: String?,
)

enum class SelectionKind {
    NONE,
    VIDEO_CLIP,
    OVERLAY_CLIP,
    AUDIO_CLIP,
    TEXT_OVERLAY,
}

data class TimelineSelection(
    val kind: SelectionKind = SelectionKind.NONE,
    val itemId: String? = null,
)

enum class ExportPhase {
    IDLE,
    PREPARING,
    RENDERING,
    FINALIZING,
    COMPLETED,
    CANCELLED,
    FAILED,
}

data class ExportProgressState(
    val phase: ExportPhase = ExportPhase.IDLE,
    val progress: Float = 0f,
    val statusText: String = "",
    val fps: Float = 0f,
    val speed: Float = 0f,
    val outputPath: String? = null,
    val outputSizeBytes: Long = 0L,
    val elapsedMs: Long = 0L,
    val errorMessage: String? = null,
    val logTail: String = "",
) {
    val active: Boolean
        get() = phase == ExportPhase.PREPARING || phase == ExportPhase.RENDERING || phase == ExportPhase.FINALIZING
}

data class SmartTaskState(
    val busy: Boolean = false,
    val label: String = "",
    val progress: Float? = null,
    val lastMessage: String? = null,
    val error: String? = null,
)

data class MediaStudioState(
    val projects: List<ProjectSummary> = emptyList(),
    val activeProject: MediaProject = MediaProject(),
    val inEditor: Boolean = false,
    val selection: TimelineSelection = TimelineSelection(),
    val playheadMs: Long = 0L,
    val seekGeneration: Long = 0L,
    val isPlaying: Boolean = false,
    val timelineZoomDpPerSec: Float = 56f,
    val snapEnabled: Boolean = true,
    val showSafeGrid: Boolean = false,
    val compareOriginal: Boolean = false,
    val frameTimecodeMode: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoCount: Int = 0,
    val redoCount: Int = 0,
    val exportSettings: ExportSettings = ExportSettings(),
    val exportState: ExportProgressState = ExportProgressState(),
    val smartTask: SmartTaskState = SmartTaskState(),
    val collabEvents: List<AiCollabEvent> = emptyList(),
    val importingMedia: Boolean = false,
    val bannerMessage: String? = null,
)

internal fun formatTimecodeMs(ms: Long, includeTenths: Boolean = true): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSeconds = safe / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val tenths = (safe % 1000L) / 100L
    return if (includeTenths) {
        String.format(Locale.ROOT, "%02d:%02d.%d", minutes, seconds, tenths)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatFrameTimecodeMs(ms: Long, fps: Int): String {
    val safe = ms.coerceAtLeast(0L)
    val safeFps = fps.coerceIn(15, 60)
    val totalSeconds = safe / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val frame = (((safe % 1000L) * safeFps) / 1000L).coerceIn(0L, (safeFps - 1).toLong())
    return String.format(Locale.ROOT, "%02d:%02d:%02d", minutes, seconds, frame)
}

internal fun formatSrtTimeMs(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val hours = safe / 3_600_000L
    val minutes = (safe % 3_600_000L) / 60_000L
    val seconds = (safe % 60_000L) / 1_000L
    val millis = safe % 1_000L
    return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
}

internal fun parseSrtTimeMs(raw: String): Long? {
    val clean = raw.trim().replace('.', ',')
    val parts = clean.split(':', ',')
    if (parts.size != 4) return null
    val h = parts[0].toLongOrNull() ?: return null
    val m = parts[1].toLongOrNull() ?: return null
    val s = parts[2].toLongOrNull() ?: return null
    val ms = parts[3].padEnd(3, '0').take(3).toLongOrNull() ?: return null
    return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
}

internal fun parseSrtContent(srt: String): List<TextOverlayItem> {
    val blocks = srt.replace("\r\n", "\n").replace("\r", "\n")
        .split(Regex("\n{2,}"))
        .map { it.trim() }
        .filter { it.isNotBlank() }
    val results = mutableListOf<TextOverlayItem>()
    for (block in blocks) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
        val timeLineIndex = lines.indexOfFirst { it.contains("-->") }
        if (timeLineIndex < 0) continue
        val timeParts = lines[timeLineIndex].split("-->")
        if (timeParts.size != 2) continue
        val startMs = parseSrtTimeMs(timeParts[0]) ?: continue
        val endMs = parseSrtTimeMs(timeParts[1]) ?: continue
        val body = lines.drop(timeLineIndex + 1).joinToString("\n").trim()
        if (body.isBlank() || endMs <= startMs) continue
        results += TextOverlayItem(
            text = body,
            timelineStartMs = startMs,
            timelineEndMs = endMs,
            normalizedX = 0.5f,
            normalizedY = 0.85f,
            fontSizeSp = 34f,
            stylePreset = TextStylePreset.SUBTITLE_CLASSIC,
            textColorArgb = TextStylePreset.SUBTITLE_CLASSIC.textColorArgb,
            strokeColorArgb = TextStylePreset.SUBTITLE_CLASSIC.strokeColorArgb,
            strokeWidthPx = TextStylePreset.SUBTITLE_CLASSIC.strokeWidthPx,
            backgroundColorArgb = TextStylePreset.SUBTITLE_CLASSIC.backgroundColorArgb,
            animation = TextAnimation.NONE,
            isSubtitle = true,
        )
    }
    return results
}

internal fun buildSrtContent(items: List<TextOverlayItem>): String =
    items.sortedBy { it.timelineStartMs }
        .mapIndexed { index, item ->
            "${index + 1}\n${formatSrtTimeMs(item.timelineStartMs)} --> ${formatSrtTimeMs(item.timelineEndMs)}\n${item.text.trim()}"
        }
        .joinToString("\n\n")
