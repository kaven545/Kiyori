package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PendingPickerTarget {
    SINGLE_OR_COLLAGE,
    COLLAGE,
    COLLAGE_APPEND,
    OVERLAY,
    REPLACE_BASE,
    WATERMARK,
    BATCH,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImageEditorScreen(
    initialTool: EditorToolCategory? = null,
    externalRequest: ExternalEditorRequest? = null,
    onBack: () -> Unit = {},
    onDeliverExternalResult: ((Intent) -> Unit)? = null,
    vmOverride: ImageEditorViewModel? = null,
) {
    val context = LocalContext.current
    val vm: ImageEditorViewModel = vmOverride ?: viewModel(key = "kiyori-unified-image-editor") {
        ImageEditorViewModel(context.applicationContext as Application, initialTool)
    }
    val state by vm.state.collectAsState()
    val visible = LocalIsCurrentScreen.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current

    var pickerTarget by rememberSaveable { mutableStateOf(PendingPickerTarget.SINGLE_OR_COLLAGE) }
    var activeLauncherToken by rememberSaveable { mutableStateOf<String?>(null) }
    var showExportSheet by rememberSaveable { mutableStateOf(false) }
    var showNewCanvasDialog by rememberSaveable { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }
    var showDeleteModelDialog by remember { mutableStateOf(false) }
    var pendingDeleteDraft by remember { mutableStateOf<DraftSummary?>(null) }
    var pendingBatchItemForSaf by remember { mutableStateOf<BatchQueueItem?>(null) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var compareSplit by rememberSaveable { mutableStateOf(false) }
    var compareSplitFraction by rememberSaveable { mutableFloatStateOf(0.5f) }
    var holdCompare by remember { mutableStateOf(false) }
    var panelExpanded by rememberSaveable { mutableStateOf(false) }
    var perspectiveEditMode by rememberSaveable { mutableStateOf(false) }
    var tempCanvasGestureActive by remember { mutableStateOf(false) }
    var exitAfterCancelRequested by remember { mutableStateOf(false) }
    var exitingConfirmed by remember { mutableStateOf(false) }

    // 跨断点/旋转/IME 提升的画布视口与工具配置状态（F37）
    val doc = state.effectiveDocument
    val viewportState = remember(doc?.documentId) { EditorViewportState() }
    var drawConfig by remember { mutableStateOf(InteractiveDrawConfig()) }
    var privacyConfig by remember { mutableStateOf(InteractivePrivacyConfig()) }
    val lastToolByGroup = remember { mutableStateMapOf<EditorToolGroup, EditorToolCategory>() }

    LaunchedEffect(state.activeTool) {
        val t = state.activeTool
        if (t != null) {
            lastToolByGroup[t.group] = t
            if (t != EditorToolCategory.CROP) perspectiveEditMode = false
        } else {
            perspectiveEditMode = false
        }
    }

    LaunchedEffect(externalRequest?.requestId) {
        if (externalRequest != null) vm.handleExternalRequest(externalRequest)
    }
    LaunchedEffect(initialTool) {
        if (initialTool != null && state.activeTool == null) vm.selectTool(initialTool)
    }

    // 任务取消收敛后，若有挂起的离开意图再执行（第 5 节：不把取消请求当取消完成）
    LaunchedEffect(state.jobs.hasBlockingOperation, exitAfterCancelRequested) {
        if (exitAfterCancelRequested && !state.jobs.hasBlockingOperation) {
            exitAfterCancelRequested = false
            vm.saveCurrentDraftNowAndThen {
                exitingConfirmed = true
                onBack()
            }
        }
    }

    val handleMultiPickedUris: (List<Uri>) -> Unit = { uris ->
        activeLauncherToken = null
        if (uris.isNotEmpty()) {
            when (pickerTarget) {
                PendingPickerTarget.SINGLE_OR_COLLAGE -> vm.importUris(uris)
                PendingPickerTarget.COLLAGE -> vm.importUris(uris, openAsCollage = true)
                PendingPickerTarget.COLLAGE_APPEND -> vm.importUris(uris, appendToCollage = true)
                PendingPickerTarget.OVERLAY -> vm.importUris(uris, asOverlay = true)
                PendingPickerTarget.REPLACE_BASE -> vm.importUris(listOf(uris.first()), replaceBase = true)
                PendingPickerTarget.BATCH -> vm.importUris(uris, openAsBatch = true)
                PendingPickerTarget.WATERMARK -> vm.importWatermarkImage(uris.first())
            }
        }
    }

    val handleSinglePickedUri: (Uri?) -> Unit = { uri ->
        activeLauncherToken = null
        if (uri != null) {
            when (pickerTarget) {
                PendingPickerTarget.WATERMARK -> vm.importWatermarkImage(uri)
                PendingPickerTarget.REPLACE_BASE -> vm.importUris(listOf(uri), replaceBase = true)
                else -> vm.importUris(listOf(uri))
            }
        }
    }

    // F24/F26：单选场景（替换底图/水印图片）使用真单选选择器，多选场景使用多选选择器
    val photoPickerMulti = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(24), handleMultiPickedUris)
    val photoPickerSingle = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), handleSinglePickedUri)
    val safDocumentsMulti = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), handleMultiPickedUris)
    val safDocumentSingle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), handleSinglePickedUri)

    val safExportPng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        activeLauncherToken = null
        val batchItem = pendingBatchItemForSaf
        pendingBatchItemForSaf = null
        if (uri != null) {
            if (batchItem != null) vm.saveBatchItemToSaf(batchItem.id, uri) else vm.exportToSaf(uri)
        }
    }
    val safExportJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        activeLauncherToken = null
        val batchItem = pendingBatchItemForSaf
        pendingBatchItemForSaf = null
        if (uri != null) {
            if (batchItem != null) vm.saveBatchItemToSaf(batchItem.id, uri) else vm.exportToSaf(uri)
        }
    }
    val safExportWebp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/webp")) { uri ->
        activeLauncherToken = null
        val batchItem = pendingBatchItemForSaf
        pendingBatchItemForSaf = null
        if (uri != null) {
            if (batchItem != null) vm.saveBatchItemToSaf(batchItem.id, uri) else vm.exportToSaf(uri)
        }
    }
    val safExportTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        activeLauncherToken = null
        if (treeUri != null) vm.runBatchExport(saveToGallery = false, targetTreeUri = treeUri)
    }

    fun launchPicker(target: PendingPickerTarget, useSaf: Boolean = false) {
        pickerTarget = target
        activeLauncherToken = "picker:${target.name}"
        val singleOnly = target == PendingPickerTarget.WATERMARK || target == PendingPickerTarget.REPLACE_BASE
        if (useSaf) {
            if (singleOnly) safDocumentSingle.launch(arrayOf("image/*")) else safDocumentsMulti.launch(arrayOf("image/*"))
        } else {
            runCatching {
                val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                if (singleOnly) photoPickerSingle.launch(req) else photoPickerMulti.launch(req)
            }.onFailure {
                if (singleOnly) safDocumentSingle.launch(arrayOf("image/*")) else safDocumentsMulti.launch(arrayOf("image/*"))
            }
        }
    }

    fun launchSafCreateDocument(format: ImageOutputFormat, fileName: String) {
        activeLauncherToken = "saf-create"
        when (format) {
            ImageOutputFormat.PNG -> safExportPng.launch(fileName)
            ImageOutputFormat.JPEG -> safExportJpeg.launch(fileName)
            ImageOutputFormat.WEBP -> safExportWebp.launch(fileName)
        }
    }

    // F23：使用 rememberUpdatedState 读取实时 launcher 状态，并在 ON_RESUME 复位分享等无回调选择器标志
    val latestLauncherActive by rememberUpdatedState(activeLauncherToken != null)
    DisposableEffect(vm, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> vm.onHostStopped(systemPickerOrShareActive = latestLauncherActive)
                Lifecycle.Event.ON_RESUME -> {
                    if (activeLauncherToken == "share") activeLauncherToken = null
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // 第 5 节：系统 Back、顶栏返回、壳路由 guard 共用同一 resolveEditorBackDecision 状态机，且防重复消费
    fun executeBackDecision(fromRouteGuard: Boolean): Boolean {
        if (exitingConfirmed) return true
        val hasTopOverlay = showMoreMenu ||
            showNewCanvasDialog ||
            showCancelDialog ||
            showDeleteModelDialog ||
            pendingDeleteDraft != null ||
            state.pendingExternalConflict != null ||
            state.pendingMultiImageImport != null ||
            state.pendingDraftLeaveAction != null

        val decision = resolveEditorBackDecision(
            EditorOverlaySnapshot(
                hasTopDialogOrMenu = hasTopOverlay,
                exportSheetOpen = showExportSheet,
                hasActiveEyedropper = state.activeEyedropperTarget != null,
                hasActiveCanvasGesture = tempCanvasGestureActive,
                hasBlockingTask = state.jobs.hasBlockingOperation,
                hasUncommittedToolDraft = state.hasUncommittedToolDraft,
                hasDocument = state.document != null,
                activeTool = state.activeTool,
            ),
        )

        return when (decision) {
            EditorBackDecision.DismissTopOverlay -> {
                when {
                    showMoreMenu -> showMoreMenu = false
                    showCancelDialog -> showCancelDialog = false
                    showDeleteModelDialog -> showDeleteModelDialog = false
                    pendingDeleteDraft != null -> pendingDeleteDraft = null
                    showNewCanvasDialog -> showNewCanvasDialog = false
                    state.pendingDraftLeaveAction != null -> vm.resolvePendingDraftLeave(DraftLeaveChoice.KEEP_EDITING)
                    state.pendingMultiImageImport != null -> vm.resolveMultiImageImportChoice("cancel")
                    state.pendingExternalConflict != null -> vm.resolveExternalConflict("cancel")
                }
                false
            }
            EditorBackDecision.LetExportDrawerHandle -> {
                // F40：独立 Dialog 抽屉自己按共享动画关闭；非 Dialog 触发时不强行硬卸载
                false
            }
            EditorBackDecision.CancelTemporaryCanvasMode -> {
                vm.setEyedropperTarget(null)
                tempCanvasGestureActive = false
                false
            }
            EditorBackDecision.PromptCancelRunningTask -> {
                showCancelDialog = true
                false
            }
            is EditorBackDecision.PromptUncommittedToolDraft -> {
                vm.requestDraftLeaveDecision(decision.action)
                false
            }
            EditorBackDecision.ExitBatchToHub -> {
                vm.exitBatchToHub()
                false
            }
            EditorBackDecision.CloseActiveTool -> {
                vm.requestSelectTool(null)
                false
            }
            EditorBackDecision.SaveAndExitDocument -> {
                vm.saveCurrentDraftNowAndThen {
                    exitingConfirmed = true
                    onBack()
                }
                false
            }
            EditorBackDecision.ExitToCaller -> {
                if (!fromRouteGuard) {
                    exitingConfirmed = true
                    onBack()
                }
                true
            }
        }
    }

    RegisterRouteBackGuard { executeBackDecision(fromRouteGuard = true) }
    BackHandler(enabled = visible && !showExportSheet) {
        executeBackDecision(fromRouteGuard = false)
    }

    // F23/F43：按唯一 statusMessageId 消费状态消息，绝不误清独立错误；Snackbar 置于画布顶部而非遮挡底部工具栏
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.statusMessageId) {
        val msg = state.statusMessage
        val id = state.statusMessageId
        if (msg != null && id > 0L) {
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            vm.dismissStatusMessage(id)
        }
    }

    val showWorkspace = doc != null || state.activeTool == EditorToolCategory.BATCH
    val imeVisible = WindowInsets.ime.getBottom(density) > 0

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            EditorTopBar(
                state = state,
                compareSplit = compareSplit,
                showMoreMenu = showMoreMenu,
                onBack = { executeBackDecision(fromRouteGuard = false) },
                onUndo = vm::undo,
                onRedo = vm::redo,
                onExportClick = { showExportSheet = true },
                onToggleMore = { showMoreMenu = !showMoreMenu },
                onDismissMore = { showMoreMenu = false },
                onToggleSplitCompare = { compareSplit = !compareSplit; showMoreMenu = false },
                onSaveDraft = { vm.saveCurrentDraftNow(); showMoreMenu = false },
                onOpenSafPicker = { showMoreMenu = false; launchPicker(PendingPickerTarget.SINGLE_OR_COLLAGE, useSaf = true) },
                onNewCanvas = { showMoreMenu = false; showNewCanvasDialog = true },
                onReturnToHub = { showMoreMenu = false; vm.closeDocumentToHub() },
                onOpenBatch = { showMoreMenu = false; vm.requestSelectTool(EditorToolCategory.BATCH) },
                onRetryDraftSave = { vm.saveCurrentDraftNow() },
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            Column(Modifier.fillMaxSize()) {
                // 错误横幅（独立于状态提示，带明确关闭/重试动作）
                state.errorMessage?.let { err ->
                    val errId = state.errorMessageId
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.dismissErrorMessage(errId) }) { Text("知道了") }
                        }
                    }
                }
                // 进行中任务进度条
                if (state.jobs.hasBlockingOperation) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(state.jobs.stage, style = MaterialTheme.typography.labelMedium)
                                state.jobs.progress?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth()) }
                                    ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            OutlinedButton(enabled = !state.jobs.cancelling, onClick = vm::cancelActiveTask) {
                                Text(if (state.jobs.cancelling) "取消中…" else stringResource(R.string.image_editor_action_cancel))
                            }
                        }
                    }
                }

                if (!showWorkspace) {
                    EditorStartHub(
                        state = state,
                        onPickImages = { launchPicker(PendingPickerTarget.SINGLE_OR_COLLAGE, useSaf = false) },
                        onPickSafFiles = { launchPicker(PendingPickerTarget.SINGLE_OR_COLLAGE, useSaf = true) },
                        onNewCanvas = { showNewCanvasDialog = true },
                        onStartCollage = { launchPicker(PendingPickerTarget.COLLAGE, useSaf = false) },
                        onStartBatch = { vm.requestSelectTool(EditorToolCategory.BATCH) },
                        onOpenDraft = vm::openDraft,
                        onRequestDeleteDraft = { pendingDeleteDraft = it },
                        onRecoverDraft = vm::recoverCorruptedDraft,
                    )
                } else if (doc == null && state.activeTool == EditorToolCategory.BATCH) {
                    // F43/F17：无文档批量模式为独立清晰工作区，绝不展示一块空白占位画布加窄侧栏
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BatchProcessingPanel(
                                state = state,
                                vm = vm,
                                busy = state.jobs.hasBlockingOperation,
                                onPickBatchImages = { launchPicker(PendingPickerTarget.BATCH) },
                                onExportBatchToTree = {
                                    activeLauncherToken = "saf-tree"
                                    safExportTree.launch(null)
                                },
                                onSaveBatchItemSaf = { item ->
                                    pendingBatchItemForSaf = item
                                    val base = item.asset.displayName.substringBeforeLast('.').ifBlank { "batch_image" }
                                    launchSafCreateDocument(state.batchFormat, "${base}_batch.${state.batchFormat.extension}")
                                },
                                onShareBatchResults = {
                                    vm.shareProcessedBatchResults(onShareStarted = { activeLauncherToken = "share" })
                                },
                            )
                        }
                    }
                } else {
                    // F37：按可用空间预算与 IME 状态精确决策布局形态（不因 600dp 或弹键盘就挤坏画布）
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val budget = resolveEditorLayoutBudget(
                            availWidthDp = maxWidth.value,
                            availHeightDp = maxHeight.value,
                            imeVisible = imeVisible,
                            hasActiveTool = state.activeTool != null,
                            panelExpanded = panelExpanded,
                        )
                        val activeTool = state.activeTool

                        val canvasContent: @Composable (Modifier) -> Unit = { mod ->
                            EditorCanvasStage(
                                state = state,
                                viewportState = viewportState,
                                drawConfig = drawConfig,
                                privacyConfig = privacyConfig,
                                perspectiveEditMode = perspectiveEditMode,
                                compareSplit = compareSplit,
                                compareSplitFraction = compareSplitFraction,
                                holdCompare = holdCompare,
                                onCompareSplitFractionChange = { compareSplitFraction = it },
                                onHoldCompareChange = { holdCompare = it },
                                onCropChange = { nextCrop -> vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(crop = nextCrop)) } },
                                onPerspectiveChange = { nextQuad -> vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(perspective = nextQuad)) } },
                                onStrokeCommit = vm::appendDrawStroke,
                                onPrivacyCommit = { region -> vm.appendPrivacyRegion(privacyConfig.mode, region, privacyConfig.blockSizeDocUnits, privacyConfig.blurRadiusDocUnits, privacyConfig.solidColorArgb) },
                                onSelectLayer = vm::selectLayer,
                                onDragLayer = { id, dx, dy, live ->
                                    if (live) vm.updateLayer(id, "移动图层", liveDraft = true) { l -> l.withTransform(l.transform.copy(x = l.transform.x + dx, y = l.transform.y + dy)) }
                                    else vm.applyToolDraft("移动图层")
                                },
                                onSampleColor = vm::sampleEyedropperAt,
                                onTemporaryGestureActiveChange = { tempCanvasGestureActive = it },
                                onUndoShortcut = vm::undo,
                                onRedoShortcut = vm::redo,
                                onDeleteSelectedShortcut = { state.selectedLayerId?.let(vm::deleteLayer) },
                                onNudgeSelected = { dx, dy ->
                                    state.selectedLayerId?.let { id ->
                                        vm.updateLayer(id, "微调图层") { l -> l.withTransform(l.transform.copy(x = l.transform.x + dx, y = l.transform.y + dy)) }
                                    }
                                },
                                modifier = mod,
                            )
                        }

                        val toolPanelContent: @Composable (EditorToolCategory, Boolean, Modifier) -> Unit = { tool, showExpand, mod ->
                            EditorActiveToolPanel(
                                tool = tool,
                                state = state,
                                vm = vm,
                                drawConfig = drawConfig,
                                onDrawConfigChange = { drawConfig = it },
                                privacyConfig = privacyConfig,
                                onPrivacyConfigChange = { privacyConfig = it },
                                perspectiveEditMode = perspectiveEditMode,
                                onPerspectiveEditModeChange = { perspectiveEditMode = it },
                                showExpandToggle = showExpand,
                                panelExpanded = panelExpanded,
                                onTogglePanelExpanded = { panelExpanded = !panelExpanded },
                                onClosePanel = { vm.requestSelectTool(null) },
                                onSelectToolInGroup = { vm.requestSelectTool(it) },
                                onPickOverlayImages = { launchPicker(PendingPickerTarget.OVERLAY) },
                                onPickReplaceBase = { launchPicker(PendingPickerTarget.REPLACE_BASE) },
                                onPickWatermarkImage = { launchPicker(PendingPickerTarget.WATERMARK) },
                                onPickCollageImages = { launchPicker(PendingPickerTarget.COLLAGE) },
                                onAppendCollageImages = { launchPicker(PendingPickerTarget.COLLAGE_APPEND) },
                                onPickBatchImages = { launchPicker(PendingPickerTarget.BATCH) },
                                onExportBatchToTree = {
                                    activeLauncherToken = "saf-tree"
                                    safExportTree.launch(null)
                                },
                                onSaveBatchItemSaf = { item ->
                                    pendingBatchItemForSaf = item
                                    val base = item.asset.displayName.substringBeforeLast('.').ifBlank { "batch_image" }
                                    launchSafCreateDocument(state.batchFormat, "${base}_batch.${state.batchFormat.extension}")
                                },
                                onShareBatchResults = {
                                    vm.shareProcessedBatchResults(onShareStarted = { activeLauncherToken = "share" })
                                },
                                onRequestDeleteModel = { showDeleteModelDialog = true },
                                modifier = mod,
                            )
                        }

                        fun onGroupClick(group: EditorToolGroup) {
                            if (activeTool?.group == group) {
                                vm.requestSelectTool(null)
                            } else {
                                val target = lastToolByGroup[group] ?: EditorToolCategory.toolsInGroup(group).first()
                                vm.requestSelectTool(target)
                            }
                        }

                        when (budget.mode) {
                            EditorLayoutMode.EXPANDED_THREE_PANE, EditorLayoutMode.COMPACT_LANDSCAPE -> {
                                Row(Modifier.fillMaxSize()) {
                                    // 左侧分组工具 Rail（6 组清晰层级，不把 15 项等权堆满屏，F38）
                                    GroupedToolRail(
                                        activeGroup = activeTool?.group,
                                        railWidthDp = budget.leftRailWidthDp,
                                        compact = budget.mode == EditorLayoutMode.COMPACT_LANDSCAPE,
                                        enabled = !state.jobs.hasBlockingOperation,
                                        onGroupClick = ::onGroupClick,
                                    )
                                    canvasContent(Modifier.weight(1f).fillMaxHeight())
                                    if (activeTool != null) {
                                        toolPanelContent(
                                            activeTool,
                                            false,
                                            Modifier.width(budget.rightPanelWidthDp.dp).fillMaxHeight(),
                                        )
                                    }
                                }
                            }
                            EditorLayoutMode.MEDIUM_SPLIT -> {
                                Column(Modifier.fillMaxSize()) {
                                    Row(Modifier.weight(1f).fillMaxWidth()) {
                                        canvasContent(Modifier.weight(1f).fillMaxHeight())
                                        if (activeTool != null) {
                                            toolPanelContent(
                                                activeTool,
                                                false,
                                                Modifier.width(budget.rightPanelWidthDp.dp).fillMaxHeight(),
                                            )
                                        }
                                    }
                                    GroupedBottomToolBar(
                                        activeGroup = activeTool?.group,
                                        enabled = !state.jobs.hasBlockingOperation,
                                        onGroupClick = ::onGroupClick,
                                    )
                                }
                            }
                            EditorLayoutMode.COMPACT_PORTRAIT -> {
                                Column(Modifier.fillMaxSize()) {
                                    canvasContent(Modifier.weight(1f).fillMaxWidth())
                                    if (activeTool != null) {
                                        toolPanelContent(
                                            activeTool,
                                            true,
                                            Modifier.fillMaxWidth().heightIn(max = budget.bottomPanelMaxHeightDp.dp),
                                        )
                                    }
                                    GroupedBottomToolBar(
                                        activeGroup = activeTool?.group,
                                        enabled = !state.jobs.hasBlockingOperation,
                                        onGroupClick = ::onGroupClick,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // F43：非遮挡状态提示条锚定在工作区顶部（绝不覆盖底部工具条或面板确认按钮！）
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }

    // 导出抽屉（F40：复用共享 KiyoriModalBottomDrawer 动画与延迟动作交接）
    if (showExportSheet && doc != null) {
        val extReq = state.externalRequest
        val allowReturnCopy = extReq?.mode == ExternalEntryMode.ACTION_EDIT && onDeliverExternalResult != null
        val allowCallerOutput = extReq?.mode == ExternalEntryMode.ACTION_EDIT && extReq.callerOutputUri != null && extReq.callerOutputWritable && onDeliverExternalResult != null
        EditorExportSheet(
            state = state,
            onUpdateExport = vm::updateExportSettings,
            onOneTapCompress = vm::applyOneTapCompressionPreset,
            onSaveGallery = vm::exportToGallery,
            onSaveSaf = { format, fileName ->
                pendingBatchItemForSaf = null
                launchSafCreateDocument(format, fileName)
            },
            onShare = {
                vm.exportAndShare(onShareStarted = { activeLauncherToken = "share" })
            },
            onReturnCopyToCaller = if (allowReturnCopy && onDeliverExternalResult != null) ({ vm.exportCopyForCallerResult(onDeliverExternalResult) }) else null,
            onWriteToCallerOutput = if (allowCallerOutput && onDeliverExternalResult != null && extReq?.callerOutputUri != null) ({ vm.exportToCallerOutput(extReq.callerOutputUri, onDeliverExternalResult) }) else null,
            onDismiss = { showExportSheet = false },
        )
    }

    // 未应用工具草案离开确认弹窗（第 5 节：应用并继续 / 放弃更改 / 继续编辑，F16）
    if (state.pendingDraftLeaveAction != null) {
        KiyoriAlertDialog(
            onDismissRequest = { vm.resolvePendingDraftLeave(DraftLeaveChoice.KEEP_EDITING) },
            icon = { Icon(Icons.Outlined.EditNote, null) },
            title = { Text(stringResource(R.string.image_editor_draft_leave_title)) },
            text = { Text(stringResource(R.string.image_editor_draft_leave_body)) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            vm.resolvePendingDraftLeave(DraftLeaveChoice.DISCARD_AND_PROCEED) {
                                exitingConfirmed = true
                                onBack()
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.image_editor_draft_leave_discard)) }
                    FilledTonalButton(
                        onClick = {
                            vm.resolvePendingDraftLeave(DraftLeaveChoice.APPLY_AND_PROCEED) {
                                exitingConfirmed = true
                                onBack()
                            }
                        },
                    ) { Text(stringResource(R.string.image_editor_draft_leave_apply)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.resolvePendingDraftLeave(DraftLeaveChoice.KEEP_EDITING) }) {
                    Text(stringResource(R.string.image_editor_draft_leave_keep))
                }
            },
        )
    }

    // F26：已有活动文档时多选图片意图确认（绝不静默忽略第 2..N 张）
    state.pendingMultiImageImport?.let { pending ->
        KiyoriAlertDialog(
            onDismissRequest = { vm.resolveMultiImageImportChoice("cancel") },
            icon = { Icon(Icons.Outlined.Collections, null) },
            title = { Text("已选择 ${pending.uris.size} 张图片") },
            text = { Text("当前已有打开的文档。请选择如何处理这 ${pending.uris.size} 张图片：") },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.End) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { vm.resolveMultiImageImportChoice("overlay") }) { Text("作为贴图添加") }
                        TextButton(onClick = { vm.resolveMultiImageImportChoice("batch") }) { Text("加入批量") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { vm.resolveMultiImageImportChoice("first_only") }) { Text("仅打开首张") }
                        FilledTonalButton(onClick = { vm.resolveMultiImageImportChoice("collage") }) { Text("新建拼图") }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.resolveMultiImageImportChoice("cancel") }) { Text(stringResource(R.string.image_editor_action_cancel)) }
            },
        )
    }

    // 新建空白画布弹窗
    if (showNewCanvasDialog) {
        NewCanvasDialog(
            onDismiss = { showNewCanvasDialog = false },
            onCreate = { w, h, bg, name ->
                showNewCanvasDialog = false
                vm.createBlankCanvas(w, h, bg, name)
            },
        )
    }

    // 外部请求冲突弹窗（F20：等待保存成功后再打开新图）
    if (state.pendingExternalConflict != null) {
        KiyoriAlertDialog(
            onDismissRequest = { vm.resolveExternalConflict("cancel") },
            icon = { Icon(Icons.Outlined.WarningAmber, null) },
            title = { Text("打开新图片？") },
            text = { Text("当前文档还有未导出的修改。你可以先安全保存当前草稿再打开新图片，或将新图片作为叠加图层加入当前画布。") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.resolveExternalConflict("add_overlay") }) { Text("作为图层添加") }
                    FilledTonalButton(onClick = { vm.resolveExternalConflict("save_and_open") }) { Text("存草稿并打开") }
                }
            },
            dismissButton = { TextButton(onClick = { vm.resolveExternalConflict("cancel") }) { Text(stringResource(R.string.image_editor_action_cancel)) } },
        )
    }

    if (showCancelDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showCancelDialog = false },
            icon = { Icon(Icons.Outlined.StopCircle, null) },
            title = { Text("取消当前任务？") },
            text = { Text("取消后将等待后台清理收敛；当前文档与已完成项会保留，模型下载断点也会保留。") },
            confirmButton = {
                TextButton(onClick = { showCancelDialog = false; vm.cancelActiveTask() }) { Text("取消任务") }
            },
            dismissButton = { TextButton(onClick = { showCancelDialog = false }) { Text("继续等待") } },
        )
    }

    if (showDeleteModelDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showDeleteModelDialog = false },
            title = { Text("删除所选超分模型？") },
            text = { Text("删除该模型权重及下载断点，不会影响其他模型和已编辑图片。") },
            confirmButton = {
                TextButton(
                    onClick = { showDeleteModelDialog = false; vm.deleteSelectedModel() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { showDeleteModelDialog = false }) { Text("保留") } },
        )
    }

    pendingDeleteDraft?.let { draft ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingDeleteDraft = null },
            title = { Text("删除本地草稿？") },
            text = { Text("将永久删除草稿“${draft.name}”及其未被引用的本地临时副本，原相册文件不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = draft.documentId
                        pendingDeleteDraft = null
                        vm.deleteDraft(id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteDraft = null }) { Text(stringResource(R.string.image_editor_action_cancel)) } },
        )
    }
}

