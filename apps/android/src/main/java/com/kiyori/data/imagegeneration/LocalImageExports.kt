package com.kiyori.data.imagegeneration

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.CancellationException

/** 作品只读；导出失败或取消只回收本次创建的目标，已发布的作品与副本保持有效。 */
internal object LocalImageExports {
    fun write(context: Context, source: File, uri: Uri, cancelled: () -> Boolean = { false }) {
        context.contentResolver.openOutputStream(uri, "wt").use { output ->
            requireNotNull(output) { "无法打开导出位置。" }
            source.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    if (cancelled()) throw CancellationException("已取消")
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
            output.flush()
            if (cancelled()) throw CancellationException("已取消")
        }
    }

    fun saveNewDocument(context: Context, source: File, uri: Uri, cancelled: () -> Boolean = { false }) {
        try { write(context, source, uri, cancelled) }
        catch (failure: Throwable) {
            try { check(DocumentsContract.deleteDocument(context.contentResolver, uri)) { "未完成的文档无法清理，请检查所选目录。" } }
            catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    fun saveToGallery(context: Context, source: File, id: String, cancelled: () -> Boolean = { false }): Uri {
        require(Build.VERSION.SDK_INT >= 29) { "此系统请使用另存为。" }
        val resolver = context.contentResolver
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Kiyori-$id.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Kiyori")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        })) { "无法创建相册图片。" }
        try {
            write(context, source, uri, cancelled)
            require(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1) { "相册发布未完成。" }
            return uri
        } catch (failure: Throwable) {
            try { check(resolver.delete(uri, null, null) == 1) { "未完成的相册图片无法清理。" } }
            catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }
}
