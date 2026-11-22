package com.kiyori.feature.documents

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.ui.components.KiyoriAlertDialog
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class OfficeBitmap(val request: DocumentOfficeTileRequest, val bitmap: Bitmap)
private data class OfficeFrame(val generation: Long, val revision: Long, val tiles: List<OfficeBitmap>)

/**
 * 办公画布的内容区。顶栏、底栏、抽屉与模式状态归 [DocumentViewerScreen]；
 * 这里只负责「组件是否就绪、文档是否就绪、画布」这三段，以及失败时可复制的原因。
 */
@Composable
internal fun DocumentOfficeContent(workspace: DocumentWorkspace, onHome: () -> Unit, navigation: DocumentCanvasNavigation,
    showZipper: Boolean, onScroll: (Float, Boolean) -> Unit, onTap: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val document = workspace.document ?: return
    val engine = workspace.officeEngine
    val startup by DocumentOfficeRuntime.state.collectAsState()
    Column(modifier.fillMaxSize()) {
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
                    DocumentOfficeCanvas(engine, state, !workspace.busy, workspace::selectOfficePart,
                        navigation, showZipper, onScroll, onTap, Modifier.weight(1f))
                }
            }
        }
    }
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
internal fun DocumentOfficeExportsDialog(workspace: DocumentWorkspace, onDismiss: () -> Unit) {
    var discard by remember { mutableStateOf<DocumentOfficeExportRecord?>(null) }
    var discardDelivered by remember { mutableStateOf(false) }
    LaunchedEffect(workspace) { workspace.refreshOfficeExports() }
    KiyoriAlertDialog(onDismissRequest = { if (!workspace.busy) onDismiss() }, title = { Text("私有办公副本") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("这里保留导出时的固定副本与记录。删除仅释放应用私有空间，不删除原文件或已选择的外部目标。")
            workspace.officeExportUsage?.let { usage ->
                Text("已占用 ${usage.count} / ${usage.countLimit} 项 · ${usage.megabytes} MiB / ${usage.byteLimit / (1024 * 1024)} MiB",
                    style = MaterialTheme.typography.bodySmall)
                Text("任一项达到上限只会阻止新的导出，不会阻止打开文档。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (workspace.officeExportRecords.any { it.state == DocumentOfficeDeliveryState.DELIVERED }) {
                TextButton(onClick = { discardDelivered = true }, enabled = !workspace.busy && workspace.pendingOfficeExport == null) {
                    Text("清理全部已交付副本")
                }
            }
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
        KiyoriAlertDialog(onDismissRequest = { discard = null }, title = { Text("删除这个私有副本？") },
            text = { Text("将永久删除 ${row.token.takeLast(8)} 对应的私有文件与交付记录。若交付结果未确认，请先检查外部目标；删除后无法从这里恢复。") },
            confirmButton = { TextButton(onClick = { discard = null; workspace.discardOfficeExport(row.token) }, enabled = !workspace.busy, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除") } },
            dismissButton = { TextButton(onClick = { discard = null }) { Text("取消") } })
    }
    if (discardDelivered) KiyoriAlertDialog(onDismissRequest = { discardDelivered = false }, title = { Text("清理全部已交付副本？") },
        text = { Text("只删除记录为「曾完成交付与回读」的私有副本。未确认与损坏的记录不在此列，仍需逐个确认。删除不会检查或改动外部目标。") },
        confirmButton = { TextButton(onClick = { discardDelivered = false; workspace.discardDeliveredOfficeExports() }, enabled = !workspace.busy) { Text("清理") } },
        dismissButton = { TextButton(onClick = { discardDelivered = false }) { Text("取消") } })
}

@Composable
private fun DocumentOfficeCanvas(engine: DocumentOfficeEngine, state: DocumentOfficeEngineState, enabled: Boolean,
    selectPart: (Int) -> Unit, navigation: DocumentCanvasNavigation, showZipper: Boolean,
    onScroll: (Float, Boolean) -> Unit, onTap: (Boolean) -> Unit, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var problem by remember { mutableStateOf<String?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var viewport by remember { mutableStateOf<DocumentOfficeViewport?>(null) }
    var viewportPart by remember { mutableIntStateOf(-1) }
    var rawGesture by remember { mutableStateOf<DocumentOfficeViewport?>(null) }
    var rebound by remember { mutableStateOf<Job?>(null) }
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
    DisposableEffect(navigation) { onDispose { navigation.snapshot = DocumentCanvasNavigationSnapshot() } }
    val view = state.view
    if (view == null) {
        SideEffect { navigation.snapshot = navigation.snapshot.copy(facts = navigation.snapshot.facts.copy(ready = false),
            invoke = {}, seek = {}, selectPart = {}, canSelectText = false, selectTextMode = {},
            locate = { DocumentCellJumpResult(false, "工作表正在刷新，请稍后定位") }) }
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (problem == null) CircularProgressIndicator() else Text(problem.orEmpty(), Modifier.padding(24.dp))
        }
        LaunchedEffect(Unit) { rebound?.cancel(); rawGesture = null }
        return
    }
    val geometry = view.geometry
    val density = LocalDensity.current.density
    val writer = geometry.descriptor.type == DocumentOfficeType.WRITER
    val slides = geometry.descriptor.type == DocumentOfficeType.IMPRESS
    val defaultScale = when {
        writer -> documentOfficeFitScale(size.width.coerceAtLeast(1), geometry.pages)
        geometry.descriptor.type == DocumentOfficeType.CALC -> density / 15.0
        else -> (size.width.coerceAtLeast(1).toDouble() / geometry.widthTwips).coerceAtLeast(.000001)
    }
    // Writer 与 Impress 的最小比例都是“整页适合宽度”：到达最小时左右边界
    // 与手机视口重合，禁止把固定版式页面拖成横向空白；Calc 仍允许缩小到工作表级别。
    val presentation = if (slides) DocumentPresentationLayout(geometry.widthTwips, geometry.heightTwips, geometry.descriptor.partCount) else null
    val minimum = if (writer || slides) defaultScale else defaultScale / 4
    val maximum = maxOf(defaultScale * 8, density / 3.0)
    val initial = DocumentOfficeViewport(defaultScale, if (writer) geometry.pages.first().left.toDouble() else 0.0)
    fun bounded(next: DocumentOfficeViewport): DocumentOfficeViewport = when {
        writer -> next.paperBounded(size.width, size.height, geometry.heightTwips, geometry.pages)
        presentation != null -> presentation.bounded(next, size.width, size.height)
        else -> next.bounded(size.width, size.height, geometry.widthTwips, geometry.heightTwips, geometry.sheet)
    }
    val position = (viewport.takeIf { viewportPart == geometry.currentPart } ?: initial).let {
        val scaled = it.copy(scale = it.scale.coerceIn(minimum, maximum))
        // 垂直回弹保留；横向纸框约束每一帧都成立，包含捏合与显隐后的重新测量。
        if (writer) scaled.paperBounded(size.width, size.height, geometry.heightTwips, geometry.pages).copy(top = scaled.top)
        else bounded(scaled)
    }
    fun move(next: DocumentOfficeViewport) { viewportPart = geometry.currentPart; viewport = next }
    fun navigate(next: DocumentOfficeViewport) { rebound?.cancel(); rawGesture = null; move(bounded(next)) }
    LaunchedEffect(view.generation, geometry.currentPart, size, geometry.widthTwips, geometry.heightTwips) {
        rebound?.cancel(); rawGesture = null
        move(bounded(position))
    }
    val pageIndex = if (writer) documentOfficePageAt(position.top, geometry.pages) else presentation?.partAt(position.top) ?: geometry.currentPart
    val pageCount = if (writer) geometry.pages.size else geometry.descriptor.partCount
    fun page(index: Int) {
        if (writer) geometry.pages.getOrNull(index)?.let { navigate(position.copy(left = it.left.toDouble(), top = it.top.toDouble())) }
        else if (presentation != null) navigate(position.copy(top = index.coerceIn(0, pageCount - 1).toDouble() * presentation.height))
        else selectPart(index)
    }
    val sheetBounds = geometry.sheet?.let { documentSheetBounds(it, size.width, size.height, position.scale) }
    val facts = DocumentNavigationFacts(ready = size.width > 0 && size.height > 0, busy = !enabled || selecting,
        index = pageIndex, count = pageCount, scale = position.scale, minimum = minimum, maximum = maximum)
    SideEffect {
        navigation.snapshot = DocumentCanvasNavigationSnapshot(facts,
            partNames = if (writer || slides) emptyList() else geometry.partNames,
            invoke = { action -> when (action) {
                DocumentNavigationAction.ZOOM_OUT -> navigate(position.transform(.8, 0.0, 0.0, size.width / 2.0, size.height / 2.0, minimum, maximum))
                DocumentNavigationAction.ZOOM_IN -> navigate(position.transform(1.25, 0.0, 0.0, size.width / 2.0, size.height / 2.0, minimum, maximum))
                DocumentNavigationAction.FIT -> navigate(initial)
                DocumentNavigationAction.PREVIOUS -> page(pageIndex - 1)
                DocumentNavigationAction.NEXT -> page(pageIndex + 1)
                else -> Unit
            } }, seek = { page(documentOfficePageFromFraction(it, pageCount)) },
            selectPart = { if (it != geometry.currentPart) selectPart(it) },
            usedRange = geometry.sheet?.let { "已用范围 A1:${documentCellLabel(it.lastUsed)}" },
            locate = { address ->
                if (!enabled || engine.state.value.view != view) DocumentCellJumpResult(false, "工作表已变化，请等待页面刷新后重新定位")
                else try {
                    val sheet = requireNotNull(geometry.sheet) { "当前不是工作表" }
                    val target = documentSheetLocate(sheet, documentCellAddress(address), position, size.width, size.height)
                    navigate(target.viewport)
                    DocumentCellJumpResult(true, target.note)
                } catch (failure: IllegalArgumentException) { DocumentCellJumpResult(false, failure.message) }
            }, canSelectText = geometry.descriptor.canSelectText && enabled && !selecting,
            selectionEdge = selectionEdge, selectTextMode = { if (enabled && !selecting) selectionEdge = it })
    }
    LaunchedEffect(position.top) { onScroll(0f, position.top <= 0) }
    // 回弹持有在 view==null 分支之外；新触摸中止旧动画，原始手势坐标不重复施加阻尼。
    val beginGesture by rememberUpdatedState(newValue = {
        rebound?.cancel()
        rawGesture = position
    })
    val endGesture by rememberUpdatedState(newValue = {
        rawGesture = null
        val from = viewport ?: position
        val target = bounded(from)
        rebound = scope.launch { animate(0f, 1f, animationSpec = tween(220)) { value, _ -> move(documentOfficeRebound(from, target, value)) } }
    })
    val transformGesture by rememberUpdatedState(newValue = { focus: Offset, pan: Offset, zoom: Float ->
        val current = rawGesture ?: position
        val next = current.transform(zoom.toDouble(), pan.x.toDouble(), pan.y.toDouble(), focus.x.toDouble(), focus.y.toDouble(), minimum, maximum)
        rawGesture = next
        move(if (writer) next.paperBounded(size.width, size.height, geometry.heightTwips, geometry.pages, resistVertical = true) else bounded(next))
        onScroll(pan.y, (viewport ?: next).top <= 0)
    })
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
            val grid = DocumentOfficeTileGrid(sheetBounds?.width ?: geometry.widthTwips, sheetBounds?.height ?: geometry.heightTwips, 512, position.scale)
            val requests = presentation?.requests(view, position, size.width, size.height) ?: grid.requests(view.generation, view.renderRevision, geometry.currentPart,
                floor(position.left).toInt().coerceAtLeast(0), floor(position.top).toInt().coerceAtLeast(0),
                ceil(size.width / position.scale).toInt().coerceAtLeast(1),
                ceil(size.height / position.scale).toInt().coerceAtLeast(1), 64)
            val visible = mutableListOf<OfficeBitmap>()
            problem = null
            try {
                if (requests.isEmpty()) frame = OfficeFrame(view.generation, view.renderRevision, emptyList())
                for (request in requests) {
                    val key = grid.keyOf(request.part, request)
                    val bitmap = cache.get(key) ?: run {
                        val tile = engine.renderTile(request) ?: return@repeatOnLifecycle
                        val result = withContext(Dispatchers.Default) {
                            createBitmap(request.pixelWidth, request.pixelHeight, Bitmap.Config.ARGB_8888).apply {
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
                    if (enabled && !selecting) detectTapGestures {
                        onTap(selectionEdge != null)
                        if (selectionEdge != null) select(it.x, it.y)
                    }
                }
                .pointerInput(geometry.currentPart, size, enabled, selectionEdge) {
                    if (enabled && selectionEdge == null) detectTransformGestures { focus, pan, zoom, _ -> transformGesture(focus, pan, zoom) }
                }.pointerInput(geometry.currentPart, enabled, selectionEdge) {
                    if (enabled && selectionEdge == null) awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        beginGesture()
                        do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed })
                        endGesture()
                    }
                }) {
                val currentFrame = frame
                if (currentFrame?.generation == state.generation && currentFrame.revision == state.renderRevision) {
                    drawIntoCanvas { canvas -> currentFrame.tiles.forEach { tile ->
                        val request = tile.request
                        val left = ((request.leftTwips - position.left) * position.scale).toFloat()
                        val top = ((request.topTwips + (presentation?.let { request.part.toDouble() * it.height } ?: 0.0) - position.top) * position.scale).toFloat()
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
            if (showZipper) {
                val maximumTop = sheetBounds?.maximumTop ?: ((presentation?.totalHeight ?: geometry.heightTwips.toDouble()) - size.height / position.scale).coerceAtLeast(0.0)
                val zipper = documentViewerZipperItem(facts, maximumTop)
                DocumentViewerZipper(documentOfficeScrollFraction(position.top, maximumTop), zipper,
                    { navigate(position.copy(top = documentOfficeScrollTop(it, maximumTop))) }, modifier = Modifier.align(Alignment.CenterEnd))
            }
            problem?.let { Text(it, Modifier.align(Alignment.TopCenter).padding(16.dp), color = MaterialTheme.colorScheme.error) }
        }
    }
}
