package com.kiyori.design.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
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

/**
 * Product-wide shapes aligned with dsh-Go continuous radius scale:
 * 6 / 10 / 14 / 20 / 28dp + full pill.
 */
object KiyoriUiShapes {
    /** 6dp：行内代码、角标、进度条端头（对齐 dsh-Go AppShape.xs）。 */
    val extraSmall = RoundedCornerShape(6.dp)
    /** 10dp：Chip、工具图标块、小按钮、菜单项高亮（对齐 dsh-Go AppShape.sm）。 */
    val small = RoundedCornerShape(10.dp)
    /** 胶囊：顶栏胶囊、模型胶囊、发送键、分段、状态标签（StadiumBorder）。 */
    val pill = RoundedCornerShape(percent = 50)
    /** 20dp：用户气泡、审批卡、设置分组卡与大型玻璃容器（对齐 dsh-Go AppShape.lg）。 */
    val groupCard = RoundedCornerShape(20.dp)
    /** 设置首页主题快捷菜单的浮层轮廓，内部交互行沿用 control。 */
    val popupMenu = RoundedCornerShape(22.dp)
    /** 14dp：普通卡片、代码井（对齐 dsh-Go AppShape.md）。 */
    val card = RoundedCornerShape(14.dp)
    /** 14dp：主按钮、普通交互容器（对齐 dsh-Go AppShape.md）。 */
    val control = RoundedCornerShape(14.dp)
    /** 14dp：输入框、表单字段（对齐 dsh-Go AppShape.md）。 */
    val field = RoundedCornerShape(14.dp)
    /** 28dp：输入条（composer）与标准对话框（对齐 dsh-Go AppShape.xl）。 */
    val dialog = RoundedCornerShape(28.dp)
    /** 28dp 顶部连续圆角：底部弹层与抽屉（对齐 dsh-Go AppShape.sheet）。 */
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

/** Shared rhythm and readable widths aligned with dsh-Go AppSpace; media, tables and canvases own their content geometry. */
object KiyoriLayoutTokens {
    val pagePadding = 16.dp
    val sectionPadding = 12.dp
    val sectionGap = 12.dp
    val inTurnGap = 8.dp
    val groupGap = 24.dp
    val floatInset = 12.dp
    val readingMaxWidth = 720.dp
    val formMaxWidth = 840.dp
    val hairlineWidth = 0.5.dp
    val minimumTouchTarget = 48.dp
}

/** Material component shape defaults shared by every root theme, including legacy utility screens. */
val KiyoriMaterialShapes =
    Shapes(
        extraSmall = KiyoriUiShapes.extraSmall,
        small = KiyoriUiShapes.small,
        medium = KiyoriUiShapes.field,
        large = KiyoriUiShapes.groupCard,
        extraLarge = KiyoriUiShapes.dialog,
    )

@Composable
fun rememberKiyoriUiTokens(): KiyoriUiTokens {
    val scheme = MaterialTheme.colorScheme
    return resolveKiyoriUiTokens(scheme)
}

internal fun resolveKiyoriUiTokens(scheme: ColorScheme): KiyoriUiTokens {
    val isDark = resolveKiyoriIsDarkSurface(scheme)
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
