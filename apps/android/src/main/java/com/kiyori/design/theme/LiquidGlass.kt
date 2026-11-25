package com.kiyori.design.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }

private const val LiquidGlassMinApi = Build.VERSION_CODES.TIRAMISU

fun isLiquidGlassSupported(): Boolean = Build.VERSION.SDK_INT >= LiquidGlassMinApi

@Composable
fun Modifier.liquidGlass(
    enabled: Boolean,
    shape: CornerBasedShape = RoundedCornerShape(0.dp),
    containerColor: Color,
    shadowElevation: Dp = 14.dp,
    borderWidth: Dp = 1.dp,
    blurRadius: Dp = 10.dp,
    overlayAlphaBoost: Float = 0f,
    enableLens: Boolean = true,
): Modifier {
    if (!enabled) {
        return this
    }

    val backdrop = if (isLiquidGlassSupported()) LocalLiquidGlassBackdrop.current else null
    val isLightGlass = containerColor.luminance() >= 0.5f
    if (backdrop == null) {
        val fallbackBorderColor =
            if (isLightGlass) {
                Color.White.copy(alpha = 0.28f)
            } else {
                Color.White.copy(alpha = 0.16f)
            }
        val fallbackShadow = shadowElevation.coerceAtLeast(10.dp)
        val baseFallbackAlpha = if (isLightGlass) 0.16f else 0.24f
        val fallbackSurfaceTint =
            containerColor.copy(alpha = (baseFallbackAlpha + overlayAlphaBoost).coerceIn(0f, 0.56f))
        val fallbackGlossTop =
            if (isLightGlass) {
                Color.White.copy(alpha = 0.16f)
            } else {
                Color.White.copy(alpha = 0.08f)
            }
        val fallbackGlossBottom =
            if (isLightGlass) {
                Color.White.copy(alpha = 0.04f)
            } else {
                Color.White.copy(alpha = 0.02f)
            }

        return this
            .shadow(
                elevation = fallbackShadow,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isLightGlass) 0.10f else 0.18f),
                spotColor = Color.Black.copy(alpha = if (isLightGlass) 0.10f else 0.18f),
            )
            .border(width = borderWidth.coerceAtLeast(0.6.dp), color = fallbackBorderColor, shape = shape)
            .background(color = fallbackSurfaceTint, shape = shape)
            .drawWithCache {
                // 按形状轮廓绘制光泽，避免圆角气泡或浮层输入框在软件截图/低版本回退下出现直角高光溢出。
                val outline = shape.createOutline(size, layoutDirection, this)
                val sheenBrush = Brush.verticalGradient(listOf(fallbackGlossTop, fallbackGlossBottom))
                onDrawWithContent {
                    drawContent()
                    drawOutline(outline = outline, brush = sheenBrush)
                }
            }
    }
    val baseTintAlpha = if (isLightGlass) 0.16f else 0.23f
    val surfaceTint =
        containerColor.copy(alpha = (baseTintAlpha + overlayAlphaBoost).coerceIn(0f, 0.48f))
    val edgeWidth = borderWidth.coerceAtLeast(0.2.dp)
    val shadowRadius = shadowElevation.coerceAtLeast(12.dp)
    val shadowColor =
        if (isLightGlass) {
            Color.Black.copy(alpha = 0.10f)
        } else {
            Color.Black.copy(alpha = 0.18f)
        }

    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            val effectiveBlurPx = blurRadius.toPx().coerceAtLeast(0f)
            if (effectiveBlurPx > 0f) {
                blur(effectiveBlurPx)
            }
            val minDimension = size.minDimension
            if (enableLens && minDimension > 2f) {
                // 限制折射高度不超过短边一半，防止极矮或动画过渡中的容器传入退化参数给 AGSL 透镜着色器。
                val effectiveRefractionHeight = 12.dp.toPx().coerceAtMost(minDimension * 0.45f)
                val effectiveRefractionAmount = 18.dp.toPx().coerceAtMost(minDimension * 0.5f)
                if (effectiveRefractionHeight > 0.5f && effectiveRefractionAmount > 0.5f) {
                    lens(
                        refractionHeight = effectiveRefractionHeight,
                        refractionAmount = effectiveRefractionAmount,
                        chromaticAberration = true,
                    )
                }
            }
        },
        highlight = {
            Highlight(
                width = edgeWidth,
                blurRadius = edgeWidth * 2.4f,
                alpha = if (isLightGlass) 0.62f else 0.50f,
            )
        },
        shadow = {
            Shadow(
                radius = shadowRadius,
                color = shadowColor,
            )
        },
        onDrawSurface = {
            drawRect(surfaceTint)
        },
    )
}
