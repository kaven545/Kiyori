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
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.ui.components.LocalIsCurrentScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val current = LocalIsCurrentScreen.current
    var picking by rememberSaveable { mutableStateOf(false) }
    var deleting by androidx.compose.runtime.remember { mutableStateOf(false) }
    val state by SherpaSttModels.state.collectAsState()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { SherpaSttModels.refreshStatus(context) }
    }

    val offlineImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val requested = picking
        picking = false
        if (requested && current && uris.isNotEmpty() && !state.isBusy && !state.isReady) {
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

    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(
        shape = KiyoriUiShapes.card,
        color = if (state.phase == SherpaSttModelPhase.NOT_INSTALLED || state.isBusy) mist.cardFill else containerColor,
        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, borderColor),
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
                        text = stringResource(R.string.ki_sherpa_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.ki_sherpa_summary, formatMiB(state.totalBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KiyoriStatusBadge(
                    label = stringResource(when (state.phase) {
                        SherpaSttModelPhase.READY -> R.string.ki_sherpa_ready
                        SherpaSttModelPhase.DOWNLOADING -> R.string.ki_sherpa_download
                        SherpaSttModelPhase.VERIFYING -> R.string.ki_sherpa_verify
                        SherpaSttModelPhase.IMPORTING -> R.string.ki_sherpa_import
                        SherpaSttModelPhase.ERROR -> R.string.ki_sherpa_error
                        SherpaSttModelPhase.NOT_INSTALLED -> R.string.ki_sherpa_absent
                    }),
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
                            text = when (state.phase) {
                                SherpaSttModelPhase.VERIFYING -> stringResource(R.string.ki_sherpa_checking)
                                SherpaSttModelPhase.IMPORTING -> stringResource(R.string.ki_sherpa_importing)
                                else -> stringResource(
                                    R.string.ki_sherpa_progress,
                                    formatMiB(state.downloadedBytes),
                                    formatMiB(state.totalBytes),
                                )
                            } + state.currentFileName?.let { " · $it" }.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { SherpaSttModels.cancelActiveTask(context) }) {
                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(android.R.string.cancel))
                        }
                    }
                }
            } else if (!state.isReady) {
                if (state.errorMessage != null) {
                    Text(
                        text = stringResource(R.string.ki_sherpa_retry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SherpaSttModelSource.entries.forEach { source ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = stringResource(if (source == SherpaSttModelSource.HF_MIRROR) R.string.ki_sherpa_mirror else R.string.ki_sherpa_official),
                            selected = state.selectedSource == source,
                            onClick = { SherpaSttModels.selectSource(source) },
                            enabled = enabled && !picking,
                            compact = true,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { SherpaSttModels.startDownload(context, state.selectedSource) },
                        enabled = enabled && !picking,
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.resumableBytes > 0L) {
                                stringResource(R.string.ki_sherpa_resume, formatMiB(state.resumableBytes))
                            } else {
                                stringResource(R.string.ki_sherpa_start, formatMiB(state.totalBytes))
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (!picking) {
                                picking = true
                                try {
                                    offlineImportLauncher.launch(arrayOf("*/*"))
                                } catch (_: Exception) {
                                    picking = false
                                    onFeedback?.invoke(context.getString(R.string.ki_sherpa_picker_error))
                                }
                            }
                        },
                        enabled = enabled && !picking,
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ki_sherpa_pick))
                    }
                }
                Text(
                    stringResource(R.string.ki_sherpa_hint, SherpaSttModels.FILES.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (allowDelete) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = enabled && !deleting && state.inUseCount == 0,
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(if (state.inUseCount > 0) R.string.ki_sherpa_in_use else R.string.ki_sherpa_delete))
                    }
                }
            }
        }
    }

    LaunchedEffect(state.isReady, state.inUseCount, allowDelete) {
        if (!state.isReady || state.inUseCount != 0 || !allowDelete) confirmDelete = false
    }
    if (confirmDelete && state.isReady && allowDelete && state.inUseCount == 0) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.ki_sherpa_delete),
            message = stringResource(R.string.ki_sherpa_delete_detail, formatMiB(state.totalBytes)),
            confirmText = stringResource(R.string.ki_voice_delete),
            destructive = true,
            busy = deleting || !enabled,
            onConfirm = {
                if (!deleting && enabled) {
                    confirmDelete = false
                    deleting = true
                    scope.launch {
                        try {
                            val result = SherpaSttModels.deleteInstalledModel(context)
                            val message = if (result.isSuccess) R.string.ki_sherpa_deleted else R.string.ki_sherpa_failed
                            onFeedback?.invoke(context.getString(message))
                        } finally {
                            deleting = false
                        }
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

private fun formatMiB(bytes: Long): String =
    String.format(Locale.US, "%.1f MiB", bytes.toDouble() / (1024.0 * 1024.0))
