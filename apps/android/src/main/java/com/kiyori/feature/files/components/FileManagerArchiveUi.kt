package com.kiyori.feature.files.components

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.kiyori.data.preferences.ArchivePasswordRecord
import com.kiyori.data.preferences.ArchivePasswordVault
import com.kiyori.feature.files.CategoryDestinationPicker
import com.kiyori.feature.files.models.FileManagerActionState
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.fileManagerIsLocal
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.feature.files.utils.formatFileSize
import com.kiyori.runtime.tools.builtin.standard.ManagedArchiveEntry
import kotlinx.coroutines.*

@Composable
internal fun ArchivePasswordField(value: String, onChange: (String) -> Unit, enabled: Boolean = true,
    label: String = "密码（留空自动匹配密码箱）") {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, enabled = enabled,
        singleLine = true, visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
        trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            if (visible) "隐藏密码" else "显示密码") } })
}

@Composable
internal fun ArchiveCheck(value: Boolean, label: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value, enabled = enabled, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(value, null, enabled = enabled); Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerArchiveActionOptions(manager: FileManagerViewModel, state: FileManagerActionState) {
    var picker by remember(state.id) { mutableStateOf(false) }
    val enabled = !state.running && !state.unknown && state.results.isEmpty()
    val destination = state.archiveDestination ?: state.location
    val other = manager.otherArchiveLocation()
    val compatible = fileManagerIsLocal(other.environment) || other.environment == "linux"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FileManagerLocationCard("保存到", destination)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ manager.updateArchiveAction(destination = state.location) }, enabled = enabled) { Text("源目录") }
            OutlinedButton({ manager.updateArchiveAction(destination = other) }, enabled = enabled && compatible) { Text("另一窗口路径") }
            OutlinedButton({ picker = true }, enabled = enabled) { Text("选择手机路径") }
        }
        if (state.kind == FileManagerActionKind.EXTRACT) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(state.archiveIntoDirectory, { manager.updateArchiveAction(intoDirectory = true) }, enabled = enabled, label = { Text("解压到当前目录") })
                FilterChip(!state.archiveIntoDirectory, { manager.updateArchiveAction(intoDirectory = false) }, enabled = enabled, label = { Text("解压到文件夹") })
            }
            Text(if (state.archiveIntoDirectory) "直接放入上方目标目录；遇到同名项目整包停止，不合并或覆盖。" else "在上方目标目录中创建新文件夹，保留压缩包目录结构。",
                style = MaterialTheme.typography.bodySmall)
            ArchiveCheck(state.archiveDeleteSource, "解压后删除源文件（移至回收站）", enabled) { manager.updateArchiveAction(deleteSource = it) }
        }
        ArchivePasswordField(state.archivePassword, { manager.updateArchiveAction(password = it) }, enabled,
            if (state.kind == FileManagerActionKind.ZIP) "设置 ZIP 密码（留空不加密）" else "密码（留空自动匹配密码箱）")
        if (state.kind == FileManagerActionKind.ZIP && state.archivePassword.isNotEmpty()) {
            ArchivePasswordField(state.archivePasswordConfirmation, { manager.updateArchiveAction(confirmation = it) }, enabled, "确认 ZIP 密码")
            if (state.archivePassword != state.archivePasswordConfirmation) Text("两次输入的密码需一致", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (state.archivePassword.isNotEmpty())
            ArchiveCheck(state.archiveRememberPassword, "成功后保存到密码管理箱", enabled) { manager.updateArchiveAction(remember = it) }
        Text(if (state.kind == FileManagerActionKind.ZIP) "支持 ZIP；密码保护使用 AES-256。请妥善保存密码。" else
            "自动尝试符合文件名条件的已有密码。格式、加密方式或分卷不受支持时会明确提示。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton({ manager.archiveSession.vaultVisible = true }, enabled = enabled) { Text("管理已有密码") }
    }
    if (picker) CategoryDestinationPicker("/", false, { picker = false }, title = "选择归档保存路径",
        onChoose = { manager.updateArchiveAction(destination = FileManagerLocation(it, null)); picker = false },
        initialPath = if (fileManagerIsLocal(destination.environment)) destination.path else manager.initialPath)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileManagerArchiveHost(manager: FileManagerViewModel) {
    val session = manager.archiveSession
    val s = session.state
    if (s != null) Dialog(onDismissRequest = session::close, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnBackPress = false, decorFitsSystemWindows = false, securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
        BackHandler { session.back() }
        Surface(Modifier.fillMaxSize()) {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing, topBar = {
                TopAppBar(title = { Column { Text(s.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text("压缩包 · 只读浏览", style = MaterialTheme.typography.labelSmall) } }, navigationIcon = {
                    IconButton(onClick = session::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回上一级或关闭压缩包") }
                }, actions = { IconButton(onClick = session::close) { Icon(Icons.Rounded.Close, "关闭压缩包") } })
            }, bottomBar = {
                Surface(shadowElevation = 2.dp) { Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ session.vaultVisible = true }, Modifier.weight(1f)) { Text("密码管理箱") }
                    Button(manager::extractBrowsingArchive, Modifier.weight(1f), enabled = !s.loading && s.fingerprint != null) { Text("解压…") }
                } }
            }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Text(s.directory.ifEmpty { "压缩包根目录" }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(s.query, session::query, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        label = { Text("搜索当前目录") }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) })
                    if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    s.error?.let { error ->
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                            if (s.needsPassword) {
                                ArchivePasswordField(s.password, session::password)
                                ArchiveCheck(s.rememberPassword, "打开文件或解压成功后保存密码") { session.remember(it) }
                            }
                            OutlinedButton(session::load, enabled = !s.loading) { Text("重新读取") }
                        }
                    }
                    val rows = remember(s.entries, s.directory, s.query) { archiveDirectoryRows(s.entries, s.directory, s.query) }
                    if (rows.isEmpty() && !s.loading && s.error == null) Text("此目录没有匹配的项目", Modifier.padding(24.dp))
                    LazyColumn(Modifier.weight(1f)) {
                        if (s.directory.isNotEmpty()) item { ListItem(headlineContent = { Text("..") },
                            supportingContent = { Text("返回上一级") }, leadingContent = { Icon(Icons.Rounded.FolderOpen, null) },
                            modifier = Modifier.clickable(enabled = !s.loading) { session.enter(s.directory.substringBeforeLast('/', "")) }) }
                        items(rows, key = { it.name }) { entry ->
                            ListItem(headlineContent = { Text(entry.name.substringAfterLast('/')) },
                                supportingContent = { Text(if (entry.directory) "文件夹" else formatFileSize(entry.size) + if (entry.encrypted) " · 已加密" else "") },
                                leadingContent = { Icon(if (entry.directory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile, null,
                                    tint = if (entry.directory) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary) },
                                modifier = Modifier.clickable(enabled = !s.loading) { session.openEntry(entry) })
                        }
                    }
                    Text("打开文件使用临时副本，重启时清理。保留修改请先另存到自选目录，原压缩包不会改变。", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (session.vaultVisible) ArchivePasswordVaultDialog { session.vaultVisible = false }
}

internal fun archiveDirectoryRows(entries: List<ManagedArchiveEntry>, directory: String, query: String): List<ManagedArchiveEntry> {
    val prefix = if (directory.isEmpty()) "" else "$directory/"
    val result = linkedMapOf<String, ManagedArchiveEntry>()
    entries.forEach { entry ->
        if (entry.name.startsWith(prefix)) {
            val relative = entry.name.removePrefix(prefix)
            if (relative.isNotEmpty()) {
                val child = relative.substringBefore('/')
                val name = prefix + child
                result.putIfAbsent(name, if ('/' in relative) ManagedArchiveEntry(name, true, 0) else entry)
            }
        }
    }
    return result.values.filter { it.name.substringAfterLast('/').contains(query, true) }
        .sortedWith(compareByDescending<ManagedArchiveEntry> { it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchivePasswordVaultDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val vault = remember { ArchivePasswordVault(context) }
    val scope = rememberCoroutineScope()
    var records by remember { mutableStateOf<List<ArchivePasswordRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<ArchivePasswordRecord?>(null) }
    var deleting by remember { mutableStateOf<ArchivePasswordRecord?>(null) }
    var query by remember { mutableStateOf("") }
    fun refresh() { scope.launch {
        loading = true; error = null
        try { records = withContext(Dispatchers.IO) { vault.read() } }
        catch (failure: Exception) { error = "密码箱无法解密或读取，原记录已保留。请检查设备密钥与存储。" }
        finally { loading = false }
    } }
    LaunchedEffect(Unit) { refresh() }
    Dialog(onDismissRequest = { if (!loading) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // 密码管理属于敏感界面，禁止系统截图和最近任务缩略图暴露内容。
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) { window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) } }
        Surface(Modifier.fillMaxSize()) {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing, topBar = {
                TopAppBar(title = { Text("密码管理箱") }, navigationIcon = { IconButton(onClick = { if (!loading) onDismiss() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "关闭密码管理箱") } }, actions = {
                    IconButton(onClick = { editing = ArchivePasswordRecord(label = "", password = "") }, enabled = !loading && error == null) { Icon(Icons.Rounded.Add, "添加压缩包密码") }
                })
            }) { padding -> Column(Modifier.fillMaxSize().padding(padding)) {
                Text("密码仅在本设备加密保存，不进入备份；卸载或清除数据会丢失。匹配条件为空时用于所有压缩包。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("搜索名称或匹配条件") }, singleLine = true)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error); TextButton(::refresh) { Text("重新读取") } }
                if (!loading && error == null && records.isEmpty()) Text("尚未保存密码，点击右上角添加。", Modifier.padding(24.dp))
                LazyColumn { items(records.filter { it.label.contains(query, true) || it.match.contains(query, true) }, key = { it.id }) { record ->
                    ListItem(headlineContent = { Text(record.label) }, supportingContent = { Text("•••••••• · ${record.match.ifBlank { "所有压缩包" }}") },
                        modifier = Modifier.clickable(enabled = !loading) { editing = record }, leadingContent = { Icon(Icons.Rounded.Key, null) },
                        trailingContent = { IconButton(onClick = { deleting = record }, enabled = !loading) { Icon(Icons.Rounded.DeleteOutline, "删除${record.label}") } })
                } }
            } }
        }
        editing?.let { record -> ArchivePasswordEditor(record, loading, error, { editing = null }) { updated ->
            if (loading) return@ArchivePasswordEditor
            loading = true
            scope.launch {
                try { withContext(Dispatchers.IO) { vault.save(updated) }; records = withContext(Dispatchers.IO) { vault.read() }; editing = null; error = null }
                catch (failure: Exception) { error = "保存失败，原记录未覆盖；请检查密码箱与设备存储" }
                finally { loading = false }
            }
        } }
        deleting?.let { record -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除已保存密码？") },
            text = { Text("删除“${record.label}”后，该密码不再自动参与匹配，压缩包文件不会改变。") },
            confirmButton = { TextButton(onClick = { deleting = null; loading = true; scope.launch {
                try { withContext(Dispatchers.IO) { vault.delete(record.id) }; records = withContext(Dispatchers.IO) { vault.read() } }
                catch (failure: Exception) { error = "删除密码失败，原记录已保留" }
                finally { loading = false }
            } }) { Text("删除密码") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
    }
}

@Composable
private fun ArchivePasswordEditor(record: ArchivePasswordRecord, submitted: Boolean, error: String?, onDismiss: () -> Unit, onSave: (ArchivePasswordRecord) -> Unit) {
    var label by remember(record.id) { mutableStateOf(record.label) }
    var password by remember(record.id) { mutableStateOf(record.password) }
    var match by remember(record.id) { mutableStateOf(record.match) }
    AlertDialog(onDismissRequest = { if (!submitted) onDismiss() }, title = { Text(if (record.label.isEmpty()) "添加密码" else "编辑密码") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(label, { label = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true, enabled = !submitted)
            ArchivePasswordField(password, { password = it.take(1024) }, !submitted, "压缩包密码")
            OutlinedTextField(match, { match = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("文件名包含（可选）") }, enabled = !submitted,
                supportingText = { Text("留空匹配所有压缩包；填写后只尝试文件名包含此文字的包。") })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { Button(onClick = { onSave(record.copy(label = label.trim(), password = password, match = match.trim())) },
            enabled = !submitted && label.isNotBlank() && password.isNotEmpty()) { Text(if (submitted) "保存中" else "保存") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !submitted) { Text("取消") } })
}
