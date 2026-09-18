package com.ai.assistance.operit.ui.features.documents

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor

private data class OfficeBitmap(val request: DocumentOfficeTileRequest, val bitmap: Bitmap)
private data class OfficeFrame(val generation: Long, val revision: Long, val tiles: List<OfficeBitmap>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentOfficeReader(workspace: DocumentWorkspace, onHome: () -> Unit, onSave: () -> Unit,
    onSettings: () -> Unit, onClose: () -> Unit, onOpenOffice: (() -> Unit)?, modifier: Modifier = Modifier) {
    val document = workspace.document ?: return
    val engine = workspace.officeEngine
    val startup by DocumentOfficeRuntime.state.collectAsState()
    val protection = officeProtectionState(workspace)
    var menu by remember { mutableStateOf(false) }
    var exports by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        TopAppBar(title = { Column {
            Text(document.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(if (engine == null) if (workspace.busy) "正在准备办公组件" else "办公组件未就绪"
                else protection.label, style = MaterialTheme.typography.labelSmall)
        } }, navigationIcon = {
            DocumentIconButton("返回工作台", Icons.AutoMirrored.Outlined.ArrowBack, !workspace.busy && !protection.operating, onHome)
        }, actions = {
            Box {
                DocumentIconButton("更多文档操作", Icons.Outlined.MoreVert) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (engine != null) {
                        val state by engine.state.collectAsState()
                        DropdownMenuItem(text = { Text("导出办公副本") }, enabled = !workspace.busy &&
                            workspace.pendingOfficeExport == null && state.status == DocumentOfficeEngineStatus.READY && state.source?.identity == document.id,
                            onClick = { menu = false; onSave() })
                        DropdownMenuItem(text = { Text("管理私有办公副本") }, enabled = !workspace.busy && workspace.pendingOfficeExport == null,
                            onClick = { menu = false; exports = true })
                    }
                    DropdownMenuItem(text = { Text("工作台设置") }, onClick = { menu = false; onSettings() })
                    if (onOpenOffice != null) DropdownMenuItem(text = { Text("办公处理与转换") }, enabled = !workspace.busy,
                        onClick = { menu = false; onOpenOffice() })
                    DropdownMenuItem(text = { Text("关闭当前文档") }, enabled = !workspace.busy && !protection.operating,
                        onClick = { menu = false; onClose() })
                }
            }
        })
        HorizontalDivider()
        if (engine == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (workspace.busy) Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(startup.stage.label, style = MaterialTheme.typography.bodyMedium)
                } else DocumentOfficeOpenFailure(workspace.officeOpenError ?: startup.failure?.message
                    ?: "办公组件未能就绪。请关闭当前文档后重新打开以获取错误信息。", onHome)
            }
        } else {
            val state by engine.state.collectAsState()
            if (state.source?.identity != document.id || state.status != DocumentOfficeEngineStatus.READY) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (workspace.busy) CircularProgressIndicator()
                    else DocumentOfficeOpenFailure(workspace.officeOpenError ?: state.error
                        ?: "文档画布不可用，请关闭后重新打开。", onHome)
                }
            } else {
                key(document.id) {
                    DocumentOfficeCanvas(engine, state, !workspace.busy, workspace::selectOfficePart, Modifier.weight(1f))
                }
            }
        }
        Text("字体由随包字体和系统字体提供；缺少原字体时，分页与换行可能不同。",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (exports) DocumentOfficeExportsDialog(workspace) { exports = false }
}

