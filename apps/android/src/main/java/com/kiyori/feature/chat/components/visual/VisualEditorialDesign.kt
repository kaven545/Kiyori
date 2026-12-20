package com.kiyori.feature.chat.components.visual

import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner

/**
 * OpenAI ChatGPT / Codex `visualize.css` editorial visual token system adapted cleanly
 * to Kiyori's light and dark themes.
 *
 * Design principles:
 * - Airy, low-chrome editorial surfaces (`surface` = pure crisp canvas, `card` = 5% tinted surface,
 *   `hairlineBorder` = 8% neutral hairline).
 * - Signature Cobalt / Sky Blue (`#2563EB` / `#339CFF` light, `#83C3FF` dark) + Warm Tangerine
 *   (`#F3883B` / `#F59A56`) + Charcoal Ink (`#1A1C1F` / `#FFFFFF`) controls.
 * - Zero heavy box-in-box nesting; tabular numerals; generous touch targets (`>= 44.dp`).
 */
@Immutable
internal data class VisualEditorialPalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val softTile: Color,
    val foreground: Color,
    val mutedForeground: Color,
    val hairlineBorder: Color,
    val strongBorder: Color,
    val primaryBlue: Color,
    val primaryBlueSoft: Color,
    val onPrimaryBlue: Color,
    val orange: Color,
    val orangeSoft: Color,
    val green: Color,
    val greenSoft: Color,
    val red: Color,
    val redSoft: Color,
    val purple: Color,
    val teal: Color,
    val rose: Color,
    val inkButtonBg: Color,
    val inkButtonFg: Color,
    val sliderTrack: Color,
    val sliderThumb: Color,
    val series: List<Color>,
)

@Composable
internal fun rememberVisualEditorialPalette(): VisualEditorialPalette {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        val dark = scheme.surface.luminance() < .5f
        val canvas = if (dark) Color(0xFF181818) else Color.White
        val ink = if (dark) Color.White else Color(0xFF1A1C1F)
        fun tint(color: Color, amount: Float) = lerp(canvas, color, amount)
        // Codex visualize.css defaults. Give small labels stronger contrast on handheld screens.
        val series = if (dark) listOf(0xFF83C3FF, 0xFFF59A56, 0xFF74D58B, 0xFFF08FC0, 0xFFAA91EF, 0xFF5ACBC2)
            else listOf(0xFF339CFF, 0xFFF3883B, 0xFF5DC977, 0xFFEB77B1, 0xFF9B79EC, 0xFF3AB9B1)
        val colors = series.map { Color(it) }
        val (blue, orange, green, rose, purple) = colors
        VisualEditorialPalette(
            isDark = dark, canvas = canvas, card = tint(ink, .05f), softTile = tint(ink, .085f),
            foreground = ink, mutedForeground = tint(ink, .66f), hairlineBorder = tint(ink, .082f),
            strongBorder = tint(ink, .26f), primaryBlue = blue, primaryBlueSoft = tint(blue, .10f),
            onPrimaryBlue = Color(0xFF0D0D0D),
            orange = orange, orangeSoft = tint(orange, .1f), green = green, greenSoft = tint(green, .1f),
            red = scheme.error, redSoft = scheme.errorContainer, purple = purple, teal = colors.last(),
            rose = rose, inkButtonBg = ink, inkButtonFg = canvas, sliderTrack = tint(ink, .18f),
            sliderThumb = ink, series = colors,
        )
    }
}

