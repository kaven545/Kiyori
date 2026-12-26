package com.kiyori.feature.documents

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriScrollHandle
import com.kiyori.ui.components.KiyoriSearchField
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DocumentNovelProgressRow(workspace: DocumentWorkspace, sections: List<DocumentSection>, scroll: LazyListState,
    compact: Boolean = false, header: Boolean = false, liveCharacter: () -> DocumentReadingViewportCharacter? = { null }, onSeeking: (Boolean) -> Unit = {}) {
    val document = workspace.document ?: return
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val coordinates = remember(sections, chapters) { DocumentChapterProgress(sections, chapters) }
    val latestDocument by rememberUpdatedState(document)
    val latestCharacter by rememberUpdatedState(liveCharacter)
    // 只在阅读字符位置改变时刷新信息行；不让每个滚动像素重组整组控制按钮。
    val position by remember(scroll, sections) { derivedStateOf {
        val index = scroll.firstVisibleItemIndex.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
        val offset = scroll.firstVisibleItemScrollOffset
        val item = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        val fraction = if (item == null || item.size == 0) 0.0 else (offset.toDouble() / item.size).coerceIn(0.0, 1.0)
        val live = latestCharacter()
        val character = live?.character?.takeIf { live.section == index && live.pixelOffset == offset }
            ?: latestDocument.readingCharacter?.takeIf { latestDocument.section == index && latestDocument.readingOffset == offset }
            ?: ((sections.getOrNull(index)?.textLength ?: 0) * fraction).toInt()
        index to character
    } }
    val (index, character) = position
    val chapterIndex = documentChapterAt(chapters, index, character)
    val chapter = chapters.getOrNull(chapterIndex)
    val wholeBook = workspace.editorPreferences.novel.bookProgress
    val range = if (wholeBook) coordinates.bookRange else coordinates.chapterRange(chapterIndex)
    var seek by remember(document.id) { mutableStateOf<Float?>(null) }
    // 拖动期间冻结章节范围；滚动采样或朗读跨章不能悄悄改变松手后的目标章节。
    var seekRange by remember(document.id) { mutableStateOf<LongRange?>(null) }
    var pendingSeek by remember(document.id) { mutableStateOf<DocumentReadingTarget?>(null) }
    val latestSeeking by rememberUpdatedState(onSeeking)
    DisposableEffect(document.id) { onDispose { latestSeeking(false) } }
    LaunchedEffect(document.readingTarget, pendingSeek) {
        if (pendingSeek != null && document.readingTarget != pendingSeek) {
            // 正文确认字符定位后才交回实际进度，避免松手瞬间先跳回旧值再跳到新值。
            seek = null; seekRange = null; pendingSeek = null; latestSeeking(false)
        }
    }
    val progress = coordinates.fraction(range, index, character)
    if (compact) {
        DocumentNovelInfoRow(workspace.editorPreferences.novel, header, document.name, chapter?.title ?: "正文",
            documentReadingPercent(coordinates.fraction(coordinates.bookRange, index, character)), "${chapterIndex + 1}/${chapters.size.coerceAtLeast(1)}")
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = seek == null && chapterIndex > 0, onClick = {
                chapters.getOrNull(chapterIndex - 1)?.let { workspace.navigateToText(it.section!!, it.offset) }
            }) { Text("上一章") }
            DocumentReaderSlider(seek ?: progress, onStart = {
                seekRange = range; seek = progress; onSeeking(true)
            }, onPreview = { seek = it }, modifier = Modifier.weight(1f), enabled = !range.isEmpty() && pendingSeek == null,
                onCommit = {
                    seek?.let { value ->
                        coordinates.seek(seekRange ?: range, value)?.let { (section, offset) ->
                            workspace.navigateToText(section, offset)
                            pendingSeek = workspace.document?.readingTarget
                        }
                    }
                    if (pendingSeek == null) { seek = null; seekRange = null; onSeeking(false) }
                }, onCancel = { seek = null; seekRange = null; onSeeking(false) })
            TextButton(enabled = seek == null && chapterIndex < chapters.lastIndex, onClick = {
                chapters.getOrNull(chapterIndex + 1)?.let { workspace.navigateToText(it.section!!, it.offset) }
            }) { Text("下一章") }
        }
        Text("${if (wholeBook) "全书" else "本章"} ${documentReadingPercent(seek ?: progress)}%",
            Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.labelSmall)
    }
}

