package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Unified, deterministic render & timeline resolution layer ("interpret a project exactly once").
 * Consumed identically by Timeline UI, Preview Stage, Overlay Renderer, Smart Analyzer, and FFmpeg Compiler.
 */
internal data class ResolvedTransition(
    val fromIndex: Int,
    val toIndex: Int,
    val outgoingSpan: ClipTimelineSpan,
    val incomingSpan: ClipTimelineSpan,
    val transition: ClipTransition,
    val overlapMs: Long,
    val overlapStartMs: Long,
    val overlapEndMs: Long,
)

internal data class ResolvedTimeline(
    val spans: List<ClipTimelineSpan>,
    val transitions: List<ResolvedTransition>,
    val mainTrackEndMs: Long,
    val totalDurationMs: Long,
    val tailExtensionMs: Long,
    val visibleOverlays: List<OverlayClip>,
    val visibleTexts: List<TextOverlayItem>,
    val activeAudioClips: List<AudioClip>,
    val activeOverlayAudioClips: List<OverlayClip>,
)

internal data class EffectiveExportSpec(
    val format: ExportFormat,
    val outputWidth: Int,
    val outputHeight: Int,
    val fps: Int,
    val expectedDurationMs: Long,
    val videoBitrateMbps: Int,
    val audioBitrateKbps: Int,
    val estimatedSizeMb: Double,
    val videoCodecLabel: String,
    val audioCodecLabel: String,
    val summaryLine: String,
)

/**
 * Unified color parameters computed ONCE from [ColorGrade], [FilterPreset], and [intensity].
 * Guarantees preset RGB channel mixing AND user temperature ALWAYS combine identically in Preview & Export.
 */
internal data class ResolvedColorParameters(
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val vignette: Float,
    val sharpen: Float,
    val blur: Float,
    // 3x3 RGB channel mixing matrix (preset mixer * temperature diagonal)
    val rr: Float,
    val rg: Float,
    val rb: Float,
    val gr: Float,
    val gg: Float,
    val gb: Float,
    val br: Float,
    val bg: Float,
    val bb: Float,
) {
    val isIdentityMatrix: Boolean
        get() = abs(rr - 1f) < 0.002f && abs(rg) < 0.002f && abs(rb) < 0.002f &&
            abs(gr) < 0.002f && abs(gg - 1f) < 0.002f && abs(gb) < 0.002f &&
            abs(br) < 0.002f && abs(bg) < 0.002f && abs(bb - 1f) < 0.002f
}

/**
 * Shared text layout and animation contract used by both [MediaOverlayRenderer] and [StudioPreviewStage].
 * Canvas-relative sizing (shortSide / 720f) ensures output never shifts with device UI font scaling.
 */
internal data class TextAnimationSample(
    val alpha: Float,
    val scale: Float,
    val offsetYPx: Float,
)

internal object StudioTextLayoutContract {
    const val REFERENCE_SHORT_SIDE = 720f
    const val MAX_WIDTH_FRACTION = 0.86f
    const val FADE_DURATION_MS = 260L
    const val POP_DURATION_MS = 220L
    const val SLIDE_UP_DURATION_MS = 280L
    const val SLIDE_UP_BASE_OFFSET_PX = 28f

    fun scaleFactor(canvasWidth: Float, canvasHeight: Float): Float =
        (minOf(canvasWidth, canvasHeight) / REFERENCE_SHORT_SIDE).coerceIn(0.25f, 4.0f)

    fun fontSizePx(item: TextOverlayItem, canvasWidth: Float, canvasHeight: Float): Float {
        val sf = scaleFactor(canvasWidth, canvasHeight)
        return (item.fontSizeSp * sf * item.scale.coerceIn(0.4f, 3.0f)).coerceIn(8f, 260f)
    }

    fun horizontalPaddingPx(hasBackground: Boolean, scaleFactor: Float): Float =
        (if (hasBackground) 22f else 14f) * scaleFactor

