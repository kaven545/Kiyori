package com.kiyori.feature.documents

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.webview.workspace.editor.CodeEditor
import com.kiyori.feature.chat.webview.workspace.editor.EditorInteractionState
import com.kiyori.feature.chat.webview.workspace.editor.LanguageDetector
import com.kiyori.feature.chat.webview.workspace.editor.NativeCodeEditor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 文本族的三张画布。这里只画正文：顶栏、底栏、抽屉与模式状态都归 [DocumentViewerScreen]。
 * 画布不自己决定是否可编辑，由调用方按 [DocumentViewerMode] 选择，避免两处判断不一致。
 */
@Composable
internal fun DocumentTextCodeCanvas(workspace: DocumentWorkspace, document: WorkspaceDocument, readOnly: Boolean,
    onEditor: (NativeCodeEditor?) -> Unit, onInteraction: (EditorInteractionState) -> Unit, modifier: Modifier = Modifier) {
    if (!readOnly && !document.hasTextBuffer) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (workspace.busy) CircularProgressIndicator() else Text("正在准备大文本编辑缓冲…")
        }
        return
    }
    // 编辑/预览仅改变只读能力，复用同一个编辑器，避免重建绘制区域和丢失光标。
    key(document.id) {
        CodeEditor(document.text, LanguageDetector.detectLanguage(document.name), workspace::update,
            modifier = modifier, readOnly = readOnly || workspace.busy, softWrap = workspace.softWrap,
            showLineNumbers = workspace.editorPreferences.lineNumbers,
            // 符号快捷条由 DocumentViewerScreen Shell 唯一持有，避免编辑态底部叠加两条重复横向工具条。
            showSymbolBar = false,
            showScrollHandle = true,
            fontSizeSp = workspace.editorPreferences.fontSize, enableCompletion = false,
            editorRef = onEditor, onInteractionStateChanged = onInteraction,
            onUndo = workspace::undoEdit, onRedo = workspace::redoEdit)
    }
}

