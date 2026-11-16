package com.kiyori.runtime.tools.builtin.standard

internal fun nativeTapCoordinates(
    viewportX: Double,
    viewportY: Double,
    viewportWidth: Double,
    viewportHeight: Double,
    viewWidth: Int,
    viewHeight: Int
): Pair<Float, Float> {
    require(
        viewportWidth.isFinite() && viewportWidth > 0.0 &&
        viewportHeight.isFinite() && viewportHeight > 0.0
    ) { "invalid_css_viewport" }
    require(viewWidth > 0 && viewHeight > 0) { "unmeasured_webview" }
    require(
        viewportX.isFinite() && viewportY.isFinite() &&
        viewportX >= 0.0 && viewportX < viewportWidth &&
        viewportY >= 0.0 && viewportY < viewportHeight
    ) { "tap_outside_css_viewport" }
    val cssToViewScale = viewWidth.toDouble() / viewportWidth
    val x = (viewportX * cssToViewScale).toFloat()
    val y = (viewportY * cssToViewScale).toFloat()
    require(
        x.isFinite() && y.isFinite() &&
        x >= 0f && x < viewWidth && y >= 0f && y < viewHeight
    ) { "tap_outside_webview" }
    return x to y
}