    fun verticalPaddingPx(hasBackground: Boolean, scaleFactor: Float): Float =
        (if (hasBackground) 12f else 10f) * scaleFactor

    fun cornerRadiusPx(scaleFactor: Float): Float = 14f * scaleFactor

    fun strokeWidthPx(item: TextOverlayItem, scaleFactor: Float): Float =
        item.strokeWidthPx * scaleFactor

    fun evaluateAnimation(
        animation: TextAnimation,
        elapsedMs: Long,
        durationMs: Long,
        scaleFactor: Float,
    ): TextAnimationSample {
        val safeDur = durationMs.coerceAtLeast(100L)
        val clampedElapsed = elapsedMs.coerceIn(0L, safeDur)
        val remaining = (safeDur - clampedElapsed).coerceAtLeast(0L)
        return when (animation) {
            TextAnimation.NONE -> TextAnimationSample(alpha = 1f, scale = 1f, offsetYPx = 0f)
            TextAnimation.FADE -> {
                val fadeWindow = minOf(FADE_DURATION_MS.toFloat(), safeDur * 0.45f).coerceAtLeast(1f)
                val fadeIn = (clampedElapsed / fadeWindow).coerceIn(0f, 1f)
                val fadeOut = (remaining / fadeWindow).coerceIn(0f, 1f)
                TextAnimationSample(alpha = minOf(fadeIn, fadeOut), scale = 1f, offsetYPx = 0f)
            }
            TextAnimation.POP -> {
                val popWindow = minOf(POP_DURATION_MS.toFloat(), safeDur * 0.5f).coerceAtLeast(1f)
                val t = (clampedElapsed / popWindow).coerceIn(0f, 1f)
                val eased = 1f - (1f - t).pow(3)
                TextAnimationSample(
                    alpha = (t * 1.4f).coerceIn(0f, 1f),
                    scale = 0.72f + 0.28f * eased,
                    offsetYPx = 0f,
                )
            }
            TextAnimation.SLIDE_UP -> {
                val slideWindow = minOf(SLIDE_UP_DURATION_MS.toFloat(), safeDur * 0.5f).coerceAtLeast(1f)
                val t = (clampedElapsed / slideWindow).coerceIn(0f, 1f)
                val eased = 1f - (1f - t).pow(2)
                TextAnimationSample(
                    alpha = t,
                    scale = 1f,
                    offsetYPx = (1f - eased) * SLIDE_UP_BASE_OFFSET_PX * scaleFactor,
                )
            }
        }
    }
}

/**
 * Exact piecewise-linear speed curve integrator so source time <-> timeline time mapping
 * is mathematically reversible and synchronized between video, audio, preview, and export.
 */
internal object SpeedCurveMapper {
    data class CurveSegment(
        val sourceStartMs: Long,
        val sourceEndMs: Long,
        val timelineStartMs: Long,
        val timelineEndMs: Long,
        val averageSpeed: Float,
    )

    fun normalizedPoints(raw: List<SpeedCurvePoint>): List<SpeedCurvePoint> {
        if (raw.size < 2) return emptyList()
        val sorted = raw
            .map { SpeedCurvePoint(it.sourceFraction.coerceIn(0f, 1f), it.speed.coerceIn(0.25f, 4f)) }
            .sortedBy { it.sourceFraction }
            .toMutableList()
        if (sorted.first().sourceFraction > 0.001f) {
            sorted.add(0, SpeedCurvePoint(0f, sorted.first().speed))
        } else {
            sorted[0] = sorted[0].copy(sourceFraction = 0f)
        }
        if (sorted.last().sourceFraction < 0.999f) {
            sorted.add(SpeedCurvePoint(1f, sorted.last().speed))
        } else {
            sorted[sorted.lastIndex] = sorted.last().copy(sourceFraction = 1f)
        }
        return sorted
    }

