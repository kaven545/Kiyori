package com.kiyori.feature.files.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.scale
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.request.ImageRequest
import coil.request.Options
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FILE_MANAGER_VIDEO_FRAME_US
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerFileKind
import com.kiyori.feature.files.models.fileManagerFileKind
import com.kiyori.feature.files.models.fileManagerThumbnailKey
import com.kiyori.feature.files.models.fileManagerVideoDecodeSize
import com.kiyori.feature.files.utils.getFileIcon
import com.kiyori.platform.util.AppLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val THUMBNAIL_MEDIA_KINDS = setOf(FileManagerFileKind.IMAGE, FileManagerFileKind.VIDEO)

/** 父布局持有尺寸；解码完成只替换绘制内容，不改变行高或选择/滑动命中区。 */
@Composable
internal fun FileManagerThumbnail(file: FileItem, modifier: Modifier, pixels: Int,
    fallbackSize: Dp = 40.dp, selected: Boolean = false, path: String? = file.fullPath) {
    val context = LocalContext.current
    val kind = fileManagerFileKind(file)
    val preview = path?.takeIf { it.startsWith('/') && kind in THUMBNAIL_MEDIA_KINDS }
    val cacheKey = preview?.let { fileManagerThumbnailKey(file, it, pixels) }
    var failed by remember(cacheKey) { mutableStateOf(false) }
    var loaded by remember(cacheKey) { mutableStateOf(false) }
    val request = remember(cacheKey) {
        preview?.let { source -> ImageRequest.Builder(context)
            .data(if (kind == FileManagerFileKind.VIDEO) FileManagerVideoFrame(source, pixels) else File(source))
            .apply { if (kind == FileManagerFileKind.VIDEO) fetcherFactory(FileManagerVideoFrameFetcher.Factory) }
            .memoryCacheKey(cacheKey).size(pixels.coerceIn(32, 512)).crossfade(false)
            .listener(onError = { _, error -> AppLogger.w("FileManagerThumbnail", "媒体缩略图读取失败", error.throwable) })
            .build()
        }
    }
    Box(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        // 透明图片加载成功后移除占位图，避免类型图标透过透明像素显示。
        if (!loaded) FileManagerIconBadge(getFileIcon(file), kind.iconTone(), fallbackSize, selected)
        if (request != null) key(cacheKey) { AsyncImage(request, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onLoading = { loaded = false; failed = false },
            onSuccess = { loaded = true; failed = false },
            onError = { loaded = false; failed = true }) }
        if (failed) Icon(Icons.Outlined.BrokenImage,
            if (kind == FileManagerFileKind.VIDEO) "无法读取视频首帧" else "无法读取图片缩略图",
            Modifier.align(Alignment.BottomEnd).size(12.dp), tint = MaterialTheme.colorScheme.error)
    }
}

internal data class FileManagerVideoFrame(val path: String, val pixels: Int)

/** 只解码本地视频时间 0 的最近帧，不抽取中间画面；缓存和取消仍由现有 Coil loader 持有。 */
private class FileManagerVideoFrameFetcher(private val source: FileManagerVideoFrame, private val options: Options) : Fetcher {
    override suspend fun fetch(): DrawableResult = permits.withPermit {
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            var frame: Bitmap? = null
            try {
                currentCoroutineContext().ensureActive()
                retriever.setDataSource(source.path)
                fun metadata(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
                val (width, height) = fileManagerVideoDecodeSize(
                    metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                    metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), source.pixels)
                frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1)
                    retriever.getScaledFrameAtTime(FILE_MANAGER_VIDEO_FRAME_US, MediaMetadataRetriever.OPTION_CLOSEST, width, height)
                else retriever.getFrameAtTime(FILE_MANAGER_VIDEO_FRAME_US, MediaMetadataRetriever.OPTION_CLOSEST)
                currentCoroutineContext().ensureActive()
                val decoded = checkNotNull(frame) { "视频没有可解码的首帧" }
                // API 26 只能先取帧；按实际帧尺寸立即缩小并回收原位图，避免缓存原始 4K 画面。
                val (scaledWidth, scaledHeight) = fileManagerVideoDecodeSize(decoded.width, decoded.height, 0, source.pixels)
                if (decoded.width != scaledWidth || decoded.height != scaledHeight) {
                    frame = decoded.scale(scaledWidth, scaledHeight, true)
                    if (frame !== decoded) decoded.recycle()
                }
                val result = DrawableResult(checkNotNull(frame).toDrawable(options.context.resources), true, DataSource.DISK)
                frame = null // 成功发布后由 Coil 管理，取消或异常路径才在本地回收。
                result
            } finally {
                frame?.recycle()
                retriever.release()
            }
        }
    }

    companion object { private val permits = Semaphore(2) }
    object Factory : Fetcher.Factory<FileManagerVideoFrame> {
        override fun create(data: FileManagerVideoFrame, options: Options, imageLoader: ImageLoader): Fetcher =
            FileManagerVideoFrameFetcher(data, options)
    }
}
