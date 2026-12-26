package io.legado.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.LocalReaderMistTokens
import io.legado.app.embedded.ReaderDesignOwner
import io.legado.app.embedded.ReaderMistTokens
import kotlin.math.max

/** 晨雾玻璃在阅读模块内的统一几何尺寸（与宿主 KiyoriSurfaceTokens / KiyoriUiShapes 对齐）。 */
internal object ReaderMistDimensions {
    val outlineWidth: Dp = 0.5.dp
    val groupCardRadius: Dp = 20.dp
    val controlCardRadius: Dp = 14.dp
    val flatElevation: Dp = 0.dp
    val topBarMinHeight: Dp = 56.dp
    val touchTargetMin: Dp = 48.dp
    val topBarIconButtonVisualSize: Dp = 40.dp
    val topBarIconSize: Dp = 20.dp
}

/**
 * 解析当前嵌入阅读态的晨雾玻璃设计令牌：
 * - 非嵌入模式返回 null，保持上游独立主题行为不变；
 * - 嵌入模式优先读取 [LocalReaderMistTokens]，若处于未包裹 [AppTheme] 的预览/单测作用域则从 [LocalReaderDesign] 即时回退解析。
 */
@Composable
internal fun rememberReaderMistTokens(
    darkTheme: Boolean = LegadoTheme.isDark,
): ReaderMistTokens? {
    io.legado.app.embedded.LocalReaderFrame.current?.mist?.let { return it }
    val provided = LocalReaderMistTokens.current
    if (provided != null) return provided
    val design = LocalReaderDesign.current ?: return null
    val hostAppearance = ReaderDesignOwner.appearance
    return remember(design, hostAppearance, darkTheme) {
        design.resolveMistTokens(darkTheme, hostAppearance)
    }
}

/** 按宿主全局圆角比例缩放晨雾卡片圆角；未下发或比例为 1f 时保持默认几何尺寸不变。 */
@Composable
internal fun rememberScaledMistCornerRadius(
    base: Dp,
    maxDp: Dp = 28.dp,
): Dp {
    val cornerScale = ReaderDesignOwner.appearance?.cornerScale ?: 1f
    return (base * cornerScale).coerceIn(0.dp, maxDp)
}

/**
 * 单次 Canvas 绘制全屏晨雾渐变 + 右上雾蓝光晕 + 左下暮紫光晕（零离屏模糊开销）。
 * 严禁用于正文阅读画布，仅用于书架、发现、搜索、设置、书籍详情等外围 Chrome 页面。
 */
internal fun Modifier.readerMistBackdrop(
    tokens: ReaderMistTokens,
    glow: Boolean = true,
): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(tokens.backdropTop, tokens.backdropBottom),
            startY = 0f,
            endY = size.height,
        ),
    )
    if (glow && size.width > 0f && size.height > 0f) {
        val major = max(size.width, size.height)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(tokens.backdropTopGlow, Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.08f),
                radius = major * 0.66f,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(tokens.backdropBottomGlow, Color.Transparent),
                center = Offset(size.width * 0.08f, size.height * 0.88f),
                radius = major * 0.62f,
            ),
        )
    }
}

/**
 * 磨砂玻璃卡片前景边线：0.5dp 发丝描边 + 顶部 45% 渐隐高光边，不占用布局尺寸。
 */
internal fun Modifier.readerGlassCardEdge(
    cornerRadius: Dp,
    tokens: ReaderMistTokens,
): Modifier = drawWithContent {
    drawContent()
    val strokePx = max(ReaderMistDimensions.outlineWidth.toPx(), 0.5f * density)
    val half = strokePx / 2f
    val radius = (cornerRadius.toPx() - half).coerceAtLeast(0f)
    val topLeft = Offset(half, half)
    val rectSize = Size(
        (size.width - strokePx).coerceAtLeast(0f),
        (size.height - strokePx).coerceAtLeast(0f),
    )
    if (tokens.cardHairline.alpha > 0f) {
        drawRoundRect(
            color = tokens.cardHairline,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = strokePx),
        )
    }
    if (tokens.cardTopHighlight.alpha > 0f && size.height > 0f) {
        val rimStroke = max(strokePx, 0.8f * density)
        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to tokens.cardTopHighlight,
                0.45f to Color.Transparent,
                startY = 0f,
                endY = size.height,
            ),
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = rimStroke),
        )
    }
}