    /** Integral of dt_timeline = ds / v(s) for linear v(s) from v0 to v1 over ds. */
    private fun integrateSegmentDurationMs(sourceDeltaMs: Double, v0: Double, v1: Double): Double {
        if (sourceDeltaMs <= 0.0) return 0.0
        return if (abs(v1 - v0) < 1e-4) {
            sourceDeltaMs / v0
        } else {
            sourceDeltaMs * ln(v1 / v0) / (v1 - v0)
        }
    }

    fun computeTimelineDurationMs(sourceSpanMs: Long, points: List<SpeedCurvePoint>): Long {
        val norm = normalizedPoints(points)
        if (norm.size < 2) return sourceSpanMs.coerceAtLeast(40L)
        var total = 0.0
        for (i in 0 until norm.lastIndex) {
            val ds = (norm[i + 1].sourceFraction - norm[i].sourceFraction) * sourceSpanMs.toDouble()
            total += integrateSegmentDurationMs(ds, norm[i].speed.toDouble(), norm[i + 1].speed.toDouble())
        }
        return total.roundToInt().toLong().coerceAtLeast(40L)
    }

    fun mapTimelineToSourceMs(
        timelineOffsetMs: Long,
        sourceSpanMs: Long,
        points: List<SpeedCurvePoint>,
    ): Long {
        val norm = normalizedPoints(points)
        if (norm.size < 2 || sourceSpanMs <= 0L) return timelineOffsetMs.coerceIn(0L, sourceSpanMs)
        var remainingTl = timelineOffsetMs.coerceAtLeast(0L).toDouble()
        for (i in 0 until norm.lastIndex) {
            val f0 = norm[i].sourceFraction.toDouble()
            val f1 = norm[i + 1].sourceFraction.toDouble()
            val ds = (f1 - f0) * sourceSpanMs.toDouble()
            if (ds <= 0.0) continue
            val v0 = norm[i].speed.toDouble()
            val v1 = norm[i + 1].speed.toDouble()
            val segTl = integrateSegmentDurationMs(ds, v0, v1)
            if (remainingTl <= segTl || i == norm.lastIndex - 1) {
                val fracInSeg = if (segTl <= 1e-6) {
                    1.0
                } else if (abs(v1 - v0) < 1e-4) {
                    (remainingTl / segTl).coerceIn(0.0, 1.0)
                } else {
                    // Invert: t = ds/(v1-v0) * ln(1 + u*(v1-v0)/v0)
                    val k = (v1 - v0) / ds
                    val u = ((kotlin.math.exp(k * remainingTl) - 1.0) * v0 / (v1 - v0)).coerceIn(0.0, 1.0)
                    u
                }
                return ((f0 + (f1 - f0) * fracInSeg) * sourceSpanMs.toDouble()).roundToInt().toLong()
                    .coerceIn(0L, sourceSpanMs)
            }
            remainingTl -= segTl
        }
        return sourceSpanMs
    }

    fun speedAtTimelineOffset(
        timelineOffsetMs: Long,
        sourceSpanMs: Long,
        points: List<SpeedCurvePoint>,
    ): Float {
        val norm = normalizedPoints(points)
        if (norm.size < 2 || sourceSpanMs <= 0L) return 1f
        val srcMs = mapTimelineToSourceMs(timelineOffsetMs, sourceSpanMs, norm)
        val frac = (srcMs.toFloat() / sourceSpanMs.toFloat()).coerceIn(0f, 1f)
        for (i in 0 until norm.lastIndex) {
            if (frac <= norm[i + 1].sourceFraction || i == norm.lastIndex - 1) {
                val span = (norm[i + 1].sourceFraction - norm[i].sourceFraction).coerceAtLeast(1e-4f)
                val t = ((frac - norm[i].sourceFraction) / span).coerceIn(0f, 1f)
                return (norm[i].speed + (norm[i + 1].speed - norm[i].speed) * t).coerceIn(0.25f, 4f)
            }
        }
        return 1f
    }

