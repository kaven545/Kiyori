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
    val rim: Color = Color.Transparent,
)

/**
 * 统一的主题明暗极性判定：使用 [ColorScheme.surface] 而非 [ColorScheme.background]，
 * 避免自定义深色画布、壁纸或品红防漏色测试背景导致 Mist 玻璃层与普通表面层级极性不同步。
 */
internal fun resolveKiyoriIsDarkSurface(scheme: ColorScheme): Boolean =
    scheme.surface.luminance() < 0.5f

/**
 * 晨雾玻璃（Mist Glass）页面大气层与玻璃边线色阶（严格对齐 dsh-Go DshSurfaces.light / dark）：
 * 浅色采用竖向晨雾蓝渐变（#EBF1FE → #F6F7FC）+ 右上 42% 雾蓝光晕 + 左下 38% 暮紫光晕
 * + 62% 白玻璃卡片 / 70% 悬浮控件 / 82% 弹层 / 55% 胶囊；
 * 深色采用深海石板渐变（#1D222C → #1B1C23）+ 28%/24% 双光晕
 * + 5% 白玻璃卡片 / 72% 烟灰悬浮控件 / 86% 深底弹层 / 6% 胶囊。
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
    val cardFallbackFill: Color = cardFill,
    val chromeFallbackFill: Color = chromeFill,
    val chromeRim: Color = cardRim,
    val sheetFill: Color = chromeFill,
    val sheetFallbackFill: Color = chromeFallbackFill,
    val sheetHairline: Color = chromeHairline,
    val sheetRim: Color = cardRim,
    val pillFill: Color = cardFill,
    val pillFallbackFill: Color = cardFallbackFill,
    val pillHairline: Color = cardHairline,
    val pillRim: Color = cardRim,
)

internal fun resolveKiyoriMistBackdropColors(isDark: Boolean): KiyoriMistBackdropColors =
    if (isDark) {
        val smoke = Color(0xFF292E39)
        val sheetDark = Color(0xFF232730)
        KiyoriMistBackdropColors(
            backdropTop = Color(0xFF1D222C),
            backdropBottom = Color(0xFF1B1C23),
            glowPrimary = Color(0xFF51679D).copy(alpha = 0.28f),
            glowSecondary = Color(0xFF514765).copy(alpha = 0.24f),
            cardFill = Color.White.copy(alpha = 0.05f),
            cardFallbackFill = Color.White.copy(alpha = 0.06f),
            cardHairline = Color.White.copy(alpha = 0.07f),
            cardRim = Color.White.copy(alpha = 0.06f),
            chromeFill = smoke.copy(alpha = 0.72f),
            chromeFallbackFill = smoke.copy(alpha = 0.97f),
            chromeHairline = Color.White.copy(alpha = 0.09f),
            chromeRim = Color.White.copy(alpha = 0.12f),
            chromeShadow = Color(0xFF03060D).copy(alpha = 0.35f),
            sheetFill = sheetDark.copy(alpha = 0.86f),
            sheetFallbackFill = sheetDark,
            sheetHairline = Color.White.copy(alpha = 0.08f),
            sheetRim = Color.White.copy(alpha = 0.10f),
            pillFill = Color.White.copy(alpha = 0.06f),
            pillFallbackFill = Color.White.copy(alpha = 0.07f),
            pillHairline = Color.White.copy(alpha = 0.08f),
            pillRim = Color.White.copy(alpha = 0.08f),
            rowDivider = Color.White.copy(alpha = 0.07f),
            sunkenFill = Color.White.copy(alpha = 0.07f),
        )
    } else {
        val ink = Color(0xFF0B152D)
        val mistLow = Color(0xFFF6F9FE)
        val mistLowest = Color(0xFFFBFCFF)
        KiyoriMistBackdropColors(
            backdropTop = Color(0xFFEBF1FE),
            backdropBottom = Color(0xFFF6F7FC),
            glowPrimary = Color(0xFFABC3FC).copy(alpha = 0.42f),
            glowSecondary = Color(0xFFD5CBEB).copy(alpha = 0.38f),
            cardFill = Color.White.copy(alpha = 0.62f),
            cardFallbackFill = Color.White.copy(alpha = 0.72f),
            cardHairline = ink.copy(alpha = 0.06f),
            cardRim = Color.White.copy(alpha = 0.70f),
            chromeFill = Color.White.copy(alpha = 0.70f),
            chromeFallbackFill = mistLowest.copy(alpha = 0.96f),
            chromeHairline = ink.copy(alpha = 0.08f),
            chromeRim = Color.White.copy(alpha = 0.85f),
            chromeShadow = ink.copy(alpha = 0.08f),
            sheetFill = mistLow.copy(alpha = 0.82f),
            sheetFallbackFill = mistLow,
            sheetHairline = ink.copy(alpha = 0.07f),
            sheetRim = Color.White.copy(alpha = 0.90f),
            pillFill = Color.White.copy(alpha = 0.55f),
            pillFallbackFill = Color.White.copy(alpha = 0.66f),
            pillHairline = ink.copy(alpha = 0.07f),
            pillRim = Color.White.copy(alpha = 0.75f),
            rowDivider = ink.copy(alpha = 0.06f),
            sunkenFill = Color(0xFF1E232E).copy(alpha = 0.05f),
        )
    }

@Composable
fun kiyoriMistBackdropColors(): KiyoriMistBackdropColors =
    resolveKiyoriMistBackdropColors(resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme))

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
    const val darkModalScrimAlpha = 0.48f
    const val popupScrimAlpha = 0.16f

    fun modalScrimAlphaFor(isDark: Boolean): Float =
        if (isDark) darkModalScrimAlpha else modalScrimAlpha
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

internal fun resolveKiyoriSurfaceColors(scheme: ColorScheme): KiyoriSurfaceColors {
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    return KiyoriSurfaceColors(
        // 分组页与内容画布分离。深色卡片仍应比画布亮，不能反用浅色的明暗层次。
        groupedPage = if (isDark) scheme.background else scheme.surfaceContainer,
        card = scheme.surfaceContainerLow,
        popup = scheme.surfaceContainerHigh,
        // 拉柄与正文使用同一表面，避免正文单独使用 surface 时形成横向色带。
        sheet = scheme.surface,
        outline = scheme.outlineVariant,
        modalScrim = scheme.scrim.copy(alpha = KiyoriSurfaceTokens.modalScrimAlphaFor(isDark)),
    )
}

internal fun resolveKiyoriSurfaceTier(
    scheme: ColorScheme,
    tier: KiyoriSurfaceTier,
): KiyoriSurfaceSpec {
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val mist = resolveKiyoriMistBackdropColors(isDark)
    return when (tier) {
        KiyoriSurfaceTier.CHROME ->
            KiyoriSurfaceSpec(
                fill = mist.chromeFill,
                fallbackFill = mist.chromeFallbackFill,
                hairline = mist.chromeHairline,
                allowsBlur = true,
                rim = mist.chromeRim,
            )
        KiyoriSurfaceTier.SHEET ->
            KiyoriSurfaceSpec(
                fill = mist.sheetFill,
                fallbackFill = mist.sheetFallbackFill,
                hairline = mist.sheetHairline,
                allowsBlur = true,
                rim = mist.sheetRim,
            )
        KiyoriSurfaceTier.CARD ->
            KiyoriSurfaceSpec(
                fill = mist.cardFill,
                fallbackFill = mist.cardFallbackFill,
                hairline = mist.cardHairline,
                allowsBlur = false,
                rim = mist.cardRim,
            )
        KiyoriSurfaceTier.PILL ->
            KiyoriSurfaceSpec(
                fill = mist.pillFill,
                fallbackFill = mist.pillFallbackFill,
                hairline = mist.pillHairline,
                allowsBlur = false,
                rim = mist.pillRim,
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
