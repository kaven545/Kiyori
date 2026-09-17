package com.ai.assistance.operit.ui.features.documents

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import java.io.File
import kotlin.math.sqrt

@Composable
internal fun DocumentPdfReader(file: File, initialPage: Int, onPageChanged: (Int) -> Unit, modifier: Modifier = Modifier) {
    // Workspace 是页码唯一所有者，书签与翻页必须驱动同一状态。
    val index = initialPage.coerceAtLeast(0)
    var count by remember(file) { mutableIntStateOf(0) }
    var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var loading by remember(file) { mutableStateOf(true) }
    var scale by remember(file, index) { mutableFloatStateOf(1f) }
    var x by remember(file, index) { mutableFloatStateOf(0f) }
    var y by remember(file, index) { mutableFloatStateOf(0f) }
    LaunchedEffect(file, index) {
        loading = true; error = null; bitmap = null
        try {
            val result = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        require(renderer.pageCount > 0) { "PDF 没有页面" }
                        renderer.openPage(index.coerceIn(0, renderer.pageCount - 1)).use { page ->
                            // 同时限制长边和像素总量，极端长页不能导致位图分配失控。
                            val factor = minOf(2048f / maxOf(page.width, page.height).coerceAtLeast(1),
                                sqrt(3_000_000f / (page.width.toFloat() * page.height).coerceAtLeast(1f)))
                            val image = Bitmap.createBitmap((page.width * factor).toInt().coerceAtLeast(1), (page.height * factor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            image.eraseColor(android.graphics.Color.WHITE)
                            try { page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                            catch (failure: Exception) { image.recycle(); throw failure }
                            renderer.pageCount to image
                        }
                    }
                }
            }
            count = result.first; bitmap = result.second
            val actualPage = index.coerceIn(0, count - 1)
            if (actualPage != initialPage) onPageChanged(actualPage)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "PDF 无法显示：${failure.message ?: failure.javaClass.simpleName}" }
        finally { loading = false }
    }
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(index) {
            detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 5f); x = (x + pan.x).coerceIn(-size.width * scale, size.width * scale); y = (y + pan.y).coerceIn(-size.height * scale, size.height * scale) }
        }, contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator()
            error?.let { Text(it, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
            bitmap?.let { Image(it.asImageBitmap(), "第 ${index + 1} 页", Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = x, translationY = y), contentScale = ContentScale.Fit) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onPageChanged(index - 1) }, enabled = !loading && index > 0) { Text("上一页") }
            Text("${if (count > 0) index + 1 else 0} / $count")
            TextButton(onClick = { onPageChanged(index + 1) }, enabled = !loading && index < count - 1) { Text("下一页") }
        }
    }
}