    /** Discretizes a speed curve into uniform piecewise-constant FFmpeg segments that preserve exact A/V sync. */
    fun discretizeSegments(
        trimStartMs: Long,
        sourceSpanMs: Long,
        points: List<SpeedCurvePoint>,
        segmentCount: Int = 6,
    ): List<CurveSegment> {
        val norm = normalizedPoints(points)
        if (norm.size < 2 || sourceSpanMs < 240L) {
            return listOf(
                CurveSegment(
                    sourceStartMs = trimStartMs,
                    sourceEndMs = trimStartMs + sourceSpanMs,
                    timelineStartMs = 0L,
                    timelineEndMs = sourceSpanMs,
                    averageSpeed = 1f,
                ),
            )
        }
        val count = segmentCount.coerceIn(2, 10)
        val segments = mutableListOf<CurveSegment>()
        var tlCursor = 0L
        for (i in 0 until count) {
            val f0 = i.toDouble() / count
            val f1 = (i + 1).toDouble() / count
            val s0 = trimStartMs + (f0 * sourceSpanMs).roundToInt().toLong()
            val s1 = if (i == count - 1) trimStartMs + sourceSpanMs else trimStartMs + (f1 * sourceSpanMs).roundToInt().toLong()
            val segSrc = (s1 - s0).coerceAtLeast(40L)
            val vMid = speedAtSourceFraction(((f0 + f1) * 0.5).toFloat(), norm)
            val segTl = (segSrc / vMid).toLong().coerceAtLeast(40L)
            segments += CurveSegment(
                sourceStartMs = s0,
                sourceEndMs = s1,
                timelineStartMs = tlCursor,
                timelineEndMs = tlCursor + segTl,
                averageSpeed = vMid,
            )
            tlCursor += segTl
        }
        return segments
    }

    private fun speedAtSourceFraction(frac: Float, norm: List<SpeedCurvePoint>): Float {
        val clamped = frac.coerceIn(0f, 1f)
        for (i in 0 until norm.lastIndex) {
            if (clamped <= norm[i + 1].sourceFraction || i == norm.lastIndex - 1) {
                val span = (norm[i + 1].sourceFraction - norm[i].sourceFraction).coerceAtLeast(1e-4f)
                val t = ((clamped - norm[i].sourceFraction) / span).coerceIn(0f, 1f)
                return (norm[i].speed + (norm[i + 1].speed - norm[i].speed) * t).coerceIn(0.25f, 4f)
            }
        }
        return 1f
    }
}

/**
 * Shared keyframe evaluator used identically in Preview and FFmpeg expression compilation.
 */
internal object KeyframeEvaluator {
    fun evaluate(
        keyframes: List<ClipKeyframe>,
        property: KeyframeProperty,
        timeOffsetMs: Long,
        defaultValue: Float,
    ): Float {
        val list = keyframes
            .filter { it.property == property }
            .sortedBy { it.timeOffsetMs }
        if (list.isEmpty()) return defaultValue
        if (timeOffsetMs <= list.first().timeOffsetMs) return list.first().value
        if (timeOffsetMs >= list.last().timeOffsetMs) return list.last().value
        for (i in 0 until list.lastIndex) {
            val a = list[i]
            val b = list[i + 1]
            if (timeOffsetMs in a.timeOffsetMs..b.timeOffsetMs) {
                val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
                val rawT = ((timeOffsetMs - a.timeOffsetMs) / span).coerceIn(0f, 1f)
                val eased = applyEasing(rawT, a.easing)
                return a.value + (b.value - a.value) * eased
            }
        }
        return list.last().value
    }

