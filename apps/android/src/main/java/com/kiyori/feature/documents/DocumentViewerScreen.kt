package com.kiyori.feature.documents

import android.content.ClipData
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.chat.webview.workspace.editor.EDITOR_QUICK_SYMBOLS
import com.kiyori.feature.chat.webview.workspace.editor.EditorInteractionState
import com.kiyori.feature.chat.webview.workspace.editor.NativeCodeEditor
import com.kiyori.feature.files.CategoryDestinationPicker
import com.kiyori.feature.files.FileManagerContentHost
import com.kiyori.feature.files.FileOpenWithDialog
import com.kiyori.feature.files.GallerySourceActions
import com.kiyori.feature.files.components.FileManagerActionDialog
import com.kiyori.feature.files.components.FileManagerCopyConfirmation
import com.kiyori.feature.files.components.FileManagerCopyConflictDialog
import com.kiyori.feature.files.components.FileManagerRenameDialog
import com.kiyori.feature.files.components.FileManagerTransferDetails
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class DocumentViewerPanel { NONE, FILE, TOOLS, IMAGE, READ_MODE, PAGE_LAYOUT, OUTLINE, AI, READING_SETTINGS, NARRATION }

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
    onFileLocation: (String, String?) -> Unit,
    modifier: Modifier = Modifier) {
    val document = workspace.document ?: return
    var requested by rememberSaveable(document.id) { mutableStateOf(DocumentViewerMode.PREVIEW) }
    var immersiveOffice by rememberSaveable(document.id) { mutableStateOf(false) }
    var readerVersionChoice by remember(document.id) { mutableStateOf(false) }
    val context = LocalContext.current
    fun openReader(version: ReaderDocumentVersion) {
        workspace.prepareReaderHandoff(version) { source ->
            com.kiyori.integration.reading.ReaderLauncher.openDocument(context, source.uri, source.mime)
        }
    }
    val mode = documentViewerModeFor(document.kind, document.editable, requested)

    // PPTX 放映模式采用全屏深色剧场视图，独立管理状态栏与翻页手势。
    if (document.kind == DocumentKind.PPTX && mode == DocumentViewerMode.READ) {
        BackHandler { requested = DocumentViewerMode.PREVIEW }
        DocumentOfficePresentationPlayer(
            workspace = workspace,
            onExit = { requested = DocumentViewerMode.PREVIEW },
            modifier = modifier,
        )
        return
    }

    var panel by remember(document.id) { mutableStateOf(DocumentViewerPanel.NONE) }
    var toolsTab by remember(document.id) { mutableStateOf(DocumentOfficeToolTab.START) }
    var officeOutlineTab by remember(document.id) { mutableIntStateOf(0) }
    var officeVolumeTurn by rememberSaveable(document.id) { mutableStateOf(false) }
    var officeAnnotation by remember(document.id) { mutableStateOf(false) }
    var officeTable by remember(document.id) { mutableStateOf(false) }
    var officeHyperlink by remember(document.id) { mutableStateOf(false) }
    var aiInstruction by remember(document.id) { mutableStateOf("") }
    var directoryTab by remember(document.id) { mutableIntStateOf(0) }
    var seekingChapter by remember(document.id) { mutableStateOf(false) }
    var aiAnchor by remember(document.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    val novel = document.kind == DocumentKind.EPUB || document.kind == DocumentKind.TEXT
    val officeReadFlow = document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.READ
    var find by rememberSaveable(document.id) { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var goToLine by remember { mutableStateOf(false) }
    var pageJump by remember { mutableStateOf(false) }
    var cellJump by remember { mutableStateOf(false) }
    var openWith by remember { mutableStateOf(false) }
    var pendingTransferMove by remember { mutableStateOf<Boolean?>(null) }
    var pendingCellLocate by remember(document.id) { mutableStateOf<Pair<Int, String>?>(null) }
    var officeExports by remember { mutableStateOf(false) }
    var pageOutputs by remember { mutableStateOf(false) }
    var voiceSetup by remember(document.id) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingLink by remember(document.id, document.revision) { mutableStateOf<String?>(null) }
    var interaction by remember(document.id) { mutableStateOf(EditorInteractionState()) }
    var editor by remember(document.id) { mutableStateOf<NativeCodeEditor?>(null) }
    var officeKeyboardRequest by remember(document.id) { mutableIntStateOf(0) }
    var officeComposingText by remember(document.id, mode) { mutableStateOf("") }
    var lastWordCount by remember(document.id) { mutableStateOf<Int?>(null) }
    var lastWordTruncated by remember(document.id) { mutableStateOf(false) }
    var liveWordDelta by remember(document.id) { mutableIntStateOf(0) }
    LaunchedEffect(workspace.officeIndex) {
        workspace.officeIndex?.let { index ->
            lastWordCount = index.stats.nonSpaceCharacters
            lastWordTruncated = index.truncated
            liveWordDelta = 0
        }
    }
    val floatingOffice = document.kind.office || document.kind == DocumentKind.PDF
    LaunchedEffect(document.id) { if (floatingOffice) workspace.prepareDocumentInk() }
    val inkPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> workspace.deliverInkPdf(uri) }
    val pagePngPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> workspace.deliverInkPdf(uri) }
    var speechToken by rememberSaveable(document.id) { mutableStateOf<String?>(null) }
    var scanToken by rememberSaveable(document.id) { mutableStateOf<String?>(null) }
    val speechPicker = key(document.id) { rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        speechToken?.let { token -> workspace.finishOfficeTextImport(token,
            if (result.resultCode == android.app.Activity.RESULT_OK) result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null) }
        speechToken = null
    } }
    val scanPicker = key(document.id) { rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        scanToken?.let { token -> if (uri == null) workspace.finishOfficeTextImport(token, null) else workspace.scanOfficeText(token, uri) }
        scanToken = null
    } }
    var search by remember(document.id) { mutableStateOf(DocumentSearch()) }
    // 用户可能粘贴大段文本。替换内容与查找词仅属于当前文档，不进入系统状态 Bundle。
    var replacement by remember(document.id) { mutableStateOf("") }
    var showReplace by remember(document.id) { mutableStateOf(false) }
    var readingError by remember(document.id, document.revision) { mutableStateOf<String?>(null) }
    var preparingReading by remember(document.id, document.revision) { mutableStateOf(document.hasTextBuffer) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val officeImeVisible = WindowInsets.isImeVisible
    val protection = officeProtectionState(workspace)

    // 按需构建办公文本索引（查找、阅读/数据视图、Word 编辑字数浮标、大纲、AI、文件菜单时触发，零打开耗时）。
    LaunchedEffect(document.id, find, mode, panel) {
        if (document.kind.office && (find || mode == DocumentViewerMode.READ ||
                (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT) ||
                panel in setOf(DocumentViewerPanel.OUTLINE, DocumentViewerPanel.AI, DocumentViewerPanel.FILE))) {
            workspace.prepareOfficeIndex()
        }
    }

    val needsReadingProjection = mode == DocumentViewerMode.READ || panel == DocumentViewerPanel.AI
    val parsedSections by produceState(document.content.sections, document.id, document.revision, document.text, needsReadingProjection) {
        if (document.hasTextBuffer && document.revision > 0 && needsReadingProjection) {
            try {
                preparingReading = true
                val parsed = withContext(Dispatchers.Default) {
                    documentTextSections(
                        document.text, document.kind == DocumentKind.MARKDOWN,
                        sectionLimit = if (document.kind == DocumentKind.TEXT) Int.MAX_VALUE else DOCUMENT_SECTION_LIMIT,
                    )
                }
                value = parsed; workspace.updateReadingSections(document.id, document.revision, parsed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalArgumentException) {
                value = emptyList()
                readingError = failure.message ?: "无法生成阅读视图，请检查文档内容"
            } finally {
                preparingReading = false
            }
        } else { preparingReading = false; value = document.content.sections }
    }
    val sections = when {
        officeReadFlow -> workspace.officeIndex?.sections.orEmpty()
        !document.hasTextBuffer -> document.content.sections
        preparingReading || readingError != null -> emptyList()
        else -> parsedSections
    }
    val sectionIndex = document.section.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
    val section = sections.getOrNull(sectionIndex)
    val novelChapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val novelChapter = documentChapterAt(novelChapters, sectionIndex, document.readingCharacter ?: 0)
    val readingScroll = key(document.id) { rememberLazyListState(sectionIndex, document.readingOffset) }
    val visibleSectionIndex by remember(readingScroll) { derivedStateOf { readingScroll.firstVisibleItemIndex } }
    val liveReadingCharacter = remember(document.id) { mutableStateOf<DocumentReadingViewportCharacter?>(null) }
    val sectionLengths = remember(sections) { sections.map { it.textLength } }
    val needsSectionText = panel == DocumentViewerPanel.AI
    val contextSection = sections.getOrNull(
        if (panel == DocumentViewerPanel.AI && novel && mode == DocumentViewerMode.READ) aiAnchor?.first ?: sectionIndex
        else sectionIndex,
    )
    val sectionText by key(contextSection, needsSectionText) {
        produceState("") {
            if (!needsSectionText) return@produceState
            try { value = withContext(Dispatchers.IO) { contextSection?.readText().orEmpty() } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { workspace.reportReadingError(document.id, failure) }
        }
    }
    val aiChapter by produceState<DocumentAiChapter?>(null, document.id, sections, panel, aiAnchor) {
        value = null
        if (panel == DocumentViewerPanel.AI && novel && mode == DocumentViewerMode.READ) {
            try {
                value = withContext(Dispatchers.IO) {
                    documentAiChapter(
                        sections, novelChapters,
                        aiAnchor?.first ?: sectionIndex, aiAnchor?.second ?: document.readingCharacter ?: 0,
                    )
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { workspace.reportReadingError(document.id, failure) }
        }
    }
    val officeIndex = workspace.officeIndex
    val usesEditor = !document.kind.office && document.hasTextBuffer && document.editable &&
        mode != DocumentViewerMode.READ
    val readyForSearch = when {
        document.kind.office -> officeIndex != null
        usesEditor -> true
        else -> !preparingReading && readingError == null && sections.isNotEmpty()
    }
    // produceState 仅更换 effect 的键仍会在首帧暴露旧值。重建整个结果状态，阻断旧偏移和替换。
    val findState by key(document.id, document.revision, document.hasTextBuffer, sections, officeIndex,
        search, find, readyForSearch, usesEditor) {
        val run = find && readyForSearch && search.query.isNotEmpty() &&
            (!document.kind.office || search.query.isNotBlank())
        produceState(DocumentFindState(loading = run)) {
            if (!run) return@produceState
            val options = search
            try {
                delay(120)
                val dispatcher = if (document.hasTextBuffer || document.kind.office) Dispatchers.Default else Dispatchers.IO
                value = withContext(dispatcher) {
                    val checkpoint = Runnable { coroutineContext.ensureActive() }
                    if (document.kind.office) {
                        requireNotNull(officeIndex).findPage(options, checkpoint)
                    } else {
                        val result = DocumentFindPage.scan(document, sections, options, checkpoint)
                        if (!usesEditor && !result.canNavigateReading()) {
                            DocumentFindState(error = "阅读排版与当前正文不一致，请重新进入阅读模式")
                        } else DocumentFindState(page = result)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                value = DocumentFindState(error = "查找未完成，请核对查找词和文档读取状态")
            }
        }
    }
    val page = findState.page
    val officeSearchResults = findState.office
    var matchIndex by remember(document.id, search, findState) { mutableIntStateOf(-1) }

    val navigation = remember(document.id) { DocumentCanvasNavigation() }
    val selectingOfficeText by remember(navigation) { derivedStateOf { navigation.snapshot.selectionEdge != null } }

    // 跨工作表单元格跳转（来自查找或表格移动视图）：等待目标工作表就绪后精准定位高亮单元格。
    LaunchedEffect(pendingCellLocate, navigation.snapshot.facts.index, navigation.snapshot.facts.ready) {
        val target = pendingCellLocate ?: return@LaunchedEffect
        val snap = navigation.snapshot
        if (snap.facts.ready && snap.facts.index == target.first) {
            val result = snap.locate(target.second)
            if (!result.success && result.message != null) notice = result.message
            pendingCellLocate = null
        }
    }

    fun jumpToOfficeMatch(match: DocumentOfficeSearchMatch) {
        val snap = navigation.snapshot
        when (document.kind) {
            DocumentKind.XLSX -> {
                if (mode != DocumentViewerMode.PREVIEW) requested = DocumentViewerMode.PREVIEW
                val cell = match.cellAddress
                if (snap.facts.index != match.partIndex) {
                    if (cell != null) pendingCellLocate = match.partIndex to cell
                    snap.selectPart(match.partIndex)
                } else if (cell != null) {
                    val res = snap.locate(cell)
                    if (!res.success && res.message != null) notice = res.message
                }
            }
            DocumentKind.PPTX -> snap.jumpToPage(match.partIndex)
            DocumentKind.DOCX -> {
                if (mode == DocumentViewerMode.READ) match.readingLocation?.let {
                    immersiveOffice = true
                    workspace.navigateToText(it.section, it.character)
                } else snap.seek(match.progressFraction)
            }
            else -> Unit
        }
    }

    fun selectOfficeMatch(index: Int) {
        if (index !in officeSearchResults.indices) return
        matchIndex = index
        jumpToOfficeMatch(officeSearchResults[index])
    }

    fun selectMatch(index: Int) {
        val result = page ?: return
        if (index !in 0 until result.count || workspace.busy) return
        if (usesEditor) {
            val active = editor ?: return
            val match = result.editorMatch(index)
            active.selectRange(match.start, match.end)
        } else {
            val target = result.location(index)
            workspace.navigateToText(target.section, target.offset)
        }
        matchIndex = index
    }

    val narration = rememberDocumentNarration(document.id, sections, workspace::selectSection,
        onNotice = { notice = it }, onUnconfigured = { voiceSetup = true }, preferences = { workspace.editorPreferences.novel })
    LaunchedEffect(mode) {
        if (mode != DocumentViewerMode.READ) narration.stop()
        if (mode != DocumentViewerMode.EDIT) keyboard?.hide()
    }

    val chrome = remember(document.id, mode) { mutableStateOf(DocumentChromeState()) }
    val threshold = with(LocalDensity.current) { DOCUMENT_CHROME_THRESHOLD.toPx() }
    val onCanvasScroll: (Float, Boolean) -> Unit = { delta, top ->
        if (!seekingChapter) chrome.value = documentChromeAfterScroll(chrome.value, delta, top, threshold,
            revealOnReverse = !(novel && mode == DocumentViewerMode.READ))
    }
    val onCanvasTap: (Boolean) -> Unit = { selecting ->
        chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selecting))
    }
    val busy = workspace.operationInProgress
    val locks = DocumentChromeLocks(
        keyboard = WindowInsets.isImeVisible,
        drawer = panel != DocumentViewerPanel.NONE || seekingChapter || info || goToLine || pageJump || cellJump ||
            openWith || pendingTransferMove != null || officeExports || voiceSetup || pendingLink != null ||
            selectingOfficeText || workspace.inkPreferences.enabled || (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT),
        find = find,
        busy = busy,
    )
    val chromeVisible = chrome.value.resolve(locks)

    val capabilities = DocumentViewerCapabilities(
        kind = document.kind, editable = document.editable,
        busy = workspace.busy, operating = protection.operating,
        saveBlocked = documentSaveBlock(workspace, document, busy), narrating = narration.state.active,
        canUndo = workspace.canUndo, canRedo = workspace.canRedo,
    )
    val shareLocation = remember(document.source, document.environment) { FileManagerLocation(document.source, document.environment) }
    fun visibleNovelCharacter(): Int {
        val index = readingScroll.firstVisibleItemIndex
        val offset = readingScroll.firstVisibleItemScrollOffset
        liveReadingCharacter.value?.takeIf { it.section == index && it.pixelOffset == offset }?.let { return it.character }
        document.readingCharacter?.takeIf { document.section == index && document.readingOffset == offset }?.let { return it }
        val height = readingScroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
        return if (height > 0) ((sections.getOrNull(index)?.textLength ?: 0) *
            (offset.toFloat() / height).coerceIn(0f, 1f)).toInt() else 0
    }
    fun syncNovelPosition() {
        if (novel && mode == DocumentViewerMode.READ) {
            val index = readingScroll.firstVisibleItemIndex
            workspace.saveReadingPosition(document.id, index, readingScroll.firstVisibleItemScrollOffset,
                visibleNovelCharacter())
        }
    }
    fun startPrint() {
        if (workspace.officeFlowLayout || workspace.officeLayoutBusy) {
            notice = "请先在工具的查看面板恢复原始版式，再打印分页文档"
            return
        }
        launchDocumentPrint(context, document, workspace.officeEngine).onFailure {
            notice = it.message ?: "无法发起打印"
        }
    }
    fun launchPageOutput(name: String, extension: String) {
        try { if (extension == "png") pagePngPicker.launch(name) else inkPdfPicker.launch(name) }
        catch (_: android.content.ActivityNotFoundException) { workspace.deliverInkPdf(null); notice = "此设备没有可保存页面输出的文件选择器" }
    }
    fun shareCurrentDocument() {
        val manager = fileManager
        if (manager == null) { notice = "文件管理组件未就绪，暂时无法分享"; return }
        if (document.kind.office) workspace.prepareOfficeShare { manager.shareSourceFiles(listOf(FileManagerLocation(it.absolutePath, null))) }
        else manager.shareSourceFiles(listOf(shareLocation))
    }
    fun startOfficeSpeech(label: String) {
        val token = workspace.beginOfficeTextImport(label) ?: return
        speechToken = token
        try { speechPicker.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PROMPT, label)
        }) } catch (_: android.content.ActivityNotFoundException) {
            workspace.finishOfficeTextImport(token, null); speechToken = null; notice = "此设备没有可用的系统语音输入服务"
        } catch (_: SecurityException) {
            workspace.finishOfficeTextImport(token, null); speechToken = null; notice = "系统语音服务未获准处理本次输入"
        }
    }
    fun startOfficeScan() {
        val token = workspace.beginOfficeTextImport("扫描文本") ?: return
        scanToken = token
        try { scanPicker.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
        catch (_: android.content.ActivityNotFoundException) { workspace.finishOfficeTextImport(token, null); scanToken = null; notice = "此设备没有可用的图片选择器" }
        catch (_: SecurityException) { workspace.finishOfficeTextImport(token, null); scanToken = null; notice = "系统未允许打开本次图片选择器" }
    }

    val onAction: (DocumentViewerAction) -> Unit = { action ->
        when (action) {
            DocumentViewerAction.SAVE_COPY -> onSave()
            DocumentViewerAction.OPENED_DOCUMENTS -> onWindows()
            DocumentViewerAction.SHARE -> shareCurrentDocument()
            DocumentViewerAction.FILE_DRAWER -> panel = DocumentViewerPanel.FILE
            DocumentViewerAction.MODE_EDIT -> {
                immersiveOffice = false
                if (mode == DocumentViewerMode.EDIT) requested = DocumentViewerMode.PREVIEW
                else {
                    if (document.kind != DocumentKind.DOCX) workspace.prepareTextForEditing()
                    requested = DocumentViewerMode.EDIT
                }
            }
            DocumentViewerAction.MODE_READ -> if (document.canReadInLegado) {
                if (document.dirty || document.source.startsWith("draft:")) readerVersionChoice = true
                else openReader(ReaderDocumentVersion.SOURCE)
            } else {
                if (document.kind == DocumentKind.DOCX && mode != DocumentViewerMode.READ) panel = DocumentViewerPanel.READ_MODE
                else {
                    if (document.kind.office) workspace.prepareOfficeIndex()
                    if (mode == DocumentViewerMode.READ) immersiveOffice = false
                    requested = if (mode == DocumentViewerMode.READ) DocumentViewerMode.PREVIEW else DocumentViewerMode.READ
                }
            }
            DocumentViewerAction.AI -> {
                aiInstruction = ""
                aiAnchor = readingScroll.firstVisibleItemIndex to visibleNovelCharacter()
                syncNovelPosition()
                if (document.kind == DocumentKind.PDF) workspace.preparePdfText()
                if (document.kind.office) workspace.prepareOfficeIndex()
                panel = DocumentViewerPanel.AI
            }
            DocumentViewerAction.FIND -> {
                find = !find
                if (find && document.kind.office) workspace.prepareOfficeIndex()
            }
            DocumentViewerAction.TOOLS -> {
                toolsTab = if (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT) DocumentOfficeToolTab.START else DocumentOfficeToolTab.VIEW
                panel = DocumentViewerPanel.TOOLS
            }
            DocumentViewerAction.OUTLINE -> { syncNovelPosition(); directoryTab = 0; officeOutlineTab = 0; panel = DocumentViewerPanel.OUTLINE }
            DocumentViewerAction.NARRATE -> if (novel) {
                syncNovelPosition()
                if (!narration.state.active) narration.start(readingScroll.firstVisibleItemIndex, visibleNovelCharacter())
                panel = DocumentViewerPanel.NARRATION
            } else narration.toggle(sectionIndex, document.readingCharacter ?: 0)
            DocumentViewerAction.PAGE_LAYOUT -> { syncNovelPosition(); panel = DocumentViewerPanel.PAGE_LAYOUT }
            DocumentViewerAction.SETTINGS -> if (mode == DocumentViewerMode.READ) { syncNovelPosition(); panel = DocumentViewerPanel.READING_SETTINGS } else onSettings()
            DocumentViewerAction.UNDO -> if (document.kind == DocumentKind.DOCX) workspace.executeOfficeCommand(".uno:Undo") else workspace.undoEdit()
            DocumentViewerAction.REDO -> if (document.kind == DocumentKind.DOCX) workspace.executeOfficeCommand(".uno:Redo") else workspace.redoEdit()
            DocumentViewerAction.GO_TO_LINE -> goToLine = true
        }
    }

    DocumentOfficeTextImportUi(workspace)
    if (officeTable) DocumentOfficeTableDialog(workspace) { officeTable = false }
    if (officeHyperlink) DocumentOfficeHyperlinkDialog(workspace) { officeHyperlink = false }
    if (officeAnnotation) {
        var text by remember(document.id) { mutableStateOf("") }
        KiyoriAlertDialog(onDismissRequest = { officeAnnotation = false }, title = { Text("插入文档批注") }, text = {
            KiyoriOutlinedTextField(text, { if (it.length <= 16384 && '\u0000' !in it) text = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 7,
                label = { Text("批注内容") })
        }, confirmButton = { TextButton(onClick = {
            if (workspace.executeOfficeCommand(".uno:InsertAnnotation", mapOf("Text" to DocumentOfficeArgument.Text(text)))) {
                officeAnnotation = false; keyboard?.hide()
            }
        }, enabled = !busy && text.isNotBlank()) { Text("插入") } },
            dismissButton = { TextButton(onClick = { officeAnnotation = false }) { Text("取消") } })
    }
    if (readerVersionChoice) KiyoriAlertDialog(
        onDismissRequest = { readerVersionChoice = false },
        icon = { Icon(Icons.Outlined.MenuBook, null) },
        title = { Text("选择阅读版本") },
        text = { Text("当前编辑内容尚未另存。选择要交给阅读器的版本；阅读不会保存或丢弃这里的修改。") },
        confirmButton = {
            TextButton(onClick = { readerVersionChoice = false; openReader(ReaderDocumentVersion.EDITOR) },
                enabled = !workspace.busy && document.hasTextBuffer) { Text("阅读当前编辑内容") }
        },
        dismissButton = {
            Row {
                if (!document.source.startsWith("draft:")) TextButton(
                    onClick = { readerVersionChoice = false; openReader(ReaderDocumentVersion.SOURCE) },
                    enabled = !workspace.busy,
                ) { Text("阅读原文档") }
                TextButton(onClick = { readerVersionChoice = false }) { Text("取消") }
            }
        },
    )

    val systemDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val paper = remember(workspace.editorPreferences.paper, workspace.editorPreferences.novel, systemDark, mode, novel) {
        if (mode != DocumentViewerMode.READ) null else if (novel) workspace.editorPreferences.novel.colors()
        else documentPaperColors(documentPaperThemeFor(workspace.editorPreferences.paper, systemDark))
    }
    val decorView = LocalView.current
    val keepAwake = workspace.editorPreferences.keepScreenOn
    DisposableEffect(decorView, keepAwake) {
        val previous = decorView.keepScreenOn
        if (keepAwake) decorView.keepScreenOn = true
        onDispose { if (keepAwake) decorView.keepScreenOn = previous }
    }
    val window = (decorView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    val brightness = workspace.editorPreferences.brightness.takeIf { mode == DocumentViewerMode.READ } ?: -1f
    DisposableEffect(window, brightness) {
        val previous = window?.attributes?.screenBrightness
        if (window != null && brightness >= 0) window.attributes = window.attributes.apply { screenBrightness = brightness.coerceAtLeast(.02f) }
        onDispose { if (window != null && previous != null) window.attributes = window.attributes.apply { screenBrightness = previous } }
    }

    fun leaveMode() {
        keyboard?.hide()
        editor?.clearFocus()
        if (immersiveOffice) { immersiveOffice = false; requested = DocumentViewerMode.PREVIEW; chrome.value = DocumentChromeState() }
        else documentViewerBack(mode)?.let { requested = it } ?: onHome()
    }
    BackHandler(enabled = panel != DocumentViewerPanel.NONE || find || mode != DocumentViewerMode.PREVIEW || immersiveOffice) {
        when {
            panel != DocumentViewerPanel.NONE -> { if (panel == DocumentViewerPanel.AI) workspace.cancelAi(); panel = DocumentViewerPanel.NONE }
            find -> find = false
            else -> leaveMode()
        }
    }
    LaunchedEffect(notice) { if (notice != null) { kotlinx.coroutines.delay(4000); notice = null } }

    DocumentViewerScaffold(
        chromeVisible,
        modifier = modifier.onPreviewKeyEvent { event ->
            if (officeVolumeTurn && document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.PREVIEW &&
                panel == DocumentViewerPanel.NONE && event.type == KeyEventType.KeyDown && navigation.snapshot.facts.ready
            ) {
                when (event.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                        navigation.snapshot.invoke(DocumentNavigationAction.PREVIOUS)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        navigation.snapshot.invoke(DocumentNavigationAction.NEXT)
                        true
                    }
                    else -> false
                }
            } else false
        },
        readingPaper = paper.takeIf { novel },
        floatingOffice = floatingOffice,
        imeAwareBottom = mode == DocumentViewerMode.EDIT && document.kind != DocumentKind.DOCX,
        hideStatusBar = (novel && mode == DocumentViewerMode.READ && workspace.editorPreferences.novel.hideStatusBar) || (immersiveOffice && !chromeVisible),
        hideNavigationBar = novel && mode == DocumentViewerMode.READ && workspace.editorPreferences.novel.hideNavigationBar,
        topBar = {
            DocumentViewerTopChrome(
                title = document.name,
                subtitle = if (novel && mode == DocumentViewerMode.READ && !document.dirty && !document.saveUnknown)
                    "第 ${novelChapter + 1} / ${novelChapters.size.coerceAtLeast(1)} 章 · ${novelChapters.getOrNull(novelChapter)?.title.orEmpty()}"
                else documentViewerSubtitle(document, protection, mode, sections.size, sectionIndex, section, navigation.snapshot),
                onBack = ::leaveMode, backEnabled = !busy, openedCount = workspace.openedDocuments.size,
                actions = documentViewerTopActions(capabilities, workspace.openedDocuments.size, mode),
                onAction = onAction, onBlocked = { notice = it },
                iconOnly = floatingOffice || mode == DocumentViewerMode.EDIT,
                secondRow = when {
                    officeReadFlow && workspace.officeIndex?.truncated == true -> { {
                        Text(DOCUMENT_OFFICE_TRUNCATION_NOTICE, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    mode == DocumentViewerMode.EDIT && document.kind == DocumentKind.DOCX -> null
                    mode == DocumentViewerMode.EDIT -> { {
                        DocumentViewerEditorIdentity(
                            document = document,
                            interaction = interaction,
                            softWrap = workspace.softWrap,
                            onToggleSoftWrap = { workspace.setReadingPreferences(wrap = !workspace.softWrap) },
                            onGoToLine = { goToLine = true },
                        )
                    } }
                    documentViewerHasSheetTabs(document.kind) && mode == DocumentViewerMode.PREVIEW -> { {
                        DocumentViewerPartTabs(navigation.snapshot) { notice = it }
                    } }
                    else -> null
                },
                findBar = if (find) { {
                    if (document.kind.office) {
                        DocumentOfficeFindBar(
                            search = search,
                            onSearch = { search = it },
                            loading = findState.loading || (workspace.officeIndexLoading && officeIndex == null),
                            error = workspace.officeIndexError ?: findState.error, truncated = officeIndex?.truncated == true,
                            moreMatches = findState.officeMore,
                            matches = officeSearchResults,
                            matchIndex = matchIndex,
                            onSelect = ::selectOfficeMatch,
                            onClose = { find = false },
                        )
                    } else {
                        DocumentViewerFindBar(
                            mode, search, { search = it }, findState, matchIndex,
                            replacement, { replacement = it }, showReplace, { showReplace = it },
                            enabled = !workspace.busy && readyForSearch && (!usesEditor || editor != null),
                            onSelect = ::selectMatch, onClose = { find = false },
                            onReplace = { index -> page?.let { workspace.replaceMatches(it, replacement, index) } },
                        )
                    }
                } } else null,
            )
        },
        bottomBar = {
            if (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT) DocumentOfficeEditBar(
                enabled = !busy && navigation.snapshot.facts.ready,
                onCommand = { workspace.executeOfficeCommand(it) },
                onFit = { workspace.requestOfficeMobileLayout(!workspace.officeFlowLayout) },
                mobileLayout = workspace.officeFlowLayout,
                layoutBusy = workspace.officeLayoutBusy,
                onTools = { targetTab -> toolsTab = targetTab; panel = DocumentViewerPanel.TOOLS },
                onKeyboard = { if (officeImeVisible) keyboard?.hide() else officeKeyboardRequest++ },
                onAi = { onAction(DocumentViewerAction.AI) },
                onImage = { panel = DocumentViewerPanel.IMAGE },
                onTable = { officeTable = true },
                onHyperlink = { officeHyperlink = true },
                onStats = { info = true },
                wordCountLabel = (workspace.officeIndex?.let { index ->
                    "全文: ${index.stats.nonSpaceCharacters}${if (index.truncated) "+" else ""}"
                } ?: lastWordCount?.let { base ->
                    val approx = (base + liveWordDelta).coerceAtLeast(0)
                    "全文: $approx${if (lastWordTruncated) "+" else ""}"
                }),
                keyboardVisible = officeImeVisible,
                onTypedCommand = { name, args -> workspace.executeOfficeCommand(name, args) },
                onAnnotation = { officeAnnotation = true },
                onSpeech = ::startOfficeSpeech, onOcr = ::startOfficeScan,
                onMindMap = { onAction(DocumentViewerAction.AI); aiInstruction = "根据本文生成有依据的章节提纲与可复制的 Mermaid 脑图，不添加原文没有的信息。" },
                onDraw = { workspace.updateInkPreferences(workspace.inkPreferences.copy(enabled = true)) },
            ) else DocumentViewerBottomChrome(
                documentViewerBottomItems(capabilities, mode), onAction, { notice = it },
                floating = floatingOffice,
                hideMainBarOnIme = mode == DocumentViewerMode.EDIT && document.kind != DocumentKind.DOCX,
                contextRow = when (documentViewerContextRow(document.kind, mode, narrating = narration.state.active)) {
                    DocumentViewerContextRow.CHAPTER -> { {
                        if (novel) DocumentNovelProgressRow(workspace, sections, readingScroll,
                            liveCharacter = { liveReadingCharacter.value }, onSeeking = { seekingChapter = it; if (it) narration.stop() })
                        else DocumentViewerChapterRow(sections.size, sectionIndex, section, sectionLengths,
                            readingScroll, workspace::selectSection)
                    } }
                    DocumentViewerContextRow.EDIT_TOOLS -> { {
                        if (workspace.editorPreferences.symbolBar) {
                            DocumentViewerEditQuickBar(
                                enabled = !busy && editor != null,
                                isMarkdown = document.kind == DocumentKind.MARKDOWN,
                                canUndo = capabilities.canUndo && !busy,
                                canRedo = capabilities.canRedo && !busy,
                                onUndo = workspace::undoEdit,
                                onRedo = workspace::redoEdit,
                                onHideKeyboard = { keyboard?.hide(); editor?.clearFocus() },
                                onSymbol = { editor?.insertSymbol(it) },
                            )
                        }
                    } }
                    DocumentViewerContextRow.OFFICE_EDIT -> null
                    DocumentViewerContextRow.NARRATION -> { {
                        DocumentViewerNarrationRow(narration.state, narration::pause, narration::resume,
                            narration::setRate, narration::stop)
                    } }
                    DocumentViewerContextRow.SHEET -> { {
                        DocumentViewerNavigationRow(document.kind, navigation) { notice = it }
                    } }
                    DocumentViewerContextRow.NONE -> null
                },
            )
        },
    ) { padding, readingPadding ->
        Box(Modifier.fillMaxSize().then(if (novel && paper != null) Modifier.background(Color(paper.background)) else Modifier)) {
            if (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT) DocumentOfficeInput(
                request = officeKeyboardRequest,
                onText = { committed ->
                    workspace.commitOfficeText(committed).also { admitted ->
                        if (admitted) liveWordDelta += committed.count { !it.isWhitespace() }
                    }
                },
                onCommand = { cmd ->
                    workspace.executeOfficeCommand(cmd).also { admitted ->
                        if (admitted && (cmd == ".uno:SwBackspace" || cmd == ".uno:Delete")) liveWordDelta--
                    }
                },
                onComposingChanged = { officeComposingText = it },
            )
            val inset = Modifier.fillMaxSize().padding(padding)
            when {
                document.kind == DocumentKind.XLSX && mode == DocumentViewerMode.READ -> {
                    DocumentOfficeSheetReaderView(
                        workspace = workspace,
                        activePart = navigation.snapshot.facts.index,
                        onSelectPart = { workspace.selectOfficePart(it) },
                        onJumpToCell = { sheetIdx, cellRef ->
                            requested = DocumentViewerMode.PREVIEW
                            pendingCellLocate = sheetIdx to cellRef
                            if (navigation.snapshot.facts.index != sheetIdx) workspace.selectOfficePart(sheetIdx)
                        },
                        onExit = { requested = DocumentViewerMode.PREVIEW },
                        modifier = inset,
                    )
                }
                officeReadFlow -> {
                    if (workspace.officeIndexLoading && sections.isEmpty()) {
                        Box(inset, Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator()
                                Text("正在排版适应手机阅读视图…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } else if (sections.isEmpty()) {
                        Box(inset, Alignment.Center) {
                            Text(workspace.officeIndexError ?: "当前文档没有可重排的正文内容", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (!immersiveOffice) {
                        DocumentOfficeVisualReader(
                            documentName = document.name,
                            sections = sections,
                            stats = workspace.officeIndex?.stats,
                            outlineCount = workspace.officeIndex?.outline?.size ?: 0,
                            contentPadding = padding,
                            onRead = { workspace.selectSection(it); immersiveOffice = true },
                            onAi = { aiInstruction = "分析本文重点与章节关系，依据原文建立结构化提纲，不添加原文没有的信息。"; panel = DocumentViewerPanel.AI },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        DocumentReadingCanvas(
                            workspace, document, sections, sectionIndex, readingScroll, findState.highlights,
                            narrationRange = narration.state.range.takeIf { narration.state.active },
                            narrationSection = narration.state.section.takeIf { narration.state.active },
                            paper = paper, onLink = { pendingLink = it },
                            onScroll = onCanvasScroll,
                            onTap = { if (!seekingChapter) chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selectingText = false)) },
                            onVisibleCharacter = { liveReadingCharacter.value = it },
                            readingWidth = workspace.editorPreferences.readingWidth,
                            readingMargin = workspace.editorPreferences.readingMargin,
                            contentPadding = readingPadding,
                            viewportInset = padding.calculateTopPadding(),
                            viewportBottomInset = padding.calculateBottomPadding(),
                            inputEnabled = panel == DocumentViewerPanel.NONE && !seekingChapter && !find,
                            onPageTurn = { if (narration.state.active) narration.stop() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                document.kind.office -> DocumentOfficeContent(
                    workspace = workspace,
                    onHome = onHome,
                    navigation = navigation,
                    showZipper = documentViewerHasZipper(document.kind, mode),
                    onScroll = onCanvasScroll,
                    onTap = onCanvasTap,
                    modifier = if (document.kind == DocumentKind.DOCX) Modifier.fillMaxSize()
                        .padding(top = padding.calculateTopPadding()) else inset,
                    bottomInset = if (document.kind == DocumentKind.DOCX) padding.calculateBottomPadding() else 0.dp,
                    editMode = document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT,
                    onRequestKeyboard = { officeKeyboardRequest++ },
                    composingText = if (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT) officeComposingText else "",
                    onRequestPageJump = { if (navigation.snapshot.facts.count > 1) pageJump = true },
                    onSelectionCommand = { cmd, args -> workspace.executeOfficeCommand(cmd, args) },
                    onSelectionAnnotation = { officeAnnotation = true },
                )
                document.kind == DocumentKind.PDF -> DocumentPdfReader(
                    file = document.snapshot,
                    initialPage = document.section,
                    onPageChanged = workspace::selectPdfPage,
                    navigation = navigation,
                    busy = busy,
                    onScroll = onCanvasScroll,
                    onTap = onCanvasTap,
                    modifier = inset,
                    onRequestPageJump = { if (navigation.snapshot.facts.count > 1) pageJump = true },
                    ink = workspace.inkState, inkPreferences = workspace.inkPreferences,
                    onInkStroke = workspace::addInkStroke, onEraseInk = workspace::eraseInkStroke,
                )
                document.editable && mode != DocumentViewerMode.READ && (document.hasTextBuffer || mode == DocumentViewerMode.EDIT) ->
                    DocumentTextCodeCanvas(workspace, document, readOnly = mode != DocumentViewerMode.EDIT,
                        onEditor = { editor = it }, onInteraction = { interaction = it }, modifier = inset)
                preparingReading -> Box(inset, Alignment.Center) { CircularProgressIndicator() }
                readingError != null -> Text(readingError.orEmpty(), Modifier.padding(padding).padding(24.dp), color = MaterialTheme.colorScheme.error)
                else -> DocumentReadingCanvas(
                    workspace, document, sections, sectionIndex, readingScroll, findState.highlights,
                    narrationRange = narration.state.range.takeIf { narration.state.active },
                    narrationSection = narration.state.section.takeIf { narration.state.active },
                    paper = paper, onLink = { pendingLink = it },
                    onScroll = onCanvasScroll,
                    onTap = { if (!seekingChapter) chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selectingText = false)) },
                    onVisibleCharacter = { liveReadingCharacter.value = it },
                    readingWidth = workspace.editorPreferences.readingWidth.takeIf { mode == DocumentViewerMode.READ && !novel },
                    readingMargin = workspace.editorPreferences.readingMargin,
                    contentPadding = if (novel && mode == DocumentViewerMode.READ) PaddingValues(
                        top = workspace.editorPreferences.novel.let { if (it.info.headerVisible(it)) documentNovelInfoHeight(it, true) else 0.dp },
                        bottom = workspace.editorPreferences.novel.let { if (it.info.footerVisible(it)) documentNovelInfoHeight(it, false) else 0.dp })
                    else readingPadding,
                    viewportInset = if (novel && mode == DocumentViewerMode.READ) 0.dp else padding.calculateTopPadding(),
                    viewportBottomInset = if (novel && mode == DocumentViewerMode.READ) 0.dp else padding.calculateBottomPadding(),
                    inputEnabled = panel == DocumentViewerPanel.NONE && !seekingChapter && !find,
                    onPageTurn = { if (narration.state.active) narration.stop() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding())) {
                workspace.error?.let { DocumentFeedback(it, error = true, onDismiss = workspace::dismissError) }
                workspace.message?.let { DocumentFeedback(it, error = false, onDismiss = workspace::dismissMessage) }
                notice?.let { DocumentFeedback(it, error = false, onDismiss = { notice = null }) }
            }
            if (!chromeVisible && novel && mode == DocumentViewerMode.READ && sections.isNotEmpty() &&
                workspace.editorPreferences.novel.let { it.info.headerVisible(it) }) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = padding.calculateTopPadding())) {
                    DocumentNovelProgressStrip(workspace, sections, readingScroll, header = true) { liveReadingCharacter.value }
                }
            }
            if (!chromeVisible && novel && mode == DocumentViewerMode.READ && sections.isNotEmpty() &&
                workspace.editorPreferences.novel.let { it.info.footerVisible(it) }) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    DocumentNovelProgressStrip(workspace, sections, readingScroll) { liveReadingCharacter.value }
                }
            }
        }
    }

    if (panel == DocumentViewerPanel.OUTLINE && novel) Dialog(
        onDismissRequest = { panel = DocumentViewerPanel.NONE },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        KiyoriDialogOwnsScrim()
        DocumentReaderTheme(paper) {
            DocumentReaderDialogStyle(workspace)
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    DocumentNovelDirectory(workspace, sections, visibleSectionIndex, directoryTab,
                        selectedCharacter = visibleNovelCharacter(),
                        onSelect = { index, offset -> narration.stop(); workspace.navigateToText(index, offset); panel = DocumentViewerPanel.NONE },
                        onBookmark = { narration.stop(); workspace.jumpToBookmark(it) },
                        onDismiss = { panel = DocumentViewerPanel.NONE })
                }
            }
        }
    }
    if (panel == DocumentViewerPanel.PAGE_LAYOUT && novel) DocumentReaderTheme(paper) {
        var exitAfterClose by remember { mutableStateOf(false) }
        KiyoriModalBottomDrawer(
            onDismissRequest = { panel = DocumentViewerPanel.NONE; if (exitAfterClose) requested = DocumentViewerMode.PREVIEW },
            modifier = Modifier.fillMaxSize(),
        ) { dismiss ->
            DocumentReaderDialogStyle(workspace)
            DocumentNovelStyleDrawer(
                workspace = workspace,
                onExit = { exitAfterClose = true; dismiss() },
                onDismiss = dismiss,
            )
        }
    }
    val readingBottomPanel = novel && panel in setOf(DocumentViewerPanel.READING_SETTINGS, DocumentViewerPanel.NARRATION, DocumentViewerPanel.AI) &&
        (panel != DocumentViewerPanel.AI || mode == DocumentViewerMode.READ)
    if (readingBottomPanel) DocumentReaderTheme(paper) {
        var settingsGroup by rememberSaveable { mutableStateOf<String?>(null) }
        var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
        val dismiss: () -> Unit = {
            if (panel == DocumentViewerPanel.AI) workspace.cancelAi()
            panel = DocumentViewerPanel.NONE
            afterClose?.invoke()
        }
        KiyoriModalBottomDrawer(
            onDismissRequest = dismiss,
            confirmDismiss = {
                if (panel == DocumentViewerPanel.READING_SETTINGS && settingsGroup != null) {
                    workspace.cancelEditorPreferencePreview(); settingsGroup = null; false
                } else true
            },
            modifier = Modifier.fillMaxSize(),
        ) { closeDrawer ->
            DocumentReaderDialogStyle(workspace)
            when (panel) {
                DocumentViewerPanel.READING_SETTINGS -> DocumentNovelSettings(workspace,
                    onAppearance = { panel = DocumentViewerPanel.PAGE_LAYOUT },
                    onSearch = { directoryTab = 2; panel = DocumentViewerPanel.OUTLINE },
                    onVoice = {
                        afterClose = { narration.stop(); if (onOpenVoiceSettings != null) onOpenVoiceSettings() else voiceSetup = true }
                        settingsGroup = null; closeDrawer()
                    },
                    onWorkbenchSettings = { afterClose = onSettings; settingsGroup = null; closeDrawer() },
                    onDismiss = { settingsGroup = null; closeDrawer() },
                    group = settingsGroup, onGroupChange = { settingsGroup = it })
                DocumentViewerPanel.NARRATION -> DocumentNovelNarrationDrawer(workspace, sections, narration,
                    onDirectory = { directoryTab = 0; panel = DocumentViewerPanel.OUTLINE },
                    onSettings = {
                        afterClose = { narration.stop(); if (onOpenVoiceSettings != null) onOpenVoiceSettings() else voiceSetup = true }
                        closeDrawer()
                    },
                    onDismiss = closeDrawer)
                DocumentViewerPanel.AI -> DocumentAiPanel(workspace, sectionText, interaction,
                    onClose = closeDrawer, modifier = Modifier.fillMaxHeight(),
                    novelReading = mode == DocumentViewerMode.READ, readingChapter = aiChapter, readingAnchor = aiAnchor)
                else -> Unit
            }
        }
    }
    if (panel != DocumentViewerPanel.NONE && !readingBottomPanel && !(novel && panel in setOf(DocumentViewerPanel.OUTLINE, DocumentViewerPanel.PAGE_LAYOUT))) DocumentReaderTheme(paper.takeIf { novel }) {
        KiyoriModalBottomDrawer(onDismissRequest = {
            if (panel == DocumentViewerPanel.AI) workspace.cancelAi()
            panel = DocumentViewerPanel.NONE
        }) { dismiss ->
            if (novel && mode == DocumentViewerMode.READ) DocumentReaderDialogStyle(workspace)
            when (panel) {
                DocumentViewerPanel.FILE -> DocumentFileActionsDrawer(
                    workspace = workspace,
                    document = document,
                    onWindows = { dismiss(); onWindows() },
                    usage = workspace.officeExportUsage.takeIf { document.kind.office },
                    pageCount = navigation.snapshot.facts.count,
                    onDismiss = dismiss,
                    onPdf = { dismiss(); workspace.prepareInkPdf { launchPageOutput(it, "pdf") } },
                    onImage = { dismiss(); workspace.preparePageImage(navigation.snapshot.facts.index) { launchPageOutput(it, "png") } },
                    onOutputs = { dismiss(); pageOutputs = true },
                    onAi = { instruction -> onAction(DocumentViewerAction.AI); aiInstruction = instruction },
                    onTools = {
                        toolsTab = if (document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT) DocumentOfficeToolTab.START else DocumentOfficeToolTab.VIEW
                        panel = DocumentViewerPanel.TOOLS
                    },
                    onAction = { action ->
                        dismiss()
                        when (action) {
                            DocumentFileAction.SAVE_COPY -> onSave()
                            DocumentFileAction.FIND -> {
                                find = true
                                if (document.kind.office) workspace.prepareOfficeIndex()
                            }
                            DocumentFileAction.SHARE -> shareCurrentDocument()
                            DocumentFileAction.INFO -> info = true
                            DocumentFileAction.LOCATION -> workspace.openSourceLocation(document.id, onFileLocation)
                            DocumentFileAction.OPEN_WITH ->
                                if (fileManager == null) notice = "文件管理组件未就绪，暂时无法选择打开方式"
                                else openWith = true
                            DocumentFileAction.RENAME ->
                                if (fileManager == null) notice = "文件管理组件未就绪，暂时无法重命名"
                                else fileManager.beginSourceAction(listOf(shareLocation), FileManagerActionKind.RENAME)
                            DocumentFileAction.MOVE ->
                                if (fileManager == null) notice = "文件管理组件未就绪，暂时无法移动"
                                else pendingTransferMove = true
                            DocumentFileAction.COPY ->
                                if (fileManager == null) notice = "文件管理组件未就绪，暂时无法复制"
                                else pendingTransferMove = false
                            DocumentFileAction.PRINT -> startPrint()
                            DocumentFileAction.CLOSE -> onClose()
                        }
                    },
                    onBlocked = { notice = it },
                )
                DocumentViewerPanel.TOOLS -> if (floatingOffice) DocumentOfficeToolsDrawer(
                    workspace = workspace,
                    document = document,
                    mode = mode,
                    navigation = navigation.snapshot,
                    initialTab = toolsTab,
                    volumeTurn = officeVolumeTurn,
                    onToggleVolumeTurn = { officeVolumeTurn = it },
                    onStats = { info = true },
                    onOutline = { initialOutlineTab ->
                        officeOutlineTab = initialOutlineTab
                        workspace.prepareOfficeIndex()
                        panel = DocumentViewerPanel.OUTLINE
                    },
                    onPageJump = { pageJump = true },
                    onPrint = ::startPrint,
                    onExport = onSave,
                    onEnterEdit = { onAction(DocumentViewerAction.MODE_EDIT) },
                    onEnterRead = {
                        workspace.prepareOfficeIndex()
                        requested = DocumentViewerMode.READ
                        immersiveOffice = false
                    },
                    onEnterImmersiveRead = {
                        workspace.prepareOfficeIndex()
                        requested = DocumentViewerMode.READ
                        immersiveOffice = true
                    },
                    onKeyboard = { officeKeyboardRequest++ },
                    onImage = { panel = DocumentViewerPanel.IMAGE },
                    onTable = { dismiss(); officeTable = true },
                    onExportInk = { workspace.prepareInkPdf { launchPageOutput(it, "pdf") } },
                    onAnnotation = { officeAnnotation = true },
                    onHyperlink = { dismiss(); officeHyperlink = true },
                    onSpeech = { label -> dismiss(); startOfficeSpeech(label) },
                    onOcr = { dismiss(); startOfficeScan() },
                    onAi = { instruction -> onAction(DocumentViewerAction.AI); aiInstruction = instruction },
                    onNarrate = { onAction(DocumentViewerAction.NARRATE) },
                    onFind = { onAction(DocumentViewerAction.FIND); dismiss() },
                    onDismiss = dismiss,
                ) else DocumentToolsDrawer(
                    workspace = workspace,
                    document = document,
                    mode = mode,
                    navigationSnapshot = navigation.snapshot,
                    officeSelection = navigation.snapshot.selectionEdge,
                    canSelectOfficeText = navigation.snapshot.canSelectText,
                    onOfficeSelection = navigation.snapshot.selectTextMode,
                    onGoToLine = { goToLine = true },
                    onOfficeExports = { officeExports = true },
                    onExportCopy = onSave,
                    onOpenOffice = onOpenOffice,
                    onSettings = onSettings,
                    onPdfText = { workspace.preparePdfText(); panel = DocumentViewerPanel.AI },
                    onPrint = ::startPrint,
                    onOpenOutline = {
                        if (document.kind.office) workspace.prepareOfficeIndex()
                        panel = DocumentViewerPanel.OUTLINE
                    },
                    onOpenPageJump = { pageJump = true },
                    onOpenCellJump = { cellJump = true },
                    onOpenStats = { info = true },
                    onEnterEdit = { onAction(DocumentViewerAction.MODE_EDIT) },
                    onEnterRead = { onAction(DocumentViewerAction.MODE_READ) },
                    onDismiss = dismiss,
                )
                DocumentViewerPanel.IMAGE -> DocumentOfficeImageDrawer(workspace, dismiss) { notice = it }
                DocumentViewerPanel.READ_MODE -> DocumentOfficeReadModeDrawer(
                    visual = mode == DocumentViewerMode.READ && !immersiveOffice, immersive = immersiveOffice,
                    onVisual = { workspace.prepareOfficeIndex(); requested = DocumentViewerMode.READ; immersiveOffice = false; dismiss() },
                    onImmersive = { workspace.prepareOfficeIndex(); requested = DocumentViewerMode.READ; immersiveOffice = true; dismiss() },
                    onDismiss = dismiss,
                )
                DocumentViewerPanel.PAGE_LAYOUT -> DocumentReadingLayoutDrawer(workspace,
                    onExitReading = { requested = DocumentViewerMode.PREVIEW },
                    onOutline = { panel = DocumentViewerPanel.OUTLINE }, onDismiss = dismiss)
                DocumentViewerPanel.OUTLINE -> when {
                    document.kind.office -> DocumentOfficeOutlineDrawer(
                        workspace = workspace,
                        document = document,
                        activeIndex = navigation.snapshot.facts.index,
                        initialTab = officeOutlineTab,
                        onSelectOutline = { item ->
                            when (document.kind) {
                                DocumentKind.XLSX -> navigation.snapshot.selectPart(item.partIndex)
                                DocumentKind.PPTX -> navigation.snapshot.jumpToPage(item.partIndex)
                                DocumentKind.DOCX -> {
                                    if (mode == DocumentViewerMode.READ) {
                                        item.readingOffset?.let { workspace.officeIndex?.readingLocationAt(it) }?.let {
                                            immersiveOffice = true
                                            workspace.navigateToText(it.section, it.character)
                                        }
                                    } else {
                                        navigation.snapshot.seek(item.progressFraction)
                                    }
                                }
                                else -> Unit
                            }
                        },
                        onSelectBookmark = { bookmark ->
                            if (document.kind == DocumentKind.DOCX && mode != DocumentViewerMode.READ) {
                                workspace.prepareOfficeIndex()
                                requested = DocumentViewerMode.READ
                                immersiveOffice = true
                            }
                            workspace.jumpToBookmark(bookmark)
                        },
                        onDismiss = dismiss,
                    )
                    novel -> DocumentNovelDirectory(workspace, sections, visibleSectionIndex, directoryTab,
                        selectedCharacter = visibleNovelCharacter(),
                        onSelect = { index, offset -> narration.stop(); workspace.navigateToText(index, offset); dismiss() },
                        onBookmark = { narration.stop(); workspace.jumpToBookmark(it) }, onDismiss = dismiss)
                    else -> DocumentOutlinePanel(workspace, sections, sectionIndex,
                        onSelect = { index, offset -> narration.stop(); workspace.navigateToText(index, offset); dismiss() },
                        onBookmark = { narration.stop(); workspace.jumpToBookmark(it) }, onDismiss = dismiss)
                }
                DocumentViewerPanel.READING_SETTINGS, DocumentViewerPanel.NARRATION -> Unit
                DocumentViewerPanel.AI -> DocumentAiPanel(
                    workspace, sectionText, interaction,
                    onClose = { workspace.cancelAi(); dismiss() }, modifier = Modifier.fillMaxHeight(),
                    novelReading = novel && mode == DocumentViewerMode.READ, readingChapter = aiChapter, readingAnchor = aiAnchor,
                    officeActivePart = navigation.snapshot.facts.index,
                    initialInstruction = aiInstruction,
                )
                DocumentViewerPanel.NONE -> Unit
            }
        }
    }

    if (officeExports) DocumentOfficeExportsDialog(workspace) { officeExports = false }
    if (pageOutputs) DocumentPageOutputsDialog(workspace, onSave = ::launchPageOutput,
        onOfficeCopies = { pageOutputs = false; officeExports = true }, onDismiss = { pageOutputs = false })
    if (pageJump && navigation.snapshot.facts.count > 1) DocumentOfficePageJumpDialog(
        currentPage = navigation.snapshot.facts.index,
        totalPages = navigation.snapshot.facts.count,
        onJump = { navigation.snapshot.jumpToPage(it) },
        onDismiss = { pageJump = false },
    )
    if (cellJump) DocumentViewerCellDialog(
        snapshot = navigation.snapshot,
        onDismiss = { cellJump = false },
        onNotice = { notice = it },
    )
    if (voiceSetup) KiyoriAlertDialog(onDismissRequest = { voiceSetup = false },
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
    if (info) DocumentInformationDialog(document, workspace, navigation.snapshot.facts.count) { info = false }
    if (goToLine) DocumentGoToLineDialog(document, interaction.cursorLine, { offset -> editor?.selectRange(offset, offset) }) { goToLine = false }

    // 复用原文件管理的所有外部打开、重命名、移动、复制与冲突确认流
    fileManager?.let { manager ->
        FileManagerContentHost(manager, onOpenWebLink, imageActions = GallerySourceActions(settings = onSettings))
        if (openWith) {
            FileOpenWithDialog(
                name = document.name,
                onDismiss = { openWith = false },
                onOpen = { openMode ->
                    openWith = false
                    manager.openSourceFile(document.source, document.name, document.environment, openMode)
                },
            )
        }
        pendingTransferMove?.let { move ->
            CategoryDestinationPicker(manager.categoryCatalog.allIndex.root, move, { pendingTransferMove = null }) { destination ->
                manager.prepareSourceTransfer(listOf(shareLocation), destination, move)
                pendingTransferMove = null
            }
        }
        if (!manager.imageViewerActive) {
            FileManagerActionDialog(
                manager.actionState, !busy && !manager.isWriting, manager::dismissAction,
                manager::updateActionName, manager::confirmContextAction, manager::readActionInspection,
                manager::stopActionAfterCurrent, { manager.dismissAction() },
            ) { value ->
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("文件信息", value))) }
            }
            FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
            FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
                onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
                onOpenDestination = { manager.showTransferDetails = false })
            FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination,
                manager::resolveTransferConflict, manager::stopTransferAfterCurrent, manager.transferState.move)
            FileManagerRenameDialog(manager.renameState, manager::updateRenameName, manager::confirmRename, manager::dismissRename)
        }
    }

    pendingLink?.let { target ->
        val problem = remember(target) { runCatching { documentWebLink(target) }.exceptionOrNull()?.message }
        KiyoriAlertDialog(onDismissRequest = { pendingLink = null }, title = { Text("打开文档中的链接") }, text = {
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
        !document.hasTextBuffer -> "请先进入编辑模式，再保存修改后的副本"
        else -> null
    }
}

private fun documentViewerSubtitle(
    document: WorkspaceDocument,
    protection: DocumentOfficeProtection,
    mode: DocumentViewerMode,
    sectionCount: Int,
    sectionIndex: Int,
    section: DocumentSection?,
    nav: DocumentCanvasNavigationSnapshot = DocumentCanvasNavigationSnapshot(),
): String = when {
    document.saveUnknown -> "保存结果待确认"
    document.dirty -> "未保存修改"
    document.kind.office -> when {
        protection.requiresConfirmation || protection.operating -> protection.label
        mode == DocumentViewerMode.READ && document.kind == DocumentKind.DOCX -> "适应手机阅读视图"
        mode == DocumentViewerMode.READ && document.kind == DocumentKind.XLSX -> "表格移动数据视图"
        document.kind == DocumentKind.XLSX && nav.facts.ready -> {
            val sheetName = nav.partNames.getOrNull(nav.facts.index) ?: "工作表 ${nav.facts.index + 1}"
            "$sheetName · ${nav.zoomPercent}%"
        }
        nav.facts.ready && nav.facts.count > 0 -> "第 ${nav.facts.index + 1} / ${nav.facts.count} 页 · ${nav.zoomPercent}%"
        else -> protection.label
    }
    document.kind == DocumentKind.PDF && nav.facts.ready && nav.facts.count > 0 ->
        "第 ${nav.facts.index + 1} / ${nav.facts.count} 页 · ${nav.zoomPercent}%"
    mode == DocumentViewerMode.READ && sectionCount > 0 ->
        "第 ${sectionIndex + 1} / $sectionCount 章 · ${section?.title.orEmpty()}"
    else -> "${document.kind.label} · ${documentByteLabel(document.snapshot.length())}"
}

/** WPS 风格办公文档查找栏（支持 Word / Excel / PPT 实时命中列表与精准跳转）。 */
@Composable
internal fun DocumentOfficeFindBar(
    search: DocumentSearch,
    onSearch: (DocumentSearch) -> Unit,
    loading: Boolean,
    error: String?,
    truncated: Boolean,
    matches: List<DocumentOfficeSearchMatch>,
    matchIndex: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    moreMatches: Boolean = false,
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KiyoriSearchField(
            search.query,
            { onSearch(search.copy(query = it)) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = "在文档中查找",
            trailingWidth = if (search.query.isEmpty()) 48.dp else 96.dp,
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (search.query.isNotEmpty()) {
                        DocumentIconButton("清空查找词", Icons.AutoMirrored.Outlined.Backspace, onClick = { onSearch(search.copy(query = "")) })
                    }
                    DocumentIconButton("关闭查找", Icons.Outlined.Close, onClick = onClose)
                }
            },
        )
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        else if (truncated) Text(DOCUMENT_OFFICE_TRUNCATION_NOTICE, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.kiyori.ui.components.KiyoriCapsuleChip(label = "Aa", selected = search.matchCase, onClick = { onSearch(search.copy(matchCase = !search.matchCase)) })
                com.kiyori.ui.components.KiyoriCapsuleChip(label = "整词", selected = search.wholeWord, onClick = { onSearch(search.copy(wholeWord = !search.wholeWord)) })
            }
            // 匹配数和前后跳转作为一组换行，窄窗不再把最后一个按钮量成零宽。
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    documentMatchLabel(matchIndex, matches.size, moreMatches),
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelMedium,
                )
                DocumentIconButton("上一个匹配", Icons.Outlined.KeyboardArrowUp, matches.isNotEmpty()) { onSelect(nextDocumentMatch(matchIndex, matches.size, false)) }
                DocumentIconButton("下一个匹配", Icons.Outlined.KeyboardArrowDown, matches.isNotEmpty()) { onSelect(nextDocumentMatch(matchIndex, matches.size, true)) }
            }
        }
        if (matches.isNotEmpty()) {
            val cards = rememberLazyListState()
            LaunchedEffect(matchIndex, matches) {
                if (matchIndex in matches.indices) cards.scrollToItem(matchIndex)
                else cards.scrollToItem(0)
            }
            LazyRow(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                state = cards,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(matches) { idx, match ->
                    val selected = idx == matchIndex
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .clip(KiyoriUiShapes.control)
                            .clickable { onSelect(idx) },
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                match.locationLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                            )
                            val highlightBg = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color(0x55FFD54F)
                            val highlightText = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            val highlightedSnippet = remember(match.snippet, match.matchStartInSnippet, match.matchLength, highlightBg, highlightText) {
                                buildAnnotatedString {
                                    val start = match.matchStartInSnippet.coerceIn(0, match.snippet.length)
                                    val end = (start + match.matchLength).coerceIn(start, match.snippet.length)
                                    append(match.snippet.substring(0, start))
                                    if (end > start) {
                                        withStyle(SpanStyle(background = highlightBg, color = highlightText, fontWeight = FontWeight.Bold)) {
                                            append(match.snippet.substring(start, end))
                                        }
                                    }
                                    append(match.snippet.substring(end))
                                }
                            }
                            Text(
                                highlightedSnippet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 阅读态情境行：上一章 / 章内进度 / 下一章。
 */
@Composable
private fun DocumentViewerChapterRow(count: Int, index: Int, section: DocumentSection?, lengths: List<Int>,
    scroll: LazyListState, onSelect: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var dragging by remember(index) { mutableStateOf<Float?>(null) }
    val last = (count - 1).coerceAtLeast(0)
    val measurement by remember(scroll, index, last) { derivedStateOf {
        val layout = scroll.layoutInfo
        val visible = layout.visibleItemsInfo.firstOrNull { it.index == index }
        val range = visible?.let {
            if (index == last) (it.size - layout.viewportEndOffset + layout.afterContentPadding).coerceAtLeast(0)
            else (it.size - 1).coerceAtLeast(0)
        } ?: 0
        val measured = when {
            !scroll.canScrollForward && visible != null -> 1f
            range > 0 -> (scroll.firstVisibleItemScrollOffset.toFloat() / range).coerceIn(0f, 1f)
            else -> 0f
        }
        Triple(range, measured, !scroll.canScrollForward && layout.totalItemsCount > 0)
    } }
    val (range, measured, atEnd) = measurement
    val fraction = dragging ?: measured
    val progress = documentReadingProgress(lengths, index, fraction).let {
        if (atEnd) it.copy(book = 1f) else it
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("第 ${index + 1} / ${count.coerceAtLeast(1)} 章 · ${section?.title.orEmpty()}",
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(progress.label, Modifier.padding(start = 8.dp), maxLines = 1,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onSelect(index - 1) }, enabled = index > 0) { Text("上一章", maxLines = 1) }
            com.kiyori.ui.components.KiyoriSlider(value = fraction, onValueChange = { value ->
                dragging = value
                if (range > 0) scope.launch { scroll.scrollToItem(index, documentChapterScroll(value, range)) }
            }, onValueChangeFinished = { dragging = null }, valueRange = 0f..1f,
                enabled = range > 0, modifier = Modifier.weight(1f))
            TextButton(onClick = { onSelect(index + 1) }, enabled = index < last) { Text("下一章", maxLines = 1) }
        }
    }
}

@Composable
private fun DocumentViewerNarrationRow(state: DocumentNarrationState, onPause: () -> Unit, onResume: () -> Unit,
    onRate: (Float) -> Unit, onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.paused) DocumentIconButton("继续朗读", Icons.Outlined.PlayArrow, onClick = onResume)
        else DocumentIconButton("暂停朗读", Icons.Outlined.Pause, onClick = onPause)
        Text(state.position, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        com.kiyori.ui.components.KiyoriSlider(value = state.rate, onValueChange = onRate, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            valueRange = DOCUMENT_NARRATION_RATE_MIN..DOCUMENT_NARRATION_RATE_MAX)
        Text("${((state.rate * 10).roundToInt() / 10f)}×", style = MaterialTheme.typography.labelMedium,
            maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DocumentIconButton("停止朗读", Icons.Outlined.Stop, onClick = onStop)
    }
}

@Composable
private fun DocumentViewerEditorIdentity(
    document: WorkspaceDocument,
    interaction: EditorInteractionState,
    softWrap: Boolean,
    onToggleSoftWrap: () -> Unit,
    onGoToLine: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (document.dirty) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                Text(
                    text = document.name,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (interaction.selectionCharacters > 0) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = "已选 ${interaction.selectionCharacters}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = "${interaction.cursorLine}:${interaction.cursorColumn}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(KiyoriUiShapes.extraSmall)
                        .clickable(onClick = onGoToLine)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
                Text(
                    text = if (softWrap) "换行" else "不换行",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (softWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(KiyoriUiShapes.extraSmall)
                        .clickable(onClick = onToggleSoftWrap)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
                Text(
                    text = "UTF-8",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

private val MARKDOWN_QUICK_SYMBOLS = listOf(
    "#", "*", "`", "-", ">", "[", "]", "(", ")", "_", "~", "|", ":", "\"", "'", "/", "\\", "{", "}", "=", "+",
)

/**
 * 文本编辑模式唯一底部快捷条（由 Shell 独家持有，彻底消除编辑器内/外双符号条重叠）：
 * 左侧固定高频编辑动作（Tab / 撤销 / 重做 / 收起键盘），右侧流畅横向滑动符号胶囊；
 * 软键盘弹起时底部五格导航自动让位，仅保留此 42dp 紧贴键盘上方，最大化编辑视野。
 */
@Composable
private fun DocumentViewerEditQuickBar(
    enabled: Boolean,
    isMarkdown: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onHideKeyboard: () -> Unit,
    onSymbol: (String) -> Unit,
) {
    val symbols = remember(isMarkdown) {
        if (isMarkdown) MARKDOWN_QUICK_SYMBOLS else EDITOR_QUICK_SYMBOLS
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左侧固定高频快捷动作
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Surface(
                        onClick = { onSymbol("    ") },
                        enabled = enabled,
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.height(30.dp),
                    ) {
                        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = "TAB",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                            )
                        }
                    }
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "撤销",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Redo,
                            contentDescription = "重做",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                VerticalDivider(
                    modifier = Modifier.height(20.dp).padding(horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                )
                // 右侧横向可滑快捷符号胶囊
                LazyRow(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(symbols) { symbol ->
                        Surface(
                            onClick = { onSymbol(symbol) },
                            enabled = enabled,
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                            modifier = Modifier.widthIn(min = 34.dp).height(30.dp),
                        ) {
                            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = symbol,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = onHideKeyboard,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardHide,
                        contentDescription = "收起键盘",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

internal fun documentMatchLabel(index: Int, count: Int, more: Boolean): String {
    val total = if (more) "$count+" else count.toString()
    return if (index in 0 until count) "${index + 1}/$total" else "共 $total 处"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentViewerFindBar(
    mode: DocumentViewerMode, search: DocumentSearch, onSearch: (DocumentSearch) -> Unit,
    state: DocumentFindState, matchIndex: Int, replacement: String, onReplacement: (String) -> Unit,
    showReplace: Boolean, onShowReplace: (Boolean) -> Unit, enabled: Boolean,
    onSelect: (Int) -> Unit, onClose: () -> Unit, onReplace: (Int?) -> Unit,
) {
    val count = state.page?.count ?: 0
    val more = state.page?.truncated == true
    val active = enabled && count > 0 && !state.loading
    var confirmAll by remember(state.page, replacement, mode) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        KiyoriSearchField(
            search.query, { onSearch(search.copy(query = it)) }, Modifier.fillMaxWidth(), singleLine = true,
            label = "在文档中查找", trailingWidth = if (search.query.isEmpty()) 48.dp else 96.dp,
            trailingIcon = {
                Row {
                    if (search.query.isNotEmpty()) {
                        DocumentIconButton("清空查找词", Icons.AutoMirrored.Outlined.Backspace) {
                            onSearch(search.copy(query = ""))
                        }
                    }
                    DocumentIconButton("关闭查找", Icons.Outlined.Close, onClick = onClose)
                }
            },
        )
        FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                com.kiyori.ui.components.KiyoriCapsuleChip(label = "Aa", selected = search.matchCase, onClick = { onSearch(search.copy(matchCase = !search.matchCase)) })
                com.kiyori.ui.components.KiyoriCapsuleChip(label = "整词", selected = search.wholeWord, onClick = { onSearch(search.copy(wholeWord = !search.wholeWord)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else if (state.error == null) Text(documentMatchLabel(matchIndex, count, more),
                    modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium)
                DocumentIconButton("上一个匹配", Icons.Outlined.KeyboardArrowUp, active) {
                    onSelect(nextDocumentMatch(matchIndex, count, false))
                }
                DocumentIconButton("下一个匹配", Icons.Outlined.KeyboardArrowDown, active) {
                    onSelect(nextDocumentMatch(matchIndex, count, true))
                }
            }
        }
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (more) Text(
            if (mode == DocumentViewerMode.EDIT) "仅显示前 5000 处，请缩小范围后再全部替换" else "仅显示前 5000 处",
            style = MaterialTheme.typography.bodySmall,
        )
        if (mode == DocumentViewerMode.EDIT) {
            TextButton(onClick = { onShowReplace(!showReplace) }) { Text(if (showReplace) "收起替换" else "替换文字") }
            if (showReplace) {
                KiyoriOutlinedTextField(replacement, onReplacement, Modifier.fillMaxWidth(),
                    label = { Text("替换为（留空即删除）") }, singleLine = true)
                FlowRow {
                    TextButton(onClick = { onReplace(matchIndex) }, enabled = active && matchIndex in 0 until count) {
                        Text("替换当前")
                    }
                    TextButton(onClick = { confirmAll = true }, enabled = active && !more) { Text("全部替换") }
                }
            }
        }
    }
    if (confirmAll) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(if (replacement.isEmpty()) "删除全部匹配文字？" else "替换全部匹配文字？") },
            text = { Text("本次涉及 $count 处匹配。成功后可一次撤销，原文件不会改变。") },
            confirmButton = {
                TextButton(enabled = active && !more, onClick = { confirmAll = false; onReplace(null) }) {
                    Text(if (replacement.isEmpty()) "确认删除" else "确认替换")
                }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun DocumentGoToLineDialog(document: WorkspaceDocument, cursorLine: Int, onJump: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(cursorLine.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("跳转到行") }, text = {
        KiyoriOutlinedTextField(value, { value = it; error = null }, label = { Text("行号") }, singleLine = true,
            isError = error != null, supportingText = { error?.let { Text(it) } })
    }, confirmButton = { TextButton(onClick = {
        try { onJump(documentLineOffset(document.text, value.toIntOrNull() ?: 0)); onDismiss() }
        catch (failure: IllegalArgumentException) { error = failure.message }
    }) { Text("跳转") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
