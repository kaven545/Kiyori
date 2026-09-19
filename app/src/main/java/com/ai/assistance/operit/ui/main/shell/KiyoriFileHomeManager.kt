package com.ai.assistance.operit.ui.main.shell

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.*
import com.kiyori.design.theme.KiyoriSemanticTone
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriFileHomeManager(group: String, entries: List<KiyoriFileHomeEntry>, preferences: FileManagerPreferences,
    settings: FileManagerSettings, onBack: () -> Unit, onOpen: (KiyoriFileHomeEntry) -> Unit,
    storageExtras: @Composable () -> Unit) {
    val title = when (group) { "types" -> "文件类型"; "quick" -> "快捷访问"; else -> "存储位置" }
    val layout = settings.homeLayout(group)
    val ids = entries.map { it.id }
    val ordered = layout.ordered(ids).map { id -> entries.first { it.id == id } }
    var addApps by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var addFolder by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var reset by remember { mutableStateOf(false) }
    TopAppBar(title = { Text(title) }, windowInsets = WindowInsets(0, 0, 0, 0),
        navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回文件管理") } },
        actions = { TextButton({ reset = true }) { Text("重置布局") } })
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(if (group == "storage") "设置首页入口的显示和顺序，不影响侧栏或实际文件。"
            else "首页按顺序显示前 8 个已开启入口。可关闭暂时不用的项目，或用箭头调整顺序。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (group == "quick") item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton({ addApps = true }, Modifier.weight(1f)) { Icon(Icons.Outlined.Add, null); Text("添加应用") }
            OutlinedButton({ addFolder = true }, Modifier.weight(1f)) { Text("添加目录") }
        } }
        items(ordered, key = { it.id }) { entry ->
            KiyoriSettingsGroupCard {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FileHomeEntryIcon(entry)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp).clickable { onOpen(entry) }) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        Text(entry.shortcut?.target ?: "点击打开", maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(entry.id !in layout.hidden, { show -> preferences.update { current ->
                        current.withHomeLayout(group) { it.copy(hidden = if (show) it.hidden - entry.id else it.hidden + entry.id) }
                    } })
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val index = ordered.indexOf(entry)
                    Text("${index + 1}", Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.labelMedium)
                    val custom = settings.homeShortcuts.firstOrNull { it.id == entry.id }
                    if (custom != null) {
                        IconButton({ editing = custom }) { Icon(Icons.Outlined.Edit, "编辑${entry.title}") }
                        IconButton({ removing = custom }) { Icon(Icons.Outlined.DeleteOutline, "移除${entry.title}") }
                    }
                    IconButton({ preferences.update { it.withHomeLayout(group) { value -> value.move(ids, entry.id, -1) } } }, enabled = index > 0) {
                        Icon(Icons.Outlined.ArrowUpward, "向前移动${entry.title}")
                    }
                    IconButton({ preferences.update { it.withHomeLayout(group) { value -> value.move(ids, entry.id, 1) } } }, enabled = index < ordered.lastIndex) {
                        Icon(Icons.Outlined.ArrowDownward, "向后移动${entry.title}")
                    }
                }
            }
        }
        if (group == "storage") item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { storageExtras() } }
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
