package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.LazyListState
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.FileManagerScrollIndicator

@Composable
internal fun DocumentNovelProgressRow(workspace: DocumentWorkspace, sections: List<DocumentSection>, scroll: LazyListState,
    compact: Boolean = false, liveCharacter: DocumentReadingViewportCharacter? = null, onSeeking: (Boolean) -> Unit = {}) {
    val document = workspace.document ?: return
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val coordinates = remember(sections, chapters) { DocumentChapterProgress(sections, chapters) }
    val index = scroll.firstVisibleItemIndex.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
    val item = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val fraction = if (item == null || item.size == 0) 0.0 else (scroll.firstVisibleItemScrollOffset.toDouble() / item.size).coerceIn(0.0, 1.0)
    val character = liveCharacter?.character?.takeIf {
        liveCharacter.section == index && liveCharacter.pixelOffset == scroll.firstVisibleItemScrollOffset
    }
        ?: document.readingCharacter?.takeIf { document.section == index && document.readingOffset == scroll.firstVisibleItemScrollOffset }
        ?: ((sections.getOrNull(index)?.textLength ?: 0) * fraction).toInt()
    val chapterIndex = documentChapterAt(chapters, index, character)
    val chapter = chapters.getOrNull(chapterIndex)
    val range = coordinates.chapterRange(chapterIndex)
    var seek by remember(document.id) { mutableStateOf<Float?>(null) }
    // 拖动期间冻结章节范围；滚动采样或朗读跨章不能悄悄改变松手后的目标章节。
    var seekRange by remember(document.id) { mutableStateOf<LongRange?>(null) }
    val progress = coordinates.fraction(chapterIndex, index, character)
    if (compact) {
        Row(Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${chapter?.title ?: "正文"}  ${documentReadingPercent(progress)}%", Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            Text("${chapterIndex + 1}/${chapters.size.coerceAtLeast(1)}", style = MaterialTheme.typography.labelSmall)
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = chapterIndex > 0, onClick = {
                chapters.getOrNull(chapterIndex - 1)?.let { workspace.navigateToText(it.section!!, it.offset) }
            }) { Text("上一章") }
            Slider(seek ?: progress, { if (seek == null) { seekRange = range; onSeeking(true) }; seek = it }, Modifier.weight(1f), enabled = !range.isEmpty(),
                onValueChangeFinished = {
                    seek?.let { value ->
                        coordinates.seek(seekRange ?: range, value)?.let { (section, offset) -> workspace.navigateToText(section, offset) }
                    }
                    seek = null
                    seekRange = null
                    onSeeking(false)
                })
            TextButton(enabled = chapterIndex < chapters.lastIndex, onClick = {
                chapters.getOrNull(chapterIndex + 1)?.let { workspace.navigateToText(it.section!!, it.offset) }
            }) { Text("下一章") }
        }
    }
}

