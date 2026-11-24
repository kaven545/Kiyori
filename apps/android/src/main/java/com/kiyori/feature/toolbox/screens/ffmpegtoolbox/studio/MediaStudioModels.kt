package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

internal const val CURRENT_PROJECT_SCHEMA_VERSION: Int = 2
internal const val MAX_IMAGE_DURATION_MS: Long = 600_000L
internal const val MAX_ENCODER_DIMENSION: Int = 4096

internal fun newStudioId(prefix: String): String =
    "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(10)}"

/**
 * Rational frame-accurate timebase shared across timecode formatting, frame stepping,
 * timeline snapping, preview clock, and export compilation.
 */
internal object StudioTimebase {
    fun frameDurationMs(fps: Int): Long {
        val safeFps = fps.coerceIn(15, 60)
        return (1000L + safeFps / 2) / safeFps
    }

    fun minClipDurationMs(fps: Int = 30): Long = frameDurationMs(fps).coerceAtLeast(33L)

    fun frameIndexFromMs(ms: Long, fps: Int): Long {
        val safeFps = fps.coerceIn(15, 60)
        val safeMs = ms.coerceAtLeast(0L)
        return (safeMs * safeFps + 500L) / 1000L
    }

    fun msFromFrameIndex(frameIndex: Long, fps: Int): Long {
        val safeFps = fps.coerceIn(15, 60)
        val safeFrame = frameIndex.coerceAtLeast(0L)
        return (safeFrame * 1000L + (safeFps / 2L)) / safeFps
    }

    fun stepFramesFromMs(currentMs: Long, deltaFrames: Int, fps: Int): Long {
        val nextFrame = (frameIndexFromMs(currentMs, fps) + deltaFrames.toLong()).coerceAtLeast(0L)
        return msFromFrameIndex(nextFrame, fps)
    }

    fun quantizeToFrameMs(ms: Long, fps: Int): Long =
        msFromFrameIndex(frameIndexFromMs(ms, fps), fps)
}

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
        val (rawW, rawH) = if (this == ORIGINAL) {
            val w = sourceWidth.coerceAtLeast(16).toDouble()
            val h = sourceHeight.coerceAtLeast(16).toDouble()
            val minSide = minOf(w, h)
            val scale = if (minSide > safeShort) safeShort.toDouble() / minSide else 1.0
            (w * scale) to (h * scale)
        } else if (ratioWidth >= ratioHeight) {
            val height = safeShort.toDouble()
            val width = height * ratioWidth.toDouble() / ratioHeight.toDouble()
            width to height
        } else {
            val width = safeShort.toDouble()
            val height = width * ratioHeight.toDouble() / ratioWidth.toDouble()
            width to height
        }

        // Uniformly downscale both dimensions together if the long edge exceeds encoder max (4096),
        // preserving the exact target aspect ratio instead of clamping one axis independently.
        val maxSide = maxOf(rawW, rawH)
        val capScale = if (maxSide > MAX_ENCODER_DIMENSION) MAX_ENCODER_DIMENSION.toDouble() / maxSide else 1.0
        val finalW = evenDim((rawW * capScale).roundToInt())
        val finalH = evenDim((rawH * capScale).roundToInt())
        return finalW to finalH
    }

    companion object {
        fun evenDim(value: Int): Int = ((value.coerceIn(16, MAX_ENCODER_DIMENSION) + 1) / 2) * 2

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
    VIVID_HDR("鲜艳增强", "鲜艳"),
    JAPANESE_SOFT("日系柔和", "日系"),
    MOODY_DARK("暗调情绪", "暗调"),
    BLACK_GOLD("黑金夜景", "黑金"),
    TEAL_FILM("青绿胶片", "青绿");

    companion object {
        fun fromWire(value: String?): FilterPreset? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return when (clean) {
                "VIVID", "VIVID_SDR", "鲜艳 HDR" -> VIVID_HDR
                else -> entries.firstOrNull { it.name == clean || it.label.equals(value.trim(), ignoreCase = true) }
            }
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
enum class SubtitleTimingSource(val label: String) {
    MANUAL("手动编辑"),
    SRT_IMPORT("SRT 导入"),
    SPEECH_SEGMENT_ALIGNED("语音分段对齐"),
    ESTIMATED("字数估算"),
}

@Serializable
enum class KeyframeEasing(val label: String) {
    LINEAR("线性"),
    HOLD("阶跃"),
    EASE_IN("缓入"),
    EASE_OUT("缓出"),
    EASE_IN_OUT("缓入缓出");

    companion object {
        fun fromWire(value: String?): KeyframeEasing? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label == value.trim() }
        }
    }
}