/**
 * ChatGPT / Codex style segmented pill bar (e.g., `平行于面 | 沿面对角线 | 垂直体对角线`).
 * Selected pill uses crisp cobalt blue fill; unselected uses airy neutral pill with subtle hairline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorialSegmentedPills(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    useSoftHighlight: Boolean = false,
) {
    val palette = rememberVisualEditorialPalette()
    val reducedMotion = rememberKiyoriReducedMotion()
    val haptic = LocalHapticFeedback.current

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            val bgColor by animateColorAsState(
                targetValue =
                    when {
                        selected && useSoftHighlight -> palette.primaryBlueSoft
                        selected -> palette.primaryBlue
                        else -> palette.canvas
                    },
                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                label = "editorialPillBg",
            )
            val fgColor by animateColorAsState(
                targetValue =
                    when {
                        selected && useSoftHighlight -> palette.primaryBlue
                        selected -> palette.onPrimaryBlue
                        else -> palette.foreground
                    },
                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                label = "editorialPillFg",
            )
            Surface(
                modifier =
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(KiyoriUiShapes.pill)
                        .selectable(selected = selected, role = Role.Tab) {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(idx)
                            }
                        },
                shape = KiyoriUiShapes.pill,
                color = bgColor,
                border =
                    if (selected) null
                    else BorderStroke(0.85.dp, palette.strongBorder),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = fgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * ChatGPT / Codex style rounded action pill button (`.btn-primary` ink solid or `.btn` hairline).
 */
@Composable
internal fun EditorialPillButton(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    useBlueAccent: Boolean = false,
) {
    val palette = rememberVisualEditorialPalette()
    val bg =
        when {
            !enabled -> palette.softTile
            primary && useBlueAccent -> palette.primaryBlue
            primary -> palette.inkButtonBg
            else -> palette.canvas
        }
    val fg =
        when {
            !enabled -> palette.mutedForeground
            primary && useBlueAccent -> palette.onPrimaryBlue
            primary -> palette.inkButtonFg
            else -> palette.foreground
        }
    Surface(
        modifier =
            modifier
                .defaultMinSize(minHeight = 38.dp)
                .clip(KiyoriUiShapes.pill)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.pill,
        color = bg,
        border = if (primary) null else BorderStroke(0.85.dp, palette.strongBorder),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 2,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Custom tactile slider faithfully matching OpenAI Codex `visualize.css` `.form-range`:
 * - Thin 2dp neutral track + crisp 20dp solid ink thumb (`#1A1C1F` light / `#F5F6F8` dark).
 * - 44dp vertical hit target so thumbs are effortless to grab on mobile.
 * - Immediately claims [AiContentHorizontalGestureOwner] and consumes horizontal drags on
 *   `PointerEventPass.Main` so sliding left/right NEVER triggers Kiyori's Home Pager swipe!
 * - Leaves clear vertical drags unconsumed so chat list scrolling remains 100% smooth.
 */
@Composable
internal fun KiyoriEditorialSlider(
    label: String,
    valueText: String,
    value: Double,
    min: Double,
    max: Double,
    onValueChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    accentFill: Boolean = false,
    compact: Boolean = false,
    step: Double? = null,
) {
    val palette = rememberVisualEditorialPalette()
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    var isDragging by remember { mutableStateOf(false) }
    val pad = with(LocalDensity.current) { 11.dp.toPx() }
    val reducedMotion = rememberKiyoriReducedMotion()

    val scale = remember(min, max, step) { VisualSliderScale(min, max, step) }
    val fraction = scale.fraction(value)
    val latestChange by androidx.compose.runtime.rememberUpdatedState(onValueChange)
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 11.5.dp else 10.dp,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "editorialSliderThumb",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = valueText,
                style =
                    (if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium)
                        .copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = palette.foreground,
                maxLines = 1,
            )
        }

        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .semantics {
                        contentDescription = label
                        stateDescription = valueText
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                        setProgress { next ->
                            if (!next.isFinite()) return@setProgress false
                            val fractionTarget = next.coerceIn(0f, 1f)
                            var target = scale.at(fractionTarget)
                            // TalkBack often requests a fraction smaller than one discrete step.
                            if (step != null && target == value && fractionTarget != fraction) {
                                target = scale.move(value, if (fractionTarget > fraction) 1 else -1)
                            }
                            if (target == value) return@setProgress false
                            latestChange(target)
                            true
                        }
                    }
                    .onKeyEvent { event ->
                        val direction = when (event.key) {
                            Key.DirectionLeft, Key.DirectionDown -> -1
                            Key.DirectionRight, Key.DirectionUp -> 1
                            else -> return@onKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) {
                            val target = scale.move(value, direction)
                            if (target != value) latestChange(target)
                        }
                        true
                    }
                    .focusable()
                    .ownAiContentHorizontalGestureOnTouch(horizontalGestureOwner, true)
                    .visualDrag(scale,
                        onStart = { isDragging = true },
                        onFinish = { isDragging = false },
                    ) { position, _, bounds ->
                        val f = ((position.x - pad) / (bounds.width - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        latestChange(scale.at(f))
                    },
        ) {
            val padPx = 11.dp.toPx()
            val cy = size.height / 2f
            val trackStart = padPx
            val trackEnd = (size.width - padPx).coerceAtLeast(trackStart + 1f)
            val thumbX = trackStart + (trackEnd - trackStart) * fraction
            val trackHeight = 2.dp.toPx()

            // Inactive hairline track
            drawLine(
                color = palette.sliderTrack,
                start = Offset(trackStart, cy),
                end = Offset(trackEnd, cy),
                strokeWidth = trackHeight,
                cap = StrokeCap.Round,
            )

            // Active fill segment
            if (accentFill || isDragging) {
                drawLine(
                    color = if (accentFill) palette.primaryBlue else palette.foreground.copy(alpha = 0.55f),
                    start = Offset(trackStart, cy),
                    end = Offset(thumbX, cy),
                    strokeWidth = trackHeight,
                    cap = StrokeCap.Round,
                )
            }

            // Subtle press halo
            if (isDragging) {
                drawCircle(
                    color = palette.foreground.copy(alpha = 0.12f),
                    radius = thumbRadius.toPx() + 6.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
            }

            // Crisp solid ink thumb (matches OpenAI visualize.css `.form-range::-webkit-slider-thumb`)
            drawCircle(
                color = palette.sliderThumb,
                radius = thumbRadius.toPx(),
                center = Offset(thumbX, cy),
            )
        }
    }
}

/**
 * Subtle inline editorial readout row (left caption/position, right bold tabular metric) —
 * replaces heavy boxed PinnedReadoutStrip with ChatGPT's airy typography.
 */
@Composable
internal fun EditorialReadoutRow(
    leading: String,
    trailing: String = "",
    modifier: Modifier = Modifier,
) {
    val palette = rememberVisualEditorialPalette()
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(leading, style = MaterialTheme.typography.bodyMedium, color = palette.mutedForeground)
        if (trailing.isNotBlank()) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold, color = palette.foreground)
        }
    }
}