/**
 * 仅组合可见章节及相邻预取项，禁止在 verticalScroll 中展开整本小说。
 * LazyListState 是视口，Workspace 仍持有章节/章内像素与显式导航意图。
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun DocumentReadingCanvas(workspace: DocumentWorkspace, document: WorkspaceDocument,
    sections: List<DocumentSection>, sectionIndex: Int, scroll: LazyListState, search: DocumentSearch, highlight: Boolean,
    narrationRange: IntRange?, narrationSection: Int?, paper: DocumentPaperColors?, onLink: (String) -> Unit,
    onScroll: (Float, Boolean) -> Unit, onTap: () -> Unit, onVisibleCharacter: (DocumentReadingViewportCharacter) -> Unit,
    readingWidth: Int?, readingMargin: Int, contentPadding: PaddingValues, modifier: Modifier = Modifier, viewportInset: Dp = 0.dp,
    viewportBottomInset: Dp = 0.dp, inputEnabled: Boolean = true, onPageTurn: () -> Unit = {}) {
    val latestScroll by rememberUpdatedState(onScroll)
    val latestTap by rememberUpdatedState(onTap)
    val latestVisibleCharacter by rememberUpdatedState(onVisibleCharacter)
    val latestPageTurn by rememberUpdatedState(onPageTurn)
    val tapToTurn by rememberUpdatedState(workspace.editorPreferences.tapToTurn && paper != null)
    val pageAnimation by rememberUpdatedState(workspace.editorPreferences.novel.pageAnimation)
    val reducedMotion by rememberUpdatedState(rememberKiyoriReducedMotion())
    val scope = rememberCoroutineScope()
    val turnFraction = remember(scroll) { Animatable(0f) }
    val outgoingPage = rememberGraphicsLayer()
    var outgoingSnapshot by remember(scroll) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var incomingSnapshot by remember(scroll) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var turnJob by remember(scroll) { mutableStateOf<Job?>(null) }
    var pageDrag by remember(scroll) { mutableStateOf<DocumentReadingPageDrag?>(null) }
    var turnDirection by remember(scroll) { mutableIntStateOf(1) }
    var turning by remember(scroll) { mutableStateOf(false) }
    var capturing by remember(scroll) { mutableStateOf(false) }
    var positioning by remember(scroll) { mutableStateOf(false) }
    val novel = paper != null && document.kind in setOf(DocumentKind.TEXT, DocumentKind.EPUB)
    val novelStyle = workspace.editorPreferences.novel
    val context = androidx.compose.ui.platform.LocalContext.current
    val fontError = remember(novel, novelStyle.fontPath, context) {
        if (!novel || novelStyle.fontPath.isBlank()) null else try {
            val file = java.io.File(novelStyle.fontPath).canonicalFile
            require(file.parentFile == java.io.File(context.noBackupFilesDir, "document_workbench/fonts").canonicalFile && file.isFile)
            checkNotNull(android.graphics.Typeface.Builder(file).build())
            null
        } catch (failure: Exception) { "导入字体不可用（${failure.javaClass.simpleName}），请重新导入或选择系统字体。" }
    }
    if (fontError != null) {
        Column(modifier.padding(24.dp)) {
            Text(fontError, color = MaterialTheme.colorScheme.error)
            TextButton({ workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = novelStyle.copy(fontPath = "", font = 0))) }) {
                Text("使用系统字体")
            }
        }
        return
    }
    val latestStyle by rememberUpdatedState(novelStyle)
    val latestInputEnabled by rememberUpdatedState(inputEnabled)
    val readingTarget = document.readingTarget
    val focus = remember { FocusRequester() }
    LaunchedEffect(inputEnabled, novel) { if (inputEnabled && novel) focus.requestFocus() }
    val pageGeometry = remember(document.id) { DocumentReadingPageGeometry() }
    val pageHistory = remember(document.id) { DocumentReadingPageHistory() }
    var pageEndAnchor by remember(document.id) { mutableStateOf<DocumentReadingPageAnchor?>(null) }
    val density = LocalDensity.current
    val measuredTextStyle = if (novel) documentNovelTextStyle(novelStyle) else null
    val lineHeight = with(density) { measuredTextStyle?.lineHeight?.toPx() ?: 24f }
    val textCache = remember(document.id, sections) { DocumentReadingCache() }
    LaunchedEffect(scroll, textCache, sections) {
        snapshotFlow { scroll.firstVisibleItemIndex }.distinctUntilChanged().collectLatest { index ->
            // 提前读取相邻片段，避免每跨一个 8K/12K 片段都从短占位跳成长正文。
            for (candidate in listOf(index, index + 1, index - 1, index + 2)) {
                val entry = sections.getOrNull(candidate) ?: continue
                if (entry.image != null) continue
                try { textCache.read(candidate, entry) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* 可见项负责显示读取失败，预取不发布重复错误。 */ }
            }
        }
    }
    var viewportOrigin by remember { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    val pageTurnLayout = novel && novelStyle.pageAnimation != 3
    val safeLineHeight = if (pageTurnLayout) with(LocalDensity.current) {
        (documentNovelFontHeight(novelStyle, title = false) * novelStyle.lineSpacing / 10f).toDp().value
    } else 0f
    val novelTopInset = if (novel) {
        if (pageTurnLayout) documentNovelPageEdgeInset(safeLineHeight, novelStyle.top,
            contentPadding.calculateTopPadding().value).dp else novelStyle.top.dp
    } else 24.dp
    val novelBottomInset = if (novel) {
        if (pageTurnLayout) documentNovelPageEdgeInset(safeLineHeight, novelStyle.bottom,
            contentPadding.calculateBottomPadding().value).dp else novelStyle.bottom.dp
    } else 24.dp
    val requestedListTopInset = contentPadding.calculateTopPadding() + novelTopInset
    val requestedListBottomInset = contentPadding.calculateBottomPadding() + novelBottomInset
    val minimumLineHeight = if (pageTurnLayout) maxOf(lineHeight,
        documentNovelFontHeight(novelStyle, title = true) * novelStyle.lineSpacing / 10f) else lineHeight
    val verticalLayout = if (pageTurnLayout && viewportHeight > 0) with(density) {
        documentNovelVerticalLayout(viewportHeight.toFloat(), kotlin.math.ceil(minimumLineHeight),
            contentPadding.calculateTopPadding().toPx(), contentPadding.calculateBottomPadding().toPx(),
            requestedListTopInset.toPx(), requestedListBottomInset.toPx())
    } else null
    val fitsLine = verticalLayout?.canFitLine != false
    val latestFitsLine by rememberUpdatedState(fitsLine)
    val listTopInset = verticalLayout?.let { with(density) { it.top.toDp() } } ?: requestedListTopInset
    val listBottomInset = verticalLayout?.let { with(density) { it.bottom.toDp() } } ?: requestedListBottomInset
    val topInset = with(LocalDensity.current) {
        if (novel) listTopInset.toPx() else viewportInset.toPx()
    }
    val bottomInset = with(LocalDensity.current) {
        if (novel) listBottomInset.toPx() else viewportBottomInset.toPx()
    }
    val viewportTop = viewportOrigin + topInset
    var visibleCharacter by remember(document.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    val target = readingTarget
    var positionedTarget by remember(document.id) { mutableStateOf<DocumentReadingTarget?>(null) }
    var layoutStyle by remember(document.id) { mutableStateOf(novelStyle) }
    if (!layoutStyle.layoutEquals(novelStyle)) layoutStyle = novelStyle
    fun anchor() = DocumentReadingPageAnchor(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
    fun pageBottom(height: Float): Float {
        val end = pageEndAnchor ?: return height - bottomInset
        val item = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == end.section } ?: return height - bottomInset
        return minOf(height - bottomInset, topInset + item.offset + end.offset)
    }
    var settledLayout by remember(scroll) { mutableStateOf<List<Triple<Int, Int, Int>>?>(null) }
    fun layoutSignature(): List<Triple<Int, Int, Int>> =
        scroll.layoutInfo.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) } + listOf(
            Triple(-1, pageGeometry.revision, 0), Triple(-2, viewportWidth, viewportHeight),
            Triple(-3, topInset.toBits(), bottomInset.toBits()))
    suspend fun movePage(distance: Float) {
        // scrollBy 会积累未消费的小数，下一页的取整误差可能接近 1px。以当前整数锚点
        // 计算绝对目标，每次误差限定在半像素，并与行裁切共用同一容差。
        scroll.scrollToItem(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset + distance.roundToInt())
    }
    suspend fun awaitPageLayout() {
        // 上次已跨过绘制帧且内容/视口没有变化时，直接冻结当前页；每次手势不再先空等
        // 四帧。新页、异步正文、字体、尺寸与高亮变化仍必须经过完整的稳定布局检查。
        if (!scroll.isScrollInProgress && settledLayout == layoutSignature() &&
            scroll.layoutInfo.visibleItemsInfo.all { pageGeometry.isReady(it.index) }) return
        // 等待可见正文完成读取/转换/测量，并跨过绘制帧；不能把 120dp 占位录成目标页。
        withTimeout(10_000) {
            var previous: List<Triple<Int, Int, Int>>? = null
            var stableFrames = 0
            while (stableFrames < 2) {
                withFrameNanos { }
                val items = scroll.layoutInfo.visibleItemsInfo
                val signature = layoutSignature()
                val ready = items.isNotEmpty() && items.all { pageGeometry.isReady(it.index) }
                stableFrames = if (ready && signature == previous) stableFrames + 1 else 0
                previous = signature
            }
            withFrameNanos { }
            settledLayout = previous
        }
    }
    LaunchedEffect(pageTurnLayout, viewportWidth, viewportHeight, topInset, bottomInset, layoutStyle, sections, document.revision,
        workspace.editorPreferences.justify, target, density) {
        turnJob?.cancel()
        turnJob?.join()
        pageHistory.clear()
        pageEndAnchor = null
        settledLayout = null
        if (pageTurnLayout && viewportHeight > 0 && fitsLine && readingTarget == null) {
            positioning = true
            try {
                awaitPageLayout()
                // 书首标题的主动留白仍由排版设置控制；恢复到正文中间才对齐完整首行。
                val correction = if (scroll.canScrollBackward) pageGeometry.alignmentOffset(viewportTop) else 0f
                if (kotlin.math.abs(correction) > DOCUMENT_PAGE_PIXEL_TOLERANCE) movePage(correction)
            } catch (failure: TimeoutCancellationException) {
                workspace.reportReadingError(document.id, IllegalStateException("正文尚未完成排版，请重新打开文档", failure))
            } finally { positioning = false }
        }
    }
    LaunchedEffect(target, scroll, sections) {
        positionedTarget = null
        if (target == null || target.section !in sections.indices) return@LaunchedEffect
        turnJob?.cancel()
        turnJob?.join()
        pageHistory.clear()
        pageEndAnchor = null
        try {
            scroll.scrollToItem(target.section, if (target.coordinate == DocumentReadingCoordinate.PIXEL) target.offset else 0)
            if (target.coordinate == DocumentReadingCoordinate.CHARACTER) positionedTarget = target
        } finally {
            if (target.coordinate == DocumentReadingCoordinate.PIXEL || positionedTarget != target) {
                workspace.finishReadingNavigation(document.id, target)
                workspace.saveReadingPosition(document.id, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
            }
        }
    }
    LaunchedEffect(scroll) {
        snapshotFlow { Triple(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset, visibleCharacter) }
            .distinctUntilChanged().debounce(350).collect { (index, offset, anchor) ->
                if (latestFitsLine && !capturing && !turning && !positioning) workspace.saveReadingPosition(document.id, index, offset, anchor?.second?.takeIf { anchor.first == index })
            }
    }
    DisposableEffect(scroll) {
        onDispose { if (latestFitsLine && !capturing && !turning && !positioning) workspace.saveReadingPosition(document.id, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset,
            visibleCharacter?.second?.takeIf { visibleCharacter?.first == scroll.firstVisibleItemIndex }) }
    }
    // 朗读可以跨章；先让目标项进入组合，再由正文测量定位到句子。
    LaunchedEffect(narrationRange, narrationSection) {
        if (narrationRange != null && narrationSection != null && narrationSection in sections.indices &&
            scroll.layoutInfo.visibleItemsInfo.none { it.index == narrationSection })
            scroll.scrollToItem(narrationSection)
    }
    val chromeScroll = remember(scroll) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) latestScroll(consumed.y + available.y, !scroll.canScrollBackward)
                return Offset.Zero
            }
        }
    }
    val content = paper?.let { Color(it.text) } ?: MaterialTheme.colorScheme.onSurface
    fun turnPage(direction: Int, height: Int, drag: DocumentReadingPageDrag? = null) {
        if (!fitsLine || readingTarget != null || positioning) return
        if (turning || capturing || direction > 0 && !scroll.canScrollForward || direction < 0 && !scroll.canScrollBackward) return
        if (pageTurnLayout && direction > 0 && scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.let { last ->
            last.index == sections.lastIndex && pageGeometry.isReady(last.index) &&
                (if (sections[last.index].image != null) last.offset + last.size <= height - bottomInset
                else !pageGeometry.hasLineAfter(viewportOrigin + height - bottomInset))
        } == true) return
        capturing = true
        latestPageTurn()
        pageDrag = drag
        turnJob = scope.launch {
            var original = anchor()
            val originalEnd = pageEndAnchor
            var committed = false
            try {
                // 普通 Markdown 等文本没有小说行几何，继续使用自身的连续滚动路径。
                val animation = if (novel) pageAnimation else 3
                val available = (height - topInset - bottomInset).coerceAtLeast(lineHeight)
                if (animation == 3) {
                    scroll.animateScrollBy(direction * available, KiyoriMotion.standardEffectsSpec(reducedMotion))
                    committed = true
                    return@launch
                }
                awaitPageLayout()
                original = anchor()
                val known = pageHistory.adjacent(original, direction)
                val forwardDistance = if (direction > 0)
                    pageGeometry.nextLineDistance(viewportTop, viewportOrigin + pageBottom(height.toFloat())) else null
                val distance = when {
                    direction > 0 -> forwardDistance ?: available
                    else -> pageGeometry.previousDistance(viewportTop, viewportTop + available, -available)
                }
                // 静止页和两张快照均经过 visibleBounds；动画不能再次用不同规则裁掉边缘。
                if (animation < 3) outgoingSnapshot = outgoingPage.toImageBitmap()
                turning = animation < 3
                turnDirection = direction
                turnFraction.snapTo(0f)
                if (known != null) scroll.scrollToItem(known.section, known.offset)
                else movePage(distance)
                awaitPageLayout()
                if (known == null) {
                    // 仅新页准备阶段允许一次行顶对齐；静止/动画结束后绝不再次移动正文。
                    val correction = pageGeometry.alignmentOffset(viewportTop, direction)
                    if (kotlin.math.abs(correction) > DOCUMENT_PAGE_PIXEL_TOLERANCE) {
                        movePage(correction)
                        awaitPageLayout()
                    }
                }
                val destination = anchor()
                // 首次回翻遇到大小行高/段距时，装满前页可能重画当前页首。原页首就是前页
                // 的独占终点；直到再次显式导航/重排前，绘制和正向返回都保留同一边界。
                val destinationEnd = if (direction < 0) original else pageHistory.adjacent(destination, 1)
                if (pageEndAnchor != destinationEnd) {
                    pageEndAnchor = destinationEnd
                    settledLayout = null
                    awaitPageLayout()
                }
                if (animation < 3) {
                    incomingSnapshot = outgoingPage.toImageBitmap()
                    val complete = drag?.released?.await() ?: true
                    val start = drag?.fraction ?: 0f
                    turnFraction.snapTo(start)
                    drag?.settling = true
                    val end = if (complete) 1f else 0f
                    val turnSpec = if (reducedMotion) {
                        KiyoriMotion.fastEffectsSpec<Float>(reducedMotion = true)
                    } else {
                        tween(
                            durationMillis = (KiyoriMotion.DURATION_MEDIUM_MS * kotlin.math.abs(end - start)).toInt().coerceAtLeast(80),
                            easing = KiyoriMotion.EmphasizedDecelerateEasing,
                        )
                    }
                    turnFraction.animateTo(end, turnSpec)
                    if (!complete) return@launch
                }
                pageHistory.record(original, destination, direction)
                committed = true
            } catch (failure: TimeoutCancellationException) {
                workspace.reportReadingError(document.id, IllegalStateException("目标页尚未完成排版，请重试翻页", failure))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { workspace.reportReadingError(document.id, failure) }
            finally {
                if (!committed) withContext(NonCancellable) {
                    pageEndAnchor = originalEnd
                    scroll.scrollToItem(original.section, original.offset)
                }
                turning = false
                outgoingSnapshot = null
                incomingSnapshot = null
                pageDrag = null
                capturing = false
                if (committed) workspace.saveReadingPosition(document.id, scroll.firstVisibleItemIndex,
                    scroll.firstVisibleItemScrollOffset, visibleCharacter?.second?.takeIf { visibleCharacter?.first == scroll.firstVisibleItemIndex })
            }
        }
    }
    val latestTurn by rememberUpdatedState { direction: Int, height: Int -> turnPage(direction, height) }
    val latestDragTurn by rememberUpdatedState { drag: DocumentReadingPageDrag, height: Int -> turnPage(drag.direction, height, drag) }
    val turnLayer = if (novel && novelStyle.pageAnimation != 3) Modifier.documentPageTurn(outgoingPage, outgoingSnapshot, incomingSnapshot, pageDrag, turnFraction, turning,
        novelStyle.pageAnimation, turnDirection, Color(paper.background)) else Modifier
    Box(modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize()
        .onGloballyPositioned { viewportOrigin = it.boundsInWindow().top; viewportHeight = it.size.height; viewportWidth = it.size.width }
        .background(paper?.let { Color(it.background) } ?: MaterialTheme.colorScheme.surface)
        .then(turnLayer)
        .then(if (pageTurnLayout) Modifier.drawWithContent {
            if (!fitsLine) return@drawWithContent
            val (top, bottom) = pageGeometry.visibleBounds(viewportOrigin + topInset, viewportOrigin + pageBottom(size.height))
            // 静止页面和下一页同样裁到完整行；旧页录制经过同一路径，不只在动画时遮半行。
            val clipTop = (top - viewportOrigin).coerceIn(0f, size.height)
            clipRect(top = clipTop, bottom = (bottom - viewportOrigin).coerceIn(clipTop, size.height)) {
                this@drawWithContent.drawContent()
            }
        } else Modifier)
        .focusRequester(focus).onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            val direction = if (novel && latestInputEnabled && !key.isCtrlPressed && !key.isAltPressed)
                documentNovelKeyDirection(key.keyCode, latestStyle) else null
            if (direction == null) false else {
                if (key.action == android.view.KeyEvent.ACTION_DOWN && key.repeatCount == 0)
                    latestTurn(direction, scroll.layoutInfo.viewportSize.height)
                true
            }
        }.focusable(novel && inputEnabled)
        .nestedScroll(chromeScroll).pointerInput(scroll) { detectTapGestures { point ->
            val zone = latestStyle.tapZone / 100f
            if (!latestInputEnabled) return@detectTapGestures
            if (!turning && !capturing && tapToTurn && (point.x < size.width * zone || point.x > size.width * (1f - zone))) {
                val direction = (if (point.x < size.width * zone) -1 else 1) * if (latestStyle.reverseTap) -1 else 1
                latestTurn(direction, size.height)
            } else if (!turning && !capturing) latestTap()
        } }.then(if (novel && pageAnimation != 3) Modifier.pointerInput(scroll, density) {
            var distance = 0f
            var gesture: DocumentReadingPageDrag? = null
            val velocity = VelocityTracker()
            detectHorizontalDragGestures(onDragStart = { distance = 0f; gesture = null; velocity.resetTracking() },
                onDragCancel = { gesture?.released?.complete(false); gesture = null },
                onDragEnd = {
                    val complete = latestInputEnabled && documentReadingCompletesDrag(distance, size.width,
                        latestStyle.swipeThreshold, velocity.calculateVelocity().x, 800.dp.toPx(), 8.dp.toPx())
                    val active = gesture
                    if (active != null) active.released.complete(complete && active.fraction > 0f)
                    else if (complete && pageAnimation == 4) latestTurn(if (distance < 0) 1 else -1, size.height)
                    gesture = null
                }) { change, delta ->
                if (latestInputEnabled) {
                    velocity.addPosition(change.uptimeMillis, change.position)
                    change.consume(); distance += delta
                    if (gesture == null && !capturing && !turning && pageAnimation < 3 && kotlin.math.abs(distance) > 1f) {
                        gesture = DocumentReadingPageDrag(if (distance < 0) 1 else -1, size.width)
                        latestDragTurn(gesture!!, size.height)
                    }
                    gesture?.distance = distance
                }
            }
        } else Modifier),
        state = scroll, userScrollEnabled = inputEnabled && (!novel || novelStyle.pageAnimation == 3),
        horizontalAlignment = Alignment.CenterHorizontally,
        // 文末也要允许末行滚到页首；否则最大滚动位置把首行卡在半截，向回校正又遮住末行。
        // 翻页入口依据最后实际文字行停止，尾部留白不会变成可翻的空白页。
        contentPadding = PaddingValues(top = listTopInset, bottom = listBottomInset +
            if (pageTurnLayout) with(density) { (viewportHeight - topInset - bottomInset).coerceAtLeast(0f).toDp() } else 0.dp)) {
        itemsIndexed(sections, key = { index, _ -> index }, contentType = { _, _ -> document.kind }) { index, item ->
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 与 Legado 的 visibleWidth = viewWidth - paddingLeft - paddingRight 一致，明确给正文
            // 一个有界宽度。不能先按整屏测量文字再画内边距，否则右侧看似被裁掉。
            val horizontal = documentNovelHorizontalLayout(maxWidth.value.coerceAtLeast(1f), novelStyle.left, novelStyle.right)
            DocumentReadingSelection(enabled = !novel || novelStyle.selectText) {
                Column(if (novel) Modifier.fillMaxWidth().absolutePadding(left = horizontal.left.dp, right = horizontal.right.dp)
                    else Modifier.let { if (readingWidth != null) it.widthIn(max = readingWidth.dp) else it }
                        .fillMaxWidth().padding(start = if (readingWidth != null) readingMargin.dp else 16.dp,
                            end = if (readingWidth != null) readingMargin.dp else 16.dp)) {
                    CompositionLocalProvider(LocalContentColor provides content) {
                        if (document.kind != DocumentKind.MARKDOWN && item.chapterStart && (!novel || novelStyle.titleMode != 2)) {
                            val titleKey = remember { Any() }
                            var titleCoordinates by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
                            var titleLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                            DisposableEffect(pageGeometry, titleKey) { onDispose { pageGeometry.remove(titleKey) } }
                            Text(item.title, style = if (novel) documentNovelTextStyle(novelStyle, title = true) else MaterialTheme.typography.titleLarge,
                                fontSize = if (novel) (novelStyle.textSize + novelStyle.titleSize).coerceAtLeast(1).sp else (workspace.fontSize + 4f).sp,
                                modifier = Modifier.fillMaxWidth().padding(top = if (novel) novelStyle.titleTop.dp else if (index == 0) 0.dp else 24.dp,
                                    bottom = if (novel) novelStyle.titleBottom.dp else 0.dp)
                                    .onGloballyPositioned { node -> titleCoordinates = node; titleLayout?.let { pageGeometry.update(titleKey, node, it) } },
                                onTextLayout = { result -> titleLayout = result; titleCoordinates?.let { pageGeometry.update(titleKey, it, result) } })
                            Spacer(Modifier.height(if (novel) documentNovelParagraphGap(novelStyle, title = true) else 16.dp))
                        }
                        DocumentReadingBody(workspace, document, item, index, search, highlight, textCache,
                            narrationRange.takeIf { index == narrationSection }, paper,
                            target = positionedTarget, onNavigationFinished = { finished ->
                                workspace.finishReadingNavigation(document.id, finished)
                                workspace.saveReadingPosition(document.id, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
                            }, onLink = onLink, viewportTop = viewportTop, pageGeometry = pageGeometry, scroll = scroll,
                            onVisibleCharacter = { character ->
                                if (!latestFitsLine) return@DocumentReadingBody
                                visibleCharacter = index to character
                                latestVisibleCharacter(DocumentReadingViewportCharacter(index,
                                    scroll.firstVisibleItemScrollOffset, character))
                            })
                    }
                }
            }
            }
        }
    }
    // 不替换 Lazy 项，保持章节 key 与阅读位置；窗口扩大后继续显示同一正文。
    if (!fitsLine) Text("阅读区域不足一整行，请扩大窗口，或在界面设置减小字号、页眉和页脚边距。",
        Modifier.align(Alignment.Center).padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DocumentReadingBody(workspace: DocumentWorkspace, document: WorkspaceDocument, section: DocumentSection?,
    sectionIndex: Int, search: DocumentSearch, highlight: Boolean, textCache: DocumentReadingCache, narrationRange: IntRange?,
    paper: DocumentPaperColors?, target: DocumentReadingTarget?, onNavigationFinished: (DocumentReadingTarget) -> Unit,
    onLink: (String) -> Unit, viewportTop: Float, pageGeometry: DocumentReadingPageGeometry, scroll: LazyListState,
    onVisibleCharacter: (Int) -> Unit) {
    if (section?.image != null) {
        DisposableEffect(pageGeometry, sectionIndex) { onDispose { pageGeometry.forget(sectionIndex) } }
        DocumentNovelImageCanvas(section.image, workspace, zoomEnabled = workspace.editorPreferences.novel.imageZoom,
            onReady = { pageGeometry.image(sectionIndex, it) })
        LaunchedEffect(target) { if (target?.section == sectionIndex) onNavigationFinished(target) }
        return
    }
    var loadError by remember(section) { mutableStateOf<String?>(null) }
    val loaded by key(section) { produceState<String?>(textCache.peek(sectionIndex)
        ?: section?.text?.takeIf { section.stored == null || it.isNotEmpty() }) {
        try { value = section?.let { textCache.read(sectionIndex, it) }.orEmpty() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { workspace.reportReadingError(document.id, failure); loadError = "读取失败，请重新打开文档"; value = null }
    } }
    if (loaded == null) {
        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            if (loadError == null) CircularProgressIndicator() else Text(loadError.orEmpty(), color = MaterialTheme.colorScheme.error)
        }
        return
    }
    val text = loaded.orEmpty()
    val projection = remember(section, document.kind) {
        if (document.kind == DocumentKind.MARKDOWN && section != null) projectDocumentMarkdown(section) else null
    }
    val displayText = projection?.text ?: text
    val novel = paper != null && document.kind in setOf(DocumentKind.TEXT, DocumentKind.EPUB)
    if (novel) {
        DocumentNovelReadingBody(workspace, text, section, sectionIndex, search.takeIf { highlight }, narrationRange,
            paper, target, onNavigationFinished, viewportTop, onVisibleCharacter, pageGeometry, scroll)
        return
    }
    val ranges = remember(displayText) { documentReadingTextRanges(displayText) }
    val preferences = workspace.editorPreferences
    val matches = remember(text, search, highlight) {
        if (highlight) findDocumentMatches(text, search).matches else emptyList()
    }
    val narrationTint = paper?.let { Color(it.text).copy(alpha = .18f) } ?: MaterialTheme.colorScheme.secondaryContainer
    val background = MaterialTheme.colorScheme.tertiaryContainer
    // 一个 Lazy 项仍对应原章节，书签/目录索引不变；每个 Text 的排版量独立有界。
    Column {
        ranges.forEach { range -> key(range.start) {
            val chunk = remember(displayText, range) { displayText.substring(range.start, range.displayEnd) }
            val requester = remember { BringIntoViewRequester() }
            var layout by remember(chunk) { mutableStateOf<TextLayoutResult?>(null) }
            fun displayOffset(offset: Int) = projection?.displayOffset(offset) ?: offset.coerceIn(0, text.length)
            LaunchedEffect(target, projection, chunk) {
                if (target?.coordinate == DocumentReadingCoordinate.CHARACTER && target.section == sectionIndex &&
                    range.contains(displayOffset(target.offset), displayText.length)) {
                    try {
                        val measured = snapshotFlow { layout }.first { it?.layoutInput?.text?.text == chunk } ?: return@LaunchedEffect
                        requester.bringIntoView(measured.getCursorRect((displayOffset(target.offset) - range.start).coerceIn(0, chunk.length)))
                    } finally { onNavigationFinished(target) }
                }
            }
            LaunchedEffect(narrationRange, projection, chunk) {
                val speaking = narrationRange?.takeIf { !it.isEmpty() } ?: return@LaunchedEffect
                val offset = displayOffset(speaking.first)
                if (!range.contains(offset, displayText.length)) return@LaunchedEffect
                val measured = snapshotFlow { layout }.first { it?.layoutInput?.text?.text == chunk } ?: return@LaunchedEffect
                requester.bringIntoView(measured.getCursorRect((offset - range.start).coerceIn(0, chunk.length)))
            }
            if (projection != null) DocumentMarkdownText(projection, workspace.fontSize,
                workspace.editorPreferences.lineSpacing, text, search.takeIf { highlight }, narrationRange, narrationTint,
                Modifier.bringIntoViewRequester(requester), onTextLayout = { layout = it }, onLink = onLink,
                displayStart = range.start, displayEnd = range.displayEnd)
            else {
                val styled = remember(chunk, range, matches, background, narrationRange, narrationTint) { buildAnnotatedString {
                    append(chunk)
                    fun mark(start: Int, end: Int, tint: Color) {
                        val a = start.coerceIn(range.start, range.displayEnd) - range.start
                        val b = end.coerceIn(range.start, range.displayEnd) - range.start
                        if (a < b) addStyle(SpanStyle(background = tint), a, b)
                    }
                    matches.forEach { mark(it.start, it.end, background) }
                    narrationRange?.takeIf { !it.isEmpty() }?.let { mark(it.first, it.last + 1, narrationTint) }
                } }
                Text(styled, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                    .onGloballyPositioned { coordinates ->
                        val top = coordinates.positionInWindow().y
                        val measured = layout
                        if (measured != null && top <= viewportTop && top + coordinates.size.height > viewportTop) {
                            val line = measured.getLineForVerticalPosition((viewportTop - top).coerceAtLeast(0f))
                            onVisibleCharacter(range.start + measured.getLineStart(line))
                        }
                    },
                    onTextLayout = { layout = it },
                    style = TextStyle(textAlign = TextAlign.Start, letterSpacing = 0.sp),
                    fontSize = workspace.fontSize.sp,
                    lineHeight = (workspace.fontSize * preferences.lineSpacing).sp)
            }
        } }
    }
}

/** Legado 使用 descent - ascent + leading，不能用字号直接替代字体实际高度。 */
@Composable
private fun documentNovelFontHeight(style: DocumentNovelStyle, title: Boolean): Float {
    val density = LocalDensity.current
    return remember(style.textSize, style.titleSize, style.font, style.fontPath, style.weight, title, density) {
        val typeface = if (style.fontPath.isNotBlank()) android.graphics.Typeface.Builder(java.io.File(style.fontPath)).build()
            else when (style.font) { 1 -> android.graphics.Typeface.SERIF; 2 -> android.graphics.Typeface.MONOSPACE; else -> android.graphics.Typeface.SANS_SERIF }
        android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { (style.textSize + if (title) style.titleSize else 0).coerceAtLeast(1).sp.toPx() }
            this.typeface = android.graphics.Typeface.create(typeface,
                if (style.weight == 1 || title && style.weight == 0) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }.fontMetrics.let { it.descent - it.ascent + it.leading }
    }
}

@Composable
internal fun documentNovelTextStyle(style: DocumentNovelStyle, title: Boolean = false): TextStyle {
    val height = documentNovelFontHeight(style, title)
    val fontFamily = remember(style.fontPath, style.font) {
        if (style.fontPath.isNotBlank()) FontFamily(androidx.compose.ui.text.font.Font(java.io.File(style.fontPath)))
        else when (style.font) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace; else -> FontFamily.SansSerif }
    }
    return TextStyle(fontFamily = fontFamily,
        fontSize = (style.textSize + if (title) style.titleSize else 0).coerceAtLeast(1).sp,
        fontWeight = when { style.weight == 1 -> if (title) FontWeight.Black else FontWeight.Bold
            style.weight == 2 -> if (title) FontWeight.Normal else FontWeight.Light
            title -> FontWeight.Bold; else -> FontWeight.Normal },
        lineHeight = with(LocalDensity.current) { (height * style.lineSpacing / 10f).toSp() },
        textAlign = if (title && style.titleMode == 1) TextAlign.Center else TextAlign.Start,
        letterSpacing = (style.letterSpacing / 100f).em,
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None),
        // 翻页安全区由视口负责。给每个排版块加字体 padding 会让段距随翻页方式改变。
        platformStyle = PlatformTextStyle(includeFontPadding = false))
}

