package com.ai.assistance.operit.ui.main.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSortMode
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.FileManagerContentHost
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.utils.getFileIcon
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.util.ReferentialKey
import com.kiyori.capability.files.FileManagerCategory
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriFileSearchPage(manager: FileManagerViewModel, active: Boolean, onBack: () -> Unit,
    onSettings: () -> Unit, onLocation: (String, String?) -> Unit, onBrowser: (String) -> Unit) {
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
    LaunchedEffect(query, type, filter) { selected = emptySet(); selecting = false }
    LaunchedEffect(ReferentialKey(snapshot)) { selected = selected.intersect(snapshot.files.mapTo(hashSetOf()) { it.name }) }
    val listState = rememberLazyListState()
    val requestKey = Json.encodeToString(listOf(query, type.orEmpty(), sort.name, descending.toString(), Json.encodeToString(filter)))
    var previousRequestKey by rememberSaveable { mutableStateOf(requestKey) }
    LaunchedEffect(requestKey) {
        if (previousRequestKey != requestKey) { listState.scrollToItem(0); previousRequestKey = requestKey }
    }
    val selection = remember(ReferentialKey(snapshot), selected) { snapshot.files.filter { it.name in selected } }
    val canAct = selection.isNotEmpty() && !manager.isWriting
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(query, { query = it }, Modifier.weight(1f).focusRequester(requester), singleLine = true,
                placeholder = { Text("搜索文件名称或路径") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = ""; requester.requestFocus() }) { Icon(Icons.Outlined.Close, "清空搜索") } },
                shape = RoundedCornerShape(28.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
            TextButton(::close) { Text(if (selecting) "完成" else "取消") }
        }
        val tabs = listOf<String?>(null) + listOf(FileManagerCategory.IMAGE, FileManagerCategory.VIDEO, FileManagerCategory.DOCUMENT,
            FileManagerCategory.AUDIO, FileManagerCategory.PACKAGE, FileManagerCategory.ARCHIVE).map { it.name }
        PrimaryScrollableTabRow(tabs.indexOf(type).coerceAtLeast(0), edgePadding = 16.dp, divider = {}) {
            tabs.forEach { value -> Tab(type == value, { type = value; focus.clearFocus() }, text = {
                Text(value?.let { FileManagerCategory.valueOf(it).label } ?: "全部", maxLines = 1)
            }) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ sortDraft = sort; descendingDraft = descending; sortOpen = true; focus.clearFocus() }) {
                Text(when (sort) { FileManagerSortMode.NAME -> "名称排序"; FileManagerSortMode.SIZE -> "大小排序"; FileManagerSortMode.MODIFIED -> "时间排序"; else -> "格式排序" })
                Icon(if (descending) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward, if (descending) "降序" else "升序", Modifier.size(18.dp))
            }
            TextButton({ filterOpen = true; focus.clearFocus() }) { Text(if (filter.active) "筛选 · 已启用" else "筛选"); Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp)) }
            Spacer(Modifier.weight(1f))
            IconButton(catalog::refresh, enabled = !catalog.loading && !manager.isWriting) {
                Icon(Icons.Outlined.Refresh, "刷新文件索引")
            }
            IconButton({ selecting = !selecting; selected = emptySet(); focus.clearFocus() }, enabled = files.isNotEmpty()) {
                Icon(if (selecting) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, if (selecting) "退出多选" else "选择文件")
            }
        }
        Text(when { catalog.loading -> "正在扫描内部存储…"; results == null -> "正在查找…"
            selecting -> "已选择 ${selected.size} 项"
            else -> "找到 ${files.size} 项文件" }, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (catalog.loading || results == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("内部存储 · 按名称或路径搜索", Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        catalog.error?.let { message -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(catalog::refresh) { Text("重试") }; TextButton(onSettings) { Text("权限设置") }
        } }
        if (snapshot.unreadableCount > 0) Text("${snapshot.unreadableCount} 个位置无法读取，结果可能不完整。",
            Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (selecting) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ selected = files.mapTo(linkedSetOf()) { it.name } }) { Text("全选") }
            TextButton({ selected = emptySet() }) { Text("全不选") }
            TextButton({ manager.shareIndexedFiles(selection, acrossCategories = true) }, enabled = canAct) { Text("分享") }
            TextButton({ manager.beginCategoryAction(selection, FileManagerActionKind.DELETE, acrossCategories = true) }, enabled = canAct) { Text("删除") }
        }
        if (results != null && files.isEmpty() && !catalog.loading && catalog.error == null) Column(Modifier.fillMaxWidth().weight(1f).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.SearchOff, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
            Text("未找到文件", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            Text("试试更短的关键词，或切换类型、清除筛选。", style = MaterialTheme.typography.bodyMedium)
            if (filter.active) TextButton({ filterDraft = FileManagerFilterDraft(); filter = FileManagerFilter() }) { Text("清除筛选") }
        } else LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(bottom = 20.dp)) {
            items(files, key = { it.name }) { file ->
                Row(Modifier.fillMaxWidth().combinedClickable(enabled = !manager.isWriting,
                    onClick = { focus.clearFocus(); if (selecting) selected = if (file.name in selected) selected - file.name else selected + file.name
                        else manager.openIndexedFile(file, acrossCategories = true) },
                    onLongClick = { focus.clearFocus(); selecting = true; selected = selected + file.name }).padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) Checkbox(file.name in selected, { checked -> selected = if (checked) selected + file.name else selected - file.name })
                    else FileSearchThumbnail(file)
                    Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text("${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(file.lastModified))} · ${android.text.format.Formatter.formatFileSize(context, file.size)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(file.name.substringBeforeLast('/', "内部存储"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!selecting) IconButton({ focus.clearFocus(); onLocation(File(file.fullPath ?: "${snapshot.root}/${file.name}").parent ?: snapshot.root, null) }) {
                        Icon(Icons.Outlined.FolderOpen, "打开${file.displayName}所在目录", Modifier.size(21.dp))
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

@Composable
private fun FileSearchThumbnail(file: FileItem) {
    val kind = FileManagerCategory.from(file)
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Icon(getFileIcon(file), null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
        if (kind == FileManagerCategory.IMAGE || kind == FileManagerCategory.VIDEO) {
            val context = LocalContext.current
            coil.compose.AsyncImage(model = coil.request.ImageRequest.Builder(context).data(File(requireNotNull(file.fullPath)))
                .memoryCacheKey("${file.fullPath}:${file.lastModified}:${file.size}").size(120).build(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
    }
}
