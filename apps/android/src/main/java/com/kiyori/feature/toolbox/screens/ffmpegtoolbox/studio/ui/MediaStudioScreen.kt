package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.FFmpegWorkbenchViewModel
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportFormat
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaExportEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioWorkspace
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SaveStatus
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextStylePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatFrameTimecodeMs
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.parseTimecodeToMs
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDraggableBottomDrawer
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.ui.components.KiyoriTextInputDialog
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaStudioScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val haptic = LocalHapticFeedback.current
    val workspace = remember(appContext) { MediaStudioWorkspace.getInstance(appContext) }
    val state by workspace.state.collectAsState()
    val ffmpegVm: FFmpegWorkbenchViewModel = viewModel(key = "ffmpeg-pro-console") {
        val handler = AIToolHandler.getInstance(appContext)
        FFmpegWorkbenchViewModel { tool -> withContext(Dispatchers.IO) { handler.executeTool(tool) } }
    }

    val visible = LocalIsCurrentScreen.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val snackbar = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()

    // 默认收起工具抽屉，进入剪辑即拥有宽敞的无遮挡预览舞台与多轨时间轴；点击底栏任一项平滑弹出浏览器同款三态抽屉
    var activeDockTab by rememberSaveable { mutableStateOf<StudioDockTab?>(null) }
    var keepInspectorMounted by remember { mutableStateOf(false) }
    var lastInspectorTab by remember { mutableStateOf<StudioDockTab?>(null) }
    var isFullscreenPreview by rememberSaveable { mutableStateOf(false) }
    var showExportDialog by rememberSaveable { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showJumpTimecodeDialog by remember { mutableStateOf(false) }
    var addTextMode by remember { mutableStateOf<Boolean?>(null) }
    var editingTextId by remember { mutableStateOf<String?>(null) }
    var showImportSrtDialog by remember { mutableStateOf(false) }
    var showCancelExportGuard by remember { mutableStateOf(false) }
    var showCancelSmartTaskGuard by remember { mutableStateOf(false) }
    var pendingSafSourcePath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAudioTrackIndex by rememberSaveable { mutableStateOf(0) }
    var pendingRelinkOldPath by remember { mutableStateOf<String?>(null) }

    var showTopBarOverflow by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.isImeVisible

    LaunchedEffect(activeDockTab) {
        if (activeDockTab != null) {
            lastInspectorTab = activeDockTab
            keepInspectorMounted = true
        }
    }

    // Pause playback & flush uncommitted gesture/saves when hidden or backgrounded (F14)
    LaunchedEffect(visible) {
        if (!visible) {
            workspace.setPlaying(false)
            workspace.flushPendingGestureAndSave()
        }
    }
    DisposableEffect(lifecycle, workspace) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                workspace.setPlaying(false)
                workspace.flushPendingGestureAndSave()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            workspace.setPlaying(false)
            workspace.flushPendingGestureAndSave()
        }
    }

    LaunchedEffect(state.bannerMessage) {
        val msg = state.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbar.show(msg)
            workspace.clearBanner()
        }
    }

    // SAF Launchers
    val pickMainMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            workspace.importUrisToMainTrack(uris, autoCreateProjectIfHub = !state.inEditor)
        }
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workspace.importUriToAudioTrack(uri, trackIndex = pendingAudioTrackIndex)
    }
    val pickPipMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workspace.importUriToOverlayTrack(uri)
    }
    val pickRelinkMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val oldPath = pendingRelinkOldPath
        pendingRelinkOldPath = null
        if (uri != null && !oldPath.isNullOrBlank()) {
            workspace.relinkMissingAssetFromUri(oldPath, uri)
        }
    }
    val saveExportSaf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val src = pendingSafSourcePath
        pendingSafSourcePath = null
        if (uri != null && !src.isNullOrBlank()) {
            scope.launch {
                runCatching { MediaExportEngine.copyFileToSafUri(appContext, src, uri) }
                    .onSuccess { bytes -> snackbar.show("已另存成品 (${bytes / 1024} KB)") }
                    .onFailure { err -> snackbar.show("另存失败：${err.message}") }
            }
        }
    }

    fun handleBackAction(): Boolean {
        return when {
            isFullscreenPreview -> {
                isFullscreenPreview = false
                false
            }
            showExportDialog && state.exportState.active -> {
                showCancelExportGuard = true
                false
            }
            showExportDialog -> {
                showExportDialog = false
                false
            }
            activeDockTab != null -> {
                activeDockTab = null
                false
            }
            state.inEditor && state.smartTask.busy -> {
                showCancelSmartTaskGuard = true
                false
            }
            state.inEditor -> {
                workspace.closeEditorToHub()
                false
            }
            else -> true
        }
    }

    RegisterRouteBackGuard { handleBackAction() }
    BackHandler(enabled = visible && (isFullscreenPreview || showExportDialog || activeDockTab != null || state.inEditor)) {
        handleBackAction()
    }

    val missingPaths = remember(state.activeProject.revision) {
        val p = state.activeProject
        (p.videoClips.map { it.sourcePath } + p.overlayClips.map { it.sourcePath } + p.audioClips.map { it.sourcePath })
            .distinct()
            .filter { it.isNotBlank() && !File(it).isFile }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = state.inEditor,
            transitionSpec = {
                KiyoriMotion.sharedHorizontalTransition(
                    forward = targetState,
                    reducedMotion = reducedMotion,
                )
            },
            label = "media_studio_mode",
        ) { inEditor ->
        if (!inEditor) {
            StudioHubView(
                state = state,
                onBack = onBack,
                onImportNewProject = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                onCreateEmptyProject = {
                    workspace.createProject(name = "剪辑 ${state.projects.size + 1}", enterEditor = true)
                    activeDockTab = null
                },
                onContinueCurrent = {
                    activeDockTab = null
                    workspace.enterActiveEditor()
                },
                onOpenProject = { id ->
                    activeDockTab = null
                    workspace.openProject(id, enterEditor = true)
                },
                onRenameProject = { id, newName -> workspace.renameProjectById(id, newName) },
                onDuplicateProject = { id -> workspace.duplicateProject(id) },
                onDeleteProject = { id -> workspace.deleteProject(id) },
                onDeleteProjectsBatch = { ids -> workspace.deleteProjectsBatch(ids) },
                onRecoverCorrupted = { id -> workspace.recoverCorruptedProject(id) },
                onQuickAction = { action ->
                    when (action) {
                        StudioQuickAction.NEW_TIMELINE -> {
                            workspace.enterActiveEditor()
                            activeDockTab = StudioDockTab.EDIT
                            if (state.activeProject.videoClips.isEmpty()) {
                                pickMainMedia.launch(arrayOf("video/*", "image/*"))
                            }
                        }
                        StudioQuickAction.AI_COPILOT -> {
                            workspace.enterActiveEditor()
                            activeDockTab = StudioDockTab.AI_COPILOT
                        }
                        StudioQuickAction.AUTO_SUBTITLE -> {
                            workspace.enterActiveEditor()
                            activeDockTab = StudioDockTab.TEXT
                        }
                        StudioQuickAction.AUDIO_STUDIO -> {
                            workspace.enterActiveEditor()
                            activeDockTab = StudioDockTab.AUDIO
                        }
                        StudioQuickAction.GIF_MAKER -> {
                            workspace.enterActiveEditor()
                            workspace.updateExportSettings { it.copy(format = ExportFormat.GIF) }
                            if (state.activeProject.videoClips.isEmpty()) {
                                pickMainMedia.launch(arrayOf("video/*", "image/*"))
                            } else {
                                showExportDialog = true
                            }
                        }
                        StudioQuickAction.FFMPEG_PRO -> {
                            workspace.enterActiveEditor()
                            activeDockTab = StudioDockTab.FFMPEG_PRO
                        }
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                // B 类纯净创作顶栏：Surface 从状态栏无缝延伸，窄屏（<400dp）折叠次级徽章至溢出菜单
                Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                ),
                            ),
                    ) {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val compactTopBar = maxWidth < 400.dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (compactTopBar) 2.dp else 4.dp),
                            ) {
                                IconButton(
                                    onClick = {
                                        if (activeDockTab != null) {
                                            activeDockTab = null
                                        } else if (state.smartTask.busy) {
                                            showCancelSmartTaskGuard = true
                                        } else {
                                            workspace.closeEditorToHub()
                                        }
                                    },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回草稿箱")
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(KiyoriUiShapes.small)
                                        .clickable { showRenameDialog = true }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = state.activeProject.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = if (state.saveStatus == SaveStatus.FAILED) {
                                            Modifier.clickable { workspace.retrySaveActiveProject() }
                                        } else Modifier,
                                    ) {
                                        val saveDotColor = when (state.saveStatus) {
                                            SaveStatus.SAVED -> MaterialTheme.colorScheme.primary
                                            SaveStatus.SAVING -> MaterialTheme.colorScheme.tertiary
                                            SaveStatus.DIRTY -> MaterialTheme.colorScheme.tertiary
                                            SaveStatus.FAILED -> MaterialTheme.colorScheme.error
                                        }
                                        val saveLabel = when (state.saveStatus) {
                                            SaveStatus.SAVED -> "已保存"
                                            SaveStatus.SAVING -> "保存中…"
                                            SaveStatus.DIRTY -> "未保存"
                                            SaveStatus.FAILED -> "保存失败(点重试)"
                                        }
                                        val subtitlePrefix = if (compactTopBar) {
                                            "${state.activeProject.resolution.label}·${state.activeProject.fps}"
                                        } else {
                                            state.activeProject.canvasAspect.label
                                        }
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(saveDotColor))
                                        Text(
                                            text = "$subtitlePrefix · $saveLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (state.saveStatus == SaveStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                if (missingPaths.isNotEmpty()) {
                                    val onRelink = {
                                        pendingRelinkOldPath = missingPaths.first()
                                        pickRelinkMedia.launch(arrayOf("video/*", "image/*", "audio/*"))
                                    }
                                    if (compactTopBar) {
                                        IconButton(
                                            onClick = onRelink,
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.errorContainer),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    Icons.Outlined.LinkOff,
                                                    contentDescription = "重链接缺失素材",
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .clip(KiyoriUiShapes.pill)
                                                .clickable(onClick = onRelink),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Surface(
                                                shape = KiyoriUiShapes.pill,
                                                color = MaterialTheme.colorScheme.errorContainer,
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(Icons.Outlined.LinkOff, "重链接缺失素材", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                                                    Text("重链接", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (compactTopBar) {
                                    Box {
                                        IconButton(
                                            onClick = { showTopBarOverflow = true },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(Icons.Outlined.MoreVert, contentDescription = "更多工程操作")
                                        }
                                        KiyoriPopupMenu(
                                            expanded = showTopBarOverflow,
                                            onDismissRequest = { showTopBarOverflow = false },
                                        ) {
                                            KiyoriMenuItem(
                                                text = { Text("AI 协同剪辑") },
                                                leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) },
                                                onClick = {
                                                    showTopBarOverflow = false
                                                    activeDockTab = StudioDockTab.AI_COPILOT
                                                },
                                            )
                                            KiyoriMenuItem(
                                                text = { Text("画布与分辨率 (${state.activeProject.resolution.label}·${state.activeProject.fps})") },
                                                leadingIcon = { Icon(Icons.Outlined.AspectRatio, null) },
                                                onClick = {
                                                    showTopBarOverflow = false
                                                    activeDockTab = StudioDockTab.CANVAS
                                                },
                                            )
                                            KiyoriMenuItem(
                                                text = { Text("重命名工程") },
                                                leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                                onClick = {
                                                    showTopBarOverflow = false
                                                    showRenameDialog = true
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(KiyoriUiShapes.pill)
                                            .clickable { activeDockTab = StudioDockTab.CANVAS },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            shape = KiyoriUiShapes.pill,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            Text(
                                                text = "${state.activeProject.resolution.label}·${state.activeProject.fps}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { activeDockTab = StudioDockTab.AI_COPILOT },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(Icons.Outlined.AutoAwesome, contentDescription = "AI 协同剪辑", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Button(
                                    onClick = {
                                        workspace.setPlaying(false)
                                        showExportDialog = true
                                    },
                                    enabled = state.activeProject.totalDurationMs > 0L,
                                    shape = KiyoriUiShapes.pill,
                                    contentPadding = PaddingValues(horizontal = if (compactTopBar) 12.dp else 14.dp, vertical = 6.dp),
                                    modifier = Modifier.padding(end = 6.dp).heightIn(min = 48.dp),
                                ) {
                                    Text("导出", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                }

                if (state.importingMedia || state.smartTask.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }

                // Responsive Portrait vs Landscape/Wide Layout (fixes F28!)
                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val isWideLandscape = !isFullscreenPreview && maxWidth >= 680.dp && maxWidth > maxHeight

                    if (isWideLandscape) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Top half: Side-by-side Preview + Contextual Inspector
                            Row(modifier = Modifier.weight(0.56f).fillMaxWidth()) {
                                StudioPreviewStage(
                                    project = state.activeProject,
                                    playheadMs = state.playheadMs,
                                    seekGeneration = state.seekGeneration,
                                    isPlaying = state.isPlaying,
                                    selection = state.selection,
                                    isFullscreen = false,
                                    showSafeGrid = state.showSafeGrid,
                                    compareOriginal = state.compareOriginal,
                                    modifier = Modifier.weight(if (activeDockTab != null) 0.56f else 1f).fillMaxHeight(),
                                    onPlayheadTick = workspace::syncPlayheadFromPlayback,
                                    onUserSeek = { ms -> if (state.isPlaying) workspace.setPlaying(false); workspace.seekTo(ms) },
                                    onTogglePlay = { workspace.setPlaying(!state.isPlaying) },
                                    onStepSeconds = workspace::stepPlayhead,
                                    onPlaybackEnded = { workspace.setPlaying(false) },
                                    onBeginGesture = workspace::beginGestureEdit,
                                    onCommitGesture = workspace::commitGestureEdit,
                                    onSelectText = { id -> workspace.select(SelectionKind.TEXT_OVERLAY, id); activeDockTab = StudioDockTab.TEXT },
                                    onDoubleTapText = { id -> workspace.select(SelectionKind.TEXT_OVERLAY, id); editingTextId = id },
                                    onMoveText = { id, nx, ny -> workspace.updateTextOverlay(id, recordUndo = false) { it.copy(normalizedX = nx, normalizedY = ny) } },
                                    onScaleText = { id, scale -> workspace.updateTextOverlay(id, recordUndo = false) { it.copy(scale = scale) } },
                                    onDeleteText = workspace::deleteTextOverlay,
                                    onSelectOverlay = { id -> workspace.select(SelectionKind.OVERLAY_CLIP, id); activeDockTab = StudioDockTab.PIP },
                                    onMoveOverlay = { id, nx, ny -> workspace.updateOverlayClip(id, recordUndo = false) { it.copy(normalizedX = nx, normalizedY = ny) } },
                                    onResizeOverlay = { id, frac -> workspace.updateOverlayClip(id, recordUndo = false) { it.copy(widthFraction = frac) } },
                                    onDeleteOverlay = workspace::deleteOverlayClip,
                                    onTapEmptyCanvas = workspace::clearSelection,
                                    onImportMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                    onCaptureCover = { workspace.captureCurrentFrameCover(composite = true) },
                                    onToggleGrid = workspace::toggleSafeGrid,
                                    onToggleCompare = { workspace.setCompareOriginal(!state.compareOriginal) },
                                    onToggleFullscreen = { isFullscreenPreview = !isFullscreenPreview },
                                )
                                activeDockTab?.let { tab ->
                                    Box(modifier = Modifier.weight(0.44f).fillMaxHeight().imePadding()) {
                                        StudioInspectorPanel(
                                            tab = tab,
                                            state = state,
                                            workspace = workspace,
                                            ffmpegVm = ffmpegVm,
                                            onAddMainMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                            onAddAudio = { trackIndex -> pendingAudioTrackIndex = trackIndex; pickAudio.launch(arrayOf("audio/*")) },
                                            onAddPip = { pickPipMedia.launch(arrayOf("image/*", "video/*")) },
                                            onOpenAddTextDialog = { isSub -> addTextMode = isSub },
                                            onOpenImportSrtDialog = { showImportSrtDialog = true },
                                            onExportSrtQuick = { workspace.updateExportSettings { it.copy(format = ExportFormat.SRT) }; showExportDialog = true },
                                            onClosePanel = { activeDockTab = null },
                                        )
                                    }
                                }
                            }

                            StudioTransportStrip(
                                state = state,
                                workspace = workspace,
                                onOpenJumpTimecode = { showJumpTimecodeDialog = true },
                            )

                            StudioTimelineView(
                                project = state.activeProject,
                                playheadMs = state.playheadMs,
                                isPlaying = state.isPlaying,
                                selection = state.selection,
                                zoomDpPerSec = state.timelineZoomDpPerSec,
                                snapEnabled = state.snapEnabled,
                                modifier = Modifier.weight(0.44f),
                                onSeek = { ms -> if (state.isPlaying) workspace.setPlaying(false); workspace.seekTo(ms) },
                                onZoomChange = workspace::setZoomDpPerSec,
                                onFitZoom = workspace::fitTimelineZoom,
                                onToggleSnap = workspace::toggleSnap,
                                onToggleMuteMainTrack = workspace::toggleMuteAllMainTrack,
                                onToggleTrackState = { track, l, h, m, s -> workspace.updateTrackState(track, l, h, m, s) },
                                onSelect = { kind, id ->
                                    workspace.select(kind, id)
                                    activeDockTab = when (kind) {
                                        SelectionKind.VIDEO_CLIP -> if (activeDockTab == StudioDockTab.COLOR || activeDockTab == StudioDockTab.TRANSITION) activeDockTab else StudioDockTab.EDIT
                                        SelectionKind.AUDIO_CLIP -> StudioDockTab.AUDIO
                                        SelectionKind.TEXT_OVERLAY -> StudioDockTab.TEXT
                                        SelectionKind.OVERLAY_CLIP -> StudioDockTab.PIP
                                        SelectionKind.NONE -> activeDockTab
                                    }
                                },
                                onToggleMultiSelectClip = workspace::toggleMultiSelectVideoClip,
                                onDeleteMultiSelected = { workspace.deleteMultiSelectedClips() },
                                onBeginGesture = workspace::beginGestureEdit,
                                onCommitGesture = workspace::commitGestureEdit,
                                onTrimVideoClip = { id, s, e, recordUndo -> workspace.trimVideoClip(id, s, e, recordUndo = recordUndo) },
                                onTrimOverlayClip = { id, s, d, recordUndo -> workspace.trimOverlayClip(id, s, d, recordUndo = recordUndo) },
                                onTrimTextOverlay = { id, s, e, recordUndo -> workspace.trimTextOverlay(id, s, e, recordUndo = recordUndo) },
                                onTrimAudioClip = { id, tlStart, ts, te, recordUndo -> workspace.trimAudioClip(id, tlStart, ts, te, recordUndo = recordUndo) },
                                onTapTransition = { activeDockTab = StudioDockTab.TRANSITION },
                                onAddMainMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                onAddAudio = { pendingAudioTrackIndex = 0; pickAudio.launch(arrayOf("audio/*")) },
                                onAddText = { addTextMode = false },
                            )
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                StudioPreviewStage(
                                    project = state.activeProject,
                                    playheadMs = state.playheadMs,
                                    seekGeneration = state.seekGeneration,
                                    isPlaying = state.isPlaying,
                                    selection = state.selection,
                                    isFullscreen = isFullscreenPreview,
                                    showSafeGrid = state.showSafeGrid,
                                    compareOriginal = state.compareOriginal,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(if (isFullscreenPreview) 1f else 0.46f),
                                    onPlayheadTick = workspace::syncPlayheadFromPlayback,
                                    onUserSeek = { ms -> if (state.isPlaying) workspace.setPlaying(false); workspace.seekTo(ms) },
                                    onTogglePlay = { workspace.setPlaying(!state.isPlaying) },
                                    onStepSeconds = workspace::stepPlayhead,
                                    onPlaybackEnded = { workspace.setPlaying(false) },
                                    onBeginGesture = workspace::beginGestureEdit,
                                    onCommitGesture = workspace::commitGestureEdit,
                                    onSelectText = { id -> workspace.select(SelectionKind.TEXT_OVERLAY, id) },
                                    onDoubleTapText = { id -> workspace.select(SelectionKind.TEXT_OVERLAY, id); editingTextId = id },
                                    onMoveText = { id, nx, ny -> workspace.updateTextOverlay(id, recordUndo = false) { it.copy(normalizedX = nx, normalizedY = ny) } },
                                    onScaleText = { id, scale -> workspace.updateTextOverlay(id, recordUndo = false) { it.copy(scale = scale) } },
                                    onDeleteText = workspace::deleteTextOverlay,
                                    onSelectOverlay = { id -> workspace.select(SelectionKind.OVERLAY_CLIP, id) },
                                    onMoveOverlay = { id, nx, ny -> workspace.updateOverlayClip(id, recordUndo = false) { it.copy(normalizedX = nx, normalizedY = ny) } },
                                    onResizeOverlay = { id, frac -> workspace.updateOverlayClip(id, recordUndo = false) { it.copy(widthFraction = frac) } },
                                    onDeleteOverlay = workspace::deleteOverlayClip,
                                    onTapEmptyCanvas = workspace::clearSelection,
                                    onImportMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                    onCaptureCover = { workspace.captureCurrentFrameCover(composite = true) },
                                    onToggleGrid = workspace::toggleSafeGrid,
                                    onToggleCompare = { workspace.setCompareOriginal(!state.compareOriginal) },
                                    onToggleFullscreen = { isFullscreenPreview = !isFullscreenPreview },
                                )

                                if (!isFullscreenPreview) {
                                    if (state.activeProject.totalDurationMs > 0L) {
                                        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                                            PreviewProgressScrubber(
                                                project = state.activeProject,
                                                playheadMs = state.playheadMs,
                                                modifier = Modifier.padding(horizontal = 6.dp),
                                                onSeek = { ms -> if (state.isPlaying) workspace.setPlaying(false); workspace.seekTo(ms) },
                                            )
                                        }
                                    }

                                    StudioTransportStrip(
                                        state = state,
                                        workspace = workspace,
                                        onOpenJumpTimecode = { showJumpTimecodeDialog = true },
                                    )

                                    StudioTimelineView(
                                        project = state.activeProject,
                                        playheadMs = state.playheadMs,
                                        isPlaying = state.isPlaying,
                                        selection = state.selection,
                                        zoomDpPerSec = state.timelineZoomDpPerSec,
                                        snapEnabled = state.snapEnabled,
                                        modifier = Modifier.weight(0.54f),
                                        onSeek = { ms -> if (state.isPlaying) workspace.setPlaying(false); workspace.seekTo(ms) },
                                        onZoomChange = workspace::setZoomDpPerSec,
                                        onFitZoom = workspace::fitTimelineZoom,
                                        onToggleSnap = workspace::toggleSnap,
                                        onToggleMuteMainTrack = workspace::toggleMuteAllMainTrack,
                                        onToggleTrackState = { track, l, h, m, s -> workspace.updateTrackState(track, l, h, m, s) },
                                        onSelect = { kind, id ->
                                            // 选中时间轴片段时只高亮并更新底栏提示圆点，不强弹抽屉遮挡时间轴修剪
                                            workspace.select(kind, id)
                                        },
                                        onToggleMultiSelectClip = workspace::toggleMultiSelectVideoClip,
                                        onDeleteMultiSelected = { workspace.deleteMultiSelectedClips() },
                                        onBeginGesture = workspace::beginGestureEdit,
                                        onCommitGesture = workspace::commitGestureEdit,
                                        onTrimVideoClip = { id, s, e, recordUndo -> workspace.trimVideoClip(id, s, e, recordUndo = recordUndo) },
                                        onTrimOverlayClip = { id, s, d, recordUndo -> workspace.trimOverlayClip(id, s, d, recordUndo = recordUndo) },
                                        onTrimTextOverlay = { id, s, e, recordUndo -> workspace.trimTextOverlay(id, s, e, recordUndo = recordUndo) },
                                        onTrimAudioClip = { id, tlStart, ts, te, recordUndo -> workspace.trimAudioClip(id, tlStart, ts, te, recordUndo = recordUndo) },
                                        onTapTransition = { activeDockTab = StudioDockTab.TRANSITION },
                                        onAddMainMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                        onAddAudio = { pendingAudioTrackIndex = 0; pickAudio.launch(arrayOf("audio/*")) },
                                        onAddText = { addTextMode = false },
                                    )
                                }
                            }

                            // 浏览器历史/下载同款三态可拖拽底部工具抽屉：半展开保留实时视频预览，上拉可全屏展开浏览列表/参数
                            val drawerTab = activeDockTab ?: lastInspectorTab
                            if (!isFullscreenPreview && drawerTab != null && (activeDockTab != null || keepInspectorMounted)) {
                                KiyoriDraggableBottomDrawer(
                                    isVisible = activeDockTab != null,
                                    partialVisibleFraction = resolveStudioDrawerPartialFraction(drawerTab),
                                    onDismissRequest = { activeDockTab = null },
                                    onHidden = { keepInspectorMounted = false },
                                    scrimAlpha = 0.08f,
                                    surfaceBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                    modifier = Modifier.fillMaxSize().imePadding(),
                                ) {
                                    StudioInspectorPanel(
                                        tab = drawerTab,
                                        state = state,
                                        workspace = workspace,
                                        ffmpegVm = ffmpegVm,
                                        onAddMainMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                        onAddAudio = { trackIndex -> pendingAudioTrackIndex = trackIndex; pickAudio.launch(arrayOf("audio/*")) },
                                        onAddPip = { pickPipMedia.launch(arrayOf("image/*", "video/*")) },
                                        onOpenAddTextDialog = { isSub -> addTextMode = isSub },
                                        onOpenImportSrtDialog = { showImportSrtDialog = true },
                                        onExportSrtQuick = { workspace.updateExportSettings { it.copy(format = ExportFormat.SRT) }; showExportDialog = true },
                                        onClosePanel = { activeDockTab = null },
                                        inBottomDrawer = true,
                                        onTogglePlay = { workspace.setPlaying(!state.isPlaying) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (!isFullscreenPreview && !imeVisible) {
                    val contextHintTab = when (state.selection.kind) {
                        SelectionKind.VIDEO_CLIP -> StudioDockTab.EDIT
                        SelectionKind.AUDIO_CLIP -> StudioDockTab.AUDIO
                        SelectionKind.TEXT_OVERLAY -> StudioDockTab.TEXT
                        SelectionKind.OVERLAY_CLIP -> StudioDockTab.PIP
                        SelectionKind.NONE -> null
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .navigationBarsPadding(),
                    ) {
                        StudioBottomDock(
                            activeTab = activeDockTab,
                            highlightedTab = contextHintTab,
                            onSelectTab = { activeDockTab = it },
                        )
                    }
                }
            }
        }
        }

        SnackbarHost(
            hostState = snackbar.hostState,
            modifier = Modifier
                .align(if (state.inEditor) Alignment.TopCenter else Alignment.BottomCenter)
                .then(if (state.inEditor) Modifier.statusBarsPadding() else Modifier.navigationBarsPadding())
                .padding(
                    top = if (state.inEditor) 64.dp else 0.dp,
                    bottom = if (state.inEditor) 0.dp else 16.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
        )
    }

    // ---- Shared Kiyori Material 3 Dialogs ----

    if (showRenameDialog) {
        KiyoriTextInputDialog(
            title = "重命名当前工程",
            initialValue = state.activeProject.name,
            label = "工程名称",
            confirmText = "保存",
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                workspace.renameProject(newName)
                showRenameDialog = false
            },
        )
    }

    if (showJumpTimecodeDialog) {
        KiyoriTextInputDialog(
            title = "精确跳转到时间点",
            initialValue = formatFrameTimecodeMs(state.playheadMs, state.activeProject.fps),
            label = "支持 秒数 / MM:SS.d / MM:SS:FF",
            confirmText = "跳转",
            onDismiss = { showJumpTimecodeDialog = false },
            onConfirm = { raw ->
                val parsed = parseTimecodeToMs(raw, state.activeProject.fps)
                if (parsed != null) {
                    workspace.setPlaying(false)
                    workspace.seekTo(parsed)
                } else {
                    workspace.setBanner("无法解析时间码：$raw")
                }
                showJumpTimecodeDialog = false
            },
        )
    }

    editingTextId?.let { targetId ->
        val existing = state.activeProject.textOverlays.firstOrNull { it.id == targetId }
        if (existing != null) {
            KiyoriTextInputDialog(
                title = if (existing.isSubtitle) "编辑字幕内容" else "编辑标题文本",
                initialValue = existing.text,
                label = "文本内容",
                singleLine = false,
                confirmText = "保存",
                onDismiss = { editingTextId = null },
                onConfirm = { newText ->
                    val clean = newText.trim()
                    if (clean.isNotBlank()) {
                        workspace.updateTextOverlay(existing.id, summary = "编辑文本内容") { it.copy(text = clean) }
                    }
                    editingTextId = null
                },
            )
        } else {
            editingTextId = null
        }
    }

    addTextMode?.let { isSub ->
        KiyoriTextInputDialog(
            title = if (isSub) "新建字幕" else "新建标题 / 花字",
            initialValue = "",
            label = if (isSub) "字幕文本" else "标题文本",
            placeholder = if (isSub) "输入当前时间点显示的字幕" else "例如：夏日旅拍 Vlog",
            singleLine = false,
            confirmText = "添加",
            onDismiss = { addTextMode = null },
            onConfirm = { text ->
                val clean = text.trim()
                if (clean.isNotBlank()) {
                    val startMs = state.playheadMs
                    val endMs = (startMs + 3_000L).coerceAtLeast(startMs + 500L)
                    val preset = if (isSub) TextStylePreset.SUBTITLE_CLASSIC else TextStylePreset.TITLE_CINEMA
                    workspace.addTextOverlay(
                        TextOverlayItem(
                            text = clean,
                            timelineStartMs = startMs,
                            timelineEndMs = endMs,
                            normalizedX = 0.5f,
                            normalizedY = if (isSub) 0.85f else 0.42f,
                            fontSizeSp = if (isSub) 34f else 48f,
                            stylePreset = preset,
                            textColorArgb = preset.textColorArgb,
                            strokeColorArgb = preset.strokeColorArgb,
                            strokeWidthPx = preset.strokeWidthPx,
                            backgroundColorArgb = preset.backgroundColorArgb,
                            bold = preset.bold,
                            animation = TextAnimation.FADE,
                            isSubtitle = isSub,
                        ),
                    )
                }
                addTextMode = null
            },
        )
    }

    if (showImportSrtDialog) {
        KiyoriTextInputDialog(
            title = "导入 SRT 字幕文本",
            initialValue = "",
            label = "粘贴标准 SRT 内容",
            placeholder = "1\n00:00:00,000 --> 00:00:03,000\n你好，Kiyori 剪辑工作台",
            singleLine = false,
            confirmText = "导入",
            onDismiss = { showImportSrtDialog = false },
            onConfirm = { srt ->
                val count = workspace.importSrtText(srt)
                snackbar.show(if (count > 0) "已导入 $count 条 SRT 字幕" else "未解析到有效的 SRT 时间轴字幕")
                showImportSrtDialog = false
            },
        )
    }

    if (showExportDialog) {
        StudioExportDialog(
            project = state.activeProject,
            settings = state.exportSettings,
            exportState = state.exportState,
            onUpdateSettings = workspace::updateExportSettings,
            onStartExport = { workspace.startExport() },
            onCancelExport = workspace::cancelExport,
            onResetExport = workspace::resetExportState,
            onSaveAsSaf = { path, format ->
                pendingSafSourcePath = path
                saveExportSaf.launch(File(path).name.ifBlank { "Kiyori_Export.${format.extension}" })
            },
            onShareFile = { path, mime ->
                runCatching {
                    val file = File(path)
                    val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "分享导出成品"))
                }.onFailure { err ->
                    snackbar.show("分享失败：${err.message}")
                }
            },
            onDismiss = { showExportDialog = false },
        )
    }

    if (showCancelExportGuard) {
        KiyoriConfirmDialog(
            title = "取消正在进行的渲染？",
            message = "当前作品正在通过 FFmpeg 渲染导出，取消后将安全中止本次任务并清理临时文件。",
            confirmText = "取消渲染",
            destructive = true,
            onDismiss = { showCancelExportGuard = false },
            onConfirm = {
                workspace.cancelExport()
                showCancelExportGuard = false
                showExportDialog = false
            },
        )
    }

    if (showCancelSmartTaskGuard) {
        KiyoriConfirmDialog(
            title = "停止当前智能任务并返回？",
            message = "“${state.smartTask.label.ifBlank { "智能剪辑任务" }}”正在执行中。停止任务后将安全保存当前工程并返回剪辑草稿箱。",
            confirmText = "停止并返回",
            destructive = true,
            onDismiss = { showCancelSmartTaskGuard = false },
            onConfirm = {
                workspace.cancelSmartTask()
                showCancelSmartTaskGuard = false
                workspace.closeEditorToHub()
            },
        )
    }
}

/**
 * Accessible, narrow-screen & large-font safe transport strip (fixes F28):
 * - 48dp height with generous 42-44dp hit targets
 * - Horizontally scrollable secondary action group so 360dp / 2.0x font scale never clips buttons
 * - Dedicated exact timecode jump icon + tap-to-switch timecode mode
 */
@Composable
private fun StudioTransportStrip(
    state: com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioState,
    workspace: MediaStudioWorkspace,
    onOpenJumpTimecode: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val curStr = if (state.frameTimecodeMode) {
                formatFrameTimecodeMs(state.playheadMs, state.activeProject.fps)
            } else {
                formatTimecodeMs(state.playheadMs)
            }
            val durStr = if (state.frameTimecodeMode) {
                formatFrameTimecodeMs(state.activeProject.totalDurationMs, state.activeProject.fps)
            } else {
                formatTimecodeMs(state.activeProject.totalDurationMs)
            }

            Surface(
                onClick = workspace::toggleFrameTimecodeMode,
                shape = KiyoriUiShapes.extraSmall,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = "$curStr / $durStr",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }

            IconButton(
                onClick = onOpenJumpTimecode,
                enabled = state.activeProject.totalDurationMs > 0L,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.Schedule, contentDescription = "精确输入时间码跳转", modifier = Modifier.size(18.dp))
            }

            IconButton(
                onClick = { workspace.stepFrames(-1) },
                enabled = state.activeProject.totalDurationMs > 0L,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = "上一帧", modifier = Modifier.size(22.dp))
            }
            FilledIconButton(
                onClick = { workspace.setPlaying(!state.isPlaying) },
                enabled = state.activeProject.totalDurationMs > 0L,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = { workspace.stepFrames(1) },
                enabled = state.activeProject.totalDurationMs > 0L,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = "下一帧", modifier = Modifier.size(22.dp))
            }

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (state.selection.kind == SelectionKind.AUDIO_CLIP && state.selection.itemId != null) {
                        workspace.splitAudioClipAtPlayhead(state.selection.itemId)
                    } else {
                        workspace.splitClipAtPlayhead()
                    }
                },
                enabled = state.activeProject.totalDurationMs > 0L,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.ContentCut, contentDescription = "在播放头分割", modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    workspace.addMarker(positionMs = state.playheadMs, label = "标记 ${state.activeProject.markers.size + 1}")
                },
                enabled = state.activeProject.totalDurationMs > 0L,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.BookmarkAdd, contentDescription = "在此处打点标记", modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { workspace.undo() },
                enabled = state.canUndo,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "撤销", modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { workspace.redo() },
                enabled = state.canRedo,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "重做", modifier = Modifier.size(20.dp))
            }
        }
    }
}
