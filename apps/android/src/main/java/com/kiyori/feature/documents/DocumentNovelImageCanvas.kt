package com.kiyori.feature.documents

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun documentImageSample(width: Int, height: Int): Int {
    require(width > 0 && height > 0) { "图片没有有效尺寸" }
    var sample = 1
    while (width / sample > 2048 || height / sample > 2048 || (width.toLong() / sample) * (height.toLong() / sample) > 3_000_000L) sample *= 2
    return sample
}

private fun readDocumentNovelImage(image: DocumentNovelImage): Bitmap =
    DocumentZipArchive(image.archive, Long.MAX_VALUE, Long.MAX_VALUE, Int.MAX_VALUE).use { zip ->
        fun decode(options: BitmapFactory.Options): Bitmap? = zip.open(image.path).use { input ->
            val result = BitmapFactory.decodeStream(input, null, options)
            // BitmapFactory 可能只消费图片前缀；剩余数据也必须读完，触发实际长度/CRC 验证。
            val buffer = ByteArray(32768)
            while (input.read(buffer) >= 0) { }
            result
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        val options = BitmapFactory.Options().apply { inSampleSize = documentImageSample(bounds.outWidth, bounds.outHeight) }
        requireNotNull(decode(options)) { "无法解码书内图片" }
    }

@Composable
internal fun DocumentNovelImageCanvas(image: DocumentNovelImage, workspace: DocumentWorkspace, zoomEnabled: Boolean = true,
    onReady: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = {}) {
    var enlarged by remember(image) { mutableStateOf(false) }
    var error by remember(image) { mutableStateOf<String?>(null) }
    val bitmap by produceState<Bitmap?>(null, image) {
        try { value = withContext(Dispatchers.IO) { readDocumentNovelImage(image) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "图片加载失败：${failure.message ?: failure.javaClass.simpleName}" }
    }
    val loaded = bitmap
    if (loaded != null) {
        // 和 PDF 一样交由 GC 释放，离场 recycle 会与 RenderThread 上一帧竞争。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val height = (maxWidth.value * loaded.height / loaded.width).coerceIn(48f, 960f).dp
            Image(loaded.asImageBitmap(), image.description, Modifier.fillMaxWidth().height(height)
                .onGloballyPositioned { onReady(it) }
                .then(if (zoomEnabled) Modifier.clickable(onClickLabel = "放大图片") { enlarged = true } else Modifier), contentScale = ContentScale.Fit)
        }
        if (enlarged && zoomEnabled) Dialog(onDismissRequest = { enlarged = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            KiyoriDialogOwnsScrim()
            var scale by remember(image) { mutableFloatStateOf(1f) }
            var offset by remember(image) { mutableStateOf(Offset.Zero) }
            var size by remember { mutableStateOf(IntSize.Zero) }
            DocumentReaderTheme(workspace.editorPreferences.novel.colors()) {
            DocumentReaderDialogStyle(workspace)
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ scale = 1f; offset = Offset.Zero }) { Text("重置缩放") }
                        TextButton({ enlarged = false }) { Text("返回阅读") }
                    }
                    Image(loaded.asImageBitmap(), image.description, Modifier.weight(1f).fillMaxWidth()
                        .clipToBounds()
                        .onSizeChanged { size = it }
                        .pointerInput(image) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2f; offset = Offset.Zero }) }
                        .pointerInput(image) { detectTransformGestures { centroid, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, 5f)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val moved = (offset + center - centroid) * (next / scale) + centroid - center + pan
                            val x = size.width * (next - 1f) / 2f
                            val y = size.height * (next - 1f) / 2f
                            offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y)); scale = next
                        } }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                        contentScale = ContentScale.Fit)
                }
            }
            }
        }
    } else Box(Modifier.fillMaxWidth().height(200.dp).onGloballyPositioned { if (error != null) onReady(it) }, contentAlignment = Alignment.Center) {
        if (error == null) CircularProgressIndicator() else Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
    }
}