/** 6 组底栏（单行全部可见，不套 NavigationBar 顶级导航语义，支持非颜色底部指示条与完整选中语义，F38/F42）。 */
@Composable
private fun GroupedBottomToolBar(
    activeGroup: EditorToolGroup?,
    enabled: Boolean,
    onGroupClick: (EditorToolGroup) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorToolGroup.entries.forEach { group ->
                val isSelected = activeGroup == group
                val title = groupTitle(group)
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .clip(KiyoriUiShapes.control)
                        .selectable(selected = isSelected, enabled = enabled, role = Role.Tab) { onGroupClick(group) }
                        .semantics {
                            contentDescription = "$title 工具组"
                            selected = isSelected
                        },
                ) {
                    Column(
                        Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = groupIcon(group),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isSelected) {
                            Spacer(Modifier.height(2.dp))
                            Box(
                                Modifier
                                    .width(18.dp)
                                    .height(2.dp)
                                    .clip(KiyoriUiShapes.pill)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 宽屏/横屏左侧 6 组 Rail（取代 15 项平铺长列，F38）。 */
@Composable
private fun GroupedToolRail(
    activeGroup: EditorToolGroup?,
    railWidthDp: Float,
    compact: Boolean,
    enabled: Boolean,
    onGroupClick: (EditorToolGroup) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(railWidthDp.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        EditorToolGroup.entries.forEach { group ->
            val isSelected = activeGroup == group
            val title = groupTitle(group)
            Surface(
                shape = KiyoriUiShapes.control,
                color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (compact) 46.dp else 54.dp)
                    .clip(KiyoriUiShapes.control)
                    .selectable(selected = isSelected, enabled = enabled, role = Role.Tab) { onGroupClick(group) }
                    .semantics {
                        contentDescription = "$title 工具组"
                        selected = isSelected
                    },
            ) {
                Column(
                    Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = groupIcon(group),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!compact) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTopBar(
    state: ImageEditorUiState,
    compareSplit: Boolean,
    showMoreMenu: Boolean,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onExportClick: () -> Unit,
    onToggleMore: () -> Unit,
    onDismissMore: () -> Unit,
    onToggleSplitCompare: () -> Unit,
    onSaveDraft: () -> Unit,
    onOpenSafPicker: () -> Unit,
    onNewCanvas: () -> Unit,
    onReturnToHub: () -> Unit,
    onOpenBatch: () -> Unit,
    onRetryDraftSave: () -> Unit,
) {
    val doc = state.effectiveDocument
    val busy = state.jobs.hasBlockingOperation
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.image_editor_action_back))
            }
        },
        title = {
            Column {
                Text(
                    text = doc?.name ?: if (state.activeTool == EditorToolCategory.BATCH) stringResource(R.string.image_editor_hub_batch) else stringResource(R.string.image_editor_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // F43：精炼可辨的状态副标题，不在顶栏长期挤占“· 修订 #N”；保存失败可点击重试
                if (doc != null) {
                    val isFailed = state.lastDraftSaveError != null
                    val statusText = when {
                        isFailed -> stringResource(R.string.image_editor_status_draft_save_failed)
                        state.jobs.savingDraft -> stringResource(R.string.image_editor_status_saving_draft)
                        state.hasUnsavedExportChanges -> stringResource(R.string.image_editor_status_unexported)
                        else -> stringResource(R.string.image_editor_status_exported)
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (isFailed) Modifier.clickable(onClick = onRetryDraftSave) else Modifier,
                    )
                }
            }
        },
        actions = {
            if (doc != null) {
                IconButton(enabled = !busy && (state.canUndo || state.hasUncommittedToolDraft), onClick = onUndo, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, "${stringResource(R.string.image_editor_action_undo)}${state.undoLabel?.let { "：$it" }.orEmpty()}")
                }
                IconButton(enabled = !busy && state.canRedo && !state.hasUncommittedToolDraft, onClick = onRedo, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, "${stringResource(R.string.image_editor_action_redo)}${state.redoLabel?.let { "：$it" }.orEmpty()}")
                }
                Button(
                    enabled = !busy,
                    onClick = onExportClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 40.dp),
                ) { Text(stringResource(R.string.image_editor_action_export)) }
            }
            Box {
                IconButton(onClick = onToggleMore, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.image_editor_action_more))
                }
                DropdownMenu(expanded = showMoreMenu, onDismissRequest = onDismissMore) {
                    if (doc != null) {
                        DropdownMenuItem(text = { Text("立即保存草稿") }, enabled = !busy, onClick = onSaveDraft, leadingIcon = { Icon(Icons.Outlined.Save, null) })
                        DropdownMenuItem(text = { Text(if (compareSplit) "关闭分屏对比" else "开启分屏对比") }, onClick = onToggleSplitCompare, leadingIcon = { Icon(Icons.Outlined.Compare, null) })
                        DropdownMenuItem(text = { Text("返回启动页 / 最近草稿") }, enabled = !busy, onClick = onReturnToHub, leadingIcon = { Icon(Icons.Outlined.Home, null) })
                    }
                    DropdownMenuItem(text = { Text("从文件选择器导入 (SAF)") }, enabled = !busy, onClick = onOpenSafPicker, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.image_editor_hub_new_canvas)) }, enabled = !busy, onClick = onNewCanvas, leadingIcon = { Icon(Icons.Outlined.AddBox, null) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.image_editor_hub_batch)) }, enabled = !busy, onClick = onOpenBatch, leadingIcon = { Icon(Icons.Outlined.Collections, null) })
                }
            }
        },
    )
}

