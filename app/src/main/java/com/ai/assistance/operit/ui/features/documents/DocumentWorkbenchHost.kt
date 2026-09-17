package com.ai.assistance.operit.ui.features.documents

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.CodeEditor
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.LanguageDetector
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.NativeCodeEditor
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.ai.assistance.operit.ui.main.navigation.LocalAppNavigationModel
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/** Shell 仅挂载一次真正模态的工作表面，所有来源关闭后自然回到原页面。 */
@Composable
internal fun DocumentWorkbenchHost(onOpenOffice: (NavigationEntrySpec) -> Unit, onFilesChanged: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember { DocumentWorkspace.getInstance(context) }
    val latestFilesChanged by rememberUpdatedState(onFilesChanged)
    LaunchedEffect(workspace.writeGeneration) { if (workspace.writeGeneration > 0) latestFilesChanged() }
    val navigation = LocalAppNavigationModel.current
    val officeRoute = navigation?.routes?.firstOrNull { it.toolPkgUiModuleId == "office_console" &&
        it.ownerPackageName in setOf("office_suite", "com.kiyori.office_suite") }
    val officeEntry = navigation?.navigationEntries?.firstOrNull { it.routeId == officeRoute?.routeId }
    if (!workspace.visible) return
    var confirmClose by remember { mutableStateOf(false) }
    val close = { if (workspace.canCancelRead) workspace.cancelLoading() else if (!workspace.busy) { if (workspace.document?.dirty == true) confirmClose = true else workspace.hide() } }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, decorFitsSystemWindows = false)) {
        KiyoriSettingsTheme {
            BackHandler { close() }
            Surface(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                DocumentWorkbench(workspace, close, officeEntry?.let { entry -> { workspace.hide(); onOpenOffice(entry) } })
            }
            if (confirmClose) AlertDialog(onDismissRequest = { confirmClose = false }, title = { Text("保留未保存的修改？") },
                text = { Text("保留后可以从文档工作台继续编辑。原文件没有改变。") },
                confirmButton = { TextButton(onClick = { confirmClose = false; workspace.hide() }) { Text("保留并返回") } },
                dismissButton = { TextButton(onClick = { confirmClose = false; workspace.clearDocument(true, hideAfter = true) }) { Text("放弃修改") } })
        }
    }
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun DocumentWorkbench(workspace: DocumentWorkspace, onBack: () -> Unit, onOpenOffice: (() -> Unit)?) {
    val context = LocalContext.current
    val document = workspace.document
    var edit by remember(document?.id) { mutableStateOf(document?.kind == DocumentKind.CODE) }
    var contents by remember { mutableStateOf(false) }
    var ai by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var save by remember { mutableStateOf(false) }
    var confirmDocumentClose by remember { mutableStateOf(false) }
    var query by remember(document?.id) { mutableStateOf("") }
    var find by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<NativeCodeEditor?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* 提供者可拒绝持久权限；当前授权仍可读，最近记录再次打开会明确失败。 */ }
            workspace.open(uri.toString())
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> if (uri != null) workspace.exportCopy(uri) }
    val sections by produceState(document?.content?.sections.orEmpty(), document?.id, document?.text) {
        if (document?.kind?.editable == true) {
            val updated = withContext(Dispatchers.Default) { documentTextSections(document.text, document.kind == DocumentKind.MARKDOWN) }
            value = updated
            workspace.updateReadingSections(document.id, document.revision, updated)
        }
    }
    val sectionIndex = (document?.section ?: 0).coerceIn(0, (sections.size - 1).coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !workspace.busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            Column(Modifier.weight(1f)) {
                Text(document?.name ?: "文档工作台", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(if (document?.dirty == true) "未保存修改" else document?.kind?.label ?: "阅读 · 编辑 · AI", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { settings = true }) { Text("设置") }
            if (document != null) TextButton(onClick = { if (document.dirty) confirmDocumentClose = true else workspace.clearDocument(false) }, enabled = !workspace.busy) { Text("关闭") }
        }
        if (workspace.busy || workspace.aiBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (workspace.canCancelRead) TextButton(onClick = workspace::cancelLoading) { Text("取消读取") }
        workspace.error?.let { error ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = workspace::dismissError) { Text("关闭") }
            }
        }
        workspace.message?.let { Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
        if (document == null) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("把文件带进同一个工作空间", style = MaterialTheme.typography.headlineSmall) }
                item { Text("文本和代码可编辑；电子书按章节阅读；PDF 显示原页面；办公文件提供结构阅读。AI 只在你点击发送后读取选定范围。") }
                item { Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !workspace.busy) { Text("打开文件") } }
                item { OutlinedButton(onClick = { create = true }, enabled = !workspace.busy) { Text("新建文本或代码") } }
                if (onOpenOffice != null) item { OutlinedButton(onClick = onOpenOffice, enabled = !workspace.busy) { Text("办公文档套件") } }
                if (workspace.recoveryAvailable) item { OutlinedButton(onClick = workspace::restoreDraft, enabled = !workspace.busy) { Text("恢复未保存草稿") } }
                if (workspace.recoveryAvailable) item { TextButton(onClick = { confirmDocumentClose = true }, enabled = !workspace.busy) { Text("丢弃未恢复草稿") } }
                item { Text("最近打开", style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(workspace.recent, key = { _, row -> row.source + "|" + row.environment }) { _, row ->
                    OutlinedCard(onClick = { workspace.open(row.source, row.name, row.environment) }, enabled = !workspace.busy) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(row.source, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (document.editable) TextButton(onClick = { edit = !edit }) { Text(if (edit) "阅读" else "编辑") }
                if (document.kind != DocumentKind.PDF) TextButton(onClick = { contents = true }) { Text("目录") }
                TextButton(onClick = { find = !find }, enabled = document.kind != DocumentKind.PDF) { Text("搜索") }
                TextButton(onClick = { if (document.kind == DocumentKind.PDF) workspace.preparePdfText(); ai = true }, enabled = !workspace.busy) { Text("AI") }
                if (document.editable) TextButton(onClick = { save = true }, enabled = !workspace.busy && !document.saveUnknown) { Text("另存") }
            }
            document.content.notice?.let { Text(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall) }
            if (document.kind in setOf(DocumentKind.DOCX, DocumentKind.XLSX, DocumentKind.PPTX, DocumentKind.PDF)) {
                if (onOpenOffice != null) TextButton(onClick = onOpenOffice, enabled = !workspace.busy) { Text("在办公套件中预览、转换与处理") }
                else Text("高级办公处理需要先在扩展中启用“办公文档套件”。", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall)
            }
            if (find) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, label = { Text("搜索文字；点击目录查看匹配章节") },
                trailingIcon = { TextButton(onClick = {
                    val found = sections.indexOfFirst { it.text.contains(query, true) }
                    if (query.isNotEmpty() && found >= 0) {
                        if (edit) { val offset = document.text.indexOf(query, ignoreCase = true); if (offset >= 0) editor?.selectRange(offset, offset + query.length) }
                        else { workspace.selectSection(found); contents = false }
                    }
                }) { Text("查找") } })
            if (find && query.isNotEmpty()) Text("${sections.count { it.text.contains(query, true) }} 个章节含匹配文字", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall)
            when {
                document.kind == DocumentKind.PDF -> DocumentPdfReader(document.snapshot, document.section, workspace::selectPdfPage, Modifier.weight(1f))
                edit && document.editable -> {
                    Row {
                        TextButton(onClick = workspace::undoEdit, enabled = !workspace.busy) { Text("撤销") }
                        TextButton(onClick = workspace::redoEdit, enabled = !workspace.busy) { Text("重做") }
                        TextButton(onClick = { workspace.setReadingPreferences(wrap = !workspace.softWrap) }) { Text(if (workspace.softWrap) "取消换行" else "自动换行") }
                    }
                    key(document.id) { CodeEditor(document.text, LanguageDetector.detectLanguage(document.name), workspace::update,
                        modifier = Modifier.weight(1f), readOnly = workspace.busy, softWrap = workspace.softWrap, enableCompletion = false,
                        editorRef = { editor = it }) }
                }
                else -> {
                    val section = sections.getOrNull(sectionIndex)
                    key(document.id, sectionIndex) {
                        val scroll = rememberScrollState(document.readingOffset)
                        LaunchedEffect(scroll) {
                            snapshotFlow { scroll.value }.distinctUntilChanged().debounce(500).collect {
                                workspace.saveReadingOffset(document.id, sectionIndex, it)
                            }
                        }
                        DisposableEffect(scroll) { onDispose { workspace.saveReadingOffset(document.id, sectionIndex, scroll.value) } }
                        SelectionContainer(Modifier.weight(1f)) {
                            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp)) {
                                Text(section?.title.orEmpty(), style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(16.dp))
                                if (document.kind == DocumentKind.MARKDOWN) DocumentMarkdownText(section?.text.orEmpty(), workspace.fontSize)
                                else Text(section?.text.orEmpty(), fontSize = workspace.fontSize.sp, lineHeight = (workspace.fontSize * 1.65f).sp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { workspace.selectSection(sectionIndex - 1) }, enabled = sectionIndex > 0) { Text("上一节") }
                        Text("${sectionIndex + 1} / ${sections.size.coerceAtLeast(1)}", style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { workspace.selectSection(sectionIndex + 1) }, enabled = sectionIndex < sections.lastIndex) { Text("下一节") }
                    }
                }
            }
        }
    }
    if (create) {
        var name by remember { mutableStateOf("未命名.md") }
        AlertDialog(onDismissRequest = { create = false }, title = { Text("新建文档") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("文件名，例如 笔记.md / 脚本.py / 数据.json") }) },
            confirmButton = { TextButton(onClick = { workspace.newDocument(name); create = false }, enabled = DocumentKind.detect(name)?.editable == true && name.none { it == '/' || it == '\\' || it.code < 32 }) { Text("创建") } },
            dismissButton = { TextButton(onClick = { create = false }) { Text("取消") } })
    }
    if (contents) AlertDialog(onDismissRequest = { contents = false }, title = { Text("目录") },
        text = { LazyColumn(Modifier.heightIn(max = 400.dp)) { itemsIndexed(sections) { index, section ->
            if (query.isBlank() || section.text.contains(query, true) || section.title.contains(query, true)) TextButton(onClick = {
                workspace.selectSection(index); edit = false; contents = false
            }) { Text("${index + 1}. ${section.title}") }
        } } }, confirmButton = { TextButton(onClick = { contents = false }) { Text("关闭") } })
    if (settings) AlertDialog(onDismissRequest = { settings = false }, title = { Text("文档工作台设置") }, text = {
        Column {
            Text("阅读字号：${workspace.fontSize.toInt()}")
            Slider(workspace.fontSize, { workspace.setReadingPreferences(size = it) }, valueRange = 14f..30f, steps = 15)
            Text("文本：严格 UTF-8，1 MiB 内编辑，16 MiB 内阅读。文件最大 64 MiB。\n\n办公与 EPUB 当前为结构文字阅读；高级排版、转换和编辑使用扩展中的“办公文档套件”，需要显式启用与准备环境。\n\n草稿与阅读记录保存在应用私有目录。AI 使用现有对话模型配置，不会自动执行文档中的命令。", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { settings = false }) { Text("完成") } })
    if (save && document != null) {
        var copyName by remember(document.id) { mutableStateOf(document.name.substringBeforeLast('.') + "_edited." + document.name.substringAfterLast('.', "txt")) }
        AlertDialog(onDismissRequest = { if (!workspace.busy) save = false }, title = { Text("另存副本") },
            text = { Column { Text("原文件保持不变；同目录保存不会覆盖同名文件。系统导出由所选提供者完成，失败时请检查目标文件。")
                OutlinedTextField(copyName, { copyName = it }, label = { Text("副本名称") }, singleLine = true) } },
            confirmButton = { TextButton(onClick = { workspace.saveCopy(copyName); save = false }, enabled = !workspace.busy && document.source.startsWith('/')) { Text("同目录保存") } },
            dismissButton = { TextButton(onClick = { export.launch(copyName); save = false }, enabled = !workspace.busy) { Text("导出副本") } })
    }
    if (confirmDocumentClose) AlertDialog(onDismissRequest = { confirmDocumentClose = false }, title = { Text("关闭当前文档？") },
        text = { Text("尚未保存的修改会丢弃。若要保留，请返回编辑并另存。") },
        confirmButton = { TextButton(onClick = { workspace.clearDocument(true); confirmDocumentClose = false }) { Text("丢弃并关闭") } },
        dismissButton = { TextButton(onClick = { confirmDocumentClose = false }) { Text("继续编辑") } })
    if (ai && document != null) DocumentAiDialog(workspace, sections.getOrNull(sectionIndex)?.text.orEmpty(), { workspace.cancelAi(); ai = false })
}