    fun applyEasing(t: Float, easing: KeyframeEasing): Float = when (easing) {
        KeyframeEasing.LINEAR -> t
        KeyframeEasing.HOLD -> if (t >= 1f) 1f else 0f
        KeyframeEasing.EASE_IN -> t * t
        KeyframeEasing.EASE_OUT -> 1f - (1f - t) * (1f - t)
        KeyframeEasing.EASE_IN_OUT -> if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f).pow(2) / 2f
    }

    /** Builds a deterministic FFmpeg `t`-based expression for keyframed scalar properties. */
    fun buildFfmpegExpression(
        keyframes: List<ClipKeyframe>,
        property: KeyframeProperty,
        defaultValue: Float,
        timelineStartSec: Double = 0.0,
    ): String {
        val list = keyframes
            .filter { it.property == property }
            .sortedBy { it.timeOffsetMs }
        if (list.isEmpty()) return fmtExprFloat(defaultValue)
        if (list.size == 1) return fmtExprFloat(list.first().value)
        // Build nested if(lt(t,t1), expr0, if(lt(t,t2), expr1, ... last))
        val firstT = timelineStartSec + list.first().timeOffsetMs / 1000.0
        var expr = fmtExprFloat(list.last().value)
        for (i in list.lastIndex - 1 downTo 0) {
            val a = list[i]
            val b = list[i + 1]
            val t0 = timelineStartSec + a.timeOffsetMs / 1000.0
            val t1 = timelineStartSec + b.timeOffsetMs / 1000.0
            val dt = (t1 - t0).coerceAtLeast(0.001)
            val segExpr = if (a.easing == KeyframeEasing.HOLD) {
                fmtExprFloat(a.value)
            } else {
                val frac = "clip((t-${fmtExprDouble(t0)})/${fmtExprDouble(dt)}\\,0\\,1)"
                val eased = when (a.easing) {
                    KeyframeEasing.EASE_IN -> "($frac*$frac)"
                    KeyframeEasing.EASE_OUT -> "(1-(1-$frac)*(1-$frac))"
                    KeyframeEasing.EASE_IN_OUT -> "($frac*$frac*(3-2*$frac))"
                    else -> frac
                }
                "(${fmtExprFloat(a.value)}+${fmtExprFloat(b.value - a.value)}*$eased)"
            }
            expr = "if(lt(t\\,${fmtExprDouble(t1)})\\,$segExpr\\,$expr)"
        }
        return "if(lt(t\\,${fmtExprDouble(firstT)})\\,${fmtExprFloat(list.first().value)}\\,$expr)"
    }

    private fun fmtExprFloat(v: Float): String = String.format(java.util.Locale.ROOT, "%.4f", v)
    private fun fmtExprDouble(v: Double): String = String.format(java.util.Locale.ROOT, "%.4f", v)
}

internal object MediaRenderPlan {

    private const val MIN_TRANSITION_OVERLAP_MS = 100L

