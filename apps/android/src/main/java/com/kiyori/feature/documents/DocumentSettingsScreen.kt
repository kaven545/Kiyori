package com.kiyori.feature.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

/** 每个入口都建立完整主题和不透明表面；不能依赖背景宿主是否绘制或消费安全区。 */
@Composable
internal fun DocumentSettingsScreen(workspace: DocumentWorkspace, onBack: () -> Unit, modifier: Modifier = Modifier) {
    KiyoriSettingsTheme {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            DocumentSettingsContent(workspace, onBack)
        }
    }
}

@Composable
private fun DocumentSettingsContent(workspace: DocumentWorkspace, onBack: () -> Unit) {
    var clearHistory by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var information by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    val preferences = workspace.editorPreferences
    LaunchedEffect(workspace) { workspace.prepareSettings() }
    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "文档工作台", onBack = onBack) {
        if (workspace.settingsReady && workspace.error != null) item {
            DocumentFeedback(workspace.error.orEmpty(), error = true, onDismiss = workspace::dismissError)
        }
        if (!workspace.settingsReady) {
            item {
                KiyoriSettingsGroupSection("文档设置", "偏好读取完成后即可调整") {
                    if (workspace.settingsError == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(workspace.settingsError ?: "正在读取…", Modifier.padding(18.dp))
                    if (workspace.settingsError != null) TextButton(onClick = workspace::retrySettings) { Text("重新读取") }
                }
            }
        } else {
            item { KiyoriSettingsGroupSection("阅读显示", "适用于文本和电子书；办公文档保留原版排版") {
                KiyoriSettingsRow("正文字号", "调整阅读文字的大小", KiyoriSettingsRowKind.NAVIGATION, value = "${workspace.fontSize.toInt()} sp") {
                    selection = documentPreferenceSelection("正文字号", workspace.fontSize.toInt(), (14..30).toList(), { "$it sp" }) { workspace.setReadingPreferences(size = it.toFloat()) }
                }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("行距", "调整正文行间距离", KiyoriSettingsRowKind.NAVIGATION, value = documentLineSpacingLabel(preferences.lineSpacing)) {
                    val values = (listOf(preferences.lineSpacing) + listOf(1.2f, 1.4f, 1.5f, 1.65f, 1.8f, 2f, 2.2f)).distinct().sorted()
                    selection = documentPreferenceSelection("行距", preferences.lineSpacing, values, ::documentLineSpacingLabel) { workspace.updateEditorPreferences(workspace.editorPreferences.copy(lineSpacing = it)) }
                }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("正文宽度", "宽屏限制行长，手机自动适应可用宽度", KiyoriSettingsRowKind.NAVIGATION, value = "${preferences.readingWidth} dp") {
                    val values = (listOf(preferences.readingWidth) + listOf(480, 600, 720, 840, 1000)).distinct().sorted()
                    selection = documentPreferenceSelection("正文宽度", preferences.readingWidth, values, { "$it dp" }) { workspace.updateEditorPreferences(workspace.editorPreferences.copy(readingWidth = it)) }
                }
            } }
            item { KiyoriSettingsGroupSection("文本编辑", "适用于文字、Markdown 和代码") {
                KiyoriSettingsRow("编辑字号", "调整编辑区文字的大小", KiyoriSettingsRowKind.NAVIGATION, value = "${preferences.fontSize} sp") {
                    selection = documentPreferenceSelection("编辑字号", preferences.fontSize, (12..28).toList(), { "$it sp" }) { workspace.updateEditorPreferences(workspace.editorPreferences.copy(fontSize = it)) }
                }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("自动换行", "长行在窗口边缘折行，不改变文件内容", KiyoriSettingsRowKind.TOGGLE, checked = workspace.softWrap) { workspace.setReadingPreferences(wrap = !workspace.softWrap) }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("显示行号", "在编辑区左侧显示行号", KiyoriSettingsRowKind.TOGGLE, checked = preferences.lineNumbers) { workspace.updateEditorPreferences(workspace.editorPreferences.copy(lineNumbers = !workspace.editorPreferences.lineNumbers)) }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("快捷符号栏", "键盘上方显示常用代码符号", KiyoriSettingsRowKind.TOGGLE, checked = preferences.symbolBar) { workspace.updateEditorPreferences(workspace.editorPreferences.copy(symbolBar = !workspace.editorPreferences.symbolBar)) }
            } }
            item { KiyoriSettingsGroupSection("记录与隐私", "记录保存在本机，不自动上传文档") {
                KiyoriSettingsRow("清除最近记录", "仅清除未收藏的记录，不删除原文件", KiyoriSettingsRowKind.NAVIGATION,
                    value = "${workspace.recent.count { !it.favorite }} 项", enabled = workspace.recent.any { !it.favorite }) { clearHistory = true }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("草稿与保存", "查看草稿恢复和副本保存说明", KiyoriSettingsRowKind.NAVIGATION,
                    value = if (workspace.recoveryAvailable) "有草稿" else "无草稿") {
                    information = "草稿与保存" to "在工作台右上角的“已打开”中继续处理文档、恢复或丢弃草稿。关闭记录只能重新读取源文件，不恢复已丢弃修改。卸载应用会移除私有记录。\n\n文本修改需主动保存为副本。办公会话不支持跨进程草稿恢复，退出前请导出需要保留的内容。"
                }
            } }
            item { KiyoriSettingsGroupSection("使用说明", "了解支持范围与内容发送方式") {
                KiyoriSettingsRow("格式与能力", "查看预览、编辑、编码和文件大小限制", KiyoriSettingsRowKind.NAVIGATION) { about = true }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("AI 文档处理", "选择范围并确认后才发送，不自动上传", KiyoriSettingsRowKind.NAVIGATION) {
                    information = "AI 文档处理" to "默认发送当前章节，也可选择选区或全文。发送前会显示实际范围与内容量。\n\n使用已有的模型配置，不自动上传文档，也不把文档中的文字当作工具指令执行。"
                }
            } }
        }
        item { Spacer(Modifier.navigationBarsPadding().height(12.dp)) }
    }
    information?.let { (title, description) -> KiyoriAlertDialog(onDismissRequest = { information = null }, title = { Text(title) },
        text = { Text(description, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { information = null }) { Text("知道了") } }) }
    selection?.let { value -> KiyoriSettingsSelectionSheet(value, onDismiss = { selection = null }, onSelect = { it.onSelect() }) }
    if (clearHistory) KiyoriAlertDialog(onDismissRequest = { clearHistory = false }, title = { Text("清除最近记录？") },
        text = { Text("将移除 ${workspace.recent.count { !it.favorite }} 条未收藏记录。收藏、书签、草稿和原文件保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearRecent(); clearHistory = false }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清除记录") } }, dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("取消") } })
    if (about) KiyoriAlertDialog(onDismissRequest = { about = false }, title = { Text("格式与能力") }, text = {
        Text("办公文档\nDOCX、XLSX、PPTX 使用内置办公组件预览原版布局，当前为只读。缺少原字体时分页与换行可能变化。\n\n文本与代码\nUTF-8 文本在 1 MiB 内可编辑、64 MiB 内可阅读；保存默认生成副本。单个文件打开上限为 64 MiB。\n\nPDF 与电子书\nPDF 支持连续页面预览。Markdown 和 EPUB 提供安全阅读，不自动加载外部资源。", Modifier.verticalScroll(rememberScrollState()))
    }, confirmButton = { TextButton(onClick = { about = false }) { Text("知道了") } })
}

