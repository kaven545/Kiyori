package com.ai.assistance.operit.ui.features.documents

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.sqrt
import kotlin.math.roundToInt

@Composable
internal fun DocumentPdfReader(file: File, initialPage: Int, onPageChanged: (Int) -> Unit,
    navigation: DocumentCanvasNavigation, busy: Boolean, onScroll: (Float, Boolean) -> Unit,
    onTap: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    // Workspace 是页码唯一所有者，书签与翻页必须驱动同一状态。
    val index = initialPage.coerceAtLeast(0)
    var count by remember(file) { mutableIntStateOf(0) }
    // 取消旧页时，它的 finally 只能修改旧页状态，不能提前移除新页的加载指示。
    var bitmap by remember(file, index) { mutableStateOf<Bitmap?>(null) }
    var error by remember(file, index) { mutableStateOf<String?>(null) }
    var loading by remember(file, index) { mutableStateOf(true) }
    var transform by remember(file, index) { mutableStateOf(DocumentPageTransform()) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val renderLane = remember(file) { Mutex() }
    val viewport = bitmap?.takeIf { viewportSize.width > 0 && viewportSize.height > 0 }?.let {
        DocumentPageViewport(viewportSize.width.toFloat(), viewportSize.height.toFloat(), it.width.toFloat(), it.height.toFloat())
    }
    LaunchedEffect(viewport) { if (viewport != null) transform = viewport.constrain(transform) }
    LaunchedEffect(file, index) {
        loading = true; error = null; bitmap = null
        var unpublished: Bitmap? = null
        try {
            val result = withContext(Dispatchers.IO) {
                renderLane.withLock {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            require(renderer.pageCount > 0) { "PDF 没有页面" }
                            renderer.openPage(index.coerceIn(0, renderer.pageCount - 1)).use { page ->
                                // 同时限制长边和像素总量，极端长页不能导致位图分配失控。
                                val factor = minOf(2048f / maxOf(page.width, page.height).coerceAtLeast(1),
                                    sqrt(3_000_000f / (page.width.toFloat() * page.height).coerceAtLeast(1f)))
                                val image = Bitmap.createBitmap((page.width * factor).toInt().coerceAtLeast(1), (page.height * factor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                unpublished = image
                                image.eraseColor(android.graphics.Color.WHITE)
                                page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                renderer.pageCount to image
                            }
                        }
                    }
                }
            }
            count = result.first; bitmap = result.second
            unpublished = null
            val actualPage = index.coerceIn(0, count - 1)
            if (actualPage != initialPage) onPageChanged(actualPage)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "PDF 无法显示：${failure.message ?: failure.javaClass.simpleName}" }
        finally {
            // withContext 会在 IO 已返回位图、主线程尚未接收时响应取消；该资源尚无 UI 所有者。
            // 已发布的位图交给 Compose/GC，不能在仍可能绘制的帧内主动 recycle。
            unpublished?.recycle()
            loading = false
        }
    }
    DisposableEffect(navigation) { onDispose { navigation.snapshot = DocumentCanvasNavigationSnapshot() } }
    SideEffect {
        navigation.snapshot = DocumentCanvasNavigationSnapshot(
            DocumentNavigationFacts(!loading && error == null && viewport != null, busy, index, count, transform.scale.toDouble()),
            invoke = { action -> when (action) {
                DocumentNavigationAction.ZOOM_OUT -> viewport?.let { transform = it.gesture(transform, it.width / 2, it.height / 2, 0f, 0f, .8f) }
                DocumentNavigationAction.ZOOM_IN -> viewport?.let { transform = it.gesture(transform, it.width / 2, it.height / 2, 0f, 0f, 1.25f) }
                DocumentNavigationAction.FIT -> transform = DocumentPageTransform()
                DocumentNavigationAction.PREVIOUS -> onPageChanged(index - 1)
                DocumentNavigationAction.NEXT -> onPageChanged(index + 1)
                else -> Unit
            } })
    }
    val scroll by rememberUpdatedState(onScroll)
    val tap by rememberUpdatedState(onTap)
    LaunchedEffect(transform, viewport) { scroll(0f, viewport?.atTop(transform) ?: true) }
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { viewportSize = it }
            .pointerInput(file, index, viewport, busy) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    if (viewport != null && !busy) {
                        val previous = transform
                        transform = viewport.gesture(transform, centroid.x, centroid.y, pan.x, pan.y, zoom)
                        scroll(transform.y - previous.y, viewport.atTop(transform))
                    }
                }
            }.pointerInput(file, index, viewport, busy) {
                detectTapGestures(onTap = { tap(false) }, onDoubleTap = { point ->
                    if (viewport != null && !busy) transform = if (transform.scale > 1f) DocumentPageTransform()
                        else viewport.gesture(transform, point.x, point.y, 0f, 0f, 2.5f)
                })
            }, contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator()
            error?.let { Text(it, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
            bitmap?.let { Image(it.asImageBitmap(), "第 ${index + 1} 页，可双指缩放或双击放大", Modifier.fillMaxSize().graphicsLayer(
                scaleX = transform.scale, scaleY = transform.scale, translationX = transform.x, translationY = transform.y), contentScale = ContentScale.Fit) }
        }
    }
}
