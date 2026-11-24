package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.content.ClipData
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FFmpegResultData
import com.kiyori.design.theme.KiyoriUiShapes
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
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioState
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioWorkspace
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextStylePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.ToolboxTextOutput
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal enum class StudioDockTab(val label: String, val icon: ImageVector) {
    EDIT("剪辑", Icons.Outlined.ContentCut),
    AUDIO("音频", Icons.Outlined.Audiotrack),
    TEXT("文本", Icons.Outlined.TextFields),
    COLOR("滤镜调色", Icons.Outlined.Tune),
    TRANSITION("转场", Icons.Outlined.SwapHoriz),
    PIP("画中画", Icons.Outlined.Layers),
    CANVAS("画布", Icons.Outlined.AspectRatio),
    AI_COPILOT("AI 协同", Icons.Outlined.AutoAwesome),
    FFMPEG_PRO("FFmpeg", Icons.Outlined.Terminal),
}

@Composable
internal fun StudioBottomDock(
    activeTab: StudioDockTab?,
    onSelectTab: (StudioDockTab?) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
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
                    Surface(
                        onClick = { onSelectTab(if (selected) null else tab) },
                        shape = KiyoriUiShapes.control,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        modifier = Modifier.heightIn(min = 50.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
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
    onAddAudio: () -> Unit,
    onAddPip: () -> Unit,
    onOpenAddTextDialog: (isSubtitle: Boolean) -> Unit,
    onOpenImportSrtDialog: () -> Unit,
    onClosePanel: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = KiyoriUiShapes.sheet,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 136.dp, max = 276.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact Inspector Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(tab.icon, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(onClick = onClosePanel, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "收起面板", modifier = Modifier.size(18.dp))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (tab) {
                    StudioDockTab.EDIT -> EditInspector(state, workspace, onAddMainMedia)
                    StudioDockTab.AUDIO -> AudioInspector(state, workspace, onAddAudio)
                    StudioDockTab.TEXT -> TextInspector(state, workspace, onOpenAddTextDialog, onOpenImportSrtDialog)
                    StudioDockTab.COLOR -> ColorAndFilterInspector(state, workspace)
                    StudioDockTab.TRANSITION -> TransitionInspector(state, workspace)
                    StudioDockTab.PIP -> PipInspector(state, workspace, onAddPip)
                    StudioDockTab.CANVAS -> CanvasInspector(state, workspace)
                    StudioDockTab.AI_COPILOT -> AiCopilotInspector(state, workspace)
                    StudioDockTab.FFMPEG_PRO -> FfmpegProInspector(ffmpegVm)
                }
                Spacer(Modifier.height(6.dp))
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
        SmallActionChip("分离音频", Icons.Outlined.MusicNote, enabled = clip.hasAudio && !clip.audioSeparated) {
            workspace.separateAudioFromClip(clip.id)
        }
        SmallActionChip("复制", Icons.Outlined.ContentCopy) { workspace.duplicateVideoClip(clip.id) }
        SmallActionChip("左移", Icons.AutoMirrored.Outlined.ArrowBack) { workspace.moveVideoClip(clip.id, -1) }
        SmallActionChip("右移", Icons.AutoMirrored.Outlined.ArrowForward) { workspace.moveVideoClip(clip.id, 1) }
        SmallActionChip("删除", Icons.Outlined.DeleteOutline, danger = true) { workspace.deleteVideoClip(clip.id) }
    }

    // Speed Presets & Slider
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("变速", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text("${"%.2f".format(clip.safeSpeed)}x", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f, 3.0f).forEach { spd ->
                FilterChip(
                    selected = kotlin.math.abs(clip.safeSpeed - spd) < 0.04f,
                    onClick = { workspace.updateVideoClip(clip.id, summary = "调整倍速 ${spd}x") { it.copy(speed = spd) } },
                    label = { Text("${spd}x") },
                )
            }
        }
        Slider(
            value = clip.safeSpeed,
            onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(speed = (v * 20f).roundToInt() / 20f) } },
            valueRange = 0.25f..4.0f,
        )
    }

    // Volume & Scale
    LabeledSlider(
        label = if (clip.muted) "原声音量（已静音）" else "原声音量",
        valueText = "${(clip.volume * 100).roundToInt()}%",
        value = clip.volume,
        range = 0f..2f,
        onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(volume = v, muted = v < 0.01f) } },
    )
    LabeledSlider(
        label = "画面缩放",
        valueText = "${(clip.transform.scale * 100).roundToInt()}%",
        value = clip.transform.scale,
        range = 0.5f..2.5f,
        onValueChange = { v ->
            workspace.updateVideoClip(clip.id, recordUndo = false) {
                it.copy(transform = it.transform.copy(scale = v).normalized())
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
    onAddAudio: () -> Unit,
) {
    val project = state.activeProject
    val audio = (if (state.selection.kind == SelectionKind.AUDIO_CLIP) {
        project.audioClips.firstOrNull { it.id == state.selection.itemId }
    } else null) ?: project.audioClips.firstOrNull()

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton(onClick = onAddAudio, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("添加音乐 / 配音")
        }
        OutlinedButton(onClick = { workspace.runSmartRemoveSilences() }, enabled = !state.smartTask.busy, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("智能去气口")
        }
        OutlinedButton(onClick = { workspace.runSmartBeatDetect() }, enabled = !state.smartTask.busy, shape = KiyoriUiShapes.control) {
            Icon(Icons.Outlined.GraphicEq, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("音频卡点标记")
        }
    }

    if (audio == null) {
        Text(
            text = "可导入 MP3 / M4A / WAV 背景音乐或配音，或从主轨视频中「分离音频」进行独立混音。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = "音轨：${audio.displayName}",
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

    LabeledSlider(
        label = "音轨音量",
        valueText = "${(audio.volume * 100).roundToInt()}%",
        value = audio.volume,
        range = 0f..2f,
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(volume = v, muted = v < 0.01f) } },
    )
    LabeledSlider(
        label = "音频淡入",
        valueText = "${"%.1f".format(audio.fadeInMs / 1000f)}s",
        value = audio.fadeInMs.toFloat(),
        range = 0f..4000f,
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(fadeInMs = v.toLong()) } },
    )
    LabeledSlider(
        label = "音频淡出",
        valueText = "${"%.1f".format(audio.fadeOutMs / 1000f)}s",
        value = audio.fadeOutMs.toFloat(),
        range = 0f..4000f,
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(fadeOutMs = v.toLong()) } },
    )
    LabeledSlider(
        label = "时间轴起始偏移",
        valueText = formatTimecodeMs(audio.timelineStartMs),
        value = audio.timelineStartMs.toFloat(),
        range = 0f..maxOf(project.totalDurationMs.toFloat(), 10_000f),
        onValueChange = { v -> workspace.updateAudioClip(audio.id, recordUndo = false) { it.copy(timelineStartMs = v.toLong()) } },
    )

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("人声增强降噪", style = MaterialTheme.typography.labelMedium)
            Switch(
                checked = audio.voiceEnhance,
                onCheckedChange = { checked -> workspace.updateAudioClip(audio.id, summary = "切换人声增强") { it.copy(voiceEnhance = checked) } },
            )
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("响度均衡", style = MaterialTheme.typography.labelMedium)
            Switch(
                checked = audio.loudnessNormalize,
                onCheckedChange = { checked -> workspace.updateAudioClip(audio.id, summary = "切换响度标准化") { it.copy(loudnessNormalize = checked) } },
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
            Text("语音自动识别字幕")
        }
        OutlinedButton(onClick = onOpenImportSrtDialog, shape = KiyoriUiShapes.control) {
            Text("导入 SRT")
        }
    }

    if (textItem == null) {
        Text(
            text = "支持中文与 Emoji 花字、标题及 SRT 字幕。添加后可直接在上方预览画面上拖动位置。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KiyoriCompactTextField(
            value = textItem.text,
            onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(text = v) } },
            label = { Text("当前文本内容") },
            modifier = Modifier.weight(1f),
            maxLines = 2,
        )
        IconButton(onClick = { workspace.deleteTextOverlay(textItem.id) }) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除文字", tint = MaterialTheme.colorScheme.error)
        }
    }

    Text("风格预设", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextStylePreset.entries.forEach { preset ->
            FilterChip(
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
                label = { Text(preset.label) },
            )
        }
    }

    Text("入场动效", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextAnimation.entries.forEach { anim ->
            FilterChip(
                selected = textItem.animation == anim,
                onClick = { workspace.updateTextOverlay(textItem.id, summary = "设置文字动效「${anim.label}」") { it.copy(animation = anim) } },
                label = { Text(anim.label) },
            )
        }
    }

    LabeledSlider(
        label = "字号",
        valueText = "${textItem.fontSizeSp.roundToInt()} sp",
        value = textItem.fontSizeSp,
        range = 18f..88f,
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(fontSizeSp = v) } },
    )
    val maxTimeline = maxOf(project.totalDurationMs, textItem.timelineEndMs + 2_000L, 5_000L).toFloat()
    LabeledSlider(
        label = "开始时间",
        valueText = formatTimecodeMs(textItem.timelineStartMs),
        value = textItem.timelineStartMs.toFloat(),
        range = 0f..(textItem.timelineEndMs - 250L).coerceAtLeast(100L).toFloat(),
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(timelineStartMs = v.toLong()) } },
    )
    LabeledSlider(
        label = "结束时间",
        valueText = formatTimecodeMs(textItem.timelineEndMs),
        value = textItem.timelineEndMs.toFloat(),
        range = (textItem.timelineStartMs + 250L).toFloat()..maxTimeline,
        onValueChange = { v -> workspace.updateTextOverlay(textItem.id, recordUndo = false) { it.copy(timelineEndMs = v.toLong()) } },
    )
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
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
            val swatchColor = when (preset) {
                FilterPreset.NONE -> MaterialTheme.colorScheme.surfaceContainerHighest
                FilterPreset.CINEMATIC -> Color(0xFF28586B)
                FilterPreset.WARM_SUNSET -> Color(0xFFD97736)
                FilterPreset.COOL_CYBER -> Color(0xFF2563EB)
                FilterPreset.VINTAGE_FILM -> Color(0xFF8C6D46)
                FilterPreset.BW_NOIR -> Color(0xFF2E2E34)
                FilterPreset.FRESH_VLOG -> Color(0xFF34A88B)
                FilterPreset.VIVID_HDR -> Color(0xFFE07A22)
                FilterPreset.JAPANESE_SOFT -> Color(0xFF7FA6C4)
                FilterPreset.MOODY_DARK -> Color(0xFF1F2A38)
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
                    modifier = Modifier.padding(8.dp).width(68.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .clip(KiyoriUiShapes.extraSmall)
                            .background(swatchColor),
                    )
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (clip.filterPreset != FilterPreset.NONE) {
        LabeledSlider(
            label = "滤镜强度",
            valueText = "${(clip.filterIntensity * 100).roundToInt()}%",
            value = clip.filterIntensity,
            range = 0f..1f,
            onValueChange = { v -> workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(filterIntensity = v) } },
        )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("专业八通道调色", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { workspace.applyColorToAllClips(clip.colorGrade) }) { Text("调色应用全部") }
    }

    val g = clip.colorGrade
    LabeledSlider("亮度", "${(g.brightness * 100).roundToInt()}", g.brightness, -0.45f..0.45f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(brightness = v).clamped()) }
    }
    LabeledSlider("对比度", "${(g.contrast * 100).roundToInt()}%", g.contrast, 0.3f..2.0f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(contrast = v).clamped()) }
    }
    LabeledSlider("饱和度", "${(g.saturation * 100).roundToInt()}%", g.saturation, 0f..2.4f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(saturation = v).clamped()) }
    }
    LabeledSlider("曝光", "${(g.exposure * 100).roundToInt()}", g.exposure, -0.45f..0.45f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(exposure = v).clamped()) }
    }
    LabeledSlider("色温（冷↔暖）", "${(g.temperature * 100).roundToInt()}", g.temperature, -1f..1f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(temperature = v).clamped()) }
    }
    LabeledSlider("暗角", "${(g.vignette * 100).roundToInt()}%", g.vignette, 0f..1f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(vignette = v).clamped()) }
    }
    LabeledSlider("锐化", "${(g.sharpen * 100).roundToInt()}%", g.sharpen, 0f..1f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(sharpen = v).clamped()) }
    }
    LabeledSlider("高斯模糊", "${(g.blur * 100).roundToInt()}%", g.blur, 0f..1f) { v ->
        workspace.updateVideoClip(clip.id, recordUndo = false) { it.copy(colorGrade = it.colorGrade.copy(blur = v).clamped()) }
    }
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

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("切点转场：${targetClip.displayName} → 下一段", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = { workspace.applyTransitionToAllClips(targetClip.transitionOut, targetClip.transitionDurationMs) }) {
            Text("应用所有切点")
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ClipTransition.entries.forEach { trans ->
            FilterChip(
                selected = targetClip.transitionOut == trans,
                onClick = {
                    workspace.updateVideoClip(targetClip.id, summary = "设置转场「${trans.label}」") {
                        it.copy(transitionOut = trans)
                    }
                },
                label = { Text(trans.label) },
            )
        }
    }

    if (targetClip.transitionOut != ClipTransition.NONE) {
        LabeledSlider(
            label = "转场时长",
            valueText = "${"%.2f".format(targetClip.transitionDurationMs / 1000f)} 秒",
            value = targetClip.transitionDurationMs.toFloat(),
            range = 200f..1800f,
            onValueChange = { v ->
                workspace.updateVideoClip(targetClip.id, recordUndo = false) { it.copy(transitionDurationMs = v.toLong()) }
            },
        )
    }
}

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
        Text("导入后可直接在预览画面上拖拽位置，并在此精调大小与透明度。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("画中画：${overlay.displayName}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = { workspace.deleteOverlayClip(overlay.id) }) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除画中画", tint = MaterialTheme.colorScheme.error)
        }
    }

    LabeledSlider("画面宽度比例", "${(overlay.widthFraction * 100).roundToInt()}%", overlay.widthFraction, 0.12f..0.95f) { v ->
        workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(widthFraction = v) }
    }
    LabeledSlider("不透明度", "${(overlay.opacity * 100).roundToInt()}%", overlay.opacity, 0.1f..1f) { v ->
        workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(opacity = v) }
    }
    LabeledSlider("出现时间", formatTimecodeMs(overlay.timelineStartMs), overlay.timelineStartMs.toFloat(), 0f..maxOf(project.totalDurationMs.toFloat(), 5_000f)) { v ->
        workspace.updateOverlayClip(overlay.id, recordUndo = false) { it.copy(timelineStartMs = v.toLong()) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CanvasInspector(
    state: MediaStudioState,
    workspace: MediaStudioWorkspace,
) {
    val project = state.activeProject
    Text("画幅比例", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CanvasAspectRatio.entries.forEach { aspect ->
            FilterChip(
                selected = project.canvasAspect == aspect,
                onClick = { workspace.updateCanvas(aspect = aspect) },
                label = { Text(aspect.label) },
            )
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text("背景高斯模糊填充", style = MaterialTheme.typography.labelLarge)
            Text("横竖屏转换时自动用柔化背景填满黑边", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = project.canvasBlurBackground,
            onCheckedChange = { workspace.updateCanvas(blurBackground = it) },
        )
    }

    Text("背景画布底色", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(0xFF0B0C10L, 0xFF1E293BL, 0xFFFFFFFFL, 0xFFF5EFE6L, 0xFF1B3B2BL, 0xFF3B1B29L).forEach { argb ->
            val selected = project.canvasBackgroundColor == argb && !project.canvasBlurBackground
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(KiyoriUiShapes.pill)
                    .background(Color(argb))
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = KiyoriUiShapes.pill,
                    )
                    .clickable { workspace.updateCanvas(backgroundColor = argb, blurBackground = false) },
            )
        }
    }

    Text("工程默认规格", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ExportResolution.entries.forEach { res ->
            FilterChip(
                selected = project.resolution == res,
                onClick = { workspace.updateCanvas(resolution = res) },
                label = { Text(res.label) },
            )
        }
        listOf(24, 30, 60).forEach { fps ->
            FilterChip(
                selected = project.fps == fps,
                onClick = { workspace.updateCanvas(fps = fps) },
                label = { Text("${fps}fps") },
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
                    Text(state.smartTask.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    TextButton(onClick = workspace::cancelSmartTask) { Text("停止") }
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
                IconButton(onClick = workspace::clearSmartTaskNotice, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, null, modifier = Modifier.size(14.dp))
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
                IconButton(onClick = workspace::clearSmartTaskNotice, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, null, modifier = Modifier.size(14.dp))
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
            placeholder = { Text("告诉 AI 你想怎么剪，如：电影青橙滤镜+片头标题+淡入转场") },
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
        text = "人机协同时间线记录（AI 对话中也可调用 media_studio 工具同步操作本工程）",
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
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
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

    val templates = listOf(
        CommandTemplate(stringResource(R.string.ffmpeg_video_conversion), stringResource(R.string.ffmpeg_video_conversion_desc), nonOverwritingMediaCommand("-i input.mp4 -c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -c:a aac output.mp4")),
        CommandTemplate(stringResource(R.string.ffmpeg_video_compression), stringResource(R.string.ffmpeg_video_compression_desc), nonOverwritingMediaCommand("-i input.mp4 -vf scale=1280:-2 -c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -b:v 2M -c:a aac -b:a 128k output.mp4")),
        CommandTemplate(stringResource(R.string.ffmpeg_video_trim), stringResource(R.string.ffmpeg_video_trim_desc), nonOverwritingMediaCommand("-ss 00:00:30 -i input.mp4 -t 00:00:10 -c copy output.mp4")),
        CommandTemplate(stringResource(R.string.ffmpeg_extract_audio), stringResource(R.string.ffmpeg_extract_audio_desc), nonOverwritingMediaCommand("-i input.mp4 -vn -c:a aac output.m4a")),
        CommandTemplate(stringResource(R.string.ffmpeg_create_gif), stringResource(R.string.ffmpeg_create_gif_desc), nonOverwritingMediaCommand("-i input.mp4 -vf \"fps=10,scale=320:-1:flags=lanczos\" output.gif")),
    )

    Text("快速单文件命令生成", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MediaOperation.entries.forEach { item ->
            FilterChip(
                selected = operation == item,
                enabled = !state.busy,
                onClick = { operation = item; builderError = null; refreshSuggestedOutput() },
                label = { Text(item.title) },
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
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueText, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.height(34.dp),
        )
    }
}
