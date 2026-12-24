package com.kiyori.feature.files.components

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.capability.engines.EngineId
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.engine.ipc.SandboxBucketSummary
import com.kiyori.engine.ipc.SandboxFileEntry
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.integration.ai.engines.RuntimeSandboxOverview
import com.kiyori.integration.ai.engines.RuntimeSandboxStorageRepository
import com.kiyori.integration.ai.engines.SandboxFileExportReceipt
import com.kiyori.integration.ai.engines.SandboxStorageAvailability
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

private data class PendingSandboxCleanup(
    val engineId: EngineId,
    val title: String,
    val message: String,
    val bucketIds: Set<String>,
)

/**
 * Unified modal drawer for inspecting, rescuing (exporting to Android workspace), and safely
 * cleaning isolated Codex and Antigravity companion sandbox storage.
 */
@Composable
internal fun RuntimeSandboxStorageSheet(
    onDismiss: () -> Unit,
    onLocateExportedFile: ((savedAbsolutePath: String) -> Unit)? = null,
    initialEngine: EngineId = EngineId.ANTIGRAVITY,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { RuntimeSandboxStorageRepository(context) }

    var loading by remember { mutableStateOf(true) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var overviews by remember { mutableStateOf<List<RuntimeSandboxOverview>>(emptyList()) }
    var selectedEngine by remember { mutableStateOf(initialEngine) }
    var bannerText by remember { mutableStateOf<String?>(null) }
    var bannerError by remember { mutableStateOf(false) }
    var lastExport by remember { mutableStateOf<SandboxFileExportReceipt?>(null) }
    var pendingCleanup by remember { mutableStateOf<PendingSandboxCleanup?>(null) }
    var pendingSingleDelete by remember { mutableStateOf<Pair<EngineId, SandboxFileEntry>?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            overviews = repository.inspectAll()
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val selectedOverview = overviews.firstOrNull { it.engineId == selectedEngine }
        ?: overviews.firstOrNull()
    val totalBytesAll = overviews.sumOf { it.snapshot?.totalBytes ?: 0L }
    val cleanableBytesAll = overviews.sumOf { it.snapshot?.cleanableBytes ?: 0L }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.82f,
    ) { dismissDrawer ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CleaningServices,
                    contentDescription = null,
                    tint = KiyoriSemanticTone.CYAN.resolveColors().icon,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "运行时沙箱存储",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (loading) {
                            "正在扫描 Codex 与 Antigravity 配套沙箱…"
                        } else {
                            "共占用 ${Formatter.formatShortFileSize(context, totalBytesAll)} · 可安全清理 ${Formatter.formatShortFileSize(context, cleanableBytesAll)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(enabled = !loading && busyMessage == null, onClick = ::refresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                }
                IconButton(onClick = dismissDrawer) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
            }

            // Security guarantee strip
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = KiyoriSemanticTone.GREEN.resolveColors().icon,
                    )
                    Text(
                        text = "账号登录凭据与运行中会话受隔离保护，不会被清理或外泄。临时缓存满 24 小时、非活动沙箱产物满 7 天自动回收。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Runtime selector strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(EngineId.ANTIGRAVITY, EngineId.CODEX).forEach { engineId ->
                    val ov = overviews.firstOrNull { it.engineId == engineId }
                    val selected = selectedEngine == engineId
                    val tone = if (engineId == EngineId.CODEX) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.PURPLE
                    val toneColors = tone.resolveColors()
                    val label = if (engineId == EngineId.CODEX) "Codex" else "Antigravity"
                    val sizeText = ov?.snapshot?.let { Formatter.formatShortFileSize(context, it.totalBytes) }
                        ?: when (ov?.availability) {
                            SandboxStorageAvailability.NOT_INSTALLED -> "未安装"
                            SandboxStorageAvailability.UPGRADE_REQUIRED -> "需更新"
                            else -> "—"
                        }
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = if (selected) toneColors.container else MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) toneColors.icon.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clip(KiyoriUiShapes.control)
                            .clickable { selectedEngine = engineId },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(toneColors.icon),
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) toneColors.content else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = sizeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) toneColors.content else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Operation status banner
            if (busyMessage != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = busyMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            bannerText?.let { msg ->
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = if (bannerError) MaterialTheme.colorScheme.errorContainer else KiyoriSemanticTone.GREEN.resolveColors().container,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (bannerError) Icons.Outlined.Info else Icons.Outlined.DownloadDone,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (bannerError) MaterialTheme.colorScheme.onErrorContainer else KiyoriSemanticTone.GREEN.resolveColors().content,
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bannerError) MaterialTheme.colorScheme.onErrorContainer else KiyoriSemanticTone.GREEN.resolveColors().content,
                            modifier = Modifier.weight(1f),
                        )
                        val exportReceipt = lastExport
                        if (!bannerError && exportReceipt != null && onLocateExportedFile != null) {
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                onClick = {
                                    dismissDrawer()
                                    onLocateExportedFile(exportReceipt.savedPath)
                                },
                            ) {
                                Text("去定位")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Main scrollable body
            if (loading && overviews.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (selectedOverview == null || selectedOverview.snapshot == null) {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = when (selectedOverview?.availability) {
                                SandboxStorageAvailability.NOT_INSTALLED -> "配套组件未安装"
                                SandboxStorageAvailability.UPGRADE_REQUIRED -> "需要更新配套组件"
                                else -> "暂无法读取沙箱空间"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = selectedOverview?.statusDetail ?: "未能获取该运行时的沙箱存储信息。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                val snapshot = selectedOverview.snapshot
                val tempBucketIds = if (selectedOverview.engineId == EngineId.CODEX) {
                    setOf(SandboxStorageContract.BUCKET_CODEX_TEMP, SandboxStorageContract.BUCKET_CODEX_PROBE)
                } else {
                    setOf(SandboxStorageContract.BUCKET_AGY_TEMP)
                }
                val tempCleanableBytes = snapshot.buckets
                    .filter { it.bucketId in tempBucketIds && it.cleanable }
                    .sumOf { it.bytes }
                val bucketLabelMap = remember(snapshot.buckets) {
                    snapshot.buckets.associate { it.bucketId to it.label }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    // Action buttons row
                    item(key = "actions") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                enabled = busyMessage == null && tempCleanableBytes > 0L,
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                                onClick = {
                                    pendingCleanup = PendingSandboxCleanup(
                                        engineId = selectedOverview.engineId,
                                        title = "清理 ${selectedOverview.displayName} 临时缓存",
                                        message = "将清理临时运行缓存与探针缓存（约 ${Formatter.formatShortFileSize(context, tempCleanableBytes)}）。账号登录凭据和对话工作区文件不受影响。",
                                        bucketIds = tempBucketIds,
                                    )
                                },
                            ) {
                                Text("清理缓存", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                enabled = busyMessage == null && snapshot.cleanableBytes > 0L,
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                                onClick = {
                                    pendingCleanup = PendingSandboxCleanup(
                                        engineId = selectedOverview.engineId,
                                        title = "清空 ${selectedOverview.displayName} 非活动沙箱",
                                        message = "将删除全部非活动沙箱工作区、脑区产物与临时缓存（约 ${Formatter.formatShortFileSize(context, snapshot.cleanableBytes)}）。如需保留其中的报告或图片，请先点击下方「导出」保存到 Android 工作区。登录凭据和运行中会话不会被删除。",
                                        bucketIds = emptySet(),
                                    )
                                },
                            ) {
                                Text("清空非活动沙箱", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // Buckets section
                    item(key = "buckets_header") {
                        Text(
                            text = "存储分区明细",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(snapshot.buckets, key = { "bucket_${it.bucketId}" }) { bucket ->
                        SandboxBucketCard(bucket = bucket)
                    }

                    // Rescuable files section
                    item(key = "files_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "沙箱内可导出文件（${snapshot.files.size}${if (snapshot.truncatedFiles) "+" else ""}）",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "导出至 Android 工作区",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (snapshot.files.isEmpty()) {
                        item(key = "files_empty") {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "当前沙箱工作区很干净，没有滞留文件。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    } else {
                        items(snapshot.files, key = { "file_${it.bucketId}_${it.relativePath}" }) { file ->
                            SandboxFileCard(
                                entry = file,
                                bucketLabel = bucketLabelMap[file.bucketId] ?: file.bucketId,
                                enabled = busyMessage == null,
                                onExport = {
                                    scope.launch {
                                        busyMessage = "正在安全导出 ${file.displayName}…"
                                        bannerText = null
                                        lastExport = null
                                        val res = repository.exportFileToAndroidWorkspace(
                                            engineId = selectedOverview.engineId,
                                            bucketId = file.bucketId,
                                            relativePath = file.relativePath,
                                        )
                                        busyMessage = null
                                        res.onSuccess { receipt ->
                                            lastExport = receipt
                                            bannerError = false
                                            bannerText = "已导出至 Android 工作区：${receipt.displayName}（${Formatter.formatShortFileSize(context, receipt.sizeBytes)}）"
                                        }.onFailure { err ->
                                            bannerError = true
                                            bannerText = "导出失败：${err.message ?: "无法读取沙箱文件"}"
                                        }
                                    }
                                },
                                onDelete = {
                                    pendingSingleDelete = selectedOverview.engineId to file
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingCleanup?.let { req ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingCleanup = null },
            title = { Text(req.title) },
            text = { Text(req.message, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "确认清理",
                    onClick = {
                        pendingCleanup = null
                        scope.launch {
                            busyMessage = "正在清理沙箱存储…"
                            bannerText = null
                            lastExport = null
                            val res = repository.cleanup(
                                engineId = req.engineId,
                                bucketIds = req.bucketIds,
                                olderThanMs = 0L,
                            )
                            busyMessage = null
                            res.onSuccess { clean ->
                                bannerError = !clean.accepted
                                bannerText = if (clean.accepted) {
                                    buildString {
                                        append("已清理 ${clean.deletedFiles} 个文件，释放 ${Formatter.formatShortFileSize(context, clean.freedBytes)}")
                                        if (clean.skippedInUseFiles > 0) {
                                            append("（已保护 ${clean.skippedInUseFiles} 个运行中会话文件）")
                                        }
                                    }
                                } else {
                                    "清理未完成：${clean.errorCode ?: "未知错误"}"
                                }
                            }.onFailure { err ->
                                bannerError = true
                                bannerText = "清理失败：${err.message ?: "无法连接配套组件"}"
                            }
                            refresh()
                        }
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(text = "取消", onClick = { pendingCleanup = null })
            },
        )
    }

    pendingSingleDelete?.let { (engineId, file) ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingSingleDelete = null },
            title = { Text("删除沙箱文件") },
            text = {
                Text(
                    text = "将永久删除沙箱中的「${file.displayName}」（${Formatter.formatShortFileSize(context, file.sizeBytes)}）。此操作不可恢复，如需保留请先导出到工作区。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "删除",
                    onClick = {
                        pendingSingleDelete = null
                        scope.launch {
                            busyMessage = "正在删除 ${file.displayName}…"
                            bannerText = null
                            lastExport = null
                            val res = repository.deleteFile(engineId, file.bucketId, file.relativePath)
                            busyMessage = null
                            res.onSuccess { del ->
                                bannerError = !del.accepted
                                bannerText = if (del.accepted) {
                                    "已删除 ${file.displayName}，释放 ${Formatter.formatShortFileSize(context, del.freedBytes)}"
                                } else {
                                    when (del.errorCode) {
                                        "SESSION_IN_USE" -> "文件属于运行中会话，已受保护无法删除"
                                        else -> "删除失败：${del.errorCode ?: "文件不存在"}"
                                    }
                                }
                            }.onFailure { err ->
                                bannerError = true
                                bannerText = "删除失败：${err.message ?: "无法连接配套组件"}"
                            }
                            refresh()
                        }
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(text = "取消", onClick = { pendingSingleDelete = null })
            },
        )
    }
}

@Composable
private fun SandboxBucketCard(bucket: SandboxBucketSummary) {
    val context = LocalContext.current
    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = bucket.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    if (bucket.inUse) {
                        Surface(
                            shape = KiyoriUiShapes.extraSmall,
                            color = KiyoriSemanticTone.ORANGE.resolveColors().container,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(11.dp),
                                    tint = KiyoriSemanticTone.ORANGE.resolveColors().content,
                                )
                                Text(
                                    text = "运行中保护",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = KiyoriSemanticTone.ORANGE.resolveColors().content,
                                )
                            }
                        }
                    }
                }
                if (bucket.description.isNotBlank()) {
                    Text(
                        text = bucket.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = Formatter.formatShortFileSize(context, bucket.bytes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${bucket.fileCount} 个文件",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SandboxFileCard(
    entry: SandboxFileEntry,
    bucketLabel: String,
    enabled: Boolean,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val timeLabel = remember(entry.lastModifiedMs) {
        if (entry.lastModifiedMs > 0L) {
            DateUtils.getRelativeTimeSpanString(
                entry.lastModifiedMs,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            ).toString()
        } else {
            ""
        }
    }
    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.inUse) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "运行中会话",
                            modifier = Modifier.size(13.dp),
                            tint = KiyoriSemanticTone.ORANGE.resolveColors().icon,
                        )
                    }
                }
                Text(
                    text = buildString {
                        append(bucketLabel)
                        append(" · ")
                        append(Formatter.formatShortFileSize(context, entry.sizeBytes))
                        if (timeLabel.isNotBlank()) {
                            append(" · ")
                            append(timeLabel)
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.relativePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            TextButton(
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                onClick = onExport,
            ) {
                Icon(
                    imageVector = Icons.Outlined.DriveFileMove,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("导出", style = MaterialTheme.typography.labelMedium)
            }
            if (!entry.inUse) {
                IconButton(
                    enabled = enabled,
                    onClick = onDelete,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除 ${entry.displayName}",
                        modifier = Modifier.size(18.dp),
                        tint = KiyoriSemanticTone.RED.resolveColors().icon,
                    )
                }
            }
        }
    }
}
