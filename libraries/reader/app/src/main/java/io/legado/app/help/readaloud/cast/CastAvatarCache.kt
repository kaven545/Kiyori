package io.legado.app.help.readaloud.cast

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.LruCache
import coil3.BitmapImage
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import io.legado.app.embedded.appCtx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.io.File
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** 两个缓存均用 Int 累计字节。留出 put 先加新项、再扣旧项和逐出旧图的空间。 */
internal object CastBitmapPolicy {
    const val AVATAR_BYTES = 6 * 1024 * 1024
    const val AVATAR_COUNT = 64

    fun backgroundBytes(heap: Long): Int =
        (heap / 16).coerceIn(8L * 1024 * 1024, Int.MAX_VALUE / 2L).toInt()

    fun weight(bytes: Int): Int = bytes.coerceAtLeast(1)

    // 以独立 ARGB_8888 为上界，不能让预热的最后一张挤掉第一张。
    fun side(bytes: Int, count: Int, displayPx: Float): Int {
        val maxSide = sqrt((bytes.toLong() / count / 4).toDouble()).toInt()
        return ceil(displayPx).toInt().coerceIn(1, maxSide)
    }

    /** 先用原生二次幂采样，再精确缩到目标边。极长头像也不按短边解整张原图。 */
    fun sample(width: Int, height: Int, side: Int, square: Boolean): Int? {
        if (minOf(width, height, side) <= 0) return null
        val long = maxOf(width, height).toLong()
        val desired = if (square) minOf(width, height).toLong() else long
        var sample = 1
        while (desired >= 2L * sample * side || long > 4L * sample * side) sample *= 2
        return sample
    }

    fun fit(width: Int, height: Int, side: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= side) return width to height
        fun scaled(px: Int) = ((px.toLong() * side + longest / 2) / longest).toInt().coerceAtLeast(1)
        return scaled(width) to scaled(height)
    }
}

internal fun <T> readCastImage(
    open: () -> InputStream?,
    bounds: (InputStream) -> Pair<Int, Int>,
    side: Int,
    square: Boolean,
    decode: (InputStream, Int) -> T?,
): T? {
    val (width, height) = open()?.use(bounds) ?: return null
    val sample = CastBitmapPolicy.sample(width, height, side, square) ?: return null
    return open()?.use { decode(it, sample) }
}

internal fun decodeCastImage(side: Int, square: Boolean, open: () -> InputStream?): Bitmap? =
    readCastImage(open, { stream ->
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(stream, null, options)
        options.outWidth to options.outHeight
    }, side, square) { stream, sample ->
        BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        })
    }

/** 只持有当前书及相邻章节的 URI。相邻章的后台分页不能顶掉当前章分配的角色。 */
internal class CastAvatarWindow {
    private var book: String? = null
    private val chapters = mutableMapOf<Int, List<String>>()
    private var selected = emptySet<String>()

    fun select(
        bookUrl: String,
        chapter: Int,
        current: Int,
        assigned: Sequence<String>,
        profiles: Sequence<String>,
        visible: Sequence<String> = emptySequence(),
    ): Set<String> {
        if (book != bookUrl) chapters.clear()
        book = bookUrl
        chapters.keys.removeAll { abs(it.toLong() - current) > 1 }
        chapters[chapter] = assigned.filter { it.isNotBlank() }.distinct()
            .take(CastBitmapPolicy.AVATAR_COUNT).toList()
        // 正文也可能自带标记。分配表之外的档案只填剩余空位。
        val priority = sequenceOf(current, current + 1, current - 1)
            .flatMap { chapters[it].orEmpty().asSequence() }
        selected = (visible + priority + profiles).filter { it.isNotBlank() }.distinct()
            .take(CastBitmapPolicy.AVATAR_COUNT).toCollection(linkedSetOf())
        return selected
    }

    fun accepts(bookUrl: String, uri: String) = bookUrl == book && uri in selected
}

/**
 * 角色胶囊头像的位图缓存（多角色分配）。
 *
 * 绘制层同步读 [cached]，未命中画首字符占位；[CastRenderOptions] 在分页前预热。
 *
 * 这里**只裁成正方形、不打圆形蒙版**：头像的形状由胶囊自己的圆角设置决定
 * （绘制侧按 `avatarCornerPx` 裁），入库时再剪成圆形的话，圆角滑块拉到矩形
 * 也还是圆的——图片本身四个角已经被抠掉了。
 */
