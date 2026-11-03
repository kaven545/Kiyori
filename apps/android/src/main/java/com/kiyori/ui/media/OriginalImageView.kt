package com.kiyori.ui.media

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.exifinterface.media.ExifInterface
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Size
import com.kiyori.ui.media.ImageViewport
import com.kiyori.ui.media.imageOrientationMatrix
import com.kiyori.ui.media.imageSampleSize
import kotlinx.coroutines.*
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.coroutines.resume

/** 区域解码只保留适屏底图和当前可见区域；放大到100%时请求源像素，不放大缩略图冒充原图。 */
internal class OriginalImageView(context: Context) : View(context) {
    var onTap: () -> Unit = {}
    val fitted get() = viewport.fitted
    fun resetZoom() { viewport.reset(); changed() }
    var onState: (Boolean, String?) -> Unit = { _, _ -> }
    private val viewport = ImageViewport()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loadJob: Job? = null
    private var detailJob: Job? = null
    private var source: RegionSource? = null
    private var preview: Bitmap? = null
    private val previewRect = Rect()
    private var previewSample = 1
    private var detail: Bitmap? = null
    private var detailRect = Rect()
    private var drawable: Drawable? = null
    private var identity: String? = null
    private var gesturesEnabled = true
    private var detailDirty = false
    private var revision = 0
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            viewport.transform(detector.scaleFactor, detector.focusX, detector.focusY)
            changed(); return true
        }
    })
    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { performClick(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            viewport.doubleTap(e.x, e.y); changed(); return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (!scaleDetector.isInProgress && !viewport.fitted) {
                viewport.transform(1f, 0f, 0f, -distanceX, -distanceY); changed()
            }
            return true
        }
    })

    fun bind(uri: Uri, name: String, enabled: Boolean) {
        gesturesEnabled = enabled
        contentDescription = "$name，双击切换适屏与原图，双指缩放，左右滑动切图"
        if (identity == uri.toString()) return
        identity = uri.toString(); loadJob?.cancel(); detailJob?.cancel(); detailJob = null; revision++
        releaseSource(); viewport.setImage(0, 0); invalidate(); onState(true, null)
        val loadingIdentity = identity
        loadJob = scope.launch {
            var opened: RegionSource? = null
            var pendingBitmap: Bitmap? = null
            try {
                // GIF、SVG、BMP 使用既有 Coil 解码器；静态照片采用平台区域解码器。
                val extension = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
                val animatedWebp = if (extension == "webp" && uri.scheme !in setOf("http", "https")) withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val header = ByteArray(21)
                        var count = 0
                        while (count < header.size) { val read = input.read(header, count, header.size - count); if (read < 0) break; count += read }
                        count == 21 && String(header, 12, 4, Charsets.US_ASCII) == "VP8X" && (header[20].toInt() and 2) != 0
                    } == true
                } else false
                if (uri.scheme !in setOf("http", "https") && !animatedWebp && extension in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif")) {
                    withContext(Dispatchers.IO) { opened = RegionSource.open(context, uri) }
                    val ready = checkNotNull(opened)
                    awaitViewport()
                    val fit = minOf(width.toFloat() / ready.width, height.toFloat() / ready.height)
                    // 直接生成适屏清晰度，避免每次进入先显示1024底图再换成另一采样层。
                    withContext(Dispatchers.IO) { pendingBitmap = ready.preview(fit) }
                    ensureActive()
                    source = ready; opened = null; preview = pendingBitmap; pendingBitmap = null
                    previewSample = imageSampleSize(fit)
                    viewport.setImage(ready.width, ready.height)
                    changed()
                } else {
                    val result = context.imageLoader.execute(ImageRequest.Builder(context).data(uri)
                        .size(Size.ORIGINAL).allowHardware(false).crossfade(false)
                        .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build())
                    ensureActive()
                    check(result is SuccessResult) { "图片格式无法解码或文件读取失败" }
                    drawable = result.drawable.apply { callback = this@OriginalImageView }
                    viewport.setImage(result.drawable.intrinsicWidth.coerceAtLeast(1), result.drawable.intrinsicHeight.coerceAtLeast(1))
                    (drawable as? Animatable)?.start(); invalidate()
                }
                onState(false, null)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: OutOfMemoryError) {
                if (identity != loadingIdentity) return@launch
                releaseSource()
                com.kiyori.platform.logging.KiyoriLogger.e("OriginalImageView", "原图解码内存不足", failure)
                onState(false, "此图片超出当前可用内存，无法完整解码")
            } catch (failure: Exception) {
                if (identity != loadingIdentity) return@launch
                com.kiyori.platform.logging.KiyoriLogger.e("OriginalImageView", "原图读取失败", failure)
                onState(false, "无法读取原图，请检查文件格式与读取权限")
            } finally {
                pendingBitmap?.recycle()
                withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
            }
        }
    }
    override fun performClick(): Boolean { super.performClick(); onTap(); return true }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!gesturesEnabled) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(!viewport.fitted)
        }
        if (event.pointerCount > 1) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        scaleDetector.onTouchEvent(event); gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (detailDirty) requestDetail()
        }
        return true
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { viewport.resize(w, h); changed() }
    private suspend fun awaitViewport() {
        if (width > 0 && height > 0) return
        suspendCancellableCoroutine { continuation ->
            val listener = object : OnLayoutChangeListener {
                override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int,
                    oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
                    if (right > left && bottom > top) {
                        removeOnLayoutChangeListener(this)
                        continuation.resume(Unit)
                    }
                }
            }
            addOnLayoutChangeListener(listener)
            continuation.invokeOnCancellation { removeOnLayoutChangeListener(listener) }
        }
    }
    private fun changed() { revision++; invalidate(); detailDirty = true; requestDetail() }
    private fun requestDetail() {
        val current = source ?: return
        if (width == 0 || height == 0) return
        // 适屏底图已经覆盖所需像素；仅放大时解码细节，回到适屏即移除细节层。
        if (viewport.fitted && imageSampleSize(viewport.scale) >= previewSample) {
            detail = null; detailDirty = false
            return
        }
        // 手势期间合并解码：正在处理的区域允许完成，下一帧再追到最新视口。
        if (detailJob?.isActive == true) return
        val ticket = revision
        detailDirty = false
        val rect = RectF((-viewport.x / viewport.scale).coerceAtLeast(0f), (-viewport.y / viewport.scale).coerceAtLeast(0f),
            ((width - viewport.x) / viewport.scale).coerceAtMost(current.width.toFloat()),
            ((height - viewport.y) / viewport.scale).coerceAtMost(current.height.toFloat()))
        val scale = viewport.scale
        detailJob = scope.launch {
            var pending: Pair<Bitmap, Rect>? = null
            try {
                delay(32)
                withContext(Dispatchers.IO) { pending = current.decode(rect, scale) }
                ensureActive()
                val result = checkNotNull(pending)
                // 已提交给硬件 Canvas 的位图可能仍被 RenderThread 引用，交给 GC，不能主动 recycle。
                if (source === current && revision == ticket) { detail = result.first; detailRect = result.second; invalidate() }
                else result.first.recycle()
                pending = null
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: OutOfMemoryError) {
                com.kiyori.platform.logging.KiyoriLogger.e("OriginalImageView", "原图区域内存不足", failure)
                if (source === current) onState(false, "内存不足，无法显示此区域的原始细节")
            } catch (failure: Exception) {
                com.kiyori.platform.logging.KiyoriLogger.e("OriginalImageView", "原图区域解码失败", failure)
                if (source === current) onState(false, "原图细节读取失败，请重新打开图片")
            } finally {
                pending?.first?.recycle()
                if (source === current) {
                    detailJob = null
                    if (revision != ticket) requestDetail()
                }
            }
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save(); canvas.translate(viewport.x, viewport.y); canvas.scale(viewport.scale, viewport.scale)
        source?.let { src ->
            canvas.concat(src.matrix)
            canvas.save()
            // 细节区域替换底图而不是叠加，否则透明PNG/WebP会在细节到达时突然变深。
            if (detail != null) canvas.clipOutRect(detailRect)
            previewRect.set(0, 0, src.rawWidth, src.rawHeight)
            preview?.let { canvas.drawBitmap(it, null, previewRect, paint) }
            canvas.restore()
            detail?.let { canvas.drawBitmap(it, null, detailRect, paint) }
        }
        drawable?.let { it.setBounds(0, 0, viewport.imageWidth.toInt(), viewport.imageHeight.toInt()); it.draw(canvas) }
        canvas.restore()
    }
    override fun verifyDrawable(who: Drawable) = who === drawable || super.verifyDrawable(who)
    fun release() { onTap = {}; onState = { _, _ -> }; scope.cancel(); releaseSource() }
    private fun releaseSource() {
        val old = source; source = null
        // 释放与 decodeRegion 同锁，不允许切图时回收正在解码的 decoder。
        old?.let { CoroutineScope(Dispatchers.IO).launch { it.close() } }
        preview = null; detail = null
        (drawable as? Animatable)?.stop(); drawable?.callback = null; drawable = null
    }
}

