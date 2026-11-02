package com.kiyori.runtime.imagegeneration

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.ColorUtils
import java.io.ByteArrayOutputStream

/** 可选观感调整，绝不改写引擎PNG；调用方将结果另存并关联原始作品。 */
internal object LocalImageColorCorrection {
    fun apply(png: ByteArray, level: Int, cancelled: () -> Boolean): ByteArray {
        require(level in 1..3) { "ANIMA_LOCAL_PARAMETERS_INVALID" }
        val source = requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size)) { "ANIMA_PNG_INVALID" }
        var result: Bitmap? = null
        try {
            require(source.width in 128..2048 && source.height in 128..2048) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
            val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            result = output
            val row = IntArray(source.width)
            val lab = DoubleArray(3)
            val amount = doubleArrayOf(0.0, 0.5, 1.0, 1.5)[level]
            val angle = Math.toRadians(4.0 * amount)
            val cosine = kotlin.math.cos(angle); val sine = kotlin.math.sin(angle)
            for (y in 0 until source.height) {
                if (cancelled()) throw java.util.concurrent.CancellationException("ANIMA_OPERATION_CANCELLED")
                source.getPixels(row, 0, source.width, 0, y, source.width, 1)
                for (x in row.indices) {
                    ColorUtils.colorToLAB(row[x], lab)
                    // 平滑压低暗部，保持L=100白位；色度独立于明度缩放，避免RGB直接相乘偏色。
                    val lightness = (lab[0] - 2.0 * amount * (1.0 - lab[0] / 100.0)).coerceIn(0.0, 100.0)
                    val chroma = 1.0 + 0.06 * amount
                    row[x] = ColorUtils.LABToColor(lightness, (lab[1] * cosine - lab[2] * sine) * chroma,
                        (lab[1] * sine + lab[2] * cosine) * chroma)
                }
                output.setPixels(row, 0, source.width, 0, y, source.width, 1)
            }
            return ByteArrayOutputStream().use { stream ->
                check(output.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "ANIMA_PNG_ENCODING_FAILED" }
                stream.toByteArray()
            }
        } finally { result?.recycle(); source.recycle() }
    }
}
