package com.kiyori.feature.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.ai.assistance.operit.util.OCRUtils
import java.io.File
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal data class DocumentOfficeTextImportTicket(val token: String, val identity: String, val generation: Long,
    val contentRevision: Long, val label: String)
internal data class DocumentOfficeTextDraft(val ticket: DocumentOfficeTextImportTicket, val text: String)

internal fun validateDocumentOfficeReviewText(text: String) {
    require(text.length <= 65536 && '\u0000' !in text) { "审阅文字含 NUL 或超过 65536 字符，未替换当前结果" }
    require(text.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == text) { "审阅文字包含不完整 Unicode，未替换当前结果" }
}

/** 图片插入与 OCR 共用有界私有输入。成功后由调用方释放，失败时不遗留半份输入。 */
internal suspend fun copyDocumentImageInput(context: Context, root: File, uri: Uri): File {
    val directory = File(root, "office-inputs")
    check(directory.mkdirs() || directory.isDirectory) { "无法准备图片输入目录" }
    check(directory.canonicalFile == directory.absoluteFile) { "图片输入目录不能是链接" }
    val temporary = File(directory, "${UUID.randomUUID()}.input")
    check(temporary.createNewFile()) { "无法建立唯一图片输入" }
    try {
        requireNotNull(context.contentResolver.openInputStream(uri)) { "无法读取所选图片" }.use { source ->
            temporary.outputStream().use { target ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 24L * 1024 * 1024) { "图片超过 24 MiB，请选择较小的图片" }
                    target.write(buffer, 0, count)
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        temporary.inputStream().buffered().use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 24_000_000) {
            "图片无法解码或超过 2400 万像素"
        }
        val extension = when (bounds.outMimeType) {
            "image/png" -> "png"; "image/jpeg" -> "jpg"; "image/webp" -> "webp"
            else -> error("请选择 PNG、JPEG 或 WebP 图片")
        }
        val image = File(directory, "${UUID.randomUUID()}.$extension")
        check(temporary.renameTo(image)) { "无法发布私有图片输入" }
        return image
    } finally {
        check(temporary.delete() || !temporary.exists()) { "私有图片临时输入清理失败" }
    }
}

internal fun documentOcrSampleSize(width: Int, height: Int): Int {
    require(width > 0 && height > 0)
    var sample = 1
    while (((width.toLong() + sample - 1) / sample) * ((height.toLong() + sample - 1) / sample) > 4_000_000) {
        sample = Math.multiplyExact(sample, 2)
    }
    return sample
}

/** 复用应用中已捆绑的中文模型；只缩小识别用位图，不改写原始图片或插入内容。 */
internal suspend fun recognizeDocumentImage(file: File): String {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    file.inputStream().buffered().use { BitmapFactory.decodeStream(it, null, bounds) }
    val options = BitmapFactory.Options().apply {
        inSampleSize = documentOcrSampleSize(bounds.outWidth, bounds.outHeight)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = requireNotNull(file.inputStream().buffered().use { BitmapFactory.decodeStream(it, null, options) }) { "图片无法解码" }
    var image = decoded
    try {
        val orientation = ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            }
        }
        if (!matrix.isIdentity) image = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        currentCoroutineContext().ensureActive()
        // ML Kit 的 Task 不支持取消；等真实任务结束才能释放其读取的位图，取消后不发布结果。
        val result = withContext(NonCancellable) {
            OCRUtils.recognizeTextFromBitmap(image, OCRUtils.Language.CHINESE, OCRUtils.Quality.LOW)
        }
        currentCoroutineContext().ensureActive()
        return when (result) {
            is OCRUtils.OCRResult.Success -> result.getFullText()
            is OCRUtils.OCRResult.Error -> error(result.message)
        }
    } finally {
        if (image !== decoded) image.recycle()
        decoded.recycle()
    }
}
