package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.FFmpegWorkbenchViewModel
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportFormat
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaExportEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioWorkspace
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextStylePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.ui.components.KiyoriTextInputDialog
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MediaStudioScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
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

    var activeDockTab by rememberSaveable { mutableStateOf<StudioDockTab?>(StudioDockTab.EDIT) }
    var isFullscreenPreview by rememberSaveable { mutableStateOf(false) }
    var showExportDialog by rememberSaveable { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var addTextMode by remember { mutableStateOf<Boolean?>(null) } // true=subtitle, false=title
    var showImportSrtDialog by remember { mutableStateOf(false) }
    var showCancelExportGuard by remember { mutableStateOf(false) }
    var pendingSafSourcePath by rememberSaveable { mutableStateOf<String?>(null) }

    // Pause playback safely when backgrounded or hidden
    LaunchedEffect(visible) {
        if (!visible) workspace.setPlaying(false)
    }
    DisposableEffect(lifecycle, workspace) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                workspace.setPlaying(false)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            workspace.setPlaying(false)
        }
    }

    // Surface workspace banner notifications via Kiyori's single-host snackbar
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
        if (uri != null) workspace.importUriToAudioTrack(uri, trackIndex = 0)
    }
    val pickPipMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workspace.importUriToOverlayTrack(uri)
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
            state.inEditor -> {
                workspace.closeEditorToHub()
                false
            }
            else -> true
        }
    }

    RegisterRouteBackGuard { handleBackAction() }
    BackHandler(enabled = visible && (isFullscreenPreview || showExportDialog || state.inEditor)) {
        handleBackAction()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!state.inEditor) {
            StudioHubView(
                state = state,
                onBack = onBack,
                onImportNewProject = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                onCreateEmptyProject = {
                    workspace.createProject(name = "剪辑 ${state.projects.size + 1}", enterEditor = true)
                    activeDockTab = StudioDockTab.EDIT
                },
                onContinueCurrent = { workspace.enterActiveEditor() },
                onOpenProject = { id -> workspace.openProject(id, enterEditor = true) },
                onRenameProject = { id, newName ->
                    if (state.activeProject.id == id) {
                        workspace.renameProject(newName)
                    } else {
                        workspace.openProject(id, enterEditor = false)
                        workspace.renameProject(newName)
                    }
                },
                onDuplicateProject = { id -> workspace.duplicateProject(id) },
                onDeleteProject = { id -> workspace.deleteProject(id) },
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
            // Full CapCut-Style Multi-Track Editor Layout
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                KiyoriStatusBarSurface()

                // 1. Studio Top Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(onClick = { workspace.closeEditorToHub() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回草稿箱")
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showRenameDialog = true }
                                .padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = state.activeProject.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${state.activeProject.resolution.label} · ${state.activeProject.fps}fps · ${state.activeProject.canvasAspect.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { activeDockTab = StudioDockTab.AI_COPILOT }) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = "AI 协同剪辑",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Button(
                            onClick = {
                                workspace.setPlaying(false)
                                showExportDialog = true
                            },
                            enabled = state.activeProject.totalDurationMs > 0L,
                            shape = KiyoriUiShapes.pill,
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text("导出", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                if (state.importingMedia || state.smartTask.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }

                // 2. Real-Time Preview Stage
                StudioPreviewStage(
                    project = state.activeProject,
                    playheadMs = state.playheadMs,
                    isPlaying = state.isPlaying,
                    selection = state.selection,
                    isFullscreen = isFullscreenPreview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(if (isFullscreenPreview) 1f else if (activeDockTab != null) 0.34f else 0.48f),
                    onPlayheadTick = workspace::seekTo,
                    onPlaybackEnded = { workspace.setPlaying(false) },
                    onSelectText = { id ->
                        workspace.select(SelectionKind.TEXT_OVERLAY, id)
                        activeDockTab = StudioDockTab.TEXT
                    },
                    onMoveText = { id, nx, ny ->
                        workspace.updateTextOverlay(id, recordUndo = false) { it.copy(normalizedX = nx, normalizedY = ny) }
                    },
                    onSelectOverlay = { id ->
                        workspace.select(SelectionKind.OVERLAY_CLIP, id)
                        activeDockTab = StudioDockTab.PIP
                    },
                    onMoveOverlay = { id, nx, ny ->
                        workspace.updateOverlayClip(id, recordUndo = false) { it.copy(normalizedX = nx, normalizedY = ny) }
                    },
                    onTapEmptyCanvas = workspace::clearSelection,
                    onImportMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                    onCaptureCover = workspace::captureCurrentFrameCover,
                    onToggleFullscreen = { isFullscreenPreview = !isFullscreenPreview },
                )

                // 3. Transport & Undo/Redo Action Strip
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Left: Timecode
                        Text(
                            text = "${formatTimecodeMs(state.playheadMs)} / ${formatTimecodeMs(state.activeProject.totalDurationMs)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        // Center: Step & Play/Pause
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(
                                onClick = { workspace.stepPlayhead(-1_000L) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Outlined.SkipPrevious, contentDescription = "后退 1 秒", modifier = Modifier.size(20.dp))
                            }
                            FilledIconButton(
                                onClick = { workspace.setPlaying(!state.isPlaying) },
                                enabled = state.activeProject.totalDurationMs > 0L,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = { workspace.stepPlayhead(1_000L) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Outlined.SkipNext, contentDescription = "前进 1 秒", modifier = Modifier.size(20.dp))
                            }
                        }

                        // Right: Undo / Redo / Add Media
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { workspace.undo() },
                                enabled = state.canUndo,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "撤销", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { workspace.redo() },
                                enabled = state.canRedo,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "重做", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "导入素材", modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                if (!isFullscreenPreview) {
                    // 4. Interactive Multi-Track Timeline
                    StudioTimelineView(
                        project = state.activeProject,
                        playheadMs = state.playheadMs,
                        isPlaying = state.isPlaying,
                        selection = state.selection,
                        zoomPxPerSec = state.timelineZoomPxPerSec,
                        modifier = Modifier.weight(if (activeDockTab != null) 0.30f else 0.52f),
                        onSeek = { ms ->
                            if (state.isPlaying) workspace.setPlaying(false)
                            workspace.seekTo(ms)
                        },
                        onZoomChange = workspace::setZoom,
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
                        onTrimClip = { id, s, e, recordUndo -> workspace.trimVideoClip(id, s, e, recordUndo = recordUndo) },
                        onTapTransition = { activeDockTab = StudioDockTab.TRANSITION },
                        onAddMainMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                        onAddAudio = { pickAudio.launch(arrayOf("audio/*")) },
                        onAddText = { addTextMode = false },
                    )

                    // 5. Contextual Inspector Panel
                    activeDockTab?.let { tab ->
                        StudioInspectorPanel(
                            tab = tab,
                            state = state,
                            workspace = workspace,
                            ffmpegVm = ffmpegVm,
                            onAddMainMedia = { pickMainMedia.launch(arrayOf("video/*", "image/*")) },
                            onAddAudio = { pickAudio.launch(arrayOf("audio/*")) },
                            onAddPip = { pickPipMedia.launch(arrayOf("image/*", "video/*")) },
                            onOpenAddTextDialog = { isSub -> addTextMode = isSub },
                            onOpenImportSrtDialog = { showImportSrtDialog = true },
                            onClosePanel = { activeDockTab = null },
                        )
                    }

                    // 6. CapCut-Style Bottom Category Dock
                    StudioBottomDock(
                        activeTab = activeDockTab,
                        onSelectTab = { activeDockTab = it },
                    )
                }
            }
        }

        // Single Snackbar Host
        SnackbarHost(
            hostState = snackbar.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp),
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
            message = "当前作品正在通过 FFmpeg 渲染导出，取消后将中止本次任务。",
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
}
