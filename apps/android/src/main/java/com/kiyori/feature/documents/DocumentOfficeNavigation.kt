package com.kiyori.feature.documents

import kotlin.math.abs
import kotlin.math.roundToInt

/** 混合方向按中位纸宽适宽；一张横页不能缩小整本文档。 */
internal fun documentOfficeFitScale(width: Int, pages: List<DocumentOfficePageRectangle>): Double {
    require(width > 0 && pages.isNotEmpty())
    return width.toDouble() / pages.map { it.width }.sorted()[(pages.size - 1) / 2]
}

/** 所有纸张共享主流纸宽的中心线；原始 LOK 左边距只用于瓦片及选区转换。 */
internal fun documentOfficePageLeft(page: DocumentOfficePageRectangle, pages: List<DocumentOfficePageRectangle>): Double {
    val width = pages.map { it.width }.sorted()[(pages.size - 1) / 2]
    return documentOfficePageLeft(page, width)
}
internal fun documentOfficePageLeft(page: DocumentOfficePageRectangle, referenceWidth: Int): Double = (referenceWidth - page.width) / 2.0

/** 横向边界取纸框而非 LOK 画布；纸框外的边距不能成为可拖动区域。 */
internal fun DocumentOfficeViewport.paperBounded(width: Int, height: Int, canvasHeight: Int,
    pages: List<DocumentOfficePageRectangle>, resistVertical: Boolean = false,
    referenceWidth: Int = pages.map { it.width }.sorted()[(pages.size - 1) / 2]): DocumentOfficeViewport {
    require(pages.isNotEmpty())
    val paper = pages[documentOfficePageAt(top, pages)]
    val pageLeft = documentOfficePageLeft(paper, referenceWidth)
    val extent = width / scale
    val minLeft = if (extent >= paper.width) pageLeft - (extent - paper.width) / 2 else pageLeft
    val maxLeft = if (extent >= paper.width) minLeft else pageLeft + paper.width - extent
    val maxTop = (canvasHeight - height / scale).coerceAtLeast(0.0)
    val targetTop = top.coerceIn(0.0, maxTop)
    return copy(left = left.coerceIn(minLeft, maxLeft),
        top = if (resistVertical) documentOfficeResisted(top, targetTop, height.coerceAtLeast(1) / scale) else targetTop)
}

/** PPTX 使用统一幻灯片尺寸，累计坐标用 Double，不能把全书高度压入 Int。支持可选页间距以便呈现卡片式幻灯片排版。 */
internal class DocumentPresentationLayout(val width: Int, val height: Int, val count: Int, val gapTwips: Int = 0) {
    init { require(width > 0 && height > 0 && count > 0 && gapTwips >= 0) }
    val stride: Double get() = height.toDouble() + gapTwips.toDouble()
    val totalHeight: Double get() = height.toDouble() * count + gapTwips.toDouble() * (count - 1).coerceAtLeast(0)
    fun slideTop(part: Int): Double = part.coerceIn(0, count - 1).toDouble() * stride
    fun partAt(top: Double): Int = kotlin.math.floor(top / stride).toInt().coerceIn(0, count - 1)
    fun bounded(view: DocumentOfficeViewport, viewportWidth: Int, viewportHeight: Int): DocumentOfficeViewport =
        view.copy(left = view.left.coerceIn(0.0, (width - viewportWidth / view.scale).coerceAtLeast(0.0)),
            top = view.top.coerceIn(0.0, (totalHeight - viewportHeight / view.scale).coerceAtLeast(0.0)))

    fun requests(view: DocumentOfficeView, position: DocumentOfficeViewport, pixelWidth: Int, pixelHeight: Int,
        maxTiles: Int = 64, tilePixels: Int = 512): List<DocumentOfficeTileRequest> {
        require(maxTiles in 1..256)
        if (pixelWidth <= 0 || pixelHeight <= 0) return emptyList()
        val bottom = (position.top + pixelHeight / position.scale).coerceAtMost(totalHeight)
        if (bottom <= 0 || position.top >= totalHeight) return emptyList()
        val grid = DocumentOfficeTileGrid(width, height, tilePixels, position.scale)
        return buildList {
            for (part in partAt(position.top)..partAt(Math.nextDown(bottom))) {
                if (size == maxTiles) break
                val startY = slideTop(part)
                val localTop = (position.top - startY).coerceAtLeast(0.0)
                val localBottom = (bottom - startY).coerceAtMost(height.toDouble())
                if (localBottom <= localTop) continue
                addAll(grid.requests(view.generation, view.renderRevision, part,
                    kotlin.math.floor(position.left).toInt().coerceAtLeast(0), kotlin.math.floor(localTop).toInt(),
                    kotlin.math.ceil(pixelWidth / position.scale).toInt().coerceAtLeast(1),
                    kotlin.math.ceil(localBottom - kotlin.math.floor(localTop)).toInt().coerceAtLeast(1), maxTiles - size))
            }
        }
    }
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
