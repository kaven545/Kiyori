package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.CodeEditor
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.EditorInteractionState
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.LanguageDetector
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.NativeCodeEditor
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures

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
            showSymbolBar = false,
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
    readingWidth: Int?, readingMargin: Int, contentPadding: PaddingValues, viewportInset: Dp = 0.dp, modifier: Modifier = Modifier) {
    val latestScroll by rememberUpdatedState(onScroll)
    val latestTap by rememberUpdatedState(onTap)
    val latestVisibleCharacter by rememberUpdatedState(onVisibleCharacter)
    val tapToTurn by rememberUpdatedState(workspace.editorPreferences.tapToTurn && paper != null)
    val pageAnimation by rememberUpdatedState(workspace.editorPreferences.novel.pageAnimation)
    val scope = rememberCoroutineScope()
    val turnFraction = remember(scroll) { Animatable(0f) }
    val outgoingPage = rememberGraphicsLayer()
    var outgoingSnapshot by remember(scroll) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var turnDirection by remember(scroll) { mutableIntStateOf(1) }
    var turning by remember(scroll) { mutableStateOf(false) }
    var capturing by remember(scroll) { mutableStateOf(false) }
    val novel = paper != null && document.kind in setOf(DocumentKind.TEXT, DocumentKind.EPUB)
    val novelStyle = workspace.editorPreferences.novel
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
    val topInset = with(LocalDensity.current) { viewportInset.toPx() }
    val viewportTop = viewportOrigin + topInset
    var visibleCharacter by remember(document.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    val target = document.readingTarget
    var positionedTarget by remember(document.id) { mutableStateOf<DocumentReadingTarget?>(null) }
    LaunchedEffect(target, scroll, sections) {
        positionedTarget = null
        if (target == null || target.section !in sections.indices) return@LaunchedEffect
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
                workspace.saveReadingPosition(document.id, index, offset, anchor?.second?.takeIf { anchor.first == index })
            }
    }
    DisposableEffect(scroll) {
        onDispose { workspace.saveReadingPosition(document.id, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset,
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
    fun turnPage(direction: Int, height: Int) {
        if (turning || capturing || direction > 0 && !scroll.canScrollForward || direction < 0 && !scroll.canScrollBackward) return
        capturing = true
        scope.launch {
            try {
                if (pageAnimation < 3) outgoingSnapshot = outgoingPage.toImageBitmap()
                turning = true
                turnDirection = direction
                turnFraction.snapTo(0f)
                val distance = direction * height * .85f
                if (pageAnimation == 3) scroll.animateScrollBy(distance)
                else {
                    scroll.scrollBy(distance)
                    if (pageAnimation < 3) turnFraction.animateTo(1f, tween(280))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { workspace.reportReadingError(document.id, failure) }
            finally {
                turning = false
                turnFraction.snapTo(0f)
                outgoingSnapshot = null
                capturing = false
            }
        }
    }
    val latestTurn by rememberUpdatedState(::turnPage)
    val turnLayer = if (novel && novelStyle.pageAnimation < 3) Modifier.documentPageTurn(outgoingPage, outgoingSnapshot, turnFraction, turning,
        novelStyle.pageAnimation, turnDirection, Color(paper.background)) else Modifier
    LazyColumn(modifier.fillMaxSize()
        .onGloballyPositioned { viewportOrigin = it.boundsInWindow().top }
        .background(paper?.let { Color(it.background) } ?: MaterialTheme.colorScheme.surface)
        .then(turnLayer)
        .nestedScroll(chromeScroll).pointerInput(scroll) { detectTapGestures { point ->
            if (!turning && tapToTurn && (point.x < size.width * .28f || point.x > size.width * .72f)) {
                val direction = if (point.x < size.width * .28f) -1 else 1
                latestTurn(direction, size.height)
            } else if (!turning) latestTap()
        } }.then(if (novel && pageAnimation != 3) Modifier.pointerInput(scroll) {
            var distance = 0f
            detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragCancel = { distance = 0f },
                onDragEnd = { if (kotlin.math.abs(distance) > size.width * .12f) latestTurn(if (distance < 0) 1 else -1, size.height) }) {
                change, delta -> change.consume(); distance += delta
            }
        } else Modifier),
        state = scroll, horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + if (novel) novelStyle.top.dp else 24.dp,
            bottom = contentPadding.calculateBottomPadding() + if (novel) novelStyle.bottom.dp else 24.dp)) {
        itemsIndexed(sections, key = { index, _ -> index }, contentType = { _, _ -> document.kind }) { index, item ->
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 与 Legado 的 visibleWidth = viewWidth - paddingLeft - paddingRight 一致，明确给正文
            // 一个有界宽度。不能先按整屏测量文字再画内边距，否则右侧看似被裁掉。
            val horizontal = documentNovelHorizontalLayout(maxWidth.value.coerceAtLeast(1f), novelStyle.left, novelStyle.right)
            SelectionContainer {
                Column(if (novel) Modifier.fillMaxWidth().absolutePadding(left = horizontal.left.dp, right = horizontal.right.dp)
                    else Modifier.let { if (readingWidth != null) it.widthIn(max = readingWidth.dp) else it }
                        .fillMaxWidth().padding(start = if (readingWidth != null) readingMargin.dp else 16.dp,
                            end = if (readingWidth != null) readingMargin.dp else 16.dp)) {
                    CompositionLocalProvider(LocalContentColor provides content) {
                        if (document.kind != DocumentKind.MARKDOWN && item.chapterStart && (!novel || novelStyle.titleMode != 2)) {
                            Text(item.title, style = if (novel) documentNovelTextStyle(novelStyle, title = true) else MaterialTheme.typography.titleLarge,
                                fontSize = if (novel) (novelStyle.textSize + novelStyle.titleSize).coerceAtLeast(1).sp else (workspace.fontSize + 4f).sp,
                                modifier = Modifier.fillMaxWidth().padding(top = if (novel) novelStyle.titleTop.dp else if (index == 0) 0.dp else 24.dp,
                                    bottom = if (novel) novelStyle.titleBottom.dp else 0.dp))
                            Spacer(Modifier.height(if (novel) documentNovelParagraphGap(novelStyle, title = true) else 16.dp))
                        }
                        DocumentReadingBody(workspace, document, item, index, search, highlight, textCache,
                            narrationRange.takeIf { index == narrationSection }, paper,
                            target = positionedTarget, onNavigationFinished = { finished ->
                                workspace.finishReadingNavigation(document.id, finished)
                                workspace.saveReadingPosition(document.id, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
                            }, onLink = onLink, viewportTop = viewportTop,
                            onVisibleCharacter = { character ->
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
}

@Composable
private fun DocumentReadingBody(workspace: DocumentWorkspace, document: WorkspaceDocument, section: DocumentSection?,
    sectionIndex: Int, search: DocumentSearch, highlight: Boolean, textCache: DocumentReadingCache, narrationRange: IntRange?,
    paper: DocumentPaperColors?, target: DocumentReadingTarget?, onNavigationFinished: (DocumentReadingTarget) -> Unit,
    onLink: (String) -> Unit, viewportTop: Float, onVisibleCharacter: (Int) -> Unit) {
    if (section?.image != null) {
        DocumentNovelImageCanvas(section.image)
        LaunchedEffect(target) { if (target?.section == sectionIndex) onNavigationFinished(target) }
        return
    }
    var loadError by remember(section) { mutableStateOf<String?>(null) }
    val loaded by key(section) { produceState<String?>(section?.text?.takeIf { section.stored == null || it.isNotEmpty() }) {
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
    val paragraphs = remember(displayText, novel, section?.title, section?.chapterStart) {
        if (novel) documentNovelParagraphs(displayText, section?.title?.takeIf { section.chapterStart }) else emptyList()
    }
    val ranges = remember(displayText, paragraphs) {
        if (novel) paragraphs.map { DocumentReadingTextRange(it.start, it.end, it.end) } else documentReadingTextRanges(displayText)
    }
    val preferences = workspace.editorPreferences
    val novelStyle = preferences.novel
    val novelTextStyle = if (novel) documentNovelTextStyle(novelStyle) else null
    val paragraphGap = if (novel) documentNovelParagraphGap(novelStyle) else 0.dp
    val matches = remember(text, search, highlight) {
        if (highlight) findDocumentMatches(text, search).matches else emptyList()
    }
    val narrationTint = paper?.let { Color(it.text).copy(alpha = .18f) } ?: MaterialTheme.colorScheme.secondaryContainer
    val background = MaterialTheme.colorScheme.tertiaryContainer
    // 一个 Lazy 项仍对应原章节，书签/目录索引不变；每个 Text 的排版量独立有界。
    Column {
        ranges.forEachIndexed { rangeIndex, range -> key(range.start) {
            val chunk = remember(displayText, range) { displayText.substring(range.start, range.displayEnd) }
            val requester = remember { BringIntoViewRequester() }
            var layout by remember(chunk) { mutableStateOf<TextLayoutResult?>(null) }
            fun displayOffset(offset: Int) = projection?.displayOffset(offset) ?: if (novel)
                documentNovelDisplayOffset(paragraphs, offset) else offset.coerceIn(0, text.length)
            LaunchedEffect(target, projection, chunk) {
                if (target?.coordinate == DocumentReadingCoordinate.CHARACTER && target.section == sectionIndex &&
                    range.contains(displayOffset(target.offset), if (novel) ranges.last().end else displayText.length)) {
                    try {
                        val measured = snapshotFlow { layout }.first { it?.layoutInput?.text?.text == chunk } ?: return@LaunchedEffect
                        requester.bringIntoView(measured.getCursorRect((displayOffset(target.offset) - range.start).coerceIn(0, chunk.length)))
                    } finally { onNavigationFinished(target) }
                }
            }
            LaunchedEffect(narrationRange, projection, chunk) {
                val speaking = narrationRange?.takeIf { !it.isEmpty() } ?: return@LaunchedEffect
                val offset = displayOffset(speaking.first)
                if (!range.contains(offset, if (novel) ranges.last().end else displayText.length)) return@LaunchedEffect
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
                // 两个列表同序；逐段搜索会让短段落密集的书籍出现 O(n²) 组合成本。
                val paragraph = paragraphs.getOrNull(rangeIndex)
                val indentation = if (novel && paragraph?.first == true) novelStyle.indent else 0
                Text(styled, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                    .onGloballyPositioned { coordinates ->
                        val top = coordinates.positionInWindow().y
                        val measured = layout
                        if (measured != null && top <= viewportTop && top + coordinates.size.height > viewportTop) {
                            val line = measured.getLineForVerticalPosition((viewportTop - top).coerceAtLeast(0f))
                            onVisibleCharacter(range.start + measured.getLineStart(line))
                        }
                    }
                    .padding(bottom = if (novel && paragraph?.last == true) paragraphGap else 0.dp),
                    onTextLayout = { layout = it },
                    style = (novelTextStyle ?: TextStyle()).copy(textIndent = TextIndent(firstLine = indentation.em),
                        textAlign = if (novel && preferences.justify) TextAlign.Justify else TextAlign.Start,
                        letterSpacing = if (novel) (novelStyle.letterSpacing / 100f).em else 0.sp),
                    fontSize = if (novel) novelStyle.textSize.sp else workspace.fontSize.sp,
                    lineHeight = novelTextStyle?.lineHeight ?: (workspace.fontSize * preferences.lineSpacing).sp)
            }
        } }
    }
}

/** Legado 使用 descent - ascent + leading，不能用字号直接替代字体实际高度。 */
@Composable
private fun documentNovelFontHeight(style: DocumentNovelStyle, title: Boolean): Float {
    val density = LocalDensity.current
    return remember(style.textSize, style.titleSize, style.font, style.weight, title, density) {
        val typeface = when (style.font) { 1 -> android.graphics.Typeface.SERIF; 2 -> android.graphics.Typeface.MONOSPACE; else -> android.graphics.Typeface.SANS_SERIF }
        android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { (style.textSize + if (title) style.titleSize else 0).coerceAtLeast(1).sp.toPx() }
            this.typeface = android.graphics.Typeface.create(typeface,
                if (style.weight == 1 || title && style.weight == 0) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }.fontMetrics.let { it.descent - it.ascent + it.leading }
    }
}

@Composable
private fun documentNovelTextStyle(style: DocumentNovelStyle, title: Boolean = false): TextStyle {
    val height = documentNovelFontHeight(style, title)
    return TextStyle(fontFamily = when (style.font) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace; else -> FontFamily.SansSerif },
        fontWeight = when { style.weight == 1 -> if (title) FontWeight.Black else FontWeight.Bold
            style.weight == 2 -> if (title) FontWeight.Normal else FontWeight.Light
            title -> FontWeight.Bold; else -> FontWeight.Normal },
        lineHeight = with(LocalDensity.current) { (height * style.lineSpacing / 10f).toSp() },
        textAlign = if (title && style.titleMode == 1) TextAlign.Center else TextAlign.Start,
        letterSpacing = (style.letterSpacing / 100f).em,
        platformStyle = PlatformTextStyle(includeFontPadding = false))
}

@Composable
private fun documentNovelParagraphGap(style: DocumentNovelStyle, title: Boolean = false): Dp =
    with(LocalDensity.current) { (documentNovelFontHeight(style, title) * style.paragraphSpacing / 10f).toDp() }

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
