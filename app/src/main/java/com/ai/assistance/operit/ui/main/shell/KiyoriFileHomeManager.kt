package com.ai.assistance.operit.ui.main.shell

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriFolderIcon
import com.ai.assistance.operit.data.preferences.*
import com.kiyori.design.theme.KiyoriSemanticTone
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

@Composable
internal fun KiyoriFileHomeManager(group: String, entries: List<KiyoriFileHomeEntry>, preferences: FileManagerPreferences,
    settings: FileManagerSettings, onBack: () -> Unit, onOpen: (KiyoriFileHomeEntry) -> Unit,
    storageExtras: @Composable () -> Unit) {
    val title = when (group) { "types" -> "文件类型"; "quick" -> "快捷访问"; else -> "存储位置" }
    val layout = settings.homeLayout(group)
    val ids = entries.map { it.id }
    var draft by remember { mutableStateOf<FileManagerHomeLayout?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val latestIds by rememberUpdatedState(ids)
    val latestLayout by rememberUpdatedState(layout)
    val ordered = (draft ?: layout).ordered(ids).map { id -> entries.first { it.id == id } }
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val current = draft ?: latestLayout
        val moved = current.moveTo(latestIds, from.key as? String ?: return@rememberReorderableLazyListState,
            to.key as? String ?: return@rememberReorderableLazyListState)
        if (moved != current) {
            draft = moved
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    var addApps by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var addFolder by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var reset by remember { mutableStateOf(false) }
    // 白色/深色表面先绘制，安全区再进入内容，状态栏与 48dp 紧凑顶栏形成完整背景。
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, enabled = !dragging) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回文件管理") }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            TextButton({ reset = true }, Modifier.padding(end = 4.dp), enabled = !dragging) { Text("重置", style = MaterialTheme.typography.labelLarge) }
        }
    }
    LazyColumn(state = listState, modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item("hint") { Text(if (group == "storage") "长按条目拖动排序，松手自动保存。"
            else "长按条目拖动排序；首页显示前 8 个已开启入口。",
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (group == "quick") item("add") { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ addApps = true }, Modifier.weight(1f), enabled = !dragging) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("添加应用") }
            TextButton({ addFolder = true }, Modifier.weight(1f), enabled = !dragging) { KiyoriFolderIcon(Icons.Outlined.CreateNewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("添加目录") }
        } }
        itemsIndexed(ordered, key = { _, entry -> entry.id }) { index, entry ->
            var menu by remember { mutableStateOf(false) }
            ReorderableItem(reorderState, key = entry.id) { isDragging ->
                Surface(shape = MaterialTheme.shapes.medium,
                    color = if (isDragging) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    shadowElevation = if (isDragging) 4.dp else 0.dp) {
                Row(Modifier.fillMaxWidth().longPressDraggableHandle(enabled = ordered.size > 1,
                    onDragStarted = {
                        draft = latestLayout
                        dragging = true
                        menu = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }, onDragStopped = {
                        // 移动过程中只更新展示草稿，松手仅保存一次，避免持续写 SharedPreferences。
                        draft?.let { value -> preferences.update { current ->
                            current.withHomeLayout(group) { it.withOrder(latestIds, value.order) }
                        } }
                        draft = null
                        dragging = false
                    }).semantics { stateDescription = "第 ${index + 1} 项，共 ${ordered.size} 项，长按拖动排序" }
                    .padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(enabled = !dragging, role = Role.Button, onClickLabel = "打开${entry.title}") { onOpen(entry) }
                        .heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FileHomeEntryIcon(entry)
                        Column(Modifier.weight(1f).padding(start = 8.dp, end = 4.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            entry.shortcut?.let { Text(it.target, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    Switch(entry.id !in layout.hidden, { show -> preferences.update { current ->
                        current.withHomeLayout(group) { it.copy(hidden = if (show) it.hidden - entry.id else it.hidden + entry.id) }
                    } }, enabled = !dragging, modifier = Modifier.semantics { contentDescription = "在首页显示${entry.title}" })
                    Box {
                        IconButton({ menu = true }, enabled = !dragging) { Icon(Icons.Outlined.MoreVert, "${entry.title}的更多操作", Modifier.size(20.dp)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("向前移动") }, leadingIcon = { Icon(Icons.Outlined.ArrowUpward, null) },
                                enabled = index > 0, onClick = {
                                    menu = false
                                    preferences.update { it.withHomeLayout(group) { value -> value.move(ids, entry.id, -1) } }
                                })
                            DropdownMenuItem(text = { Text("向后移动") }, leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null) },
                                enabled = index < ordered.lastIndex, onClick = {
                                    menu = false
                                    preferences.update { it.withHomeLayout(group) { value -> value.move(ids, entry.id, 1) } }
                                })
                            settings.homeShortcuts.firstOrNull { group == "quick" && it.id == entry.id }?.let { custom ->
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("编辑") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    onClick = { menu = false; editing = custom })
                                DropdownMenuItem(text = { Text("移除快捷入口", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = { menu = false; removing = custom })
                            }
                        }
                    }
                }
                }
            }
        }
        if (group == "storage") item { Column(Modifier.padding(top = 4.dp)) { storageExtras() } }
    }
    if (addApps) FileHomeApplicationPicker(entries.mapNotNull { it.shortcut?.takeIf { it.application }?.target }.toSet(),
        { addApps = false }) { shortcut -> preferences.update { current ->
            if (current.homeShortcuts.any { it.application && it.target == shortcut.target }) current
            else current.copy(homeShortcuts = current.homeShortcuts + shortcut)
        } }
    if (addFolder || editing != null) FileHomeShortcutEditor(editing, entries.mapNotNull { it.shortcut },
        { addFolder = false; editing = null }) { shortcut ->
        preferences.update { current -> current.copy(homeShortcuts =
            if (current.homeShortcuts.any { it.id == shortcut.id }) current.homeShortcuts.map { if (it.id == shortcut.id) shortcut else it }
            else current.homeShortcuts + shortcut) }
        addFolder = false; editing = null
    }
    removing?.let { shortcut -> AlertDialog(onDismissRequest = { removing = null }, title = { Text("移除快捷入口？") },
        text = { Text("仅移除“${shortcut.title}”的快捷入口，不删除文件或卸载应用。") },
        confirmButton = { TextButton({ preferences.update { current -> current.copy(homeShortcuts = current.homeShortcuts.filterNot { it.id == shortcut.id })
            .withHomeLayout(group) { it.copy(order = it.order - shortcut.id, hidden = it.hidden - shortcut.id) } }; removing = null }) { Text("移除") } },
        dismissButton = { TextButton({ removing = null }) { Text("取消") } }) }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("重置${title}布局？") },
        text = { Text("恢复默认排列并显示全部入口，保留已添加的应用和目录。") },
        confirmButton = { TextButton({ preferences.update { it.withHomeLayout(group) { FileManagerHomeLayout() } }; reset = false }) { Text("重置") } },
        dismissButton = { TextButton({ reset = false }) { Text("取消") } })
}

