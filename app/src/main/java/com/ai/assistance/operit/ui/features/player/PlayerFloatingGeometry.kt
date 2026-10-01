package com.ai.assistance.operit.ui.features.player

import kotlin.math.min

/** 全部几何使用物理像素；安全区域由窗口宿主提供，不把手机尺寸写死在 UI。 */
internal data class PlayerFloatingBounds(val left: Float, val top: Float, val width: Float, val height: Float)
internal data class PlayerFloatingRect(val x: Float, val y: Float, val width: Float, val height: Float)

internal fun playerFloatingAspect(ratio: Double): Float =
    if (ratio.isFinite() && ratio > 0) ratio.toFloat().coerceIn(0.5f, 2.4f) else 16f / 9f

internal fun resolvePlayerFloatingRect(
    bounds: PlayerFloatingBounds,
    density: Float,
    aspect: Float,
    requestedWidth: Float? = null,
    fractionX: Float = 1f,
    fractionY: Float = 0.6f,
): PlayerFloatingRect {
    require(density.isFinite() && density > 0)
    require(bounds.width.isFinite() && bounds.width > 0 && bounds.height.isFinite() && bounds.height > 0)
    val ratio = playerFloatingAspect(aspect.toDouble())
    val tablet = min(bounds.width, bounds.height) / density >= 600f
    val maxWidth = min(min(bounds.width, (if (tablet) 640f else 380f) * density), bounds.height * 0.7f * ratio)
    val minWidth = min(maxOf(200f, 112f * ratio) * density, maxWidth)
    val initial = min(bounds.width * (if (tablet) 0.38f else 0.68f), (if (tablet) 420f else 320f) * density)
    val width = (requestedWidth?.takeIf { it.isFinite() } ?: initial).coerceIn(minWidth, maxWidth)
    val height = width / ratio
    return PlayerFloatingRect(
        bounds.left + (bounds.width - width) * fractionX.coerceIn(0f, 1f),
        bounds.top + (bounds.height - height) * fractionY.coerceIn(0f, 1f), width, height,
    )
}

internal fun movePlayerFloatingRect(rect: PlayerFloatingRect, bounds: PlayerFloatingBounds, dx: Float, dy: Float) =
    rect.copy(
        x = (rect.x + dx).coerceIn(bounds.left, bounds.left + (bounds.width - rect.width).coerceAtLeast(0f)),
        y = (rect.y + dy).coerceIn(bounds.top, bounds.top + (bounds.height - rect.height).coerceAtLeast(0f)),
    )
