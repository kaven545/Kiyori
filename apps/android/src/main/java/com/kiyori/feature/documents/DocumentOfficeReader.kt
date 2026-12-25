package com.kiyori.feature.documents

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSearchField
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private data class OfficeBitmap(val request: DocumentOfficeTileRequest, val bitmap: Bitmap)

/**
 * 办公画布的内容区。顶栏、底栏、抽屉与模式状态归 [DocumentViewerScreen]；
 * 这里负责「组件是否就绪、文档是否就绪、画布」这三段，以及失败时可复制的原因。
 */
@Composable
internal fun DocumentOfficeContent(
    workspace: DocumentWorkspace,
    onHome: () -> Unit,
    navigation: DocumentCanvasNavigation,
    showZipper: Boolean,
    onScroll: (Float, Boolean) -> Unit,
    onTap: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    editMode: Boolean = false,
    onRequestPageJump: () -> Unit = {},
    onRequestKeyboard: () -> Unit = {},
    composingText: String = "",
    onSelectionCommand: (String, Map<String, DocumentOfficeArgument>) -> Unit = { _, _ -> },
    onSelectionAnnotation: () -> Unit = {},
) {
    val document = workspace.document ?: return
    val engine = workspace.officeEngine
    val startup by DocumentOfficeRuntime.state.collectAsState()
    Column(modifier.fillMaxSize()) {
        if (engine == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (workspace.busy) DocumentOfficeLoadingCard(startup.stage.label, startup.stage.code)
                else DocumentOfficeOpenFailure(
                    workspace.officeOpenError ?: startup.failure?.message
                        ?: "办公组件未能就绪。请关闭当前文档后重新打开以获取错误信息。",
                    onHome,
                )
            }
        } else {
            val state by engine.state.collectAsState()
            if (state.source?.identity != document.id || state.status != DocumentOfficeEngineStatus.READY) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (workspace.busy || state.status == DocumentOfficeEngineStatus.LOADING) {
                        DocumentOfficeLoadingCard("正在解析页面布局…", "OPEN")
                    } else {
                        DocumentOfficeOpenFailure(
                            workspace.officeOpenError ?: state.error
                                ?: "文档画布不可用，请关闭后重新打开。",
                            onHome,
                        )
                    }
                }
            } else {
                key(document.id) {
                    DocumentOfficeCanvas(
                        bottomInset = bottomInset,
                        engine = engine,
                        state = state,
                        enabled = !workspace.busy,
                        editMode = editMode,
                        mobileLayout = workspace.officeFlowLayout,
                        onViewport = { width, height, density, fontScale ->
                            workspace.updateOfficeCanvasViewport(document.id, state.generation, width, height, density, fontScale)
                        },
                        selectPart = workspace::selectOfficePart,
                        navigation = navigation,
                        showZipper = showZipper,
                        onScroll = onScroll,
                        onTap = onTap,
                        onRequestPageJump = onRequestPageJump,
                        onRequestKeyboard = onRequestKeyboard,
                        composingText = composingText,
                        onSelectionCommand = onSelectionCommand,
                        onSelectionAnnotation = onSelectionAnnotation,
                        ink = workspace.inkState,
                        inkPreferences = workspace.inkPreferences,
                        onInkStroke = workspace::addInkStroke,
                        onEraseInk = workspace::eraseInkStroke,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DocumentOfficeLoadingCard(label: String, badge: String) {
    Column(
        Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CircularProgressIndicator(strokeWidth = 3.dp)
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(
            "正在准备高清原生页面 · $badge",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DocumentOfficeOpenFailure(message: String, onHome: () -> Unit) {
    Column(Modifier.padding(24.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
        Text("暂时无法显示文档", style = MaterialTheme.typography.titleMedium)
        SelectionContainer { Text(message, style = MaterialTheme.typography.bodyMedium) }
        Text(
            "原文件未被修改。可以长按复制上面的错误信息。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                Text(
                    "已占用 ${usage.count} / ${usage.countLimit} 项 · ${usage.megabytes} MiB / ${usage.byteLimit / (1024 * 1024)} MiB",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "任一项达到上限只会阻止新的导出，不会阻止打开文档。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (workspace.officeExportRecords.any { it.state == DocumentOfficeDeliveryState.DELIVERED }) {
                TextButton(
                    onClick = { discardDelivered = true },
                    enabled = !workspace.busy && workspace.pendingOfficeExport == null,
                ) { Text("清理全部已交付副本") }
            }
            if (workspace.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!workspace.busy && workspace.officeExportRecords.isEmpty()) Text("没有保留的办公输出")
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(workspace.officeExportRecords, key = { _, row -> row.token }) { _, row ->
                    Column {
                        Text(
                            "${row.output?.format?.extension?.uppercase() ?: "未知格式"} · ${row.token.takeLast(8)}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            when (row.state) {
                                DocumentOfficeDeliveryState.READY -> "私有副本已核验，尚未交付"
                                DocumentOfficeDeliveryState.UNCONFIRMED -> "交付结果未确认，请检查外部目标"
                                DocumentOfficeDeliveryState.DELIVERED -> "曾完成交付与回读；未再次检查外部目标"
                                DocumentOfficeDeliveryState.INVALID -> "记录未完成或已损坏，不能认定成功"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        row.output?.let {
                            Text("内容修订 ${it.contentRevision?.toString() ?: "未知"} · ${it.bytes} 字节", style = MaterialTheme.typography.bodySmall)
                        }
                        row.target?.let {
                            Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(
                            onClick = { discard = row },
                            enabled = !workspace.busy && workspace.pendingOfficeExport == null,
                        ) { Text("删除私有副本") }
                        HorizontalDivider()
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss, enabled = !workspace.busy) { Text("关闭") } })
    discard?.let { row ->
        KiyoriAlertDialog(
            onDismissRequest = { discard = null },
            title = { Text("删除这个私有副本？") },
            text = {
                Text("将永久删除 ${row.token.takeLast(8)} 对应的私有文件与交付记录。若交付结果未确认，请先检查外部目标；删除后无法从这里恢复。")
            },
            confirmButton = {
                TextButton(
                    onClick = { discard = null; workspace.discardOfficeExport(row.token) },
                    enabled = !workspace.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { discard = null }) { Text("取消") } },
        )
    }
    if (discardDelivered) KiyoriAlertDialog(
        onDismissRequest = { discardDelivered = false },
        title = { Text("清理全部已交付副本？") },
        text = { Text("只删除记录为「曾完成交付与回读」的私有副本。未确认与损坏的记录不在此列，仍需逐个确认。删除不会检查或改动外部目标。") },
        confirmButton = {
            TextButton(
                onClick = { discardDelivered = false; workspace.discardDeliveredOfficeExports() },
                enabled = !workspace.busy,
            ) { Text("清理") }
        },
        dismissButton = { TextButton(onClick = { discardDelivered = false }) { Text("取消") } },
    )
}

/** 连续桌面与工具避让共用一个表面，避免 padding 外泄露宿主底色。 */
@Composable
internal fun DocumentOfficeCanvasFrame(
    deskColor: Color,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    // 先绘制连续桌面，再为浮动控件保留视口；反过来会在胶囊下露出一整条宿主底色。
    Box(modifier.fillMaxSize().background(deskColor).padding(bottom = bottomInset), content = content)
}

/**
 * 具有旧修订保帧的有界办公画布，真实闪烁和帧率仍需设备验证：
 * - Word / PPT：整页底图 + 后台按预算向外预热 + 放大后按 768px 量化档位叠加高清细节层。
 * - Excel：768px 大瓦片 + 周边一屏 Overscan 预渲染 + 实时同步行列标题（A/B/C 与 1/2/3）+ 定位单元格高亮。
 * - 全格式支持：2D 惯性甩动、流畅双指缩放、双击智能缩放、浮动页码/缩放胶囊与瞬时失效保帧。
 */
@Composable
private fun DocumentOfficeCanvas(
    bottomInset: Dp,
    engine: DocumentOfficeEngine,
    state: DocumentOfficeEngineState,
    enabled: Boolean,
    editMode: Boolean,
    mobileLayout: Boolean,
    onViewport: (Int, Int, Float, Float) -> Unit,
    selectPart: (Int) -> Unit,
    navigation: DocumentCanvasNavigation,
    showZipper: Boolean,
    onScroll: (Float, Boolean) -> Unit,
    onTap: (Boolean) -> Unit,
    onRequestPageJump: () -> Unit,
    onRequestKeyboard: () -> Unit,
    composingText: String,
    onSelectionCommand: (String, Map<String, DocumentOfficeArgument>) -> Unit,
    onSelectionAnnotation: () -> Unit,
    ink: DocumentInkState,
    inkPreferences: DocumentInkPreferences,
    onInkStroke: (DocumentInkStroke) -> Unit,
    onEraseInk: (Int, List<DocumentInkPoint>) -> Unit,
    modifier: Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val darkTheme = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val densityObj = LocalDensity.current
    val density = densityObj.density
    val wholePageBudgetBytes = remember(context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        if (manager != null) {
            manager.getMemoryInfo(info)
            documentOfficeWholePageBudgetBytes(info.totalMem)
        } else OFFICE_WHOLE_PAGE_CACHE_BYTES
    }
    var problem by remember { mutableStateOf<String?>(null) }
    var inkDraft by remember { mutableStateOf<DocumentInkStroke?>(null) }
    LaunchedEffect(inkPreferences, state.generation, state.renderRevision) { inkDraft = null }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var viewport by remember { mutableStateOf<DocumentOfficeViewport?>(null) }
    var viewportPart by remember { mutableIntStateOf(-1) }
    var rawGesture by remember { mutableStateOf<DocumentOfficeViewport?>(null) }
    var isGesturing by remember { mutableStateOf(false) }
    var isPinching by remember { mutableStateOf(false) }
    var activeAnimJob by remember { mutableStateOf<Job?>(null) }
    var pendingSingleTapJob by remember { mutableStateOf<Job?>(null) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    var lastTapOffset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(state.source?.identity, state.generation, size, density, densityObj.fontScale) {
        onViewport(size.width, size.height, density, densityObj.fontScale)
    }
    var selectionEdge by remember { mutableStateOf<DocumentOfficeSelectionEdge?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var draggingHandle by remember { mutableStateOf<DocumentOfficeSelectionEdge?>(null) }
    var showHeaders by remember { mutableStateOf(true) }
    var canvasTint by remember { mutableStateOf(DocumentCanvasTint.NONE) }
    val eyeCareFilter = canvasTint != DocumentCanvasTint.NONE
    var highlightedCell by remember { mutableStateOf<DocumentCellAddress?>(null) }
    var cursorBlinkVisible by remember { mutableStateOf(true) }
    var hudVisible by remember { mutableStateOf(false) }
    var hudZoomVisible by remember { mutableStateOf(false) }
    var hudInteractionCounter by remember { mutableIntStateOf(0) }
    var preRenderedPages by remember { mutableIntStateOf(0) }
    var lastContentEditTick by remember(engine, state.generation) { mutableLongStateOf(0L) }
    var lastWholePageWidthPx by remember(engine, state.generation) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val selectionColor = MaterialTheme.colorScheme.primary
    val store = remember(engine, state.generation, wholePageBudgetBytes) {
        DocumentOfficeBitmapStore<OfficeBitmap>(
            wholePageMaxBytes = wholePageBudgetBytes,
            detailTileMaxBytes = OFFICE_DETAIL_TILE_CACHE_BYTES,
        ) { it.bitmap.allocationByteCount }
    }
    var renderTick by remember(engine, state.generation) { mutableIntStateOf(0) }
    var lastValidView by remember(engine, state.generation) { mutableStateOf<DocumentOfficeView?>(null) }
    var lastValidInteraction by remember(engine, state.generation) { mutableStateOf<DocumentOfficeInteraction?>(null) }
    var lastValidMobileLayout by remember(engine, state.generation) { mutableStateOf(mobileLayout) }
    // 原生确认与新几何之间仍显示旧帧时，必须沿用旧帧的版式比例，不能提前按手机比例放大分页底图。
    val renderMobileLayout = if (state.view == null) lastValidMobileLayout else mobileLayout
    LaunchedEffect(renderMobileLayout, density, densityObj.fontScale) {
        activeAnimJob?.cancel()
        pendingSingleTapJob?.cancel()
        rawGesture = null
        isGesturing = false
        isPinching = false
        viewport = null
        viewportPart = -1
        lastValidInteraction = null
        // 切换原始分页 <-> 手机流式时清理旧版式过渡图，防止不同宽高比的页面被拉伸错位。
        store.clearFallback()
        renderTick++
    }
    LaunchedEffect(state.contentRevision) {
        if (state.contentRevision > 0L) lastContentEditTick = android.os.SystemClock.uptimeMillis()
    }
    val bitmapPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG) }
    val paperShadowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
        }
    }
    val paperBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
    }
    val headerTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 11f * density
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }
    val slideBadgeBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(145, 24, 28, 36) }
    }
    val slideBadgeTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 11f * density
            typeface = Typeface.DEFAULT_BOLD
        }
    }
    val composingBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(235, 32, 35, 42) }
    }
    val composingTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 13f * density
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }

    LaunchedEffect(state.view, mobileLayout) { state.view?.let {
        lastValidView = it
        lastValidMobileLayout = mobileLayout
    } }
    LaunchedEffect(state.interaction) {
        state.interaction?.let { lastValidInteraction = it }
    }

    DisposableEffect(store) { onDispose { store.retain(-1, -1) } }

    // 轮询失效：编辑/选区态 450ms 响应（有排队编辑时让路），纯阅读态 2500ms 轻轮询，避免无故打断一次性预渲染。
    LaunchedEffect(engine, state.generation, lifecycle, editMode, selectionEdge) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val interval = if (editMode || selectionEdge != null) 450L else 2500L
            while (isActive) {
                try {
                    if (engine.state.value.pendingEditCount == 0) {
                        engine.pollInvalidations(state.generation)
                        // 同一轮轮询内刷新几何，不额外等待下一个轮询周期。
                        if (engine.state.value.view == null && engine.state.value.pendingEditCount == 0) {
                            engine.refreshView(state.generation)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    problem = "页面同步失败，请关闭后重新打开文档。"
                    break
                }
                delay(interval)
            }
        }
    }

    DisposableEffect(navigation) { onDispose { navigation.snapshot = DocumentCanvasNavigationSnapshot() } }

    val activeInteraction = state.interaction ?: lastValidInteraction

    // 打字期间保持光标常亮不闪烁，停顿 450ms 后恢复平滑呼吸闪烁，贴近原生编辑手感。
    LaunchedEffect(editMode, activeInteraction?.cursor, activeInteraction?.cursorVisible, state.contentRevision, composingText, isGesturing) {
        if (editMode && activeInteraction?.cursor != null && activeInteraction.cursorVisible && !isGesturing) {
            cursorBlinkVisible = true
            if (composingText.isNotEmpty()) return@LaunchedEffect
            val sinceEdit = android.os.SystemClock.uptimeMillis() - lastContentEditTick
            if (sinceEdit in 0L..449L) delay(450L - sinceEdit)
            while (isActive) {
                delay(530)
                cursorBlinkVisible = !cursorBlinkVisible
            }
        } else {
            cursorBlinkVisible = true
        }
    }

    // 浮动页码与缩放胶囊在停止滑动 1.6 秒后自动淡出。
    LaunchedEffect(hudInteractionCounter) {
        if (hudInteractionCounter > 0) {
            hudVisible = true
            delay(1600)
            hudVisible = false
            hudZoomVisible = false
        }
    }

    val view = state.view ?: lastValidView
    val renderReady = state.view != null && state.view.renderRevision == state.renderRevision
    DisposableEffect(store, state.generation, state.renderRevision, renderReady) {
        if (renderReady) store.retain(state.generation, state.renderRevision)
        onDispose { }
    }
    if (view == null) {
        LaunchedEffect(navigation) {
            navigation.snapshot = navigation.snapshot.copy(
                facts = navigation.snapshot.facts.copy(ready = false),
                invoke = {},
                seek = {},
                jumpToPage = {},
                selectPart = {},
                canSelectText = false,
                selectTextMode = {},
                locate = { DocumentCellJumpResult(false, "工作表正在刷新，请稍后定位") },
            )
        }
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (problem == null) DocumentOfficeLoadingCard("正在准备文档页面…", "VIEW")
            else Text(problem.orEmpty(), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
        }
        LaunchedEffect(Unit) { activeAnimJob?.cancel(); rawGesture = null }
        return
    }

    val geometry = view.geometry
    val writer = geometry.descriptor.type == DocumentOfficeType.WRITER
    val slides = geometry.descriptor.type == DocumentOfficeType.IMPRESS
    val calc = geometry.descriptor.type == DocumentOfficeType.CALC
    val hasSheetHeaders = calc && showHeaders && geometry.sheet != null
    val headerLeftPx = if (hasSheetHeaders) with(densityObj) { 42.dp.toPx() } else 0f
    val headerTopPx = if (hasSheetHeaders) with(densityObj) { 26.dp.toPx() } else 0f
    val contentWidth = (size.width - headerLeftPx.roundToInt()).coerceAtLeast(1)
    val contentHeight = (size.height - headerTopPx.roundToInt()).coerceAtLeast(1)

    val presentation = remember(slides, geometry.widthTwips, geometry.heightTwips, geometry.descriptor.partCount) {
        if (slides) {
            val gap = (geometry.heightTwips * 0.045).roundToInt().coerceAtLeast(360)
            DocumentPresentationLayout(geometry.widthTwips, geometry.heightTwips, geometry.descriptor.partCount, gap)
        } else null
    }
    val defaultScale = when {
        writer && renderMobileLayout -> documentOfficeMobileFitScale(contentWidth, geometry.paperWidth, density, densityObj.fontScale)
        writer -> contentWidth.toDouble() / geometry.paperWidth
        calc -> density / 15.0
        else -> (contentWidth.toDouble() / geometry.widthTwips).coerceAtLeast(.000001)
    }
    val minimum = if (writer) defaultScale / 2 else if (slides) defaultScale else defaultScale / 4
    val maximum = maxOf(defaultScale * 8, density / 2.5)
    val initial = DocumentOfficeViewport(defaultScale)

    fun bounded(next: DocumentOfficeViewport): DocumentOfficeViewport = when {
        writer -> next.paperBounded(contentWidth, contentHeight, geometry.heightTwips, geometry.pages, referenceWidth = geometry.paperWidth)
        presentation != null -> presentation.bounded(next, contentWidth, contentHeight)
        else -> next.bounded(contentWidth, contentHeight, geometry.widthTwips, geometry.heightTwips, geometry.sheet)
    }

    val position = (viewport.takeIf { viewportPart == geometry.currentPart } ?: initial).let {
        val scaled = it.copy(scale = it.scale.coerceIn(minimum, maximum))
        if (writer) scaled.paperBounded(contentWidth, contentHeight, geometry.heightTwips, geometry.pages, referenceWidth = geometry.paperWidth).copy(top = scaled.top)
        else bounded(scaled)
    }

    fun inkPoint(point: Offset): Pair<Int, DocumentInkPoint>? {
        val x = position.left + point.x / position.scale
        val y = position.top + point.y / position.scale
        val index: Int
        val left: Double
        val top: Double
        val width: Int
        val height: Int
        if (writer) {
            index = documentOfficePageAt(y, geometry.pages)
            val page = geometry.pages[index]
            left = documentOfficePageLeft(page, geometry.paperWidth); top = page.top.toDouble(); width = page.width; height = page.height
        } else if (presentation != null) {
            index = presentation.partAt(y); left = 0.0; top = presentation.slideTop(index); width = presentation.width; height = presentation.height
        } else return null
        val px = ((x - left) / width).toFloat(); val py = ((y - top) / height).toFloat()
        if (px !in 0f..1f || py !in 0f..1f) return null
        return index to DocumentInkPoint(px, py)
    }
    val latestInkPoint by rememberUpdatedState(::inkPoint)

    fun move(next: DocumentOfficeViewport) {
        viewportPart = geometry.currentPart
        viewport = next
    }

    fun navigate(next: DocumentOfficeViewport) {
        activeAnimJob?.cancel()
        rawGesture = null
        move(bounded(next))
        hudInteractionCounter++
    }

    LaunchedEffect(view.generation, geometry.currentPart, size, geometry.widthTwips, geometry.heightTwips, showHeaders) {
        activeAnimJob?.cancel()
        rawGesture = null
        move(bounded(position))
    }

    val pageIndex = if (writer) documentOfficePageAt(position.top, geometry.pages)
    else presentation?.partAt(position.top) ?: geometry.currentPart
    val pageCount = if (writer) geometry.pages.size else geometry.descriptor.partCount
    val zoomPercent = ((position.scale / defaultScale) * 100.0).roundToInt().coerceAtLeast(10)

    fun page(index: Int) {
        if (writer) geometry.pages.getOrNull(index.coerceIn(0, geometry.pages.lastIndex))?.let {
            navigate(position.copy(left = 0.0, top = it.top.toDouble()))
        } else if (presentation != null) {
            navigate(position.copy(top = presentation.slideTop(index)))
        } else {
            highlightedCell = null
            selectPart(index)
        }
    }

    val sheetBounds = geometry.sheet?.let { documentSheetBounds(it, contentWidth, contentHeight, position.scale) }
    val maximumTop = sheetBounds?.maximumTop
        ?: ((presentation?.totalHeight ?: geometry.heightTwips.toDouble()) - contentHeight / position.scale).coerceAtLeast(0.0)
    val facts = DocumentNavigationFacts(
        ready = size.width > 0 && size.height > 0 && state.view != null,
        busy = !enabled || selecting,
        index = pageIndex,
        count = pageCount,
        scale = position.scale,
        minimum = minimum,
        maximum = maximum,
    )

    fun animateZoomTo(targetScale: Double, focusX: Double, focusY: Double) {
        activeAnimJob?.cancel()
        val from = position
        val clampedScale = targetScale.coerceIn(minimum, maximum)
        val factor = clampedScale / from.scale
        val target = bounded(from.transform(factor, 0.0, 0.0, focusX, focusY, minimum, maximum))
        hudZoomVisible = true
        hudInteractionCounter++
        activeAnimJob = scope.launch {
            animate(0f, 1f, animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion)) { value, _ ->
                move(documentOfficeRebound(from, target, value))
            }
        }
    }

    val latestPosition by rememberUpdatedState(position)
    val latestView by rememberUpdatedState(view)
    val latestSize by rememberUpdatedState(size)
    val latestContentW by rememberUpdatedState(contentWidth)
    val latestContentH by rememberUpdatedState(contentHeight)
    val latestDefaultScale by rememberUpdatedState(defaultScale)
    val latestMobileLayout by rememberUpdatedState(renderMobileLayout)
    val latestMinimum by rememberUpdatedState(minimum)
    val latestMaximum by rememberUpdatedState(maximum)
    val latestSheetBounds by rememberUpdatedState(sheetBounds)
    val latestEditMode by rememberUpdatedState(editMode)
    val latestSelectionEdge by rememberUpdatedState(selectionEdge)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestInteraction by rememberUpdatedState(activeInteraction)
    val latestMaxTop by rememberUpdatedState(maximumTop)
    val latestWholePageWidthPx by rememberUpdatedState(lastWholePageWidthPx)

    // 仅在离散状态变化时更新导航快照，滚动时逐像素变化不触发外层 DocumentViewerScreen 重组。
    LaunchedEffect(
        navigation, view, pageIndex, pageCount, zoomPercent, facts.ready, facts.busy,
        selectionEdge, showHeaders, canvasTint, preRenderedPages, renderMobileLayout,
    ) {
        navigation.snapshot = DocumentCanvasNavigationSnapshot(
            facts = facts,
            partNames = if (writer || slides) emptyList() else geometry.partNames,
            invoke = { action ->
                val cur = latestPosition
                val cw = latestContentW
                val ch = latestContentH
                when (action) {
                    DocumentNavigationAction.ZOOM_OUT -> animateZoomTo(cur.scale * 0.8, cw / 2.0, ch / 2.0)
                    DocumentNavigationAction.ZOOM_IN -> animateZoomTo(cur.scale * 1.25, cw / 2.0, ch / 2.0)
                    DocumentNavigationAction.FIT -> animateZoomTo(latestDefaultScale, cw / 2.0, ch / 2.0)
                    DocumentNavigationAction.PREVIOUS -> page(pageIndex - 1)
                    DocumentNavigationAction.NEXT -> page(pageIndex + 1)
                    DocumentNavigationAction.HEADERS -> showHeaders = !showHeaders
                    else -> Unit
                }
            },
            seek = { fraction ->
                if (writer || slides) navigate(latestPosition.copy(top = documentOfficeScrollTop(fraction, latestMaxTop)))
                else page(documentOfficePageFromFraction(fraction, pageCount))
            },
            jumpToPage = ::page,
            setZoomRatio = { ratio -> animateZoomTo(latestDefaultScale * ratio, latestContentW / 2.0, latestContentH / 2.0) },
            zoomPercent = zoomPercent,
            selectPart = { if (it != geometry.currentPart) { highlightedCell = null; selectPart(it) } },
            usedRange = geometry.sheet?.let { "数据区 A1:${documentCellLabel(it.lastUsed)}" },
            locate = { address ->
                if (!latestEnabled || engine.state.value.view == null) {
                    DocumentCellJumpResult(false, "工作表已变化，请等待页面刷新后重新定位")
                } else try {
                    val sheet = requireNotNull(geometry.sheet) { "当前不是工作表" }
                    val cell = documentCellAddress(address)
                    val target = documentSheetLocate(sheet, cell, latestPosition, latestContentW, latestContentH)
                    highlightedCell = cell
                    navigate(target.viewport)
                    DocumentCellJumpResult(true, target.note)
                } catch (failure: IllegalArgumentException) {
                    DocumentCellJumpResult(false, failure.message)
                }
            },
            canSelectText = geometry.descriptor.canSelectText && latestEnabled && !selecting,
            selectionEdge = selectionEdge,
            selectTextMode = { if (latestEnabled && !selecting) selectionEdge = it },
            showHeaders = showHeaders,
            toggleHeaders = { showHeaders = !showHeaders },
            eyeCareFilter = eyeCareFilter,
            toggleEyeCareFilter = {
                canvasTint = if (canvasTint == DocumentCanvasTint.NONE) DocumentCanvasTint.WARM else DocumentCanvasTint.NONE
            },
            canvasTint = canvasTint,
            setCanvasTint = { canvasTint = it },
            preRenderedPages = preRenderedPages,
            totalPages = pageCount,
        )
    }

    val atTop = position.top <= 0.0
    LaunchedEffect(atTop) { onScroll(0f, atTop) }

    // 编辑态光标移动或输入法弹出缩窄视口时，平滑缓动将光标保持在可见安全区内，避免生硬瞬跳。
    LaunchedEffect(editMode, writer, activeInteraction?.cursor, contentHeight) {
        val cursor = activeInteraction?.cursor ?: return@LaunchedEffect
        if (!editMode || !writer || isGesturing || draggingHandle != null || contentHeight <= 0) return@LaunchedEffect
        val cur = latestPosition
        val viewportHeightTwips = contentHeight / cur.scale
        val marginTwips = minOf(viewportHeightTwips * 0.22, 1440.0)
        val targetTop = documentOfficeCursorScrollTop(
            currentTop = cur.top,
            cursorTop = cursor.top.toDouble(),
            cursorBottom = cursor.top.toDouble() + cursor.height.toDouble(),
            viewportHeightTwips = viewportHeightTwips,
            marginTwips = marginTwips,
            maxTop = latestMaxTop,
        )
        if (targetTop != null) {
            val from = cur
            val to = bounded(cur.copy(top = targetTop))
            activeAnimJob?.cancel()
            activeAnimJob = scope.launch {
                animate(0f, 1f, animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion)) { value, _ ->
                    move(documentOfficeRebound(from, to, value))
                }
            }
        }
    }

    fun interactionDisplayLeft(rect: DocumentOfficeInteractionRectangle): Double {
        if (!writer) return rect.left.toDouble()
        val page = geometry.pages[documentOfficePageAt(rect.top.toDouble(), geometry.pages)]
        return rect.left - page.left + documentOfficePageLeft(page, geometry.paperWidth)
    }

    fun handleScreenCenter(rect: DocumentOfficeInteractionRectangle?): Pair<Float, Float>? {
        if (rect == null) return null
        val pos = latestPosition
        val x = headerLeftPx + ((interactionDisplayLeft(rect) - pos.left) * pos.scale).toFloat()
        val y = headerTopPx + ((rect.top.toLong() + rect.height - pos.top) * pos.scale).toFloat() + 10f * density
        return x to y
    }

    fun selectAt(edge: DocumentOfficeSelectionEdge, x: Float, y: Float, triggerKeyboard: Boolean = true) {
        val currentView = engine.state.value.view ?: return
        if (!latestEnabled || selecting) return
        val localX = (x - headerLeftPx).toDouble()
        val localY = (y - headerTopPx).toDouble()
        val request = latestPosition.selectionRequest(currentView, edge, localX, localY) ?: return
        selecting = true
        scope.launch {
            try {
                val selected = engine.selectText(request)
                if (selected != null && triggerKeyboard && latestEditMode && edge == DocumentOfficeSelectionEdge.RESET) onRequestKeyboard()
                problem = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                problem = "文字定位未完成；页面可能已更新，请重新点击。"
            } finally {
                selecting = false
            }
        }
    }

    val beginGesture by rememberUpdatedState(newValue = {
        activeAnimJob?.cancel()
        isGesturing = true
        rawGesture = latestPosition
    })

    val reboundIfNeeded by rememberUpdatedState(newValue = {
        rawGesture = null
        val from = viewport ?: latestPosition
        val target = bounded(from)
        if (abs(from.left - target.left) > 0.5 || abs(from.top - target.top) > 0.5 || abs(from.scale - target.scale) > 1e-6) {
            activeAnimJob?.cancel()
            activeAnimJob = scope.launch {
                animate(0f, 1f, animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion)) { value, _ ->
                    move(documentOfficeRebound(from, target, value))
                }
            }
        }
    })

    val launchFling by rememberUpdatedState(newValue = { velocityPx: Offset ->
        rawGesture = null
        val start = viewport ?: latestPosition
        val targetBound = bounded(start)
        if (abs(start.left - targetBound.left) > 0.5 || abs(start.top - targetBound.top) > 0.5) {
            reboundIfNeeded()
        } else {
            activeAnimJob?.cancel()
            activeAnimJob = scope.launch {
                var lastValue = Offset.Zero
                val decay = exponentialDecay<Offset>(frictionMultiplier = 1.65f)
                AnimationState(
                    typeConverter = Offset.VectorConverter,
                    initialValue = Offset.Zero,
                    initialVelocity = velocityPx,
                ).animateDecay(decay) {
                    val dx = value.x - lastValue.x
                    val dy = value.y - lastValue.y
                    lastValue = value
                    val cur = viewport ?: start
                    val stepped = bounded(
                        cur.copy(
                            left = cur.left - dx / cur.scale,
                            top = cur.top - dy / cur.scale,
                        ),
                    )
                    move(stepped)
                    onScroll(dy, stepped.top <= 0)
                    hudInteractionCounter++
                }
            }
        }
    })

    val transformGesture by rememberUpdatedState(newValue = { focus: Offset, pan: Offset, zoom: Float ->
        val current = rawGesture ?: latestPosition
        val adjFocusX = (focus.x - headerLeftPx).coerceAtLeast(0f).toDouble()
        val adjFocusY = (focus.y - headerTopPx).coerceAtLeast(0f).toDouble()
        val next = current.transform(zoom.toDouble(), pan.x.toDouble(), pan.y.toDouble(), adjFocusX, adjFocusY, latestMinimum, latestMaximum)
        rawGesture = next
        val clamped = if (writer) next.paperBounded(latestContentW, latestContentH, geometry.heightTwips, geometry.pages, resistVertical = true, referenceWidth = geometry.paperWidth) else bounded(next)
        move(clamped)
        onScroll(pan.y, clamped.top <= 0)
        if (abs(zoom - 1f) > 0.005f) hudZoomVisible = true
        hudInteractionCounter++
    })

    val inFlightWholePages = remember(view.generation, view.renderRevision) { mutableSetOf<DocumentOfficePageKey>() }
    // 第一层：整页一次性全量预渲染（原始分页 Word / PPT）。
    // - 手机流式长页（BrowseView）完全跳过 68px 糊图，直接交由第二层全宽高清瓦片+Overscan；
    // - 严格按预算限定最大预热页数，绝不驱逐用户当前可见页，彻底杜绝边滑边渲染；
    // - 正在连续打字时优先让路给可见视口极速刷新与后续击键，停顿后再静默刷新整页底图，杜绝“每字整本重绘”。
    LaunchedEffect(view.generation, view.renderRevision, renderReady, contentWidth, geometry.currentPart, renderMobileLayout, lifecycle) {
        if ((!writer && !slides) || (writer && renderMobileLayout) || !renderReady) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (contentWidth < 1 || contentHeight < 1) return@repeatOnLifecycle
            preRenderedPages = store.wholePageCount
            val sampleAspect = if (writer) {
                val firstPage = geometry.pages.firstOrNull()
                if (firstPage != null && firstPage.width > 0) firstPage.height.toDouble() / firstPage.width.toDouble() else 1.42
            } else {
                if (geometry.widthTwips > 0) geometry.heightTwips.toDouble() / geometry.widthTwips.toDouble() else 0.5625
            }
            val targetWidth = documentOfficeWholePageMaxWidth(contentWidth, pageCount, wholePageBudgetBytes, sampleAspect)
            lastWholePageWidthPx = targetWidth
            val sampleReq = if (writer) {
                val rect = geometry.pages.first()
                documentOfficeWholePageRequest(view.generation, view.renderRevision, 0, rect.left, rect.top, rect.width, rect.height, targetWidth)
            } else {
                documentOfficeWholePageRequest(view.generation, view.renderRevision, 0, 0, 0, geometry.widthTwips, geometry.heightTwips, targetWidth)
            }
            val estPageBytes = sampleReq.pixelWidth.toLong() * sampleReq.pixelHeight.toLong() * 4L
            val maxPreRender = documentOfficePreRenderPageBudget(pageCount, estPageBytes, wholePageBudgetBytes)
            val attempted = mutableSetOf<Int>()
            problem = null
            // 编辑态刚提交文字时，先把 OfficeThread 让给可见视口局部热区极速刷新（~15–30ms），停顿后再补齐整页底图。
            val recentEdit = latestEditMode && state.contentRevision > 0L && store.bestWholePage(0) != null
            if (recentEdit) {
                delay(280)
                while (isActive && engine.state.value.pendingEditCount > 0) delay(30)
            }
            try {
                while (isActive) {
                    if (engine.state.value.pendingEditCount > 0) {
                        delay(40)
                        continue
                    }
                    val anchor = if (writer) documentOfficePageAt(latestPosition.top, geometry.pages)
                    else presentation?.partAt(latestPosition.top) ?: 0
                    val order = documentOfficePageRenderOrder(anchor, pageCount, maxPages = maxPreRender)
                    var nextIndex = -1
                    var nextReq: DocumentOfficeTileRequest? = null
                    var nextKey: DocumentOfficePageKey? = null
                    for (idx in order) {
                        val req = if (writer) {
                            val rect = geometry.pages[idx]
                            documentOfficeWholePageRequest(
                                view.generation, view.renderRevision, 0,
                                rect.left, rect.top, rect.width, rect.height, targetWidth,
                            )
                        } else {
                            documentOfficeWholePageRequest(
                                view.generation, view.renderRevision, idx,
                                0, 0, geometry.widthTwips, geometry.heightTwips, targetWidth,
                            )
                        }
                        val key = DocumentOfficePageKey(idx, req.pixelWidth, req.pixelHeight)
                        if (idx !in attempted && key !in inFlightWholePages && store.getWholePage(key) == null) {
                            nextIndex = idx
                            nextReq = req
                            nextKey = key
                            break
                        }
                    }
                    if (nextIndex < 0 || nextReq == null || nextKey == null) {
                        break
                    }
                    // 编辑态中，当前页刷新完毕后稍作等待，确保连续打字绝不被非可见页后台渲染卡顿。
                    if (recentEdit && nextIndex != anchor) {
                        delay(180)
                        if (engine.state.value.pendingEditCount > 0) continue
                    }
                    inFlightWholePages.add(nextKey)
                    try {
                        val tile = engine.renderTile(nextReq) ?: return@repeatOnLifecycle
                        val bitmap = withContext(Dispatchers.Default) { tile.toAndroidBitmap() }
                        currentCoroutineContext().ensureActive()
                        val latest = engine.state.value
                        if (latest.generation != view.generation || latest.renderRevision != view.renderRevision) return@repeatOnLifecycle
                        store.putWholePage(nextKey, OfficeBitmap(nextReq, bitmap))
                        attempted += nextIndex
                        preRenderedPages = store.wholePageCount
                        renderTick++
                    } finally { inFlightWholePages.remove(nextKey) }
                    yield()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (engine.state.value.view == view) problem = "页面绘制失败，请关闭后重新打开文档。"
            }
        }
    }

    // 第二层：
    // - Word 手机流式长页（BrowseView）：可见视口 + 上下 1.5 屏 Overscan，滚动中不阻塞，彻底告别糊图与白块；
    // - Word / PPT 原始分页：双指缩放过程中实时按紧致量化档位刷新高清瓦片（不再等松手），编辑击键后极速刷新可见区并整帧原子切换；
    // - Excel：可见视口 + 周边一屏 Overscan。
    LaunchedEffect(view.generation, view.renderRevision, renderReady, geometry.currentPart, renderMobileLayout, lifecycle) {
        if (!renderReady) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow {
                val p = latestPosition
                val qScale = documentOfficeQuantizedScale(p.scale, latestDefaultScale, latestMinimum, latestMaximum)
                val gridStep = (OFFICE_DETAIL_TILE_PIXELS / qScale).coerceAtLeast(1.0)
                // 将视口坐标按半格步长对齐，小幅滑动不反复触发重排，保持后台预渲染流畅推进。
                val snapX = floor(p.left / (gridStep * 0.5)).toLong()
                val snapY = floor(p.top / (gridStep * 0.5)).toLong()
                val gestureMode = when {
                    isPinching -> 2L
                    isGesturing -> 1L
                    else -> 0L
                }
                listOf(snapX, snapY, qScale.toBits(), gestureMode, latestContentW.toLong(), latestContentH.toLong(), latestWholePageWidthPx.toLong())
            }.distinctUntilChanged().collectLatest {
                val cw = latestContentW
                val ch = latestContentH
                if (cw < 1 || ch < 1) return@collectLatest
                val pos = latestPosition
                val baseScale = latestDefaultScale

                if (writer && !latestMobileLayout) {
                    // 仅当超巨型文档（超过缓存容量上限）淘汰了远页时，回到该页立刻补一张底图。
                    val first = documentOfficePageAt(pos.top, geometry.pages)
                    val bottom = pos.top + ch / pos.scale
                    val last = documentOfficePageAt(bottom, geometry.pages)
                    val sampleAspect = geometry.pages.firstOrNull()?.let { if (it.width > 0) it.height.toDouble() / it.width else 1.42 } ?: 1.42
                    val fallbackW = documentOfficeWholePageMaxWidth(cw, pageCount, wholePageBudgetBytes, sampleAspect)
                    for (index in first..last) {
                        if (store.bestWholePage(index) != null) continue
                        val rect = geometry.pages[index]
                        val req = documentOfficeWholePageRequest(
                            view.generation, view.renderRevision, 0,
                            rect.left, rect.top, rect.width, rect.height, fallbackW,
                        )
                        val key = DocumentOfficePageKey(index, req.pixelWidth, req.pixelHeight)
                        if (!inFlightWholePages.add(key)) continue
                        try {
                            val tile = engine.renderTile(req) ?: return@collectLatest
                            val bitmap = withContext(Dispatchers.Default) { tile.toAndroidBitmap() }
                            currentCoroutineContext().ensureActive()
                            if (engine.state.value.view != view) return@collectLatest
                            store.putWholePage(key, OfficeBitmap(req, bitmap))
                            renderTick++
                        } finally { inFlightWholePages.remove(key) }
                    }
                    val activeEditingRefresh = latestEditMode && state.contentRevision > 0L &&
                        store.getWholePage(DocumentOfficePageKey(first, fallbackW, documentOfficeWholePageRequest(
                            view.generation, view.renderRevision, 0, geometry.pages[first].left, geometry.pages[first].top,
                            geometry.pages[first].width, geometry.pages[first].height, fallbackW).pixelHeight)) == null
                    val needsDetail = activeEditingRefresh ||
                        documentOfficeNeedsDetailTiles(false, pos.scale, baseScale, latestWholePageWidthPx, cw)
                    // 单指快速滑动时已有高清整页底图，跳过细节瓦片抢占；双指缩放中（isPinching）保持实时高清刷新！
                    if (!needsDetail || (isGesturing && !isPinching)) return@collectLatest
                    if (isPinching) delay(28)
                } else if (slides) {
                    val first = presentation?.partAt(pos.top) ?: 0
                    val bottom = pos.top + ch / pos.scale
                    val last = presentation?.partAt(bottom) ?: first
                    val sampleAspect = if (geometry.widthTwips > 0) geometry.heightTwips.toDouble() / geometry.widthTwips else 0.5625
                    val fallbackW = documentOfficeWholePageMaxWidth(cw, pageCount, wholePageBudgetBytes, sampleAspect)
                    for (index in first..last) {
                        if (store.bestWholePage(index) != null) continue
                        val req = documentOfficeWholePageRequest(
                            view.generation, view.renderRevision, index,
                            0, 0, geometry.widthTwips, geometry.heightTwips, fallbackW,
                        )
                        val key = DocumentOfficePageKey(index, req.pixelWidth, req.pixelHeight)
                        if (!inFlightWholePages.add(key)) continue
                        try {
                            val tile = engine.renderTile(req) ?: return@collectLatest
                            val bitmap = withContext(Dispatchers.Default) { tile.toAndroidBitmap() }
                            currentCoroutineContext().ensureActive()
                            if (engine.state.value.view != view) return@collectLatest
                            store.putWholePage(key, OfficeBitmap(req, bitmap))
                            renderTick++
                        } finally { inFlightWholePages.remove(key) }
                    }
                    val needsDetail = documentOfficeNeedsDetailTiles(false, pos.scale, baseScale, latestWholePageWidthPx, cw)
                    if (!needsDetail || (isGesturing && !isPinching)) return@collectLatest
                    if (isPinching) delay(28)
                }

                val qScale = documentOfficeQuantizedScale(pos.scale, baseScale, latestMinimum, latestMaximum)
                val visibleRequests: List<DocumentOfficeTileRequest>
                val overscanRequests: List<DocumentOfficeTileRequest>
                val grid: DocumentOfficeTileGrid
                if (presentation != null) {
                    grid = DocumentOfficeTileGrid(presentation.width, presentation.height, OFFICE_DETAIL_TILE_PIXELS, qScale)
                    visibleRequests = presentation.requests(
                        view,
                        pos.copy(scale = qScale),
                        ceil(cw * qScale / pos.scale).toInt().coerceAtLeast(1),
                        ceil(ch * qScale / pos.scale).toInt().coerceAtLeast(1),
                        maxTiles = 48,
                        tilePixels = OFFICE_DETAIL_TILE_PIXELS,
                    )
                    overscanRequests = emptyList()
                } else {
                    val canvasW = latestSheetBounds?.width ?: geometry.widthTwips
                    val canvasH = latestSheetBounds?.height ?: geometry.heightTwips
                    grid = DocumentOfficeTileGrid(canvasW, canvasH, OFFICE_DETAIL_TILE_PIXELS, qScale)
                    if (calc) {
                        val all = documentOfficeOverscanRequests(
                            grid = grid,
                            generation = view.generation,
                            renderRevision = view.renderRevision,
                            part = geometry.currentPart,
                            leftTwips = pos.left,
                            topTwips = pos.top,
                            viewportWidthTwips = cw / pos.scale,
                            viewportHeightTwips = ch / pos.scale,
                            visibleBudget = 48,
                            overscanBudget = if (isGesturing) 0 else 72,
                        )
                        visibleRequests = all
                        overscanRequests = emptyList()
                    } else if (writer) {
                        val visWTwips = ceil(cw / pos.scale).toInt().coerceAtLeast(1)
                        val visHTwips = ch / pos.scale
                        visibleRequests = geometry.pages.flatMap { rect ->
                            val top = maxOf(pos.top, rect.top.toDouble())
                            val bottom = minOf(pos.top + visHTwips, rect.top.toDouble() + rect.height)
                            if (bottom <= top) emptyList() else grid.requests(
                                view.generation, view.renderRevision, 0,
                                floor(rect.left + (pos.left - documentOfficePageLeft(rect, geometry.paperWidth)).coerceAtLeast(0.0)).toInt(),
                                floor(top).toInt(), visWTwips,
                                ceil(bottom - floor(top)).toInt().coerceAtLeast(1), maxTiles = 48,
                            )
                        }.distinct().take(48)
                        // 手机流式长页与缩放后均追加上下 Overscan 预渲染，避免向下滑动时边滑边渲染。
                        overscanRequests = if (isPinching) emptyList() else {
                            val seen = visibleRequests.mapTo(HashSet()) { grid.keyOf(0, it) }
                            val padY = if (latestMobileLayout) visHTwips * 1.5 else visHTwips * 0.65
                            geometry.pages.flatMap { rect ->
                                val top = maxOf(pos.top - padY, rect.top.toDouble())
                                val bottom = minOf(pos.top + visHTwips + padY, rect.top.toDouble() + rect.height)
                                if (bottom <= top) emptyList() else grid.requests(
                                    view.generation, view.renderRevision, 0,
                                    floor(rect.left + (pos.left - documentOfficePageLeft(rect, geometry.paperWidth)).coerceAtLeast(0.0)).toInt(),
                                    floor(top).toInt(), visWTwips,
                                    ceil(bottom - floor(top)).toInt().coerceAtLeast(1), maxTiles = 64,
                                )
                            }.filter { seen.add(grid.keyOf(0, it)) }.take(40)
                        }
                    } else {
                        visibleRequests = grid.requests(
                            view.generation, view.renderRevision, geometry.currentPart,
                            floor(pos.left).toInt().coerceAtLeast(0),
                            floor(pos.top).toInt().coerceAtLeast(0),
                            ceil(cw / pos.scale).toInt().coerceAtLeast(1),
                            ceil(ch / pos.scale).toInt().coerceAtLeast(1),
                            maxTiles = 48,
                        )
                        overscanRequests = emptyList()
                    }
                }

                problem = null
                try {
                    // 可见区瓦片先整批渲染完再原子翻转一帧，消除编辑或缩放时逐块撕裂感。
                    val batch = mutableListOf<Pair<DocumentOfficeTileKey, OfficeBitmap>>()
                    for (request in visibleRequests) {
                        val key = grid.keyOf(request.part, request)
                        if (store.getDetailTile(key) != null) continue
                        val tile = engine.renderTile(request) ?: return@collectLatest
                        val bitmap = withContext(Dispatchers.Default) { tile.toAndroidBitmap() }
                        currentCoroutineContext().ensureActive()
                        val latest = engine.state.value
                        if (latest.generation != view.generation || latest.renderRevision != view.renderRevision) return@collectLatest
                        if (calc) {
                            store.putDetailTile(key, OfficeBitmap(request, bitmap))
                            renderTick++
                        } else {
                            batch += key to OfficeBitmap(request, bitmap)
                        }
                        yield()
                    }
                    if (batch.isNotEmpty()) {
                        batch.forEach { (key, bmp) -> store.putDetailTile(key, bmp) }
                        renderTick++
                    }
                    // 随后在后台静默补齐 Overscan 瓦片（有排队编辑时主动让路）。
                    for (request in overscanRequests) {
                        if (engine.state.value.pendingEditCount > 0) break
                        val key = grid.keyOf(request.part, request)
                        if (store.getDetailTile(key) != null) continue
                        val tile = engine.renderTile(request) ?: return@collectLatest
                        val bitmap = withContext(Dispatchers.Default) { tile.toAndroidBitmap() }
                        currentCoroutineContext().ensureActive()
                        val latest = engine.state.value
                        if (latest.generation != view.generation || latest.renderRevision != view.renderRevision) return@collectLatest
                        store.putDetailTile(key, OfficeBitmap(request, bitmap))
                        renderTick++
                        yield()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (engine.state.value.view == view) problem = "页面绘制失败，请关闭后重新打开文档。"
                }
            }
        }
    }

    val deskColor = if (renderMobileLayout) Color.White else if (darkTheme) Color(0xFF16181D) else Color(0xFFECEEF2)
    val borderColor = if (darkTheme) android.graphics.Color.argb(60, 255, 255, 255) else android.graphics.Color.argb(42, 0, 0, 0)
    val headerBgColor = if (darkTheme) Color(0xFF23262E) else Color(0xFFF3F5F8)
    val headerLineColor = if (darkTheme) Color(0xFF393E4A) else Color(0xFFD5DAE2)
    val headerTextColor = if (darkTheme) android.graphics.Color.rgb(210, 215, 224) else android.graphics.Color.rgb(72, 80, 92)
    val excelAccent = Color(0xFF217346)

    DocumentOfficeCanvasFrame(deskColor, bottomInset, modifier) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { size = it }
                .semantics {
                    contentDescription = when {
                        selectionEdge != null -> "文字选择画布，点击设置所选端点"
                        editMode -> "办公编辑画布，点击放置光标"
                        else -> "${geometry.descriptor.type} 文档画布，支持流畅滑动、惯性滚动、双指缩放与双击放大"
                    }
                }
                .pointerInput(geometry.currentPart, size, enabled, selectionEdge, editMode, inkPreferences) {
                    if (!enabled) return@pointerInput
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val hit = if (inkPreferences.enabled && (inkPreferences.finger || firstDown.type == androidx.compose.ui.input.pointer.PointerType.Stylus)) latestInkPoint(firstDown.position) else null
                        var drawing = hit != null
                        val activeHandle = if (!drawing && writer && (latestEditMode || latestSelectionEdge != null)) {
                            val currentInteraction = latestInteraction
                            documentOfficeHitSelectionHandle(
                                touchX = firstDown.position.x,
                                touchY = firstDown.position.y,
                                startCenter = handleScreenCenter(currentInteraction?.start),
                                endCenter = handleScreenCenter(currentInteraction?.end),
                                radiusPx = 28f * density,
                            )
                        } else null
                        draggingHandle = activeHandle
                        var lastHandleUpdateMs = 0L
                        var lastHandlePos = firstDown.position
                        inkDraft = hit?.let { (page, point) -> DocumentInkStroke(page, inkPreferences.color, inkPreferences.width,
                            inkPreferences.tool == DocumentInkTool.HIGHLIGHTER, listOf(point)) }
                        if (activeHandle == null) beginGesture()
                        val tracker = VelocityTracker()
                        tracker.addPosition(firstDown.uptimeMillis, firstDown.position)
                        var totalDrag = 0f
                        var moved = false
                        var wasMultiTouch = false
                        val downPos = firstDown.position
                        val downTime = firstDown.uptimeMillis

                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.count { it.pressed }
                            if (activePointers == 0) break

                            if (activeHandle != null) {
                                val change = event.changes.first()
                                lastHandlePos = change.position
                                if (change.uptimeMillis - lastHandleUpdateMs >= 70L) {
                                    lastHandleUpdateMs = change.uptimeMillis
                                    selectAt(activeHandle, change.position.x, (change.position.y - 14f * density).coerceAtLeast(0f), triggerKeyboard = false)
                                }
                                change.consume()
                                continue
                            }

                            if (activePointers >= 2) {
                                drawing = false; inkDraft = null
                                wasMultiTouch = true
                                isPinching = true
                                moved = true
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = false)
                                if (zoom != 1f || pan != Offset.Zero) {
                                    transformGesture(centroid, pan, zoom)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (!wasMultiTouch) {
                                val change = event.changes.first()
                                if (drawing) {
                                    val next = latestInkPoint(change.position)
                                    val draft = inkDraft
                                    if (next != null && draft != null && next.first == draft.page && draft.points.size < 4096 && next.second != draft.points.last())
                                        inkDraft = draft.copy(points = draft.points + next.second)
                                    change.consume()
                                    continue
                                }
                                val pan = event.calculatePan()
                                totalDrag += hypot(pan.x, pan.y)
                                if (!moved && totalDrag > touchSlop) moved = true
                                if (moved && latestSelectionEdge == null) {
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (pan != Offset.Zero) {
                                        transformGesture(change.position, pan, 1f)
                                    }
                                    change.consume()
                                }
                            }
                        }
                        isGesturing = false
                        isPinching = false
                        if (activeHandle != null) {
                            selectAt(activeHandle, lastHandlePos.x, (lastHandlePos.y - 14f * density).coerceAtLeast(0f), triggerKeyboard = false)
                            draggingHandle = null
                            rawGesture = null
                        } else if (drawing) {
                            inkDraft?.let { if (inkPreferences.tool == DocumentInkTool.ERASER) onEraseInk(it.page, it.points) else onInkStroke(it) }
                            inkDraft = null; rawGesture = null
                        } else if (!moved && !wasMultiTouch) {
                            rawGesture = null
                            val edge = latestSelectionEdge
                            if (edge != null) {
                                onTap(true)
                                selectAt(edge, downPos.x, downPos.y)
                            } else if (latestEditMode && writer) {
                                onTap(true)
                                selectAt(DocumentOfficeSelectionEdge.RESET, downPos.x, downPos.y)
                            } else {
                                val now = downTime
                                val isDouble = now - lastTapTime in 1L..280L &&
                                    hypot(downPos.x - lastTapOffset.x, downPos.y - lastTapOffset.y) < 96f
                                if (isDouble) {
                                    pendingSingleTapJob?.cancel()
                                    lastTapTime = 0L
                                    val cur = latestPosition
                                    val targetScale = if (cur.scale > latestDefaultScale * 1.35) latestDefaultScale
                                    else minOf(latestDefaultScale * 2.0, latestMaximum)
                                    animateZoomTo(
                                        targetScale,
                                        (downPos.x - headerLeftPx).coerceAtLeast(0f).toDouble(),
                                        (downPos.y - headerTopPx).coerceAtLeast(0f).toDouble(),
                                    )
                                } else {
                                    lastTapTime = now
                                    lastTapOffset = downPos
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = scope.launch {
                                        delay(260)
                                        onTap(false)
                                    }
                                }
                            }
                        } else if (!wasMultiTouch && moved && latestSelectionEdge == null) {
                            val vel = tracker.calculateVelocity()
                            val speed = hypot(vel.x, vel.y)
                            if (speed > 180f) {
                                launchFling(Offset(vel.x, vel.y))
                            } else {
                                reboundIfNeeded()
                            }
                        } else {
                            reboundIfNeeded()
                        }
                    }
                },
        ) {
            // 订阅 renderTick 触发轻量重绘，不重建视口状态。
            @Suppress("UNUSED_VARIABLE")
            val tick = renderTick
            paperBorderPaint.color = borderColor
            headerTextPaint.color = headerTextColor

            val qScale = documentOfficeQuantizedScale(position.scale, defaultScale, minimum, maximum)
            val preferredTileTwips = (OFFICE_DETAIL_TILE_PIXELS / qScale).roundToInt().coerceAtLeast(1)

            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                if (hasSheetHeaders) {
                    native.clipRect(headerLeftPx, headerTopPx, this.size.width, this.size.height)
                }

                when {
                    writer -> {
                        val showDetail = documentOfficeNeedsDetailTiles(
                            renderMobileLayout, position.scale, defaultScale, lastWholePageWidthPx, contentWidth,
                        ) || (editMode && state.contentRevision > 0L)
                        val (fallbackDetails, crispDetails) = if (showDetail) {
                            store.detailSnapshotAtTileTwips(0, preferredTileTwips)
                        } else {
                            // 缩小或回到 100% 时仍保留比整页底图更清晰的缓存细节瓦片做 GPU 超采样降采样，全程保持锐利。
                            val wholeTileTwips = if (lastWholePageWidthPx > 0 && geometry.paperWidth > 0) {
                                (OFFICE_DETAIL_TILE_PIXELS.toDouble() * geometry.paperWidth / lastWholePageWidthPx).roundToInt().coerceAtLeast(1)
                            } else Int.MAX_VALUE
                            store.sharperDetailSnapshot(0, wholeTileTwips) to emptyList()
                        }

                        geometry.pages.forEachIndexed { index, rect ->
                            val left = ((documentOfficePageLeft(rect, geometry.paperWidth) - position.left) * position.scale).toFloat()
                            val top = ((rect.top - position.top) * position.scale).toFloat()
                            val right = left + (rect.width * position.scale).toFloat()
                            val bottom = top + (rect.height * position.scale).toFloat()
                            if (bottom < -32f || top > this.size.height + 32f) return@forEachIndexed
                            val pageRect = RectF(left, top, right, bottom)
                            native.drawRect(pageRect, paperShadowPaint)
                            if (!renderMobileLayout) {
                                store.bestWholePage(index)?.let { whole ->
                                    native.drawBitmap(whole.bitmap, null, pageRect, bitmapPaint)
                                }
                                native.drawRect(pageRect, paperBorderPaint)
                            }
                        }
                        if (fallbackDetails.isNotEmpty() || crispDetails.isNotEmpty()) {
                            fun drawTileList(list: List<OfficeBitmap>) {
                                list.forEach { tile ->
                                    val r = tile.request
                                    // 瓦片可跨页；逐纸框裁剪映射，保持混合页面高清层与底图一致。
                                    geometry.pages.forEach pageLoop@ { page ->
                                        if (r.topTwips.toLong() + r.heightTwips <= page.top || r.topTwips >= page.top.toLong() + page.height) return@pageLoop
                                        val paperLeft = documentOfficePageLeft(page, geometry.paperWidth)
                                        val left = ((r.leftTwips - page.left + paperLeft - position.left) * position.scale).toFloat()
                                        val top = ((r.topTwips - position.top) * position.scale).toFloat()
                                        val right = left + (r.widthTwips * position.scale).toFloat()
                                        val bottom = top + (r.heightTwips * position.scale).toFloat()
                                        if (bottom < -32f || top > this.size.height + 32f) return@pageLoop
                                        native.save()
                                        native.clipRect(((paperLeft - position.left) * position.scale).toFloat(),
                                            ((page.top - position.top) * position.scale).toFloat(),
                                            ((paperLeft + page.width - position.left) * position.scale).toFloat(),
                                            ((page.top.toDouble() + page.height - position.top) * position.scale).toFloat())
                                        native.drawBitmap(tile.bitmap, null, RectF(left, top, right, bottom), bitmapPaint)
                                        native.restore()
                                    }
                                }
                            }
                            drawTileList(fallbackDetails)
                            drawTileList(crispDetails)
                        }
                        val inkStrokes = ink.strokes + listOfNotNull(inkDraft.takeIf { inkPreferences.tool != DocumentInkTool.ERASER })
                        geometry.pages.forEachIndexed { index, rect ->
                            val top = ((rect.top - position.top) * position.scale).toFloat()
                            val height = (rect.height * position.scale).toFloat()
                            if (top + height < 0 || top > this.size.height) return@forEachIndexed
                            drawDocumentInk(native, inkStrokes, index,
                                ((documentOfficePageLeft(rect, geometry.paperWidth) - position.left) * position.scale).toFloat(), top,
                                (rect.width * position.scale).toFloat(), height)
                        }
                    }

                    presentation != null -> {
                        val showDetail = position.scale > defaultScale * OFFICE_DETAIL_ZOOM_THRESHOLD
                        val bottomTwips = (position.top + contentHeight / position.scale).coerceAtMost(presentation.totalHeight)
                        val firstPart = presentation.partAt(position.top)
                        val lastPart = presentation.partAt(Math.nextDown(bottomTwips).coerceAtLeast(0.0))
                        for (part in firstPart..lastPart) {
                            val slideTopTwips = presentation.slideTop(part)
                            val left = ((0.0 - position.left) * position.scale).toFloat()
                            val top = ((slideTopTwips - position.top) * position.scale).toFloat()
                            val right = left + (presentation.width * position.scale).toFloat()
                            val bottom = top + (presentation.height * position.scale).toFloat()
                            if (bottom < -32f || top > this.size.height + 32f) continue
                            val cardRect = RectF(left, top, right, bottom)
                            native.drawRect(cardRect, paperShadowPaint)
                            store.bestWholePage(part)?.let { whole ->
                                native.drawBitmap(whole.bitmap, null, cardRect, bitmapPaint)
                            }
                            if (showDetail) {
                                val (fallbackDetails, crispDetails) = store.detailSnapshotAtTileTwips(part, preferredTileTwips)
                                fun drawSlideTiles(list: List<OfficeBitmap>) {
                                    list.forEach { tile ->
                                        val r = tile.request
                                        val tl = ((r.leftTwips - position.left) * position.scale).toFloat()
                                        val tt = ((r.topTwips + slideTopTwips - position.top) * position.scale).toFloat()
                                        native.drawBitmap(
                                            tile.bitmap, null,
                                            RectF(tl, tt, tl + (r.widthTwips * position.scale).toFloat(), tt + (r.heightTwips * position.scale).toFloat()),
                                            bitmapPaint,
                                        )
                                    }
                                }
                                drawSlideTiles(fallbackDetails)
                                drawSlideTiles(crispDetails)
                            }
                            native.drawRect(cardRect, paperBorderPaint)
                            drawDocumentInk(native, ink.strokes + listOfNotNull(inkDraft.takeIf { inkPreferences.tool != DocumentInkTool.ERASER }),
                                part, left, top, right - left, bottom - top)
                            // 幻灯片右下角精致页码角标
                            val badgeW = 30f * density
                            val badgeH = 18f * density
                            val badgeRight = right - 8f * density
                            val badgeBottom = bottom - 8f * density
                            if (badgeRight - badgeW > left + 4f && badgeBottom - badgeH > top + 4f) {
                                val badgeRect = RectF(badgeRight - badgeW, badgeBottom - badgeH, badgeRight, badgeBottom)
                                native.drawRoundRect(badgeRect, 9f * density, 9f * density, slideBadgeBgPaint)
                                native.drawText(
                                    "${part + 1}",
                                    badgeRect.centerX(),
                                    badgeRect.centerY() - (slideBadgeTextPaint.descent() + slideBadgeTextPaint.ascent()) / 2f,
                                    slideBadgeTextPaint,
                                )
                            }
                        }
                    }

                    else -> {
                        // Calc 工作表画布：白底 + 过渡瓦片 + 当前量化档位高清瓦片
                        native.drawColor(android.graphics.Color.WHITE)
                        val (fallbackDetails, crispDetails) = store.detailSnapshotAtTileTwips(geometry.currentPart, preferredTileTwips)
                        fun drawCalcTiles(list: List<OfficeBitmap>) {
                            list.forEach { tile ->
                                val r = tile.request
                                val left = headerLeftPx + ((r.leftTwips - position.left) * position.scale).toFloat()
                                val top = headerTopPx + ((r.topTwips - position.top) * position.scale).toFloat()
                                val right = left + (r.widthTwips * position.scale).toFloat()
                                val bottom = top + (r.heightTwips * position.scale).toFloat()
                                if (right < headerLeftPx || left > this.size.width || bottom < headerTopPx || top > this.size.height) return@forEach
                                native.drawBitmap(tile.bitmap, null, RectF(left, top, right, bottom), bitmapPaint)
                            }
                        }
                        drawCalcTiles(fallbackDetails)
                        drawCalcTiles(crispDetails)
                    }
                }
                native.restore()
            }

            // ── Excel 单元格定位高亮框 ──
            if (calc) {
                val sheet = geometry.sheet
                val cell = highlightedCell
                if (sheet != null && cell != null) {
                    val colW = sheet.columns.size(cell.column)
                    val rowH = sheet.rows.size(cell.row)
                    if (colW > 0 && rowH > 0) {
                        val cx = headerLeftPx + ((sheet.columns.offset(cell.column) - position.left) * position.scale).toFloat()
                        val cy = headerTopPx + ((sheet.rows.offset(cell.row) - position.top) * position.scale).toFloat()
                        val cw = (colW * position.scale).toFloat().coerceAtLeast(4f)
                        val ch = (rowH * position.scale).toFloat().coerceAtLeast(4f)
                        if (cx + cw >= headerLeftPx && cx <= this.size.width && cy + ch >= headerTopPx && cy <= this.size.height) {
                            drawRect(excelAccent.copy(alpha = 0.14f), Offset(cx, cy), Size(cw, ch))
                            drawRect(
                                excelAccent,
                                Offset(cx, cy),
                                Size(cw, ch),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }
                }
            }

            // ── Excel 实时同步行列标题（A/B/C 列标 + 1/2/3 行号）──
            if (hasSheetHeaders) {
                val sheet = requireNotNull(geometry.sheet)
                // 顶部列标栏背景
                drawRect(headerBgColor, Offset(headerLeftPx, 0f), Size(this.size.width - headerLeftPx, headerTopPx))
                // 左侧行号栏背景
                drawRect(headerBgColor, Offset(0f, headerTopPx), Size(headerLeftPx, this.size.height - headerTopPx))

                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val textYOffset = -(headerTextPaint.descent() + headerTextPaint.ascent()) / 2f

                    // 绘制可见列标 (A, B, C...)
                    native.save()
                    native.clipRect(headerLeftPx, 0f, this.size.width, headerTopPx)
                    var col = sheet.columns.indexAtOffset(position.left)
                    while (col < sheet.columns.count) {
                        val colSize = sheet.columns.size(col)
                        if (colSize > 0) {
                            val x = headerLeftPx + ((sheet.columns.offset(col) - position.left) * position.scale).toFloat()
                            val w = (colSize * position.scale).toFloat()
                            if (x > this.size.width) break
                            if (x + w >= headerLeftPx) {
                                if (highlightedCell?.column == col) {
                                    drawRect(excelAccent.copy(alpha = 0.18f), Offset(x, 0f), Size(w, headerTopPx))
                                }
                                drawLine(headerLineColor, Offset(x + w, 0f), Offset(x + w, headerTopPx), 1f)
                                if (w >= 14f * density) {
                                    native.drawText(documentColumnLabel(col), x + w / 2f, headerTopPx / 2f + textYOffset, headerTextPaint)
                                }
                            }
                        }
                        col++
                    }
                    native.restore()

                    // 绘制可见行号 (1, 2, 3...)
                    native.save()
                    native.clipRect(0f, headerTopPx, headerLeftPx, this.size.height)
                    var row = sheet.rows.indexAtOffset(position.top)
                    while (row < sheet.rows.count) {
                        val rowSize = sheet.rows.size(row)
                        if (rowSize > 0) {
                            val y = headerTopPx + ((sheet.rows.offset(row) - position.top) * position.scale).toFloat()
                            val h = (rowSize * position.scale).toFloat()
                            if (y > this.size.height) break
                            if (y + h >= headerTopPx) {
                                if (highlightedCell?.row == row) {
                                    drawRect(excelAccent.copy(alpha = 0.18f), Offset(0f, y), Size(headerLeftPx, h))
                                }
                                drawLine(headerLineColor, Offset(0f, y + h), Offset(headerLeftPx, y + h), 1f)
                                if (h >= 12f * density) {
                                    native.drawText("${row + 1}", headerLeftPx / 2f, y + h / 2f + textYOffset, headerTextPaint)
                                }
                            }
                        }
                        row++
                    }
                    native.restore()
                }

                // 分隔线与左上角原点格
                drawLine(headerLineColor, Offset(0f, headerTopPx), Offset(this.size.width, headerTopPx), 1.5f)
                drawLine(headerLineColor, Offset(headerLeftPx, 0f), Offset(headerLeftPx, this.size.height), 1.5f)
                drawRect(headerBgColor, Offset.Zero, Size(headerLeftPx, headerTopPx))
                drawLine(headerLineColor, Offset(headerLeftPx, 0f), Offset(headerLeftPx, headerTopPx), 1.5f)
                drawLine(headerLineColor, Offset(0f, headerTopPx), Offset(headerLeftPx, headerTopPx), 1.5f)
            }

            // ── Word 光标与文本选区高亮（沿用上一有效交互帧避免打字瞬间光标闪烁消失） ──
            if (editMode || selectionEdge != null) activeInteraction?.let { interaction ->
                fun rectangle(rect: DocumentOfficeInteractionRectangle, alpha: Float, cursor: Boolean = false) {
                    val x = headerLeftPx + ((interactionDisplayLeft(rect) - position.left) * position.scale).toFloat()
                    val y = headerTopPx + ((rect.top - position.top) * position.scale).toFloat()
                    drawRect(
                        selectionColor.copy(alpha = alpha),
                        Offset(x, y),
                        Size(
                            maxOf(if (cursor) 2.2.dp.toPx() else 1f, (rect.width * position.scale).toFloat()),
                            (rect.height * position.scale).toFloat(),
                        ),
                    )
                }
                interaction.selection.forEach { rectangle(it, .22f) }
                if (interaction.cursorVisible && (!editMode || cursorBlinkVisible || interaction.selection.isNotEmpty())) {
                    interaction.cursor?.let { rectangle(it, 1f, true) }
                }
                // 输入法组合态（如拼音预编辑）实时浮标预览，让中文输入在光标处即时可见。
                if (editMode && composingText.isNotEmpty()) {
                    interaction.cursor?.let { cursorRect ->
                        val cx = headerLeftPx + ((interactionDisplayLeft(cursorRect) - position.left) * position.scale).toFloat()
                        val cy = headerTopPx + ((cursorRect.top - position.top) * position.scale).toFloat()
                        val preview = composingText.take(24)
                        val textW = composingTextPaint.measureText(preview)
                        val padH = 8f * density
                        val pillH = 24f * density
                        val pillW = textW + padH * 2f
                        val pillLeft = cx.coerceIn(6f * density, (this.size.width - pillW - 6f * density).coerceAtLeast(6f * density))
                        val pillTop = (cy - pillH - 6f * density).let { if (it < 6f * density) cy + (cursorRect.height * position.scale).toFloat() + 6f * density else it }
                        drawIntoCanvas { c ->
                            val rectF = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
                            c.nativeCanvas.drawRoundRect(rectF, 6f * density, 6f * density, composingBgPaint)
                            c.nativeCanvas.drawText(
                                preview,
                                pillLeft + padH,
                                rectF.centerY() - (composingTextPaint.descent() + composingTextPaint.ascent()) / 2f,
                                composingTextPaint,
                            )
                        }
                    }
                }
                val handleRadius = 8.dp.toPx()
                val handleStemOffset = 10.dp.toPx()
                listOfNotNull(
                    interaction.start?.let { DocumentOfficeSelectionEdge.START to it },
                    interaction.end?.let { DocumentOfficeSelectionEdge.END to it },
                ).forEach { (edge, rect) ->
                    val anchorX = headerLeftPx + ((interactionDisplayLeft(rect) - position.left) * position.scale).toFloat()
                    val anchorY = headerTopPx + ((rect.top.toLong() + rect.height - position.top) * position.scale).toFloat()
                    val active = draggingHandle == edge
                    val knobCenter = Offset(anchorX, anchorY + handleStemOffset)
                    // 连接线 + 外环白边 + 蓝色水滴手柄
                    drawLine(selectionColor, Offset(anchorX, anchorY), knobCenter, strokeWidth = 2.dp.toPx())
                    drawCircle(Color.White, if (active) handleRadius + 3.dp.toPx() else handleRadius + 1.5.dp.toPx(), knobCenter)
                    drawCircle(selectionColor, if (active) handleRadius + 1.dp.toPx() else handleRadius, knobCenter)
                }
            }

            // ── 非破坏性护眼 / 背景柔和滤镜 ──
            if (canvasTint != DocumentCanvasTint.NONE) {
                drawRect(Color(canvasTint.overlayArgb), Offset.Zero, this.size)
            }
        }

        // ── Word 编辑态选中文本悬浮情景工具条（支持横向滚动防窄屏裁切） ──
        val selectionRects = if (editMode && writer && !isGesturing && draggingHandle == null && size.width > 0 && size.height > 0) {
            activeInteraction?.selection.orEmpty()
        } else emptyList()
        if (selectionRects.isNotEmpty()) {
            val topMost = selectionRects.minBy { it.top }
            val bottomMost = selectionRects.maxBy { it.top + it.height }
            val barTopPx = headerTopPx + ((topMost.top - position.top) * position.scale).toFloat() - 52f * density
            val barY = if (barTopPx >= 8f * density) barTopPx.roundToInt()
            else (headerTopPx + ((bottomMost.top + bottomMost.height - position.top) * position.scale).toFloat() + 26f * density)
                .roundToInt()
                .coerceIn((8f * density).roundToInt(), (size.height - 56f * density).roundToInt().coerceAtLeast(8))
            val palette = rememberDocumentOfficePalette()
            Surface(
                shape = KiyoriUiShapes.pill,
                color = palette.card,
                shadowElevation = 6.dp,
                border = BorderStroke(0.5.dp, palette.border),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, barY) }
                    .padding(horizontal = 12.dp),
            ) {
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val quickItems = listOf(
                        Triple("加粗", Icons.Outlined.FormatBold) { onSelectionCommand(".uno:Bold", emptyMap()) },
                        Triple("高亮", Icons.Outlined.Highlight) {
                            onSelectionCommand(".uno:CharBackColor", mapOf("CharBackColor" to DocumentOfficeArgument.IntegerNumber(0xFFF176)))
                        },
                        Triple("批注", Icons.Outlined.Comment) { onSelectionAnnotation() },
                        Triple("清格式", Icons.Outlined.FormatClear) { onSelectionCommand(".uno:ResetAttributes", emptyMap()) },
                        Triple("删除", Icons.Outlined.DeleteOutline) { onSelectionCommand(".uno:Delete", emptyMap()) },
                        Triple("全选", Icons.Outlined.SelectAll) { onSelectionCommand(".uno:SelectAll", emptyMap()) },
                    )
                    quickItems.forEach { (label, icon, action) ->
                        Row(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(KiyoriUiShapes.control)
                                .clickable(enabled = enabled, onClick = action)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(icon, label, Modifier.size(16.dp), tint = if (enabled) palette.ink else palette.disabled)
                            Text(label, style = MaterialTheme.typography.labelSmall, color = if (enabled) palette.ink else palette.disabled, maxLines = 1)
                        }
                    }
                }
            }
        }

        // ── WPS 风格浮动页码 / 缩放胶囊（点击可直达跳页） ──
        AnimatedVisibility(
            visible = hudVisible && (writer || slides || hudZoomVisible),
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.standardEffectsSpec(reducedMotion)),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = if (showZipper) 38.dp else 14.dp),
        ) {
            Surface(
                shape = KiyoriUiShapes.pill,
                color = Color(0xCC1E222B),
                contentColor = Color.White,
                shadowElevation = 2.dp,
                modifier = if (writer || slides) Modifier.clickable(onClick = onRequestPageJump) else Modifier,
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (writer || slides) {
                        Text(
                            "${pageIndex + 1} / $pageCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (hudZoomVisible || calc) {
                        Text(
                            "$zoomPercent%",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }

        if (showZipper) {
            val zipper = documentViewerZipperItem(facts, maximumTop)
            DocumentViewerZipper(
                documentOfficeScrollFraction(position.top, maximumTop),
                zipper,
                { navigate(position.copy(top = documentOfficeScrollTop(it, maximumTop))) },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        problem?.let {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = KiyoriUiShapes.control,
                modifier = Modifier.align(Alignment.TopCenter).padding(16.dp),
            ) {
                Text(it, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * WPS 风格幻灯片全屏放映模式（PPTX 的 MODE_READ）：
 * 深色剧场背景、整页左右滑动 / 点击边缘翻页、底部缩略图预览条、演讲者备注面板与自动屏幕常亮。
 */
@Composable
internal fun DocumentOfficePresentationPlayer(
    workspace: DocumentWorkspace,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val engine = workspace.officeEngine
    val state = engine?.state?.collectAsState()?.value
    val view = state?.view
    val decorView = LocalView.current
    DisposableEffect(decorView) {
        val previous = decorView.keepScreenOn
        decorView.keepScreenOn = true
        onDispose { decorView.keepScreenOn = previous }
    }
    LaunchedEffect(workspace.document?.id) { workspace.prepareOfficeIndex() }
    if (engine == null || state == null || view == null || state.status != DocumentOfficeEngineStatus.READY) {
        Box(modifier.fillMaxSize().background(Color(0xFF101216)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(color = Color.White)
                Text("正在准备演示文稿放映…", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onExit) { Text("退出放映", color = Color.White) }
            }
        }
        return
    }
    val geometry = view.geometry
    val slideCount = geometry.descriptor.partCount.coerceAtLeast(1)
    val pagerState = rememberPagerState(initialPage = geometry.currentPart.coerceIn(0, slideCount - 1)) { slideCount }
    var showHud by remember { mutableStateOf(true) }
    var showNotes by remember { mutableStateOf(false) }
    var autoPlay by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val slideCache = remember(engine, view.generation, view.renderRevision) {
        mutableStateMapOf<Int, Bitmap>()
    }
    val bitmapPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }

    // 预渲染当前页及全部剩余幻灯片，放映翻页瞬时切换无白屏。
    LaunchedEffect(view.generation, view.renderRevision, pagerState.currentPage) {
        val order = documentOfficePageRenderOrder(pagerState.currentPage, slideCount)
        for (part in order) {
            if (slideCache.containsKey(part)) continue
            val req = documentOfficeWholePageRequest(
                view.generation, view.renderRevision, part,
                0, 0, geometry.widthTwips, geometry.heightTwips,
                targetPixelWidth = 1280,
            )
            val tile = runCatching { engine.renderTile(req) }.getOrNull() ?: break
            val bmp = withContext(Dispatchers.Default) { tile.toAndroidBitmap() }
            currentCoroutineContext().ensureActive()
            slideCache[part] = bmp
            yield()
        }
    }

    val reducedMotion = rememberKiyoriReducedMotion()
    LaunchedEffect(autoPlay, pagerState.currentPage, slideCount, reducedMotion) {
        if (autoPlay && slideCount > 1) {
            delay(5000)
            val next = if (pagerState.currentPage + 1 < slideCount) pagerState.currentPage + 1 else 0
            if (reducedMotion) pagerState.scrollToPage(next)
            else pagerState.animateScrollToPage(next, animationSpec = KiyoriMotion.standardEffectsSpec(false))
        }
    }

    val slideMeta = workspace.officeIndex?.slides?.getOrNull(pagerState.currentPage)

    Box(modifier.fillMaxSize().background(Color(0xFF0E1014))) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val bitmap = slideCache[page]
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable { showHud = !showHud },
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Canvas(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .aspectRatio(geometry.widthTwips.toFloat() / geometry.heightTwips.coerceAtLeast(1).toFloat()),
                    ) {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawBitmap(bitmap, null, RectF(0f, 0f, size.width, size.height), bitmapPaint)
                        }
                    }
                } else {
                    CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f))
                }
            }
        }

        // 顶部半透明放映控制条
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.standardEffectsSpec(reducedMotion)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(color = Color(0xCC12151C), contentColor = Color.White, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onExit) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "退出放映", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            workspace.document?.name.orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                        )
                        Text(
                            "放映中 · 第 ${pagerState.currentPage + 1} / $slideCount 页",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                    IconButton(onClick = { showNotes = !showNotes }) {
                        Icon(
                            Icons.Outlined.SpeakerNotes,
                            "演讲者备注",
                            tint = if (showNotes) Color(0xFFFFB74D) else Color.White,
                        )
                    }
                    IconButton(onClick = { autoPlay = !autoPlay }) {
                        Icon(
                            if (autoPlay) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline,
                            if (autoPlay) "暂停自动放映" else "自动放映",
                            tint = if (autoPlay) Color(0xFF81C784) else Color.White,
                        )
                    }
                }
            }
        }

        // 底部缩略图胶片条 + 上一页 / 下一页按钮
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.standardEffectsSpec(reducedMotion)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(color = Color(0xD812151C), contentColor = Color.White, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp)) {
                    if (showNotes) {
                        Surface(
                            color = Color(0xFF1E232E),
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("演讲者备注 · 第 ${pagerState.currentPage + 1} 页", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFFB74D))
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    slideMeta?.notes?.ifBlank { null } ?: "本页暂无演讲者备注。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.9f),
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    LazyRow(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(slideCount) { idx ->
                            val selected = idx == pagerState.currentPage
                            val thumb = slideCache[idx]
                            Box(
                                Modifier
                                    .width(76.dp)
                                    .height(46.dp)
                                    .clip(KiyoriUiShapes.small)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) Color(0xFFFF7043) else Color.White.copy(alpha = 0.24f),
                                        shape = KiyoriUiShapes.small,
                                    )
                                    .background(Color(0xFF252A34))
                                    .clickable {
                                        scope.launch {
                                            if (reducedMotion) pagerState.scrollToPage(idx)
                                            else pagerState.animateScrollToPage(idx, animationSpec = KiyoriMotion.standardEffectsSpec(false))
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (thumb != null) {
                                    Canvas(Modifier.fillMaxSize()) {
                                        drawIntoCanvas { c ->
                                            c.nativeCanvas.drawBitmap(thumb, null, RectF(0f, 0f, size.width, size.height), bitmapPaint)
                                        }
                                    }
                                }
                                Text(
                                    "${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .background(Color(0xAA000000), KiyoriUiShapes.extraSmall)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val target = (pagerState.currentPage - 1).coerceAtLeast(0)
                                    if (reducedMotion) pagerState.scrollToPage(target)
                                    else pagerState.animateScrollToPage(target, animationSpec = KiyoriMotion.standardEffectsSpec(false))
                                }
                            },
                            enabled = pagerState.currentPage > 0,
                        ) { Text("上一页", color = if (pagerState.currentPage > 0) Color.White else Color.White.copy(alpha = 0.35f)) }
                        Text(
                            "${pagerState.currentPage + 1} / $slideCount",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val target = (pagerState.currentPage + 1).coerceAtMost(slideCount - 1)
                                    if (reducedMotion) pagerState.scrollToPage(target)
                                    else pagerState.animateScrollToPage(target, animationSpec = KiyoriMotion.standardEffectsSpec(false))
                                }
                            },
                            enabled = pagerState.currentPage < slideCount - 1,
                        ) { Text("下一页", color = if (pagerState.currentPage < slideCount - 1) Color.White else Color.White.copy(alpha = 0.35f)) }
                    }
                }
            }
        }
    }
}

