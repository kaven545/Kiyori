package com.kiyori.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * 四级表面层级（对齐 Mist & Slate 材质纪律）：
 * - [CHROME]：顶底栏、悬浮胶囊、输入条（浮在滚动内容之上，允许按偏好开启真模糊）
 * - [SHEET]：底部抽屉、菜单、模态浮层（允许真模糊，含不透明回退底）
 * - [CARD]：设置分组卡、审批卡、概览卡（禁止逐卡真模糊，靠半透磨砂底 + 0.5dp 发丝描边 + 顶边高光）
 * - [PILL]：列表内状态标签、筛选胶囊（无模糊，轻容器底色）
 */
enum class KiyoriSurfaceTier {
    CHROME,
    SHEET,
    CARD,
    PILL,
}

@Immutable
data class KiyoriSurfaceSpec(
    val fill: Color,
    val fallbackFill: Color,
    val hairline: Color,
    val hairlineWidth: Dp = KiyoriSurfaceTokens.outlineWidth,
    val allowsBlur: Boolean = false,
)

/**
 * 晨雾玻璃（Mist Glass）页面大气层与玻璃边线色阶：
 * 浅色采用竖向晨雾蓝渐变 + 右上雾蓝光晕 + 左下暮紫光晕 + 68% 半透白玻璃卡片；
 * 深色采用深海石板渐变 + 极淡双光晕 + 5.5% 烟灰玻璃卡片。
 */
@Immutable
data class KiyoriMistBackdropColors(
    val backdropTop: Color,
    val backdropBottom: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val cardFill: Color,
    val cardHairline: Color,
    val cardRim: Color,
    val chromeFill: Color,
    val chromeHairline: Color,
    val chromeShadow: Color,
    val rowDivider: Color,
    val sunkenFill: Color,
)

internal fun resolveKiyoriMistBackdropColors(isDark: Boolean): KiyoriMistBackdropColors =
    if (isDark) {
        KiyoriMistBackdropColors(
            backdropTop = Color(0xFF1D222C),
            backdropBottom = Color(0xFF1B1C23),
            glowPrimary = Color(0xFF51679D).copy(alpha = 0.28f),
            glowSecondary = Color(0xFF514765).copy(alpha = 0.24f),
            cardFill = Color.White.copy(alpha = 0.055f),
            cardHairline = Color.White.copy(alpha = 0.07f),
            cardRim = Color.White.copy(alpha = 0.09f),
            chromeFill = Color(0xFF292E39).copy(alpha = 0.82f),
            chromeHairline = Color.White.copy(alpha = 0.09f),
            chromeShadow = Color(0xFF03060D).copy(alpha = 0.36f),
            rowDivider = Color.White.copy(alpha = 0.07f),
            sunkenFill = Color.White.copy(alpha = 0.07f),
        )
    } else {
        KiyoriMistBackdropColors(
            backdropTop = Color(0xFFEBF1FE),
            backdropBottom = Color(0xFFF6F7FC),
            glowPrimary = Color(0xFFABC3FC).copy(alpha = 0.42f),
            glowSecondary = Color(0xFFD5CBEB).copy(alpha = 0.38f),
            cardFill = Color.White.copy(alpha = 0.68f),
            cardHairline = Color(0xFF0B152D).copy(alpha = 0.06f),
            cardRim = Color.White.copy(alpha = 0.78f),
            chromeFill = Color.White.copy(alpha = 0.78f),
            chromeHairline = Color(0xFF0B152D).copy(alpha = 0.08f),
            chromeShadow = Color(0xFF0B152D).copy(alpha = 0.08f),
            rowDivider = Color(0xFF0B152D).copy(alpha = 0.06f),
            sunkenFill = Color(0xFF1E232E).copy(alpha = 0.055f),
        )
    }

@Composable
fun kiyoriMistBackdropColors(): KiyoriMistBackdropColors =
    // 使用 surface 而非 background 判断明暗极性，避免测试或自定义深色画布背景（如品红防漏色画布）误翻转铬层色阶。
    resolveKiyoriMistBackdropColors(MaterialTheme.colorScheme.surface.luminance() < 0.5f)

/**
 * 单次 Canvas 绘制全屏晨雾渐变 + 右上主色光晕 + 左下暮紫光晕（零离屏模糊开销）。
 */
fun Modifier.kiyoriMistBackdrop(
    colors: KiyoriMistBackdropColors,
    glow: Boolean = true,
): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(colors.backdropTop, colors.backdropBottom),
            startY = 0f,
            endY = size.height,
        ),
    )
    if (glow && size.width > 0f && size.height > 0f) {
        val major = max(size.width, size.height)
        val topRightCenter = Offset(size.width * 0.92f, size.height * 0.08f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(colors.glowPrimary, Color.Transparent),
                center = topRightCenter,
                radius = major * 0.66f,
            ),
        )
        val bottomLeftCenter = Offset(size.width * 0.08f, size.height * 0.88f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(colors.glowSecondary, Color.Transparent),
                center = bottomLeftCenter,
                radius = major * 0.62f,
            ),
        )
    }
}