/** 顶底栏隐藏时的独立信息行；调用方为它预留底部空间，避免遮住最后一行。 */
@Composable
internal fun DocumentNovelProgressStrip(workspace: DocumentWorkspace, sections: List<DocumentSection>, scroll: LazyListState,
    liveCharacter: DocumentReadingViewportCharacter? = null) {
    val colors = workspace.editorPreferences.novel.colors()
    Surface(color = androidx.compose.ui.graphics.Color(colors.background), contentColor = androidx.compose.ui.graphics.Color(colors.secondary)) {
        DocumentNovelProgressRow(workspace, sections, scroll, compact = true, liveCharacter = liveCharacter)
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
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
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
    val scope = rememberCoroutineScope()
    val marks = workspace.bookmarks.filter { it.source == document.source && it.environment == document.environment }
    val found by produceState(DocumentBookSearch(), tab, query, sections) {
        value = DocumentBookSearch(); error = null; searching = false
        if (tab != 2 || query.isBlank()) return@produceState
        searching = true
        try {
            delay(300)
            value = withContext(Dispatchers.IO) { searchDocumentBook(sections, DocumentSearch(query)) { ensureActive() } }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "搜索失败：${failure.message ?: failure.javaClass.simpleName}" }
        finally { searching = false }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentIconButton("返回阅读", Icons.AutoMirrored.Outlined.ArrowBack, onClick = onDismiss)
            if (searchExpanded) {
                TextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(if (tab == 0) "筛选章节" else "搜索全书") })
            } else {
                TextButton({ tab = 0; query = "" }, Modifier.weight(1f)) { Text("目录", maxLines = 1) }
                TextButton({ tab = 1; query = "" }, Modifier.weight(1f)) { Text("书签", maxLines = 1) }
            }
            DocumentIconButton(if (searchExpanded) "关闭搜索" else "搜索全书",
                if (searchExpanded) Icons.Outlined.Close else Icons.Outlined.Search) {
                if (searchExpanded) { searchExpanded = false; query = ""; if (tab == 2) tab = 0 }
                else { tab = 2; query = ""; searchExpanded = true }
            }
            Box {
                DocumentIconButton("更多目录操作", Icons.Outlined.MoreVert) { menuExpanded = true }
                DropdownMenu(menuExpanded, { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("定位当前章节") }, onClick = {
                        menuExpanded = false; tab = 0; query = ""; searchExpanded = false
                        scope.launch { list.scrollToItem(currentRow) }
                    })
                    DropdownMenuItem(text = { Text(if (reverseOrder) "正序目录" else "倒序目录") }, onClick = {
                        menuExpanded = false; reverseOrder = !reverseOrder
                    })
                    DropdownMenuItem(text = { Text("筛选目录") }, onClick = {
                        menuExpanded = false; tab = 0; query = ""; searchExpanded = true
                    })
                    DropdownMenuItem(text = { Text("添加当前位置书签") }, onClick = {
                        menuExpanded = false; workspace.addBookmark()
                    })
                }
            }
        }
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        when (tab) {
            0 -> {
                LaunchedEffect(query, reverseOrder, currentEntry) {
                    list.scrollToItem(if (query.isBlank()) currentRow.coerceAtMost((filtered.size - 1).coerceAtLeast(0)) else 0)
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
                FileManagerScrollIndicator(list, Modifier.align(Alignment.TopEnd).fillMaxHeight().width(32.dp))
                }
            }
            1 -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                itemsIndexed(marks) { _, mark ->
                    ListItem(headlineContent = { Text(mark.title, maxLines = 2) },
                        modifier = Modifier.clickable { onBookmark(mark); onDismiss() },
                        trailingContent = { DocumentIconButton("删除书签", Icons.Outlined.DeleteOutline) { workspace.removeBookmark(mark) } })
                }
                if (marks.isEmpty()) item { Text("还没有书签，可从右上角更多菜单添加当前位置。", Modifier.padding(16.dp)) }
            }
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                item { Text(when {
                    query.isBlank() -> "输入文字，在全书范围搜索。"
                    searching -> "正在扫描正文…"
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
    }
}

@Composable
internal fun DocumentNovelSettings(workspace: DocumentWorkspace, onAppearance: () -> Unit, onSearch: () -> Unit, onVoice: () -> Unit,
    onWorkbenchSettings: () -> Unit, onDismiss: () -> Unit) {
    val prefs = workspace.editorPreferences
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text("阅读设置", Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
        ListItem(headlineContent = { Text("界面与排版") },
            supportingContent = { Text("字体、行段距、左右边距、纸色和翻页动画") },
            leadingContent = { Icon(Icons.Outlined.FormatSize, null) },
            modifier = Modifier.clickable { onAppearance() })
        HorizontalDivider()
        ListItem(headlineContent = { Text("点击两侧翻动一屏") },
            supportingContent = { Text("左侧向前，右侧向后；点击中间切换顶栏和底栏。") },
            trailingContent = { Switch(prefs.tapToTurn, { workspace.updateEditorPreferences(prefs.copy(tapToTurn = it)) }) })
        ListItem(headlineContent = { Text("两端对齐") },
            supportingContent = { Text("按正文可用宽度排版，不改变原书内容。") },
            trailingContent = { Switch(prefs.justify, { workspace.updateEditorPreferences(prefs.copy(justify = it)) }) })
        ListItem(headlineContent = { Text("底部阅读信息") },
            supportingContent = { Text("隐藏菜单时显示章节、章内百分比与章节数。") },
            trailingContent = { Switch(prefs.novel.showInfo, {
                workspace.updateEditorPreferences(prefs.copy(novel = prefs.novel.copy(showInfo = it)))
            }) })
        HorizontalDivider()
        ListItem(headlineContent = { Text("屏幕常亮") },
            trailingContent = { Switch(prefs.keepScreenOn, { workspace.updateEditorPreferences(prefs.copy(keepScreenOn = it)) }) })
        ListItem(headlineContent = { Text("亮度跟随系统") },
            trailingContent = { Switch(prefs.brightness < 0, { workspace.updateEditorPreferences(prefs.copy(brightness = if (it) -1f else .5f)) }) })
        if (prefs.brightness >= 0) Slider(prefs.brightness.coerceIn(.02f, 1f),
            { workspace.updateEditorPreferences(prefs.copy(brightness = it)) },
            Modifier.padding(horizontal = 24.dp), valueRange = .02f..1f)
        HorizontalDivider()
        ListItem(headlineContent = { Text("搜索全书") }, leadingContent = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.clickable(onClick = onSearch))
        ListItem(headlineContent = { Text("语音引擎设置") }, leadingContent = { Icon(Icons.Outlined.RecordVoiceOver, null) },
            modifier = Modifier.clickable { onDismiss(); onVoice() })
        ListItem(headlineContent = { Text("工作台设置") }, leadingContent = { Icon(Icons.Outlined.Settings, null) },
            modifier = Modifier.clickable { onDismiss(); onWorkbenchSettings() })
    }
}

@Composable
internal fun DocumentNovelNarrationDrawer(workspace: DocumentWorkspace, sections: List<DocumentSection>,
    controller: DocumentNarrationController, onDirectory: () -> Unit, onSettings: () -> Unit, onDismiss: () -> Unit) {
    val state = controller.state
    val document = workspace.document ?: return
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val index = documentChapterAt(chapters, state.section, state.range?.first ?: document.readingCharacter ?: 0)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = index > 0, onClick = { chapters.getOrNull(index - 1)?.let { controller.relocate(it.section!!, it.offset) } }) { Text("上一章") }
            Text(chapters.getOrNull(index)?.title.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium)
            TextButton(enabled = index < chapters.lastIndex, onClick = { chapters.getOrNull(index + 1)?.let { controller.relocate(it.section!!, it.offset) } }) { Text("下一章") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            DocumentIconButton("上一段", Icons.Outlined.SkipPrevious) { controller.moveParagraph(false) }
            DocumentIconButton(if (state.active && !state.paused) "暂停" else "播放",
                if (state.active && !state.paused) Icons.Outlined.Pause else Icons.Outlined.PlayArrow) {
                when { !state.active -> controller.start(document.section, document.readingCharacter ?: 0)
                    state.paused -> controller.resume(); else -> controller.pause() }
            }
            DocumentIconButton("下一段", Icons.Outlined.SkipNext) { controller.moveParagraph(true) }
            DocumentIconButton("停止", Icons.Outlined.Stop) { controller.stop(); onDismiss() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("语速", Modifier.width(42.dp))
            Slider(state.rate, controller::setRate, Modifier.weight(1f), valueRange = DOCUMENT_NARRATION_RATE_MIN..DOCUMENT_NARRATION_RATE_MAX)
            Text("${state.rate.toString().take(4)}×", Modifier.width(46.dp))
        }
        Text(if (state.remainingMinutes > 0) "${state.remainingMinutes} 分钟后停止" else "定时停止", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 5, 10, 15, 30, 60, 90, 180).forEach { minutes ->
                FilterChip(state.remainingMinutes == minutes, { controller.setTimer(minutes) }, label = { Text(if (minutes == 0) "关闭" else "$minutes 分钟") })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onDirectory) { Text("目录") }
            TextButton(onDismiss) { Text("返回阅读") }
            TextButton(onSettings) { Text("朗读设置") }
        }
    }
}