@Composable
private fun FileHomeShortcutEditor(initial: FileManagerHomeShortcut?, existing: List<FileManagerHomeShortcut>,
    onDismiss: () -> Unit, onSave: (FileManagerHomeShortcut) -> Unit) {
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var path by rememberSaveable(initial?.id) { mutableStateOf(initial?.target.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val application = initial?.application == true
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text(if (initial == null) "添加目录" else "编辑快捷入口") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it; error = null }, label = { Text("名称") }, singleLine = true, enabled = !saving)
            if (!application) OutlinedTextField(path, { path = it; error = null }, label = { Text("绝对目录路径") },
                placeholder = { Text("/storage/emulated/0/Download") }, enabled = !saving)
            Text(if (application) "应用：${initial.target}" else "目录须已存在且可读取；不会自动创建目录。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(enabled = !saving && title.isNotBlank() && path.isNotBlank(), onClick = {
            saving = true
            scope.launch {
                try {
                    require(title.trim().length <= 40 && title.none { it.isISOControl() }) { "名称最多 40 个字符，不能含控制字符" }
                    val target = if (application) path else withContext(Dispatchers.IO) {
                        require(validFileManagerStartPath(path.trim())) { "请输入绝对目录路径，不使用 . 或 .." }
                        val folder = File(path.trim())
                        check(folder.isDirectory && folder.canRead()) { "目录不存在或没有读取权限" }
                        folder.canonicalPath
                    }
                    require(existing.none { it.id != initial?.id && it.application == application && it.target.trimEnd('/') == target.trimEnd('/') }) { "此目标已在快捷访问中" }
                    onSave(FileManagerHomeShortcut(initial?.id ?: UUID.randomUUID().toString(), title.trim(), target, application))
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (failure: Exception) { error = failure.message ?: "无法保存入口"
                } finally { saving = false }
            }
        }) { Text(if (saving) "检查中…" else "保存") } }, dismissButton = { TextButton(onDismiss, enabled = !saving) { Text("取消") } })
}

@Composable
private fun FileHomeApplicationPicker(added: Set<String>, onDismiss: () -> Unit, onAdd: (FileManagerHomeShortcut) -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<FileManagerHomeShortcut>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            apps = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .filter { it.activityInfo.enabled && it.activityInfo.exported }
                    .map { FileManagerHomeShortcut("app:${it.activityInfo.packageName}", it.loadLabel(pm).toString(), it.activityInfo.packageName, true) }
                    .distinctBy { it.target }.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { error = "无法读取可启动应用，请关闭后重试。" }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("添加应用") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("搜索应用名称或包名") })
            when {
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                apps == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> {
                    val matches = apps.orEmpty().filter { it.title.contains(query.trim(), true) || it.target.contains(query.trim(), true) }
                    if (matches.isEmpty()) Text("未找到可添加的应用")
                    LazyColumn(Modifier.weight(1f, fill = false)) { items(matches, key = { it.target }) { app ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = app.target !in added) { onAdd(app) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            FileHomeEntryIcon(KiyoriFileHomeEntry(app.id, app.title, "", Icons.Outlined.Apps, KiyoriSemanticTone.BLUE, app))
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(app.title, style = MaterialTheme.typography.bodyMedium)
                                Text(app.target, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (app.target in added) Icon(Icons.Outlined.Check, "已添加") else Icon(Icons.Outlined.Add, "添加${app.title}")
                        }
                    } }
                }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text("完成") } })
}
