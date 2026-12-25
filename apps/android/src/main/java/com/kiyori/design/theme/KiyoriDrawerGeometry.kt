package com.kiyori.design.theme



/**
 * AI、会话历史、文件存储与音乐侧抽屉共用宽度几何：
 * - 紧凑屏（<600dp）按 75% 视口宽度平滑增长并钳位至 320dp，彻底消除 599dp→600dp 处 449dp→320dp 突变；
 * - 中屏（600–839dp）固定 320dp，宽屏（≥840dp）固定 360dp，始终保留 ≥56dp 遮罩点击退出区；
 * - 折叠屏存在竖向分隔铰链时，自动钳位至铰链左侧。
 */
fun calculateKiyoriDrawerWidthDp(windowWidthDp: Float, separatingFoldLeftDp: Float? = null): Float {
    require(windowWidthDp > 0f) { "windowWidthDp must be positive" }
    val baseWidth = when {
        windowWidthDp < 600f -> minOf(windowWidthDp * 0.75f, 320f)
        windowWidthDp < 840f -> 320f
        else -> 360f
    }
    val gutterCapped = if (windowWidthDp >= 224f) minOf(baseWidth, windowWidthDp - 56f) else baseWidth
    return separatingFoldLeftDp?.takeIf { it > 0f }?.let { minOf(gutterCapped, it) } ?: gutterCapped
}
