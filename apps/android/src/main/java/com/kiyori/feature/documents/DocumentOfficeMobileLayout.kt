package com.kiyori.feature.documents

import kotlin.math.roundToInt

/** 逻辑排版尺寸以 twip 表达，不随临时瓦片分辨率变化。原生同样校验边界。 */
internal data class DocumentOfficeMobileViewport(val widthTwips: Int, val heightTwips: Int) {
    init { require(widthTwips in 1920..86400 && heightTwips in 960..86400) }
    fun arguments(): Map<String, DocumentOfficeArgument> = mapOf(
        "WidthTwips" to DocumentOfficeArgument.IntegerNumber(widthTwips),
        "HeightTwips" to DocumentOfficeArgument.IntegerNumber(heightTwips),
    )
}

internal data class DocumentOfficeLayoutState(val identity: String, val generation: Long,
    val viewport: DocumentOfficeMobileViewport?)

/** 96 dpi 下 1 CSS px = 15 twip；字体倍率通过逻辑视口换算，正文及字体属性不改变。 */
internal fun documentOfficeMobileViewport(widthPx: Int, heightPx: Int, density: Float,
    fontScale: Float): DocumentOfficeMobileViewport? {
    if (widthPx <= 0 || heightPx <= 0 || !density.isFinite() || density <= 0 || !fontScale.isFinite() || fontScale <= 0) return null
    val width = widthPx.toDouble() * 15 / density / fontScale
    val height = heightPx.toDouble() * 15 / density / fontScale
    if (width !in 1920.0..86400.0 || height !in 960.0..86400.0) return null
    return DocumentOfficeMobileViewport(width.roundToInt(), height.roundToInt())
}

/**
 * 计算手机流式版式（BrowseView）的默认适应屏幕缩放比例：
 * 始终以实际返回纸宽 [paperWidthTwips] 与逻辑字号比例两者中的较小值（或贴合纸宽比例）为准，
 * 确保即使文档包含宽表格、宽图片或流式页边距，也能严丝合缝适应屏幕宽度而不横向溢出。
 */
internal fun documentOfficeMobileFitScale(
    contentWidthPx: Int,
    paperWidthTwips: Int,
    density: Float,
    fontScale: Float,
): Double {
    val safeWidth = contentWidthPx.coerceAtLeast(1).toDouble()
    val safePaper = paperWidthTwips.coerceAtLeast(1).toDouble()
    val fitPaperScale = safeWidth / safePaper
    val logicalScale = if (density.isFinite() && density > 0 && fontScale.isFinite() && fontScale > 0) {
        density.toDouble() * fontScale.toDouble() / 15.0
    } else fitPaperScale
    // 流式纸宽接近逻辑视口时精确按纸宽贴满，避免边缘出现微像素裁切或灰缝；遇到宽表格/宽图时按纸宽收敛防溢出。
    return if (fitPaperScale <= logicalScale * 1.08) fitPaperScale else logicalScale
}
