package com.kiyori.feature.documents

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.chat.webview.workspace.editor.EDITOR_QUICK_SYMBOLS
import com.kiyori.feature.chat.webview.workspace.editor.EditorInteractionState
import com.kiyori.feature.chat.webview.workspace.editor.NativeCodeEditor
import com.kiyori.feature.files.FileManagerContentHost
import com.kiyori.feature.files.GallerySourceActions
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class DocumentViewerPanel { NONE, FILE, TOOLS, PAGE_LAYOUT, OUTLINE, AI, READING_SETTINGS, NARRATION }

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
    // TXT/EPUB 的阅读动作进入同一个 MD3 正文页；返回保留文档的预览/编辑会话，
    // 不能靠重组再自动打开或让两套阅读器同时记录同一本书的位置。
    var requested by rememberSaveable(document.id) { mutableStateOf(DocumentViewerMode.PREVIEW) }
    var readerVersionChoice by remember(document.id) { mutableStateOf(false) }
    val context = LocalContext.current
    fun openReader(version: ReaderDocumentVersion) {
        workspace.prepareReaderHandoff(version) { source ->
            com.kiyori.integration.reading.ReaderLauncher.openDocument(context, source.uri, source.mime)
        }
    }
    val mode = documentViewerModeFor(document.kind, document.editable, requested)
    var panel by remember(document.id) { mutableStateOf(DocumentViewerPanel.NONE) }
    var directoryTab by remember(document.id) { mutableIntStateOf(0) }
    var seekingChapter by remember(document.id) { mutableStateOf(false) }
    var aiAnchor by remember(document.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    val novel = document.kind == DocumentKind.EPUB || document.kind == DocumentKind.TEXT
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
    var preparingReading by remember(document.id, document.revision) { mutableStateOf(document.hasTextBuffer) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val protection = officeProtectionState(workspace)

    val needsReadingProjection = mode == DocumentViewerMode.READ || panel == DocumentViewerPanel.AI
    val parsedSections by produceState(document.content.sections, document.id, document.revision, document.text, needsReadingProjection) {
        // revision 0 已在打开时解析；撤销回原始文字仍是新修订，不能复用前一修订的分段。
        if (document.hasTextBuffer && document.revision > 0 && needsReadingProjection) {
            try {
                preparingReading = true
                val parsed = withContext(Dispatchers.Default) { documentTextSections(document.text, document.kind == DocumentKind.MARKDOWN,
                    sectionLimit = if (document.kind == DocumentKind.TEXT) Int.MAX_VALUE else DOCUMENT_SECTION_LIMIT) }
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
    // 新修订的布局尚未就绪时，不让目录、查找和 AI 当前段继续消费旧正文投影。
    val sections = when {
        !document.hasTextBuffer -> document.content.sections
        preparingReading || readingError != null -> emptyList()
        else -> parsedSections
    }
    val sectionIndex = document.section.coerceIn(0, sections.lastIndex.coerceAtLeast(0))
    val section = sections.getOrNull(sectionIndex)
    val novelChapters = remember(sections, document.content.outline) { documentChapterStarts(sections, document.content.outline) }
    val novelChapter = documentChapterAt(novelChapters, sectionIndex, document.readingCharacter ?: 0)
    // 连续正文只保留一个列表视口；切换可见章节不能重建滚动状态。
    val readingScroll = key(document.id) { rememberLazyListState(sectionIndex, document.readingOffset) }
    val visibleSectionIndex by remember(readingScroll) { derivedStateOf { readingScroll.firstVisibleItemIndex } }
    // 高频视口坐标只由信息行读取。此处不解引用，避免每个滚动像素重组整个查看页和抽屉。
    val liveReadingCharacter = remember(document.id) { mutableStateOf<DocumentReadingViewportCharacter?>(null) }
    val sectionLengths = remember(sections) { sections.map { it.textLength } }
    val needsSectionText = panel == DocumentViewerPanel.AI || find
    val contextSection = sections.getOrNull(if (panel == DocumentViewerPanel.AI && novel && mode == DocumentViewerMode.READ)
        aiAnchor?.first ?: sectionIndex else sectionIndex)
    val sectionText by key(contextSection, needsSectionText) { produceState("") {
        if (!needsSectionText) return@produceState
        try { value = withContext(Dispatchers.IO) { contextSection?.readText().orEmpty() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { workspace.reportReadingError(document.id, failure) }
    } }
    val aiChapter by produceState<DocumentAiChapter?>(null, document.id, sections, panel, aiAnchor) {
        value = null
        if (panel == DocumentViewerPanel.AI && novel && mode == DocumentViewerMode.READ) {
            try { value = withContext(Dispatchers.IO) { documentAiChapter(sections, novelChapters,
                aiAnchor?.first ?: sectionIndex, aiAnchor?.second ?: document.readingCharacter ?: 0) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { workspace.reportReadingError(document.id, failure) }
        }
    }
    val searchable = if (document.hasTextBuffer) document.text else sectionText
    val results by produceState(DocumentSearchResult(emptyList()), searchable, search) {
        value = withContext(Dispatchers.Default) { findDocumentMatches(searchable, search) }
    }
    fun selectMatch(index: Int) {
        if (results.matches.isEmpty()) return
        matchIndex = (index + results.matches.size) % results.matches.size
        val match = results.matches[matchIndex]
        if (mode == DocumentViewerMode.EDIT) editor?.selectRange(match.start, match.end)
        else if (document.hasTextBuffer) {
            var offset = 0
            val target = sections.indexOfFirst { item -> val contains = match.start < offset + item.text.length; offset += item.text.length; contains }
            if (target >= 0) workspace.navigateToText(target, match.start - sections.take(target).sumOf { it.text.length })
        } else workspace.navigateToText(sectionIndex, match.start)
    }

    val narration = rememberDocumentNarration(document.id, sections, workspace::selectSection,
        onNotice = { notice = it }, onUnconfigured = { voiceSetup = true }, preferences = { workspace.editorPreferences.novel })
    // 停止条件：切换状态、切换文档、关闭工作台、进入编辑都必须真正停掉引擎。
    // 换文档与关闭工作台由控制器的 key 与 onDispose 覆盖，这里负责状态切换。
    LaunchedEffect(mode) {
        if (mode != DocumentViewerMode.READ) narration.stop()
        if (mode != DocumentViewerMode.EDIT) keyboard?.hide()
    }

    val chrome = remember(document.id, mode) { mutableStateOf(DocumentChromeState()) }
    val navigation = remember(document.id) { DocumentCanvasNavigation() }
    // 只订阅是否处于选区输入，不能让每帧新建的导航回调反复重组整个画布。
    val selectingOfficeText by remember(navigation) { derivedStateOf { navigation.snapshot.selectionEdge != null } }
    val threshold = with(LocalDensity.current) { DOCUMENT_CHROME_THRESHOLD.toPx() }
    val onCanvasScroll: (Float, Boolean) -> Unit = { delta, top ->
        if (!seekingChapter) chrome.value = documentChromeAfterScroll(chrome.value, delta, top, threshold,
            revealOnReverse = !(novel && mode == DocumentViewerMode.READ))
    }
    val onCanvasTap: (Boolean) -> Unit = { selecting ->
        chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selecting))
    }
    val busy = workspace.busy || protection.operating
    val locks = DocumentChromeLocks(keyboard = WindowInsets.isImeVisible,
        drawer = panel != DocumentViewerPanel.NONE || seekingChapter || info || goToLine || officeExports || voiceSetup || pendingLink != null || selectingOfficeText,
        find = find, busy = busy)
    val chromeVisible = chrome.value.resolve(locks)

    val capabilities = DocumentViewerCapabilities(kind = document.kind, editable = document.editable,
        busy = workspace.busy, operating = protection.operating,
        saveBlocked = documentSaveBlock(workspace, document, busy), narrating = narration.state.active,
        canUndo = workspace.canUndo, canRedo = workspace.canRedo)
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
    val onAction: (DocumentViewerAction) -> Unit = { action ->
        when (action) {
            DocumentViewerAction.SAVE_COPY -> onSave()
            DocumentViewerAction.OPENED_DOCUMENTS -> onWindows()
            DocumentViewerAction.SHARE ->
                if (fileManager == null) notice = "文件管理组件未就绪，暂时无法分享"
                else fileManager.shareSourceFiles(listOf(shareLocation))
            DocumentViewerAction.FILE_DRAWER -> panel = DocumentViewerPanel.FILE
            DocumentViewerAction.MODE_EDIT -> {
                if (mode == DocumentViewerMode.EDIT) requested = DocumentViewerMode.PREVIEW
                else {
                    workspace.prepareTextForEditing()
                    requested = DocumentViewerMode.EDIT
                }
            }
            DocumentViewerAction.MODE_READ -> if (document.canReadInLegado) {
                if (document.dirty || document.source.startsWith("draft:")) readerVersionChoice = true
                else openReader(ReaderDocumentVersion.SOURCE)
            } else requested = if (mode == DocumentViewerMode.READ) DocumentViewerMode.PREVIEW else DocumentViewerMode.READ
            DocumentViewerAction.AI -> {
                aiAnchor = readingScroll.firstVisibleItemIndex to visibleNovelCharacter()
                syncNovelPosition()
                if (document.kind == DocumentKind.PDF) workspace.preparePdfText()
                panel = DocumentViewerPanel.AI
            }
            DocumentViewerAction.FIND -> find = !find
            DocumentViewerAction.TOOLS -> panel = DocumentViewerPanel.TOOLS
            DocumentViewerAction.OUTLINE -> { syncNovelPosition(); directoryTab = 0; panel = DocumentViewerPanel.OUTLINE }
            DocumentViewerAction.NARRATE -> if (novel) {
                syncNovelPosition()
                if (!narration.state.active) narration.start(readingScroll.firstVisibleItemIndex, visibleNovelCharacter())
                panel = DocumentViewerPanel.NARRATION
            } else narration.toggle(sectionIndex, document.readingCharacter ?: 0)
            DocumentViewerAction.PAGE_LAYOUT -> { syncNovelPosition(); panel = DocumentViewerPanel.PAGE_LAYOUT }
            DocumentViewerAction.SETTINGS -> if (mode == DocumentViewerMode.READ) { syncNovelPosition(); panel = DocumentViewerPanel.READING_SETTINGS } else onSettings()
            DocumentViewerAction.UNDO -> workspace.undoEdit()
            DocumentViewerAction.REDO -> workspace.redoEdit()
            DocumentViewerAction.GO_TO_LINE -> goToLine = true
        }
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

    // 纸色只作用于阅读画布；跟随系统时深色下用夜间纸，不改写 KiyoriSettingsTheme 的全局配色。
    val systemDark = isSystemInDarkTheme()
    val paper = remember(workspace.editorPreferences.paper, workspace.editorPreferences.novel, systemDark, mode, novel) {
        if (mode != DocumentViewerMode.READ) null else if (novel) workspace.editorPreferences.novel.colors()
        else documentPaperColors(documentPaperThemeFor(workspace.editorPreferences.paper, systemDark))
    }
    val decorView = LocalView.current
    val keepAwake = workspace.editorPreferences.keepScreenOn && mode == DocumentViewerMode.READ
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
        documentViewerBack(mode)?.let { requested = it } ?: onHome()
    }
    BackHandler(enabled = panel != DocumentViewerPanel.NONE || find || mode != DocumentViewerMode.PREVIEW) {
        when {
            panel != DocumentViewerPanel.NONE -> { if (panel == DocumentViewerPanel.AI) workspace.cancelAi(); panel = DocumentViewerPanel.NONE }
            find -> find = false
            else -> leaveMode()
        }
    }
    LaunchedEffect(notice) { if (notice != null) { kotlinx.coroutines.delay(4000); notice = null } }

    DocumentViewerScaffold(chromeVisible, modifier = modifier, readingPaper = paper.takeIf { novel },
        hideStatusBar = novel && mode == DocumentViewerMode.READ && workspace.editorPreferences.novel.hideStatusBar,
        hideNavigationBar = novel && mode == DocumentViewerMode.READ && workspace.editorPreferences.novel.hideNavigationBar, topBar = {
        DocumentViewerTopChrome(title = document.name,
            subtitle = if (novel && mode == DocumentViewerMode.READ && !document.dirty && !document.saveUnknown)
                "第 ${novelChapter + 1} / ${novelChapters.size.coerceAtLeast(1)} 章 · ${novelChapters.getOrNull(novelChapter)?.title.orEmpty()}"
                else documentViewerSubtitle(document, protection, mode, sections.size, sectionIndex, section),
            onBack = ::leaveMode, backEnabled = !busy, openedCount = workspace.openedDocuments.size,
            actions = documentViewerTopActions(capabilities, workspace.openedDocuments.size, mode),
            onAction = onAction, onBlocked = { notice = it },
            iconOnly = mode == DocumentViewerMode.EDIT,
            secondRow = if (mode == DocumentViewerMode.EDIT) { {
                DocumentViewerEditorIdentity(document, interaction)
            } } else if (documentViewerHasSheetTabs(document.kind)) { {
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
                    if (novel) DocumentNovelProgressRow(workspace, sections, readingScroll,
                        liveCharacter = { liveReadingCharacter.value }, onSeeking = { seekingChapter = it; if (it) narration.stop() })
                    else DocumentViewerChapterRow(sections.size, sectionIndex, section, sectionLengths,
                        readingScroll, workspace::selectSection)
                } }
                DocumentViewerContextRow.EDIT_TOOLS -> { {
                    if (workspace.editorPreferences.symbolBar) DocumentViewerSymbols(enabled = !busy && editor != null) { editor?.insertSymbol(it) }
                } }
                DocumentViewerContextRow.NARRATION -> { {
                    DocumentViewerNarrationRow(narration.state, narration::pause, narration::resume,
                        narration::setRate, narration::stop)
                } }
                DocumentViewerContextRow.SHEET -> { {
                    DocumentViewerNavigationRow(document.kind, navigation) { notice = it }
                } }
                DocumentViewerContextRow.NONE -> null
            })
    }) { padding, readingPadding ->
        Box(Modifier.fillMaxSize().then(if (novel && paper != null) Modifier.background(Color(paper.background)) else Modifier)) {
            // 栏显隐只切换一次有效视口；动画只作用于栏，避免 native 画布逐帧重建瓦片。
            val inset = Modifier.fillMaxSize().padding(padding)
            when {
                document.kind.office -> DocumentOfficeContent(workspace, onHome, navigation,
                    documentViewerHasZipper(document.kind, mode), onCanvasScroll, onCanvasTap, inset)
                document.kind == DocumentKind.PDF ->
                    DocumentPdfReader(document.snapshot, document.section, workspace::selectPdfPage,
                        navigation, busy, onCanvasScroll, onCanvasTap, inset)
                document.editable && mode != DocumentViewerMode.READ && (document.hasTextBuffer || mode == DocumentViewerMode.EDIT) -> DocumentTextCodeCanvas(workspace, document,
                    readOnly = mode != DocumentViewerMode.EDIT, onEditor = { editor = it }, onInteraction = { interaction = it }, modifier = inset)
                preparingReading -> Box(inset, Alignment.Center) { CircularProgressIndicator() }
                readingError != null -> Text(readingError.orEmpty(), Modifier.padding(padding).padding(24.dp), color = MaterialTheme.colorScheme.error)
                else -> DocumentReadingCanvas(workspace, document, sections, sectionIndex, readingScroll, search, find,
                    narrationRange = narration.state.range.takeIf { narration.state.active },
                    narrationSection = narration.state.section.takeIf { narration.state.active },
                    paper = paper, onLink = { pendingLink = it },
                    onScroll = onCanvasScroll,
                    onTap = { if (!seekingChapter) chrome.value = documentChromeAfterTap(chrome.value, documentChromeTogglesOnTap(mode, selectingText = false)) },
                    onVisibleCharacter = { liveReadingCharacter.value = it },
                    readingWidth = workspace.editorPreferences.readingWidth.takeIf { mode == DocumentViewerMode.READ && !novel },
                    readingMargin = workspace.editorPreferences.readingMargin,
                    contentPadding = if (novel && mode == DocumentViewerMode.READ) PaddingValues(
                        // 阅读菜单覆盖正文，不能参与分页几何；信息行占位在菜单显隐时保持一致。
                        top = workspace.editorPreferences.novel.let { if (it.info.headerVisible(it)) documentNovelInfoHeight(it, true) else 0.dp },
                        bottom = workspace.editorPreferences.novel.let { if (it.info.footerVisible(it)) documentNovelInfoHeight(it, false) else 0.dp })
                        else readingPadding,
                    viewportInset = if (novel && mode == DocumentViewerMode.READ) 0.dp else padding.calculateTopPadding(),
                    viewportBottomInset = if (novel && mode == DocumentViewerMode.READ) 0.dp else padding.calculateBottomPadding(),
                    inputEnabled = panel == DocumentViewerPanel.NONE && !seekingChapter && !find,
                    onPageTurn = { if (narration.state.active) narration.stop() },
                    modifier = Modifier.fillMaxSize())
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
        } }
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
            DocumentViewerPanel.FILE -> DocumentFileActionsDrawer(workspace, document,
                onWindows = { dismiss(); onWindows() },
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
                officeSelection = navigation.snapshot.selectionEdge,
                canSelectOfficeText = navigation.snapshot.canSelectText,
                onOfficeSelection = navigation.snapshot.selectTextMode,
                onGoToLine = { goToLine = true }, onOfficeExports = { officeExports = true },
                onOpenOffice = onOpenOffice, onSettings = onSettings,
                onPdfText = { workspace.preparePdfText(); panel = DocumentViewerPanel.AI }, onDismiss = dismiss)
            DocumentViewerPanel.PAGE_LAYOUT -> DocumentReadingLayoutDrawer(workspace,
                onExitReading = { requested = DocumentViewerMode.PREVIEW },
                onOutline = { panel = DocumentViewerPanel.OUTLINE }, onDismiss = dismiss)
            DocumentViewerPanel.OUTLINE -> if (novel) DocumentNovelDirectory(workspace, sections, visibleSectionIndex, directoryTab,
                selectedCharacter = visibleNovelCharacter(),
                onSelect = { index, offset -> narration.stop(); workspace.navigateToText(index, offset); dismiss() },
                onBookmark = { narration.stop(); workspace.jumpToBookmark(it) }, onDismiss = dismiss)
            else DocumentOutlinePanel(workspace, sections, sectionIndex,
                onSelect = { index, offset -> narration.stop(); workspace.navigateToText(index, offset); dismiss() },
                onBookmark = { narration.stop(); workspace.jumpToBookmark(it) }, onDismiss = dismiss)
            DocumentViewerPanel.READING_SETTINGS, DocumentViewerPanel.NARRATION -> Unit
            DocumentViewerPanel.AI -> DocumentAiPanel(workspace, sectionText, interaction,
                onClose = { workspace.cancelAi(); dismiss() }, modifier = Modifier.fillMaxHeight(),
                novelReading = novel && mode == DocumentViewerMode.READ, readingChapter = aiChapter, readingAnchor = aiAnchor)
            DocumentViewerPanel.NONE -> Unit
        }
        }
    }
    // 打开抽屉后 panel 变化不会自动关闭旧抽屉；OUTLINE 由 PAGE_LAYOUT 触发时共用同一层。
    if (officeExports) DocumentOfficeExportsDialog(workspace) { officeExports = false }
    // 未配置语音服务不能静默失败：按钮照常可点，引擎拒绝初始化时把用户送到语音设置。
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
    if (info) DocumentInformationDialog(document) { info = false }
    if (goToLine) DocumentGoToLineDialog(document, interaction.cursorLine, { offset -> editor?.selectRange(offset, offset) }) { goToLine = false }
    fileManager?.let { FileManagerContentHost(it, onOpenWebLink,
        imageActions = GallerySourceActions(settings = onSettings)) }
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
            Slider(value = fraction, onValueChange = { value ->
                dragging = value
                if (range > 0) scope.launch { scroll.scrollToItem(index, documentChapterScroll(value, range)) }
            }, onValueChangeFinished = { dragging = null }, valueRange = 0f..1f,
                enabled = range > 0, modifier = Modifier.weight(1f))
            TextButton(onClick = { onSelect(index + 1) }, enabled = index < last) { Text("下一章", maxLines = 1) }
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
private fun DocumentViewerEditorIdentity(document: WorkspaceDocument, interaction: EditorInteractionState) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((if (document.dirty) "* " else "") + document.name, Modifier.weight(1f), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
        Text("行 ${interaction.cursorLine} · 列 ${interaction.cursorColumn}" +
            (if (interaction.selectionCharacters > 0) " · 已选 ${interaction.selectionCharacters} 字符" else "") + " · UTF-8",
            Modifier.padding(start = 8.dp).widthIn(max = 220.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 符号由 Shell 持有，避免编辑器内再叠一层工具条。视觉按键缩至 32dp，命中区保留 40×48dp。 */
@Composable
private fun DocumentViewerSymbols(enabled: Boolean, onSymbol: (String) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().height(48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
        items(EDITOR_QUICK_SYMBOLS) { symbol ->
            Box(Modifier.width(40.dp).fillMaxHeight().clickable(enabled = enabled) { onSymbol(symbol) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).clip(KiyoriUiShapes.small)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, KiyoriUiShapes.small), contentAlignment = Alignment.Center) {
                    Text(symbol, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun DocumentViewerFindBar(mode: DocumentViewerMode, search: DocumentSearch, onSearch: (DocumentSearch) -> Unit,
    results: DocumentSearchResult, matchIndex: Int, replacement: String, onReplacement: (String) -> Unit,
    showReplace: Boolean, onShowReplace: (Boolean) -> Unit, enabled: Boolean, busy: Boolean,
    onSelect: (Int) -> Unit, onClose: () -> Unit, onReplaceCurrent: () -> Unit, onReplaceAll: () -> Unit) {
    val active = mode == DocumentViewerMode.EDIT || enabled
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        KiyoriSearchField(search.query, { onSearch(search.copy(query = it)) }, Modifier.fillMaxWidth(), singleLine = true,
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
                KiyoriOutlinedTextField(replacement, onReplacement, Modifier.fillMaxWidth(), label = { Text("替换为") }, singleLine = true)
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
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("跳转到行") }, text = {
        KiyoriOutlinedTextField(value, { value = it; error = null }, label = { Text("行号") }, singleLine = true,
            isError = error != null, supportingText = { error?.let { Text(it) } })
    }, confirmButton = { TextButton(onClick = {
        try { onJump(documentLineOffset(document.text, value.toIntOrNull() ?: 0)); onDismiss() }
        catch (failure: IllegalArgumentException) { error = failure.message }
    }) { Text("跳转") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
