package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.content.ClipData
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportFormat
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportPhase
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportProgressState
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportResolution
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportSettings
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaRenderPlan
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriSwitch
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
    val reducedMotion = rememberKiyoriReducedMotion()
    var showLog by remember { mutableStateOf(false) }

    val effectiveSpec = remember(project, settings) {
        MediaRenderPlan.resolveEffectiveExportSpec(project, settings)
    }

    val headerIcon = when (exportState.phase) {
        ExportPhase.COMPLETED -> Icons.Outlined.CheckCircle
        ExportPhase.FAILED -> Icons.Outlined.ErrorOutline
        else -> Icons.Outlined.MovieCreation
    }
    val headerTone = when (exportState.phase) {
        ExportPhase.COMPLETED -> KiyoriSemanticTone.GREEN
        ExportPhase.FAILED -> KiyoriSemanticTone.RED
        else -> KiyoriSemanticTone.BLUE
    }
    val headerTitle = when (exportState.phase) {
        ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING -> "正在渲染导出"
        ExportPhase.CANCELLING -> "正在安全取消渲染"
        ExportPhase.COMPLETED -> "导出完成"
        ExportPhase.FAILED -> "导出失败"
        ExportPhase.CANCELLED -> "导出已取消"
        ExportPhase.IDLE -> "导出作品"
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !exportState.active },
        gesturesEnabled = !exportState.active,
        partialVisibleFraction = 0.72f,
    ) { dismissDrawer ->
        // 1. 浏览器同款固定语义标题栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = headerIcon,
                tone = headerTone,
                toneIsAuthoritative = true,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 19.dp,
                shape = KiyoriUiShapes.control,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = effectiveSpec.summaryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                enabled = !exportState.active,
                onClick = { dismissDrawer() },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭导出抽屉")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // 2. 舒展独立滚动配置 / 进度 / 结果正文
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (exportState.phase) {
                ExportPhase.IDLE, ExportPhase.CANCELLED -> {
                    KiyoriGlassCard(
                        tier = KiyoriSurfaceTier.CARD,
                        cornerRadius = 16.dp,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = effectiveSpec.summaryLine,
                                style = MaterialTheme.typography.titleSmall,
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

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("导出格式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExportFormat.entries.forEach { fmt ->
                                KiyoriCapsuleChip(
                                    label = fmt.label,
                                    selected = settings.format == fmt,
                                    onClick = { onUpdateSettings { it.copy(format = fmt) } },
                                    compact = true,
                                )
                            }
                        }
                    }

                    if (!settings.format.audioOnly && settings.format != ExportFormat.GIF) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("快捷画质档位", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                KiyoriCapsuleChip(
                                    label = "轻快分享 (720P)",
                                    selected = settings.resolution == ExportResolution.P720 && settings.fps == 30 && settings.videoBitrateMbps <= 4,
                                    onClick = { onUpdateSettings { it.copy(resolution = ExportResolution.P720, fps = 30, videoBitrateMbps = 4) } },
                                    compact = true,
                                )
                                KiyoriCapsuleChip(
                                    label = "高清推荐 (1080P)",
                                    selected = settings.resolution == ExportResolution.P1080 && settings.fps == 30 && settings.videoBitrateMbps in 6..10,
                                    onClick = { onUpdateSettings { it.copy(resolution = ExportResolution.P1080, fps = 30, videoBitrateMbps = 8) } },
                                    compact = true,
                                )
                                KiyoriCapsuleChip(
                                    label = "丝滑高帧 (60fps)",
                                    selected = settings.resolution == ExportResolution.P1080 && settings.fps == 60 && settings.videoBitrateMbps >= 12,
                                    onClick = { onUpdateSettings { it.copy(resolution = ExportResolution.P1080, fps = 60, videoBitrateMbps = 14) } },
                                    compact = true,
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("清晰度", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ExportResolution.entries.forEach { res ->
                                    KiyoriCapsuleChip(
                                        label = res.label,
                                        selected = settings.resolution == res,
                                        onClick = {
                                            onUpdateSettings {
                                                it.copy(resolution = res, videoBitrateMbps = res.defaultBitrateMbps)
                                            }
                                        },
                                        compact = true,
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("帧率 (FPS)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(24, 30, 50, 60).forEach { fps ->
                                    KiyoriCapsuleChip(
                                        label = "${fps}fps",
                                        selected = settings.fps == fps,
                                        onClick = { onUpdateSettings { it.copy(fps = fps) } },
                                        compact = true,
                                    )
                                }
                            }
                        }

                        KiyoriGlassCard(
                            tier = KiyoriSurfaceTier.CARD,
                            cornerRadius = 16.dp,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("视频码率", style = MaterialTheme.typography.labelLarge)
                                    Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
                                        Text(
                                            "${settings.videoBitrateMbps} Mbps",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                KiyoriSlider(
                                    value = settings.videoBitrateMbps.toFloat(),
                                    onValueChange = { v -> onUpdateSettings { it.copy(videoBitrateMbps = v.roundToInt()) } },
                                    valueRange = 2f..24f,
                                )
                            }
                        }
                    }

                    if (settings.format == ExportFormat.MP4 || settings.format == ExportFormat.MOV || settings.format == ExportFormat.M4A || settings.format == ExportFormat.MP3) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("音频码率", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(128, 192, 256, 320).forEach { kbps ->
                                    KiyoriCapsuleChip(
                                        label = "${kbps}k",
                                        selected = settings.audioBitrateKbps == kbps,
                                        onClick = { onUpdateSettings { it.copy(audioBitrateKbps = kbps) } },
                                        compact = true,
                                    )
                                }
                            }
                        }
                    }

                    KiyoriGlassCard(
                        tier = KiyoriSurfaceTier.CARD,
                        cornerRadius = 16.dp,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    ) {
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
                            KiyoriSwitch(
                                checked = settings.exportToPublicDownloads,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(exportToPublicDownloads = checked) } },
                            )
                        }
                    }

                    KiyoriCompactTextField(
                        value = settings.outputFileName,
                        onValueChange = { v -> onUpdateSettings { it.copy(outputFileName = v) } },
                        label = { Text("自定义文件名（可选）") },
                        placeholder = { Text(project.name) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING, ExportPhase.CANCELLING -> {
                    val animatedProgress by animateFloatAsState(
                        targetValue = exportState.progress.coerceIn(0f, 1f),
                        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                        label = "export_progress",
                    )
                    val etaText = remember(exportState.progress, exportState.elapsedMs) {
                        val p = exportState.progress
                        if (p in 0.08f..0.95f && exportState.elapsedMs >= 800L) {
                            val remainingMs = ((exportState.elapsedMs.toDouble() * (1.0 - p)) / p).toLong().coerceAtLeast(1_000L)
                            "预计剩余 ${formatTimecodeMs(remainingMs, includeTenths = false)}"
                        } else null
                    }
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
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
                    }
                }

                ExportPhase.COMPLETED -> {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "大小：${"%.2f".format(exportState.outputSizeBytes / (1024.0 * 1024.0))} MB · 用时 ${"%.1f".format(exportState.elapsedMs / 1000.0)} 秒",
                                style = MaterialTheme.typography.titleSmall,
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { onSaveAsSaf(outPath, settings.format) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.SaveAlt, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("另存为")
                            }
                            FilledTonalButton(
                                onClick = { onShareFile(outPath, settings.format.mimeType) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Share, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("分享")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("MediaStudioExport", outPath)))
                                }
                            },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("复制文件路径")
                        }
                    }

                    if (exportState.logTail.isNotBlank()) {
                        TextButton(
                            onClick = { showLog = !showLog },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(if (showLog) "隐藏渲染日志" else "查看渲染日志")
                        }
                        if (showLog) {
                            ToolboxTextOutput(exportState.logTail)
                        }
                    }
                }

                ExportPhase.FAILED -> {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = exportState.errorMessage ?: "未知错误",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // 3. 固定底部主操作栏（始终停驻在抽屉底部可触达）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (exportState.phase) {
                ExportPhase.IDLE, ExportPhase.CANCELLED -> {
                    OutlinedButton(
                        onClick = { dismissDrawer() },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(0.38f).heightIn(min = 48.dp),
                    ) { Text("关闭") }
                    Button(
                        onClick = onStartExport,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(0.62f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.MovieCreation, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("开始导出")
                    }
                }
                ExportPhase.PREPARING, ExportPhase.RENDERING, ExportPhase.FINALIZING -> {
                    OutlinedButton(
                        onClick = onCancelExport,
                        shape = KiyoriUiShapes.control,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("取消渲染") }
                    Button(
                        onClick = {},
                        enabled = false,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("处理中…")
                    }
                }
                ExportPhase.CANCELLING -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在安全取消…")
                    }
                }
                ExportPhase.COMPLETED, ExportPhase.FAILED -> {
                    OutlinedButton(
                        onClick = onResetExport,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("重新配置") }
                    Button(
                        onClick = {
                            onResetExport()
                            dismissDrawer()
                        },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("完成") }
                }
            }
        }
    }
}
