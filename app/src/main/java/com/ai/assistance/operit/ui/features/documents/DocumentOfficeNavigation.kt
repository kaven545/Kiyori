package com.ai.assistance.operit.ui.features.documents

import kotlin.math.abs
import kotlin.math.roundToInt

/** Writer 画布含边框；整页宽必须取真实纸张，混合纸张以最宽页为基准。 */
internal fun documentOfficeFitScale(width: Int, pages: List<DocumentOfficePageRectangle>): Double {
    require(width > 0 && pages.isNotEmpty())
    return width.toDouble() / pages.maxOf { it.width }
}

/** 页间隙归前一页；首尾留白归首末页。页码完全派生自视口顶部。 */
internal fun documentOfficePageAt(top: Double, pages: List<DocumentOfficePageRectangle>): Int {
    require(top.isFinite() && pages.isNotEmpty())
    return pages.indexOfLast { top >= it.top }.coerceAtLeast(0)
}

internal fun documentOfficePageFromFraction(fraction: Float, count: Int): Int {
    require(fraction.isFinite() && count > 0)
    return (fraction.coerceIn(0f, 1f) * (count - 1)).roundToInt()
}

internal fun documentOfficeScrollFraction(top: Double, maximum: Double): Float {
    require(top.isFinite() && maximum.isFinite() && maximum >= 0)
    return if (maximum == 0.0) 0f else (top / maximum).coerceIn(0.0, 1.0).toFloat()
}

internal fun documentOfficeScrollTop(fraction: Float, maximum: Double): Double {
    require(fraction.isFinite() && maximum.isFinite() && maximum >= 0)
    return fraction.coerceIn(0f, 1f) * maximum
}

/** 橡皮筋位移有界于半个视口。输入是未阻尼坐标，不能把上帧输出重复阻尼。 */
internal fun documentOfficeResisted(value: Double, bound: Double, extent: Double): Double {
    require(value.isFinite() && bound.isFinite() && extent.isFinite() && extent > 0)
    val distance = value - bound
    val limit = extent / 2
    return bound + distance / (1 + abs(distance) / limit) * .5
}

internal fun DocumentOfficeViewport.resisted(width: Int, height: Int, canvasWidth: Int, canvasHeight: Int): DocumentOfficeViewport {
    val target = bounded(width, height, canvasWidth, canvasHeight)
    return copy(left = documentOfficeResisted(left, target.left, width.coerceAtLeast(1) / scale),
        top = documentOfficeResisted(top, target.top, height.coerceAtLeast(1) / scale))
}

/** 动画只提供时间比例；插值规则和端点保持在 JVM 可测试的坐标层。 */
internal fun documentOfficeRebound(from: DocumentOfficeViewport, to: DocumentOfficeViewport, fraction: Float): DocumentOfficeViewport {
    require(fraction.isFinite())
    val t = fraction.coerceIn(0f, 1f).toDouble()
    return DocumentOfficeViewport(from.scale + (to.scale - from.scale) * t,
        from.left + (to.left - from.left) * t, from.top + (to.top - from.top) * t)
}
