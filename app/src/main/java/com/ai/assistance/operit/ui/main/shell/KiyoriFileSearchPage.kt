package com.ai.assistance.operit.ui.main.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSortMode
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.FileManagerContentHost
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.util.ReferentialKey
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriFileSearchPage(manager: FileManagerViewModel, active: Boolean, onBack: () -> Unit,
    onSettings: () -> Unit, onLocation: (String, String?) -> Unit, onBrowser: (String) -> Unit) = FileManagerCategoryTheme {
    val context = LocalContext.current
    val catalog = manager.categoryCatalog
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(FileManagerSortMode.NAME) }
    var descending by rememberSaveable { mutableStateOf(false) }
    var filterDraft by rememberSaveable(stateSaver = fileSearchStateSaver<FileManagerFilterDraft>()) { mutableStateOf(FileManagerFilterDraft()) }
    // 连同确认时冻结的时间边界恢复，不能只保存“最近七天”后在返回时重新计算范围。
    var filter by rememberSaveable(stateSaver = fileSearchStateSaver<FileManagerFilter>()) { mutableStateOf(FileManagerFilter()) }
    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectionNotice by remember { mutableStateOf(false) }
    var busyExit by remember { mutableStateOf(false) }
    var sortDraft by remember { mutableStateOf(sort) }
    var descendingDraft by remember { mutableStateOf(descending) }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active) { if (active && !focusedOnce) { requester.requestFocus(); focusedOnce = true } }
    LaunchedEffect(active, lifecycle, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog.attach(fileManagerCategoryAccessKey(context))
            try { awaitCancellation() } finally { catalog.detach() }
        }
    }
    fun close() {
        focus.clearFocus()
        when { selecting -> { selected = emptySet(); selecting = false }
            manager.isWriting -> busyExit = true
            else -> onBack() }
    }
    BackHandler(active, ::close)
    val snapshot = catalog.allIndex
    // 查询代际由 key/produceState 管理；输入立即隐藏旧结果，后台筛选、排序可取消。
    val results by key(ReferentialKey(snapshot), query, type, filter, sort, descending) {
        produceState<List<FileItem>?>(null) {
            delay(180)
            value = withContext(Dispatchers.Default) {
                val source = type?.let { kind -> snapshot.copy(files = snapshot.byCategory[FileManagerCategory.valueOf(kind)].orEmpty()) } ?: snapshot
                fileManagerCategoryProjection(source, null, query, sort, descending, filter) { ensureActive() }.files
            }
        }
    }
    val files = results.orEmpty()
    LaunchedEffect(query, type, filter) { selected = emptySet(); selecting = false; selectionNotice = false }
    LaunchedEffect(results?.let(::ReferentialKey)) {
        if (results != null && fileHomeSearchSelection(results, selected) == null) {
            selected = emptySet(); selecting = false; selectionNotice = true
        }
    }
    val listState = rememberLazyListState()
    val requestKey = Json.encodeToString(listOf(query, type.orEmpty(), sort.name, descending.toString(), Json.encodeToString(filter)))
    var previousRequestKey by rememberSaveable { mutableStateOf(requestKey) }
    LaunchedEffect(requestKey) {
        if (previousRequestKey != requestKey) { listState.scrollToItem(0); previousRequestKey = requestKey }
    }
    // 结果重算期间不允许对上一组可见文件执行操作；索引变化也不能悄悄截取部分已选文件。
    val selection = remember(results?.let(::ReferentialKey), selected) { fileHomeSearchSelection(results, selected) }
    val canAct = !selection.isNullOrEmpty() && !manager.isWriting
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    if (active) KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.weight(1f), shape = KiyoriUiShapes.field,
                color = MaterialTheme.colorScheme.background, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Row(Modifier.heightIn(min = 48.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(query, { query = it }, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp).focusRequester(requester),
                        singleLine = true, textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        decorationBox = { inner -> Box {
                            if (query.isEmpty()) Text("搜索文件名称或路径", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        } })
                    if (query.isNotEmpty()) IconButton({ query = ""; requester.requestFocus() }) {
                        Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(18.dp))
                    }
                }
            }
            TextButton(::close, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Text(if (selecting) "完成" else "取消", style = MaterialTheme.typography.bodySmall)
            }
        }
        val tabs = listOf<String?>(null) + listOf(FileManagerCategory.IMAGE, FileManagerCategory.VIDEO, FileManagerCategory.DOCUMENT,
            FileManagerCategory.AUDIO, FileManagerCategory.PACKAGE, FileManagerCategory.ARCHIVE).map { it.name }
        PrimaryScrollableTabRow(tabs.indexOf(type).coerceAtLeast(0), edgePadding = 8.dp, minTabWidth = 52.dp,
            containerColor = MaterialTheme.colorScheme.background, divider = {}) {
            tabs.forEach { value -> Tab(type == value, { type = value; focus.clearFocus() }, text = {
                Text(value?.let { FileManagerCategory.valueOf(it).label } ?: "全部", maxLines = 1,
                    style = MaterialTheme.typography.bodySmall, fontWeight = if (type == value) FontWeight.SemiBold else FontWeight.Normal)
            }) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ sortDraft = sort; descendingDraft = descending; sortOpen = true; focus.clearFocus() },
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(when (sort) { FileManagerSortMode.NAME -> "名称"; FileManagerSortMode.SIZE -> "大小"; FileManagerSortMode.MODIFIED -> "时间"; else -> "格式" },
                    style = MaterialTheme.typography.labelLarge)
                Icon(if (descending) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward, if (descending) "降序" else "升序", Modifier.size(16.dp))
            }
            TextButton({ filterOpen = true; focus.clearFocus() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(if (filter.active) "已筛选" else "筛选", style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Outlined.FilterList, null, Modifier.size(16.dp))
            }
            Text(when { catalog.loading -> "扫描中"; results == null -> "查找中"
                selecting -> "已选 ${selected.size}"; else -> "${files.size} 项" },
                Modifier.weight(1f).padding(horizontal = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(catalog::refresh, enabled = !catalog.loading && !manager.isWriting) {
                Icon(Icons.Outlined.Refresh, "刷新文件索引", Modifier.size(20.dp))
            }
            IconButton({ selecting = !selecting; selected = emptySet(); selectionNotice = false; focus.clearFocus() }, enabled = files.isNotEmpty()) {
                Icon(if (selecting) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, if (selecting) "退出多选" else "选择文件", Modifier.size(20.dp))
            }
        }
        if (catalog.loading || results == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        else HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        Text("内部存储 · 名称或路径", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (selectionNotice) Text("结果已变化，已清除过期选择。", Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        catalog.error?.let { message -> Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(catalog::refresh) { Text("重试") }; TextButton(onSettings) { Text("权限设置") }
        } }
        if (snapshot.unreadableCount > 0) Text("${snapshot.unreadableCount} 个位置无法读取，结果可能不完整。",
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (selecting) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ selected = files.mapTo(linkedSetOf()) { it.name } }, enabled = results != null && !manager.isWriting) { Text("全选") }
            TextButton({ selected = emptySet() }) { Text("全不选") }
            TextButton({ manager.shareIndexedFiles(selection.orEmpty(), acrossCategories = true) }, enabled = canAct) { Text("分享") }
            TextButton({ manager.beginCategoryAction(selection.orEmpty(), FileManagerActionKind.DELETE, acrossCategories = true) }, enabled = canAct) { Text("删除") }
        }
        if (results != null && files.isEmpty() && !catalog.loading && catalog.error == null) Column(Modifier.fillMaxWidth().weight(1f).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.SearchOff, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("未找到文件", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text("试试更短的关键词，或切换类型、清除筛选。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (filter.active) TextButton({ filterDraft = FileManagerFilterDraft(); filter = FileManagerFilter() }) { Text("清除筛选") }
        } else LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(bottom = 20.dp)) {
            items(files, key = { it.name }) { file ->
                Row(Modifier.fillMaxWidth().combinedClickable(enabled = !manager.isWriting,
                    onClick = { focus.clearFocus(); if (selecting) selected = if (file.name in selected) selected - file.name else selected + file.name
                        else manager.openIndexedFile(file, acrossCategories = true) },
                    onLongClick = { focus.clearFocus(); selecting = true; selected = selected + file.name; selectionNotice = false }).padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) Checkbox(file.name in selected, null)
                    else FileSearchThumbnail(file)
                    Column(Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val highlight = MaterialTheme.colorScheme.primary
                        val name = remember(file.displayName, query, highlight) { buildAnnotatedString {
                            append(file.displayName)
                            val term = query.trim()
                            if (term.isNotEmpty()) {
                                var start = file.displayName.indexOf(term, ignoreCase = true)
                                while (start >= 0) { addStyle(SpanStyle(color = highlight), start, start + term.length)
                                    start = file.displayName.indexOf(term, start + term.length, ignoreCase = true) }
                            }
                        } }
                        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text("${dateFormat.format(Date(file.lastModified))} · ${android.text.format.Formatter.formatFileSize(context, file.size)}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(file.name.substringBeforeLast('/', "内部存储"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!selecting) IconButton({ focus.clearFocus(); onLocation(File(file.fullPath ?: "${snapshot.root}/${file.name}").parent ?: snapshot.root, null) }) {
                        Icon(Icons.Outlined.FolderOpen, "打开${file.displayName}所在目录", Modifier.size(20.dp))
                    }
                }
            }
        }
    }
    if (active) {
        FileManagerContentHost(manager, onBrowser)
        FileManagerActionDialog(manager.actionState, !manager.isWriting, manager::dismissAction,
            manager::updateActionName, manager::confirmContextAction, manager::readActionInspection,
            manager::stopActionAfterCurrent, { onLocation("/回收站", "recycle") }) { value ->
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("文件信息", value))
        }
        if (filterOpen) FileManagerFilterFormDrawer("筛选文件", "内部存储 · 当前搜索类型", filterDraft, true, { filterOpen = false },
            { filterDraft = it; filter = it.compile() }, type?.let { FileManagerCategory.valueOf(it).formats }.orEmpty())
        if (sortOpen) FileManagerBrowseDrawer("排序文件", "当前搜索结果", { sortOpen = false }, footer = { dismiss ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ dismiss() }, Modifier.weight(1f)) { Text("取消") }
                Button({ sort = sortDraft; descending = descendingDraft; dismiss() }, Modifier.weight(1f)) { Text("应用排序") }
            }
        }) { FileManagerSortOptions(sortDraft, descendingDraft, { sortDraft = it }, { descendingDraft = it }) }
        if (busyExit) AlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作进行中") },
            text = { Text("请等待当前操作结束，或在进度窗口中停止后再退出搜索。") },
            confirmButton = { TextButton({ busyExit = false }) { Text("继续等待") } })
    }
}

private inline fun <reified T : Any> fileSearchStateSaver(): Saver<T, String> =
    Saver(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString<T>(it) })

/** null 表示结果未就绪或选择已过期；不能将一组已选文件静默缩成当前仍存在的子集。 */
internal fun fileHomeSearchSelection(results: List<FileItem>?, selected: Set<String>): List<FileItem>? {
    if (results == null) return null
    if (selected.isEmpty()) return emptyList()
    return results.filter { it.name in selected }.takeIf { it.size == selected.size }
}

@Composable
private fun FileSearchThumbnail(file: FileItem) {
    val kind = FileManagerCategory.from(file)
    Box(Modifier.size(36.dp).clip(MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        FileManagerFileBadge(file, size = 36.dp)
        if (kind == FileManagerCategory.IMAGE || kind == FileManagerCategory.VIDEO) {
            val context = LocalContext.current
            coil.compose.AsyncImage(model = coil.request.ImageRequest.Builder(context).data(file.fullPath?.let(::File))
                .memoryCacheKey("${file.fullPath}:${file.lastModified}:${file.size}").size(120).build(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
    }
}
