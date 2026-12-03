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
