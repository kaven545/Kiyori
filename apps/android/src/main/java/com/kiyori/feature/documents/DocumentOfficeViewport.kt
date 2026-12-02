package com.kiyori.feature.documents



/** 仅为呈现坐标，不持有正文或引擎修订。使用 Double 保留大型 Calc 画布的定位精度。 */
internal data class DocumentOfficeViewport(val scale: Double, val left: Double = 0.0, val top: Double = 0.0) {
    init { require(scale.isFinite() && scale > 0 && left.isFinite() && top.isFinite()) }

    fun bounded(width: Int, height: Int, canvasWidth: Int, canvasHeight: Int, sheet: DocumentSheetGeometry? = null): DocumentOfficeViewport {
        val bounds = sheet?.let { documentSheetBounds(it, width, height, scale) }
        return copy(left = left.coerceIn(0.0, bounds?.maximumLeft ?: (canvasWidth - width / scale).coerceAtLeast(0.0)),
            top = top.coerceIn(0.0, bounds?.maximumTop ?: (canvasHeight - height / scale).coerceAtLeast(0.0)))
    }

    fun transform(factor: Double, panX: Double, panY: Double, focusX: Double, focusY: Double,
        minimumScale: Double, maximumScale: Double): DocumentOfficeViewport {
        require(listOf(factor, panX, panY, focusX, focusY, minimumScale, maximumScale).all { it.isFinite() })
        require(factor > 0 && minimumScale > 0 && maximumScale >= minimumScale)
        val next = (scale * factor).coerceIn(minimumScale, maximumScale)
        return DocumentOfficeViewport(next, left + focusX / scale - (focusX + panX) / next,
            top + focusY / scale - (focusY + panY) / next)
    }

    fun selectionRequest(view: DocumentOfficeView, edge: DocumentOfficeSelectionEdge,
        screenX: Double, screenY: Double): DocumentOfficeSelectionRequest? {
        if (!screenX.isFinite() || !screenY.isFinite() || screenX < 0 || screenY < 0) return null
        val displayX = left + screenX / scale
        val y = top + screenY / scale
        val x = if (view.geometry.descriptor.type == DocumentOfficeType.WRITER) {
            val pages = view.geometry.pages
            if (pages.isEmpty()) return null
            val page = pages.getOrNull(documentOfficePageAt(y, pages)) ?: return null
            if (y < page.top || y >= page.top.toDouble() + page.height) return null
            val offset = displayX - documentOfficePageLeft(page, view.geometry.paperWidth)
            if (offset < 0 || offset >= page.width) return null
            page.left + offset
        } else displayX
        if (x < 0 || y < 0 || x >= view.geometry.widthTwips || y >= view.geometry.heightTwips) return null
        return DocumentOfficeSelectionRequest(view.generation, view.renderRevision, edge, x.toInt(), y.toInt())
    }
}

/**
 * LOK Cairo 瓦片是预乘 alpha；Android copyPixelsFromBuffer 接受 RGBA 原始字节。
 * 只交换 BGRA 的红蓝通道，不经 setPixels 再次预乘而使透明对象变暗。
 */
internal fun DocumentOfficeTile.androidRgba(): ByteArray = pixels.copyOf().also { result ->
    if (pixelFormat == DocumentOfficePixelFormat.BGRA8888) {
        swapBgraToRgbaInPlace(result)
    }
}

internal fun swapBgraToRgbaInPlace(bytes: ByteArray) {
    var index = 0
    val limit = bytes.size - 3
    while (index <= limit) {
        val blue = bytes[index]
        bytes[index] = bytes[index + 2]
        bytes[index + 2] = blue
        index += 4
    }
}

/**
 * 将引擎返回的独占瓦片直接写入 Android ARGB_8888 Bitmap。
 * 复用本次调用独占的像素缓冲区进行原地通道交换，避免为整页大图产生二次 6–12 MiB 拷贝。
 */
internal fun DocumentOfficeTile.toAndroidBitmap(): android.graphics.Bitmap {
    if (pixelFormat == DocumentOfficePixelFormat.BGRA8888) {
        swapBgraToRgbaInPlace(pixels)
    }
    return androidx.core.graphics.createBitmap(
        request.pixelWidth,
        request.pixelHeight,
        android.graphics.Bitmap.Config.ARGB_8888,
    ).apply {
        copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(pixels))
    }
}