    fun resolve(project: MediaProject): ResolvedTimeline {
        val clips = project.videoClips
        val spans = ArrayList<ClipTimelineSpan>(clips.size)
        val transitions = ArrayList<ResolvedTransition>()

        if (clips.isNotEmpty()) {
            // Pre-compute resolved overlaps using adjacent clips ONLY, preventing double-overlap beyond clip duration.
            val rawOverlaps = LongArray(maxOf(0, clips.size - 1))
            for (i in 0 until clips.lastIndex) {
                val cur = clips[i]
                val next = clips[i + 1]
                if (cur.transitionOut == ClipTransition.NONE) {
                    rawOverlaps[i] = 0L
                } else {
                    val maxAllowed = (minOf(cur.timelineDurationMs, next.timelineDurationMs) * 0.45).toLong()
                    rawOverlaps[i] = if (maxAllowed >= MIN_TRANSITION_OVERLAP_MS) {
                        cur.transitionDurationMs.coerceIn(MIN_TRANSITION_OVERLAP_MS, maxAllowed)
                    } else {
                        0L
                    }
                }
            }
            // Guard consecutive transitions so overlapPrev + overlapNext never exceeds clip duration - 1 frame.
            val minRemaining = StudioTimebase.minClipDurationMs(project.fps)
            for (i in 1 until clips.lastIndex) {
                val budget = (clips[i].timelineDurationMs - minRemaining).coerceAtLeast(0L)
                val sum = rawOverlaps[i - 1] + rawOverlaps[i]
                if (sum > budget) {
                    val allowedNext = (budget - rawOverlaps[i - 1]).coerceAtLeast(0L)
                    rawOverlaps[i] = if (allowedNext >= MIN_TRANSITION_OVERLAP_MS) allowedNext else 0L
                }
            }

            var cursor = 0L
            clips.forEachIndexed { index, clip ->
                val dur = clip.timelineDurationMs
                val start = cursor
                val end = start + dur
                spans += ClipTimelineSpan(index = index, clip = clip, startMs = start, endMs = end)
                if (index < clips.lastIndex) {
                    val overlap = rawOverlaps[index]
                    cursor = (end - overlap).coerceAtLeast(start + minRemaining)
                }
            }

            for (i in 0 until spans.lastIndex) {
                val outSpan = spans[i]
                val inSpan = spans[i + 1]
                val actualOverlap = (outSpan.endMs - inSpan.startMs).coerceAtLeast(0L)
                if (outSpan.clip.transitionOut != ClipTransition.NONE && actualOverlap >= MIN_TRANSITION_OVERLAP_MS) {
                    transitions += ResolvedTransition(
                        fromIndex = i,
                        toIndex = i + 1,
                        outgoingSpan = outSpan,
                        incomingSpan = inSpan,
                        transition = outSpan.clip.transitionOut,
                        overlapMs = actualOverlap,
                        overlapStartMs = inSpan.startMs,
                        overlapEndMs = outSpan.endMs,
                    )
                }
            }
        }

        val v2Visible = !project.isTrackHidden(TrackId.V2)
        val t1Visible = !project.isTrackHidden(TrackId.T1)
        val visibleOverlays = if (v2Visible) project.overlayClips else emptyList()
        val visibleTexts = if (t1Visible) project.textOverlays else emptyList()

        val activeAudioClips = project.audioClips.filter { clip ->
            val track = if (clip.trackIndex == 0) TrackId.A1 else TrackId.A2
            clip.effectiveAudioActive && project.isTrackAudible(track)
        }
        val activeOverlayAudioClips = if (project.isTrackAudible(TrackId.V2)) {
            visibleOverlays.filter { it.effectiveAudioActive }
        } else {
            emptyList()
        }

        val mainEnd = spans.lastOrNull()?.endMs ?: 0L
        val audioEnd = project.audioClips.maxOfOrNull { it.timelineEndMs } ?: 0L
        val textEnd = project.textOverlays.maxOfOrNull { it.timelineEndMs } ?: 0L
        val pipEnd = project.overlayClips.maxOfOrNull { it.timelineEndMs } ?: 0L
        val totalEnd = maxOf(mainEnd, audioEnd, textEnd, pipEnd)
        val tailExtension = (totalEnd - mainEnd).coerceAtLeast(0L)

        return ResolvedTimeline(
            spans = spans,
            transitions = transitions,
            mainTrackEndMs = mainEnd,
            totalDurationMs = totalEnd,
            tailExtensionMs = tailExtension,
            visibleOverlays = visibleOverlays,
            visibleTexts = visibleTexts,
            activeAudioClips = activeAudioClips,
            activeOverlayAudioClips = activeOverlayAudioClips,
        )
    }

