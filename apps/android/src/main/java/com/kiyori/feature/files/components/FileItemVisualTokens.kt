package com.kiyori.feature.files.components

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMistBackdropColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 8-state visual state machine for file rows and category items across dual-pane and category views.
 */
internal enum class FileItemVisualState {
    NORMAL,
    PRESSED,
    FOCUSED,
    SELECTED,
    SELECTED_PRESSED,
    DRAG_SOURCE,
    DROP_TARGET,
    DISABLED_READ_ONLY,
}

@Immutable
internal data class FileItemVisualTokens(
    val state: FileItemVisualState,
    val containerColor: Color,
    val borderColor: Color,
    val borderWidth: Dp,
    val borderDashed: Boolean,
    val titleColor: Color,
    val metaColor: Color,
    val indicatorColor: Color,
    val onIndicatorColor: Color,
    val indicatorRingColor: Color,
    val swipeAccentColor: Color,
    val swipeTrackColor: Color,
    val contentAlpha: Float,
    val cornerRadius: Dp = 12.dp,
    val unselectedBadgeFill: Color = indicatorRingColor,
    val unselectedBadgeBorder: Color = indicatorColor,
)

internal const val FILE_ITEM_DISABLED_ALPHA: Float = 0.45f
internal const val FILE_ITEM_DRAG_SOURCE_ALPHA: Float = 0.84f
internal const val FILE_ITEM_MIN_INDICATOR_CONTRAST: Double = 3.0
internal const val FILE_ITEM_MIN_TEXT_CONTRAST: Double = 4.5

internal fun resolveFileItemVisualState(
    enabled: Boolean = true,
    isSelected: Boolean = false,
    isPressed: Boolean = false,
    isFocused: Boolean = false,
    isDragging: Boolean = false,
    isDropTarget: Boolean = false,
): FileItemVisualState = when {
    !enabled -> FileItemVisualState.DISABLED_READ_ONLY
    isDragging -> FileItemVisualState.DRAG_SOURCE
    isDropTarget -> FileItemVisualState.DROP_TARGET
    isSelected && isPressed -> FileItemVisualState.SELECTED_PRESSED
    isSelected -> FileItemVisualState.SELECTED
    isPressed -> FileItemVisualState.PRESSED
    isFocused -> FileItemVisualState.FOCUSED
    else -> FileItemVisualState.NORMAL
}