@Serializable
enum class KeyframeProperty(val label: String) {
    SCALE("缩放"),
    OFFSET_X("水平位移"),
    OFFSET_Y("垂直位移"),
    ROTATION("旋转"),
    OPACITY("不透明度"),
    VOLUME("音量"),
    WIDTH_FRACTION("宽度比例");

    companion object {
        fun fromWire(value: String?): KeyframeProperty? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label == value.trim() }
        }
    }
}

@Serializable
data class ClipKeyframe(
    val id: String = newStudioId("kf"),
    val timeOffsetMs: Long,
    val property: KeyframeProperty,
    val value: Float,
    val easing: KeyframeEasing = KeyframeEasing.EASE_IN_OUT,
)

@Serializable
data class SpeedCurvePoint(
    val sourceFraction: Float, // 0.0 .. 1.0 along trimmed source span
    val speed: Float,          // 0.25 .. 4.0
)

@Serializable
enum class SpeedCurvePreset(val label: String) {
    NONE("常规变速"),
    MONTAGE("蒙太奇"),
    HERO_TIME("英雄时刻"),
    BULLET("子弹时间"),
    JUMP_CUT("跳切加速"),
    FLASH_IN("闪进"),
    FLASH_OUT("闪出"),
    CUSTOM("自定义曲线");

    fun defaultPoints(): List<SpeedCurvePoint> = when (this) {
        NONE -> emptyList()
        MONTAGE -> listOf(
            SpeedCurvePoint(0.0f, 0.7f),
            SpeedCurvePoint(0.35f, 2.2f),
            SpeedCurvePoint(0.65f, 0.5f),
            SpeedCurvePoint(1.0f, 1.4f),
        )
        HERO_TIME -> listOf(
            SpeedCurvePoint(0.0f, 1.5f),
            SpeedCurvePoint(0.30f, 2.5f),
            SpeedCurvePoint(0.50f, 0.4f),
            SpeedCurvePoint(0.75f, 0.45f),
            SpeedCurvePoint(1.0f, 2.0f),
        )
        BULLET -> listOf(
            SpeedCurvePoint(0.0f, 2.8f),
            SpeedCurvePoint(0.28f, 0.35f),
            SpeedCurvePoint(0.72f, 0.35f),
            SpeedCurvePoint(1.0f, 2.8f),
        )
        JUMP_CUT -> listOf(
            SpeedCurvePoint(0.0f, 1.0f),
            SpeedCurvePoint(0.45f, 3.0f),
            SpeedCurvePoint(0.55f, 1.0f),
            SpeedCurvePoint(1.0f, 2.4f),
        )
        FLASH_IN -> listOf(
            SpeedCurvePoint(0.0f, 3.2f),
            SpeedCurvePoint(0.30f, 1.0f),
            SpeedCurvePoint(1.0f, 1.0f),
        )
        FLASH_OUT -> listOf(
            SpeedCurvePoint(0.0f, 1.0f),
            SpeedCurvePoint(0.70f, 1.0f),
            SpeedCurvePoint(1.0f, 3.2f),
        )
        CUSTOM -> listOf(
            SpeedCurvePoint(0.0f, 1.0f),
            SpeedCurvePoint(0.5f, 1.6f),
            SpeedCurvePoint(1.0f, 1.0f),
        )
    }

    companion object {
        fun fromWire(value: String?): SpeedCurvePreset? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label.equals(value.trim(), ignoreCase = true) }
        }
    }
}

@Serializable
enum class LayerMaskShape(val label: String) {
    NONE("无蒙版"),
    ROUNDED_RECT("圆角矩形"),
    CIRCLE("圆形"),
    RECT("矩形裁剪"),
    LINEAR("线性渐变");

    companion object {
        fun fromWire(value: String?): LayerMaskShape? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label == value.trim() }
        }
    }
}

@Serializable
enum class LayerBlendMode(val label: String, val ffmpegMode: String) {
    NORMAL("正常", "normal"),
    SCREEN("滤色", "screen"),
    MULTIPLY("正片叠底", "multiply"),
    OVERLAY("叠加", "overlay"),
    LIGHTEN("变亮", "lighten"),
    DARKEN("变暗", "darken"),
    ADD("线性减淡", "addition");

