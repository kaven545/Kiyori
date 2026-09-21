package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.CodeEditor
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.EditorInteractionState
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.LanguageDetector
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.NativeCodeEditor
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * 文本族的三张画布。这里只画正文：顶栏、底栏、抽屉与模式状态都归 [DocumentViewerScreen]。
 * 画布不自己决定是否可编辑，由调用方按 [DocumentViewerMode] 选择，避免两处判断不一致。
 */
@Composable
internal fun DocumentTextCodeCanvas(workspace: DocumentWorkspace, document: WorkspaceDocument, readOnly: Boolean,
    onEditor: (NativeCodeEditor?) -> Unit, onInteraction: (EditorInteractionState) -> Unit, modifier: Modifier = Modifier) {
    // 编辑/预览仅改变只读能力，复用同一个 SurfaceView，避免重建透明区域和丢失光标。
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
 * 阅读画布。滚动位置、书签跳转与阅读进度仍由 Workspace 持有，本画布只负责驱动与回报。
 * 新章节要先等测量得到真实滚动范围再恢复书签，同章节也必须显式驱动现有 ScrollState。
 *
 * [scroll] 由 [DocumentViewerScreen] 按同样的 `key(document.id, sectionIndex)` 与
 * `document.readingOffset` 初值持有：底部进度条要在**章内**定位，必须和正文共用同一个
 * ScrollState；提升的只是持有位置，阅读位置的所有权仍在 Workspace，本画布不新增第二份事实。
 *
 * @param paper 纸色；只在阅读态传入，预览态沿用宿主主题。纸色不进入全局 ColorScheme。
 * @param narrationRange 当前朗读句在**章节原文**中的区间，用于高亮与滚动跟随。
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun DocumentReadingCanvas(workspace: DocumentWorkspace, document: WorkspaceDocument,
    sections: List<DocumentSection>, sectionIndex: Int, scroll: ScrollState, search: DocumentSearch, highlight: Boolean,
    narrationRange: IntRange?, paper: DocumentPaperColors?, onLink: (String) -> Unit,
    onScroll: (Float, Boolean) -> Unit, onTap: () -> Unit,
    readingWidth: Int?, readingMargin: Int, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val section = sections.getOrNull(sectionIndex)
    // 手势与长驻协程不能捕获旧模式的 chrome 状态，否则返回后仍向已离场状态回报。
    val latestScroll by rememberUpdatedState(onScroll)
    val latestTap by rememberUpdatedState(onTap)
    // 文本族、Markdown 与 EPUB 共享一个纵向正文流；章节按钮/目录只是定位投影。
    val continuousDocument = document.kind.editable || document.kind == DocumentKind.EPUB
    key(document.id, if (continuousDocument) -1 else sectionIndex) {
        val scrollTarget = document.readingTarget
        LaunchedEffect(scrollTarget, scroll) {
            if (scrollTarget?.coordinate == DocumentReadingCoordinate.PIXEL && scrollTarget.section == sectionIndex) {
                try {
                    snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
                    scroll.scrollTo(scrollTarget.offset)
                } finally {
                    workspace.finishReadingNavigation(document.id, scrollTarget, scroll.value.takeIf { scroll.maxValue != Int.MAX_VALUE })
                }
            }
        }
        LaunchedEffect(scroll) { snapshotFlow { scroll.value }.distinctUntilChanged().debounce(500).collect { workspace.saveReadingOffset(document.id, sectionIndex, it) } }
        // 只把正文手势送入显隐状态机。章内滑块、书签恢复、朗读跟随和布局 clamp
        // 都会修改 ScrollState，监听其数值会把这些操作误判为手势并收走正在使用的底栏。
        val chromeScroll = remember(scroll) {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput) latestScroll(consumed.y + available.y, scroll.value == 0)
                    return Offset.Zero
                }
            }
        }
        DisposableEffect(scroll) { onDispose { workspace.saveReadingOffset(document.id, sectionIndex, scroll.value) } }
        val content = paper?.let { Color(it.text) } ?: MaterialTheme.colorScheme.onSurface
        SelectionContainer(modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().background(paper?.let { Color(it.background) } ?: Color.Unspecified)
                .nestedScroll(chromeScroll).verticalScroll(scroll).pointerInput(Unit) { detectTapGestures { latestTap() } },
                horizontalAlignment = Alignment.CenterHorizontally) {
                // 顶底栏是覆盖在正文之上的：留白必须加在**可滚动内容的两端**，而不是缩小视口。
                // 缩小视口会让每次显隐都重新测量全文，同时收起后也不会多出任何阅读空间。
                Column(Modifier.let { if (readingWidth != null) it.widthIn(max = readingWidth.dp) else it }
                    .fillMaxWidth().padding(horizontal = if (readingWidth != null) readingMargin.dp else 16.dp)) {
                    Spacer(Modifier.height(contentPadding.calculateTopPadding() + 24.dp))
                    CompositionLocalProvider(LocalContentColor provides content) {
                        if (continuousDocument) {
                            // Markdown 与 EPUB 都是一篇连续文档。标题/章节仍由 outline 提供定位入口，
                            // 正文按原物理分段顺序放入同一个 ScrollState，避免阅读模式只能靠换章。
                            sections.forEachIndexed { index, item ->
                                if (document.kind != DocumentKind.MARKDOWN) {
                                    Text(item.title, style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.padding(top = if (index == 0) 0.dp else 24.dp))
                                    Spacer(Modifier.height(16.dp))
                                }
                                DocumentReadingBody(workspace, document, item, index, search, highlight,
                                    narrationRange.takeIf { index == sectionIndex }, paper, scroll.value,
                                    scrollReady = { scroll.maxValue != Int.MAX_VALUE }, onLink = onLink)
                            }
                        } else {
                            if (document.kind != DocumentKind.MARKDOWN) Text(section?.title.orEmpty(), style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(16.dp))
                            DocumentReadingBody(workspace, document, section, sectionIndex, search, highlight, narrationRange,
                                paper, scroll.value, scrollReady = { scroll.maxValue != Int.MAX_VALUE }, onLink = onLink)
                        }
                    }
                    Spacer(Modifier.height(contentPadding.calculateBottomPadding() + 24.dp))
                }
            }
        }
    }
}