private class RegionSource(private val decoder: BitmapRegionDecoder, orientation: Int) {
    val rawWidth = decoder.width
    val rawHeight = decoder.height
    val matrix = Matrix().apply {
        setValues(imageOrientationMatrix(rawWidth, rawHeight, orientation))
    }
    val width = if (orientation in 5..8) rawHeight else rawWidth
    val height = if (orientation in 5..8) rawWidth else rawHeight
    @Synchronized fun preview(scale: Float): Bitmap {
        return checkNotNull(decoder.decodeRegion(Rect(0, 0, rawWidth, rawHeight), options(imageSampleSize(scale))))
    }
    @Synchronized fun decode(visible: RectF, scale: Float): Pair<Bitmap, Rect> {
        check(!decoder.isRecycled)
        val inverse = Matrix(); check(matrix.invert(inverse)); inverse.mapRect(visible)
        val rect = Rect(floor(visible.left).toInt().coerceIn(0, rawWidth - 1), floor(visible.top).toInt().coerceIn(0, rawHeight - 1),
            ceil(visible.right).toInt().coerceIn(1, rawWidth), ceil(visible.bottom).toInt().coerceIn(1, rawHeight))
        val sample = imageSampleSize(scale)
        // 对齐采样网格，避免平移时边缘像素相位跳动。
        rect.left = rect.left / sample * sample; rect.top = rect.top / sample * sample
        return checkNotNull(decoder.decodeRegion(rect, options(sample))) to rect
    }
    @Synchronized fun close() { if (!decoder.isRecycled) decoder.recycle() }
    private fun options(sample: Int) = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
    companion object {
        @Suppress("DEPRECATION")
        fun open(context: Context, uri: Uri): RegionSource {
            val orientation = context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: error("无法读取图片方向")
            val decoder = context.contentResolver.openInputStream(uri)?.use { BitmapRegionDecoder.newInstance(it, false) }
                ?: error("此设备不支持该图片的原图区域解码")
            return RegionSource(decoder, orientation)
        }
    }
}
