package com.kiyori.feature.files.models

import kotlin.math.max
import kotlin.math.min

/** 最大二次幂采样仍须覆盖目标像素；预览和放大区域使用相同采样网格。 */
internal fun imageSampleSize(scale: Float): Int {
    require(scale.isFinite() && scale > 0f)
    var sample = 1
    while (sample <= Int.MAX_VALUE / 2 && sample * 2f * scale <= 1f) sample *= 2
    return sample
}

/** 所有坐标都使用方向校正后的原图像素，1f 表示一个源像素对应一个屏幕像素。 */
internal class ImageViewport {
    var imageWidth = 0f; private set
    var imageHeight = 0f; private set
    var width = 0f; private set
    var height = 0f; private set
    var scale = 1f; private set
    var x = 0f; private set
    var y = 0f; private set
    val fit get() = if (imageWidth > 0 && imageHeight > 0 && width > 0 && height > 0)
        min(width / imageWidth, height / imageHeight) else 1f
    val fitted get() = scale <= fit * 1.001f
    fun setImage(w: Int, h: Int) { imageWidth = w.toFloat(); imageHeight = h.toFloat(); reset() }
    fun resize(w: Int, h: Int) { width = w.toFloat(); height = h.toFloat(); reset() }
    fun reset() { scale = fit; x = (width - imageWidth * scale) / 2; y = (height - imageHeight * scale) / 2 }
    fun transform(factor: Float, focusX: Float, focusY: Float, dx: Float = 0f, dy: Float = 0f) {
        val next = (scale * factor).coerceIn(fit, max(8f, fit))
        x = focusX - (focusX - x) * next / scale + dx
        y = focusY - (focusY - y) * next / scale + dy
        scale = next
        clamp()
    }
    fun doubleTap(px: Float, py: Float) {
        if (!fitted) reset() else transform(max(1f, fit * 2.5f) / scale, px, py)
    }
    private fun clamp() {
        val w = imageWidth * scale; val h = imageHeight * scale
        x = if (w <= width) (width - w) / 2 else x.coerceIn(width - w, 0f)
        y = if (h <= height) (height - h) / 2 else y.coerceIn(height - h, 0f)
    }
}
