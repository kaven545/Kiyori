package com.ai.assistance.operit.ui.features.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Segment
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import android.content.ClipData
import androidx.compose.ui.text.AnnotatedString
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun DocumentEditorScreen(workspace: DocumentWorkspace, onHome: () -> Unit, onSave: () -> Unit,
    onSettings: () -> Unit, onClose: () -> Unit, onOpenOffice: (() -> Unit)?, onOpenWebLink: (String) -> Unit,
    modifier: Modifier = Modifier) {
    val document = workspace.document ?: return
    if (document.kind.office) {
        DocumentOfficeReader(workspace, onHome, onSave, onSettings, onClose, onOpenOffice, modifier)
        return
    }
    var edit by rememberSaveable(document.id) { mutableStateOf(document.editable && (document.kind == DocumentKind.CODE || document.source.startsWith("draft:"))) }
    var panel by rememberSaveable(document.id) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var pendingLink by remember(document.id, document.revision) { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboard.current
    val linkScope = rememberCoroutineScope()
    var find by rememberSaveable(document.id) { mutableStateOf(false) }
    var goToLine by remember { mutableStateOf(false) }
    var interaction by remember(document.id) { mutableStateOf(EditorInteractionState()) }
    var editor by remember { mutableStateOf<NativeCodeEditor?>(null) }
    var search by remember { mutableStateOf(DocumentSearch()) }
    var replacement by rememberSaveable(document.id) { mutableStateOf("") }
    var showReplace by rememberSaveable { mutableStateOf(false) }
    var matchIndex by remember(document.id, search) { mutableIntStateOf(0) }
    var readingError by remember(document.id, document.revision) { mutableStateOf<String?>(null) }
    var preparingReading by remember(document.id, document.revision) { mutableStateOf(document.kind.editable) }
    val parsedSections by produceState(document.content.sections, document.id, document.revision, document.text) {
        if (document.kind.editable) {
            try {
                val parsed = withContext(Dispatchers.Default) { documentTextSections(document.text, document.kind == DocumentKind.MARKDOWN) }
                value = parsed; workspace.updateReadingSections(document.id, document.revision, parsed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalArgumentException) {
                value = emptyList()
                readingError = failure.message ?: "无法生成阅读视图，请检查文档内容"
            } finally {
                preparingReading = false
            }
        }
    }
    // 新修订的布局尚未就绪时，不让目录、查找和 AI 当前段继续消费旧正文投影。
    val sections = when {
        !document.kind.editable -> document.content.sections
        preparingReading || readingError != null -> emptyList()
        else -> parsedSections
    }
    val sectionIndex = document.section.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
    val section = sections.getOrNull(sectionIndex)
    val searchable = if (document.kind.editable) document.text else section?.text.orEmpty()
    val results by produceState(DocumentSearchResult(emptyList()), searchable, search) {
        value = withContext(Dispatchers.Default) { findDocumentMatches(searchable, search) }
    }
    fun selectMatch(index: Int) {
        if (results.matches.isEmpty()) return
        matchIndex = (index + results.matches.size) % results.matches.size
        val match = results.matches[matchIndex]
        if (edit) editor?.selectRange(match.start, match.end)
        else if (document.kind.editable) {
            var offset = 0
            val target = sections.indexOfFirst { item -> val contains = match.start < offset + item.text.length; offset += item.text.length; contains }
            if (target >= 0) {
                workspace.navigateToText(target, match.start - sections.take(target).sumOf { it.text.length })
            }
        } else workspace.navigateToText(sectionIndex, match.start)
    }
    BackHandler(enabled = panel.isNotEmpty() || find) { if (panel.isNotEmpty()) panel = "" else find = false }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= 900.dp
        val onDrawerClosed by rememberUpdatedState {
            if (!wide && panel == "outline") panel = ""
        }
        val drawer = rememberDrawerState(DrawerValue.Closed, confirmStateChange = {
            // Scrim 和手势关闭也要收回呈现意图；宽屏布局切换关闭抽屉时保留侧栏。
            if (it == DrawerValue.Closed) onDrawerClosed()
            true
        })
        val scope = rememberCoroutineScope()
        LaunchedEffect(panel, wide) { if (panel == "outline" && !wide) drawer.open() else drawer.close() }
        ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen, drawerContent = {
            ModalDrawerSheet(Modifier.widthIn(max = 340.dp)) {
                DocumentOutline(workspace, sections, sectionIndex, onSelect = { index, offset ->
                    workspace.navigateToText(index, offset)
                    edit = false; panel = "" },
                    onBookmark = { workspace.jumpToBookmark(it); edit = false },
                    onDismiss = { panel = ""; scope.launch { drawer.close() } })
            }
        }) {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(title = { Column {
                    Text(document.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(if (document.saveUnknown) "保存结果待确认" else if (document.dirty) "未保存修改" else document.kind.label,
                        style = MaterialTheme.typography.labelSmall, color = if (document.saveUnknown) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                } }, navigationIcon = { DocumentIconButton("返回工作台", Icons.AutoMirrored.Outlined.ArrowBack, !workspace.busy, onHome) }, actions = {
                    if (document.editable) DocumentIconButton("保存副本", Icons.Outlined.Save, !workspace.busy && !document.saveUnknown, onSave)
                    Box {
                        DocumentIconButton("更多文档操作", Icons.Outlined.MoreVert) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("添加阅读书签") }, leadingIcon = { Icon(Icons.Outlined.BookmarkAdd, null) }, onClick = { workspace.addBookmark(); menu = false })
                            if (document.editable) DropdownMenuItem(text = { Text("跳转到行") }, onClick = { goToLine = true; edit = true; menu = false })
                            DropdownMenuItem(text = { Text("文件信息") }, onClick = { info = true; menu = false })
                            DropdownMenuItem(text = { Text("工作台设置") }, onClick = { onSettings(); menu = false })
                            if (onOpenOffice != null && !document.editable) DropdownMenuItem(text = { Text("办公处理与转换") }, onClick = { onOpenOffice(); menu = false }, enabled = !workspace.busy)
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("关闭当前文档") }, onClick = { menu = false; onClose() }, enabled = !workspace.busy)
                        }
                    }
                })
                if (document.editable) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(!edit, { edit = false }, label = { Text("阅读") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(18.dp)) })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(edit, { edit = true }, label = { Text("编辑") }, leadingIcon = { Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)) })
                    Spacer(Modifier.weight(1f))
                    if (edit) {
                        DocumentIconButton("撤销", Icons.AutoMirrored.Outlined.Undo, workspace.canUndo, workspace::undoEdit)
                        DocumentIconButton("重做", Icons.AutoMirrored.Outlined.Redo, workspace.canRedo, workspace::redoEdit)
                    }
                }
                if (find) Column(Modifier.padding(horizontal = 12.dp)) {
                    OutlinedTextField(search.query, { search = search.copy(query = it) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("查找文字") }, trailingIcon = { DocumentIconButton("关闭查找", Icons.Outlined.Close) { find = false } })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(search.matchCase, { search = search.copy(matchCase = !search.matchCase) }, label = { Text("Aa") })
                        Spacer(Modifier.width(6.dp))
                        FilterChip(search.wholeWord, { search = search.copy(wholeWord = !search.wholeWord) }, label = { Text("整词") })
                        Spacer(Modifier.weight(1f))
                        Text(if (results.matches.isEmpty()) "0" else "${matchIndex.coerceAtMost(results.matches.lastIndex) + 1}/${results.matches.size}${if (results.truncated) "+" else ""}", style = MaterialTheme.typography.labelMedium)
                        DocumentIconButton("上一个匹配", Icons.Outlined.KeyboardArrowUp, results.matches.isNotEmpty() && (edit || (!preparingReading && readingError == null))) { selectMatch(matchIndex - 1) }
                        DocumentIconButton("下一个匹配", Icons.Outlined.KeyboardArrowDown, results.matches.isNotEmpty() && (edit || (!preparingReading && readingError == null))) { selectMatch(matchIndex + 1) }
                    }
                    if (edit) {
                        TextButton(onClick = { showReplace = !showReplace }) { Text(if (showReplace) "收起替换" else "替换文字") }
                        if (showReplace) {
                            OutlinedTextField(replacement, { replacement = it }, Modifier.fillMaxWidth(), label = { Text("替换为") }, singleLine = true)
                            Row {
                                TextButton(onClick = { results.matches.getOrNull(matchIndex)?.let { workspace.replaceMatches(document.revision, search, replacement, it) } }, enabled = !workspace.busy && results.matches.isNotEmpty()) { Text("替换当前") }
                                TextButton(onClick = { workspace.replaceMatches(document.revision, search, replacement) }, enabled = !workspace.busy && results.matches.isNotEmpty() && !results.truncated) { Text("全部替换") }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.weight(1f)) {
                    if (wide && panel == "outline") Surface(Modifier.width(280.dp).fillMaxHeight(), tonalElevation = 1.dp) {
                        DocumentOutline(workspace, sections, sectionIndex, onSelect = { index, offset ->
                            workspace.navigateToText(index, offset)
                            edit = false }, onBookmark = { workspace.jumpToBookmark(it); edit = false }, onDismiss = { panel = "" })
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        when {
                            document.kind == DocumentKind.PDF -> DocumentPdfReader(document.snapshot, document.section, workspace::selectPdfPage, Modifier.fillMaxSize())
                            edit && document.editable -> key(document.id) {
                                CodeEditor(document.text, LanguageDetector.detectLanguage(document.name), workspace::update,
                                    modifier = Modifier.fillMaxSize(), readOnly = workspace.busy, softWrap = workspace.softWrap,
                                    showLineNumbers = workspace.editorPreferences.lineNumbers, showSymbolBar = workspace.editorPreferences.symbolBar,
                                    fontSizeSp = workspace.editorPreferences.fontSize, enableCompletion = false,
                                    editorRef = { editor = it }, onInteractionStateChanged = { interaction = it },
                                    onUndo = workspace::undoEdit, onRedo = workspace::redoEdit)
                            }
                            preparingReading -> CircularProgressIndicator(Modifier.padding(24.dp))
                            readingError != null -> Text(readingError.orEmpty(), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
                            else -> key(document.id, sectionIndex) {
                                val scroll = rememberScrollState(document.readingOffset)
                                val scrollTarget = document.readingTarget
                                LaunchedEffect(scrollTarget, scroll) {
                                    if (scrollTarget?.coordinate == DocumentReadingCoordinate.PIXEL && scrollTarget.section == sectionIndex) {
                                        // 新章节先等测量得到真实滚动范围，再恢复书签；同章节也显式驱动现有 ScrollState。
                                        try {
                                            snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
                                            scroll.scrollTo(scrollTarget.offset)
                                        } finally {
                                            workspace.finishReadingNavigation(document.id, scrollTarget, scroll.value.takeIf { scroll.maxValue != Int.MAX_VALUE })
                                        }
                                    }
                                }
                                LaunchedEffect(scroll) { snapshotFlow { scroll.value }.distinctUntilChanged().debounce(500).collect { workspace.saveReadingOffset(document.id, sectionIndex, it) } }
                                DisposableEffect(scroll) { onDispose { workspace.saveReadingOffset(document.id, sectionIndex, scroll.value) } }
                                SelectionContainer(Modifier.fillMaxSize()) {
                                    Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Column(Modifier.widthIn(max = workspace.editorPreferences.readingWidth.dp).fillMaxWidth().padding(24.dp)) {
                                            if (document.kind != DocumentKind.MARKDOWN) Text(section?.title.orEmpty(), style = MaterialTheme.typography.titleLarge)
                                            Spacer(Modifier.height(16.dp))
                                            run {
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
                                                            workspace.finishReadingNavigation(document.id, target, scroll.value.takeIf { scroll.maxValue != Int.MAX_VALUE })
                                                        }
                                                    }
                                                }
                                                if (projection != null) DocumentMarkdownText(projection, workspace.fontSize,
                                                    workspace.editorPreferences.lineSpacing, text, search.takeIf { find },
                                                    Modifier.bringIntoViewRequester(requester), onTextLayout = { layout = it }, onLink = { pendingLink = it })
                                                else {
                                                    val highlight = MaterialTheme.colorScheme.tertiaryContainer
                                                    val styled = remember(text, search, find, highlight) { buildAnnotatedString {
                                                        append(text)
                                                        if (find) findDocumentMatches(text, search).matches.forEach { addStyle(SpanStyle(background = highlight), it.start, it.end) }
                                                    } }
                                                    Text(styled, modifier = Modifier.bringIntoViewRequester(requester), onTextLayout = { layout = it },
                                                        fontSize = workspace.fontSize.sp, lineHeight = (workspace.fontSize * workspace.editorPreferences.lineSpacing).sp)
                                                }
                                            }
                                            Spacer(Modifier.height(24.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (wide && panel == "ai") Surface(Modifier.width(360.dp).fillMaxHeight(), tonalElevation = 1.dp) {
                        DocumentAiPanel(workspace, section?.text.orEmpty(), interaction, onClose = { workspace.cancelAi(); panel = "" })
                    }
                }
                if (edit) Text("行 ${interaction.cursorLine} · 列 ${interaction.cursorColumn}${if (interaction.selectionCharacters > 0) " · 已选 ${interaction.selectionCharacters} 字符" else ""} · UTF-8",
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (document.kind != DocumentKind.PDF) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    DocumentIconButton("上一节", Icons.AutoMirrored.Outlined.NavigateBefore, sectionIndex > 0) { workspace.selectSection(sectionIndex - 1) }
                    Text(if (preparingReading) "正在排版" else if (readingError != null) "阅读视图不可用" else "${sectionIndex + 1} / ${sections.size.coerceAtLeast(1)}", style = MaterialTheme.typography.labelMedium)
                    DocumentIconButton("下一节", Icons.AutoMirrored.Outlined.NavigateNext, sectionIndex < sections.lastIndex) { workspace.selectSection(sectionIndex + 1) }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { panel = if (panel == "outline") "" else "outline" }) { Icon(Icons.AutoMirrored.Outlined.Segment, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("目录") }
                    TextButton(onClick = { find = !find }, enabled = document.kind != DocumentKind.PDF) { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("查找") }
                    TextButton(onClick = { if (document.kind == DocumentKind.PDF) workspace.preparePdfText(); panel = "ai" }, enabled = !workspace.busy) { Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("AI") }
                }
            }
        }
        if (!wide && panel == "ai") ModalBottomSheet(onDismissRequest = { workspace.cancelAi(); panel = "" }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            DocumentAiPanel(workspace, section?.text.orEmpty(), interaction, onClose = { workspace.cancelAi(); panel = "" }, modifier = Modifier.fillMaxHeight(.88f))
        }
    }
    pendingLink?.let { target ->
        val problem = remember(target) { runCatching { documentWebLink(target) }.exceptionOrNull()?.message }
        AlertDialog(onDismissRequest = { pendingLink = null }, title = { Text("打开文档中的链接") }, text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                Text("请核对目标地址。打开后将在浏览器的新标签中查看，当前文档会保留。", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                SelectionContainer { Text(target.take(DOCUMENT_LINK_LIMIT), style = MaterialTheme.typography.bodySmall) }
                problem?.let { Text(it, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = { TextButton(enabled = problem == null && !workspace.busy, onClick = {
            workspace.openWebLink(target, onOpenWebLink); pendingLink = null
        }) { Text("打开链接") } }, dismissButton = {
            Row {
                TextButton(enabled = target.length <= DOCUMENT_LINK_LIMIT, onClick = {
                    linkScope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("链接", target))) }
                    pendingLink = null
                }) { Text("复制地址") }
                TextButton(onClick = { pendingLink = null }) { Text("取消") }
            }
        })
    }
    if (info) AlertDialog(onDismissRequest = { info = false }, title = { Text("文件信息") }, text = { SelectionContainer { Text("${document.name}\n\n${document.kind.label}\n${document.snapshot.length()} 字节\n\n${document.source}\n\n${document.content.notice ?: "文本修改采用另存副本。"}", Modifier.verticalScroll(rememberScrollState())) } }, confirmButton = { TextButton(onClick = { info = false }) { Text("关闭") } })
    if (goToLine) {
        var value by remember { mutableStateOf(interaction.cursorLine.toString()) }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { goToLine = false }, title = { Text("跳转到行") }, text = {
            OutlinedTextField(value, { value = it; error = null }, label = { Text("行号") }, singleLine = true, isError = error != null, supportingText = { error?.let { Text(it) } })
        }, confirmButton = { TextButton(onClick = {
            try { val offset = documentLineOffset(document.text, value.toIntOrNull() ?: 0); editor?.selectRange(offset, offset); goToLine = false }
            catch (failure: IllegalArgumentException) { error = failure.message }
        }) { Text("跳转") } }, dismissButton = { TextButton(onClick = { goToLine = false }) { Text("取消") } })
    }
}

@Composable
private fun DocumentOutline(workspace: DocumentWorkspace, sections: List<DocumentSection>, selected: Int,
    onSelect: (Int, Int) -> Unit, onBookmark: (DocumentBookmark) -> Unit, onDismiss: () -> Unit) {
    val current = workspace.document ?: return
    // PDF 提取的文字只供 AI 使用，不是目录，也不能把文字分段索引当成页码。
    val outlineSections = if (current.kind == DocumentKind.PDF) emptyList() else sections
    val outline = remember(current.kind, current.content.outline, sections) {
        if (current.kind == DocumentKind.MARKDOWN) documentMarkdownOutline(sections) else current.content.outline
    }
    val headingsPerSection = remember(outline) { outline.groupingBy { it.section }.eachCount() }
    val bookmarks = workspace.bookmarks.filter { it.source == current.source && it.environment == current.environment }
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("目录与书签", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            DocumentIconButton("关闭目录", Icons.Outlined.Close, onClick = onDismiss)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
            itemsIndexed(bookmarks) { _, bookmark -> Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onBookmark(bookmark); onDismiss() }, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(18.dp)); Text(bookmark.title, Modifier.padding(start = 8.dp), maxLines = 2) }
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
            } else if (current.kind != DocumentKind.MARKDOWN) itemsIndexed(outlineSections) { index, section -> NavigationDrawerItem(label = { Text(section.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }, selected = selected == index, onClick = { onSelect(index, 0) }, badge = { Text("${index + 1}") }) }
        }
    }
}