/** WCAG 2.1 relative luminance for an sRGB color (ignoring alpha). */
internal fun Color.wcagRelativeLuminance(): Double {
    fun linearize(channel: Float): Double {
        val c = channel.toDouble().coerceIn(0.0, 1.0)
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linearize(red) + 0.7152 * linearize(green) + 0.0722 * linearize(blue)
}

/** Alpha-composites [foreground] over opaque [background] in sRGB space. */
internal fun compositeColorOver(foreground: Color, background: Color): Color {
    val a = foreground.alpha.coerceIn(0f, 1f)
    if (a >= 0.999f) return foreground.copy(alpha = 1f)
    if (a <= 0.001f) return background.copy(alpha = 1f)
    val inv = 1f - a
    return Color(
        red = (foreground.red * a + background.red * inv).coerceIn(0f, 1f),
        green = (foreground.green * a + background.green * inv).coerceIn(0f, 1f),
        blue = (foreground.blue * a + background.blue * inv).coerceIn(0f, 1f),
        alpha = 1f,
    )
}

/** WCAG 2.1 contrast ratio between [foreground] (composited over [background] if translucent) and [background]. */
internal fun wcagContrastRatio(foreground: Color, background: Color): Double {
    val opaqueBg = background.copy(alpha = 1f)
    val effectiveFg = compositeColorOver(foreground, opaqueBg)
    val l1 = effectiveFg.wcagRelativeLuminance()
    val l2 = opaqueBg.wcagRelativeLuminance()
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
}

/**
 * Adjusts [foreground] minimally along the luminance axis toward white or black until it achieves
 * at least [minRatio] contrast against [background]. Preserves the original color untouched when
 * it already meets [minRatio].
 */
internal fun ensureWcagContrast(
    foreground: Color,
    background: Color,
    minRatio: Double,
    preferLighter: Boolean = background.wcagRelativeLuminance() < 0.5,
): Color {
    val opaqueBg = background.copy(alpha = 1f)
    val opaqueFg = compositeColorOver(foreground, opaqueBg)
    if (wcagContrastRatio(opaqueFg, opaqueBg) >= minRatio) return opaqueFg

    fun searchToward(pole: Color): Color? {
        if (wcagContrastRatio(pole, opaqueBg) < minRatio) return null
        var low = 0f
        var high = 1f
        repeat(18) {
            val mid = (low + high) * 0.5f
            val candidate = lerp(opaqueFg, pole, mid)
            if (wcagContrastRatio(candidate, opaqueBg) >= minRatio) {
                high = mid
            } else {
                low = mid
            }
        }
        return lerp(opaqueFg, pole, high)
    }

    val primaryPole = if (preferLighter) Color.White else Color.Black
    val secondaryPole = if (preferLighter) Color.Black else Color.White
    return searchToward(primaryPole) ?: searchToward(secondaryPole) ?: primaryPole
}

/**
 * Ensures [foreground] meets [minRatio] against both [firstBackground] and [secondBackground],
 * falling back to whichever direction maximizes the minimum contrast across both surfaces.
 */
internal fun ensureDualSurfaceContrast(
    foreground: Color,
    firstBackground: Color,
    secondBackground: Color,
    minRatio: Double,
): Color {
    val bg1 = firstBackground.copy(alpha = 1f)
    val bg2 = secondBackground.copy(alpha = 1f)
    val base = foreground.copy(alpha = 1f)
    fun worstRatio(candidate: Color): Double =
        min(wcagContrastRatio(candidate, bg1), wcagContrastRatio(candidate, bg2))

    if (worstRatio(base) >= minRatio) return base
    val preferLighter = (bg1.wcagRelativeLuminance() + bg2.wcagRelativeLuminance()) * 0.5 < 0.5

    fun searchToward(pole: Color): Color? {
        if (worstRatio(pole) < minRatio) return null
        var low = 0f
        var high = 1f
        repeat(18) {
            val mid = (low + high) * 0.5f
            val candidate = lerp(base, pole, mid)
            if (worstRatio(candidate) >= minRatio) {
                high = mid
            } else {
                low = mid
            }
        }
        return lerp(base, pole, high)
    }

    val firstPole = if (preferLighter) Color.White else Color.Black
    val secondPole = if (preferLighter) Color.Black else Color.White
    return searchToward(firstPole)
        ?: searchToward(secondPole)
        ?: if (worstRatio(firstPole) >= worstRatio(secondPole)) firstPole else secondPole
}

/**
 * Builds an opaque high-contrast selected fill composited over [adjacentSurface] so selection
 * remains unmistakable across light mist, dark slate, low-saturation themes, and wallpapers.
 */
private fun resolveSelectedContainerFill(
    scheme: ColorScheme,
    adjacentSurface: Color,
    isDark: Boolean,
    pressed: Boolean,
): Color {
    val opaqueContainer = compositeColorOver(scheme.primaryContainer, adjacentSurface)
    val baseTintWeight = if (isDark) 0.22f else 0.14f
    var fill = lerp(opaqueContainer, scheme.primary.copy(alpha = 1f), baseTintWeight)
    // Guard against low-saturation / near-identical primaryContainer vs surface themes.
    val surfaceLum = adjacentSurface.wcagRelativeLuminance()
    if (abs(fill.wcagRelativeLuminance() - surfaceLum) < 0.055) {
        val separationPole = if (isDark) Color.White else Color.Black
        val targetWeight = if (isDark) 0.16f else 0.11f
        fill = lerp(fill, lerp(scheme.primary.copy(alpha = 1f), separationPole, 0.25f), targetWeight)
    }
    if (pressed) {
        // Stronger tint/emphasis on top of Selected so Selected + Pressed is unmistakably distinct.
        val pressTarget = lerp(
            scheme.primary.copy(alpha = 1f),
            if (isDark) Color.White else Color.Black,
            0.12f,
        )
        fill = lerp(fill, pressTarget, if (isDark) 0.24f else 0.18f)
    }
    return fill.copy(alpha = 1f)
}

internal fun resolveFileItemVisualTokens(
    state: FileItemVisualState,
    scheme: ColorScheme,
    mist: KiyoriMistBackdropColors,
    isFocused: Boolean = false,
): FileItemVisualTokens {
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val adjacentSurface = compositeColorOver(mist.backdropBottom, scheme.surface)
    val schemeSurface = scheme.surface.copy(alpha = 1f)

    // Selection indicator & border must maintain >= 3:1 against adjacent backdrop & scheme surface.
    val highContrastAccent = ensureDualSurfaceContrast(
        foreground = scheme.primary,
        firstBackground = adjacentSurface,
        secondBackground = schemeSurface,
        minRatio = FILE_ITEM_MIN_INDICATOR_CONTRAST,
    )
    val onHighContrastAccent = ensureWcagContrast(
        foreground = scheme.onPrimary,
        background = highContrastAccent,
        minRatio = FILE_ITEM_MIN_TEXT_CONTRAST,
    )

    val selectedFill = resolveSelectedContainerFill(scheme, adjacentSurface, isDark, pressed = false)
    val selectedPressedFill = resolveSelectedContainerFill(scheme, adjacentSurface, isDark, pressed = true)

    val pressedFill = lerp(
        adjacentSurface,
        scheme.primary.copy(alpha = 1f),
        if (isDark) 0.15f else 0.09f,
    ).copy(alpha = if (isDark) 0.88f else 0.90f)

    val focusedFill = lerp(
        adjacentSurface,
        scheme.primary.copy(alpha = 1f),
        if (isDark) 0.12f else 0.07f,
    ).copy(alpha = if (isDark) 0.90f else 0.92f)

    val dragFill = lerp(
        adjacentSurface,
        scheme.primary.copy(alpha = 1f),
        if (isDark) 0.18f else 0.11f,
    ).copy(alpha = 0.94f)

    val dropTargetFill = lerp(
        adjacentSurface,
        scheme.primary.copy(alpha = 1f),
        if (isDark) 0.17f else 0.11f,
    ).copy(alpha = 0.94f)

    val swipeTrack = lerp(
        adjacentSurface,
        highContrastAccent,
        if (isDark) 0.22f else 0.15f,
    ).copy(alpha = 0.92f)

    val containerColor = when (state) {
        FileItemVisualState.NORMAL,
        FileItemVisualState.DISABLED_READ_ONLY,
        -> Color.Transparent
        FileItemVisualState.PRESSED -> pressedFill
        FileItemVisualState.FOCUSED -> focusedFill
        FileItemVisualState.SELECTED -> selectedFill
        FileItemVisualState.SELECTED_PRESSED -> selectedPressedFill
        FileItemVisualState.DRAG_SOURCE -> dragFill
        FileItemVisualState.DROP_TARGET -> dropTargetFill
    }

    val effectiveBg = compositeColorOver(containerColor, adjacentSurface)

    val borderColor = when (state) {
        FileItemVisualState.NORMAL,
        FileItemVisualState.DISABLED_READ_ONLY,
        -> Color.Transparent
        FileItemVisualState.PRESSED ->
            if (isFocused) highContrastAccent else scheme.outlineVariant.copy(alpha = if (isDark) 0.42f else 0.36f)
        FileItemVisualState.FOCUSED -> highContrastAccent
        FileItemVisualState.SELECTED -> highContrastAccent
        FileItemVisualState.SELECTED_PRESSED -> ensureDualSurfaceContrast(
            foreground = lerp(highContrastAccent, if (isDark) Color.White else Color.Black, 0.16f),
            firstBackground = adjacentSurface,
            secondBackground = schemeSurface,
            minRatio = FILE_ITEM_MIN_INDICATOR_CONTRAST,
        )
        FileItemVisualState.DRAG_SOURCE -> highContrastAccent
        FileItemVisualState.DROP_TARGET -> highContrastAccent
    }

    val borderWidth = when (state) {
        FileItemVisualState.NORMAL,
        FileItemVisualState.DISABLED_READ_ONLY,
        -> 0.dp
        FileItemVisualState.PRESSED -> if (isFocused) 1.5.dp else 0.5.dp
        FileItemVisualState.FOCUSED -> 1.5.dp
        FileItemVisualState.SELECTED -> if (isFocused) 1.5.dp else 1.dp
        FileItemVisualState.SELECTED_PRESSED -> 1.5.dp
        FileItemVisualState.DRAG_SOURCE -> 1.dp
        FileItemVisualState.DROP_TARGET -> 1.5.dp
    }

    val borderDashed = state == FileItemVisualState.DROP_TARGET

    val preferredTitle = when (state) {
        FileItemVisualState.SELECTED,
        FileItemVisualState.SELECTED_PRESSED,
        -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }
    val preferredMeta = when (state) {
        FileItemVisualState.SELECTED,
        FileItemVisualState.SELECTED_PRESSED,
        -> lerp(scheme.onPrimaryContainer, effectiveBg, 0.18f)
        else -> scheme.onSurfaceVariant
    }

    val titleColor = ensureWcagContrast(
        foreground = preferredTitle,
        background = effectiveBg,
        minRatio = FILE_ITEM_MIN_TEXT_CONTRAST,
    )
    val metaColor = ensureWcagContrast(
        foreground = preferredMeta,
        background = effectiveBg,
        minRatio = FILE_ITEM_MIN_TEXT_CONTRAST,
    )

    val contentAlpha = when (state) {
        FileItemVisualState.DISABLED_READ_ONLY -> FILE_ITEM_DISABLED_ALPHA
        FileItemVisualState.DRAG_SOURCE -> FILE_ITEM_DRAG_SOURCE_ALPHA
        else -> 1f
    }

    val unselectedBadgeFill = compositeColorOver(mist.chromeFallbackFill, adjacentSurface).copy(alpha = 0.94f)
    val unselectedBadgeBorder = ensureWcagContrast(
        foreground = scheme.onSurfaceVariant,
        background = unselectedBadgeFill,
        minRatio = FILE_ITEM_MIN_INDICATOR_CONTRAST,
    )

    return FileItemVisualTokens(
        state = state,
        containerColor = containerColor,
        borderColor = borderColor,
        borderWidth = borderWidth,
        borderDashed = borderDashed,
        titleColor = titleColor,
        metaColor = metaColor,
        indicatorColor = highContrastAccent,
        onIndicatorColor = onHighContrastAccent,
        indicatorRingColor = effectiveBg,
        swipeAccentColor = highContrastAccent,
        swipeTrackColor = swipeTrack,
        contentAlpha = contentAlpha,
        unselectedBadgeFill = unselectedBadgeFill,
        unselectedBadgeBorder = unselectedBadgeBorder,
    )
}