/**
 * 磨砂玻璃卡片前景边线：0.5dp 冷墨/浅白发丝描边 + 顶部 45% 渐隐高光边（对标 dsh-Go _GlassEdgePainter）。
 */
fun Modifier.kiyoriGlassCardEdge(
    cornerRadius: Dp,
    colors: KiyoriMistBackdropColors,
): Modifier = drawWithContent {
    drawContent()
    val strokePx = max(KiyoriSurfaceTokens.outlineWidth.toPx(), 0.5f * density)
    val half = strokePx / 2f
    val r = (cornerRadius.toPx() - half).coerceAtLeast(0f)
    val topLeft = Offset(half, half)
    val rectSize = Size(
        (size.width - strokePx).coerceAtLeast(0f),
        (size.height - strokePx).coerceAtLeast(0f),
    )
    if (colors.cardHairline.alpha > 0f) {
        drawRoundRect(
            color = colors.cardHairline,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = strokePx),
        )
    }
    if (colors.cardRim.alpha > 0f && size.height > 0f) {
        val rimStroke = max(strokePx, 0.8f * density)
        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to colors.cardRim,
                0.45f to Color.Transparent,
                startY = 0f,
                endY = size.height,
            ),
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = rimStroke),
        )
    }
}

/** 材质只消费当前主题的表面色；不创建独立色板或改写 AI 的个性化输入背景。 */
object KiyoriSurfaceTokens {
    val flatElevation = 0.dp
    val popupElevation = 3.dp
    val sheetElevation = 0.dp
    val outlineWidth = 0.5.dp
    const val modalScrimAlpha = 0.32f
    const val popupScrimAlpha = 0.16f
}

@Immutable
data class KiyoriSurfaceColors(
    val groupedPage: Color,
    val card: Color,
    val popup: Color,
    val sheet: Color,
    val outline: Color,
    val modalScrim: Color,
)

internal fun resolveKiyoriSurfaceColors(scheme: ColorScheme): KiyoriSurfaceColors =
    KiyoriSurfaceColors(
        // 分组页与内容画布分离。深色卡片仍应比画布亮，不能反用浅色的明暗层次。
        groupedPage = if (scheme.background.luminance() < 0.5f) scheme.background else scheme.surfaceContainer,
        card = scheme.surfaceContainerLow,
        popup = scheme.surfaceContainerHigh,
        // 拉柄与正文使用同一表面，避免正文单独使用 surface 时形成横向色带。
        sheet = scheme.surface,
        outline = scheme.outlineVariant,
        modalScrim = scheme.scrim.copy(alpha = KiyoriSurfaceTokens.modalScrimAlpha),
    )

internal fun resolveKiyoriSurfaceTier(
    scheme: ColorScheme,
    tier: KiyoriSurfaceTier,
): KiyoriSurfaceSpec {
    val isDark = scheme.background.luminance() < 0.5f
    val surfaces = resolveKiyoriSurfaceColors(scheme)
    return when (tier) {
        KiyoriSurfaceTier.CHROME ->
            KiyoriSurfaceSpec(
                fill = scheme.surface.copy(alpha = if (isDark) 0.86f else 0.84f),
                fallbackFill = scheme.surface,
                hairline = surfaces.outline,
                allowsBlur = true,
            )
        KiyoriSurfaceTier.SHEET ->
            KiyoriSurfaceSpec(
                fill = surfaces.sheet.copy(alpha = if (isDark) 0.92f else 0.90f),
                fallbackFill = surfaces.sheet,
                hairline = surfaces.outline,
                allowsBlur = true,
            )
        KiyoriSurfaceTier.CARD ->
            KiyoriSurfaceSpec(
                fill = surfaces.card,
                fallbackFill = surfaces.card,
                hairline = surfaces.outline,
                allowsBlur = false,
            )
        KiyoriSurfaceTier.PILL ->
            KiyoriSurfaceSpec(
                fill = surfaces.popup,
                fallbackFill = surfaces.popup,
                hairline = surfaces.outline,
                allowsBlur = false,
            )
    }
}

@Composable
fun kiyoriSurfaceColors(): KiyoriSurfaceColors {
    val colors = resolveKiyoriSurfaceColors(MaterialTheme.colorScheme)
    return LocalKiyoriPopupContainerColor.current?.let { colors.copy(popup = it) } ?: colors
}

@Composable
fun kiyoriSurfaceTier(tier: KiyoriSurfaceTier): KiyoriSurfaceSpec =
    resolveKiyoriSurfaceTier(MaterialTheme.colorScheme, tier)

/** 对话宿主的所有嵌套弹窗共享画布色，不改写其他页面或用户的输入框配色。 */
val LocalKiyoriPopupContainerColor = compositionLocalOf<Color?> { null }
