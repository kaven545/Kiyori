package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FFmpegResultData
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.CommandTemplate
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.FFmpegWorkbenchViewModel
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.MediaOperation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.buildMediaCommand
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.nonOverwritingMediaCommand
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.suggestMediaOutputPath
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CanvasAspectRatio
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTransition
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CollabActor
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ColorGrade
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportResolution
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.KeyframeEasing
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.KeyframeProperty
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.LayerBlendMode
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.LayerMaskShape
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MAX_IMAGE_DURATION_MS
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioState
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioWorkspace
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SpeedCurvePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextStylePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.volumeToDb
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriTextInputDialog
import com.kiyori.ui.components.ToolboxTextOutput
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal enum class StudioDockTab(
    val label: String,
    val icon: ImageVector,
    val tone: KiyoriSemanticTone,
) {
    EDIT("剪辑", Icons.Outlined.ContentCut, KiyoriSemanticTone.BLUE),
    AUDIO("音频", Icons.Outlined.Audiotrack, KiyoriSemanticTone.CYAN),
    TEXT("文本", Icons.Outlined.TextFields, KiyoriSemanticTone.ORANGE),
    COLOR("滤镜调色", Icons.Outlined.Tune, KiyoriSemanticTone.PINK),
    TRANSITION("转场", Icons.Outlined.SwapHoriz, KiyoriSemanticTone.PURPLE),
    PIP("画中画", Icons.Outlined.Layers, KiyoriSemanticTone.GREEN),
    CANVAS("画布", Icons.Outlined.AspectRatio, KiyoriSemanticTone.BLUE),
    AI_COPILOT("AI 协同", Icons.Outlined.AutoAwesome, KiyoriSemanticTone.PURPLE),
    FFMPEG_PRO("FFmpeg", Icons.Outlined.Terminal, KiyoriSemanticTone.GREEN),
}

/**
 * 剪辑底部抽屉按工具自适应的半展开高度比例：
 * - 视觉调色/剪辑/文本/转场/画中画/画布：0.54f，上半屏保留无遮挡实时视频预览；
 * - 音频混音/AI 协同/FFmpeg 终端：0.66f，列表与命令区更宽敞，且全部支持上拉至全屏展开。
 */
internal fun resolveStudioDrawerPartialFraction(tab: StudioDockTab): Float = when (tab) {
    StudioDockTab.AUDIO,
    StudioDockTab.AI_COPILOT,
    StudioDockTab.FFMPEG_PRO,
    -> 0.66f
    else -> 0.54f
}