    fun resolveColor(
        grade: ColorGrade,
        preset: FilterPreset,
        intensity: Float,
    ): ResolvedColorParameters {
        val clamped = grade.clamped()
        val t = intensity.coerceIn(0f, 1f)
        var brightness = clamped.brightness + clamped.exposure * 0.6f
        var contrast = clamped.contrast
        var saturation = clamped.saturation
        var temp = clamped.temperature
        var vignette = clamped.vignette

        var rr = 1f
        var rg = 0f
        var rb = 0f
        var gr = 0f
        var gg = 1f
        var gb = 0f
        var br = 0f
        var bg = 0f
        var bb = 1f

        fun blendMatrix(
            trr: Float, trg: Float, trb: Float,
            tgr: Float, tgg: Float, tgb: Float,
            tbr: Float, tbg: Float, tbb: Float,
        ) {
            rr = 1f + (trr - 1f) * t
            rg = trg * t
            rb = trb * t
            gr = tgr * t
            gg = 1f + (tgg - 1f) * t
            gb = tgb * t
            br = tbr * t
            bg = tbg * t
            bb = 1f + (tbb - 1f) * t
        }

        when (preset) {
            FilterPreset.NONE -> Unit
            FilterPreset.CINEMATIC -> {
                contrast += 0.14f * t
                saturation -= 0.12f * t
                vignette = maxOf(vignette, 0.35f * t)
                blendMatrix(1.06f, 0.02f, 0f, 0f, 1.0f, 0.02f, 0f, 0.04f, 0.96f)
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
                blendMatrix(0.95f, 0.12f, 0.05f, 0.05f, 0.92f, 0.06f, 0.02f, 0.08f, 0.80f)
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
                blendMatrix(1.14f, 0.04f, 0f, 0.03f, 1.04f, 0f, 0f, 0.02f, 0.82f)
            }
            FilterPreset.TEAL_FILM -> {
                contrast += 0.12f * t
                saturation += 0.08f * t
                vignette = maxOf(vignette, 0.22f * t)
                blendMatrix(0.95f, 0.02f, 0f, 0f, 1.07f, 0.03f, 0f, 0.05f, 1.10f)
            }
        }

        // Always combine user/preset temperature multiplicatively with the preset RGB mixer
        val clampedTemp = temp.coerceIn(-1f, 1f)
        if (abs(clampedTemp) > 0.005f) {
            val tempR = (1f + clampedTemp * 0.14f).coerceIn(0.75f, 1.25f)
            val tempB = (1f - clampedTemp * 0.14f).coerceIn(0.75f, 1.25f)
            rr *= tempR
            rg *= tempR
            rb *= tempR
            br *= tempB
            bg *= tempB
            bb *= tempB
        }

        return ResolvedColorParameters(
            brightness = brightness.coerceIn(-0.6f, 0.6f),
            contrast = contrast.coerceIn(0.2f, 2.5f),
            saturation = saturation.coerceIn(0f, 3f),
            vignette = vignette.coerceIn(0f, 1f),
            sharpen = clamped.sharpen.coerceIn(0f, 1f),
            blur = clamped.blur.coerceIn(0f, 1f),
            rr = rr.coerceIn(0f, 2f),
            rg = rg.coerceIn(-1f, 1f),
            rb = rb.coerceIn(-1f, 1f),
            gr = gr.coerceIn(-1f, 1f),
            gg = gg.coerceIn(0f, 2f),
            gb = gb.coerceIn(-1f, 1f),
            br = br.coerceIn(-1f, 1f),
            bg = bg.coerceIn(-1f, 1f),
            bb = bb.coerceIn(0f, 2f),
        )
    }

