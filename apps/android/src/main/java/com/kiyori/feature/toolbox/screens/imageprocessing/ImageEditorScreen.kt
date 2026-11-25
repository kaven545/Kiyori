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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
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

    var pickerTarget by rememberSaveable { mutableStateOf(PendingPickerTarget.SINGLE_OR_COLLAGE) }
    var systemLauncherOpen by rememberSaveable { mutableStateOf(false) }
    var showExportSheet by rememberSaveable { mutableStateOf(false) }
    var showNewCanvasDialog by rememberSaveable { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }
    var showDeleteModelDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var compareSplit by rememberSaveable { mutableStateOf(false) }
    var compareSplitFraction by rememberSaveable { mutableFloatStateOf(0.5f) }
    var holdCompare by remember { mutableStateOf(false) }

    var drawConfig by remember { mutableStateOf(InteractiveDrawConfig()) }
    var privacyConfig by remember { mutableStateOf(InteractivePrivacyConfig()) }

    LaunchedEffect(externalRequest?.requestId) {
        if (externalRequest != null) vm.handleExternalRequest(externalRequest)
    }
    LaunchedEffect(initialTool) {
        if (initialTool != null && state.activeTool == null) vm.selectTool(initialTool)
    }

    val handlePickedUris: (List<Uri>) -> Unit = { uris ->
        systemLauncherOpen = false
        if (uris.isNotEmpty()) {
            when (pickerTarget) {
                PendingPickerTarget.SINGLE_OR_COLLAGE -> vm.importUris(uris)
                PendingPickerTarget.COLLAGE -> vm.importUris(uris, openAsCollage = true)
                PendingPickerTarget.OVERLAY -> vm.importUris(uris, asOverlay = true)
                PendingPickerTarget.REPLACE_BASE -> vm.importUris(listOf(uris.first()), replaceBase = true)
                PendingPickerTarget.BATCH -> vm.importUris(uris, openAsBatch = true)
                PendingPickerTarget.WATERMARK -> {
                    vm.importUris(listOf(uris.first()), asOverlay = true)
                }
            }
        }
    }

    // 便捷 Photo Picker + SAF 文件选择器双通道（无需申请全图库权限）
    val photoPickerMulti = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(24), handlePickedUris)
    val safDocuments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), handlePickedUris)
    val safExportPng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        systemLauncherOpen = false; if (uri != null) vm.exportToSaf(uri)
    }
    val safExportJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        systemLauncherOpen = false; if (uri != null) vm.exportToSaf(uri)
    }
    val safExportWebp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/webp")) { uri ->
        systemLauncherOpen = false; if (uri != null) vm.exportToSaf(uri)
    }

    fun launchPicker(target: PendingPickerTarget, useSaf: Boolean = false) {
        pickerTarget = target
        systemLauncherOpen = true
        if (useSaf) {
            safDocuments.launch(arrayOf("image/*"))
        } else {
            runCatching {
                photoPickerMulti.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }.onFailure {
                safDocuments.launch(arrayOf("image/*"))
            }
        }
    }

    // 生命周期守护：选图/SAF/分享触发的 ON_STOP 不取消编辑，真正离开时落盘草稿并暂停下载
    DisposableEffect(vm, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                vm.onHostStopped(systemPickerOrShareActive = systemLauncherOpen)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun handleLayeredBack(): Boolean {
        return when {
            showExportSheet -> { showExportSheet = false; false }
            showNewCanvasDialog -> { showNewCanvasDialog = false; false }
            state.jobs.hasBlockingOperation -> { showCancelDialog = true; false }
            state.hasUncommittedToolDraft -> { vm.cancelToolDraft(); false }
            state.activeTool != null && state.document != null -> { vm.selectTool(null); false }
            else -> true
        }
    }

    RegisterRouteBackGuard { handleLayeredBack() }
    BackHandler(enabled = visible) {
        if (handleLayeredBack()) onBack()
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            vm.clearMessages()
        }
    }

    val doc = state.effectiveDocument
    val showWorkspace = doc != null || state.activeTool == EditorToolCategory.BATCH

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            EditorTopBar(
                state = state,
                showWorkspace = showWorkspace,
                compareSplit = compareSplit,
                showMoreMenu = showMoreMenu,
                onBack = { if (handleLayeredBack()) onBack() },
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
                onOpenBatch = { showMoreMenu = false; vm.selectTool(EditorToolCategory.BATCH) },
            )
        },
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            // 错误与进行中进度条
            state.errorMessage?.let { err ->
                Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::clearMessages) { Text("知道了") }
                    }
                }
            }
            if (state.jobs.hasBlockingOperation) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(state.jobs.stage, style = MaterialTheme.typography.labelMedium)
                            state.jobs.progress?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth()) }
                                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        OutlinedButton(enabled = !state.jobs.cancelling, onClick = vm::cancelActiveTask) {
                            Text(if (state.jobs.cancelling) "取消中…" else "取消")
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
                    onStartBatch = { vm.selectTool(EditorToolCategory.BATCH); launchPicker(PendingPickerTarget.BATCH, useSaf = false) },
                    onOpenDraft = vm::openDraft,
                    onDeleteDraft = vm::deleteDraft,
                    onRecoverDraft = vm::recoverCorruptedDraft,
                )
            } else {
                // 按可用窗口宽高自适应：紧凑竖屏用画布优先底部工具栏，宽屏/低高度横屏用左 Rail + 中央画布 + 右属性栏
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val availWidth = maxWidth
                    val availHeight = maxHeight
                    val isWideOrLowHeight = availWidth >= 600.dp || availHeight < 440.dp
                    val activeTool = state.activeTool

                    if (isWideOrLowHeight) {
                        Row(Modifier.fillMaxSize()) {
                            // 左工具 Rail
                            Column(
                                modifier = Modifier
                                    .width(76.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                EditorToolCategory.entries.forEach { cat ->
                                    val selected = activeTool == cat
                                    Surface(
                                        shape = KiyoriUiShapes.control,
                                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .width(66.dp)
                                            .heightIn(min = 52.dp)
                                            .clip(KiyoriUiShapes.control)
                                            .clickable { vm.selectTool(if (selected) null else cat) },
                                    ) {
                                        Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                            Icon(toolIcon(cat), null, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(cat.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }

                            // 中央画布（始终占据主体空间）
                            if (doc != null) {
                                EditorCanvasStage(
                                    state = state,
                                    drawConfig = drawConfig,
                                    privacyConfig = privacyConfig,
                                    compareSplit = compareSplit,
                                    compareSplitFraction = compareSplitFraction,
                                    holdCompare = holdCompare,
                                    onCompareSplitFractionChange = { compareSplitFraction = it },
                                    onHoldCompareChange = { holdCompare = it },
                                    onCropChange = { nextCrop -> vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(crop = nextCrop)) } },
                                    onStrokeCommit = vm::appendDrawStroke,
                                    onPrivacyCommit = { region -> vm.appendPrivacyRegion(privacyConfig.mode, region, privacyConfig.blockSizeDocUnits, privacyConfig.blurRadiusDocUnits, privacyConfig.solidColorArgb) },
                                    onSelectLayer = vm::selectLayer,
                                    onDragLayer = { id, dx, dy, live ->
                                        if (live) vm.updateLayer(id, "移动图层", liveDraft = true) { l -> l.withTransform(l.transform.copy(x = l.transform.x + dx, y = l.transform.y + dy)) }
                                        else vm.applyToolDraft("移动图层")
                                    },
                                    onSampleColor = vm::sampleEyedropperAt,
                                    onUndoShortcut = vm::undo,
                                    onRedoShortcut = vm::redo,
                                    onDeleteSelectedShortcut = { state.selectedLayerId?.let(vm::deleteLayer) },
                                    onNudgeSelected = { dx, dy ->
                                        state.selectedLayerId?.let { id ->
                                            vm.updateLayer(id, "微调图层") { l -> l.withTransform(l.transform.copy(x = l.transform.x + dx, y = l.transform.y + dy)) }
                                        }
                                    },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            } else {
                                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    Text("批量处理模式：在右侧配置批量参数并执行", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }

                            // 右侧受限宽度属性栏（不超过 340dp 且不超过总宽 42%，确保画布主导）
                            if (activeTool != null) {
                                val panelWidth = minOf(340.dp, availWidth * 0.42f).coerceAtLeast(240.dp)
                                EditorActiveToolPanel(
                                    tool = activeTool,
                                    state = state,
                                    vm = vm,
                                    drawConfig = drawConfig,
                                    onDrawConfigChange = { drawConfig = it },
                                    privacyConfig = privacyConfig,
                                    onPrivacyConfigChange = { privacyConfig = it },
                                    onPickOverlayImages = { launchPicker(PendingPickerTarget.OVERLAY) },
                                    onPickReplaceBase = { launchPicker(PendingPickerTarget.REPLACE_BASE) },
                                    onPickWatermarkImage = { launchPicker(PendingPickerTarget.WATERMARK) },
                                    onPickCollageImages = { launchPicker(PendingPickerTarget.COLLAGE) },
                                    onPickBatchImages = { launchPicker(PendingPickerTarget.BATCH) },
                                    onRequestDeleteModel = { showDeleteModelDialog = true },
                                    modifier = Modifier.width(panelWidth).fillMaxHeight(),
                                )
                            }
                        }
                    } else {
                        // 手机竖屏：画布优先 + 稳定高度工具面板 + 底部图标+文字工具条
                        Column(Modifier.fillMaxSize()) {
                            if (doc != null) {
                                EditorCanvasStage(
                                    state = state,
                                    drawConfig = drawConfig,
                                    privacyConfig = privacyConfig,
                                    compareSplit = compareSplit,
                                    compareSplitFraction = compareSplitFraction,
                                    holdCompare = holdCompare,
                                    onCompareSplitFractionChange = { compareSplitFraction = it },
                                    onHoldCompareChange = { holdCompare = it },
                                    onCropChange = { nextCrop -> vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(crop = nextCrop)) } },
                                    onStrokeCommit = vm::appendDrawStroke,
                                    onPrivacyCommit = { region -> vm.appendPrivacyRegion(privacyConfig.mode, region, privacyConfig.blockSizeDocUnits, privacyConfig.blurRadiusDocUnits, privacyConfig.solidColorArgb) },
                                    onSelectLayer = vm::selectLayer,
                                    onDragLayer = { id, dx, dy, live ->
                                        if (live) vm.updateLayer(id, "移动图层", liveDraft = true) { l -> l.withTransform(l.transform.copy(x = l.transform.x + dx, y = l.transform.y + dy)) }
                                        else vm.applyToolDraft("移动图层")
                                    },
                                    onSampleColor = vm::sampleEyedropperAt,
                                    onUndoShortcut = vm::undo,
                                    onRedoShortcut = vm::redo,
                                    onDeleteSelectedShortcut = { state.selectedLayerId?.let(vm::deleteLayer) },
                                    onNudgeSelected = { dx, dy ->
                                        state.selectedLayerId?.let { id ->
                                            vm.updateLayer(id, "微调图层") { l -> l.withTransform(l.transform.copy(x = l.transform.x + dx, y = l.transform.y + dy)) }
                                        }
                                    },
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            }

                            if (activeTool != null) {
                                val panelMaxHeight = if (doc == null) availHeight - 72.dp else (availHeight * 0.36f).coerceIn(180.dp, 290.dp)
                                EditorActiveToolPanel(
                                    tool = activeTool,
                                    state = state,
                                    vm = vm,
                                    drawConfig = drawConfig,
                                    onDrawConfigChange = { drawConfig = it },
                                    privacyConfig = privacyConfig,
                                    onPrivacyConfigChange = { privacyConfig = it },
                                    onPickOverlayImages = { launchPicker(PendingPickerTarget.OVERLAY) },
                                    onPickReplaceBase = { launchPicker(PendingPickerTarget.REPLACE_BASE) },
                                    onPickWatermarkImage = { launchPicker(PendingPickerTarget.WATERMARK) },
                                    onPickCollageImages = { launchPicker(PendingPickerTarget.COLLAGE) },
                                    onPickBatchImages = { launchPicker(PendingPickerTarget.BATCH) },
                                    onRequestDeleteModel = { showDeleteModelDialog = true },
                                    modifier = Modifier.fillMaxWidth().heightIn(max = panelMaxHeight),
                                )
                            }

                            // 底部水平可滚动主工具条（图标 + 文字，48dp 触达高度）
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    EditorToolCategory.entries.forEach { cat ->
                                        val selected = activeTool == cat
                                        Surface(
                                            shape = KiyoriUiShapes.control,
                                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier
                                                .widthIn(min = 56.dp)
                                                .heightIn(min = 48.dp)
                                                .clip(KiyoriUiShapes.control)
                                                .clickable { vm.selectTool(if (selected) null else cat) }
                                                .semantics { contentDescription = "${cat.title}工具${if (selected) "，已选中" else ""}" },
                                        ) {
                                            Column(
                                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                            ) {
                                                Icon(toolIcon(cat), null, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(cat.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 导出抽屉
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
                systemLauncherOpen = true
                when (format) {
                    ImageOutputFormat.PNG -> safExportPng.launch(fileName)
                    ImageOutputFormat.JPEG -> safExportJpeg.launch(fileName)
                    ImageOutputFormat.WEBP -> safExportWebp.launch(fileName)
                }
            },
            onShare = { systemLauncherOpen = true; vm.exportAndShare() },
            onReturnCopyToCaller = if (allowReturnCopy) ({ vm.exportCopyForCallerResult(onDeliverExternalResult!!) }) else null,
            onWriteToCallerOutput = if (allowCallerOutput) ({ vm.exportToCallerOutput(extReq!!.callerOutputUri!!, onDeliverExternalResult!!) }) else null,
            onDismiss = { showExportSheet = false },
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

    // 外部请求冲突弹窗（不静默替换当前未保存草稿）
    state.pendingExternalConflict?.let { conflict ->
        KiyoriAlertDialog(
            onDismissRequest = { vm.resolveExternalConflict("cancel") },
            icon = { Icon(Icons.Outlined.WarningAmber, null) },
            title = { Text("打开新图片？") },
            text = { Text("当前文档还有未导出的修改。你可以先保存草稿再打开新图片，或将新图片作为叠加图层加入当前画布。") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.resolveExternalConflict("add_overlay") }) { Text("作为图层添加") }
                    TextButton(onClick = { vm.resolveExternalConflict("save_and_open") }) { Text("存草稿并打开") }
                }
            },
            dismissButton = { TextButton(onClick = { vm.resolveExternalConflict("cancel") }) { Text("取消") } },
        )
    }

    if (showCancelDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showCancelDialog = false },
            icon = { Icon(Icons.Outlined.StopCircle, null) },
            title = { Text("取消当前任务？") },
            text = { Text("取消后将等待后台清理完成；当前文档与已完成项会保留，模型下载断点也会保留。") },
            confirmButton = { TextButton(onClick = { showCancelDialog = false; vm.cancelActiveTask() }) { Text("取消任务") } },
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTopBar(
    state: ImageEditorUiState,
    showWorkspace: Boolean,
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
) {
    val doc = state.effectiveDocument
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
            }
        },
        title = {
            Column {
                Text(
                    text = doc?.name ?: if (state.activeTool == EditorToolCategory.BATCH) "批量处理" else "图片编辑",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (doc != null) {
                    val statusText = when {
                        state.lastDraftSaveError != null -> "草稿保存失败"
                        state.hasUnsavedExportChanges -> "未导出 · 修订 #${doc.revision}"
                        else -> "已导出最新修订"
                    }
                    Text(statusText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        actions = {
            if (doc != null) {
                IconButton(enabled = state.canUndo || state.hasUncommittedToolDraft, onClick = onUndo, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, "撤销${state.undoLabel?.let { "：$it" }.orEmpty()}")
                }
                IconButton(enabled = state.canRedo, onClick = onRedo, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, "重做${state.redoLabel?.let { "：$it" }.orEmpty()}")
                }
                Button(
                    enabled = !state.jobs.hasBlockingOperation,
                    onClick = onExportClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 38.dp),
                ) { Text("导出") }
            }
            Box {
                IconButton(onClick = onToggleMore, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.MoreVert, "更多操作")
                }
                DropdownMenu(expanded = showMoreMenu, onDismissRequest = onDismissMore) {
                    if (doc != null) {
                        DropdownMenuItem(text = { Text("立即保存草稿") }, onClick = onSaveDraft, leadingIcon = { Icon(Icons.Outlined.Save, null) })
                        DropdownMenuItem(text = { Text(if (compareSplit) "关闭分屏对比" else "开启分屏对比") }, onClick = onToggleSplitCompare, leadingIcon = { Icon(Icons.Outlined.Compare, null) })
                        DropdownMenuItem(text = { Text("返回启动页 / 最近草稿") }, onClick = onReturnToHub, leadingIcon = { Icon(Icons.Outlined.Home, null) })
                    }
                    DropdownMenuItem(text = { Text("从文件选择器导入 (SAF)") }, onClick = onOpenSafPicker, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) })
                    DropdownMenuItem(text = { Text("新建空白画布") }, onClick = onNewCanvas, leadingIcon = { Icon(Icons.Outlined.AddBox, null) })
                    DropdownMenuItem(text = { Text("批量处理模式") }, onClick = onOpenBatch, leadingIcon = { Icon(Icons.Outlined.Collections, null) })
                }
            }
        },
    )
}

/** 统一编辑器启动面：主动作“选择图片”，次动作“新建画布 / 拼图长图 / 批量处理”与最近本地草稿。 */
@Composable
private fun EditorStartHub(
    state: ImageEditorUiState,
    onPickImages: () -> Unit,
    onPickSafFiles: () -> Unit,
    onNewCanvas: () -> Unit,
    onStartCollage: () -> Unit,
    onStartBatch: () -> Unit,
    onOpenDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onRecoverDraft: (String) -> Unit,
) {
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Outlined.PhotoFilter, null, Modifier.padding(14.dp).size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("图片编辑", style = MaterialTheme.typography.titleLarge)
                            Text("非破坏式专业修图、拼图长图、批量缩放转换与本地 AI 超分，全部离线可用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Button(
                        onClick = onPickImages,
                        enabled = !state.jobs.hasBlockingOperation,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("选择图片")
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(enabled = !state.jobs.hasBlockingOperation, onClick = onNewCanvas, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.AddBox, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("新建画布")
                        }
                        FilledTonalButton(enabled = !state.jobs.hasBlockingOperation, onClick = onStartCollage, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.ViewAgenda, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("拼图 / 长图")
                        }
                        FilledTonalButton(enabled = !state.jobs.hasBlockingOperation, onClick = onStartBatch, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.Collections, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("批量处理")
                        }
                        OutlinedButton(enabled = !state.jobs.hasBlockingOperation, onClick = onPickSafFiles, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("从文件选择")
                        }
                    }
                }
            }
        }

        if (state.corruptedDrafts.isNotEmpty()) {
            item {
                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("需要恢复的草稿", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                    state.corruptedDrafts.forEach { bad ->
                        Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.errorContainer) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(bad.fileName, style = MaterialTheme.typography.titleSmall)
                                    Text(bad.reason, style = MaterialTheme.typography.bodySmall)
                                }
                                if (bad.hasBackup) {
                                    TextButton(onClick = { onRecoverDraft(bad.documentId) }) { Text("从备份恢复") }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.recentDrafts.isNotEmpty()) {
            item {
                Text("最近草稿（${state.recentDrafts.size}）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth())
            }
            items(state.recentDrafts, key = { it.documentId }) { draft ->
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().clickable { onOpenDraft(draft.documentId) },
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
                                "${draft.width} × ${draft.height} · ${draft.layerCount} 图层 · ${dateFmt.format(Date(draft.updatedAtMs))}${if (draft.missingAssetCount > 0) " · 缺 ${draft.missingAssetCount} 个素材" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDeleteDraft(draft.documentId) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.DeleteOutline, "删除草稿 ${draft.name}")
                        }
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

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建画布") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KiyoriCompactTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("画布名称") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriCompactTextField(wText, { if (it.length <= 5 && it.all(Char::isDigit)) wText = it }, Modifier.weight(1f), label = { Text("宽 / px") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    KiyoriCompactTextField(hText, { if (it.length <= 5 && it.all(Char::isDigit)) hText = it }, Modifier.weight(1f), label = { Text("高 / px") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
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
            TextButton(
                enabled = (wText.toIntOrNull() ?: 0) in 1..32768 && (hText.toIntOrNull() ?: 0) in 1..32768,
                onClick = { onCreate(wText.toInt(), hText.toInt(), bg, name) },
            ) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun toolIcon(category: EditorToolCategory): ImageVector = when (category) {
    EditorToolCategory.CROP -> Icons.Outlined.Crop
    EditorToolCategory.ADJUST -> Icons.Outlined.Tune
    EditorToolCategory.CURVE -> Icons.Outlined.ShowChart
    EditorToolCategory.FILTER -> Icons.Outlined.PhotoFilter
    EditorToolCategory.DRAW -> Icons.Outlined.Brush
    EditorToolCategory.SHAPE -> Icons.Outlined.Category
    EditorToolCategory.TEXT -> Icons.Outlined.Title
    EditorToolCategory.MOSAIC -> Icons.Outlined.GridOn
    EditorToolCategory.BLUR -> Icons.Outlined.BlurOn
    EditorToolCategory.LAYERS -> Icons.Outlined.Layers
    EditorToolCategory.WATERMARK -> Icons.Outlined.BrandingWatermark
    EditorToolCategory.COLLAGE -> Icons.Outlined.ViewAgenda
    EditorToolCategory.RESIZE -> Icons.Outlined.PhotoSizeSelectLarge
    EditorToolCategory.UPSCALE -> Icons.Outlined.AutoAwesome
    EditorToolCategory.BATCH -> Icons.Outlined.Collections
}
