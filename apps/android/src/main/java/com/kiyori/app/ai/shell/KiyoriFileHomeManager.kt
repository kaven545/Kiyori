package com.kiyori.app.ai.shell

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.FileManagerHomeLayout
import com.ai.assistance.operit.data.preferences.FileManagerHomeShortcut
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.clearHomeGroupColors
import com.ai.assistance.operit.data.preferences.homeItemColor
import com.ai.assistance.operit.data.preferences.homeLayout
import com.ai.assistance.operit.data.preferences.withHomeItemColor
import com.ai.assistance.operit.data.preferences.withHomeLayout
import com.kiyori.data.preferences.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun KiyoriFileHomeManager(group: String, entries: List<KiyoriFileHomeEntry>, preferences: FileManagerPreferences,
    settings: FileManagerSettings, onBack: () -> Unit, onOpen: (KiyoriFileHomeEntry) -> Unit,
    storageExtras: @Composable () -> Unit) {
    val title = when (group) {
        "types" -> "文件类型"
        "quick" -> "快捷访问"
        "ai_projects" -> "AI 项目"
        else -> "存储位置"
    }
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
    var coloringEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    var reset by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val veilAlpha by remember(listState, density) {
        derivedStateOf {
            val veilPx = with(density) { 24.dp.toPx() }.coerceAtLeast(1f)
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / veilPx).coerceIn(0f, 1f)
        }
    }
    // A 类沉浸晨雾管理页：透明顶栏直接融入连续晨雾画布，滚动时渐显羽化遮罩，消除白顶硬切蓝底。
    com.kiyori.ui.components.KiyoriCompactTopBar(
        title = title,
        onBack = onBack,
        backContentDescription = "返回文件管理",
        backEnabled = !dragging,
        encapsulateActions = false,
        scrollVeilAlpha = veilAlpha,
        actions = {
            com.kiyori.ui.components.KiyoriTopBarActionPill(
                label = "重置",
                onClick = { reset = true },
                enabled = !dragging,
            )
        },
    )
    LazyColumn(state = listState, modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item("hint") { Text(if (group == "storage" || group == "ai_projects") "长按条目拖动排序，切换开关控制是否在首页显示，松手自动保存。"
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
                        FileHomeEntryIcon(entry, customColorName = settings.homeItemColor(group, entry.id))
                        Column(Modifier.weight(1f).padding(start = 8.dp, end = 4.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val subtitle = entry.shortcut?.target ?: entry.detail.takeIf { group == "ai_projects" && it.isNotBlank() }
                            subtitle?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    Switch(entry.id !in layout.hidden, { show -> preferences.update { current ->
                        current.withHomeLayout(group) { it.copy(hidden = if (show) it.hidden - entry.id else it.hidden + entry.id) }
                    } }, enabled = !dragging, modifier = Modifier.semantics { contentDescription = "在首页显示${entry.title}" })
                    Box {
                        IconButton({ menu = true }, enabled = !dragging) { Icon(Icons.Outlined.MoreVert, "${entry.title}的更多操作", Modifier.size(20.dp)) }
                        KiyoriPopupMenu(menu, { menu = false }) {
                            KiyoriMenuItem(text = { Text("向前移动") }, leadingIcon = { Icon(Icons.Outlined.ArrowUpward, null) },
                                enabled = index > 0, onClick = {
                                    menu = false
                                    preferences.update { it.withHomeLayout(group) { value -> value.move(ids, entry.id, -1) } }
                                })
                            KiyoriMenuItem(text = { Text("向后移动") }, leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null) },
                                enabled = index < ordered.lastIndex, onClick = {
                                    menu = false
                                    preferences.update { it.withHomeLayout(group) { value -> value.move(ids, entry.id, 1) } }
                                })
                            if (entry.shortcut?.application != true) {
                                KiyoriMenuItem(
                                    text = { Text("设置图标颜色") },
                                    leadingIcon = { Icon(Icons.Outlined.Palette, null) },
                                    onClick = {
                                        menu = false
                                        coloringEntryId = entry.id
                                    },
                                )
                            }
                            settings.homeShortcuts.firstOrNull { group == "quick" && it.id == entry.id }?.let { custom ->
                                HorizontalDivider()
                                KiyoriMenuItem(text = { Text("编辑") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    onClick = { menu = false; editing = custom })
                                KiyoriMenuItem(text = { Text("移除快捷入口", color = MaterialTheme.colorScheme.error) },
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
        { addApps = false }) { shortcut -> addApps = false; editing = shortcut }
    if (addFolder || editing != null) FileHomeShortcutEditor(editing, entries.mapNotNull { it.shortcut },
        { addFolder = false; editing = null }) { shortcut ->
        preferences.update { current -> current.copy(homeShortcuts =
            if (current.homeShortcuts.any { it.id == shortcut.id }) current.homeShortcuts.map { if (it.id == shortcut.id) shortcut else it }
            else current.homeShortcuts + shortcut) }
        addFolder = false; editing = null
    }
    removing?.let { shortcut -> KiyoriAlertDialog(onDismissRequest = { removing = null }, title = { Text("移除快捷入口？") },
        text = { Text("仅移除“${shortcut.title}”的快捷入口，不删除文件或卸载应用。") },
        confirmButton = { TextButton({ preferences.update { current -> current.copy(homeShortcuts = current.homeShortcuts.filterNot { it.id == shortcut.id })
            .withHomeLayout(group) { it.copy(order = it.order - shortcut.id, hidden = it.hidden - shortcut.id) }
            .withHomeItemColor(group, shortcut.id, null) }; removing = null }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("移除") } },
        dismissButton = { TextButton({ removing = null }) { Text("取消") } }) }
    coloringEntryId?.let { id ->
        val entry = entries.firstOrNull { it.id == id }
        if (entry == null) {
            coloringEntryId = null
        } else {
            FileHomeColorPickerDrawer(
                entry = entry,
                selectedColorName = settings.homeItemColor(group, entry.id),
                onSelectColor = { paletteName ->
                    preferences.update { it.withHomeItemColor(group, entry.id, paletteName) }
                },
                onDismiss = { coloringEntryId = null },
            )
        }
    }
    if (reset) KiyoriAlertDialog(onDismissRequest = { reset = false }, title = { Text("重置${title}布局？") },
        text = { Text("恢复默认排列、图标颜色并显示全部入口，保留已添加的应用和目录。") },
        confirmButton = { TextButton({ preferences.update { it.withHomeLayout(group) { FileManagerHomeLayout() }.clearHomeGroupColors(group) }; reset = false }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("重置") } },
        dismissButton = { TextButton({ reset = false }) { Text("取消") } })
}

@Composable
internal fun FileHomeShortcutEditor(initial: FileManagerHomeShortcut?, existing: List<FileManagerHomeShortcut>,
    onDismiss: () -> Unit, onSave: (FileManagerHomeShortcut) -> Unit) {
    val context = LocalContext.current
    val root = remember { android.os.Environment.getExternalStorageDirectory().absolutePath }
    val application = initial?.application == true
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var path by rememberSaveable(initial?.id) { mutableStateOf(
        if (application) initial.directories.joinToString("\n") else initial?.target.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var discovering by remember { mutableStateOf(false) }
    var pickDirectory by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(initial?.id) {
        if (!application || path.isNotBlank()) return@LaunchedEffect
        discovering = true
        try {
            val found = discoverFileApplicationDirectories(context, root, initial.target)
            if (path.isBlank()) path = found.joinToString("\n")
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            com.kiyori.platform.util.AppLogger.e("FileHomeShortcutEditor", "查找应用保存目录失败", failure)
            error = "未能查找保存目录，请手动选择。"
        } finally { discovering = false }
    }
    if (pickDirectory) com.kiyori.feature.files.CategoryDestinationPicker(
        root, false, { pickDirectory = false }, title = "选择文件保存目录", confirmLabel = "使用此目录", onChoose = { selected ->
            path = if (application) (path.lines().filter(String::isNotBlank) + selected).distinct().joinToString("\n") else selected
            error = null; pickDirectory = false
        })
    else KiyoriAlertDialog(onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (application) "应用文件目录" else if (initial == null) "添加目录" else "编辑快捷入口") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            KiyoriOutlinedTextField(title, { title = it; error = null }, label = { Text("名称") }, singleLine = true, enabled = !saving)
            if (application) Text("应用：${initial.target}", style = MaterialTheme.typography.bodySmall)
            if (discovering) LinearProgressIndicator(Modifier.fillMaxWidth())
            KiyoriOutlinedTextField(path, { path = it; error = null }, label = { Text(if (application) "保存目录（每行一个）" else "绝对目录路径") },
                placeholder = { Text("/storage/emulated/0/Download") }, enabled = !saving && !discovering,
                minLines = if (application) 2 else 1, maxLines = 5)
            TextButton({ pickDirectory = true }, enabled = !saving && !discovering) {
                KiyoriFolderIcon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(if (application) "选择并添加保存目录" else "选择目录")
            }
            Text(if (application) "请确认这些目录属于此应用。快捷入口汇总其中所有格式的文件，不会启动应用。共享目录可能包含其他应用的文件；系统限制的私有目录无法读取。"
                else "索引此目录及子文件夹的全部文件；目录须位于内部存储且可读取，不会自动创建。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(enabled = !saving && !discovering && title.isNotBlank() && path.isNotBlank(), onClick = {
            saving = true
            scope.launch {
                try {
                    require(title.trim().length <= 40 && title.none { it.isISOControl() }) { "名称最多 40 个字符，不能含控制字符" }
                    val directories = withContext(Dispatchers.IO) {
                        validateFileShortcutDirectories(root, if (application) path.lines().map(String::trim).filter(String::isNotEmpty) else listOf(path.trim()))
                    }
                    val target = if (application) initial.target else directories.single()
                    require(existing.none { it.id != initial?.id && it.application == application && it.target.trimEnd('/') == target.trimEnd('/') }) { "此目标已在快捷访问中" }
                    onSave(FileManagerHomeShortcut(initial?.id ?: UUID.randomUUID().toString(), title.trim(), target, application,
                        if (application) directories else emptyList()))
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
        } catch (failure: Exception) {
            com.kiyori.platform.util.AppLogger.e("FileHomeApplicationPicker", "无法读取应用列表", failure)
            error = "无法读取应用列表，请关闭后重试。"
        }
    }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("添加应用文件") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            KiyoriSearchField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = "搜索应用名称或包名")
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