@Composable
private fun DocumentOfficeOpenFailure(message: String, onHome: () -> Unit) {
    Column(Modifier.padding(24.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
        Text("暂时无法显示文档", style = MaterialTheme.typography.titleMedium)
        SelectionContainer { Text(message, style = MaterialTheme.typography.bodyMedium) }
        Text("原文件未被修改。可以长按复制上面的错误信息。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onHome) { Text("返回工作台") }
    }
}

@Composable
private fun DocumentOfficeExportsDialog(workspace: DocumentWorkspace, onDismiss: () -> Unit) {
    var discard by remember { mutableStateOf<DocumentOfficeExportRecord?>(null) }
    LaunchedEffect(workspace) { workspace.refreshOfficeExports() }
    AlertDialog(onDismissRequest = { if (!workspace.busy) onDismiss() }, title = { Text("私有办公副本") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("这里保留导出时的固定副本与记录。删除仅释放应用私有空间，不删除原文件或已选择的外部目标。")
            if (workspace.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!workspace.busy && workspace.officeExportRecords.isEmpty()) Text("没有保留的办公输出")
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(workspace.officeExportRecords, key = { _, row -> row.token }) { _, row ->
                    Column {
                        Text("${row.output?.format?.extension?.uppercase() ?: "未知格式"} · ${row.token.takeLast(8)}", style = MaterialTheme.typography.titleSmall)
                        Text(when (row.state) {
                            DocumentOfficeDeliveryState.READY -> "私有副本已核验，尚未交付"
                            DocumentOfficeDeliveryState.UNCONFIRMED -> "交付结果未确认，请检查外部目标"
                            DocumentOfficeDeliveryState.DELIVERED -> "曾完成交付与回读；未再次检查外部目标"
                            DocumentOfficeDeliveryState.INVALID -> "记录未完成或已损坏，不能认定成功"
                        }, style = MaterialTheme.typography.bodySmall)
                        row.output?.let { Text("内容修订 ${it.contentRevision?.toString() ?: "未知"} · ${it.bytes} 字节", style = MaterialTheme.typography.bodySmall) }
                        row.target?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
                        TextButton(onClick = { discard = row }, enabled = !workspace.busy && workspace.pendingOfficeExport == null) { Text("删除私有副本") }
                        HorizontalDivider()
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss, enabled = !workspace.busy) { Text("关闭") } })
    discard?.let { row ->
        AlertDialog(onDismissRequest = { discard = null }, title = { Text("删除这个私有副本？") },
            text = { Text("将永久删除 ${row.token.takeLast(8)} 对应的私有文件与交付记录。若交付结果未确认，请先检查外部目标；删除后无法从这里恢复。") },
            confirmButton = { TextButton(onClick = { discard = null; workspace.discardOfficeExport(row.token) }, enabled = !workspace.busy) { Text("删除") } },
            dismissButton = { TextButton(onClick = { discard = null }) { Text("取消") } })
    }
}

@Composable
private fun DocumentOfficeCanvas(engine: DocumentOfficeEngine, state: DocumentOfficeEngineState, enabled: Boolean,
    selectPart: (Int) -> Unit, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var problem by remember { mutableStateOf<String?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var viewport by remember { mutableStateOf<DocumentOfficeViewport?>(null) }
    var viewportPart by remember { mutableIntStateOf(-1) }
    var pagePicker by remember { mutableStateOf(false) }
    var selectionEdge by remember { mutableStateOf<DocumentOfficeSelectionEdge?>(null) }
    var selecting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val selectionColor = MaterialTheme.colorScheme.primary
    val cache = remember(engine, state.generation) { DocumentOfficeTileCache<OfficeBitmap>(64L * 1024 * 1024) { it.bitmap.allocationByteCount } }
    var frame by remember(engine, state.generation) { mutableStateOf<OfficeFrame?>(null) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    // 失效会暂时清空 view；视口和缓存 owner 必须在该分支之外，否则每次刷新都会跳回文档开头。
    DisposableEffect(cache) { onDispose { cache.retain(-1, -1) } }
    // 只有可见、STARTED 的画布轮询；所有调用仍经唯一 OfficeThread。协程取消不是 native 中断。
    LaunchedEffect(engine, state.generation, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try {
                    if (engine.state.value.view == null) engine.refreshView(state.generation)
                    else engine.pollInvalidations(state.generation)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    problem = "页面同步失败，请关闭后重新打开文档。"
                    break
                }
                delay(250)
            }
        }
    }
    val view = state.view
    if (view == null) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (problem == null) CircularProgressIndicator() else Text(problem.orEmpty(), Modifier.padding(24.dp))
        }
        return
    }
    val geometry = view.geometry
    val density = LocalDensity.current.density
    val defaultScale = if (geometry.descriptor.type == DocumentOfficeType.CALC) density / 15.0
        else minOf(size.width.toDouble() / geometry.widthTwips, density / 15.0).coerceAtLeast(0.000001)
    val position = (viewport.takeIf { viewportPart == geometry.currentPart } ?: DocumentOfficeViewport(defaultScale))
        .bounded(size.width, size.height, geometry.widthTwips, geometry.heightTwips)
    fun move(next: DocumentOfficeViewport?) { viewportPart = geometry.currentPart; viewport = next }
    fun select(x: Float, y: Float) {
        if (!enabled || selecting || frame?.generation != view.generation || frame?.revision != view.renderRevision) return
        val request = position.selectionRequest(view, selectionEdge ?: return, x.toDouble(), y.toDouble()) ?: return
        selecting = true
        scope.launch {
            try { engine.selectText(request); problem = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { problem = "文字定位未完成；页面可能已更新，请重新选择。" }
            finally { selecting = false }
        }
    }
    // 淘汰后交给 Android/GC 释放，不能 recycle 仍可能被 RenderThread 的上一帧持有的 Bitmap。
    LaunchedEffect(view, position, size, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (size.width < 1 || size.height < 1) return@repeatOnLifecycle
            cache.retain(view.generation, view.renderRevision)
            val grid = DocumentOfficeTileGrid(geometry.widthTwips, geometry.heightTwips, 512, position.scale)
            val requests = grid.requests(view.generation, view.renderRevision, geometry.currentPart,
                floor(position.left).toInt(), floor(position.top).toInt(),
                ceil(size.width / position.scale).toInt().coerceAtLeast(1),
                ceil(size.height / position.scale).toInt().coerceAtLeast(1), 64)
            val visible = mutableListOf<OfficeBitmap>()
            problem = null
            try {
                for (request in requests) {
                    val key = grid.keyOf(geometry.currentPart, request)
                    val bitmap = cache.get(key) ?: run {
                        val tile = engine.renderTile(request) ?: return@repeatOnLifecycle
                        val result = withContext(Dispatchers.Default) {
                            Bitmap.createBitmap(request.pixelWidth, request.pixelHeight, Bitmap.Config.ARGB_8888).apply {
                                copyPixelsFromBuffer(ByteBuffer.wrap(tile.androidRgba()))
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        OfficeBitmap(request, result).also { cache.put(key, it) }
                    }
                    currentCoroutineContext().ensureActive()
                    val latest = engine.state.value
                    if (latest.generation != view.generation || latest.renderRevision != view.renderRevision || latest.view != view) return@repeatOnLifecycle
                    visible += bitmap
                    frame = OfficeFrame(view.generation, view.renderRevision, visible.toList())
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // 排队后失效属于正常换帧；只有同一修订仍然失败才向用户报告，不重放失败绘制。
                if (engine.state.value.view == view) problem = "页面绘制失败，请关闭后重新打开文档。"
            }
        }
    }
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Canvas(Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
                .semantics { contentDescription = if (selectionEdge == null) "${geometry.descriptor.type} 文档画布，可拖动和双指缩放" else "文字选择画布，点击设置所选端点" }
                .pointerInput(view.generation, view.renderRevision, position, selectionEdge, selecting, enabled) {
                    if (enabled && selectionEdge != null && !selecting) detectTapGestures { select(it.x, it.y) }
                }
                .pointerInput(geometry.currentPart, size, enabled, selectionEdge) {
                    if (enabled && selectionEdge == null) detectTransformGestures { focus, pan, zoom, _ ->
                        val current = (viewport.takeIf { viewportPart == geometry.currentPart } ?: DocumentOfficeViewport(defaultScale)).bounded(size.width, size.height, geometry.widthTwips, geometry.heightTwips)
                        move(current.transform(zoom.toDouble(), pan.x.toDouble(), pan.y.toDouble(), focus.x.toDouble(), focus.y.toDouble(),
                            defaultScale / 4, maxOf(defaultScale * 8, density / 3.0))
                            .bounded(size.width, size.height, geometry.widthTwips, geometry.heightTwips))
                    }
                }) {
                val currentFrame = frame
                if (currentFrame?.generation == state.generation && currentFrame.revision == state.renderRevision) {
                    drawIntoCanvas { canvas -> currentFrame.tiles.forEach { tile ->
                        val request = tile.request
                        val left = ((request.leftTwips - position.left) * position.scale).toFloat()
                        val top = ((request.topTwips - position.top) * position.scale).toFloat()
                        canvas.nativeCanvas.drawBitmap(tile.bitmap, null, RectF(left, top,
                            left + (request.widthTwips * position.scale).toFloat(), top + (request.heightTwips * position.scale).toFloat()), paint)
                    } }
                    if (selectionEdge != null) state.interaction?.let { interaction ->
                        fun rectangle(rect: DocumentOfficeInteractionRectangle, alpha: Float, cursor: Boolean = false) {
                            val x = ((rect.left - position.left) * position.scale).toFloat()
                            val y = ((rect.top - position.top) * position.scale).toFloat()
                            drawRect(selectionColor.copy(alpha = alpha), Offset(x, y),
                                Size(maxOf(if (cursor) 2.dp.toPx() else 1f, (rect.width * position.scale).toFloat()),
                                    (rect.height * position.scale).toFloat()))
                        }
                        interaction.selection.forEach { rectangle(it, .22f) }
                        if (interaction.cursorVisible) interaction.cursor?.let { rectangle(it, 1f, true) }
                        listOfNotNull(interaction.start, interaction.end).forEach { rect ->
                            drawCircle(selectionColor, 4.dp.toPx(), Offset(((rect.left - position.left) * position.scale).toFloat(),
                                ((rect.top.toLong() + rect.height - position.top) * position.scale).toFloat()))
                        }
                    }
                }
            }
            problem?.let { Text(it, Modifier.align(Alignment.TopCenter).padding(16.dp), color = MaterialTheme.colorScheme.error) }
        }
        HorizontalDivider()
        if (geometry.descriptor.canSelectText) {
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = selectionEdge == null, enabled = !selecting,
                    onClick = { selectionEdge = null }, label = { Text("浏览") }) }
                itemsIndexed(DocumentOfficeSelectionEdge.entries) { _, edge ->
                    FilterChip(selected = selectionEdge == edge, enabled = enabled && !selecting,
                        onClick = { selectionEdge = edge }, label = { Text(when (edge) {
                            DocumentOfficeSelectionEdge.RESET -> "定位光标"
                            DocumentOfficeSelectionEdge.START -> "选区起点"
                            DocumentOfficeSelectionEdge.END -> "选区终点"
                        }) })
                }
            }
            if (selectionEdge != null) Text(if (selecting) "正在定位文字…" else "点击正文设置位置；切回“浏览”可拖动页面。当前不会修改文字。",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (geometry.descriptor.type != DocumentOfficeType.WRITER) {
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(geometry.partNames, key = { index, _ -> index }) { index, name ->
                    FilterChip(selected = index == geometry.currentPart, enabled = enabled,
                        onClick = { if (index != geometry.currentPart) selectPart(index) },
                        label = { Text("${index + 1}  $name", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            DocumentIconButton("缩小", Icons.Outlined.ZoomOut, enabled) { move(position.transform(.8, 0.0, 0.0, size.width / 2.0, size.height / 2.0, defaultScale / 4, maxOf(defaultScale * 8, density / 3.0))) }
            TextButton(onClick = { move(null) }, enabled = enabled) { Text("适合视图") }
            DocumentIconButton("放大", Icons.Outlined.ZoomIn, enabled) { move(position.transform(1.25, 0.0, 0.0, size.width / 2.0, size.height / 2.0, defaultScale / 4, maxOf(defaultScale * 8, density / 3.0))) }
            if (geometry.descriptor.type != DocumentOfficeType.WRITER) {
                DocumentIconButton("上一页", Icons.AutoMirrored.Outlined.KeyboardArrowLeft, enabled && geometry.currentPart > 0) { selectPart(geometry.currentPart - 1) }
                Text("${geometry.currentPart + 1} / ${geometry.descriptor.partCount}", style = MaterialTheme.typography.labelMedium)
                DocumentIconButton("下一页", Icons.AutoMirrored.Outlined.KeyboardArrowRight, enabled && geometry.currentPart + 1 < geometry.descriptor.partCount) { selectPart(geometry.currentPart + 1) }
            } else TextButton(onClick = { pagePicker = true }, enabled = enabled) { Text("${geometry.pages.size} 页 · 跳转") }
        }
    }
    if (pagePicker) AlertDialog(onDismissRequest = { pagePicker = false }, title = { Text("跳转到页面") }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            itemsIndexed(geometry.pages) { index, page ->
                TextButton(onClick = {
                    move(position.copy(left = page.left.toDouble(), top = page.top.toDouble())
                        .bounded(size.width, size.height, geometry.widthTwips, geometry.heightTwips))
                    pagePicker = false
                }, modifier = Modifier.fillMaxWidth()) { Text("第 ${index + 1} 页") }
            }
        }
    }, confirmButton = { TextButton(onClick = { pagePicker = false }) { Text("关闭") } })
}
