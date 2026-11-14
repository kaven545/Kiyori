package io.legado.app.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Date

object ImageSaveUtils {

    suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val data = ByteArrayOutputStream().use { stream ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 100, stream)) return@withContext false
                    stream.toByteArray()
                }
                saveImageToGallery(context, data)
            } catch (e: Exception) {
                AppLog.put("压缩并保存图片失败", e)
                false
            }
        }

    /**
     * 使用 MediaStore 保存图片到系统相册
     * @param context Context
     * @param byteArray 图片数据（JPG/PNG 的 byte[]）
     * @param prefix 文件名前缀，默认 "IMG_"
     * @param folderName 相册下的子文件夹，默认 "Legado"
     */
    fun saveImageToGallery(
        context: Context,
        byteArray: ByteArray,
        prefix: String = "IMG_",
        folderName: String = "Legado"
    ): Boolean {
        val resolver = context.contentResolver
        var pendingUri: android.net.Uri? = null
        return try {
            val fileName = prefix + AppConst.fileNameFormat.format(Date()) + ".jpg"

            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Android10以上指定相对路径
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/$folderName")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: return false
            pendingUri = uri

            val output = resolver.openOutputStream(uri) ?: error("MediaStore did not open an output stream")
            output.use { outputStream ->
                outputStream.write(byteArray)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                check(resolver.update(uri, contentValues, null, null) == 1) {
                    "MediaStore did not publish the saved image"
                }
            }

            true
        } catch (e: Exception) {
            // 失败必须回收未发布条目，不能留下空相册图片或把 null 输出流当作成功。
            pendingUri?.let { uri ->
                runCatching { resolver.delete(uri, null, null) }
                    .onFailure { AppLog.put("清理未完成图片失败", it) }
            }
            AppLog.put("保存图片到相册失败", e)
            false
        }
    }
}