    fun resolveEffectiveExportSpec(project: MediaProject, settings: ExportSettings): EffectiveExportSpec {
        val timeline = resolve(project)
        val durationMs = timeline.totalDurationMs
        val durationSec = (durationMs / 1000.0).coerceAtLeast(0.1)
        val requestedFps = settings.fps.coerceIn(15, 60)
        val (baseW, baseH) = project.resolveCanvasDimensions(settings.resolution)

        return when (settings.format) {
            ExportFormat.SRT -> EffectiveExportSpec(
                format = ExportFormat.SRT,
                outputWidth = 0,
                outputHeight = 0,
                fps = 0,
                expectedDurationMs = durationMs,
                videoBitrateMbps = 0,
                audioBitrateKbps = 0,
                estimatedSizeMb = maxOf(0.01, project.textOverlays.sumOf { it.text.length + 40 } / (1024.0 * 1024.0)),
                videoCodecLabel = "无",
                audioCodecLabel = "UTF-8 文本",
                summaryLine = "SRT 字幕 · ${project.textOverlays.size} 条 · 时长 ${formatTimecodeMs(durationMs)}",
            )
            ExportFormat.WAV -> {
                // 48kHz * 16-bit (2 bytes) * 2 channels = 192,000 bytes/sec
                val estMb = (durationSec * 192_000.0) / (1024.0 * 1024.0)
                EffectiveExportSpec(
                    format = ExportFormat.WAV,
                    outputWidth = 0,
                    outputHeight = 0,
                    fps = 0,
                    expectedDurationMs = durationMs,
                    videoBitrateMbps = 0,
                    audioBitrateKbps = 1536,
                    estimatedSizeMb = estMb,
                    videoCodecLabel = "仅音频",
                    audioCodecLabel = "PCM 16-bit 48kHz 立体声",
                    summaryLine = "WAV 无损 · 48kHz PCM · ${formatTimecodeMs(durationMs)}",
                )
            }
            ExportFormat.MP3, ExportFormat.M4A -> {
                val safeKbps = if (settings.format == ExportFormat.MP3) {
                    settings.audioBitrateKbps.coerceIn(96, 320)
                } else {
                    settings.audioBitrateKbps.coerceIn(64, 320)
                }
                val estMb = (durationSec * safeKbps / 8.0) / 1024.0
                EffectiveExportSpec(
                    format = settings.format,
                    outputWidth = 0,
                    outputHeight = 0,
                    fps = 0,
                    expectedDurationMs = durationMs,
                    videoBitrateMbps = 0,
                    audioBitrateKbps = safeKbps,
                    estimatedSizeMb = estMb,
                    videoCodecLabel = "仅音频",
                    audioCodecLabel = if (settings.format == ExportFormat.MP3) "MP3 ${safeKbps}k" else "AAC ${safeKbps}k",
                    summaryLine = "${settings.format.label} · ${safeKbps}kbps · ${formatTimecodeMs(durationMs)}",
                )
            }
            ExportFormat.GIF -> {
                val gifFps = minOf(15, requestedFps)
                val gifW = CanvasAspectRatio.evenDim(minOf(480, baseW))
                val gifH = CanvasAspectRatio.evenDim((gifW.toDouble() * baseH / baseW).roundToInt())
                val estMb = durationSec * (gifW * gifH / (480.0 * 270.0)) * (gifFps / 15.0) * 0.42
                EffectiveExportSpec(
                    format = ExportFormat.GIF,
                    outputWidth = gifW,
                    outputHeight = gifH,
                    fps = gifFps,
                    expectedDurationMs = durationMs,
                    videoBitrateMbps = 0,
                    audioBitrateKbps = 0,
                    estimatedSizeMb = estMb.coerceAtLeast(0.05),
                    videoCodecLabel = "GIF 调色板 (无声)",
                    audioCodecLabel = "无音频",
                    summaryLine = "GIF ${gifW}×${gifH} @ ${gifFps}fps · ${formatTimecodeMs(durationMs)}",
                )
            }
            ExportFormat.MP4, ExportFormat.MOV -> {
                val safeVBitrate = settings.videoBitrateMbps.coerceIn(1, 40)
                val safeABitrate = settings.audioBitrateKbps.coerceIn(64, 320)
                val estMb = (durationSec * (safeVBitrate * 1000.0 + safeABitrate) / 8.0) / 1024.0
                EffectiveExportSpec(
                    format = settings.format,
                    outputWidth = baseW,
                    outputHeight = baseH,
                    fps = requestedFps,
                    expectedDurationMs = durationMs,
                    videoBitrateMbps = safeVBitrate,
                    audioBitrateKbps = safeABitrate,
                    estimatedSizeMb = estMb.coerceAtLeast(0.05),
                    videoCodecLabel = "H.264 (libopenh264, SDR yuv420p)",
                    audioCodecLabel = "AAC ${safeABitrate}k 48kHz",
                    summaryLine = "${settings.format.label} ${baseW}×${baseH} @ ${requestedFps}fps · ${safeVBitrate}Mbps",
                )
            }
        }
    }
}
