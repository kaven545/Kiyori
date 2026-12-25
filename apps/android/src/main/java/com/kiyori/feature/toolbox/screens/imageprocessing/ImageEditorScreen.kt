package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDraggableBottomDrawer
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriGlassIconButton
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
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
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalKiyoriResolvedAppearance.current?.config?.hapticsEnabled != false
    val reducedMotion = rememberKiyoriReducedMotion()
    fun performEditorHaptic(type: HapticFeedbackType = HapticFeedbackType.TextHandleMove) {
        if (hapticsEnabled) haptic.performHapticFeedback(type)
    }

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
    var perspectiveEditMode by rememberSaveable { mutableStateOf(false) }
    var tempCanvasGestureActive by remember { mutableStateOf(false) }
    var exitAfterCancelRequested by remember { mutableStateOf(false) }
    var exitingConfirmed by remember { mutableStateOf(false) }
    // 浏览器同款三态工具抽屉状态：保持退出动画完成再卸载，且允许直接画布工具（裁剪/涂鸦/马赛克）收起抽屉后继续在全画布操作
    var toolDrawerOpen by rememberSaveable { mutableStateOf(false) }
    var keepToolDrawerMounted by remember { mutableStateOf(false) }
    var lastDrawerTool by remember { mutableStateOf<EditorToolCategory?>(null) }
    var clearToolOnDrawerHidden by remember { mutableStateOf(false) }
    var reopenDrawerAfterEyedropper by remember { mutableStateOf(false) }
    /** 非空时展示“是否保存当前编辑？”离开确认弹窗；值为 true 返回图片编辑首页，false 返回外部调用方。 */
    var pendingLeaveReturnToHub by remember { mutableStateOf<Boolean?>(null) }

    // 跨断点/旋转/IME 提升的画布视口与工具配置状态（F37）
    val doc = state.effectiveDocument
    val viewportState = remember(doc?.documentId) { EditorViewportState() }
    var drawConfig by remember { mutableStateOf(InteractiveDrawConfig()) }
    var privacyConfig by remember { mutableStateOf(InteractivePrivacyConfig()) }
    val lastToolByGroup = remember { mutableStateMapOf<EditorToolGroup, EditorToolCategory>() }
    val isExternalEntry = state.externalRequest != null && state.externalRequest?.mode != ExternalEntryMode.NONE

    LaunchedEffect(state.activeTool, doc?.documentId) {
        val t = state.activeTool
        if (t != null && doc != null) {
            lastToolByGroup[t.group] = t
            lastDrawerTool = t
            clearToolOnDrawerHidden = false
            toolDrawerOpen = true
            keepToolDrawerMounted = true
            if (t != EditorToolCategory.CROP) perspectiveEditMode = false
        } else {
            toolDrawerOpen = false
            perspectiveEditMode = false
        }
    }

    // 吸色时自动收起工具抽屉让整幅画布 100% 无遮挡，取色完成后自动重新打开抽屉
    LaunchedEffect(state.activeEyedropperTarget) {
        if (state.activeEyedropperTarget != null && toolDrawerOpen) {
            reopenDrawerAfterEyedropper = true
            clearToolOnDrawerHidden = false
            toolDrawerOpen = false
        }
    }
    LaunchedEffect(state.eyedropperSample?.seq) {
        if (state.eyedropperSample != null && reopenDrawerAfterEyedropper && state.activeTool != null) {
            reopenDrawerAfterEyedropper = false
            keepToolDrawerMounted = true
            toolDrawerOpen = true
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

    fun dismissToolDrawer(clearToolAfterHide: Boolean) {
        val currentTool = state.activeTool
        if (clearToolAfterHide && state.hasUncommittedToolDraft) {
            vm.requestDraftLeaveDecision(PendingDraftLeaveAction.CloseToolPanel)
            return
        }
        clearToolOnDrawerHidden = clearToolAfterHide && currentTool != null
        toolDrawerOpen = false
    }

    // 系统 Back、顶栏左上角返回、壳路由 guard 共用同一 resolveEditorBackDecision 状态机
    fun executeBackDecision(fromRouteGuard: Boolean): Boolean {
        if (exitingConfirmed) return true
        val hasTopOverlay = showMoreMenu ||
            showNewCanvasDialog ||
            showCancelDialog ||
            showDeleteModelDialog ||
            pendingDeleteDraft != null ||
            pendingLeaveReturnToHub != null ||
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
                hasDocumentModifications = state.hasDocumentModifications,
                activeTool = state.activeTool,
                toolDrawerOpen = toolDrawerOpen,
                isExternalEntry = isExternalEntry,
            ),
        )

        return when (decision) {
            EditorBackDecision.DismissTopOverlay -> {
                when {
                    showMoreMenu -> showMoreMenu = false
                    pendingLeaveReturnToHub != null -> pendingLeaveReturnToHub = null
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
                false
            }
            EditorBackDecision.CancelTemporaryCanvasMode -> {
                reopenDrawerAfterEyedropper = false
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
            EditorBackDecision.CloseToolDrawer -> {
                val keepOnCanvas = state.activeTool?.isDirectCanvasTool() == true
                dismissToolDrawer(clearToolAfterHide = !keepOnCanvas)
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
            is EditorBackDecision.LeaveDocumentDirectly -> {
                if (decision.returnToHub) {
                    vm.discardDocumentToHub()
                } else {
                    vm.discardDocumentToHub {
                        if (!fromRouteGuard) {
                            exitingConfirmed = true
                            onBack()
                        } else {
                            exitingConfirmed = true
                            onBack()
                        }
                    }
                }
                false
            }
            is EditorBackDecision.ConfirmLeaveDocument -> {
                pendingLeaveReturnToHub = decision.returnToHub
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
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    LaunchedEffect(state.statusMessageId) {
        val msg = state.statusMessage
        val id = state.statusMessageId
        if (msg != null && id > 0L) {
            snackbarFeedback.show(msg)
            vm.dismissStatusMessage(id)
        }
    }

    val showWorkspace = doc != null || state.activeTool == EditorToolCategory.BATCH
    val imeVisible = WindowInsets.ime.getBottom(density) > 0

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .kiyoriMistBackdrop(kiyoriMistBackdropColors()),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            EditorTopBar(
                state = state,
                compareSplit = compareSplit,
                showMoreMenu = showMoreMenu,
                onBack = { executeBackDecision(fromRouteGuard = false) },
                onUndo = {
                    performEditorHaptic(HapticFeedbackType.TextHandleMove)
                    vm.undo()
                },
                onRedo = {
                    performEditorHaptic(HapticFeedbackType.TextHandleMove)
                    vm.redo()
                },
                onExportClick = { showExportSheet = true },
                onToggleMore = { showMoreMenu = !showMoreMenu },
                onDismissMore = { showMoreMenu = false },
                onToggleSplitCompare = { compareSplit = !compareSplit; showMoreMenu = false },
                onSaveDraft = { vm.saveCurrentDraftNow(); showMoreMenu = false },
                onOpenSafPicker = { showMoreMenu = false; launchPicker(PendingPickerTarget.SINGLE_OR_COLLAGE, useSaf = true) },
                onNewCanvas = { showMoreMenu = false; showNewCanvasDialog = true },
                onReturnToHub = {
                    showMoreMenu = false
                    if (state.hasDocumentModifications) {
                        pendingLeaveReturnToHub = true
                    } else {
                        vm.discardDocumentToHub()
                    }
                },
                onOpenBatch = { showMoreMenu = false; vm.requestSelectTool(EditorToolCategory.BATCH) },
                onRetryDraftSave = { vm.saveCurrentDraftNow() },
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            Column(Modifier.fillMaxSize()) {
                // 错误横幅（独立于状态提示，带明确关闭/重试动作）
                AnimatedVisibility(
                    visible = state.errorMessage != null,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    state.errorMessage?.let { err ->
                        val errId = state.errorMessageId
                        Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                                TextButton(onClick = { vm.dismissErrorMessage(errId) }) { Text("知道了") }
                            }
                        }
                    }
                }
                // 进行中任务进度条
                AnimatedVisibility(
                    visible = state.jobs.hasBlockingOperation,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(state.jobs.stage, style = MaterialTheme.typography.labelMedium)
                                state.jobs.progress?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth()) }
                                    ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            OutlinedButton(
                                enabled = !state.jobs.cancelling,
                                onClick = vm::cancelActiveTask,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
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
                            .navigationBarsPadding()
                            .imePadding()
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
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val budget = resolveEditorLayoutBudget(
                            availWidthDp = maxWidth.value,
                            availHeightDp = maxHeight.value,
                            imeVisible = imeVisible,
                            hasActiveTool = state.activeTool != null,
                            panelExpanded = false,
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

                        val toolPanelContent: @Composable (EditorToolCategory, Boolean, Modifier) -> Unit = { tool, inDrawer, mod ->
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
                                inBottomDrawer = inDrawer,
                                onCollapseToCanvas = if (inDrawer && tool.isDirectCanvasTool()) ({
                                    dismissToolDrawer(clearToolAfterHide = false)
                                }) else null,
                                onClosePanel = {
                                    if (inDrawer) {
                                        dismissToolDrawer(clearToolAfterHide = true)
                                    } else {
                                        vm.requestSelectTool(null)
                                    }
                                },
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
                                if (budget.mode == EditorLayoutMode.COMPACT_PORTRAIT && !toolDrawerOpen) {
                                    // 直接画布模式已收起抽屉时，再次点击同组图标可立即重开参数抽屉
                                    lastDrawerTool = activeTool
                                    keepToolDrawerMounted = true
                                    clearToolOnDrawerHidden = false
                                    toolDrawerOpen = true
                                } else if (budget.mode == EditorLayoutMode.COMPACT_PORTRAIT) {
                                    dismissToolDrawer(clearToolAfterHide = !activeTool.isDirectCanvasTool())
                                } else {
                                    vm.requestSelectTool(null)
                                }
                            } else {
                                val target = lastToolByGroup[group] ?: EditorToolCategory.toolsInGroup(group).first()
                                vm.requestSelectTool(target)
                            }
                        }

                        when (budget.mode) {
                            EditorLayoutMode.EXPANDED_THREE_PANE, EditorLayoutMode.COMPACT_LANDSCAPE -> {
                                Row(Modifier.fillMaxSize()) {
                                    GroupedToolRail(
                                        activeGroup = activeTool?.group,
                                        railWidthDp = budget.leftRailWidthDp,
                                        compact = budget.mode == EditorLayoutMode.COMPACT_LANDSCAPE,
                                        enabled = !state.jobs.hasBlockingOperation,
                                        onGroupClick = ::onGroupClick,
                                    )
                                    canvasContent(Modifier.weight(1f).fillMaxHeight())
                                    if (activeTool != null) {
                                        HorizontalDivider(
                                            modifier = Modifier.fillMaxHeight().width(0.5.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                        toolPanelContent(
                                            activeTool,
                                            false,
                                            Modifier.width(budget.rightPanelWidthDp.dp).fillMaxHeight().navigationBarsPadding().imePadding(),
                                        )
                                    }
                                }
                            }
                            EditorLayoutMode.MEDIUM_SPLIT -> {
                                Column(Modifier.fillMaxSize()) {
                                    Row(Modifier.weight(1f).fillMaxWidth()) {
                                        canvasContent(Modifier.weight(1f).fillMaxHeight())
                                        if (activeTool != null) {
                                            HorizontalDivider(
                                                modifier = Modifier.fillMaxHeight().width(0.5.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                            )
                                            toolPanelContent(
                                                activeTool,
                                                false,
                                                Modifier.width(budget.rightPanelWidthDp.dp).fillMaxHeight().imePadding(),
                                            )
                                        }
                                    }
                                    if (!imeVisible) {
                                        GroupedBottomToolBar(
                                            activeGroup = activeTool?.group,
                                            hasCollapsedDirectTool = false,
                                            enabled = !state.jobs.hasBlockingOperation,
                                            onGroupClick = ::onGroupClick,
                                        )
                                    }
                                }
                            }
                            EditorLayoutMode.COMPACT_PORTRAIT -> {
                                val workspaceHeightDp = maxHeight
                                val drawerTool = activeTool ?: lastDrawerTool
                                val (canvasBackdrop, _) = rememberEditorCanvasBackdrop()
                                val drawerCanvasClearance by animateDpAsState(
                                    targetValue = if (toolDrawerOpen && drawerTool != null) {
                                        val frac = resolveEditorToolDrawerPartialFraction(drawerTool)
                                        (workspaceHeightDp * frac - 60.dp).coerceAtLeast(0.dp)
                                    } else {
                                        0.dp
                                    },
                                    animationSpec = KiyoriMotion.spatialSpringSpec(reducedMotion),
                                    label = "editor_canvas_drawer_clearance",
                                )
                                Box(Modifier.fillMaxSize()) {
                                    Column(Modifier.fillMaxSize()) {
                                        Box(Modifier.weight(1f).fillMaxWidth().background(canvasBackdrop)) {
                                            // 留白是非负布局尺寸；空间弹簧回零时可越过零点，必须约束当前帧而非仅约束目标。
                                            canvasContent(Modifier.fillMaxSize().padding(bottom = drawerCanvasClearance.coerceAtLeast(0.dp)))
                                        }
                                        // 当直接画布工具（裁剪/涂鸦/马赛克）收起抽屉后，在底栏上方展示轻量 M3 快捷操作条
                                        AnimatedVisibility(
                                            visible = activeTool != null && !toolDrawerOpen && !keepToolDrawerMounted && !imeVisible,
                                            enter = KiyoriMotion.panelEnter(reducedMotion),
                                            exit = KiyoriMotion.panelExit(reducedMotion),
                                        ) {
                                            activeTool?.let { directTool ->
                                                DirectCanvasToolBar(
                                                    tool = directTool,
                                                    hasDraft = state.hasUncommittedToolDraft,
                                                    busy = state.jobs.hasBlockingOperation,
                                                    onOpenOptions = {
                                                        lastDrawerTool = directTool
                                                        keepToolDrawerMounted = true
                                                        clearToolOnDrawerHidden = false
                                                        toolDrawerOpen = true
                                                    },
                                                    onCancelDraft = vm::cancelToolDraft,
                                                    onApplyDraft = {
                                                        performEditorHaptic(HapticFeedbackType.LongPress)
                                                        vm.applyToolDraft("应用${directTool.title}")
                                                    },
                                                    onExitTool = { vm.requestSelectTool(null) },
                                                )
                                            }
                                        }
                                        if (!imeVisible) {
                                            GroupedBottomToolBar(
                                                activeGroup = activeTool?.group,
                                                hasCollapsedDirectTool = activeTool != null && !toolDrawerOpen,
                                                enabled = !state.jobs.hasBlockingOperation,
                                                onGroupClick = ::onGroupClick,
                                            )
                                        }
                                    }

                                    // 浏览器历史/下载同款三态可拖拽底部抽屉（支持半展开实时预览 + 上拉全展开 + 下拉/点外收起）
                                    if (drawerTool != null && (toolDrawerOpen || keepToolDrawerMounted)) {
                                        val isDirect = drawerTool.isDirectCanvasTool()
                                        KiyoriDraggableBottomDrawer(
                                            isVisible = toolDrawerOpen,
                                            partialVisibleFraction = resolveEditorToolDrawerPartialFraction(drawerTool),
                                            onDismissRequest = {
                                                dismissToolDrawer(clearToolAfterHide = !isDirect)
                                            },
                                            onHidden = {
                                                keepToolDrawerMounted = false
                                                val shouldClear = clearToolOnDrawerHidden
                                                clearToolOnDrawerHidden = false
                                                if (shouldClear && state.activeTool != null && !state.hasUncommittedToolDraft) {
                                                    vm.requestSelectTool(null)
                                                }
                                            },
                                            confirmDismiss = {
                                                if (state.jobs.hasBlockingOperation) {
                                                    false
                                                } else if (!isDirect && state.hasUncommittedToolDraft) {
                                                    vm.requestDraftLeaveDecision(PendingDraftLeaveAction.CloseToolPanel)
                                                    false
                                                } else {
                                                    true
                                                }
                                            },
                                            gesturesEnabled = !state.jobs.hasBlockingOperation,
                                            scrimAlpha = 0.08f,
                                            surfaceBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                            modifier = Modifier.fillMaxSize().imePadding(),
                                        ) {
                                            toolPanelContent(drawerTool, true, Modifier.fillMaxSize())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // F43：非遮挡状态提示条锚定在工作区顶部（绝不覆盖底部工具条或面板确认按钮！）
            SnackbarHost(
                hostState = snackbarFeedback.hostState,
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

    // 离开当前图片编辑确认弹窗：返回图片编辑首页（或外部来源）前明确询问“保存草稿 / 去导出 / 不保存 / 取消”
    pendingLeaveReturnToHub?.let { returnToHub ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingLeaveReturnToHub = null },
            icon = { Icon(Icons.Outlined.Save, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.image_editor_exit_save_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(
                            if (returnToHub) R.string.image_editor_exit_save_body_hub
                            else R.string.image_editor_exit_save_body_external,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (doc != null) {
                        Surface(
                            onClick = {
                                pendingLeaveReturnToHub = null
                                showExportSheet = true
                            },
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.image_editor_exit_export),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = if (state.hasUnsavedExportChanges) "当前有未导出修改，可立即保存到相册或分享" else "当前最新内容已导出，也可再次另存或分享",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                    )
                                }
                                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            pendingLeaveReturnToHub = null
                            toolDrawerOpen = false
                            keepToolDrawerMounted = false
                            vm.discardDocumentToHub(
                                onDiscarded = if (!returnToHub) {
                                    {
                                        exitingConfirmed = true
                                        onBack()
                                    }
                                } else null,
                            )
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.image_editor_exit_discard)) }
                    Button(
                        onClick = {
                            pendingLeaveReturnToHub = null
                            toolDrawerOpen = false
                            keepToolDrawerMounted = false
                            vm.closeDocumentToHub(
                                onClosed = if (!returnToHub) {
                                    {
                                        exitingConfirmed = true
                                        onBack()
                                    }
                                } else null,
                            )
                        },
                    ) { Text(stringResource(R.string.image_editor_exit_save_draft)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLeaveReturnToHub = null }) {
                    Text(stringResource(R.string.image_editor_action_cancel))
                }
            },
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
                            performEditorHaptic(HapticFeedbackType.LongPress)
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
        KiyoriConfirmDialog(
            title = "取消当前任务？",
            message = "取消后将等待后台清理收敛；当前文档与已完成项会保留，模型下载断点也会保留。",
            confirmText = "取消任务",
            dismissText = "继续等待",
            destructive = true,
            icon = { Icon(Icons.Outlined.StopCircle, null) },
            onConfirm = {
                showCancelDialog = false
                vm.cancelActiveTask()
            },
            onDismiss = { showCancelDialog = false },
        )
    }

    if (showDeleteModelDialog) {
        KiyoriConfirmDialog(
            title = "删除所选超分模型？",
            message = "删除该模型权重及下载断点，不会影响其他模型和已编辑图片。",
            confirmText = "删除",
            dismissText = "保留",
            destructive = true,
            onConfirm = {
                showDeleteModelDialog = false
                vm.deleteSelectedModel()
            },
            onDismiss = { showDeleteModelDialog = false },
        )
    }

    pendingDeleteDraft?.let { draft ->
        KiyoriConfirmDialog(
            title = "删除本地草稿？",
            message = "将永久删除草稿“${draft.name}”及其未被引用的本地临时副本，原相册文件不受影响。",
            confirmText = "删除",
            dismissText = stringResource(R.string.image_editor_action_cancel),
            destructive = true,
            onConfirm = {
                val id = draft.documentId
                pendingDeleteDraft = null
                vm.deleteDraft(id)
            },
            onDismiss = { pendingDeleteDraft = null },
        )
    }
}

/** 直接画布工具（裁剪/涂鸦/马赛克）收起抽屉后的轻量 Material 3 快捷操作条：随时重开参数抽屉或取消/应用。 */
@Composable
private fun DirectCanvasToolBar(
    tool: EditorToolCategory,
    hasDraft: Boolean,
    busy: Boolean,
    onOpenOptions: () -> Unit,
    onCancelDraft: () -> Unit,
    onApplyDraft: () -> Unit,
    onExitTool: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = tool.group.iconVector(),
                    tone = tool.group.semanticTone(),
                    toneIsAuthoritative = true,
                    contentDescription = null,
                    containerSize = 30.dp,
                    iconSize = 16.dp,
                    shape = KiyoriUiShapes.small,
                )
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    enabled = !busy,
                    onClick = onOpenOptions,
                    shape = KiyoriUiShapes.pill,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.image_editor_action_tool_options), style = MaterialTheme.typography.labelMedium)
                }
                if (hasDraft) {
                    IconButton(enabled = !busy, onClick = onCancelDraft, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.image_editor_action_cancel))
                    }
                    FilledIconButton(enabled = !busy, onClick = onApplyDraft, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Check, stringResource(R.string.image_editor_action_apply))
                    }
                } else {
                    IconButton(enabled = !busy, onClick = onExitTool, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.image_editor_action_close))
                    }
                }
            }
        }
    }
}

