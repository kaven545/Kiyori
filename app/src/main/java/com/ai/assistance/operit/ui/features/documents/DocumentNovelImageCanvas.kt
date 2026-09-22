package com.ai.assistance.operit.ui.features.documents

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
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
internal fun DocumentNovelImageCanvas(image: DocumentNovelImage) {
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
            Image(loaded.asImageBitmap(), image.description, Modifier.fillMaxWidth().height(height), contentScale = ContentScale.Fit)
        }
    } else Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
        if (error == null) CircularProgressIndicator() else Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
    }
}
