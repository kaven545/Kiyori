package com.kiyori.ui.speech

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.api.speech.SherpaSttModelPhase
import com.kiyori.runtime.api.speech.SherpaSttModelSource
import com.kiyori.runtime.api.speech.SherpaSttModels
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStatusBadge
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 本地 Sherpa NCNN 语音模型按需交付管理卡片：
 * - 工作台与设置页共用同一状态所有者 [SherpaSttModels]，支持显式镜像选择、断点续传、离线包导入与空间释放。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SherpaSttModelCard(
    allowDelete: Boolean,
    enabled: Boolean = true,
    onFeedback: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by SherpaSttModels.state.collectAsState()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(context) {
        SherpaSttModels.refreshStatus(context)
    }

    val offlineImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            SherpaSttModels.startOfflineImport(context, uris)
        }
    }

    val containerColor = when (state.phase) {
        SherpaSttModelPhase.READY -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
        SherpaSttModelPhase.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = when (state.phase) {
        SherpaSttModelPhase.READY -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        SherpaSttModelPhase.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Surface(
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = when (state.phase) {
                        SherpaSttModelPhase.READY -> Icons.Outlined.CheckCircle
                        SherpaSttModelPhase.ERROR -> Icons.Outlined.ErrorOutline
                        else -> Icons.Outlined.Memory
                    },
                    contentDescription = null,
                    tint = when (state.phase) {
                        SherpaSttModelPhase.READY -> MaterialTheme.colorScheme.primary
                        SherpaSttModelPhase.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = SherpaSttModels.MODEL_DISPLAY_NAME,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "约 ${formatMiB(state.totalBytes)} · 全离线中英文识别 · 按需下载以减小安装包体积",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KiyoriStatusBadge(
                    label = when (state.phase) {
                        SherpaSttModelPhase.READY -> "已就绪"
                        SherpaSttModelPhase.DOWNLOADING -> "下载中"
                        SherpaSttModelPhase.VERIFYING -> "校验中"
                        SherpaSttModelPhase.IMPORTING -> "导入中"
                        SherpaSttModelPhase.ERROR -> "待重试"
                        SherpaSttModelPhase.NOT_INSTALLED -> "未下载"
                    },
                    containerColor = when (state.phase) {
                        SherpaSttModelPhase.READY -> MaterialTheme.colorScheme.primaryContainer
                        SherpaSttModelPhase.ERROR -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = when (state.phase) {
                        SherpaSttModelPhase.READY -> MaterialTheme.colorScheme.onPrimaryContainer
                        SherpaSttModelPhase.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (state.isBusy) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { state.progressFraction },
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = buildString {
                                append(
                                    when (state.phase) {
                                        SherpaSttModelPhase.VERIFYING -> "正在校验 SHA-256"
                                        SherpaSttModelPhase.IMPORTING -> "正在校验并导入"
                                        else -> "已下载 ${formatMiB(state.downloadedBytes)} / ${formatMiB(state.totalBytes)}"
                                    },
                                )
                                state.currentFileName?.let { append(" · ").append(it) }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { SherpaSttModels.cancelActiveTask(context) }) {
                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("取消")
                        }
                    }
                }
            } else if (!state.isReady) {
                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SherpaSttModelSource.entries.forEach { source ->
                        FilterChip(
                            selected = state.selectedSource == source,
                            onClick = { SherpaSttModels.selectSource(source) },
                            enabled = enabled,
                            label = { Text(source.displayName, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { SherpaSttModels.startDownload(context, state.selectedSource) },
                        enabled = enabled,
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.resumableBytes > 0L) {
                                "继续下载（已存 ${formatMiB(state.resumableBytes)}）"
                            } else {
                                "下载离线模型（${formatMiB(state.totalBytes)}）"
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = { offlineImportLauncher.launch(arrayOf("*/*")) },
                        enabled = enabled,
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导入离线包")
                    }
                }
            } else if (allowDelete) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = enabled && state.inUseCount == 0,
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.inUseCount > 0) "语音识别使用中" else "删除模型释放空间")
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        KiyoriConfirmDialog(
            title = "删除本地语音模型",
            message = "删除后将释放约 ${formatMiB(state.totalBytes)} 存储空间，下次使用本地 Sherpa NCNN 语音转文字前可随时重新下载或导入。",
            confirmText = "确认删除",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    val result = SherpaSttModels.deleteInstalledModel(context)
                    result.onSuccess { onFeedback?.invoke("已删除本地语音模型") }
                        .onFailure { onFeedback?.invoke(it.message ?: "删除本地语音模型失败") }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

private fun formatMiB(bytes: Long): String =
    String.format(Locale.US, "%.1f MiB", bytes.toDouble() / (1024.0 * 1024.0))
