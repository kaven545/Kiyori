package com.kiyori.feature.toolbox.screens.imagegeneration

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.kiyori.data.imagegeneration.LocalImageLibrary
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 坐标归一化到原底图；白色为重绘区，黑色保留，保存后只把私有文件身份传给 worker。 */
@Composable
internal fun LocalImageMaskEditor(inputId: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(inputId) { LocalImageLibrary.input(context, inputId) }
    var dimensions by remember(inputId) { mutableStateOf(1 to 1) }
    var strokes by remember(inputId) { mutableStateOf<List<Pair<Float, List<Offset>>>>(emptyList()) }
    var brush by remember { mutableFloatStateOf(0.06f) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(inputId) {
        try { dimensions = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            require(options.outWidth in 1..2048 && options.outHeight in 1..2048)
            options.outWidth to options.outHeight
        } } catch (failure: Exception) { error = localImageFailure(failure) }
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("涂抹局部重绘区域", style = MaterialTheme.typography.titleLarge)
            Text("红色覆盖区域会重新生成，其余区域保留。底图会按所选画布进行模型输入变换。", style = MaterialTheme.typography.bodySmall)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val ratio = dimensions.first.toFloat() / dimensions.second
                    Box(Modifier.widthIn(max = maxHeight * ratio).fillMaxWidth().aspectRatio(ratio)) {
                        AsyncImage(file, "重绘底图", Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize().pointerInput(busy, brush) {
                            if (!busy) detectDragGestures(onDragStart = { position ->
                                if (strokes.size < 256) strokes = strokes + (brush to listOf(Offset((position.x / size.width).coerceIn(0f, 1f), (position.y / size.height).coerceIn(0f, 1f))))
                            }, onDrag = { change, _ ->
                                change.consume()
                                if (strokes.isNotEmpty() && strokes.last().second.size < 4096) {
                                    val point = Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
                                    strokes = strokes.dropLast(1) + (strokes.last().first to (strokes.last().second + point))
                                }
                            })
                        }) {
                            strokes.forEach { (width, points) ->
                                val pixels = points.map { Offset(it.x * size.width, it.y * size.height) }
                                val radius = width * minOf(size.width, size.height)
                                pixels.firstOrNull()?.let { drawCircle(Color.Red.copy(alpha = 0.5f), radius / 2, it) }
                                pixels.zipWithNext().forEach { (a, b) -> drawLine(Color.Red.copy(alpha = 0.5f), a, b, radius, StrokeCap.Round) }
                            }
                        }
                    }
                }
            }
            Text("笔刷大小 ${"%.0f".format(java.util.Locale.ROOT, brush * 100)}%", style = MaterialTheme.typography.labelLarge)
            Slider(brush, { brush = it }, valueRange = 0.01f..0.3f, enabled = !busy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy && strokes.isNotEmpty(), onClick = { strokes = strokes.dropLast(1) }) { Text("撤销") }
                TextButton(enabled = !busy, onClick = { strokes = emptyList() }) { Text("清空") }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
                Button(enabled = !busy && strokes.isNotEmpty() && error == null, onClick = {
                    busy = true
                    val snapshot = strokes
                    scope.launch {
                        try { val id = withContext(Dispatchers.IO) {
                            val image = Bitmap.createBitmap(dimensions.first, dimensions.second, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = android.graphics.Canvas(image); canvas.drawColor(android.graphics.Color.BLACK)
                                snapshot.forEach { (width, points) ->
                                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; strokeWidth = width * minOf(image.width, image.height); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; style = Paint.Style.STROKE }
                                    val path = Path()
                                    points.forEachIndexed { index, p -> if (index == 0) path.moveTo(p.x * image.width, p.y * image.height) else path.lineTo(p.x * image.width, p.y * image.height) }
                                    canvas.drawPath(path, paint)
                                    points.firstOrNull()?.let { canvas.drawCircle(it.x * image.width, it.y * image.height, paint.strokeWidth / 2, Paint(paint).apply { style = Paint.Style.FILL }) }
                                }
                                val value = UUID.randomUUID().toString(); val output = LocalImageLibrary.input(context, value)
                                try { output.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
                                catch (failure: Throwable) { output.delete(); throw failure }
                                value
                            } finally { image.recycle() }
                        }; onSave(id) } catch (failure: Exception) { error = localImageFailure(failure) }
                        finally { busy = false }
                    }
                }) { Text(if (busy) "保存中…" else "使用蒙版") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }
    }
}
