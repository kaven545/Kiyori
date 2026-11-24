package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.content.ClipData
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportFormat
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportPhase
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportProgressState
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportResolution
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportSettings
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaRenderPlan
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.ToolboxTextOutput
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioExportDialog(
    project: MediaProject,
    settings: ExportSettings,
    exportState: ExportProgressState,
    onUpdateSettings: ((ExportSettings) -> ExportSettings) -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onResetExport: () -> Unit,
    onSaveAsSaf: (outputPath: String, format: ExportFormat) -> Unit,
    onShareFile: (outputPath: String, mimeType: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showLog by remember { mutableStateOf(false) }

    // Consume single authoritative EffectiveExportSpec shared with MediaProjectCompiler (fixes F26!)
    val effectiveSpec = remember(project, settings) {
        MediaRenderPlan.resolveEffectiveExportSpec(project, settings)
    }

    KiyoriAlertDialog(
        onDismissRequest = { if (!exportState.active) onDismiss() },
        properties = DialogProperties(dismissOnClickOutside = !exportState.active, dismissOnBackPress = !exportState.active),
        icon = {
            Icon(
                imageVector = when (exportState.phase) {
                    ExportPhase.COMPLETED -> Icons.Outlined.CheckCircle
                    ExportPhase.FAILED -> Icons.Outlined.ErrorOutline
                    else -> Icons.Outlined.MovieCreation
                },
                contentDescription = null,
            )
        },
        title = {
            Text(
                when (exportState.phase) {
                    ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING -> "正在渲染导出"
                    ExportPhase.CANCELLING -> "正在安全取消渲染"
                    ExportPhase.COMPLETED -> "导出完成"
                    ExportPhase.FAILED -> "导出失败"
                    ExportPhase.CANCELLED -> "导出已取消"
                    ExportPhase.IDLE -> "导出作品"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (exportState.phase) {
                    ExportPhase.IDLE, ExportPhase.CANCELLED -> {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = effectiveSpec.summaryLine,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "视频：${effectiveSpec.videoCodecLabel} · 音频：${effectiveSpec.audioCodecLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "预估体积约 ${"%.2f".format(effectiveSpec.estimatedSizeMb)} MB · 工程版本 rev #${project.revision}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }

                        Text("导出格式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ExportFormat.entries.forEach { fmt ->
                                FilterChip(
                                    selected = settings.format == fmt,
                                    onClick = { onUpdateSettings { it.copy(format = fmt) } },
                                    label = { Text(fmt.label) },
                                )
                            }
                        }

                        if (!settings.format.audioOnly && settings.format != ExportFormat.GIF) {
                            Text("快捷画质档位", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = settings.resolution == ExportResolution.P720 && settings.fps == 30 && settings.videoBitrateMbps <= 4,
                                    onClick = { onUpdateSettings { it.copy(resolution = ExportResolution.P720, fps = 30, videoBitrateMbps = 4) } },
                                    label = { Text("轻快分享 (720P)") },
                                )
                                FilterChip(
                                    selected = settings.resolution == ExportResolution.P1080 && settings.fps == 30 && settings.videoBitrateMbps in 6..10,
                                    onClick = { onUpdateSettings { it.copy(resolution = ExportResolution.P1080, fps = 30, videoBitrateMbps = 8) } },
                                    label = { Text("高清推荐 (1080P)") },
                                )
                                FilterChip(
                                    selected = settings.resolution == ExportResolution.P1080 && settings.fps == 60 && settings.videoBitrateMbps >= 12,
                                    onClick = { onUpdateSettings { it.copy(resolution = ExportResolution.P1080, fps = 60, videoBitrateMbps = 14) } },
                                    label = { Text("丝滑高帧 (60fps)") },
                                )
                            }

                            Text("清晰度", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ExportResolution.entries.forEach { res ->
                                    FilterChip(
                                        selected = settings.resolution == res,
                                        onClick = {
                                            onUpdateSettings {
                                                it.copy(resolution = res, videoBitrateMbps = res.defaultBitrateMbps)
                                            }
                                        },
                                        label = { Text(res.label) },
                                    )
                                }
                            }

                            Text("帧率 (FPS)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(24, 30, 50, 60).forEach { fps ->
                                    FilterChip(
                                        selected = settings.fps == fps,
                                        onClick = { onUpdateSettings { it.copy(fps = fps) } },
                                        label = { Text("${fps}fps") },
                                    )
                                }
                            }

                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("视频码率", style = MaterialTheme.typography.labelLarge)
                                    Text("${settings.videoBitrateMbps} Mbps", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                                }
                                Slider(
                                    value = settings.videoBitrateMbps.toFloat(),
                                    onValueChange = { v -> onUpdateSettings { it.copy(videoBitrateMbps = v.roundToInt()) } },
                                    valueRange = 2f..24f,
                                )
                            }
                        }

                        if (settings.format == ExportFormat.MP4 || settings.format == ExportFormat.MOV || settings.format == ExportFormat.M4A || settings.format == ExportFormat.MP3) {
                            Text("音频码率", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(128, 192, 256, 320).forEach { kbps ->
                                    FilterChip(
                                        selected = settings.audioBitrateKbps == kbps,
                                        onClick = { onUpdateSettings { it.copy(audioBitrateKbps = kbps) } },
                                        label = { Text("${kbps}k") },
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("输出到公共下载目录", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = if (settings.exportToPublicDownloads) "Download/Kiyori/MediaStudio/" else "应用私有目录（完成后可另存/分享）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.exportToPublicDownloads,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(exportToPublicDownloads = checked) } },
                            )
                        }

                        KiyoriCompactTextField(
                            value = settings.outputFileName,
                            onValueChange = { v -> onUpdateSettings { it.copy(outputFileName = v) } },
                            label = { Text("自定义文件名（可选）") },
                            placeholder = { Text(project.name) },
                            singleLine = true,
                        )
                    }

                    ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING, ExportPhase.CANCELLING -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = exportState.progress.coerceIn(0f, 1f),
                            label = "export_progress",
                        )
                        val etaText = remember(exportState.progress, exportState.elapsedMs) {
                            val p = exportState.progress
                            if (p in 0.08f..0.95f && exportState.elapsedMs >= 800L) {
                                val remainingMs = ((exportState.elapsedMs.toDouble() * (1.0 - p)) / p).toLong().coerceAtLeast(1_000L)
                                "预计剩余 ${formatTimecodeMs(remainingMs, includeTenths = false)}"
                            } else null
                        }
                        Text(exportState.statusText, style = MaterialTheme.typography.bodyMedium)
                        if (exportState.phase == ExportPhase.CANCELLING) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp))
                        } else {
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier.fillMaxWidth().height(8.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${(animatedProgress * 100).roundToInt()}%",
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = buildString {
                                    if (exportState.fps > 0.1f) append("${"%.1f".format(exportState.fps)} fps · ")
                                    if (exportState.speed > 0.05f) append("${"%.2f".format(exportState.speed)}x · ")
                                    append("已用 ${formatTimecodeMs(exportState.elapsedMs, includeTenths = false)}")
                                    if (etaText != null) append(" · $etaText")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }

                    ExportPhase.COMPLETED -> {
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "大小：${"%.2f".format(exportState.outputSizeBytes / (1024.0 * 1024.0))} MB · 用时 ${"%.1f".format(exportState.elapsedMs / 1000.0)} 秒",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (!exportState.probeSummary.isNullOrBlank()) {
                                    Text(
                                        text = "成品校验：${exportState.probeSummary}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                Text(
                                    text = exportState.outputPath.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        exportState.outputPath?.let { outPath ->
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilledTonalButton(
                                    onClick = { onSaveAsSaf(outPath, settings.format) },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.SaveAlt, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("另存为")
                                }
                                FilledTonalButton(
                                    onClick = { onShareFile(outPath, settings.format.mimeType) },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.Share, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("分享")
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("MediaStudioExport", outPath)))
                                        }
                                    },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("复制路径")
                                }
                            }
                        }

                        if (exportState.logTail.isNotBlank()) {
                            TextButton(onClick = { showLog = !showLog }) {
                                Text(if (showLog) "隐藏渲染日志" else "查看渲染日志")
                            }
                            if (showLog) {
                                ToolboxTextOutput(exportState.logTail)
                            }
                        }
                    }

                    ExportPhase.FAILED -> {
                        Text(
                            text = exportState.errorMessage ?: "未知错误",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        dismissButton = {
            when (exportState.phase) {
                ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING -> {
                    KiyoriDialogDismissButton(text = "取消渲染", onClick = onCancelExport)
                }
                ExportPhase.CANCELLING -> {
                    KiyoriDialogDismissButton(text = "取消中...", onClick = {}, enabled = false)
                }
                ExportPhase.COMPLETED, ExportPhase.FAILED -> {
                    KiyoriDialogDismissButton(text = "重新配置", onClick = onResetExport)
                }
                else -> {
                    KiyoriDialogDismissButton(text = "关闭", onClick = onDismiss)
                }
            }
        },
        confirmButton = {
            when (exportState.phase) {
                ExportPhase.IDLE, ExportPhase.CANCELLED -> {
                    KiyoriDialogConfirmButton(text = "开始导出", onClick = onStartExport)
                }
                ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING, ExportPhase.CANCELLING -> {
                    KiyoriDialogConfirmButton(text = "处理中...", onClick = {}, enabled = false, busy = true)
                }
                ExportPhase.COMPLETED, ExportPhase.FAILED -> {
                    KiyoriDialogConfirmButton(text = "完成", onClick = { onResetExport(); onDismiss() })
                }
            }
        },
    )
}