/** 现代 Material 3 分组底栏：实色 surface + 顶部分隔线 + M3 胶囊选中指示器；窄屏/大字号自动支持横向平滑滚动，绝不截断标签。 */
@Composable
private fun GroupedBottomToolBar(
    activeGroup: EditorToolGroup?,
    hasCollapsedDirectTool: Boolean,
    enabled: Boolean,
    onGroupClick: (EditorToolGroup) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val minSlotWidth = (60f * fontScale).dp
                val needsScroll = minSlotWidth * EditorToolGroup.entries.size > (maxWidth - 8.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (needsScroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal = if (needsScroll) 6.dp else 4.dp, vertical = 6.dp),
                    horizontalArrangement = if (needsScroll) Arrangement.spacedBy(4.dp) else Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorToolGroup.entries.forEach { group ->
                        val isSelected = activeGroup == group
                        val title = groupTitle(group)
                        val interactionSource = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .then(if (needsScroll) Modifier.widthIn(min = minSlotWidth) else Modifier.weight(1f))
                                .heightIn(min = 52.dp)
                                .kiyoriPressScale(interactionSource)
                                .clip(KiyoriUiShapes.control)
                                .selectable(
                                    selected = isSelected,
                                    enabled = enabled,
                                    role = Role.Tab,
                                    interactionSource = interactionSource,
                                    indication = ripple(bounded = true),
                                ) { onGroupClick(group) }
                                .semantics {
                                    contentDescription = "$title 工具组"
                                    selected = isSelected
                                }
                                .padding(horizontal = if (needsScroll) 6.dp else 0.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .width(44.dp)
                                        .height(28.dp)
                                        .clip(KiyoriUiShapes.pill)
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                                            else Color.Transparent,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = group.iconVector(),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isSelected && hasCollapsedDirectTool) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                    )
                                }
                            }
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 宽屏/横屏左侧 6 组 Material 3 Navigation Rail。 */
@Composable
private fun GroupedToolRail(
    activeGroup: EditorToolGroup?,
    railWidthDp: Float,
    compact: Boolean,
    enabled: Boolean,
    onGroupClick: (EditorToolGroup) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(railWidthDp.dp).fillMaxHeight().navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EditorToolGroup.entries.forEach { group ->
                    val isSelected = activeGroup == group
                    val title = groupTitle(group)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (compact) 48.dp else 56.dp)
                            .clip(KiyoriUiShapes.control)
                            .selectable(selected = isSelected, enabled = enabled, role = Role.Tab) { onGroupClick(group) }
                            .semantics {
                                contentDescription = "$title 工具组"
                                selected = isSelected
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .height(28.dp)
                                .clip(KiyoriUiShapes.pill)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                                    else Color.Transparent,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = group.iconVector(),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!compact) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            VerticalDivider(
                modifier = Modifier.fillMaxHeight(),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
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
    val mist = kiyoriMistBackdropColors()
    Column(Modifier.fillMaxWidth()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
            ),
            navigationIcon = {
                KiyoriGlassIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.image_editor_action_back),
                    onClick = onBack,
                )
            },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = doc?.name ?: if (state.activeTool == EditorToolCategory.BATCH) stringResource(R.string.image_editor_hub_batch) else stringResource(R.string.image_editor_title),
                        style = if (doc != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (doc != null) {
                        val isFailed = state.lastDraftSaveError != null
                        val statusText = when {
                            isFailed -> stringResource(R.string.image_editor_status_draft_save_failed)
                            state.jobs.savingDraft -> stringResource(R.string.image_editor_status_saving_draft)
                            state.hasUnsavedExportChanges -> stringResource(R.string.image_editor_status_unexported)
                            else -> stringResource(R.string.image_editor_status_exported)
                        }
                        val dotColor = when {
                            isFailed -> MaterialTheme.colorScheme.error
                            state.jobs.savingDraft -> MaterialTheme.colorScheme.primary
                            state.hasUnsavedExportChanges -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = if (isFailed) Modifier.clickable(onClick = onRetryDraftSave) else Modifier,
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            actions = {
                if (doc != null) {
                    IconButton(enabled = !busy && (state.canUndo || state.hasUncommittedToolDraft), onClick = onUndo, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "${stringResource(R.string.image_editor_action_undo)}${state.undoLabel?.let { "：$it" }.orEmpty()}")
                    }
                    IconButton(enabled = !busy && state.canRedo && !state.hasUncommittedToolDraft, onClick = onRedo, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, "${stringResource(R.string.image_editor_action_redo)}${state.redoLabel?.let { "：$it" }.orEmpty()}")
                    }
                    Button(
                        enabled = !busy,
                        onClick = onExportClick,
                        shape = KiyoriUiShapes.pill,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.image_editor_action_export), style = MaterialTheme.typography.labelLarge) }
                }
                Box {
                    IconButton(onClick = onToggleMore, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.image_editor_action_more))
                    }
                    DropdownMenu(expanded = showMoreMenu, onDismissRequest = onDismissMore) {
                        if (doc != null) {
                            DropdownMenuItem(text = { Text("立即保存草稿") }, enabled = !busy, onClick = onSaveDraft, leadingIcon = { Icon(Icons.Outlined.Save, null) })
                            DropdownMenuItem(text = { Text(if (compareSplit) "关闭分屏对比" else "开启分屏对比") }, onClick = onToggleSplitCompare, leadingIcon = { Icon(Icons.Outlined.Compare, null) })
                            DropdownMenuItem(text = { Text("返回图片编辑首页") }, enabled = !busy, onClick = onReturnToHub, leadingIcon = { Icon(Icons.Outlined.Home, null) })
                        }
                        DropdownMenuItem(text = { Text("从文件选择器导入 (SAF)") }, enabled = !busy, onClick = onOpenSafPicker, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.image_editor_hub_new_canvas)) }, enabled = !busy, onClick = onNewCanvas, leadingIcon = { Icon(Icons.Outlined.AddBox, null) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.image_editor_hub_batch)) }, enabled = !busy, onClick = onOpenBatch, leadingIcon = { Icon(Icons.Outlined.Collections, null) })
                    }
                }
            },
        )
        HorizontalDivider(color = mist.cardHairline)
    }
}

