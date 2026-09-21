package com.ai.assistance.operit.ui.features.documents

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.EditorInteractionState
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.NativeCodeEditor
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.FileManagerContentHost
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerLocation
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class DocumentViewerPanel { NONE, FILE, TOOLS, PAGE_LAYOUT, OUTLINE, AI }

/** chrome 显隐的触发阈值；一次轻微抖动不应该收走顶底栏。 */
private val DOCUMENT_CHROME_THRESHOLD = 24.dp

/**
 * 任意格式文档的唯一查看页。
 *
 * 这里只持有呈现状态：当前三态、chrome 显隐、抽屉开合与查找条。正文、修订、阅读进度、
 * 书签与办公事务仍归 [DocumentWorkspace] 与 [DocumentOfficeEngine]；顶栏底栏的内容来自
 * [DocumentViewerChrome] 的纯表，本文件不自行判断某个按钮该不该出现。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentViewerScreen(workspace: DocumentWorkspace, onHome: () -> Unit, onSave: () -> Unit,
    onSettings: () -> Unit, onClose: () -> Unit, onWindows: () -> Unit, onOpenOffice: (() -> Unit)?,
    onOpenVoiceSettings: (() -> Unit)?, onOpenWebLink: (String) -> Unit, fileManager: FileManagerViewModel?,
    modifier: Modifier = Modifier) {
    val document = workspace.document ?: return
    var requested by rememberSaveable(document.id) { mutableStateOf(DocumentViewerMode.PREVIEW) }
    val mode = documentViewerModeFor(document.kind, document.editable, requested)
    var panel by remember(document.id) { mutableStateOf(DocumentViewerPanel.NONE) }
    var find by rememberSaveable(document.id) { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var goToLine by remember { mutableStateOf(false) }
    var officeExports by remember { mutableStateOf(false) }
    var voiceSetup by remember(document.id) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingLink by remember(document.id, document.revision) { mutableStateOf<String?>(null) }
    var interaction by remember(document.id) { mutableStateOf(EditorInteractionState()) }
    var editor by remember { mutableStateOf<NativeCodeEditor?>(null) }
    var search by remember { mutableStateOf(DocumentSearch()) }
    var replacement by rememberSaveable(document.id) { mutableStateOf("") }
    var showReplace by rememberSaveable { mutableStateOf(false) }
    var matchIndex by remember(document.id, search) { mutableIntStateOf(0) }
    var readingError by remember(document.id, document.revision) { mutableStateOf<String?>(null) }
    var preparingReading by remember(document.id, document.revision) { mutableStateOf(document.kind.editable) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val protection = officeProtectionState(workspace)

    val parsedSections by produceState(document.content.sections, document.id, document.revision, document.text) {
        if (document.kind.editable) {
            try {
                val parsed = withContext(Dispatchers.Default) { documentTextSections(document.text, document.kind == DocumentKind.MARKDOWN) }
                value = parsed; workspace.updateReadingSections(document.id, document.revision, parsed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalArgumentException) {
                value = emptyList()
                readingError = failure.message ?: "无法生成阅读视图，请检查文档内容"
            } finally {
                preparingReading = false
            }
        }
    }
    // 新修订的布局尚未就绪时，不让目录、查找和 AI 当前段继续消费旧正文投影。
    val sections = when {
        !document.kind.editable -> document.content.sections
        preparingReading || readingError != null -> emptyList()
        else -> parsedSections
    }
    val sectionIndex = document.section.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
    val section = sections.getOrNull(sectionIndex)
    // 阅读位置的所有权仍在 Workspace：这里提升的只是 ScrollState 的持有位置，
    // key 与初值与画布内原先完全一致，底部进度条与正文因此共用同一个章内坐标。
    val readingScroll = key(document.id, sectionIndex) { rememberScrollState(document.readingOffset) }
    val sectionLengths = remember(sections) { sections.map { it.text.length } }
    val searchable = if (document.kind.editable) document.text else section?.text.orEmpty()
    val results by produceState(DocumentSearchResult(emptyList()), searchable, search) {
        value = withContext(Dispatchers.Default) { findDocumentMatches(searchable, search) }
    }
    fun selectMatch(index: Int) {
        if (results.matches.isEmpty()) return
        matchIndex = (index + results.matches.size) % results.matches.size
        val match = results.matches[matchIndex]
        if (mode == DocumentViewerMode.EDIT) editor?.selectRange(match.start, match.end)
        else if (document.kind.editable) {
            var offset = 0
            val target = sections.indexOfFirst { item -> val contains = match.start < offset + item.text.length; offset += item.text.length; contains }
            if (target >= 0) workspace.navigateToText(target, match.start - sections.take(target).sumOf { it.text.length })
        } else workspace.navigateToText(sectionIndex, match.start)
    }

    val narration = rememberDocumentNarration(document.id, sections, workspace::selectSection,
        onNotice = { notice = it }, onUnconfigured = { voiceSetup = true })
    // 停止条件：切换状态、切换文档、关闭工作台、进入编辑都必须真正停掉引擎。
    // 换文档与关闭工作台由控制器的 key 与 onDispose 覆盖，这里负责状态切换。
    LaunchedEffect(mode) { if (mode != DocumentViewerMode.READ) narration.stop() }

    val chrome = remember(document.id, mode) { mutableStateOf(DocumentChromeState()) }
    val atTop = remember(document.id, mode) { mutableStateOf(true) }
    val navigation = remember(document.id) { DocumentCanvasNavigation() }
    val threshold = with(LocalDensity.current) { DOCUMENT_CHROME_THRESHOLD.toPx() }
    val onCanvasScroll: (Float, Boolean) -> Unit = { delta, top ->
        atTop.value = top; chrome.value = documentChromeAfterScroll(chrome.value, delta, top, threshold)
    }
    val onCanvasTap: (Boolean) -> Unit = { selecting ->
        chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selecting))
    }
    val busy = workspace.busy || protection.operating
    val locks = DocumentChromeLocks(atTop = atTop.value, keyboard = WindowInsets.isImeVisible,
        drawer = panel != DocumentViewerPanel.NONE, find = find, narrating = narration.state.active, busy = busy)
    val chromeVisible = chrome.value.resolve(locks)

    val capabilities = DocumentViewerCapabilities(kind = document.kind, editable = document.editable,
        busy = workspace.busy, operating = protection.operating,
        saveBlocked = documentSaveBlock(workspace, document, busy), narrating = narration.state.active)
    val shareLocation = remember(document.source, document.environment) { FileManagerLocation(document.source, document.environment) }
    val onAction: (DocumentViewerAction) -> Unit = { action ->
        when (action) {
            DocumentViewerAction.SAVE_COPY -> onSave()
            DocumentViewerAction.OPENED_DOCUMENTS -> onWindows()
            DocumentViewerAction.SHARE ->
                if (fileManager == null) notice = "文件管理组件未就绪，暂时无法分享"
                else fileManager.shareSourceFiles(listOf(shareLocation))
            DocumentViewerAction.FILE_DRAWER -> panel = DocumentViewerPanel.FILE
            DocumentViewerAction.MODE_EDIT -> requested = if (mode == DocumentViewerMode.EDIT) DocumentViewerMode.PREVIEW else DocumentViewerMode.EDIT
            DocumentViewerAction.MODE_READ -> requested = if (mode == DocumentViewerMode.READ) DocumentViewerMode.PREVIEW else DocumentViewerMode.READ
            DocumentViewerAction.AI -> { if (document.kind == DocumentKind.PDF) workspace.preparePdfText(); panel = DocumentViewerPanel.AI }
            DocumentViewerAction.FIND -> find = !find
            DocumentViewerAction.TOOLS -> panel = DocumentViewerPanel.TOOLS
            DocumentViewerAction.OUTLINE -> panel = DocumentViewerPanel.OUTLINE
            DocumentViewerAction.NARRATE -> narration.toggle(sectionIndex)
            DocumentViewerAction.PAGE_LAYOUT -> panel = DocumentViewerPanel.PAGE_LAYOUT
            DocumentViewerAction.SETTINGS -> onSettings()
        }
    }

    // 纸色只作用于阅读画布；跟随系统时深色下用夜间纸，不改写 KiyoriSettingsTheme 的全局配色。
    val systemDark = isSystemInDarkTheme()
    val paper = remember(workspace.editorPreferences.paper, systemDark, mode) {
        if (mode == DocumentViewerMode.READ) documentPaperColors(documentPaperThemeFor(workspace.editorPreferences.paper, systemDark)) else null
    }
    val decorView = LocalView.current
    val keepAwake = workspace.editorPreferences.keepScreenOn && mode == DocumentViewerMode.READ
    DisposableEffect(decorView, keepAwake) {
        if (keepAwake) decorView.keepScreenOn = true
        onDispose { if (keepAwake) decorView.keepScreenOn = false }
    }

    BackHandler(enabled = panel != DocumentViewerPanel.NONE || find || mode == DocumentViewerMode.READ) {
        when {
            panel != DocumentViewerPanel.NONE -> { if (panel == DocumentViewerPanel.AI) workspace.cancelAi(); panel = DocumentViewerPanel.NONE }
            find -> find = false
            else -> documentViewerBack(mode)?.let { requested = it }
        }
    }
    LaunchedEffect(notice) { if (notice != null) { kotlinx.coroutines.delay(4000); notice = null } }

    DocumentViewerScaffold(chromeVisible, modifier = modifier, topBar = {
        DocumentViewerTopChrome(title = document.name,
            subtitle = documentViewerSubtitle(document, protection, mode, sections.size, sectionIndex, section),
            onBack = onHome, backEnabled = !busy, openedCount = workspace.openedDocuments.size,
            actions = documentViewerTopActions(capabilities, workspace.openedDocuments.size),
            onAction = onAction, onBlocked = { notice = it },
            secondRow = if (documentViewerHasSheetTabs(document.kind)) { {
                DocumentViewerPartTabs(navigation.snapshot) { notice = it }
            } } else null,
            findBar = if (find) { {
                DocumentViewerFindBar(mode, search, { search = it }, results, matchIndex,
                    replacement, { replacement = it }, showReplace, { showReplace = it },
                    enabled = !preparingReading && readingError == null, busy = workspace.busy,
                    onSelect = ::selectMatch, onClose = { find = false },
                    onReplaceCurrent = { results.matches.getOrNull(matchIndex)?.let { workspace.replaceMatches(document.revision, search, replacement, it) } },
                    onReplaceAll = { workspace.replaceMatches(document.revision, search, replacement) })
            } } else null)
    }, bottomBar = {
        DocumentViewerBottomChrome(documentViewerBottomItems(capabilities, mode), onAction, { notice = it },
            contextRow = when (documentViewerContextRow(document.kind, mode, narrating = narration.state.active)) {
                DocumentViewerContextRow.CHAPTER -> { {
                    DocumentViewerChapterRow(sections.size, sectionIndex, section, sectionLengths,
                        readingScroll, workspace::selectSection)
                } }
                DocumentViewerContextRow.EDIT_TOOLS -> { {
                    DocumentViewerEditRow(workspace, interaction) { goToLine = true }
                } }
                DocumentViewerContextRow.NARRATION -> { {
                    DocumentViewerNarrationRow(narration.state, narration::pause, narration::resume,
                        narration::setRate, narration::stop)
                } }
                DocumentViewerContextRow.PDF_PAGE, DocumentViewerContextRow.OFFICE_PAGE, DocumentViewerContextRow.SHEET -> { {
                    DocumentViewerNavigationRow(document.kind, navigation) { notice = it }
                } }
                DocumentViewerContextRow.NONE -> null
            })
    }) { padding ->
        Box(Modifier.fillMaxSize()) {
            // 只有阅读画布是我们自己拥有的 Compose 滚动容器，能把栏高度作为内容两端留白。
            // CodeEditor、PDF 与办公画布是各自的宿主，仍然按外边距避让，收起顶底栏不会扩大它们的视口。
            val inset = Modifier.fillMaxSize().padding(padding)
            when {
                document.kind.office -> DocumentOfficeContent(workspace, onHome, navigation,
                    documentViewerHasZipper(document.kind, mode), onCanvasScroll, onCanvasTap, inset)
                document.kind == DocumentKind.PDF ->
                    DocumentPdfReader(document.snapshot, document.section, workspace::selectPdfPage,
                        navigation, busy, onCanvasScroll, onCanvasTap, inset)
                mode == DocumentViewerMode.EDIT -> DocumentTextCodeCanvas(workspace, document, readOnly = false,
                    onEditor = { editor = it }, onInteraction = { interaction = it }, modifier = inset)
                mode == DocumentViewerMode.PREVIEW && document.kind.editable -> DocumentTextCodeCanvas(workspace, document,
                    readOnly = true, onEditor = { editor = it }, onInteraction = { interaction = it }, modifier = inset)
                preparingReading -> Box(inset, Alignment.Center) { CircularProgressIndicator() }
                readingError != null -> Text(readingError.orEmpty(), Modifier.padding(padding).padding(24.dp), color = MaterialTheme.colorScheme.error)
                else -> DocumentReadingCanvas(workspace, document, sections, sectionIndex, readingScroll, search, find,
                    narrationRange = narration.state.range.takeIf { narration.state.active && narration.state.section == sectionIndex },
                    paper = paper, onLink = { pendingLink = it },
                    onScroll = { delta, top -> atTop.value = top; chrome.value = documentChromeAfterScroll(chrome.value, delta, top, threshold) },
                    onTap = { chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selectingText = false)) },
                    readingWidth = workspace.editorPreferences.readingWidth.takeIf { mode == DocumentViewerMode.READ },
                    readingMargin = workspace.editorPreferences.readingMargin,
                    contentPadding = padding, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding())) {
                workspace.error?.let { DocumentFeedback(it, error = true, onDismiss = workspace::dismissError) }
                workspace.message?.let { DocumentFeedback(it, error = false, onDismiss = workspace::dismissMessage) }
                notice?.let { DocumentFeedback(it, error = false, onDismiss = { notice = null }) }
            }
        }
    }

    if (panel != DocumentViewerPanel.NONE) KiyoriModalBottomDrawer(onDismissRequest = {
        if (panel == DocumentViewerPanel.AI) workspace.cancelAi()
        panel = DocumentViewerPanel.NONE
    }) { dismiss ->
        when (panel) {
            DocumentViewerPanel.FILE -> DocumentFileActionsDrawer(workspace, document,
                usage = workspace.officeExportUsage.takeIf { document.kind.office },
                onAction = { action ->
                    dismiss()
                    when (action) {
                        DocumentFileAction.SAVE_COPY -> onSave()
                        DocumentFileAction.FIND -> find = true
                        DocumentFileAction.SHARE -> fileManager?.shareSourceFiles(listOf(shareLocation))
                        DocumentFileAction.INFO -> info = true
                        DocumentFileAction.CLOSE -> onClose()
                        else -> Unit
                    }
                }, onBlocked = { notice = it })
            DocumentViewerPanel.TOOLS -> DocumentToolsDrawer(workspace, document, mode,
                onGoToLine = { goToLine = true }, onOfficeExports = { officeExports = true },
                onOpenOffice = onOpenOffice, onSettings = onSettings,
                onPdfText = { workspace.preparePdfText(); panel = DocumentViewerPanel.AI }, onDismiss = dismiss)
            DocumentViewerPanel.PAGE_LAYOUT -> DocumentReadingLayoutDrawer(workspace,
                onExitReading = { requested = DocumentViewerMode.PREVIEW },
                onOutline = { panel = DocumentViewerPanel.OUTLINE }, onDismiss = dismiss)
            DocumentViewerPanel.OUTLINE -> DocumentOutlinePanel(workspace, sections, sectionIndex,
                onSelect = { index, offset -> workspace.navigateToText(index, offset); dismiss() },
                onBookmark = { workspace.jumpToBookmark(it) }, onDismiss = dismiss)
            DocumentViewerPanel.AI -> DocumentAiPanel(workspace, section?.text.orEmpty(), interaction,
                onClose = { workspace.cancelAi(); dismiss() }, modifier = Modifier.fillMaxHeight(.88f))
            DocumentViewerPanel.NONE -> Unit
        }
    }
    // 打开抽屉后 panel 变化不会自动关闭旧抽屉；OUTLINE 由 PAGE_LAYOUT 触发时共用同一层。
    if (officeExports) DocumentOfficeExportsDialog(workspace) { officeExports = false }
    // 未配置语音服务不能静默失败：按钮照常可点，引擎拒绝初始化时把用户送到语音设置。
    if (voiceSetup) AlertDialog(onDismissRequest = { voiceSetup = false },
        icon = { Icon(Icons.Outlined.RecordVoiceOver, null) }, title = { Text("语音服务尚未就绪") },
        text = { Text("朗读复用应用的语音服务，当前引擎没有完成初始化。请先在语音设置中选择并测试一个 TTS 服务，" +
            "再回到文档继续朗读。前往设置会离开工作台，当前文档与阅读位置保留。" +
            when {
                onOpenVoiceSettings == null -> "\n\n当前没有注册「文本转语音」入口，请从工具箱进入语音设置。"
                busy -> "\n\n当前文档正在操作，请等待操作结束再离开工作台。"
                else -> ""
            }) },
        confirmButton = { TextButton(enabled = onOpenVoiceSettings != null && !busy, onClick = {
            voiceSetup = false; onOpenVoiceSettings?.invoke()
        }) { Text("前往语音设置") } },
        dismissButton = { TextButton(onClick = { voiceSetup = false }) { Text("暂不设置") } })
    if (info) DocumentInformationDialog(document) { info = false }
    if (goToLine) DocumentGoToLineDialog(document, interaction.cursorLine, { offset -> editor?.selectRange(offset, offset) }) { goToLine = false }
    fileManager?.let { FileManagerContentHost(it, onOpenWebLink) }
    pendingLink?.let { target ->
        val problem = remember(target) { runCatching { documentWebLink(target) }.exceptionOrNull()?.message }
        AlertDialog(onDismissRequest = { pendingLink = null }, title = { Text("打开文档中的链接") }, text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                Text("请核对目标地址。打开后将在浏览器的新标签中查看，当前文档会保留。", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                SelectionContainer { Text(target.take(DOCUMENT_LINK_LIMIT), style = MaterialTheme.typography.bodySmall) }
                problem?.let { Text(it, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = { TextButton(enabled = problem == null && !workspace.busy, onClick = {
            workspace.openWebLink(target, onOpenWebLink); pendingLink = null
        }) { Text("打开链接") } }, dismissButton = {
            Row {
                TextButton(enabled = target.length <= DOCUMENT_LINK_LIMIT, onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("链接", target))) }
                    pendingLink = null
                }) { Text("复制地址") }
                TextButton(onClick = { pendingLink = null }) { Text("取消") }
            }
        })
    }
}

/** 办公导出走引擎事务，文本另存走副本对话框；两条路径的阻塞原因不同，不能合并成一句「不可用」。 */
@Composable
private fun documentSaveBlock(workspace: DocumentWorkspace, document: WorkspaceDocument, busy: Boolean): String? {
    if (document.kind.office) {
        val engine = workspace.officeEngine ?: return "办公组件未就绪，无法导出副本"
        val state by engine.state.collectAsState()
        return when {
            workspace.pendingOfficeExport != null -> "已有一次导出正在进行"
            busy -> "当前文档正在操作"
            state.status != DocumentOfficeEngineStatus.READY || state.source?.identity != document.id -> "文档画布尚未就绪"
            else -> null
        }
    }
    return when {
        document.saveUnknown -> "保存结果待确认，请先检查目标文件"
        busy -> "当前文档正在操作"
        !document.kind.editable -> "此格式在工作台内只能阅读，暂不提供副本另存"
        !document.editable -> DocumentViewerBlock.TOO_LARGE_TO_EDIT.reason
        else -> null
    }
}