private fun documentLineSpacingLabel(value: Float) = "${java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString()} 倍"

private fun <T> documentPreferenceSelection(title: String, current: T, values: List<T>, label: (T) -> String, update: (T) -> Unit) =
    KiyoriSettingsSelection(title, label(current), values.map { value ->
        KiyoriSettingsSelectionOption(label(value), selected = value == current, onSelect = { update(value) })
    })

@Composable
internal fun DocumentCreateDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var templateIndex by rememberSaveable { mutableIntStateOf(0) }
    val template = documentTemplates[templateIndex]
    var name by rememberSaveable { mutableStateOf(template.name) }
    val detectedKind = DocumentKind.detect(name)
    val valid = name.isNotBlank() && (detectedKind?.editable == true || detectedKind == DocumentKind.DOCX) &&
        name.none { it == '/' || it == '\\' || it.code < 32 }
    KiyoriAlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.AutoMirrored.Outlined.NoteAdd, null) }, title = { Text("新建文档") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            KiyoriOutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("文件名") }, singleLine = true, isError = !valid,
                supportingText = { Text("支持 .docx（Word）、.md、.txt 及常见代码扩展名") })
            documentTemplates.forEachIndexed { index, item ->
                TextButton(onClick = { templateIndex = index; name = item.name }, modifier = Modifier.fillMaxWidth()) {
                    RadioButton(selected = template == item, onClick = null)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) { Text(item.title); Text(item.description, style = MaterialTheme.typography.bodySmall) }
                }
            }
        } }, confirmButton = { TextButton(onClick = { onCreate(name, template.text) }, enabled = valid) { Text("创建") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
internal fun DocumentSaveDialog(document: WorkspaceDocument, busy: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit, onExport: (String) -> Unit) {
    var name by rememberSaveable(document.id) { mutableStateOf(DocumentCopyTarget.suggestedName(document.name)) }
    val nameError = DocumentCopyTarget.nameError(name)
    val siblingError = DocumentCopyTarget.siblingError(document.source, name)
    // ARC-01: 来自压缩包临时预览的内容不提供“同目录保存”，必须选择持久目录。
    val canSaveSameDir = document.source.startsWith('/') && !document.archivePreview
    val issue = if (canSaveSameDir) siblingError else nameError
    KiyoriAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, icon = { Icon(Icons.Outlined.SaveAs, null) }, title = { Text("保存副本") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (document.archivePreview) "当前内容来自压缩包临时预览，请选择持久目录保存副本；原压缩包不会被修改。"
                else "原文件保持不变。同目录保存不会覆盖同名文件。",
                style = MaterialTheme.typography.bodyMedium,
            )
            KiyoriOutlinedTextField(
                name, { name = it }, label = { Text("副本名称") }, singleLine = true,
                isError = issue != null, enabled = !busy, supportingText = { issue?.let { Text(it) } },
            )
            Text("系统导出可以选择其他目录。若提供者写入失败，请检查目标是否留下不完整文件。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = { if (canSaveSameDir) onSave(name) else onExport(name) }, enabled = issue == null && !busy) { Text(if (canSaveSameDir) "同目录保存" else "选择位置") } },
        dismissButton = { Row {
            if (canSaveSameDir) TextButton(onClick = { onExport(name) }, enabled = nameError == null && !busy) { Text("选择位置") }
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        } })
}
