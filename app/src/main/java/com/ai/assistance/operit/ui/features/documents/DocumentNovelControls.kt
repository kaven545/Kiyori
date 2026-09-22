package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.LazyListState

@Composable
internal fun DocumentNovelProgressRow(workspace: DocumentWorkspace, sections: List<DocumentSection>, scroll: LazyListState) {
    val document = workspace.document ?: return
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val positions = remember(sections) { LongArray(sections.size + 1).also { values ->
        sections.forEachIndexed { i, section -> values[i + 1] = values[i] + section.textLength }
    } }
    val index = scroll.firstVisibleItemIndex.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
    val item = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val fraction = if (item == null || item.size == 0) 0.0 else (scroll.firstVisibleItemScrollOffset.toDouble() / item.size).coerceIn(0.0, 1.0)
    val currentPosition = positions.getOrElse(index) { 0L } +
        (document.readingCharacter?.toDouble()?.takeIf { document.section == index }
            ?: ((sections.getOrNull(index)?.textLength ?: 0) * fraction))
    val chapterIndex = documentChapterAt(chapters, index, (currentPosition - positions[index]).toInt())
    val total = positions.last().coerceAtLeast(1L)
    var seek by remember(document.id) { mutableStateOf<Float?>(null) }
    val progress = if (!scroll.canScrollForward && scroll.layoutInfo.totalItemsCount > 0) 1f else (currentPosition / total).toFloat()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(chapters.getOrNull(chapterIndex)?.title ?: "正文", Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            Text("${chapterIndex + 1}/${chapters.size.coerceAtLeast(1)} · 全书 ${documentReadingPercent(seek ?: progress)}%",
                Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = chapterIndex > 0, onClick = {
                chapters.getOrNull(chapterIndex - 1)?.let { workspace.navigateToText(it.section!!, it.offset) }
            }) { Text("上一章") }
            Slider(seek ?: progress, { seek = it }, Modifier.weight(1f), enabled = sections.isNotEmpty(),
                onValueChangeFinished = {
                    seek?.let { value ->
                        val target = (value.toDouble() * total).toLong().coerceAtMost(total - 1)
                        val result = positions.binarySearch(target)
                        val section = (if (result >= 0) result else -result - 2).coerceIn(0, sections.lastIndex)
                        workspace.navigateToText(section, (target - positions[section]).toInt().coerceIn(0, sections[section].textLength))
                    }
                    seek = null
                })
            TextButton(enabled = chapterIndex < chapters.lastIndex, onClick = {
                chapters.getOrNull(chapterIndex + 1)?.let { workspace.navigateToText(it.section!!, it.offset) }
            }) { Text("下一章") }
        }
    }
}

@Composable
internal fun DocumentNovelDirectory(workspace: DocumentWorkspace, sections: List<DocumentSection>, selected: Int,
    initialTab: Int = 0, onSelect: (Int, Int) -> Unit, onBookmark: (DocumentBookmark) -> Unit, onDismiss: () -> Unit) {
    val document = workspace.document ?: return
    var tab by remember { mutableIntStateOf(initialTab) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val chapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val current = documentChapterAt(chapters, selected, document.readingCharacter ?: 0)
    val displayEntries = remember(chapters, document.content.outline) { document.content.outline.ifEmpty { chapters } }
    val currentRow = displayEntries.indexOf(chapters.getOrNull(current)).coerceAtLeast(0)
    val filtered = remember(displayEntries, query) { displayEntries.filter { query.isBlank() || it.title.contains(query, true) } }
    val list = rememberLazyListState(currentRow)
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
    Column(Modifier.fillMaxHeight(.88f)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${document.name} · ${chapters.size} 章", Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            DocumentIconButton("添加当前位置书签", Icons.Outlined.BookmarkAdd, onClick = workspace::addBookmark)
            DocumentIconButton("关闭目录", Icons.Outlined.Close, onClick = onDismiss)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("目录", "书签 ${marks.size}", "全书搜索").forEachIndexed { index, name ->
                FilterChip(tab == index, { tab = index; query = "" }, label = { Text(name) })
            }
        }
        if (tab != 1) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true, label = { Text(if (tab == 0) "筛选章节标题" else "搜索全书正文") },
            trailingIcon = { if (query.isNotEmpty()) DocumentIconButton("清空搜索", Icons.Outlined.Close) { query = "" } })
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        when (tab) {
            0 -> {
                LaunchedEffect(query) { list.scrollToItem(if (query.isBlank()) currentRow.coerceAtMost((filtered.size - 1).coerceAtLeast(0)) else 0) }
                LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(12.dp)) {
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
            }
            1 -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                itemsIndexed(marks) { _, mark ->
                    ListItem(headlineContent = { Text(mark.title, maxLines = 2) },
                        modifier = Modifier.clickable { onBookmark(mark); onDismiss() },
                        trailingContent = { DocumentIconButton("删除书签", Icons.Outlined.DeleteOutline) { workspace.removeBookmark(mark) } })
                }
                if (marks.isEmpty()) item { Text("还没有书签，点击右上角添加当前位置。", Modifier.padding(16.dp)) }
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
internal fun DocumentNovelSettings(workspace: DocumentWorkspace, onSearch: () -> Unit, onVoice: () -> Unit,
    onWorkbenchSettings: () -> Unit, onDismiss: () -> Unit) {
    val prefs = workspace.editorPreferences
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text("阅读设置", Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
        ListItem(headlineContent = { Text("点击两侧翻动一屏") },
            supportingContent = { Text("左侧向前，右侧向后，中间唤出菜单；仍可上下滚动。") },
            trailingContent = { Switch(prefs.tapToTurn, { workspace.updateEditorPreferences(prefs.copy(tapToTurn = it)) }) })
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
