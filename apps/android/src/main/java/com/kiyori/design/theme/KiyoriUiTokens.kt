package com.kiyori.design.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Cross-surface UI tokens derived from the active Material theme.
 *
 * The root theme defines the product's visual hierarchy. Domain surfaces project its semantic
 * roles without introducing another color source or changing navigation and state ownership.
 */
@Immutable
data class KiyoriUiColors(
    val pageBackground: Color,
    val surface: Color,
    val elevatedSurface: Color,
    val subtleSurface: Color,
    val divider: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val accent: Color,
    val accentContainer: Color,
    val onAccent: Color,
    val error: Color,
    val errorContainer: Color,
    val onError: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
)

@Immutable
data class KiyoriUiTokens(
    val colors: KiyoriUiColors,
    val touchTarget: Dp = 48.dp,
    val iconSize: Dp = 20.dp,
    val compactIconSize: Dp = 18.dp,
)

/** Product-wide shapes. Keep controls compact and reserve larger radii for genuinely framed content. */
object KiyoriUiShapes {
    /** 4dp：徽标、细小标记与代码片段。 */
    val extraSmall = RoundedCornerShape(4.dp)
    /** 8dp：缩略图、标签与列表内的小容器。 */
    val small = RoundedCornerShape(8.dp)
    /** 胶囊：仅用于明确的胶囊控件（标签、分段、计数），不用于普通导航入口。 */
    val pill = RoundedCornerShape(percent = 50)
    /** 20dp：设置分组卡与大型玻璃容器（对齐 Mist Glass 大圆角语言）。 */
    val groupCard = RoundedCornerShape(20.dp)
    val card = RoundedCornerShape(16.dp)
    val control = RoundedCornerShape(12.dp)
    val field = RoundedCornerShape(12.dp)
    val dialog = RoundedCornerShape(28.dp)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

/** Shared rhythm and readable widths; media, tables and canvases own their content geometry. */
object KiyoriLayoutTokens {
    val pagePadding = 16.dp
    val sectionPadding = 12.dp
    val sectionGap = 12.dp
    val groupGap = 24.dp
    val readingMaxWidth = 720.dp
    val formMaxWidth = 840.dp
    val hairlineWidth = 0.5.dp
    val minimumTouchTarget = 48.dp
}

/** Material component shape defaults shared by every root theme, including legacy utility screens. */
val KiyoriMaterialShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = KiyoriUiShapes.field,
        large = KiyoriUiShapes.card,
        extraLarge = KiyoriUiShapes.dialog,
    )

@Composable
fun rememberKiyoriUiTokens(): KiyoriUiTokens {
    val scheme = MaterialTheme.colorScheme
    return resolveKiyoriUiTokens(scheme)
}

internal fun resolveKiyoriUiTokens(scheme: ColorScheme): KiyoriUiTokens {
    val isDark = scheme.background.luminance() < 0.5f
    val success = resolveKiyoriSemanticColors(KiyoriSemanticTone.GREEN, isDark)
    val warning = resolveKiyoriSemanticColors(KiyoriSemanticTone.ORANGE, isDark)
    return KiyoriUiTokens(
        colors =
            KiyoriUiColors(
                pageBackground = scheme.background,
                surface = scheme.surface,
                elevatedSurface = scheme.surfaceContainer,
                subtleSurface = scheme.surfaceContainerLow,
                divider = scheme.outlineVariant,
                primaryText = scheme.onSurface,
                secondaryText = scheme.onSurfaceVariant,
                mutedText = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                accent = scheme.primary,
                accentContainer = scheme.primaryContainer,
                onAccent = scheme.onPrimary,
                error = scheme.error,
                errorContainer = scheme.errorContainer,
                onError = scheme.onError,
                success = success.content,
                successContainer = success.container,
                warning = warning.content,
                warningContainer = warning.container,
            ),
    )
}