/** 现代 Material 3 剪辑底部工具坞：与图片编辑底栏统一胶囊选中指示器 + 时间轴当前选中项语义圆点提示。 */
@Composable
internal fun StudioBottomDock(
    activeTab: StudioDockTab?,
    highlightedTab: StudioDockTab? = null,
    onSelectTab: (StudioDockTab?) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StudioDockTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val hasContextHint = !selected && highlightedTab == tab
                    Column(
                        modifier = Modifier
                            .clip(KiyoriUiShapes.control)
                            .clickable { onSelectTab(if (selected) null else tab) }
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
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
                                        if (selected) MaterialTheme.colorScheme.secondaryContainer
                                        else Color.Transparent,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (hasContextHint) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudioInspectorPanel(
    tab: StudioDockTab,
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
    ffmpegVm: FFmpegWorkbenchViewModel,
    onAddMainMedia: () -> Unit,
    onAddAudio: (trackIndex: Int) -> Unit,
    onAddPip: () -> Unit,
    onOpenAddTextDialog: (isSubtitle: Boolean) -> Unit,
    onOpenImportSrtDialog: () -> Unit,
    onExportSrtQuick: () -> Unit,
    onClosePanel: () -> Unit,
    inBottomDrawer: Boolean = false,
    onTogglePlay: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (inBottomDrawer) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow
    Surface(
        color = containerColor,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 浏览器历史/下载同款语义头部：彩色语义图标徽标 + 标题 + 实时播放预览按钮 + 关闭
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = if (inBottomDrawer) 2.dp else 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = tab.icon,
                    tone = tab.tone,
                    toneIsAuthoritative = true,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.control,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (inBottomDrawer) {
                        Text(
                            text = "上拉把手可全屏展开，点击上方画面外可收起",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (inBottomDrawer && onTogglePlay != null && state.activeProject.totalDurationMs > 0L) {
                    FilledTonalIconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停预览" else "播放预览",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                IconButton(onClick = onClosePanel, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "收起面板", modifier = Modifier.size(20.dp))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    StudioDockTab.EDIT -> EditInspector(state, workspace, onAddMainMedia)
                    StudioDockTab.AUDIO -> AudioInspector(state, workspace, onAddAudio)
                    StudioDockTab.TEXT -> TextInspector(state, workspace, onOpenAddTextDialog, onOpenImportSrtDialog, onExportSrtQuick)
                    StudioDockTab.COLOR -> ColorAndFilterInspector(state, workspace)
                    StudioDockTab.TRANSITION -> TransitionInspector(state, workspace)
                    StudioDockTab.PIP -> PipInspector(state, workspace, onAddPip)
                    StudioDockTab.CANVAS -> CanvasInspector(state, workspace)
                    StudioDockTab.AI_COPILOT -> AiCopilotInspector(state, workspace)
                    StudioDockTab.FFMPEG_PRO -> FfmpegProInspector(state, ffmpegVm)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
    onAddMainMedia: () -> Unit,
) {
    val project = state.activeProject
    val clip = (if (state.selection.kind == SelectionKind.VIDEO_CLIP) {
        project.videoClips.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.resolveVideoAt(state.playheadMs)?.span?.clip ?: project.videoClips.firstOrNull()

    if (clip == null) {
        FilledTonalButton(onClick = onAddMainMedia, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("先导入视频或图片到主轨道")
        }
        return
    }

    Text(
        text = "当前片段：${clip.displayName} (${formatTimecodeMs(clip.timelineDurationMs)})",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )

    // Quick Action Buttons
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallActionChip("分割", Icons.Outlined.ContentCut) { workspace.splitClipAtPlayhead() }
        SmallActionChip("定格", Icons.Outlined.CameraAlt) { workspace.insertFreezeFrameAtPlayhead() }
        SmallActionChip(if (clip.reverse) "取消倒放" else "倒放", Icons.Outlined.Refresh, selected = clip.reverse) {
            workspace.updateVideoClip(clip.id, summary = if (clip.reverse) "取消倒放" else "开启倒放") { it.copy(reverse = !it.reverse) }
        }
        SmallActionChip("旋转 90°", Icons.Outlined.Rotate90DegreesCw) {
            workspace.updateVideoClip(clip.id, summary = "旋转画面 90°") {
                it.copy(transform = it.transform.copy(rotationDegrees = (it.transform.rotationDegrees + 90) % 360).normalized())
            }
        }
        SmallActionChip("水平镜像", Icons.Outlined.Flip, selected = clip.transform.flipHorizontal) {
            workspace.updateVideoClip(clip.id, summary = "切换水平镜像") {
                it.copy(transform = it.transform.copy(flipHorizontal = !it.transform.flipHorizontal))
            }
        }
        SmallActionChip("垂直翻转", Icons.Outlined.Flip, selected = clip.transform.flipVertical) {
            workspace.updateVideoClip(clip.id, summary = "切换垂直翻转") {
                it.copy(transform = it.transform.copy(flipVertical = !it.transform.flipVertical))
            }
        }
        SmallActionChip(
            if (clip.muted) "取消静音" else "静音",
            if (clip.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
            selected = clip.muted,
            enabled = clip.hasAudio && !clip.audioSeparated,
        ) {
            workspace.updateVideoClip(clip.id, summary = if (clip.muted) "取消片段静音" else "静音片段") {
                it.copy(muted = !it.muted, volume = if (it.muted && it.volume < 0.05f) 1f else it.volume)
            }
        }
        SmallActionChip("分离音频", Icons.Outlined.MusicNote, enabled = clip.hasAudio && !clip.audioSeparated) {
            workspace.separateAudioFromClip(clip.id)
        }
        if (clip.audioSeparated) {
            SmallActionChip("恢复原声", Icons.AutoMirrored.Outlined.VolumeUp) {
                workspace.restoreOriginalAudioForClip(clip.id)
            }
        }
        if (clip.linkGroupId != null) {
            SmallActionChip("解除音画链接", Icons.Outlined.SwapHoriz) {
                workspace.unlinkAudioGroup(clip.linkGroupId)
            }
        }
        SmallActionChip("复制", Icons.Outlined.ContentCopy) { workspace.duplicateVideoClip(clip.id) }
        SmallActionChip("左移", Icons.AutoMirrored.Outlined.ArrowBack) { workspace.moveVideoClip(clip.id, -1) }
        SmallActionChip("右移", Icons.AutoMirrored.Outlined.ArrowForward) { workspace.moveVideoClip(clip.id, 1) }
        SmallActionChip("删除", Icons.Outlined.DeleteOutline, danger = true) { workspace.deleteVideoClip(clip.id) }
    }

    if (clip.mediaType == MediaAssetType.IMAGE) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        UndoableLabeledSlider(
            label = "图片持续时长",
            valueText = "${"%.1f".format(clip.timelineDurationMs / 1000f)}s",
            value = clip.timelineDurationMs / 1000f,
            range = 0.5f..120f,
            defaultValue = 4.0f,
            unit = "秒",
            workspace = workspace,
            commitSummary = "调整图片持续时长",
            onValueChange = { sec ->
                val ms = (sec * 1000L).toLong().coerceIn(200L, MAX_IMAGE_DURATION_MS)
                workspace.trimVideoClip(clip.id, 0L, ms, recordUndo = false)
            },
            onReset = { workspace.setImageClipDuration(clip.id, 4_000L) },
        )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

    // Speed Presets, Curve Speed & Undoable Slider
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("变速与曲线变速", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (clip.hasSpeedCurve) clip.speedCurvePreset.label else "${"%.2f".format(clip.safeSpeed)}x",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f, 3.0f).forEach { spd ->
                KiyoriCapsuleChip(
                    label = "${spd}x",
                    selected = !clip.hasSpeedCurve && abs(clip.safeSpeed - spd) < 0.04f,
                    onClick = {
                        workspace.updateVideoClip(clip.id, summary = "调整倍速 ${spd}x") {
                            it.copy(speed = spd, speedCurvePreset = SpeedCurvePreset.NONE, speedCurvePoints = emptyList())
                        }
                    },
                    compact = true,
                )
            }
        }
        if (clip.mediaType == MediaAssetType.VIDEO) {
            Text("曲线变速预设", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SpeedCurvePreset.entries.filter { it != SpeedCurvePreset.CUSTOM }.forEach { preset ->
                    KiyoriCapsuleChip(
                        label = preset.label,
                        selected = clip.speedCurvePreset == preset,
                        onClick = { workspace.setClipSpeedCurve(clip.id, preset) },
                        compact = true,
                    )
                }
            }
        }
        if (!clip.hasSpeedCurve) {
            UndoableLabeledSlider(
                label = "自定义倍速",
                valueText = "${"%.2f".format(clip.safeSpeed)}x",
                value = clip.safeSpeed,
                range = 0.25f..4.0f,
                defaultValue = 1.0f,
                unit = "x",
                workspace = workspace,
                commitSummary = "调整片段倍速",
                onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(speed = (v * 20f).roundToInt() / 20f) } },
                onReset = { workspace.updateVideoClip(clip.id, summary = "还原正常倍速") { it.copy(speed = 1f) } },
            )
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

    // Keyframe Controls at Playhead (Stage D closed-loop!)
    val activeSpan = project.mainTrackSpans().firstOrNull { it.clip.id == clip.id }
    val localOffsetMs = if (activeSpan != null) (state.playheadMs - activeSpan.startMs).coerceIn(0L, clip.timelineDurationMs) else 0L
    var selectedEasing by remember { mutableStateOf(KeyframeEasing.EASE_IN_OUT) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("关键帧 (${clip.keyframes.size}) · @${formatTimecodeMs(localOffsetMs)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            if (clip.keyframes.isNotEmpty()) {
                TextButton(onClick = {
                    workspace.updateVideoClip(clip.id, summary = "清空片段关键帧") { it.copy(keyframes = emptyList()) }
                }) { Text("清空") }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallActionChip("✦ 缩放关键帧", Icons.Outlined.AutoAwesome) {
                workspace.upsertClipKeyframe(SelectionKind.VIDEO_CLIP, clip.id, localOffsetMs, KeyframeProperty.SCALE, clip.transform.scale, selectedEasing)
            }
            SmallActionChip("✦ 位置关键帧", Icons.Outlined.AutoAwesome) {
                workspace.upsertClipKeyframe(SelectionKind.VIDEO_CLIP, clip.id, localOffsetMs, KeyframeProperty.OFFSET_X, clip.transform.offsetX, selectedEasing)
                workspace.upsertClipKeyframe(SelectionKind.VIDEO_CLIP, clip.id, localOffsetMs, KeyframeProperty.OFFSET_Y, clip.transform.offsetY, selectedEasing)
            }
            SmallActionChip("✦ 不透明度关键帧", Icons.Outlined.AutoAwesome) {
                workspace.upsertClipKeyframe(SelectionKind.VIDEO_CLIP, clip.id, localOffsetMs, KeyframeProperty.OPACITY, clip.opacity, selectedEasing)
            }
            SmallActionChip("✦ 音量关键帧", Icons.Outlined.AutoAwesome) {
                workspace.upsertClipKeyframe(SelectionKind.VIDEO_CLIP, clip.id, localOffsetMs, KeyframeProperty.VOLUME, clip.volume, selectedEasing)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(KeyframeEasing.LINEAR, KeyframeEasing.EASE_IN_OUT, KeyframeEasing.HOLD).forEach { ease ->
                KiyoriCapsuleChip(
                    label = ease.label,
                    selected = selectedEasing == ease,
                    onClick = { selectedEasing = ease },
                    compact = true,
                )
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

    // Crop & Framing Presets + Transform Sliders
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("画面裁剪与构图", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { workspace.resetClipTransform(clip.id) }) {
            Icon(Icons.Outlined.RestartAlt, null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(2.dp))
            Text("重置变换")
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val presets = listOf(
            "原始" to (null to null),
            "16:9" to (16f to 9f),
            "9:16" to (9f to 16f),
            "1:1" to (1f to 1f),
            "4:3" to (4f to 3f),
            "3:4" to (3f to 4f),
        )
        val currentCrop = clip.transform.crop
        val currentCropAspect = if (currentCrop != null) {
            val cw = (currentCrop.right - currentCrop.left) * clip.width.coerceAtLeast(1)
            val ch = (currentCrop.bottom - currentCrop.top) * clip.height.coerceAtLeast(1)
            if (ch > 0.5f) cw / ch else null
        } else null
        presets.forEach { (title, pair) ->
            val isSelected = if (pair.first == null || pair.second == null) {
                currentCrop == null
            } else {
                val targetRatio = pair.first!! / pair.second!!
                currentCropAspect != null && abs(currentCropAspect - targetRatio) < 0.04f
            }
            KiyoriCapsuleChip(
                label = title,
                selected = isSelected,
                onClick = { workspace.applyCropPreset(clip.id, pair.first, pair.second) },
                compact = true,
            )
        }
    }

    UndoableLabeledSlider(
        label = "画面缩放",
        valueText = "${(clip.transform.scale * 100).roundToInt()}%",
        value = clip.transform.scale,
        range = 0.5f..2.5f,
        defaultValue = 1.0f,
        workspace = workspace,
        commitSummary = "调整画面缩放",
        onValueChange = { v ->
            workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(transform = it.transform.copy(scale = v).normalized()) }
        },
        onReset = {
            workspace.updateVideoClip(clip.id, summary = "还原画面缩放") { it.copy(transform = it.transform.copy(scale = 1f).normalized()) }
        },
    )
    UndoableLabeledSlider(
        label = "水平位移 (X)",
        valueText = "${(clip.transform.offsetX * 100).roundToInt()}%",
        value = clip.transform.offsetX,
        range = -0.5f..0.5f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整画面水平位置",
        onValueChange = { v ->
            workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(transform = it.transform.copy(offsetX = v).normalized()) }
        },
        onReset = {
            workspace.updateVideoClip(clip.id, summary = "居中画面水平位置") { it.copy(transform = it.transform.copy(offsetX = 0f).normalized()) }
        },
    )
    UndoableLabeledSlider(
        label = "垂直位移 (Y)",
        valueText = "${(clip.transform.offsetY * 100).roundToInt()}%",
        value = clip.transform.offsetY,
        range = -0.5f..0.5f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整画面垂直位置",
        onValueChange = { v ->
            workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(transform = it.transform.copy(offsetY = v).normalized()) }
        },
        onReset = {
            workspace.updateVideoClip(clip.id, summary = "居中画面垂直位置") { it.copy(transform = it.transform.copy(offsetY = 0f).normalized()) }
        },
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

    // Audio Volume & Video/Audio Fade In/Out
    UndoableLabeledSlider(
        label = if (clip.muted) "原声音量（已静音）" else "原声音量",
        valueText = "${(clip.volume * 100).roundToInt()}%",
        value = clip.volume,
        range = 0f..2f,
        defaultValue = 1.0f,
        workspace = workspace,
        commitSummary = "调整片段原声音量",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(volume = v, muted = v < 0.01f) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "还原片段音量") { it.copy(volume = 1f, muted = false) } },
    )
    UndoableLabeledSlider(
        label = "画面淡入（黑场渐显）",
        valueText = "${"%.1f".format(clip.videoFadeInMs / 1000f)}s",
        value = clip.videoFadeInMs.toFloat(),
        range = 0f..3000f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整画面淡入时长",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(videoFadeInMs = v.toLong()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "关闭画面淡入") { it.copy(videoFadeInMs = 0L) } },
    )
    UndoableLabeledSlider(
        label = "画面淡出（渐暗黑场）",
        valueText = "${"%.1f".format(clip.videoFadeOutMs / 1000f)}s",
        value = clip.videoFadeOutMs.toFloat(),
        range = 0f..3000f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整画面淡出时长",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(videoFadeOutMs = v.toLong()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "关闭画面淡出") { it.copy(videoFadeOutMs = 0L) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
    onAddAudio: (trackIndex: Int) -> Unit,
) {
    val project = state.activeProject
    val audio = (if (state.selection.kind == SelectionKind.AUDIO_CLIP) {
        project.audioClips.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.audioClips.firstOrNull()

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton(onClick = { onAddAudio(0) }, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.Audiotrack, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("添加音乐 (A1)")
        }
        FilledTonalButton(onClick = { onAddAudio(1) }, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.Mic, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("添加配音/音效 (A2)")
        }
        OutlinedButton(onClick = { workspace.runSmartRemoveSilences() }, enabled = !state.smartTask.busy, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("智能去气口")
        }
        OutlinedButton(onClick = { workspace.runSmartBeatDetect() }, enabled = !state.smartTask.busy, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.GraphicEq, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("音频卡点")
        }
    }

    if (audio == null) {
        Text(
            text = "可导入 MP3 / M4A / WAV 背景音乐或配音，或从主轨视频中「分离音频」进行双轨混音。选中音轨后可直接在时间轴左右拖拽定位与裁剪。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = "${if (audio.trackIndex == 0) "A1 音乐" else "A2 配音"}：${audio.displayName}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { workspace.deleteAudioClip(audio.id) }) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除音轨", tint = MaterialTheme.colorScheme.error)
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallActionChip("分割", Icons.Outlined.ContentCut) { workspace.splitAudioClipAtPlayhead(audio.id) }
        SmallActionChip("复制", Icons.Outlined.ContentCopy) { workspace.duplicateAudioClip(audio.id) }
        SmallActionChip(
            if (audio.muted) "取消静音" else "静音",
            if (audio.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
            selected = audio.muted,
        ) {
            workspace.updateAudioClip(audio.id, summary = if (audio.muted) "取消音轨静音" else "静音音轨") {
                it.copy(muted = !it.muted, volume = if (it.muted && it.volume < 0.05f) 0.85f else it.volume)
            }
        }
        SmallActionChip("静态压低至 25%", Icons.Outlined.GraphicEq) {
            workspace.updateAudioClip(audio.id, summary = "静态压低音轨至 25%") { it.copy(volume = 0.25f, muted = false) }
        }
        SmallActionChip(if (audio.reverse) "取消倒放" else "音频倒放", Icons.Outlined.Refresh, selected = audio.reverse) {
            workspace.updateAudioClip(audio.id, summary = if (audio.reverse) "取消音频倒放" else "开启音频倒放") { it.copy(reverse = !it.reverse) }
        }
        SmallActionChip(if (audio.trackIndex == 0) "移至 A2 配音轨" else "移至 A1 音乐轨", Icons.Outlined.SwapHoriz) {
            workspace.updateAudioClip(audio.id, summary = "切换音频轨道") { it.copy(trackIndex = if (it.trackIndex == 0) 1 else 0) }
        }
        SmallActionChip("✦ 音量关键帧", Icons.Outlined.AutoAwesome) {
            val offsetMs = (state.playheadMs - audio.timelineStartMs).coerceIn(0L, audio.timelineDurationMs)
            workspace.upsertClipKeyframe(SelectionKind.AUDIO_CLIP, audio.id, offsetMs, KeyframeProperty.VOLUME, audio.volume)
        }
    }

    UndoableLabeledSlider(
        label = "音轨音量 (${volumeToDb(audio.volume)})",
        valueText = "${(audio.volume * 100).roundToInt()}%",
        value = audio.volume,
        range = 0f..2f,
        defaultValue = 0.85f,
        workspace = workspace,
        commitSummary = "调整音轨音量",
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(volume = v, muted = v < 0.01f) } },
        onReset = { workspace.updateAudioClip(audio.id, summary = "还原音轨音量") { it.copy(volume = 0.85f, muted = false) } },
    )
    UndoableLabeledSlider(
        label = "左右声道平衡 (Pan)",
        valueText = when {
            audio.pan < -0.05f -> "L ${(-audio.pan * 100).roundToInt()}%"
            audio.pan > 0.05f -> "R ${(audio.pan * 100).roundToInt()}%"
            else -> "居中"
        },
        value = audio.pan,
        range = -1f..1f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整音频声道平衡",
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(pan = v.coerceIn(-1f, 1f)) } },
        onReset = { workspace.updateAudioClip(audio.id, summary = "居中声道平衡") { it.copy(pan = 0f) } },
    )
    UndoableLabeledSlider(
        label = "音频变速",
        valueText = "${"%.2f".format(audio.safeSpeed)}x",
        value = audio.safeSpeed,
        range = 0.25f..4.0f,
        defaultValue = 1.0f,
        workspace = workspace,
        commitSummary = "调整音频倍速",
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(speed = (v * 20f).roundToInt() / 20f) } },
        onReset = { workspace.updateAudioClip(audio.id, summary = "还原音频倍速") { it.copy(speed = 1f) } },
    )
    UndoableLabeledSlider(
        label = "音频淡入",
        valueText = "${"%.1f".format(audio.fadeInMs / 1000f)}s",
        value = audio.fadeInMs.toFloat(),
        range = 0f..4000f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整音频淡入",
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(fadeInMs = v.toLong()) } },
        onReset = { workspace.updateAudioClip(audio.id, summary = "关闭音频淡入") { it.copy(fadeInMs = 0L) } },
    )
    UndoableLabeledSlider(
        label = "音频淡出",
        valueText = "${"%.1f".format(audio.fadeOutMs / 1000f)}s",
        value = audio.fadeOutMs.toFloat(),
        range = 0f..4000f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整音频淡出",
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(fadeOutMs = v.toLong()) } },
        onReset = { workspace.updateAudioClip(audio.id, summary = "关闭音频淡出") { it.copy(fadeOutMs = 0L) } },
    )
    UndoableLabeledSlider(
        label = "时间轴起始偏移",
        valueText = formatTimecodeMs(audio.timelineStartMs),
        value = audio.timelineStartMs.toFloat(),
        range = 0f..maxOf(project.totalDurationMs.toFloat(), 10_000f),
        workspace = workspace,
        commitSummary = "调整音频起点偏移",
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(timelineStartMs = v.toLong()) } },
    )

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("人声增强降噪", style = MaterialTheme.typography.labelMedium)
            KiyoriSwitch(
                checked = audio.voiceEnhance,
                onCheckedChange = { checked -> workspace.updateAudioClip(audio.id, summary = "切换人声增强") { it.copy(voiceEnhance = checked) } },
            )
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("响度均衡", style = MaterialTheme.typography.labelMedium)
            KiyoriSwitch(
                checked = audio.loudnessNormalize,
                onCheckedChange = { checked -> workspace.updateAudioClip(audio.id, summary = "切换响度标准化") { it.copy(loudnessNormalize = checked) } },
            )
        }
    }
    if (audio.trackIndex == 0) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("动态侧链闪避 (Sidechain Ducking)", style = MaterialTheme.typography.labelMedium)
                Text("A2 人声发声时自动压低当前 A1 配乐音量", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            KiyoriSwitch(
                checked = audio.duckingEnabled,
                onCheckedChange = { checked -> workspace.updateAudioClip(audio.id, summary = "切换动态侧链闪避") { it.copy(duckingEnabled = checked) } },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
    onOpenAddTextDialog: (isSubtitle: Boolean) -> Unit,
    onOpenImportSrtDialog: () -> Unit,
    onExportSrtQuick: () -> Unit,
) {
    val project = state.activeProject
    val textItem = (if (state.selection.kind == SelectionKind.TEXT_OVERLAY) {
        project.textOverlays.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.textOverlays.firstOrNull()

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton(onClick = { onOpenAddTextDialog(false) }, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.TextFields, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("新建标题")
        }
        FilledTonalButton(onClick = { onOpenAddTextDialog(true) }, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.Subtitles, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("新建字幕")
        }
        OutlinedButton(onClick = { workspace.runAutoSubtitles() }, enabled = !state.smartTask.busy, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("智能识别字幕")
        }
        OutlinedButton(onClick = onOpenImportSrtDialog, shape = KiyoriUiShapes.control) {
            Text("导入 SRT")
        }
        if (project.textOverlays.isNotEmpty()) {
            OutlinedButton(onClick = onExportSrtQuick, shape = KiyoriUiShapes.control) {
                Text("导出 SRT")
            }
        }
    }

    if (textItem == null) {
        Text(
            text = "支持中文与 Emoji 花字、标题及 SRT 字幕。添加后可在预览画面直接拖拽定位、缩放或双击编辑，也支持时间轴拖拽。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    var textFocused by remember(textItem.id) { mutableStateOf(false) }
    var textEditedInFocus by remember(textItem.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KiyoriCompactTextField(
            value = textItem.text,
            onValueChange = { v ->
                if (!textEditedInFocus) {
                    workspace.beginGestureEdit()
                    textEditedInFocus = true
                }
                workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(text = v) }
            },
            label = { Text("当前文本内容") },
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { f ->
                    val wasFocused = textFocused
                    textFocused = f.isFocused
                    if (wasFocused && !f.isFocused && textEditedInFocus) {
                        textEditedInFocus = false
                        workspace.commitGestureEdit("编辑文本内容")
                    }
                },
            maxLines = 2,
        )
        IconButton(onClick = { workspace.duplicateTextOverlay(textItem.id) }) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = "复制文字")
        }
        IconButton(onClick = { workspace.deleteTextOverlay(textItem.id) }) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除文字", tint = MaterialTheme.colorScheme.error)
        }
    }

    // Quick Position & Bold
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SmallActionChip("加粗", Icons.Outlined.FormatBold, selected = textItem.bold) {
            workspace.updateTextOverlay(textItem.id, summary = "切换文字加粗") { it.copy(bold = !it.bold) }
        }
        KiyoriCapsuleChip(
            label = "顶部居中",
            selected = abs(textItem.normalizedY - 0.18f) < 0.05f,
            onClick = { workspace.updateTextOverlay(textItem.id, summary = "文字置于顶部") { it.copy(normalizedX = 0.5f, normalizedY = 0.18f) } },
            compact = true,
        )
        KiyoriCapsuleChip(
            label = "画面正中",
            selected = abs(textItem.normalizedY - 0.50f) < 0.05f,
            onClick = { workspace.updateTextOverlay(textItem.id, summary = "文字居中") { it.copy(normalizedX = 0.5f, normalizedY = 0.50f) } },
            compact = true,
        )
        KiyoriCapsuleChip(
            label = "字幕安全位",
            selected = abs(textItem.normalizedY - 0.85f) < 0.05f,
            onClick = { workspace.updateTextOverlay(textItem.id, summary = "文字置于字幕安全位") { it.copy(normalizedX = 0.5f, normalizedY = 0.85f) } },
            compact = true,
        )
    }

    Text("风格预设", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextStylePreset.entries.forEach { preset ->
            KiyoriCapsuleChip(
                label = preset.label,
                selected = textItem.stylePreset == preset,
                onClick = {
                    workspace.updateTextOverlay(textItem.id, summary = "应用文字样式「${preset.label}」") {
                        it.copy(
                            stylePreset = preset,
                            textColorArgb = preset.textColorArgb,
                            strokeColorArgb = preset.strokeColorArgb,
                            strokeWidthPx = preset.strokeWidthPx,
                            backgroundColorArgb = preset.backgroundColorArgb,
                            bold = preset.bold,
                        )
                    }
                },
                compact = true,
            )
        }
    }

    // Custom Text Color Swatches
    Text("字体颜色", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        listOf(0xFFFFFFFFL, 0xFFFFE066L, 0xFF7DF9FFL, 0xFFFF6B6BL, 0xFF86EFACL, 0xFFF472B6L, 0xFF18181BL).forEach { argb ->
            val selected = textItem.textColorArgb == argb
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable {
                        workspace.updateTextOverlay(textItem.id, summary = "更改文字颜色") { it.copy(textColorArgb = argb) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(KiyoriUiShapes.pill)
                        .background(Color(argb))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = KiyoriUiShapes.pill,
                        ),
                )
            }
        }
    }

    Text("入场动效", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextAnimation.entries.forEach { anim ->
            KiyoriCapsuleChip(
                label = anim.label,
                selected = textItem.animation == anim,
                onClick = { workspace.updateTextOverlay(textItem.id, summary = "设置文字动效「${anim.label}」") { it.copy(animation = anim) } },
                compact = true,
            )
        }
    }

    UndoableLabeledSlider(
        label = "字号",
        valueText = "${textItem.fontSizeSp.roundToInt()} sp",
        value = textItem.fontSizeSp,
        range = 18f..88f,
        defaultValue = 36f,
        workspace = workspace,
        commitSummary = "调整文字字号",
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(fontSizeSp = v) } },
        onReset = { workspace.updateTextOverlay(textItem.id, summary = "还原默认字号") { it.copy(fontSizeSp = 36f) } },
    )
    UndoableLabeledSlider(
        label = "旋转角度",
        valueText = "${textItem.rotationDegrees.roundToInt()}°",
        value = textItem.rotationDegrees,
        range = -45f..45f,
        defaultValue = 0f,
        workspace = workspace,
        commitSummary = "调整文字旋转角度",
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(rotationDegrees = v) } },
        onReset = { workspace.updateTextOverlay(textItem.id, summary = "归零文字旋转") { it.copy(rotationDegrees = 0f) } },
    )
    val maxTimeline = maxOf(project.totalDurationMs, textItem.timelineEndMs + 2_000L, 5_000L).toFloat()
    UndoableLabeledSlider(
        label = "开始时间",
        valueText = formatTimecodeMs(textItem.timelineStartMs),
        value = textItem.timelineStartMs.toFloat(),
        range = 0f..(textItem.timelineEndMs - 250L).coerceAtLeast(100L).toFloat(),
        workspace = workspace,
        commitSummary = "调整文字开始时间",
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(timelineStartMs = v.toLong()) } },
    )
    UndoableLabeledSlider(
        label = "结束时间",
        valueText = formatTimecodeMs(textItem.timelineEndMs),
        value = textItem.timelineEndMs.toFloat(),
        range = (textItem.timelineStartMs + 250L).toFloat()..maxTimeline,
        workspace = workspace,
        commitSummary = "调整文字结束时间",
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(timelineEndMs = v.toLong()) } },
    )

    // Quick Subtitle / Text Batch Tools & Jump List
    if (project.textOverlays.size > 1) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        Text("字幕批量操作 (${project.textOverlays.size} · ${textItem.timingSource.label})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallActionChip("合并下一条", Icons.Outlined.Subtitles) { workspace.mergeSubtitleWithNext(textItem.id) }
            SmallActionChip("样式同步全部字幕", Icons.Outlined.AutoAwesome) { workspace.applyStyleToAllSubtitles(textItem.id) }
            SmallActionChip("全部前移 0.2s", Icons.AutoMirrored.Outlined.ArrowBack) { workspace.shiftAllSubtitles(-200L) }
            SmallActionChip("全部后移 0.2s", Icons.AutoMirrored.Outlined.ArrowForward) { workspace.shiftAllSubtitles(200L) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            project.textOverlays.forEach { entry ->
                val isCurrent = entry.id == textItem.id
                Surface(
                    onClick = {
                        workspace.select(SelectionKind.TEXT_OVERLAY, entry.id)
                        workspace.seekTo(entry.timelineStartMs)
                    },
                    shape = KiyoriUiShapes.small,
                    color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = formatTimecodeMs(entry.timelineStartMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorAndFilterInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
) {
    val project = state.activeProject
    val clip = (if (state.selection.kind == SelectionKind.VIDEO_CLIP) {
        project.videoClips.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.resolveVideoAt(state.playheadMs)?.span?.clip ?: project.videoClips.firstOrNull()

    if (clip == null) {
        Text("请先导入视频或图片素材再进行调色与滤镜处理。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("电影级滤镜预设", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallActionChip("原图对比", Icons.Outlined.Compare, selected = state.compareOriginal) {
                workspace.setCompareOriginal(!state.compareOriginal)
            }
            TextButton(onClick = { workspace.applyFilterToAllClips(clip.filterPreset, clip.filterIntensity) }) {
                Text("应用全部")
            }
            TextButton(onClick = {
                workspace.updateVideoClip(clip.id, summary = "重置滤镜与调色") {
                    it.copy(filterPreset = FilterPreset.NONE, colorGrade = ColorGrade())
                }
            }) { Text("重置") }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterPreset.entries.forEach { preset ->
            val selected = clip.filterPreset == preset
            val swatchBrush = when (preset) {
                FilterPreset.NONE -> Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh))
                FilterPreset.CINEMATIC -> Brush.linearGradient(listOf(Color(0xFF1C4E5E), Color(0xFFD98448)))
                FilterPreset.WARM_SUNSET -> Brush.linearGradient(listOf(Color(0xFFEA580C), Color(0xFFFBBF24)))
                FilterPreset.COOL_CYBER -> Brush.linearGradient(listOf(Color(0xFF1D4ED8), Color(0xFF06B6D4)))
                FilterPreset.VINTAGE_FILM -> Brush.linearGradient(listOf(Color(0xFF7C5E3B), Color(0xFFC2A378)))
                FilterPreset.BW_NOIR -> Brush.linearGradient(listOf(Color(0xFF18181B), Color(0xFF71717A)))
                FilterPreset.FRESH_VLOG -> Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF67E8F9)))
                FilterPreset.VIVID_HDR -> Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFFF59E0B)))
                FilterPreset.JAPANESE_SOFT -> Brush.linearGradient(listOf(Color(0xFF93C5FD), Color(0xFFE0F2FE)))
                FilterPreset.MOODY_DARK -> Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF334155)))
                FilterPreset.BLACK_GOLD -> Brush.linearGradient(listOf(Color(0xFF1C1917), Color(0xFFD4AF37)))
                FilterPreset.TEAL_FILM -> Brush.linearGradient(listOf(Color(0xFF0F766E), Color(0xFF5EEAD4)))
            }
            Surface(
                onClick = { workspace.updateVideoClip(clip.id, summary = "应用滤镜「${preset.label}」") { it.copy(filterPreset = preset) } },
                shape = KiyoriUiShapes.control,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = KiyoriUiShapes.control,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(7.dp).width(64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .clip(KiyoriUiShapes.extraSmall)
                            .background(swatchBrush),
                    )
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (clip.filterPreset != FilterPreset.NONE) {
        UndoableLabeledSlider(
            label = "滤镜强度",
            valueText = "${(clip.filterIntensity * 100).roundToInt()}%",
            value = clip.filterIntensity,
            range = 0f..1f,
            defaultValue = 0.85f,
            workspace = workspace,
            commitSummary = "调整滤镜强度",
            onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(filterIntensity = v) } },
            onReset = { workspace.updateVideoClip(clip.id, summary = "还原滤镜强度") { it.copy(filterIntensity = 0.85f) } },
        )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("专业八通道调色", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { workspace.applyColorToAllClips(clip.colorGrade) }) { Text("调色应用全部") }
    }

    val g = clip.colorGrade
    UndoableLabeledSlider("亮度", "${(g.brightness * 100).roundToInt()}", g.brightness, -0.45f..0.45f, 0f, workspace, "调整画面亮度",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(brightness = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置亮度") { it.copy(colorGrade = it.colorGrade.copy(brightness = 0f)) } },
    )
    UndoableLabeledSlider("对比度", "${(g.contrast * 100).roundToInt()}%", g.contrast, 0.3f..2.0f, 1f, workspace, "调整画面对比度",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(contrast = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置对比度") { it.copy(colorGrade = it.colorGrade.copy(contrast = 1f)) } },
    )
    UndoableLabeledSlider("饱和度", "${(g.saturation * 100).roundToInt()}%", g.saturation, 0f..2.4f, 1f, workspace, "调整画面饱和度",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(saturation = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置饱和度") { it.copy(colorGrade = it.colorGrade.copy(saturation = 1f)) } },
    )
    UndoableLabeledSlider("曝光", "${(g.exposure * 100).roundToInt()}", g.exposure, -0.45f..0.45f, 0f, workspace, "调整画面曝光",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(exposure = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置曝光") { it.copy(colorGrade = it.colorGrade.copy(exposure = 0f)) } },
    )
    UndoableLabeledSlider("色温（冷↔暖）", "${(g.temperature * 100).roundToInt()}", g.temperature, -1f..1f, 0f, workspace, "调整画面色温",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(temperature = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置色温") { it.copy(colorGrade = it.colorGrade.copy(temperature = 0f)) } },
    )
    UndoableLabeledSlider("暗角", "${(g.vignette * 100).roundToInt()}%", g.vignette, 0f..1f, 0f, workspace, "调整画面暗角",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(vignette = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置暗角") { it.copy(colorGrade = it.colorGrade.copy(vignette = 0f)) } },
    )
    UndoableLabeledSlider("锐化", "${(g.sharpen * 100).roundToInt()}%", g.sharpen, 0f..1f, 0f, workspace, "调整画面锐化",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(sharpen = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置锐化") { it.copy(colorGrade = it.colorGrade.copy(sharpen = 0f)) } },
    )
    UndoableLabeledSlider("高斯模糊", "${(g.blur * 100).roundToInt()}%", g.blur, 0f..1f, 0f, workspace, "调整画面模糊",
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(blur = v).clamped()) } },
        onReset = { workspace.updateVideoClip(clip.id, summary = "重置模糊") { it.copy(colorGrade = it.colorGrade.copy(blur = 0f)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransitionInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
) {
    val project = state.activeProject
    if (project.videoClips.size < 2) {
        Text("至少需要两个主轨视频/图片片段才能添加片间转场。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val clip = (if (state.selection.kind == SelectionKind.VIDEO_CLIP) {
        project.videoClips.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.videoClips.first()
    val isLast = project.videoClips.last().id == clip.id
    val targetClip = if (isLast) project.videoClips[project.videoClips.lastIndex - 1] else clip

    // Seam Selector Chips when there are multiple cuts
    if (project.videoClips.size > 2) {
        val spans = remember(project.videoClips) { project.mainTrackSpans() }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0 until project.videoClips.lastIndex) {
                val c = project.videoClips[i]
                KiyoriCapsuleChip(
                    label = "切点 #${i + 1}${if (c.transitionOut != ClipTransition.NONE) " ✦" else ""}",
                    selected = c.id == targetClip.id,
                    onClick = {
                        workspace.select(SelectionKind.VIDEO_CLIP, c.id)
                        spans.getOrNull(i)?.let { workspace.seekTo((it.endMs - 200L).coerceAtLeast(0L)) }
                    },
                    compact = true,
                )
            }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("切点转场：${targetClip.displayName} → 下一段", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = { workspace.applyTransitionToAllClips(targetClip.transitionOut, targetClip.transitionDurationMs) }) {
            Text("应用全部切点")
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ClipTransition.entries.forEach { trans ->
            KiyoriCapsuleChip(
                label = trans.label,
                selected = targetClip.transitionOut == trans,
                onClick = {
                    workspace.updateVideoClip(targetClip.id, summary = "设置转场「${trans.label}」") {
                        it.copy(transitionOut = trans)
                    }
                },
                compact = true,
            )
        }
    }

    if (targetClip.transitionOut != ClipTransition.NONE) {
        UndoableLabeledSlider(
            label = "转场时长",
            valueText = "${"%.2f".format(targetClip.transitionDurationMs / 1000f)} 秒",
            value = targetClip.transitionDurationMs.toFloat(),
            range = 200f..1800f,
            defaultValue = 500f,
            workspace = workspace,
            commitSummary = "调整转场时长",
            onValueChange = { v ->
                workspace.updateVideoClip(targetClip.id, recordUndo = false) { it.copy(transitionDurationMs = v.toLong()) }
            },
            onReset = {
                workspace.updateVideoClip(targetClip.id, summary = "还原默认转场时长") { it.copy(transitionDurationMs = 500L) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PipInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
    onAddPip: () -> Unit,
) {
    val project = state.activeProject
    val overlay = (if (state.selection.kind == SelectionKind.OVERLAY_CLIP) {
        project.overlayClips.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.overlayClips.firstOrNull()

    FilledTonalButton(onClick = onAddPip, shape = KiyoriUiShapes.control) {
        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("导入画中画图片 / 视频 / 水印")
    }

    if (overlay == null) {
        Text("导入后可直接在预览画面拖拽定位、缩放大小，并可在时间轴上拖拽出现时间。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("画中画：${overlay.displayName}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Row {
            IconButton(onClick = { workspace.duplicateOverlayClip(overlay.id) }) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "复制画中画")
            }
            IconButton(onClick = { workspace.deleteOverlayClip(overlay.id) }) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除画中画", tint = MaterialTheme.colorScheme.error)
            }
        }
    }

    // Quick Position Presets
    Text("快捷定位", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val spots = listOf(
            "左上角" to (0.22f to 0.22f),
            "右上角" to (0.78f to 0.22f),
            "正中心" to (0.50f to 0.50f),
            "左下角" to (0.22f to 0.78f),
            "右下角" to (0.78f to 0.78f),
        )
        spots.forEach { (label, xy) ->
            KiyoriCapsuleChip(
                label = label,
                selected = abs(overlay.normalizedX - xy.first) < 0.05f && abs(overlay.normalizedY - xy.second) < 0.05f,
                onClick = {
                    workspace.updateOverlayClip(overlay.id, summary = "画中画定位至$label") {
                        it.copy(normalizedX = xy.first, normalizedY = xy.second)
                    }
                },
                compact = true,
            )
        }
    }

    UndoableLabeledSlider("画面宽度比例", "${(overlay.widthFraction * 100).roundToInt()}%", overlay.widthFraction, 0.1f..1f, 0.34f, workspace, "调整画中画尺寸",
        onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(widthFraction = v) } },
        onReset = { workspace.updateOverlayClip(overlay.id, summary = "还原画中画尺寸") { it.copy(widthFraction = 0.34f) } },
    )
    UndoableLabeledSlider("旋转角度", "${overlay.rotationDegrees.roundToInt()}°", overlay.rotationDegrees, -180f..180f, 0f, workspace, "调整画中画旋转",
        onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(rotationDegrees = v) } },
        onReset = { workspace.updateOverlayClip(overlay.id, summary = "归零画中画旋转") { it.copy(rotationDegrees = 0f) } },
    )
    UndoableLabeledSlider("不透明度", "${(overlay.opacity * 100).roundToInt()}%", overlay.opacity, 0.05f..1f, 1f, workspace, "调整画中画不透明度",
        onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(opacity = v) } },
        onReset = { workspace.updateOverlayClip(overlay.id, summary = "还原画中画不透明度") { it.copy(opacity = 1f) } },
    )

    // Geometric Mask & Blend Mode Controls (Stage D closed-loop, F10!)
    Text("图层蒙版", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LayerMaskShape.entries.forEach { shape ->
            KiyoriCapsuleChip(
                label = shape.label,
                selected = overlay.maskShape == shape,
                onClick = { workspace.updateOverlayClip(overlay.id, summary = "设置画中画蒙版「${shape.label}」") { it.copy(maskShape = shape) } },
                compact = true,
            )
        }
    }
    if (overlay.maskShape == LayerMaskShape.ROUNDED_RECT) {
        UndoableLabeledSlider("圆角弧度", "${(overlay.cornerRadiusFraction * 200).roundToInt()}%", overlay.cornerRadiusFraction, 0f..0.5f, 0.06f, workspace, "调整画中画圆角",
            onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(cornerRadiusFraction = v) } },
            onReset = { workspace.updateOverlayClip(overlay.id, summary = "还原画中画圆角") { it.copy(cornerRadiusFraction = 0.06f) } },
        )
    }
    if (overlay.maskShape != LayerMaskShape.NONE) {
        UndoableLabeledSlider("蒙版羽化", "${(overlay.maskFeather * 100).roundToInt()}%", overlay.maskFeather, 0f..1f, 0f, workspace, "调整蒙版羽化",
            onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(maskFeather = v) } },
            onReset = { workspace.updateOverlayClip(overlay.id, summary = "关闭蒙版羽化") { it.copy(maskFeather = 0f) } },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("反转蒙版区域", style = MaterialTheme.typography.labelMedium)
            KiyoriSwitch(
                checked = overlay.maskInvert,
                onCheckedChange = { inv -> workspace.updateOverlayClip(overlay.id, summary = "切换蒙版反选") { it.copy(maskInvert = inv) } },
            )
        }
    }

    Text("混合模式", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LayerBlendMode.entries.forEach { mode ->
            KiyoriCapsuleChip(
                label = mode.label,
                selected = overlay.blendMode == mode,
                onClick = { workspace.updateOverlayClip(overlay.id, summary = "设置混合模式「${mode.label}」") { it.copy(blendMode = mode) } },
                compact = true,
            )
        }
    }

    if (overlay.mediaType == MediaAssetType.VIDEO && overlay.hasAudio) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("开启画中画原声混音", style = MaterialTheme.typography.labelMedium)
            KiyoriSwitch(
                checked = !overlay.muted,
                onCheckedChange = { on -> workspace.updateOverlayClip(overlay.id, summary = "切换画中画原声") { it.copy(muted = !on) } },
            )
        }
        if (!overlay.muted) {
            UndoableLabeledSlider("画中画音量 (${volumeToDb(overlay.volume)})", "${(overlay.volume * 100).roundToInt()}%", overlay.volume, 0f..2f, 1f, workspace, "调整画中画音量",
                onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(volume = v) } },
                onReset = { workspace.updateOverlayClip(overlay.id, summary = "还原画中画音量") { it.copy(volume = 1f) } },
            )
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val localMs = (state.playheadMs - overlay.timelineStartMs).coerceIn(0L, overlay.timelineDurationMs)
        SmallActionChip("✦ 位置关键帧 (${overlay.keyframes.size})", Icons.Outlined.AutoAwesome) {
            workspace.upsertClipKeyframe(SelectionKind.OVERLAY_CLIP, overlay.id, localMs, KeyframeProperty.OFFSET_X, overlay.normalizedX)
            workspace.upsertClipKeyframe(SelectionKind.OVERLAY_CLIP, overlay.id, localMs, KeyframeProperty.OFFSET_Y, overlay.normalizedY)
        }
        SmallActionChip("✦ 透明度关键帧", Icons.Outlined.AutoAwesome) {
            workspace.upsertClipKeyframe(SelectionKind.OVERLAY_CLIP, overlay.id, localMs, KeyframeProperty.OPACITY, overlay.opacity)
        }
    }

    UndoableLabeledSlider("出现时间", formatTimecodeMs(overlay.timelineStartMs), overlay.timelineStartMs.toFloat(), 0f..maxOf(project.totalDurationMs.toFloat(), 5_000f), null, workspace, "调整画中画出现时间",
        onValueChange = { v -> workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(timelineStartMs = v.toLong()) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CanvasInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
) {
    val project = state.activeProject
    Text("画幅比例", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CanvasAspectRatio.entries.forEach { aspect ->
            val selected = project.canvasAspect == aspect
            val frameRatio = if (aspect == CanvasAspectRatio.ORIGINAL) 16f / 9f else (aspect.ratioWidth.toFloat() / aspect.ratioHeight.toFloat())
            Surface(
                onClick = { workspace.updateCanvas(aspect = aspect) },
                shape = KiyoriUiShapes.control,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = KiyoriUiShapes.control,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp).width(44.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier.height(22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(if (frameRatio >= 1f) 15.dp else 21.dp)
                                .aspectRatio(frameRatio.coerceIn(0.45f, 2.35f))
                                .border(
                                    width = 1.5.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    shape = KiyoriUiShapes.extraSmall,
                                ),
                        )
                    }
                    Text(
                        text = aspect.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text("背景高斯模糊填充", style = MaterialTheme.typography.labelLarge)
            Text("横竖屏转换时自动用柔化背景填满黑边", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        KiyoriSwitch(
            checked = project.canvasBlurBackground,
            onCheckedChange = { workspace.updateCanvas(blurBackground = it) },
        )
    }

    Text("背景画布底色", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        listOf(0xFF0B0C10L, 0xFF1E293BL, 0xFFFFFFFFL, 0xFFF5EFE6L, 0xFF1B3B2BL, 0xFF3B1B29L, 0xFF172554L, 0xFF27272AL).forEach { argb ->
            val selected = project.canvasBackgroundColor == argb && !project.canvasBlurBackground
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable { workspace.updateCanvas(backgroundColor = argb, blurBackground = false) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(KiyoriUiShapes.pill)
                        .background(Color(argb))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = KiyoriUiShapes.pill,
                        ),
                )
            }
        }
    }

    Text("工程默认规格", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ExportResolution.entries.forEach { res ->
            KiyoriCapsuleChip(
                label = res.label,
                selected = project.resolution == res,
                onClick = { workspace.updateCanvas(resolution = res) },
                compact = true,
            )
        }
        listOf(24, 30, 60).forEach { fps ->
            KiyoriCapsuleChip(
                label = "${fps}fps",
                selected = project.fps == fps,
                onClick = { workspace.updateCanvas(fps = fps) },
                compact = true,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiCopilotInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
) {
    var prompt by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current

    if (state.smartTask.busy) {
        Surface(shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.smartTask.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = workspace::cancelSmartTask, enabled = !state.smartTask.cancelling) {
                        Text(if (state.smartTask.cancelling) "停止中…" else "停止")
                    }
                }
                val prog = state.smartTask.progress
                if (prog != null) {
                    LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    state.smartTask.lastMessage?.let { msg ->
        Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(6.dp))
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                IconButton(onClick = workspace::clearSmartTaskNotice, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭提示", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
    state.smartTask.error?.let { err ->
        Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(6.dp))
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                IconButton(onClick = workspace::clearSmartTaskNotice, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭提示", modifier = Modifier.size(16.dp))
                }
            }
        }
    }

    // Natural Language AI Editing Command Bar
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KiyoriCompactTextField(
            value = prompt,
            onValueChange = { prompt = it },
            placeholder = { Text("告诉 AI 你想怎么剪，如：黑金夜景调色+片头标题+淡入转场") },
            enabled = !state.smartTask.busy,
            modifier = Modifier.weight(1f),
            maxLines = 2,
        )
        Button(
            onClick = {
                focus.clearFocus()
                val text = prompt.trim()
                if (text.isNotBlank()) {
                    workspace.runAiCopilotInstruction(text)
                    prompt = ""
                }
            },
            enabled = !state.smartTask.busy && prompt.isNotBlank(),
            shape = KiyoriUiShapes.control,
            modifier = Modifier.height(48.dp),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "执行 AI 指令", modifier = Modifier.size(18.dp))
        }
    }

    // Quick AI Prompt Templates
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            "电影青橙调色 + 叠化转场",
            "转为 9:16 竖屏并开启背景模糊",
            "添加居中电影大片片头标题",
            "1.5倍速紧凑快剪",
        ).forEach { suggestion ->
            KiyoriCapsuleChip(
                label = suggestion,
                selected = false,
                enabled = !state.smartTask.busy,
                onClick = { prompt = suggestion },
                compact = true,
            )
        }
    }

    // 1-Tap AI & Smart FFmpeg Workflows
    Text("一键智能工作流", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallActionChip("智能去气口", Icons.Outlined.ContentCut, enabled = !state.smartTask.busy) {
            workspace.runSmartRemoveSilences()
        }
        SmallActionChip("自动分镜切割", Icons.Outlined.AutoFixHigh, enabled = !state.smartTask.busy) {
            workspace.runSmartSceneDetect(autoSplit = true)
        }
        SmallActionChip("音频节拍卡点", Icons.Outlined.GraphicEq, enabled = !state.smartTask.busy) {
            workspace.runSmartBeatDetect()
        }
        SmallActionChip("AI 识别字幕", Icons.Outlined.Subtitles, enabled = !state.smartTask.busy) {
            workspace.runAutoSubtitles()
        }
        SmallActionChip("一键电影感", Icons.Outlined.AutoAwesome, enabled = !state.smartTask.busy) {
            workspace.applyFilterToAllClips(FilterPreset.CINEMATIC, 0.85f, actor = CollabActor.AI)
            workspace.applyTransitionToAllClips(ClipTransition.FADE, 500L, actor = CollabActor.AI)
        }
        SmallActionChip("竖屏抖音化", Icons.Outlined.AspectRatio, enabled = !state.smartTask.busy) {
            workspace.updateCanvas(aspect = CanvasAspectRatio.RATIO_9_16, blurBackground = true, actor = CollabActor.AI)
        }
    }

    // Human + AI Collaboration Audit Feed
    Text(
        text = "人机协同记录（聊天中可直接让 AI 调用 media_studio 工具同步操作本工程）",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state.collabEvents.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            state.collabEvents.take(6).forEach { evt ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.extraSmall,
                        color = if (evt.actor == CollabActor.AI) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = when (evt.actor) {
                                CollabActor.AI -> "AI"
                                CollabActor.HUMAN -> "人工"
                                CollabActor.SYSTEM -> "系统"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (evt.actor == CollabActor.AI) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    Text(
                        text = evt.summary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FfmpegProInspector(
    studioState: MediaStudioState,
    state: FFmpegWorkbenchViewModel,
) {
    val localizedResources = LocalResources.current
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var operation by rememberSaveable { mutableStateOf(MediaOperation.COMPRESS) }
    var input by rememberSaveable { mutableStateOf("") }
    var outputPath by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf("0") }
    var duration by rememberSaveable { mutableStateOf("10") }
    var outputAuto by rememberSaveable { mutableStateOf(true) }
    var builderError by remember { mutableStateOf<String?>(null) }
    var templatesOpen by rememberSaveable { mutableStateOf(false) }

    fun refreshSuggestedOutput() {
        if (outputAuto) outputPath = suggestMediaOutputPath(input, operation).orEmpty()
    }

    val activeClipPath = remember(studioState.activeProject, studioState.selection, studioState.playheadMs) {
        val proj = studioState.activeProject
        (if (studioState.selection.kind == SelectionKind.VIDEO_CLIP) {
            proj.videoClips.firstOrNull { it.id == studioState.selection.itemId }?.sourcePath
        } else null) ?: proj.resolveVideoAt(studioState.playheadMs)?.span?.clip?.sourcePath
            ?: proj.videoClips.firstOrNull()?.sourcePath
    }

    val templates = listOf(
        CommandTemplate(stringResource(R.string.ffmpeg_video_conversion), stringResource(R.string.ffmpeg_video_conversion_desc), nonOverwritingMediaCommand("-i input.mp4 -c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -c:a aac output.mp4")),
        CommandTemplate(stringResource(R.string.ffmpeg_video_compression), stringResource(R.string.ffmpeg_video_compression_desc), nonOverwritingMediaCommand("-i input.mp4 -vf scale=1280:-2 -c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -b:v 2M -c:a aac -b:a 128k output.mp4")),
        CommandTemplate(stringResource(R.string.ffmpeg_video_trim), stringResource(R.string.ffmpeg_video_trim_desc), nonOverwritingMediaCommand("-ss 00:00:30 -i input.mp4 -t 00:00:10 -c copy output.mp4")),
        CommandTemplate(stringResource(R.string.ffmpeg_extract_audio), stringResource(R.string.ffmpeg_extract_audio_desc), nonOverwritingMediaCommand("-i input.mp4 -vn -c:a aac output.m4a")),
        CommandTemplate(stringResource(R.string.ffmpeg_create_gif), stringResource(R.string.ffmpeg_create_gif_desc), nonOverwritingMediaCommand("-i input.mp4 -vf \"fps=10,scale=320:-1:flags=lanczos\" output.gif")),
    )

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("快速单文件命令生成", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        if (!activeClipPath.isNullOrBlank()) {
            TextButton(
                enabled = !state.busy,
                onClick = {
                    input = activeClipPath
                    outputAuto = true
                    refreshSuggestedOutput()
                },
            ) { Text("填入当前片段路径") }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MediaOperation.entries.forEach { item ->
            KiyoriCapsuleChip(
                label = item.title,
                selected = operation == item,
                enabled = !state.busy,
                onClick = { operation = item; builderError = null; refreshSuggestedOutput() },
                compact = true,
            )
        }
    }
    KiyoriCompactTextField(
        value = input,
        onValueChange = { input = it; refreshSuggestedOutput() },
        label = { Text("输入绝对路径") },
        singleLine = true,
        enabled = !state.busy,
    )
    KiyoriCompactTextField(
        value = outputPath,
        onValueChange = { outputPath = it; outputAuto = it.isBlank() },
        label = { Text("输出路径 (.${operation.extension})") },
        singleLine = true,
        enabled = !state.busy,
    )
    if (operation == MediaOperation.TRIM) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCompactTextField(start, { start = it }, Modifier.weight(1f), label = { Text("起点秒") }, singleLine = true, enabled = !state.busy)
            KiyoriCompactTextField(duration, { duration = it }, Modifier.weight(1f), label = { Text("时长秒") }, singleLine = true, enabled = !state.busy)
        }
    }
    builderError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = {
                try {
                    state.command = buildMediaCommand(operation, input, outputPath, start, duration)
                    builderError = null
                } catch (e: IllegalArgumentException) {
                    builderError = e.message
                }
            },
            enabled = !state.busy && input.isNotBlank() && outputPath.isNotBlank(),
            shape = KiyoriUiShapes.control,
        ) { Text("生成命令") }
        OutlinedButton(onClick = { templatesOpen = !templatesOpen }, enabled = !state.busy, shape = KiyoriUiShapes.control) {
            Text(if (templatesOpen) "隐藏模板" else "常用模板")
        }
        TextButton(onClick = state::inspectRuntime, enabled = !state.busy) { Text("运行时信息") }
    }

    if (templatesOpen) {
        templates.forEach { tpl ->
            Surface(
                onClick = { state.command = tpl.command; templatesOpen = false },
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tpl.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(tpl.command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
        }
    }

    KiyoriCompactTextField(
        value = state.command,
        onValueChange = { state.command = it },
        label = { Text("原生 FFmpeg 参数（不含 ffmpeg 前缀）") },
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        minLines = 2,
        maxLines = 4,
        enabled = !state.busy,
    )
    Button(
        onClick = { focus.clearFocus(); state.runCommand() },
        enabled = !state.busy && state.command.isNotBlank(),
        shape = KiyoriUiShapes.control,
    ) {
        Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (state.busy) "执行中..." else "执行 FFmpeg 命令")
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

    state.result?.let { result ->
        val output = (result.result as? FFmpegResultData)?.let {
            "${localizedResources.getString(R.string.ffmpeg_return_code, it.returnCode.toString())}\n" +
                "${localizedResources.getString(R.string.ffmpeg_processing_time, it.duration.toString())}\n${it.output}"
        } ?: result.result.toString()
        if (!result.success && !result.error.isNullOrBlank()) {
            Text(result.error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        ToolboxTextOutput(output)
        TextButton(onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("FFmpeg", listOfNotNull(result.error, output).joinToString("\n"))))
            }
        }) {
            Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("复制输出")
        }
    }
}

@Composable
private fun SmallActionChip(
    label: String,
    icon: ImageVector,
    selected: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val container = when {
        danger -> MaterialTheme.colorScheme.errorContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = when {
        danger -> MaterialTheme.colorScheme.onErrorContainer
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color = container,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = content)
            Text(label, style = MaterialTheme.typography.labelMedium, color = content)
        }
    }
}

@Composable
private fun UndoableLabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float? = null,
    workspace: MediaStudioWorkspace,
    commitSummary: String,
    unit: String = "",
    onValueChange: (Float) -> Unit,
    onReset: (() -> Unit)? = null,
) {
    val showReset = defaultValue != null && onReset != null && abs(value - defaultValue) > ((range.endInclusive - range.start) * 0.015f)
    var showNumericDialog by remember { mutableStateOf(false) }
    val fineStep = ((range.endInclusive - range.start) / 40f).coerceAtLeast(0.01f)

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showReset) {
                    Surface(
                        onClick = onReset,
                        shape = KiyoriUiShapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "重置",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                // Tappable exact numeric input badge (fixes F28: numeric entry alternative to slider gestures!)
                Surface(
                    onClick = { showNumericDialog = true },
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = {
                    workspace.beginGestureEdit()
                    onValueChange((value - fineStep).coerceIn(range.start, range.endInclusive))
                    workspace.commitGestureEdit(commitSummary)
                },
                modifier = Modifier.size(48.dp),
            ) {
                Text("-", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            KiyoriSlider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = { next ->
                    workspace.beginGestureEdit()
                    onValueChange(next)
                },
                onValueChangeFinished = {
                    workspace.commitGestureEdit(commitSummary)
                },
                valueRange = range,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
            IconButton(
                onClick = {
                    workspace.beginGestureEdit()
                    onValueChange((value + fineStep).coerceIn(range.start, range.endInclusive))
                    workspace.commitGestureEdit(commitSummary)
                },
                modifier = Modifier.size(48.dp),
            ) {
                Text("+", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showNumericDialog) {
        KiyoriTextInputDialog(
            title = "精确输入：$label",
            initialValue = String.format(java.util.Locale.ROOT, "%.2f", value),
            label = "数值范围 ${"%.2f".format(range.start)} .. ${"%.2f".format(range.endInclusive)}${if (unit.isNotBlank()) " ($unit)" else ""}",
            confirmText = "应用",
            onDismiss = { showNumericDialog = false },
            onConfirm = { raw ->
                val parsed = raw.trim().toFloatOrNull()
                if (parsed != null && parsed.isFinite()) {
                    workspace.beginGestureEdit()
                    onValueChange(parsed.coerceIn(range.start, range.endInclusive))
                    workspace.commitGestureEdit(commitSummary)
                }
                showNumericDialog = false
            },
        )
    }
}