/**
 * Crisp legend dot + label item used below charts, BFS grids, and knowledge graphs.
 */
@Composable
internal fun EditorialLegendChip(
    color: Color,
    label: String,
    modifier: Modifier = Modifier,
    hatched: Boolean = false,
    dashed: Boolean = false,
    dotted: Boolean = false,
    lineStyle: Boolean = false,
    dimmed: Boolean = false,
) {
    val palette = rememberVisualEditorialPalette()
    val alpha = if (dimmed) 0.35f else 1f
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (lineStyle) {
            Canvas(modifier = Modifier.padding(vertical = 2.dp).height(10.dp).defaultMinSize(minWidth = 22.dp)) {
                val cy = size.height / 2f
                val stroke = 2.dp.toPx()
                val effect =
                    when {
                        dotted -> androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3f, 5f), 0f)
                        dashed -> androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                        else -> null
                    }
                drawLine(
                    color = color.copy(alpha = alpha),
                    start = Offset(0f, cy),
                    end = Offset(size.width, cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                    pathEffect = effect,
                )
            }
        } else {
            Canvas(modifier = Modifier.defaultMinSize(minWidth = 11.dp, minHeight = 11.dp)) {
                val r = 3.dp.toPx()
                drawRoundRect(
                    color = color.copy(alpha = alpha),
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height),
                    cornerRadius = CornerRadius(r, r),
                )
                if (hatched) {
                    val stripeColor = Color.White.copy(alpha = 0.42f)
                    drawLine(stripeColor, Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 1.4.dp.toPx())
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            color = palette.mutedForeground.copy(alpha = if (dimmed) 0.45f else 1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal val EditorialCardShape = KiyoriUiShapes.card
internal val EditorialInnerCardShape = RoundedCornerShape(12.dp)
internal val EditorialTileShape = RoundedCornerShape(8.dp)
