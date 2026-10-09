package com.kiyori.feature.scanner

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.common.HybridBinarizer
import java.nio.ByteBuffer

internal data class CodeScannerResult(val text: String, val format: String)

/** CameraX 的 Y 平面可能按行补齐，也可能带 pixel stride；不能把 buffer 当作连续像素。 */
internal fun copyScannerLuminance(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): ByteArray {
    require(width > 0 && height > 0 && rowStride >= (width - 1) * pixelStride + 1 && pixelStride > 0)
    val source = buffer.duplicate()
    val start = source.position()
    require(start.toLong() + (height - 1L) * rowStride + (width - 1L) * pixelStride < source.limit())
    return ByteArray(width * height).also { pixels ->
        for (y in 0 until height) for (x in 0 until width) {
            pixels[y * width + x] = source.get(start + y * rowStride + x * pixelStride)
        }
    }
}

internal fun decodeScannerLuminance(data: ByteArray, width: Int, height: Int): CodeScannerResult? {
    val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
    decodeScannerSource(source)?.let { return it }
    // 一维码对条纹方向敏感；二维码本身已支持旋转，第二方向保证横竖屏条码都能识别。
    val rotated = ByteArray(data.size)
    for (y in 0 until height) for (x in 0 until width) rotated[x * height + height - y - 1] = data[y * width + x]
    return decodeScannerSource(PlanarYUVLuminanceSource(rotated, height, width, 0, 0, height, width, false))
}

private fun decodeScannerSource(source: com.google.zxing.LuminanceSource): CodeScannerResult? {
    val reader = MultiFormatReader()
    val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")
    for (candidate in listOf(source, source.invert())) {
        try {
            val result: Result = reader.decode(BinaryBitmap(HybridBinarizer(candidate)), hints)
            val text = result.text?.takeIf { it.isNotBlank() } ?: continue
            return CodeScannerResult(text, result.barcodeFormat.name)
        } catch (_: ReaderException) {
            // 没有条码是正常帧；不记录帧或识别正文。
        } finally { reader.reset() }
    }
    return null
}

internal fun decodeScannerImage(context: Context, uri: Uri): CodeScannerResult? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image" }
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 2048) inSampleSize *= 2
    }
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: error("Cannot decode image")
    try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        decodeScannerSource(source)?.let { return it }
        return decodeScannerLuminance(source.matrix, source.width, source.height)
    } finally { bitmap.recycle() }
}