    companion object {
        fun fromWire(value: String?): LayerBlendMode? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull {
                it.name == clean || it.ffmpegMode.equals(value.trim(), ignoreCase = true) || it.label == value.trim()
            }
        }
    }
}

@Serializable
enum class TrackId(val label: String) {
    V1("主视频"),
    V2("画中画"),
    T1("文字字幕"),
    A1("音乐 A1"),
    A2("配音 A2");

    companion object {
        fun fromWire(value: String?): TrackId? {
            val clean = value?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == clean || it.label == value.trim() }
        }
    }
}

@Serializable
data class TrackState(
    val locked: Boolean = false,
    val hidden: Boolean = false,
    val muted: Boolean = false,
    val solo: Boolean = false,
)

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
        scale = scale.coerceIn(0.25f, 4f),
        offsetX = offsetX.coerceIn(-1f, 1f),
        offsetY = offsetY.coerceIn(-1f, 1f),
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
    val opacity: Float = 1f,
    val linkGroupId: String? = null,
    val keyframes: List<ClipKeyframe> = emptyList(),
    val speedCurvePreset: SpeedCurvePreset = SpeedCurvePreset.NONE,
    val speedCurvePoints: List<SpeedCurvePoint> = emptyList(),
) {
    val safeSpeed: Float get() = speed.coerceIn(0.25f, 4f)

    val effectiveSpeedCurve: List<SpeedCurvePoint>
        get() = when {
            speedCurvePreset == SpeedCurvePreset.NONE -> emptyList()
            speedCurvePoints.size >= 2 -> speedCurvePoints
            else -> speedCurvePreset.defaultPoints()
        }

    val hasSpeedCurve: Boolean
        get() = mediaType == MediaAssetType.VIDEO && effectiveSpeedCurve.size >= 2

    val maxEditableSourceDurationMs: Long
        get() = if (mediaType == MediaAssetType.IMAGE) {
            MAX_IMAGE_DURATION_MS
        } else {
            sourceDurationMs.coerceAtLeast(StudioTimebase.minClipDurationMs())
        }

    val sourceSpanMs: Long
        get() {
            val safeStart = trimStartMs.coerceAtLeast(0L)
            val safeEnd = if (mediaType == MediaAssetType.IMAGE) {
                trimEndMs.coerceIn(safeStart + 40L, MAX_IMAGE_DURATION_MS)
            } else {
                trimEndMs.coerceAtMost(sourceDurationMs.coerceAtLeast(40L))
            }
            return (safeEnd - safeStart).coerceAtLeast(40L)
        }

    /** Effective playback duration on the timeline after trimming and constant or curved speed mapping. */
    val timelineDurationMs: Long
        get() = if (mediaType == MediaAssetType.IMAGE) {
            sourceSpanMs
        } else if (hasSpeedCurve) {
            SpeedCurveMapper.computeTimelineDurationMs(sourceSpanMs, effectiveSpeedCurve)
        } else {
            (sourceSpanMs / safeSpeed).toLong().coerceAtLeast(40L)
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
    val hasAudio: Boolean = false,
    val volume: Float = 1f,
    val rotationDegrees: Float = 0f,
    val maskShape: LayerMaskShape = LayerMaskShape.ROUNDED_RECT,
    val maskFeather: Float = 0f,
    val maskInvert: Boolean = false,
    val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    val keyframes: List<ClipKeyframe> = emptyList(),
) {
    val aspectRatio: Float
        get() = if (width > 0 && height > 0) (width.toFloat() / height.toFloat()).coerceIn(0.25f, 4.0f) else 16f / 9f

    val timelineDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(100L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs

    val effectiveAudioActive: Boolean
        get() = mediaType == MediaAssetType.VIDEO && hasAudio && !muted && volume > 0.001f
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
    val reverse: Boolean = false,
    val pan: Float = 0f, // -1.0 (left) .. 1.0 (right)
    val duckingEnabled: Boolean = false,
    val linkGroupId: String? = null,
    val keyframes: List<ClipKeyframe> = emptyList(),
) {
    val safeSpeed: Float get() = speed.coerceIn(0.25f, 4f)

    val sourceSpanMs: Long
        get() = (trimEndMs.coerceAtMost(sourceDurationMs.coerceAtLeast(100L)) - trimStartMs.coerceAtLeast(0L))
            .coerceAtLeast(100L)

    val timelineDurationMs: Long
        get() = (sourceSpanMs / safeSpeed).toLong().coerceAtLeast(100L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs

    val effectiveAudioActive: Boolean
        get() = !muted && volume > 0.001f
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
    val timingSource: SubtitleTimingSource = SubtitleTimingSource.MANUAL,
) {
    val durationMs: Long get() = (timelineEndMs - timelineStartMs).coerceAtLeast(100L)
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
    val schemaVersion: Int = CURRENT_PROJECT_SCHEMA_VERSION,
    val revision: Long = 0L,
    val trackStates: Map<String, TrackState> = emptyMap(),
) {
    fun trackState(track: TrackId): TrackState = trackStates[track.name] ?: TrackState()

    fun isTrackLocked(track: TrackId): Boolean = trackState(track).locked

    fun isTrackHidden(track: TrackId): Boolean = trackState(track).hidden

    fun isTrackAudible(track: TrackId): Boolean {
        val audioTracks = listOf(TrackId.V1, TrackId.V2, TrackId.A1, TrackId.A2)
        val anySolo = audioTracks.any { trackState(it).solo }
        val st = trackState(track)
        if (st.muted) return false
        return !anySolo || st.solo
    }

    /** Single resolved timeline representation consumed identically by UI, Preview, and Compiler. */
    internal fun resolveTimeline(): ResolvedTimeline = MediaRenderPlan.resolve(this)

    /** Computed start/end ranges on the timeline for each main-track video clip, accounting for transition overlap. */
    fun mainTrackSpans(): List<ClipTimelineSpan> = resolveTimeline().spans

    val mainTrackDurationMs: Long
        get() = resolveTimeline().mainTrackEndMs

    val totalDurationMs: Long
        get() = resolveTimeline().totalDurationMs

    fun resolveVideoAt(playheadMs: Long): ActiveClipFrame? {
        val timeline = resolveTimeline()
        val spans = timeline.spans
        if (spans.isEmpty()) return null
        if (playheadMs >= timeline.mainTrackEndMs) return null
        val clamped = playheadMs.coerceIn(0L, (timeline.mainTrackEndMs - 1L).coerceAtLeast(0L))
        // Half-open [startMs, endMs): prefer incoming clip during transition overlap.
        val span = spans.lastOrNull { clamped >= it.startMs && clamped < it.endMs } ?: spans.last()
        return resolveFrameForSpan(span, clamped)
    }

    fun resolveFrameForSpan(span: ClipTimelineSpan, playheadMs: Long): ActiveClipFrame {
        val clip = span.clip
        val offsetTimelineMs = (playheadMs - span.startMs).coerceIn(0L, clip.timelineDurationMs)
        val rawSourceOffset = if (clip.hasSpeedCurve) {
            SpeedCurveMapper.mapTimelineToSourceMs(offsetTimelineMs, clip.sourceSpanMs, clip.effectiveSpeedCurve)
        } else {
            (offsetTimelineMs * clip.safeSpeed).toLong()
        }
        val sourcePosMs = if (clip.reverse) {
            (clip.trimEndMs - rawSourceOffset).coerceIn(clip.trimStartMs, clip.trimEndMs)
        } else {
            (clip.trimStartMs + rawSourceOffset).coerceIn(clip.trimStartMs, clip.trimEndMs)
        }
        return ActiveClipFrame(
            span = span,
            offsetInClipMs = offsetTimelineMs,
            sourcePositionMs = sourcePosMs,
        )
    }

    /** Resolves an active inter-clip transition at [playheadMs] for live dual-stream preview compositing. */
    fun resolveActiveTransitionAt(playheadMs: Long): ActiveTransitionState? {
        val timeline = resolveTimeline()
        for (trans in timeline.transitions) {
            if (trans.overlapMs > 0L && playheadMs >= trans.overlapStartMs && playheadMs < trans.overlapEndMs) {
                val progress = ((playheadMs - trans.overlapStartMs).toFloat() / trans.overlapMs.toFloat())
                    .coerceIn(0f, 1f)
                return ActiveTransitionState(
                    transition = trans.transition,
                    progress = progress,
                    outgoingClip = trans.outgoingSpan.clip,
                    incomingClip = trans.incomingSpan.clip,
                    outgoingSpan = trans.outgoingSpan,
                    incomingSpan = trans.incomingSpan,
                    overlapMs = trans.overlapMs,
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

    /** Content equality ignoring transient metadata timestamps/revision for no-op mutation detection. */
    fun contentEquals(other: MediaProject): Boolean =
        id == other.id &&
            name == other.name &&
            canvasAspect == other.canvasAspect &&
            canvasBackgroundColor == other.canvasBackgroundColor &&
            canvasBlurBackground == other.canvasBlurBackground &&
            fps == other.fps &&
            resolution == other.resolution &&
            videoClips == other.videoClips &&
            overlayClips == other.overlayClips &&
            audioClips == other.audioClips &&
            textOverlays == other.textOverlays &&
            markers == other.markers &&
            trackStates == other.trackStates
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
    val outgoingSpan: ClipTimelineSpan? = null,
    val incomingSpan: ClipTimelineSpan? = null,
    val overlapMs: Long = 0L,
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
    val revision: Long = 0L,
    val missingAssetCount: Int = 0,
)

data class CorruptedProjectInfo(
    val id: String,
    val fileName: String,
    val filePath: String,
    val reason: String,
    val hasBackup: Boolean,
)

enum class SaveStatus {
    SAVED,
    DIRTY,
    SAVING,
    FAILED,
}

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
    val multiClipIds: Set<String> = emptySet(),
)

enum class ExportPhase {
    IDLE,
    PREPARING,
    RENDERING,
    CANCELLING,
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
    val jobId: String? = null,
    val projectId: String? = null,
    val projectRevision: Long = 0L,
    val probeSummary: String? = null,
) {
    val active: Boolean
        get() = phase == ExportPhase.PREPARING ||
            phase == ExportPhase.RENDERING ||
            phase == ExportPhase.CANCELLING ||
            phase == ExportPhase.FINALIZING
}

data class SmartTaskState(
    val busy: Boolean = false,
    val cancelling: Boolean = false,
    val jobId: String? = null,
    val label: String = "",
    val progress: Float? = null,
    val lastMessage: String? = null,
    val error: String? = null,
)

data class MediaStudioState(
    val projects: List<ProjectSummary> = emptyList(),
    val corruptedProjects: List<CorruptedProjectInfo> = emptyList(),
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
    val saveStatus: SaveStatus = SaveStatus.SAVED,
    val lastSaveError: String? = null,
    val exportSettings: ExportSettings = ExportSettings(),
    val exportState: ExportProgressState = ExportProgressState(),
    val smartTask: SmartTaskState = SmartTaskState(),
    val collabEvents: List<AiCollabEvent> = emptyList(),
    val importingMedia: Boolean = false,
    val importProgressText: String? = null,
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
    val safeFps = fps.coerceIn(15, 60)
    val totalFrames = StudioTimebase.frameIndexFromMs(ms, safeFps)
    val frame = totalFrames % safeFps
    val totalSeconds = totalFrames / safeFps
    val seconds = totalSeconds % 60L
    val minutes = totalSeconds / 60L
    return String.format(Locale.ROOT, "%02d:%02d:%02d", minutes, seconds, frame)
}

internal fun parseTimecodeToMs(raw: String, fps: Int = 30): Long? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    // Pure numeric seconds (e.g. "12.5" or "5")
    clean.toDoubleOrNull()?.let { sec ->
        if (sec.isFinite() && sec >= 0.0) return (sec * 1000.0).toLong()
    }
    val parts = clean.split(':')
    return when (parts.size) {
        2 -> {
            val min = parts[0].toLongOrNull() ?: return null
            val secDouble = parts[1].toDoubleOrNull() ?: return null
            if (min < 0L || !secDouble.isFinite() || secDouble < 0.0) return null
            ((min * 60.0 + secDouble) * 1000.0).toLong()
        }
        3 -> {
            val a = parts[0].toLongOrNull() ?: return null
            val b = parts[1].toLongOrNull() ?: return null
            val c = parts[2].toLongOrNull() ?: return null
            if (a < 0L || b < 0L || c < 0L) return null
            // MM:SS:FF
            val totalFrames = (a * 60L + b) * fps.coerceIn(15, 60) + c.coerceAtMost((fps.coerceIn(15, 60) - 1).toLong())
            StudioTimebase.msFromFrameIndex(totalFrames, fps)
        }
        else -> null
    }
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
            timingSource = SubtitleTimingSource.SRT_IMPORT,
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

internal fun volumeToDb(volume: Float): String {
    if (volume <= 0.001f) return "-∞ dB"
    val db = 20.0 * kotlin.math.log10(volume.toDouble())
    return String.format(Locale.ROOT, "%+.1f dB", db)
}
