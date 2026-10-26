package com.kiyori.data.anima

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.OutputStream
import kotlin.math.max

internal data class AnimaExportSize(val width: Int = 512, val height: Int = 512) {
    fun validate() {
        require(width in 64..4096 && height in 64..4096 && width.toLong() * height <= 16_777_216) { "ANIMA_EXPORT_SIZE_INVALID" }
    }
}

/** 明确的用户导出操作，居中裁切并缩放；不改变原图/生成参数，也不冒充高分辨率扩散。 */
internal object AnimaImageExport {
    fun originalSize(source: File): AnimaExportSize {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        require(bounds.outWidth == 512 && bounds.outHeight == 512 ||
            AnimaCanvases.harem.any { it.width == bounds.outWidth && it.height == bounds.outHeight }) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
        return AnimaExportSize(bounds.outWidth, bounds.outHeight)
    }

    fun write(source: File, output: OutputStream, size: AnimaExportSize) {
        size.validate()
        if (size == originalSize(source)) { source.inputStream().use { it.copyTo(output) }; return }
        val input = requireNotNull(BitmapFactory.decodeFile(source.absolutePath)) { "ANIMA_IMAGE_DECODE_FAILED" }
        try {
            val target = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            try {
                val scale = max(size.width / input.width.toFloat(), size.height / input.height.toFloat())
                val width = input.width * scale; val height = input.height * scale
                val left = (size.width - width) / 2f; val top = (size.height - height) / 2f
                Canvas(target).drawBitmap(input, null, RectF(left, top, left + width, top + height), Paint(Paint.FILTER_BITMAP_FLAG))
                check(target.compress(Bitmap.CompressFormat.PNG, 100, output)) { "ANIMA_PNG_ENCODING_FAILED" }
            } finally { target.recycle() }
        } finally { input.recycle() }
    }
}
