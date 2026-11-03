package com.kiyori.data.imageprocessing

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID
import java.util.concurrent.CancellationException

internal data class WorkbenchImage(val id: String, val file: File, val name: String, val size: ImageSize, val bytes: Long)
internal data class ImageProduct(val file: File, val size: ImageSize, val format: ImageOutputFormat, val sourceBytes: Long, val label: String)

/** 只写本次会话副本；所有 SAF/相册输出都在成功写完后才发布。 */
internal class ImageFiles(private val context: Context, val root: File, private val cancelled: () -> Boolean) {
    fun checkCancelled() { if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("已取消") }
    fun import(uri: Uri): WorkbenchImage {
        require(uri.scheme == "content") { "请选择系统文件选择器中的图片。" }
        val id = UUID.randomUUID().toString()
        val output = File(root, "$id.input")
        try {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }?.take(120) ?: "图片"
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取所选图片。" }
                output.outputStream().use { target ->
                    val buffer = ByteArray(128 * 1024); var total = 0L
                    while (true) { checkCancelled(); val count = input.read(buffer); if (count < 0) break
                        total += count; require(total <= 200L * 1024 * 1024) { "单张图片不能超过 200 MiB。" }; target.write(buffer, 0, count) }
                }
            }
            val size = dimensions(output).checked(128_000_000)
            return WorkbenchImage(id, output, name, size, output.length())
        } catch (failure: Throwable) { output.delete(); throw failure }
    }

    fun dimensions(file: File): ImageSize {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "无法解码此图片，请选择有效的 JPEG、PNG、WebP 或设备支持的静态图片。" }
        val rotated = orientation(file) in 5..8
        return if (rotated) ImageSize(options.outHeight, options.outWidth) else ImageSize(options.outWidth, options.outHeight)
    }

    private fun orientation(file: File): Int = ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

    fun decode(file: File, target: ImageSize): Bitmap {
        checkCancelled(); target.checked()
        memory(target.pixels * 12)
        // 先按目标采样，再校正 EXIF 和精确缩放；所有支持系统共用同一像素与内存约束。
        val original = dimensions(file)
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            while (original.width / (inSampleSize.coerceAtLeast(1) * 2) >= target.width && original.height / (inSampleSize.coerceAtLeast(1) * 2) >= target.height)
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
        }
        memory(original.pixels / opts.inSampleSize.coerceAtLeast(1).let { it.toLong() * it } * 12)
        val decoded = requireNotNull(BitmapFactory.decodeFile(file.absolutePath, opts)) { "图片解码失败。" }
        var current = decoded
        try {
            val matrix = Matrix().apply { when (orientation(file)) {
                2 -> setScale(-1f, 1f); 3 -> setRotate(180f); 4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }; 6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }; 8 -> setRotate(-90f)
            } }
            val oriented = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (oriented !== current) { current.recycle(); current = oriented }
            checkCancelled()
            val scaled = Bitmap.createScaledBitmap(current, target.width, target.height, true)
            if (scaled !== current) current.recycle()
            return scaled
        } catch (failure: Throwable) { if (!current.isRecycled) current.recycle(); throw failure }
    }

    fun memory(required: Long) {
        val runtime = Runtime.getRuntime()
        val available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        require(required + 24L * 1024 * 1024 < available) { "当前可用内存不足，请降低输出像素或减少图片后重试。" }
        require(root.usableSpace > required + 16L * 1024 * 1024) { "存储空间不足，请释放空间后重试。" }
    }

    fun encode(bitmap: Bitmap, format: ImageOutputFormat, quality: Int, background: Int): File {
        checkCancelled(); require(quality in 1..100)
        val file = File(root, "${UUID.randomUUID()}.${format.extension}")
        var flatten: Bitmap? = null
        try {
            // JPEG 没有透明通道，明确按所选底色合成，防止透明区域变黑。
            val encoded = if (format == ImageOutputFormat.JPEG && bitmap.hasAlpha()) {
                memory(bitmap.width.toLong() * bitmap.height * 8)
                Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                    flatten = it; Canvas(it).apply { drawColor(if (background == Color.TRANSPARENT) Color.WHITE else background or 0xff000000.toInt()); drawBitmap(bitmap, 0f, 0f, null) }
                }
            } else bitmap
            val codec = when (format) {
                ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageOutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            }
            file.outputStream().use { check(encoded.compress(codec, quality, it)) { "图片编码失败。" } }
            checkCancelled(); require(file.length() > 0) { "图片编码结果为空。" }
            return file
        } catch (failure: Throwable) { file.delete(); throw failure } finally { flatten?.recycle() }
    }

    fun compress(input: WorkbenchImage, size: ImageSize, format: ImageOutputFormat, quality: Int, background: Int): ImageProduct {
        size.checked(); val bitmap = decode(input.file, size)
        return try { ImageProduct(encode(bitmap, format, quality, background), size, format, input.bytes, input.name) }
            finally { bitmap.recycle() }
    }

    fun stitch(inputs: List<WorkbenchImage>, direction: StitchDirection, uniform: Boolean, gap: Int, margin: Int,
        background: Int, format: ImageOutputFormat, quality: Int, progress: (Int) -> Unit): ImageProduct {
        val plan = ImageGeometry.stitch(inputs.map { it.size }, direction, uniform, gap, margin)
        memory(plan.size.pixels * 8 + plan.placements.maxOf { it.size.pixels } * 12)
        val bitmap = Bitmap.createBitmap(plan.size.width, plan.size.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap); canvas.drawColor(background)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            inputs.zip(plan.placements).forEachIndexed { index, (input, position) ->
                checkCancelled(); val image = decode(input.file, position.size)
                try { canvas.drawBitmap(image, position.x.toFloat(), position.y.toFloat(), paint) } finally { image.recycle() }
                progress(index + 1)
            }
            return ImageProduct(encode(bitmap, format, quality, background), plan.size, format, inputs.sumOf { it.bytes }, "拼接图片")
        } finally { bitmap.recycle() }
    }

    fun save(product: ImageProduct): Uri {
        require(Build.VERSION.SDK_INT >= 29) { "此系统请使用“另存为”选择导出位置。" }
        checkCancelled()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Kiyori_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.${product.format.extension}")
            put(MediaStore.Images.Media.MIME_TYPE, product.format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Kiyori/Images")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "无法创建相册图片。" }
        try {
            write(product, uri); checkCancelled()
            require(context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1) { "无法发布相册图片。" }
            return uri
        } catch (failure: Throwable) {
            if (context.contentResolver.delete(uri, null, null) != 1) throw IllegalStateException("导出失败，未完成的相册文件无法清理。", failure)
            throw failure
        }
    }

    fun write(product: ImageProduct, uri: Uri) {
        context.contentResolver.openOutputStream(uri, "wt").use { output ->
            requireNotNull(output) { "无法打开导出位置。" }
            product.file.inputStream().use { input -> val buffer = ByteArray(128 * 1024)
                while (true) { checkCancelled(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count) }
            }; output.flush(); checkCancelled()
        }
    }
}