/**
 * 现代 Material 3 图片编辑首页：
 * - 统一采用 Kiyori groupedPage 分组画布 + 实色 surface 卡片层次（与工具箱、设置、剪辑首页一致）；
 * - 清晰的创作主卡片（选择图片 + 从文件选择）+ 三列彩色语义图标快捷入口（新建画布 / 拼图 / 批量）；
 * - 宽屏（>=720dp）平衡双栏布局，最近草稿卡片展示缩略图、尺寸、图层与时间。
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
        Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 主创作卡片：晨雾玻璃卡片 + 语义徽标 + 高辨识主操作
            KiyoriGlassCard(
                tier = KiyoriSurfaceTier.CARD,
                cornerRadius = 20.dp,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.AutoFixHigh,
                            tone = KiyoriSemanticTone.BLUE,
                            toneIsAuthoritative = true,
                            contentDescription = null,
                            containerSize = 44.dp,
                            iconSize = 24.dp,
                            shape = KiyoriUiShapes.control,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "开始修图与创作",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "裁剪调色、曲线滤镜、涂鸦标注、隐私遮挡、拼图与本地 AI 超分",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onPickImages,
                            enabled = !busy,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        ) {
                            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.image_editor_hub_pick_images), style = MaterialTheme.typography.titleSmall)
                        }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = onPickSafFiles,
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.heightIn(min = 50.dp),
                        ) {
                            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.image_editor_hub_pick_saf), maxLines = 1)
                        }
                    }
                }
            }

            // 三列快捷功能瓷贴（与剪辑首页统一卡片视觉语言）
            val useFlowSecondary = LocalDensity.current.fontScale >= 1.35f
            if (useFlowSecondary) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    EditorHubQuickTile(
                        title = stringResource(R.string.image_editor_hub_new_canvas),
                        subtitle = "自定义像素",
                        icon = Icons.Outlined.AddBox,
                        tone = KiyoriSemanticTone.CYAN,
                        enabled = !busy,
                        onClick = onNewCanvas,
                    )
                    EditorHubQuickTile(
                        title = stringResource(R.string.image_editor_hub_collage),
                        subtitle = "长图与网格",
                        icon = Icons.Outlined.ViewAgenda,
                        tone = KiyoriSemanticTone.PURPLE,
                        enabled = !busy,
                        onClick = onStartCollage,
                    )
                    EditorHubQuickTile(
                        title = stringResource(R.string.image_editor_hub_batch),
                        subtitle = "缩放与转码",
                        icon = Icons.Outlined.Collections,
                        tone = KiyoriSemanticTone.GREEN,
                        enabled = !busy,
                        onClick = onStartBatch,
                    )
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditorHubQuickTile(
                        title = stringResource(R.string.image_editor_hub_new_canvas),
                        subtitle = "自定义像素",
                        icon = Icons.Outlined.AddBox,
                        tone = KiyoriSemanticTone.CYAN,
                        enabled = !busy,
                        onClick = onNewCanvas,
                        modifier = Modifier.weight(1f),
                    )
                    EditorHubQuickTile(
                        title = stringResource(R.string.image_editor_hub_collage),
                        subtitle = "长图与网格",
                        icon = Icons.Outlined.ViewAgenda,
                        tone = KiyoriSemanticTone.PURPLE,
                        enabled = !busy,
                        onClick = onStartCollage,
                        modifier = Modifier.weight(1f),
                    )
                    EditorHubQuickTile(
                        title = stringResource(R.string.image_editor_hub_batch),
                        subtitle = "缩放与转码",
                        icon = Icons.Outlined.Collections,
                        tone = KiyoriSemanticTone.GREEN,
                        enabled = !busy,
                        onClick = onStartBatch,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()) {
        val useTwoColumnHub = maxWidth >= 720.dp
        if (useTwoColumnHub) {
            Row(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Top,
            ) {
                actionPane(Modifier.widthIn(min = 300.dp, max = 380.dp))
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
                    actionPane(Modifier.widthIn(max = 600.dp).fillMaxWidth())
                }
                hubDraftsItems(state, dateFmt, onOpenDraft, onRequestDeleteDraft, onRecoverDraft)
            }
        }
    }
}

@Composable
private fun EditorHubQuickTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriGlassCard(
        onClick = onClick,
        enabled = enabled,
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 18.dp,
        modifier = modifier,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                toneIsAuthoritative = true,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 20.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.image_editor_hub_corrupted_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { heading() },
                )
                state.corruptedDrafts.forEach { bad ->
                    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.errorContainer) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(bad.fileName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                Text(bad.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f))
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
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(top = 6.dp).semantics { heading() },
        )
    }

    if (state.recentDrafts.isEmpty()) {
        item {
            KiyoriGlassCard(
                tier = KiyoriSurfaceTier.CARD,
                cornerRadius = 20.dp,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
            ) {
                KiyoriEmptyState(
                    title = stringResource(R.string.image_editor_hub_recent_drafts),
                    message = stringResource(R.string.image_editor_hub_no_drafts),
                    icon = Icons.Outlined.PhotoLibrary,
                    tone = KiyoriSemanticTone.BLUE,
                    compact = true,
                )
            }
        }
    } else {
        items(state.recentDrafts, key = { it.documentId }) { draft ->
            KiyoriGlassCard(
                onClick = { onOpenDraft(draft.documentId) },
                tier = KiyoriSurfaceTier.CARD,
                cornerRadius = 18.dp,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (draft.thumbnailFile != null) {
                        AsyncImage(draft.thumbnailFile, draft.name, Modifier.size(60.dp).clip(KiyoriUiShapes.control), contentScale = ContentScale.Crop)
                    } else {
                        Box(Modifier.size(60.dp).clip(KiyoriUiShapes.control).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(draft.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        Icon(Icons.Outlined.DeleteOutline, "删除草稿 ${draft.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        KiyoriCapsuleChip(label = label, selected = bg == color, onClick = { bg = color }, compact = true)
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