object CastAvatarCache {

    private val cache = object : LruCache<String, Bitmap>(CastBitmapPolicy.AVATAR_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            CastBitmapPolicy.weight(value.allocationByteCount)
    }
    private val window = CastAvatarWindow()
    private val decoding = Mutex()

    fun cached(uri: String): Bitmap? =
        if (uri.isEmpty()) null else cache.get(uri)?.takeIf { !it.isRecycled }

    internal suspend fun preload(
        bookUrl: String,
        chapter: Int,
        currentChapter: () -> Int?,
        visible: Sequence<String>,
        assigned: Sequence<String>,
        profiles: Sequence<String>,
        displayPx: Float,
    ) = withContext(Dispatchers.IO) {
        val side = CastBitmapPolicy.side(CastBitmapPolicy.AVATAR_BYTES, CastBitmapPolicy.AVATAR_COUNT, displayPx)
        fun inRange() = currentChapter()?.takeIf { abs(chapter.toLong() - it) <= 1 }
        val uris = synchronized(window) {
            val current = inRange() ?: return@withContext
            val selected = window.select(bookUrl, chapter, current, assigned, profiles, visible)
            // 只断开缓存引用，Canvas 手中可能还有上一页的位图。
            cache.snapshot().keys.filterNot { it in selected }.forEach { cache.remove(it) }
            selected
        }
        for (uri in uris) {
            currentCoroutineContext().ensureActive()
            if ((cached(uri)?.width ?: 0) >= side) continue
            decoding.withLock {
                if (inRange() == null || !synchronized(window) { window.accepts(bookUrl, uri) }) return@withLock
                if ((cached(uri)?.width ?: 0) >= side) return@withLock
                val square = try {
                    val src = decode(uri, side) ?: return@withLock
                    if (src.isRecycled) return@withLock
                    centerSquareCrop(src, side)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return@withLock
                }
                currentCoroutineContext().ensureActive()
                if (square.allocationByteCount.toLong() * CastBitmapPolicy.AVATAR_COUNT > CastBitmapPolicy.AVATAR_BYTES) {
                    return@withLock
                }
                synchronized(window) {
                    if (inRange() == null || !window.accepts(bookUrl, uri)) return@synchronized
                    cache.put(uri, square)
                }
            }
        }
    }

    private suspend fun decode(uri: String, side: Int): Bitmap? = when {
        uri.startsWith("http://", true) || uri.startsWith("https://", true) -> fromNetwork(uri, side)
        uri.startsWith("content://") -> decodeCastImage(side, square = true) {
            appCtx.contentResolver.openInputStream(Uri.parse(uri))
        }
        else -> {
            val path = if (uri.startsWith("file://")) Uri.parse(uri).path ?: uri.removePrefix("file://") else uri
            decodeCastImage(side, square = true) { File(path).inputStream() }
        }
    }

    /** 网络头像走全局 ImageLoader：和封面同一套拦截器，站点的防盗链头由它补。 */
    private suspend fun fromNetwork(uri: String, side: Int): Bitmap? {
        val limit = side * 4
        val image = GlobalContext.get().get<ImageLoader>()
            .execute(
                ImageRequest.Builder(appCtx).data(uri)
                    .size(Size(side, side)).scale(Scale.FILL)
                    .maxBitmapSize(Size(limit, limit))
                    .allowHardware(false).build()
            )
            .image ?: return null
        if (image is BitmapImage) return image.bitmap
        if (image.width <= 0 || image.height <= 0) return null
        val (width, height) = CastBitmapPolicy.fit(image.width, image.height, limit)
        return image.toBitmap(width, height)
    }

    /** 保存独立的方形像素，避免小裁片继续持有大底图。圆角留给正文画布。 */
    private fun centerSquareCrop(src: Bitmap, side: Int): Bitmap {
        val edge = minOf(src.width, src.height)
        val x = (src.width - edge) / 2
        val y = (src.height - edge) / 2
        val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(square).drawBitmap(
            src, Rect(x, y, x + edge, y + edge), Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return square
    }
}