/**
 * 重构后的精炼启动页（F43）：
 * - 去除重复大标题与技术宣传句；主动作“选择图片”清晰突出，SAF 作为次级来源选项；
 * - 宽屏（>=720dp）采用平衡双栏布局（左创作入口、右最近草稿），消除长按钮+大块空洞；
 * - 无草稿时保持克制空态；有草稿时展示缩略图、尺寸、时间、缺失素材状态与带确认的删除按钮。
 */
@Composable
private fun EditorStartHub(
    state: ImageEditorUiState,
    onPickImages: () -> Unit,
    onPickSafFiles: () -> Unit,
    onNewCanvas: () -> Unit,
    onStartCollage: () -> Unit,
    onStartBatch: () -> Unit,
    onOpenDraft: (String) -> Unit,
    onRequestDeleteDraft: (DraftSummary) -> Unit,
    onRecoverDraft: (String) -> Unit,
) {
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val busy = state.jobs.hasBlockingOperation

    val actionPane: @Composable (Modifier) -> Unit = { mod ->
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = mod,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onPickImages,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.image_editor_hub_pick_images), style = MaterialTheme.typography.titleSmall)
                }
                val useFlowSecondary = LocalDensity.current.fontScale >= 1.35f
                if (useFlowSecondary) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(enabled = !busy, onClick = onNewCanvas, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.AddBox, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.image_editor_hub_new_canvas))
                        }
                        FilledTonalButton(enabled = !busy, onClick = onStartCollage, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.ViewAgenda, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.image_editor_hub_collage))
                        }
                        FilledTonalButton(enabled = !busy, onClick = onStartBatch, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.Collections, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.image_editor_hub_batch))
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(enabled = !busy, onClick = onNewCanvas, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Outlined.AddBox, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.image_editor_hub_new_canvas), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(enabled = !busy, onClick = onStartCollage, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Outlined.ViewAgenda, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.image_editor_hub_collage), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(enabled = !busy, onClick = onStartBatch, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Outlined.Collections, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.image_editor_hub_batch), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                TextButton(
                    enabled = !busy,
                    onClick = onPickSafFiles,
                    modifier = Modifier.align(Alignment.End).heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.image_editor_hub_pick_saf))
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val useTwoColumnHub = maxWidth >= 720.dp
        if (useTwoColumnHub) {
            Row(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Top,
            ) {
                actionPane(Modifier.widthIn(min = 280.dp, max = 360.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    hubDraftsItems(state, dateFmt, onOpenDraft, onRequestDeleteDraft, onRecoverDraft)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item {
                    actionPane(Modifier.widthIn(max = 560.dp).fillMaxWidth())
                }
                hubDraftsItems(state, dateFmt, onOpenDraft, onRequestDeleteDraft, onRecoverDraft)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.hubDraftsItems(
    state: ImageEditorUiState,
    dateFmt: SimpleDateFormat,
    onOpenDraft: (String) -> Unit,
    onRequestDeleteDraft: (DraftSummary) -> Unit,
    onRecoverDraft: (String) -> Unit,
) {
    if (state.corruptedDrafts.isNotEmpty()) {
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.image_editor_hub_corrupted_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                state.corruptedDrafts.forEach { bad ->
                    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.errorContainer) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(bad.fileName, style = MaterialTheme.typography.titleSmall)
                                Text(bad.reason, style = MaterialTheme.typography.bodySmall)
                            }
                            if (bad.hasBackup) {
                                TextButton(onClick = { onRecoverDraft(bad.documentId) }) { Text(stringResource(R.string.image_editor_hub_recover_backup)) }
                            }
                        }
                    }
                }
            }
        }
    }

    item {
        Text(
            text = if (state.recentDrafts.isNotEmpty()) "${stringResource(R.string.image_editor_hub_recent_drafts)}（${state.recentDrafts.size}）"
            else stringResource(R.string.image_editor_hub_recent_drafts),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }

    if (state.recentDrafts.isEmpty()) {
        item {
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.image_editor_hub_no_drafts),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    } else {
        items(state.recentDrafts, key = { it.documentId }) { draft ->
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().clip(KiyoriUiShapes.card).clickable { onOpenDraft(draft.documentId) },
            ) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (draft.thumbnailFile != null) {
                        AsyncImage(draft.thumbnailFile, draft.name, Modifier.size(56.dp).clip(KiyoriUiShapes.control), contentScale = ContentScale.Crop)
                    } else {
                        Box(Modifier.size(56.dp).clip(KiyoriUiShapes.control).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Image, null)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(draft.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${draft.width} × ${draft.height} · ${draft.layerCount} 图层 · ${dateFmt.format(Date(draft.updatedAtMs))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (draft.missingAssetCount > 0) {
                            Text(
                                "缺少 ${draft.missingAssetCount} 个关联素材（打开后可替换修复）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    IconButton(onClick = { onRequestDeleteDraft(draft) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, "删除草稿 ${draft.name}")
                    }
                }
            }
        }
    }
}

@Composable
private fun NewCanvasDialog(
    onDismiss: () -> Unit,
    onCreate: (Int, Int, Int, String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("新建画布") }
    var wText by rememberSaveable { mutableStateOf("1080") }
    var hText by rememberSaveable { mutableStateOf("1080") }
    var bg by rememberSaveable { mutableIntStateOf(AndroidColor.WHITE) }
    val w = wText.toIntOrNull()
    val h = hText.toIntOrNull()
    val valid = w != null && h != null && w in 1..32768 && h in 1..32768 && w.toLong() * h <= 32_000_000L

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.image_editor_hub_new_canvas)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KiyoriCompactTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("画布名称") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriCompactTextField(wText, { if (it.length <= 5 && it.all(Char::isDigit)) wText = it }, Modifier.weight(1f), label = { Text("宽 / px") }, singleLine = true, isError = w == null || w !in 1..32768, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    KiyoriCompactTextField(hText, { if (it.length <= 5 && it.all(Char::isDigit)) hText = it }, Modifier.weight(1f), label = { Text("高 / px") }, singleLine = true, isError = h == null || h !in 1..32768, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                if (!valid) {
                    Text("请输入有效宽高（单边 1–32768，总计不超过 3200 万像素）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("1:1" to (1080 to 1080), "16:9" to (1920 to 1080), "9:16" to (1080 to 1920), "4:3" to (1600 to 1200)).forEach { (label, dim) ->
                        SuggestionChip(onClick = { wText = dim.first.toString(); hText = dim.second.toString() }, label = { Text(label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("白色" to AndroidColor.WHITE, "透明" to AndroidColor.TRANSPARENT, "黑色" to AndroidColor.BLACK).forEach { (label, color) ->
                        FilterChip(selected = bg == color, onClick = { bg = color }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onCreate(w!!, h!!, bg, name) }) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.image_editor_action_cancel)) } },
    )
}

@Composable
private fun groupTitle(group: EditorToolGroup): String = when (group) {
    EditorToolGroup.BASIC -> stringResource(R.string.image_editor_group_basic)
    EditorToolGroup.COLOR -> stringResource(R.string.image_editor_group_color)
    EditorToolGroup.ANNOTATE -> stringResource(R.string.image_editor_group_annotate)
    EditorToolGroup.PRIVACY -> stringResource(R.string.image_editor_group_privacy)
    EditorToolGroup.COMPOSE -> stringResource(R.string.image_editor_group_compose)
    EditorToolGroup.ENHANCE -> stringResource(R.string.image_editor_group_enhance)
}

private fun groupIcon(group: EditorToolGroup): ImageVector = when (group) {
    EditorToolGroup.BASIC -> Icons.Outlined.Crop
    EditorToolGroup.COLOR -> Icons.Outlined.Tune
    EditorToolGroup.ANNOTATE -> Icons.Outlined.Brush
    EditorToolGroup.PRIVACY -> Icons.Outlined.GridOn
    EditorToolGroup.COMPOSE -> Icons.Outlined.ViewAgenda
    EditorToolGroup.ENHANCE -> Icons.Outlined.AutoAwesome
}
