package com.ai.assistance.operit.ui.features.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsGroupSection
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsRow
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsRowKind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentSettingsScreen(workspace: DocumentWorkspace, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var clearHistory by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    val preferences = workspace.editorPreferences
    LaunchedEffect(workspace) { workspace.prepareSettings() }
    BackHandler(onBack = onBack)
    Column(modifier) {
        TopAppBar(title = { Text("文档工作台设置") }, windowInsets = WindowInsets(0, 0, 0, 0),
            navigationIcon = { DocumentIconButton("返回", Icons.AutoMirrored.Outlined.ArrowBack, onClick = onBack) })
        // 读取完成前不展示可写默认值；失败时保留原记录并明确呈现错误。
        if (!workspace.settingsReady) {
            if (workspace.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(workspace.error ?: "正在读取文档设置…", Modifier.padding(20.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { KiyoriSettingsGroupSection("阅读显示", "调整文本与结构化阅读；办公文档保留原版排版") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text("正文字号 · ${workspace.fontSize.toInt()}", style = MaterialTheme.typography.titleSmall)
                    Slider(workspace.fontSize, { workspace.setReadingPreferences(size = it) }, valueRange = 14f..30f, steps = 15)
                    Text("行距 · ${"%.2f".format(preferences.lineSpacing)}", style = MaterialTheme.typography.titleSmall)
                    Slider(preferences.lineSpacing, { workspace.updateEditorPreferences(preferences.copy(lineSpacing = it)) }, valueRange = 1.2f..2.2f, steps = 9)
                    Text("正文最大宽度 · ${preferences.readingWidth}", style = MaterialTheme.typography.titleSmall)
                    Slider(preferences.readingWidth.toFloat(), { workspace.updateEditorPreferences(preferences.copy(readingWidth = it.toInt())) }, valueRange = 480f..1000f, steps = 12)
                    Text("手机随屏幕宽度显示；宽屏保留舒适的行长。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } }
            item { KiyoriSettingsGroupSection("编辑器", "文字与代码的编辑体验") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text("编辑字号 · ${preferences.fontSize}", style = MaterialTheme.typography.titleSmall)
                    Slider(preferences.fontSize.toFloat(), { workspace.updateEditorPreferences(preferences.copy(fontSize = it.toInt())) }, valueRange = 12f..28f, steps = 15)
                }
                KiyoriSettingsRow("自动换行", "长行在窗口边缘折行，文件内容不变", KiyoriSettingsRowKind.TOGGLE, checked = workspace.softWrap) { workspace.setReadingPreferences(wrap = !workspace.softWrap) }
                KiyoriSettingsRow("显示行号", "在编辑区左侧显示行号", KiyoriSettingsRowKind.TOGGLE, checked = preferences.lineNumbers) { workspace.updateEditorPreferences(preferences.copy(lineNumbers = !preferences.lineNumbers)) }
                KiyoriSettingsRow("快捷符号栏", "键盘上方提供常用代码符号", KiyoriSettingsRowKind.TOGGLE, checked = preferences.symbolBar) { workspace.updateEditorPreferences(preferences.copy(symbolBar = !preferences.symbolBar)) }
            } }
            item { KiyoriSettingsGroupSection("记录与隐私", "保存在应用私有空间，不自动上传") {
                KiyoriSettingsRow("清除最近记录", "保留收藏和原始文件", KiyoriSettingsRowKind.NAVIGATION, value = "${workspace.recent.count { !it.favorite }} 项") { clearHistory = true }
                KiyoriSettingsRow("草稿恢复", "离开未保存文档时可保留草稿；卸载应用会移除私有记录", KiyoriSettingsRowKind.NAVIGATION, value = if (workspace.recoveryAvailable) "有草稿" else "无草稿", enabled = false) {}
            } }
            item { KiyoriSettingsGroupSection("AI 与办公", "由现有模型配置和办公引擎提供能力") {
                KiyoriSettingsRow("AI 发送范围", "默认当前章节，可选择选区或全文；每次发送前显示实际范围", KiyoriSettingsRowKind.NAVIGATION, value = "手动发送", enabled = false) {}
                KiyoriSettingsRow("格式与能力说明", "查看编码、大小、排版和保存边界", KiyoriSettingsRowKind.NAVIGATION) { about = true }
            } }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (clearHistory) AlertDialog(onDismissRequest = { clearHistory = false }, title = { Text("清除最近记录？") },
        text = { Text("仅移除未收藏的文件引用。收藏、书签、草稿与原始文件保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearRecent(); clearHistory = false }) { Text("清除记录") } }, dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("取消") } })
    if (about) AlertDialog(onDismissRequest = { about = false }, title = { Text("当前格式能力") }, text = {
        Text("文本采用 UTF-8，1 MiB 内可编辑，16 MiB 内阅读。单个文件最大 64 MiB。\n\nDOCX、XLSX、PPTX 通过内置办公组件显示原版布局，需要包含该组件的安装包；当前仅开放只读预览，编辑和打印仍在集成验收。缺少原字体时分页与换行可能变化。\n\nMarkdown 和 EPUB 的安全阅读能力持续完善中。所有保存默认生成副本。AI 不会自动发送文档，也不会执行文档中的指令。", Modifier.verticalScroll(rememberScrollState()))
    }, confirmButton = { TextButton(onClick = { about = false }) { Text("知道了") } })
}

@Composable
internal fun DocumentCreateDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var template by remember { mutableStateOf(documentTemplates.first()) }
    var name by remember { mutableStateOf(template.name) }
    val valid = name.isNotBlank() && DocumentKind.detect(name)?.editable == true && name.none { it == '/' || it == '\\' || it.code < 32 }
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.AutoMirrored.Outlined.NoteAdd, null) }, title = { Text("新建文档") },
        text = { Column {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("文件名") }, singleLine = true, isError = !valid,
                supportingText = { Text("包含扩展名，例如 笔记.md 或 main.py") })
            LazyColumn(Modifier.heightIn(max = 280.dp)) { items(documentTemplates) { item ->
                TextButton(onClick = { template = item; name = item.name }, modifier = Modifier.fillMaxWidth()) {
                    RadioButton(selected = template == item, onClick = null)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) { Text(item.title); Text(item.description, style = MaterialTheme.typography.bodySmall) }
                }
            } }
        } }, confirmButton = { TextButton(onClick = { onCreate(name, template.text) }, enabled = valid) { Text("创建") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
internal fun DocumentSaveDialog(document: WorkspaceDocument, busy: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit, onExport: (String) -> Unit) {
    var name by remember(document.id) { mutableStateOf(document.name.substringBeforeLast('.', document.name) + "_edited." + document.name.substringAfterLast('.', "txt")) }
    val valid = name.isNotBlank() && name !in setOf(".", "..") && name.none { it == '/' || it == '\\' || it.code < 32 }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, icon = { Icon(Icons.Outlined.SaveAs, null) }, title = { Text("保存副本") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("原文件保持不变。同目录保存不会覆盖同名文件。", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(name, { name = it }, label = { Text("副本名称") }, singleLine = true, isError = !valid, enabled = !busy)
            Text("系统导出可以选择其他目录。若提供者写入失败，请检查目标是否留下不完整文件。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = { if (document.source.startsWith('/')) onSave(name) else onExport(name) }, enabled = valid && !busy) { Text(if (document.source.startsWith('/')) "同目录保存" else "选择位置") } },
        dismissButton = { Row {
            if (document.source.startsWith('/')) TextButton(onClick = { onExport(name) }, enabled = valid && !busy) { Text("选择位置") }
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        } })
}