private fun documentViewerSubtitle(document: WorkspaceDocument, protection: DocumentOfficeProtection,
    mode: DocumentViewerMode, sectionCount: Int, sectionIndex: Int, section: DocumentSection?): String = when {
    document.saveUnknown -> "保存结果待确认"
    document.dirty -> "未保存修改"
    document.kind.office -> protection.label
    mode == DocumentViewerMode.READ && sectionCount > 0 ->
        "第 ${sectionIndex + 1} / $sectionCount 章 · ${section?.title.orEmpty()}"
    else -> "${document.kind.label} · ${documentByteLabel(document.snapshot.length())}"
}

/**
 * 阅读态情境行：上一章 / 章内进度 / 下一章。
 *
 * 滑块夹在两个换章按钮之间，语义必须与它们一致，因此**只在当前章内**定位滚动位置；
 * 跨章定位走「目录」抽屉。右端的全书百分比按字符总数加权，不是章序号比例。
 */
@Composable
private fun DocumentViewerChapterRow(count: Int, index: Int, section: DocumentSection?, lengths: List<Int>,
    scroll: ScrollState, onSelect: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var dragging by remember(index) { mutableStateOf<Float?>(null) }
    val last = (count - 1).coerceAtLeast(0)
    val measured = documentChapterFraction(scroll.value, scroll.maxValue)
    val fraction = dragging ?: measured ?: 0f
    val progress = documentReadingProgress(lengths, index, fraction)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DocumentIconButton("上一章", Icons.AutoMirrored.Outlined.NavigateBefore, index > 0) { onSelect(index - 1) }
            Slider(value = fraction, onValueChange = { value ->
                dragging = value
                val range = scroll.maxValue
                if (range in 1 until Int.MAX_VALUE) scope.launch { scroll.scrollTo(documentChapterScroll(value, range)) }
            }, onValueChangeFinished = { dragging = null }, valueRange = 0f..1f,
                enabled = scroll.maxValue in 1 until Int.MAX_VALUE, modifier = Modifier.weight(1f))
            DocumentIconButton("下一章", Icons.AutoMirrored.Outlined.NavigateNext, index < last) { onSelect(index + 1) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("第 ${index + 1} / ${count.coerceAtLeast(1)} 章 · ${section?.title.orEmpty()}",
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(progress.label, Modifier.padding(start = 8.dp), maxLines = 1,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 朗读情境行：⏸暂停 │ 句 n / m │ 语速 │ ⏹停止。
 * 语速按每次 `speak()` 取值，改动从下一句生效，不打断当前句，也不做任何句间填充。
 */
@Composable
private fun DocumentViewerNarrationRow(state: DocumentNarrationState, onPause: () -> Unit, onResume: () -> Unit,
    onRate: (Float) -> Unit, onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.paused) DocumentIconButton("继续朗读", Icons.Outlined.PlayArrow, onClick = onResume)
        else DocumentIconButton("暂停朗读", Icons.Outlined.Pause, onClick = onPause)
        Text(state.position, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(state.rate, onRate, Modifier.weight(1f).padding(horizontal = 8.dp),
            valueRange = DOCUMENT_NARRATION_RATE_MIN..DOCUMENT_NARRATION_RATE_MAX)
        Text("${((state.rate * 10).roundToInt() / 10f)}×", style = MaterialTheme.typography.labelMedium,
            maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DocumentIconButton("停止朗读", Icons.Outlined.Stop, onClick = onStop)
    }
}

@Composable
private fun DocumentViewerEditRow(workspace: DocumentWorkspace, interaction: EditorInteractionState, onGoToLine: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        DocumentIconButton("撤销", Icons.AutoMirrored.Outlined.Undo, workspace.canUndo, workspace::undoEdit)
        DocumentIconButton("重做", Icons.AutoMirrored.Outlined.Redo, workspace.canRedo, workspace::redoEdit)
        DocumentIconButton("跳转到行", Icons.Outlined.MyLocation, onClick = onGoToLine)
        Text("行 ${interaction.cursorLine} · 列 ${interaction.cursorColumn}" +
            (if (interaction.selectionCharacters > 0) " · 已选 ${interaction.selectionCharacters} 字符" else "") + " · UTF-8",
            Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DocumentViewerFindBar(mode: DocumentViewerMode, search: DocumentSearch, onSearch: (DocumentSearch) -> Unit,
    results: DocumentSearchResult, matchIndex: Int, replacement: String, onReplacement: (String) -> Unit,
    showReplace: Boolean, onShowReplace: (Boolean) -> Unit, enabled: Boolean, busy: Boolean,
    onSelect: (Int) -> Unit, onClose: () -> Unit, onReplaceCurrent: () -> Unit, onReplaceAll: () -> Unit) {
    val active = mode == DocumentViewerMode.EDIT || enabled
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        OutlinedTextField(search.query, { onSearch(search.copy(query = it)) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("查找文字") }, trailingIcon = { DocumentIconButton("关闭查找", Icons.Outlined.Close, onClick = onClose) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(search.matchCase, { onSearch(search.copy(matchCase = !search.matchCase)) }, label = { Text("Aa") })
            Spacer(Modifier.width(6.dp))
            FilterChip(search.wholeWord, { onSearch(search.copy(wholeWord = !search.wholeWord)) }, label = { Text("整词") })
            Spacer(Modifier.weight(1f))
            Text(if (results.matches.isEmpty()) "0" else "${matchIndex.coerceAtMost(results.matches.lastIndex) + 1}/${results.matches.size}${if (results.truncated) "+" else ""}",
                style = MaterialTheme.typography.labelMedium)
            DocumentIconButton("上一个匹配", Icons.Outlined.KeyboardArrowUp, results.matches.isNotEmpty() && active) { onSelect(matchIndex - 1) }
            DocumentIconButton("下一个匹配", Icons.Outlined.KeyboardArrowDown, results.matches.isNotEmpty() && active) { onSelect(matchIndex + 1) }
        }
        if (mode == DocumentViewerMode.EDIT) {
            TextButton(onClick = { onShowReplace(!showReplace) }) { Text(if (showReplace) "收起替换" else "替换文字") }
            if (showReplace) {
                OutlinedTextField(replacement, onReplacement, Modifier.fillMaxWidth(), label = { Text("替换为") }, singleLine = true)
                Row {
                    TextButton(onClick = onReplaceCurrent, enabled = !busy && results.matches.isNotEmpty()) { Text("替换当前") }
                    TextButton(onClick = onReplaceAll, enabled = !busy && results.matches.isNotEmpty() && !results.truncated) { Text("全部替换") }
                }
            }
        }
    }
}

@Composable
private fun DocumentGoToLineDialog(document: WorkspaceDocument, cursorLine: Int, onJump: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(cursorLine.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("跳转到行") }, text = {
        OutlinedTextField(value, { value = it; error = null }, label = { Text("行号") }, singleLine = true,
            isError = error != null, supportingText = { error?.let { Text(it) } })
    }, confirmButton = { TextButton(onClick = {
        try { onJump(documentLineOffset(document.text, value.toIntOrNull() ?: 0)); onDismiss() }
        catch (failure: IllegalArgumentException) { error = failure.message }
    }) { Text("跳转") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