/** 顶底栏隐藏时的独立信息行；调用方为它预留底部空间，避免遮住最后一行。 */
@Composable
internal fun DocumentNovelProgressStrip(workspace: DocumentWorkspace, sections: List<DocumentSection>, scroll: LazyListState,
    header: Boolean = false,
    liveCharacter: () -> DocumentReadingViewportCharacter? = { null }) {
    val colors = workspace.editorPreferences.novel.colors()
    Surface(color = androidx.compose.ui.graphics.Color(colors.background), contentColor = androidx.compose.ui.graphics.Color(colors.secondary)) {
        DocumentNovelProgressRow(workspace, sections, scroll, compact = true, header = header, liveCharacter = liveCharacter)
    }
}

@Composable
internal fun DocumentNovelDirectory(workspace: DocumentWorkspace, sections: List<DocumentSection>, selected: Int,
    initialTab: Int = 0, selectedCharacter: Int? = null, onSelect: (Int, Int) -> Unit,
    onBookmark: (DocumentBookmark) -> Unit, onDismiss: () -> Unit) {
    val document = workspace.document ?: return
    var tab by remember { mutableIntStateOf(initialTab) }
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(initialTab == 2) }
    var menuExpanded by remember { mutableStateOf(false) }
    var reverseOrder by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DocumentBookmark?>(null) }
    var locateRequest by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun closeSearch() { searchExpanded = false; query = ""; if (tab == 2) tab = 0; keyboard?.hide() }
    BackHandler(searchExpanded && pendingDelete == null) { closeSearch() }
    LaunchedEffect(searchExpanded) { if (searchExpanded) focus.requestFocus() }
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val current = documentChapterAt(chapters, selected, selectedCharacter ?: document.readingCharacter ?: 0)
    val displayEntries = remember(chapters, document.content.outline) { document.content.outline.ifEmpty { chapters } }
    val currentEntry = chapters.getOrNull(current)
    val filtered = remember(displayEntries, query, reverseOrder) {
        displayEntries.filter { query.isBlank() || it.title.contains(query, true) }
            .let { if (reverseOrder) it.asReversed() else it }
    }
    val currentRow = filtered.indexOf(currentEntry).coerceAtLeast(0)
    val list = rememberLazyListState(currentRow)
    val marks = workspace.bookmarks.filter { it.source == document.source && it.environment == document.environment }
    val found by key(document.id, document.revision, tab, query, sections) {
        val term = query
        val active = tab == 2 && term.isNotBlank()
        produceState(DocumentBookSearch(loading = active)) {
            if (!active) return@produceState
            try {
                delay(300)
                value = withContext(Dispatchers.IO) {
                    searchDocumentBook(sections, DocumentSearch(term)) { ensureActive() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                value = DocumentBookSearch(error = "全书搜索未完成，请检查关键词与文档读取状态")
            }
        }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentIconButton(if (searchExpanded) "返回目录" else "返回阅读", Icons.AutoMirrored.Outlined.ArrowBack,
                onClick = { if (searchExpanded) closeSearch() else onDismiss() })
            if (searchExpanded) {
                KiyoriSearchField(query, { query = it.take(if (it.length > 1024 && !DocumentTextRules.boundary(it, 1024)) 1023 else 1024) }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    placeholder = if (tab == 0) "筛选章节" else "搜索全书")
            } else {
                listOf("目录", "书签").forEachIndexed { index, label ->
                    TextButton({ tab = index; query = "" }, Modifier.weight(1f).semantics { this.selected = tab == index },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                            if (tab == index) HorizontalDivider(Modifier.width(24.dp).padding(top = 4.dp),
                                thickness = 2.dp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            DocumentIconButton(if (searchExpanded) "关闭搜索" else "搜索全书",
                if (searchExpanded) Icons.Outlined.Close else Icons.Outlined.Search) {
                if (searchExpanded) closeSearch()
                else { tab = 2; query = ""; searchExpanded = true }
            }
            Box {
                DocumentIconButton("更多目录操作", Icons.Outlined.MoreVert) { menuExpanded = true }
                KiyoriPopupMenu(menuExpanded, { menuExpanded = false }) {
                    KiyoriMenuItem(text = { Text("定位当前章节") }, onClick = {
                        menuExpanded = false; tab = 0; query = ""; searchExpanded = false
                        locateRequest++
                    })
                    KiyoriMenuItem(text = { Text(if (reverseOrder) "正序目录" else "倒序目录") }, onClick = {
                        menuExpanded = false; reverseOrder = !reverseOrder
                    })
                    KiyoriMenuItem(text = { Text("筛选目录") }, onClick = {
                        menuExpanded = false; tab = 0; query = ""; searchExpanded = true
                    })
                    KiyoriMenuItem(text = { Text("添加当前位置书签") }, onClick = {
                        menuExpanded = false; workspace.addBookmark(); tab = 1; query = ""; searchExpanded = false
                    })
                }
            }
        }
        HorizontalDivider()
        workspace.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        if (found.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        found.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        when (tab) {
            0 -> {
                LaunchedEffect(query, reverseOrder, locateRequest) {
                    if (filtered.isNotEmpty()) list.scrollToItem(if (query.isBlank()) currentRow.coerceIn(filtered.indices) else 0)
                }
                Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), state = list,
                    contentPadding = PaddingValues(start = 12.dp, end = 32.dp, top = 12.dp, bottom = 12.dp)) {
                    itemsIndexed(filtered) { _, entry ->
                        if (entry.section == null) Text(entry.title, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
                        else
                        NavigationDrawerItem(label = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            selected = chapters.getOrNull(current) == entry,
                            modifier = Modifier.padding(start = (entry.depth.coerceAtMost(4) * 10).dp),
                            onClick = { onSelect(entry.section, entry.offset) })
                    }
                    if (filtered.isEmpty()) item { Text("没有匹配的章节", Modifier.padding(16.dp)) }
                }
                DocumentNovelDirectoryHandle(list, filtered, Modifier.align(Alignment.TopEnd).fillMaxHeight().width(32.dp))
                }
            }
            1 -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                itemsIndexed(marks, key = { _, mark -> "${mark.section}:${mark.offset}:${mark.character}" }) { _, mark ->
                    ListItem(headlineContent = { Text(mark.title, maxLines = 2) },
                        supportingContent = { Text(sections.getOrNull(mark.section)?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.clickable { onBookmark(mark); onDismiss() },
                        trailingContent = { DocumentIconButton("删除书签", Icons.Outlined.DeleteOutline) { pendingDelete = mark } })
                }
                if (marks.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("还没有书签", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = workspace::addBookmark) { Text("收藏当前阅读位置") }
                    }
                }
            }
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                item { Text(when {
                    query.isBlank() -> "输入文字，在全书范围搜索。"
                    found.loading -> "正在扫描正文…"
                    found.error != null -> "未取得搜索结果"
                    found.truncated -> "找到至少 ${found.matches.size} 处，请缩小关键词范围。"
                    else -> "找到 ${found.matches.size} 处"
                }, Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium) }
                itemsIndexed(found.matches) { _, match ->
                    ListItem(headlineContent = { Text(sections[match.section].title, maxLines = 1) },
                        supportingContent = { Text(match.preview, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.clickable { onSelect(match.section, match.start) })
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (tab == 1) "${marks.size} 个书签" else "第 ${current + 1} / ${chapters.size.coerceAtLeast(1)} 章",
                Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            TextButton({ tab = 0; query = ""; searchExpanded = false; keyboard?.hide(); locateRequest++ }) { Text("定位当前章节") }
            DocumentIconButton("添加当前位置书签", Icons.Outlined.BookmarkAdd) {
                workspace.addBookmark(); closeSearch(); tab = 1
            }
        }
    }
    pendingDelete?.let { mark -> KiyoriAlertDialog(onDismissRequest = { pendingDelete = null },
        title = { Text("删除书签") }, text = { Text(mark.title) },
        confirmButton = { TextButton({ workspace.removeBookmark(mark); pendingDelete = null }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除") } },
        dismissButton = { TextButton({ pendingDelete = null }) { Text("取消") } }) }
}

/** 目录按筛选后的行号定位；不等高行的像素估算不能反过来修正手指位置。 */
@Composable
private fun DocumentNovelDirectoryHandle(list: LazyListState, entries: List<DocumentOutlineEntry>, modifier: Modifier) {
    if (entries.size < 2) return
    var target by remember(entries) { mutableStateOf<Int?>(null) }
    // 每帧至多消费最新目标；requestScrollToItem 取消旧滚动，不留下协程队列或相对位移尾巴。
    LaunchedEffect(entries, list) {
        snapshotFlow { target }.collectLatest { index ->
            if (index != null) {
                withFrameNanos { }
                val latest = target ?: return@collectLatest
                list.requestScrollToItem(latest)
            }
        }
    }
    val fraction by remember(list, entries.size) { derivedStateOf {
        if (!list.canScrollForward) 1f else list.firstVisibleItemIndex.toFloat() / entries.lastIndex
    } }
    Box(modifier) {
        KiyoriScrollHandle({ fraction }, { value -> target = (value * entries.lastIndex).roundToInt().coerceIn(entries.indices) },
            "快速定位目录，共 ${entries.size} 项", Modifier.fillMaxSize(), onDragging = { active ->
                if (!active) target?.let { list.requestScrollToItem(it) }
            })
    }
}

@Composable
internal fun DocumentNovelSettings(workspace: DocumentWorkspace, onAppearance: () -> Unit, onSearch: () -> Unit, onVoice: () -> Unit,
    onWorkbenchSettings: () -> Unit, onDismiss: () -> Unit, group: String?, onGroupChange: (String?) -> Unit) {
    val prefs = workspace.editorPreferences
    val style = prefs.novel
    fun change(value: DocumentNovelStyle) = workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = value))
    fun back() { workspace.cancelEditorPreferencePreview(); onGroupChange(null) }
    DisposableEffect(workspace) { onDispose { workspace.cancelEditorPreferencePreview() } }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (group != null) DocumentIconButton("返回阅读设置", Icons.AutoMirrored.Outlined.ArrowBack) { back() }
            Text(group ?: "阅读设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            DocumentIconButton("返回阅读", Icons.Outlined.Close, onClick = onDismiss)
        }
        if (group == null) {
        DocumentReaderSettingRow(headlineContent = { Text("界面与排版") },
            supportingContent = { Text("字体、行段距、左右边距、纸色和翻页动画") },
            leadingContent = { Icon(Icons.Outlined.FormatSize, null) },
            modifier = Modifier.clickable { onAppearance() })
        HorizontalDivider()
        listOf("手势与翻页" to "点击区域、方向、滑动灵敏度", "屏幕与系统栏" to "亮度、常亮、状态栏与导航栏",
            "排版与阅读信息" to "对齐、信息行和进度范围", "选择与图片" to "长按选字、书内图片缩放",
            "输入设备" to "音量键、方向键与翻页键").forEach { (title, subtitle) ->
            DocumentReaderSettingRow(headlineContent = { Text(title) }, supportingContent = { Text(subtitle) },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, null) }, modifier = Modifier.clickable { onGroupChange(title) })
        }
        HorizontalDivider()
        DocumentReaderSettingRow(headlineContent = { Text("搜索全书") }, leadingContent = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.clickable(onClick = onSearch))
        DocumentReaderSettingRow(headlineContent = { Text("语音引擎设置") }, leadingContent = { Icon(Icons.Outlined.RecordVoiceOver, null) },
            modifier = Modifier.clickable(onClick = onVoice))
        DocumentReaderSettingRow(headlineContent = { Text("工作台设置") }, leadingContent = { Icon(Icons.Outlined.Settings, null) },
            modifier = Modifier.clickable(onClick = onWorkbenchSettings))
        } else {
            Column(Modifier.padding(horizontal = 16.dp)) {
                when (group) {
                    "手势与翻页" -> {
                        DocumentNovelSwitch("点击两侧翻页", "中间区域用于展开或收起菜单", prefs.tapToTurn) {
                            workspace.updateEditorPreferences(prefs.copy(tapToTurn = it))
                        }
                        if (prefs.tapToTurn) {
                            DocumentNovelSwitch("反转点击方向", "右侧上一页，左侧下一页", style.reverseTap) { change(style.copy(reverseTap = it)) }
                            DocumentNovelStyleSlider(workspace, "每侧点击区域", style.tapZone, 15..40, "${style.tapZone}%") { s, v -> s.copy(tapZone = v) }
                        }
                        DocumentNovelStyleSlider(workspace, "横向翻页距离", style.swipeThreshold, 5..30, "屏宽 ${style.swipeThreshold}%") { s, v -> s.copy(swipeThreshold = v) }
                        Text("仅滚动模式允许上下拖动。其它模式使用横向手势或已开启的点击/按键翻页。", style = MaterialTheme.typography.bodySmall)
                    }
                    "屏幕与系统栏" -> {
                        DocumentNovelSwitch("屏幕常亮", "仅在阅读视图生效", prefs.keepScreenOn) { workspace.updateEditorPreferences(prefs.copy(keepScreenOn = it)) }
                        DocumentNovelSwitch("亮度跟随系统", "关闭后可为阅读单独设置亮度", prefs.brightness < 0) {
                            workspace.updateEditorPreferences(prefs.copy(brightness = if (it) -1f else .5f))
                        }
                        if (prefs.brightness >= 0) {
                            Text("阅读亮度 ${(prefs.brightness * 100).roundToInt()}%")
                            DocumentReaderSlider(prefs.brightness.coerceIn(.02f, 1f),
                                { workspace.previewEditorPreferences(workspace.editorPreferences.copy(brightness = it)) },
                                { workspace.updateEditorPreferences(workspace.editorPreferences) }, workspace::cancelEditorPreferencePreview,
                                valueRange = .02f..1f)
                        }
                        DocumentNovelSwitch("隐藏状态栏", "可从屏幕顶部滑动临时查看系统栏", style.hideStatusBar) { change(style.copy(hideStatusBar = it)) }
                        DocumentNovelSwitch("隐藏系统导航栏", "系统手势仍可临时唤出", style.hideNavigationBar) { change(style.copy(hideNavigationBar = it)) }
                    }
                    "排版与阅读信息" -> {
                        DocumentNovelSwitch("两端对齐", "对齐正文左右边缘，段末短行保持自然长度", prefs.justify) {
                            workspace.updateEditorPreferences(workspace.editorPreferences.copy(justify = it))
                        }
                        DocumentNovelSwitch("底部阅读信息", "收起菜单后显示章节和进度", style.showInfo) { change(style.copy(showInfo = it)) }
                        Text("进度条范围", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
                        DocumentNovelChoice("当前章节", !style.bookProgress) { change(style.copy(bookProgress = false)) }
                        DocumentNovelChoice("全书字符进度", style.bookProgress) { change(style.copy(bookProgress = true)) }
                        Text("进度按正文字符计算；字号改变不会让全书进度重新分页。", style = MaterialTheme.typography.bodySmall)
                    }
                    "选择与图片" -> {
                        DocumentNovelSwitch("长按选择正文", "使用系统选区工具复制原文", style.selectText) { change(style.copy(selectText = it)) }
                        DocumentNovelSwitch("点击图片放大", "EPUB 包内插图可双指缩放、拖动查看", style.imageZoom) { change(style.copy(imageZoom = it)) }
                    }
                    "输入设备" -> {
                        DocumentNovelSwitch("音量键翻页", "阅读正文获焦点时，音量键不调节音量", style.volumeKeys) { change(style.copy(volumeKeys = it)) }
                        if (style.volumeKeys) DocumentNovelSwitch("反转音量键方向", "音量加下一页，音量减上一页", style.reverseVolumeKeys) { change(style.copy(reverseVolumeKeys = it)) }
                        DocumentNovelSwitch("键盘翻页", "左右方向键、Page Up/Down 和空格；打开面板时暂停接管", style.keyboardPaging) { change(style.copy(keyboardPaging = it)) }
                    }
                }
            }
        }
    }
    }
}

@Composable
internal fun DocumentNovelSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    DocumentReaderSettingRow(headlineContent = { Text(title) }, supportingContent = subtitle.takeIf { it.isNotBlank() }?.let { { Text(it) } },
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
        trailingContent = { com.kiyori.ui.components.KiyoriSwitch(checked = checked, onCheckedChange = null) })
}

@Composable
internal fun DocumentNovelNarrationDrawer(workspace: DocumentWorkspace, sections: List<DocumentSection>,
    controller: DocumentNarrationController, onDirectory: () -> Unit, onSettings: () -> Unit, onDismiss: () -> Unit) {
    val state = controller.state
    val document = workspace.document ?: return
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val anchor = documentNarrationAnchor(state, document.section, document.readingCharacter ?: 0)
    val index = documentChapterAt(chapters, anchor.first, anchor.second)
    val prefs = workspace.editorPreferences.novel
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("朗读", style = MaterialTheme.typography.titleMedium)
                Text(when { state.loading -> "正在准备语音…"; state.paused -> "已暂停 · ${state.position}"
                    state.active -> "正在朗读 · ${state.position}"; else -> "从当前阅读位置开始" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DocumentIconButton("收起朗读面板", Icons.Outlined.Close, onClick = onDismiss)
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        state.error?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = index > 0, onClick = { chapters.getOrNull(index - 1)?.let { controller.relocate(it.section!!, it.offset) } }) { Text("上一章") }
            Text(chapters.getOrNull(index)?.title.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium)
            TextButton(enabled = index < chapters.lastIndex, onClick = { chapters.getOrNull(index + 1)?.let { controller.relocate(it.section!!, it.offset) } }) { Text("下一章") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            DocumentIconButton("上一段", Icons.Outlined.SkipPrevious, enabled = !state.loading) {
                controller.moveParagraph(false, anchor.first, anchor.second)
            }
            DocumentIconButton(if (state.active && !state.paused) "暂停" else "播放",
                if (state.active && !state.paused) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, enabled = !state.loading) {
                when { !state.active -> controller.start(document.section, document.readingCharacter ?: 0)
                    state.paused -> controller.resume(); else -> controller.pause() }
            }
            DocumentIconButton("下一段", Icons.Outlined.SkipNext, enabled = !state.loading) {
                controller.moveParagraph(true, anchor.first, anchor.second)
            }
            DocumentIconButton("停止", Icons.Outlined.Stop, enabled = state.active) { controller.stop() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("语速", Modifier.width(42.dp))
            var rate by remember(state.rate) { mutableFloatStateOf(state.rate) }
            IconButton(enabled = rate > DOCUMENT_NARRATION_RATE_MIN, onClick = { controller.setRate((rate * 10 - 1).roundToInt() / 10f) }) {
                Icon(Icons.Outlined.Remove, "降低语速")
            }
            DocumentReaderSlider(rate, { rate = it }, { controller.setRate(rate) }, { rate = state.rate },
                Modifier.weight(1f), valueRange = DOCUMENT_NARRATION_RATE_MIN..DOCUMENT_NARRATION_RATE_MAX)
            IconButton(enabled = rate < DOCUMENT_NARRATION_RATE_MAX, onClick = { controller.setRate((rate * 10 + 1).roundToInt() / 10f) }) {
                Icon(Icons.Outlined.Add, "提高语速")
            }
            Text(String.format(java.util.Locale.ROOT, "%.1f×", rate), Modifier.width(46.dp))
        }
        Text("语速与播放选项用于后续合成的句子；收起面板会继续朗读。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        DocumentReaderSettingRow(headlineContent = { Text("快节奏播放") }, supportingContent = { Text(if (state.http)
            "跳过音频中的静音和长停顿" else "适用于 HTTP 语音；系统 TTS 使用引擎自身停顿") },
            trailingContent = { com.kiyori.ui.components.KiyoriSwitch(checked = prefs.narrationSkipSilence, onCheckedChange = {
                workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = prefs.copy(narrationSkipSilence = it)))
            }, enabled = state.http) })
        DocumentReaderSettingRow(headlineContent = { Text("流式播放") }, supportingContent = { Text(if (state.streamingSupported)
            "边接收边播放；需要稳定网络和可流式解码的音频" else "需要直接返回音频的 HTTP 配置；响应处理链不支持") },
            trailingContent = { com.kiyori.ui.components.KiyoriSwitch(checked = prefs.narrationStreaming, onCheckedChange = {
                workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = prefs.copy(narrationStreaming = it)))
            }, enabled = state.streamingSupported || prefs.narrationStreaming) })
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(if (state.remainingMinutes > 0) "${state.remainingMinutes} 分钟后停止" else "定时停止", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 5, 10, 15, 30, 60, 90, 180).forEach { minutes ->
                // 剩余时间不是预设选择；倒计时经过 15/10/5 分钟不能自动点亮另一档。
                AssistChip({ controller.setTimer(minutes) }, label = { Text(if (minutes == 0) "关闭" else "$minutes 分钟") })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onDirectory) { Text("目录") }
            TextButton(onDismiss) { Text("返回阅读") }
            TextButton(onSettings) { Text("朗读设置") }
        }
    }
    }
}