/** 文档 Markdown 不使用对话 XML/媒体执行渲染器，避免文件触发工具卡或远端图片请求。 */
@Composable
private fun DocumentMarkdownText(text: String, size: Float) {
    val styled = remember(text, size) {
        buildAnnotatedString {
            var fenced = false
            text.lines().forEach { line ->
                val fence = line.trimStart().startsWith("```") || line.trimStart().startsWith("~~~")
                val heading = if (!fenced && !fence) Regex("^(#{1,6}) +(.+)$").find(line) else null
                withStyle(SpanStyle(fontSize = (if (heading != null) size + 5 else size).sp,
                    fontWeight = if (heading != null) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = if (fenced || fence) FontFamily.Monospace else FontFamily.Default)) {
                    append(heading?.groupValues?.get(2) ?: line); append('\n')
                }
                if (fence) fenced = !fenced
            }
        }
    }
    Text(styled, lineHeight = (size * 1.6f).sp)
}

@Composable
private fun DocumentAiDialog(workspace: DocumentWorkspace, sectionText: String, onClose: () -> Unit) {
    val document = workspace.document ?: return
    var instruction by remember { mutableStateOf("") }
    var revise by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf(false) }
    val text = if (document.kind == DocumentKind.PDF) document.content.sections.firstOrNull()?.text.orEmpty() else if (revise || whole) document.currentText else sectionText
    AlertDialog(onDismissRequest = onClose, title = { Text("与 AI 协作") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("发送到当前对话模型；范围：${if (revise || whole) "当前文本" else "当前章节"}，${text.length} 字符。打开面板不会发送。", style = MaterialTheme.typography.bodySmall)
            if (workspace.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (text.length > DOCUMENT_AI_LIMIT) Text("范围超过 $DOCUMENT_AI_LIMIT 字符，请关闭后选择较短章节。", color = MaterialTheme.colorScheme.error)
            if (document.editable) {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(revise, { revise = it }); Text("生成待审阅修订") }
                if (!revise) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(whole, { whole = it }); Text("使用当前完整文本") }
            }
            OutlinedTextField(instruction, { instruction = it }, label = { Text("你希望如何处理？") }, enabled = !workspace.aiBusy)
            workspace.answer?.let { SelectionContainer { Text(it) } }
            workspace.proposal?.let { proposal ->
                Text("原文", fontWeight = FontWeight.Bold); Text(proposal.original)
                Text("建议修改", fontWeight = FontWeight.Bold); Text(proposal.replacement)
                Text("应用只改变编辑缓冲区，仍需另存；文档版本变化时拒绝应用。", style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = { workspace.applyProposal() }) { Text("接受修改") }
                    TextButton(onClick = workspace::rejectProposal) { Text("放弃建议") }
                }
            }
        }
    }, confirmButton = {
        if (workspace.aiBusy) TextButton(onClick = workspace::cancelAi) { Text("取消请求") }
        else TextButton(onClick = { workspace.askAi(instruction, revise, text) }, enabled = !workspace.busy && instruction.isNotBlank() && text.isNotBlank() && text.length <= DOCUMENT_AI_LIMIT) { Text("发送") }
    }, dismissButton = { TextButton(onClick = onClose) { Text("关闭") } })
}
