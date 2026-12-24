package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CorruptedProjectInfo
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioState
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ProjectSummary
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.ui.components.KiyoriTextInputDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class StudioQuickAction(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tone: KiyoriSemanticTone,
) {
    NEW_TIMELINE("多轨精剪", "视频/音频/画中画", Icons.Outlined.MovieCreation, KiyoriSemanticTone.BLUE),
    AI_COPILOT("AI 协同剪辑", "自然语言自动剪辑", Icons.Outlined.AutoAwesome, KiyoriSemanticTone.PURPLE),
    AUTO_SUBTITLE("智能字幕", "分段语音 + SRT", Icons.Outlined.Subtitles, KiyoriSemanticTone.ORANGE),
    AUDIO_STUDIO("音频提取混音", "双轨与动态闪避", Icons.Outlined.Audiotrack, KiyoriSemanticTone.CYAN),
    GIF_MAKER("动图制作", "高清调色板 GIF", Icons.Outlined.GifBox, KiyoriSemanticTone.PINK),
    FFMPEG_PRO("FFmpeg 终端", "批处理与原生命令", Icons.Outlined.Terminal, KiyoriSemanticTone.GREEN),
}

@Composable
internal fun StudioHubView(
    state: MediaStudioState,
    onBack: () -> Unit,
    onImportNewProject: () -> Unit,
    onCreateEmptyProject: () -> Unit,
    onContinueCurrent: () -> Unit,
    onOpenProject: (String) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onDeleteProjectsBatch: (Set<String>) -> Unit,
    onRecoverCorrupted: (String) -> Unit,
    onQuickAction: (StudioQuickAction) -> Unit,
) {
    var renameTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var batchMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    val mist = kiyoriMistBackdropColors()

    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .kiyoriMistBackdrop(mist)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KiyoriStatusBarSurface()
        Surface(
            color = androidx.compose.ui.graphics.Color.Transparent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                    Text(
                        text = "剪辑",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    )
                    FilledTonalIconButton(
                        onClick = { onQuickAction(StudioQuickAction.FFMPEG_PRO) },
                        modifier = Modifier.padding(end = 6.dp).size(48.dp),
                    ) {
                        Icon(Icons.Outlined.Terminal, contentDescription = "高级 FFmpeg 终端", modifier = Modifier.size(20.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }
        }

        if (state.importingMedia) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 晨雾玻璃主创作卡片
            item {
                Surface(
                    shape = KiyoriUiShapes.groupCard,
                    color = mist.cardFill,
                    border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.MovieCreation,
                                tone = KiyoriSemanticTone.BLUE,
                                toneIsAuthoritative = true,
                                contentDescription = null,
                                containerSize = 44.dp,
                                iconSize = 24.dp,
                                shape = KiyoriUiShapes.control,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "开始视频剪辑",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "导入视频、照片或音频，多轨时间轴精剪并随时调用 AI 协同",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = onImportNewProject,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("导入素材新建剪辑", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = if (state.activeProject.videoClips.isNotEmpty() || state.activeProject.audioClips.isNotEmpty()) {
                                    onContinueCurrent
                                } else {
                                    onCreateEmptyProject
                                },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.heightIn(min = 50.dp),
                            ) {
                                Text(
                                    if (state.activeProject.videoClips.isNotEmpty() || state.activeProject.audioClips.isNotEmpty()) {
                                        "继续当前"
                                    } else {
                                        "空白工程"
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Quick Workflows Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "专业工具与 AI 协同",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    val rows = StudioQuickAction.entries.chunked(3)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { action ->
                                    QuickToolTile(
                                        action = action,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onQuickAction(action) },
                                    )
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            // Corrupted Draft Recovery Warning Section (fixes F15!)
            if (state.corruptedProjects.isNotEmpty()) {
                item {
                    CorruptedDraftsBanner(
                        items = state.corruptedProjects,
                        onRecover = onRecoverCorrupted,
                        onDelete = onDeleteProject,
                    )
                }
            }

            // Drafts Section Header with Batch Management
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "本地草稿箱 (${state.projects.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.projects.size > 1) {
                            TextButton(
                                onClick = {
                                    batchMode = !batchMode
                                    if (!batchMode) selectedIds = emptySet()
                                },
                            ) {
                                Icon(Icons.Outlined.Checklist, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (batchMode) "完成" else "批量管理")
                            }
                        }
                        if (batchMode && selectedIds.isNotEmpty()) {
                            TextButton(onClick = { showBatchDeleteConfirm = true }) {
                                Text("删除 (${selectedIds.size})", color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            TextButton(onClick = onCreateEmptyProject) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("新建草稿")
                            }
                        }
                    }
                }
            }

            if (state.projects.isEmpty()) {
                item {
                    Surface(
                        shape = KiyoriUiShapes.groupCard,
                        color = mist.cardFill,
                        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        KiyoriStateMessage(
                            title = "暂无剪辑草稿",
                            description = "所有剪辑进度会自动原子保存并保留备份，与 AI 助手协同编辑也能无缝接续。",
                            badge = {
                                KiyoriSemanticIconBadge(
                                    imageVector = Icons.Outlined.VideoLibrary,
                                    tone = KiyoriSemanticTone.BLUE,
                                    contentDescription = null,
                                    containerSize = 44.dp,
                                    iconSize = 22.dp,
                                    shape = CircleShape,
                                )
                            },
                        )
                    }
                }
            } else {
                items(state.projects, key = { it.id }) { summary ->
                    DraftProjectCard(
                        summary = summary,
                        isActive = summary.id == state.activeProject.id,
                        batchMode = batchMode,
                        batchSelected = summary.id in selectedIds,
                        onToggleBatchSelect = {
                            selectedIds = if (summary.id in selectedIds) selectedIds - summary.id else selectedIds + summary.id
                        },
                        onOpen = { onOpenProject(summary.id) },
                        onRename = { renameTarget = summary },
                        onDuplicate = { onDuplicateProject(summary.id) },
                        onDelete = { deleteTarget = summary },
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        KiyoriTextInputDialog(
            title = "重命名草稿",
            initialValue = target.name,
            label = "工程名称",
            confirmText = "保存",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRenameProject(target.id, newName)
                renameTarget = null
            },
        )
    }

    deleteTarget?.let { target ->
        KiyoriConfirmDialog(
            title = "删除剪辑草稿",
            message = "确认删除草稿「${target.name}」吗？原始媒体文件不会被删除，但时间轴编排记录将无法恢复。",
            confirmText = "删除",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                onDeleteProject(target.id)
                deleteTarget = null
            },
        )
    }

    if (showBatchDeleteConfirm) {
        KiyoriConfirmDialog(
            title = "批量删除 ${selectedIds.size} 个草稿",
            message = "确认删除选中的 ${selectedIds.size} 个剪辑草稿吗？原始媒体文件不会被删除。",
            confirmText = "确认删除",
            destructive = true,
            onDismiss = { showBatchDeleteConfirm = false },
            onConfirm = {
                onDeleteProjectsBatch(selectedIds)
                selectedIds = emptySet()
                batchMode = false
                showBatchDeleteConfirm = false
            },
        )
    }
    }
}

@Composable
private fun CorruptedDraftsBanner(
    items: List<CorruptedProjectInfo>,
    onRecover: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                Text(
                    text = "发现 ${items.size} 个损坏草稿文件（未静默丢弃）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            items.forEach { info ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(info.fileName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(info.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row {
                        if (info.hasBackup) {
                            TextButton(onClick = { onRecover(info.id) }) {
                                Icon(Icons.Outlined.Restore, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("恢复备份")
                            }
                        }
                        TextButton(onClick = { onDelete(info.id) }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickToolTile(
    action: StudioQuickAction,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier.kiyoriPressScale(interactionSource),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = action.icon,
                tone = action.tone,
                toneIsAuthoritative = true,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 20.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = action.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = action.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DraftProjectCard(
    summary: ProjectSummary,
    isActive: Boolean,
    batchMode: Boolean,
    batchSelected: Boolean,
    onToggleBatchSelect: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var coverBitmap by remember(summary.coverPath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(summary.coverPath) {
        val path = summary.coverPath
        if (!path.isNullOrBlank()) {
            val isImage = path.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "bmp")
            coverBitmap = MediaPreviewEngine.loadSingleThumbnail(
                path = path,
                mediaType = if (isImage) MediaAssetType.IMAGE else MediaAssetType.VIDEO,
                targetHeightPx = 140,
            )
        }
    }

    val dateStr = remember(summary.updatedAtMs) {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(summary.updatedAtMs))
    }

    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = { if (batchMode) onToggleBatchSelect() else onOpen() },
        interactionSource = interactionSource,
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(
            width = if (isActive || batchSelected) 1.5.dp else 0.5.dp,
            color = if (isActive || batchSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth().kiyoriPressScale(interactionSource),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (batchMode) {
                Checkbox(checked = batchSelected, onCheckedChange = { onToggleBatchSelect() })
            }
            Box(
                modifier = Modifier
                    .size(width = 88.dp, height = 58.dp)
                    .clip(KiyoriUiShapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = coverBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Outlined.VideoSettings, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    shape = KiyoriUiShapes.extraSmall,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                ) {
                    Text(
                        text = formatTimecodeMs(summary.durationMs, includeTenths = false),
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summary.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isActive) {
                        Surface(shape = KiyoriUiShapes.pill, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                text = "当前",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (summary.missingAssetCount > 0) {
                        Surface(shape = KiyoriUiShapes.pill, color = MaterialTheme.colorScheme.errorContainer) {
                            Text(
                                text = "缺 ${summary.missingAssetCount} 素材",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "${summary.clipCount} 个素材 · ${summary.canvasAspect.label} · 更新于 $dateStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!batchMode) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "草稿操作")
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("重命名") },
                            leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                            onClick = { menuExpanded = false; onRename() },
                        )
                        DropdownMenuItem(
                            text = { Text("复制草稿") },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                            onClick = { menuExpanded = false; onDuplicate() },
                        )
                        DropdownMenuItem(
                            text = { Text("删除草稿", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menuExpanded = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}