/**
 * WPS 风格表格移动数据视图（XLSX 的 MODE_READ）：
 * 针对手机竖屏优化的卡片式数据浏览器，展示行号、单元格值与公式，点击任意单元格直达原表格画布对应位置。
 */
@Composable
internal fun DocumentOfficeSheetReaderView(
    workspace: DocumentWorkspace,
    activePart: Int,
    onSelectPart: (Int) -> Unit,
    onJumpToCell: (Int, String) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(workspace.document?.id) { workspace.prepareOfficeIndex() }
    val index = workspace.officeIndex
    var filter by remember(workspace.document?.id) { mutableStateOf("") }
    var selectedSheet by remember(workspace.document?.id, activePart) { mutableIntStateOf(activePart) }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("表格移动视图", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = onExit, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                Text("返回原表格")
            }
        }
        if (workspace.officeIndexLoading && index == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("正在解析工作表数据…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            return
        }
        if (index == null || index.sheets.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(workspace.officeIndexError ?: "暂无可展示的工作表数据", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return
        }
        val sheet = index.sheets.getOrNull(selectedSheet.coerceIn(0, index.sheets.lastIndex)) ?: index.sheets.first()
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(index.sheets) { idx, item ->
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = "${item.name} (${item.rows.size})",
                    selected = idx == sheet.index,
                    onClick = { selectedSheet = idx; onSelectPart(idx) },
                )
            }
        }
        KiyoriSearchField(
            value = filter,
            onValueChange = { filter = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            singleLine = true,
            label = "在「${sheet.name}」中筛选单元格或公式",
        )
        val query = filter.trim()
        val rows = remember(sheet, query) {
            if (query.isEmpty()) sheet.rows
            else sheet.rows.filter { row ->
                row.cells.any { it.ref.contains(query, true) || it.value.contains(query, true) || it.formula?.contains(query, true) == true }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rows.isEmpty()) {
                item {
                    Text(
                        if (query.isEmpty()) "该工作表暂无非空单元格。" else "没有匹配「$query」的数据行。",
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(rows, key = { "${sheet.index}-${it.rowNumber}" }) { row ->
                com.kiyori.ui.components.KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    tier = com.kiyori.design.theme.KiyoriSurfaceTier.CARD,
                    cornerRadius = 14.dp,
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "第 ${row.rowNumber} 行",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        row.cells.forEach { cell ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.small)
                                    .clickable { onJumpToCell(sheet.index, cell.ref) }
                                    .padding(vertical = 3.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = KiyoriUiShapes.extraSmall,
                                ) {
                                    Text(
                                        cell.ref,
                                        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(cell.value, style = MaterialTheme.typography.bodyMedium)
                                    cell.formula?.let { formula ->
                                        Text(
                                            "=$formula",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