@Composable
internal fun documentNovelParagraphGap(style: DocumentNovelStyle, title: Boolean = false): Dp =
    with(LocalDensity.current) { (documentNovelFontHeight(style, title) * style.paragraphSpacing / 10f).toDp() }

@Composable
private fun DocumentReadingSelection(enabled: Boolean, content: @Composable () -> Unit) {
    if (enabled) SelectionContainer(content = content) else DisableSelection(content = content)
}

/** 目录与书签面板。PDF 提取的文字只供 AI 使用，不是目录，也不能把分段索引当成页码。 */
@Composable
internal fun DocumentOutlinePanel(workspace: DocumentWorkspace, sections: List<DocumentSection>, selected: Int,
    onSelect: (Int, Int) -> Unit, onBookmark: (DocumentBookmark) -> Unit, onDismiss: () -> Unit) {
    val current = workspace.document ?: return
    val outlineSections = if (current.kind == DocumentKind.PDF) emptyList() else sections
    val outline = remember(current.kind, current.content.outline, sections) {
        if (current.kind == DocumentKind.MARKDOWN) documentMarkdownOutline(sections) else current.content.outline
    }
    val headingsPerSection = remember(outline) { outline.groupingBy { it.section }.eachCount() }
    val bookmarks = workspace.bookmarks.filter { it.source == current.source && it.environment == current.environment }
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("目录与书签", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            DocumentIconButton("添加阅读书签", Icons.Outlined.BookmarkAdd, onClick = workspace::addBookmark)
            DocumentIconButton("关闭目录", Icons.Outlined.Close, onClick = onDismiss)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
            itemsIndexed(bookmarks) { _, bookmark -> Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onBookmark(bookmark); onDismiss() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(18.dp))
                    Text(bookmark.title, Modifier.padding(start = 8.dp), maxLines = 2)
                }
                DocumentIconButton("移除书签", Icons.Outlined.Close) { workspace.removeBookmark(bookmark) }
            } }
            if (bookmarks.isNotEmpty()) item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            if (current.kind == DocumentKind.PDF) item { Text("此文档使用页面导航，可添加书签快速返回。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
            if (current.kind == DocumentKind.MARKDOWN && outline.isEmpty()) item {
                Text("没有可导航的标题，可添加书签快速返回。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (outline.isNotEmpty()) {
                itemsIndexed(outline) { _, entry ->
                    val indent = (entry.depth.coerceAtMost(5) * 12).dp
                    if (entry.section == null) Text(entry.title, Modifier.padding(start = 16.dp + indent, top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge)
                    else NavigationDrawerItem(label = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.padding(start = indent), selected = selected == entry.section && headingsPerSection[selected] == 1,
                        onClick = { onSelect(entry.section, entry.offset) })
                }
            } else if (current.kind != DocumentKind.MARKDOWN) itemsIndexed(outlineSections) { index, section ->
                NavigationDrawerItem(label = { Text(section.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    selected = selected == index, onClick = { onSelect(index, 0) }, badge = { Text("${index + 1}") })
            }
        }
    }
}
