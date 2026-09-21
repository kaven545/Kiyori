package com.ai.assistance.operit.ui.features.documents

internal data class DocumentPageTransform(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

/** 位移基于适页后的纸张边缘；图片外的留白不能成为允许继续拖动的内容。 */
internal data class DocumentPageViewport(val width: Float, val height: Float, val pageWidth: Float, val pageHeight: Float) {
    init {
        require(listOf(width, height, pageWidth, pageHeight).all { it.isFinite() && it in 1f..Int.MAX_VALUE.toFloat() })
    }

    fun constrain(value: DocumentPageTransform): DocumentPageTransform {
        require(value.scale.isFinite() && value.x.isFinite() && value.y.isFinite())
        val scale = value.scale.coerceIn(1f, 5f)
        if (scale == 1f) return DocumentPageTransform()
        val fit = minOf(width / pageWidth, height / pageHeight)
        val limitX = ((pageWidth * fit * scale - width) / 2f).coerceAtLeast(0f)
        val limitY = ((pageHeight * fit * scale - height) / 2f).coerceAtLeast(0f)
        return DocumentPageTransform(scale, value.x.coerceIn(-limitX, limitX), value.y.coerceIn(-limitY, limitY))
    }

    fun atTop(value: DocumentPageTransform): Boolean {
        val fit = minOf(width / pageWidth, height / pageHeight)
        val limit = ((pageHeight * fit * value.scale - height) / 2f).coerceAtLeast(0f)
        return value.scale == 1f || value.y >= limit
    }

    fun gesture(current: DocumentPageTransform, centroidX: Float, centroidY: Float, panX: Float, panY: Float, zoom: Float): DocumentPageTransform {
        require(listOf(centroidX, centroidY, panX, panY, zoom).all { it.isFinite() } && zoom >= 0f)
        val old = constrain(current)
        val scale = (old.scale * zoom).coerceIn(1f, 5f)
        val ratio = scale / old.scale
        // 先把缩放中心换算为相对视口中心的坐标，保持其下方的纸张位置，再约束纸张边缘。
        return constrain(DocumentPageTransform(scale,
            old.x * ratio + (centroidX - width / 2f) * (1f - ratio) + panX,
            old.y * ratio + (centroidY - height / 2f) * (1f - ratio) + panY))
    }
}
