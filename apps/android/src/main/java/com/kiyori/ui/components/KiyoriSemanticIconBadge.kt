package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriFeatureIconStyle
import com.kiyori.design.theme.KiyoriSemanticColors
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.resolveColors

internal data class KiyoriResolvedIconBadgeStyle(
    val containerColor: Color,
    val iconTint: Color,
    val border: BorderStroke?,
)

@Composable
internal fun resolveIconBadgeStyle(
    colors: KiyoriSemanticColors,
    enabled: Boolean = true,
): KiyoriResolvedIconBadgeStyle {
    val style = LocalKiyoriResolvedAppearance.current?.config?.featureIconStyle
        ?: KiyoriFeatureIconStyle.SOFT_TINTED
    val scheme = MaterialTheme.colorScheme
    return resolveIconBadgeStyleForColors(
        colors = colors,
        style = style,
        monochromeContainer = scheme.surfaceContainerHighest.copy(alpha = 0.88f),
        monochromeTint = scheme.onSurface,
        alpha = if (enabled) 1f else 0.38f,
    )
}

/**
 * 将全局 [KiyoriFeatureIconStyle] 投影为语义图标徽章的容器、图标与描边色，
 * 并在深浅模式下对 `VIBRANT_SOLID` 自动执行 WCAG >= 4.5:1 前景对比度守卫。
 */
internal fun resolveIconBadgeStyleForColors(
    colors: KiyoriSemanticColors,
    style: KiyoriFeatureIconStyle,
    monochromeContainer: Color,
    monochromeTint: Color,
    alpha: Float = 1f,
): KiyoriResolvedIconBadgeStyle {
    val rawContainer: Color
    val rawTint: Color
    val rawBorder: BorderStroke?
    when (style) {
        KiyoriFeatureIconStyle.SOFT_TINTED -> {
            rawContainer = colors.container
            rawTint = colors.icon
            rawBorder = null
        }
        KiyoriFeatureIconStyle.MONOCHROME -> {
            rawContainer = monochromeContainer
            rawTint = monochromeTint
            rawBorder = null
        }
        KiyoriFeatureIconStyle.OUTLINED -> {
            rawContainer = Color.Transparent
            rawTint = colors.icon
            rawBorder = BorderStroke(1.dp, colors.icon.copy(alpha = 0.65f * alpha))
        }
        KiyoriFeatureIconStyle.VIBRANT_SOLID -> {
            rawContainer = colors.icon
            rawTint = when {
                kiyoriContrastRatio(Color.White, colors.icon) >= 4.5f -> Color.White
                kiyoriContrastRatio(colors.container, colors.icon) >= 4.5f -> colors.container
                else -> Color(0xFF0B152D)
            }
            rawBorder = null
        }
    }
    return KiyoriResolvedIconBadgeStyle(
        containerColor = if (rawContainer == Color.Transparent) {
            Color.Transparent
        } else {
            rawContainer.copy(alpha = rawContainer.alpha * alpha)
        },
        iconTint = rawTint.copy(alpha = rawTint.alpha * alpha),
        border = rawBorder,
    )
}

@Composable
fun KiyoriSemanticIconBadge(
    imageVector: ImageVector,
    tone: KiyoriSemanticTone,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = KiyoriUiShapes.control,
    enabled: Boolean = true,
    toneIsAuthoritative: Boolean = false,
    colorsOverride: KiyoriSemanticColors? = null,
) {
    val colors = colorsOverride ?: kiyoriIconColors(imageVector, tone, toneIsAuthoritative)
    val badgeStyle = resolveIconBadgeStyle(colors = colors, enabled = enabled)
    Surface(
        modifier = modifier.size(containerSize),
        shape = shape,
        color = badgeStyle.containerColor,
        contentColor = badgeStyle.iconTint,
        border = badgeStyle.border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = imageVector,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = badgeStyle.iconTint,
            )
        }
    }
}

@Composable
fun KiyoriSemanticIconBadge(
    painter: Painter,
    tone: KiyoriSemanticTone,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = KiyoriUiShapes.control,
    enabled: Boolean = true,
) {
    val colors = tone.resolveColors()
    val badgeStyle = resolveIconBadgeStyle(colors = colors, enabled = enabled)
    Surface(
        modifier = modifier.size(containerSize),
        shape = shape,
        color = badgeStyle.containerColor,
        contentColor = badgeStyle.iconTint,
        border = badgeStyle.border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painter,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = badgeStyle.iconTint,
            )
        }
    }
}