@Composable
private fun DocumentReadingBody(workspace: DocumentWorkspace, document: WorkspaceDocument, section: DocumentSection?,
    sectionIndex: Int, search: DocumentSearch, highlight: Boolean, narrationRange: IntRange?,
    paper: DocumentPaperColors?, scrollValue: Int, scrollReady: () -> Boolean,
    onLink: (String) -> Unit) {
    val text = section?.text.orEmpty()
    val projection = remember(section, document.kind) {
        if (document.kind == DocumentKind.MARKDOWN && section != null) projectDocumentMarkdown(section) else null
    }
    val displayText = projection?.text ?: text
    val requester = remember { BringIntoViewRequester() }
    var layout by remember(displayText) { mutableStateOf<TextLayoutResult?>(null) }
    val target = document.readingTarget
    LaunchedEffect(target, projection, displayText) {
        if (target?.coordinate == DocumentReadingCoordinate.CHARACTER && target.section == sectionIndex) {
            try {
                val measured = snapshotFlow { layout }.first { it?.layoutInput?.text?.text == displayText } ?: return@LaunchedEffect
                val offset = projection?.displayOffset(target.offset) ?: target.offset.coerceIn(0, text.length)
                requester.bringIntoView(measured.getCursorRect(offset))
            } finally {
                // 手动拖动也会取消自动滚动；必须结束旧意图，恢复正常进度记录。
                workspace.finishReadingNavigation(document.id, target, scrollValue.takeIf { scrollReady() })
            }
        }
    }
    // 朗读跟随：当前句变化就把它带进可见区域。与书签定位共用同一个 requester，
    // 两者不会同时存在——跨章续读时先由 PIXEL 目标回到章首，再由本效果对准第一句。
    val narrationTint = paper?.let { Color(it.text).copy(alpha = .18f) } ?: MaterialTheme.colorScheme.secondaryContainer
    LaunchedEffect(narrationRange, projection, displayText) {
        val range = narrationRange?.takeIf { !it.isEmpty() } ?: return@LaunchedEffect
        val measured = snapshotFlow { layout }.first { it?.layoutInput?.text?.text == displayText } ?: return@LaunchedEffect
        val offset = projection?.displayOffset(range.first) ?: range.first.coerceIn(0, text.length)
        requester.bringIntoView(measured.getCursorRect(offset.coerceIn(0, displayText.length)))
    }
    if (projection != null) DocumentMarkdownText(projection, workspace.fontSize,
        workspace.editorPreferences.lineSpacing, text, search.takeIf { highlight }, narrationRange, narrationTint,
        Modifier.bringIntoViewRequester(requester), onTextLayout = { layout = it }, onLink = onLink)
    else {
        val background = MaterialTheme.colorScheme.tertiaryContainer
        val styled = remember(text, search, highlight, background, narrationRange, narrationTint) { buildAnnotatedString {
            append(text)
            if (highlight) findDocumentMatches(text, search).matches.forEach { addStyle(SpanStyle(background = background), it.start, it.end) }
            narrationRange?.takeIf { !it.isEmpty() && it.first >= 0 && it.last < text.length }
                ?.let { addStyle(SpanStyle(background = narrationTint), it.first, it.last + 1) }
        } }
        Text(styled, modifier = Modifier.bringIntoViewRequester(requester), onTextLayout = { layout = it },
            fontSize = workspace.fontSize.sp, lineHeight = (workspace.fontSize * workspace.editorPreferences.lineSpacing).sp)
    }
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
