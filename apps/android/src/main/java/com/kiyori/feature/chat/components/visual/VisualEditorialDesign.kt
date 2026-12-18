package com.kiyori.feature.chat.components.visual

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.abs
import kotlin.math.roundToInt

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
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(isDark) {
        if (isDark) {
            val s1 = Color(0xFF60A5FA)
            val s2 = Color(0xFFF59A56)
            val s3 = Color(0xFF74D58B)
            val s4 = Color(0xFFF08FC0)
            val s5 = Color(0xFFAA91EF)
            val s6 = Color(0xFF5ACBC2)
            VisualEditorialPalette(
                isDark = true,
                canvas = Color(0xFF18191C),
                card = Color(0xFF222429),
                softTile = Color(0xFF2A2D34),
                foreground = Color(0xFFF5F6F8),
                mutedForeground = Color(0x99F5F6F8),
                hairlineBorder = Color(0x1AFFFFFF),
                strongBorder = Color(0x2EFFFFFF),
                primaryBlue = Color(0xFF60A5FA),
                primaryBlueSoft = Color(0xFF172B45),
                onPrimaryBlue = Color(0xFF0A1628),
                orange = Color(0xFFF59A56),
                orangeSoft = Color(0xFF3A2517),
                green = Color(0xFF40C977),
                greenSoft = Color(0xFF153322),
                red = Color(0xFFFF6764),
                redSoft = Color(0xFF3D1D1D),
                purple = Color(0xFFAD7BF9),
                teal = s6,
                rose = s4,
                inkButtonBg = Color(0xFFF5F6F8),
                inkButtonFg = Color(0xFF121316),
                sliderTrack = Color(0x2EFFFFFF),
                sliderThumb = Color(0xFFF5F6F8),
                series = listOf(s1, s2, s3, s4, s5, s6),
            )
        } else {
            val s1 = Color(0xFF2589F5)
            val s2 = Color(0xFFF3883B)
            val s3 = Color(0xFF4BBF6B)
            val s4 = Color(0xFFEB77B1)
            val s5 = Color(0xFF926CE8)
            val s6 = Color(0xFF33B2A9)
            VisualEditorialPalette(
                isDark = false,
                canvas = Color(0xFFFFFFFF),
                card = Color(0xFFF5F6F8),
                softTile = Color(0xFFECEEF2),
                foreground = Color(0xFF1A1C1F),
                mutedForeground = Color(0x8A1A1C1F),
                hairlineBorder = Color(0x161A1C1F),
                strongBorder = Color(0x281A1C1F),
                primaryBlue = Color(0xFF2589F5),
                primaryBlueSoft = Color(0xFFE7F2FF),
                onPrimaryBlue = Color(0xFFFFFFFF),
                orange = Color(0xFFEA712E),
                orangeSoft = Color(0xFFFFF1E6),
                green = Color(0xFF0E9F57),
                greenSoft = Color(0xFFE8F8EE),
                red = Color(0xFFE03E36),
                redSoft = Color(0xFFFDECEB),
                purple = Color(0xFF8B5CF6),
                teal = s6,
                rose = s4,
                inkButtonBg = Color(0xFF1A1C1F),
                inkButtonFg = Color(0xFFFFFFFF),
                sliderTrack = Color(0x221A1C1F),
                sliderThumb = Color(0xFF1A1C1F),
                series = listOf(s1, s2, s3, s4, s5, s6),
            )
        }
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
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(KiyoriUiShapes.pill)
                        .clickable(role = Role.Tab) {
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Custom tactile slider faithfully matching OpenAI Codex `visualize.css` `.form-range`:
 * - Thin 2.5dp neutral track + crisp 20dp solid ink thumb (`#1A1C1F` light / `#F5F6F8` dark).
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
) {
    val palette = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    var isDragging by remember { mutableStateOf(false) }

    val span = (max - min).takeIf { it > 1e-12 } ?: 1.0
    val fraction = ((value - min) / span).toFloat().coerceIn(0f, 1f)
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 11.5.dp else 10.dp,
        animationSpec = KiyoriMotion.fastEffectsSpec(false),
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
                    .height(if (compact) 38.dp else 42.dp)
                    .ownAiContentHorizontalGestureOnTouch(
                        owner = horizontalGestureOwner,
                        enabled = true,
                    )
                    .pointerInput(min, max) {
                        val touchSlop = viewConfiguration.touchSlop
                        val padPx = 11.dp.toPx()
                        var lastSnappedBucket = Int.MIN_VALUE

                        fun updateFromX(x: Float) {
                            val usableWidth = (size.width - padPx * 2f).coerceAtLeast(1f)
                            val f = ((x - padPx) / usableWidth).coerceIn(0f, 1f)
                            val nextVal = min + f.toDouble() * span
                            val bucket = (f * 20f).roundToInt()
                            if (bucket != lastSnappedBucket && lastSnappedBucket != Int.MIN_VALUE) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            lastSnappedBucket = bucket
                            onValueChange(nextVal)
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                            var totalDx = 0f
                            var totalDy = 0f
                            var draggingHorizontally = false
                            var lastPos = down.position
                            lastSnappedBucket = Int.MIN_VALUE

                            // Allow immediate seek on tap OR smooth horizontal drag without stealing vertical scroll
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    if (event.changes.none { it.pressed }) break
                                    continue
                                }
                                if (!change.pressed) {
                                    if (!draggingHorizontally && abs(totalDx) < touchSlop && abs(totalDy) < touchSlop) {
                                        // Pure tap on slider track -> jump directly to tapped position
                                        change.consume()
                                        updateFromX(change.position.x)
                                    } else if (draggingHorizontally) {
                                        change.consume()
                                    }
                                    break
                                }
                                val dx = change.position.x - lastPos.x
                                val dy = change.position.y - lastPos.y
                                lastPos = change.position
                                totalDx += dx
                                totalDy += dy

                                if (!draggingHorizontally) {
                                    val absX = abs(totalDx)
                                    val absY = abs(totalDy)
                                    if (absX > touchSlop * 0.45f && absX >= absY * 0.85f) {
                                        draggingHorizontally = true
                                        isDragging = true
                                        change.consume()
                                        updateFromX(change.position.x)
                                    } else if (absY > touchSlop * 1.15f && absY > absX * 1.35f) {
                                        // User is clearly scrolling vertically -> bail out cleanly
                                        break
                                    }
                                } else {
                                    change.consume()
                                    updateFromX(change.position.x)
                                }
                            }
                            isDragging = false
                        }
                    },
        ) {
            val padPx = 11.dp.toPx()
            val cy = size.height / 2f
            val trackStart = padPx
            val trackEnd = (size.width - padPx).coerceAtLeast(trackStart + 1f)
            val thumbX = trackStart + (trackEnd - trackStart) * fraction
            val trackHeight = 2.5.dp.toPx()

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
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = leading,
            style = MaterialTheme.typography.bodySmall,
            color = palette.mutedForeground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing.isNotBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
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

internal val EditorialCardShape = RoundedCornerShape(18.dp)
internal val EditorialInnerCardShape = RoundedCornerShape(14.dp)
internal val EditorialTileShape = RoundedCornerShape(10.dp)
