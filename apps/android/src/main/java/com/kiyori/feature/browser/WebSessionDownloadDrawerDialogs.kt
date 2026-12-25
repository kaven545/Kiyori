package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadItem
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.browser.browser.BrowserDownloadCategory
import com.kiyori.runtime.browser.browser.BrowserDownloadRenameMode
import com.kiyori.runtime.browser.browser.BrowserDownloadSortMode
import com.kiyori.runtime.browser.browser.BrowserDownloadStatusFilter
import com.kiyori.runtime.browser.browser.browserDownloadCategory
import com.kiyori.runtime.browser.browser.browserDownloadDisplayUrl
import com.kiyori.runtime.browser.browser.browserDownloadRenameError
import com.kiyori.runtime.browser.browser.browserDownloadRenameInput
import com.kiyori.runtime.browser.browser.buildBrowserDownloadRenameTarget
import com.kiyori.runtime.browser.browser.formatBytes
import com.kiyori.runtime.browser.browser.isBrowserDownloadPlayWhileDownloadingEligible
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 下载抽屉强调色。浅色保留既定的下载绿（其他抽屉以此为视觉基准）；深色改用语义绿色，
 * 固定浅色绿在深色表面上过亮且与其余深色功能色不成套。
 */
internal val DownloadAccentColor: Color
    @Composable get() = KiyoriSemanticTone.GREEN.resolveColors().icon

internal data class BrowserDownloadDrawerAction(
    val title: String,
    val onClick: () -> Unit,
)

@Composable
internal fun DownloadTaskDetailStep(
    item: BrowserDownloadItem,
    onBack: () -> Unit,
    onOpenFile: () -> Unit,
    onPlayWhileDownloading: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRename: () -> Unit,
    onChangeSuffix: () -> Unit,
    onMoveFolder: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyLocation: () -> Unit,
    onShareFile: () -> Unit,
    onRedownload: () -> Unit,
    onTransferToPublic: () -> Unit,
    onMergeToMp4: () -> Unit,
    onDeleteRecordOnly: () -> Unit,
    onDeleteWithLocalFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val category = remember(item.fileName, item.mimeType) { browserDownloadCategory(item) }
    val (categoryIcon, categoryTone) = downloadCategoryVisual(category)
    val canPlayWhileDownloading =
        remember(item.status, item.sourceUrl, item.fileName, item.mimeType) {
            isBrowserDownloadPlayWhileDownloadingEligible(item)
        }
    val mist = kiyoriMistBackdropColors()
    val destructiveColor = KiyoriSemanticTone.RED.resolveColors().content
    val statusColor = drawerStatusColor(item.status)

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        WebSessionDrawerHeader(
            title = "任务详情",
            leadingIcon = categoryIcon,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            accentTone = categoryTone,
            keepActionsWithTitle = true,
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回下载列表",
                    )
                }
            },
        )
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 文件摘要与实时进度卡片
            WebSessionItemCard(highlightTone = WebSessionBrowserMenuTone.DOWNLOADS) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = categoryIcon,
                            tone = categoryTone,
                            contentDescription = null,
                            containerSize = 40.dp,
                            iconSize = 21.dp,
                            shape = KiyoriUiShapes.control,
                            toneIsAuthoritative = true,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = statusColor.copy(alpha = 0.12f),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                Text(
                                    text = "${drawerStatusLabel(item.status)} · ${downloadCategoryLabel(category)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    if (item.status in setOf("queued", "connecting", "downloading", "paused")) {
                        if (item.progress == null) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.pill),
                                color = DownloadAccentColor,
                                trackColor = mist.sunkenFill,
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { item.progress },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.pill),
                                color = DownloadAccentColor,
                                trackColor = mist.sunkenFill,
                            )
                        }
                        Text(
                            text = drawerProgressText(item),
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (!item.errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                            ),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = item.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }

                    // 快捷主操作行（全部 >= 48dp 热区 + 36dp 视觉胶囊）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.status == "completed" && item.canOpenFile) {
                            DownloadDetailPillButton(
                                label = "打开文件",
                                icon = Icons.Outlined.FolderOpen,
                                tint = DownloadAccentColor,
                                onClick = onOpenFile,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (canPlayWhileDownloading) {
                            DownloadDetailPillButton(
                                label = "边下边播",
                                icon = Icons.Outlined.PlayArrow,
                                tint = KiyoriSemanticTone.BLUE.resolveColors().icon,
                                onClick = onPlayWhileDownloading,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (item.canPause) {
                            DownloadDetailPillButton(
                                label = "暂停",
                                icon = Icons.Outlined.Pause,
                                tint = DownloadAccentColor,
                                onClick = onPause,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (item.canResume) {
                            DownloadDetailPillButton(
                                label = "继续",
                                icon = Icons.Outlined.PlayArrow,
                                tint = DownloadAccentColor,
                                onClick = onResume,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (item.canRetry) {
                            DownloadDetailPillButton(
                                label = "重试",
                                icon = Icons.Outlined.Refresh,
                                tint = DownloadAccentColor,
                                onClick = onRetry,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (item.canCancel) {
                            DownloadDetailPillButton(
                                label = "取消",
                                icon = Icons.Outlined.Close,
                                tint = destructiveColor,
                                onClick = onCancel,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 文件路径与来源元数据
            WebSessionSectionLabel(text = "文件与来源信息", tone = WebSessionBrowserMenuTone.DOWNLOADS)
            WebSessionItemCard(highlightTone = WebSessionBrowserMenuTone.DOWNLOADS) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DownloadDetailMetaRow(
                        label = "保存位置",
                        value = item.destinationPath.ifBlank { "未指定" },
                    )
                    item.sourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                        DownloadDetailMetaRow(label = "下载地址", value = url)
                    }
                    HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                    val resolvedSize = if (item.totalBytes > 0L) item.totalBytes else item.downloadedBytes
                    DownloadDetailMetaRow(
                        label = "大小与类型",
                        value = buildString {
                            append(if (resolvedSize > 0L) formatBytes(resolvedSize) else "大小未知")
                            item.mimeType?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        },
                        tabular = true,
                    )
                    HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                    DownloadDetailMetaRow(
                        label = "记录时间",
                        value = buildString {
                            append("创建：${formatBrowserDownloadTime(item.createdAt)}")
                            item.completedAt?.let { done ->
                                append("\n完成：${formatBrowserDownloadTime(done)}")
                            }
                        },
                        tabular = true,
                    )
                }
            }

            // 文件管理与分享操作
            WebSessionSectionLabel(text = "文件操作", tone = WebSessionBrowserMenuTone.DOWNLOADS)
            WebSessionItemCard(highlightTone = WebSessionBrowserMenuTone.DOWNLOADS) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (item.status == "completed" && item.canOpenFile) {
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Edit,
                            title = "重命名文件",
                            tone = KiyoriSemanticTone.BLUE,
                            onClick = onRename,
                        )
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Description,
                            title = "修改文件后缀",
                            tone = KiyoriSemanticTone.CYAN,
                            onClick = onChangeSuffix,
                        )
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.FolderOpen,
                            title = "移动到其他文件夹",
                            tone = KiyoriSemanticTone.PURPLE,
                            onClick = onMoveFolder,
                        )
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Share,
                            title = "分享本地文件",
                            tone = KiyoriSemanticTone.GREEN,
                            onClick = onShareFile,
                        )
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Download,
                            title = "转存到公开目录",
                            tone = KiyoriSemanticTone.ORANGE,
                            onClick = onTransferToPublic,
                        )
                    }
                    if (item.canMergeToMp4) {
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.VideoFile,
                            title = "合并为 MP4",
                            tone = KiyoriSemanticTone.BLUE,
                            onClick = onMergeToMp4,
                        )
                    }
                    if (!item.sourceUrl.isNullOrBlank()) {
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Link,
                            title = "复制下载链接",
                            tone = KiyoriSemanticTone.BLUE,
                            onClick = onCopyUrl,
                        )
                    }
                    if (item.destinationPath.isNotBlank()) {
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.ContentCopy,
                            title = "复制文件路径",
                            tone = KiyoriSemanticTone.CYAN,
                            onClick = onCopyLocation,
                        )
                    }
                    if (item.canRedownload) {
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Refresh,
                            title = "重新下载",
                            tone = KiyoriSemanticTone.GREEN,
                            onClick = onRedownload,
                            showDivider = false,
                        )
                    }
                }
            }

            // 明确区分「仅删除记录」与「删除记录与本地文件」
            if (item.canDelete) {
                WebSessionSectionLabel(text = "移除与清理", tone = KiyoriSemanticTone.RED)
                WebSessionItemCard(highlightTone = KiyoriSemanticTone.RED) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val hasDeletableLocalFile = item.status == "completed" && item.canDeleteFile
                        DownloadDetailActionRow(
                            icon = Icons.Outlined.Delete,
                            title = "仅删除记录",
                            subtitle = if (hasDeletableLocalFile) "保留已下载的本地文件" else "清除当前任务记录",
                            tone = KiyoriSemanticTone.ORANGE,
                            onClick = onDeleteRecordOnly,
                            showDivider = hasDeletableLocalFile,
                        )
                        if (hasDeletableLocalFile) {
                            DownloadDetailActionRow(
                                icon = Icons.Filled.Warning,
                                title = "删除记录与本地文件",
                                subtitle = "同时永久删除磁盘上的本地文件",
                                tone = KiyoriSemanticTone.RED,
                                titleColor = destructiveColor,
                                onClick = onDeleteWithLocalFile,
                                showDivider = false,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun DownloadDetailPillButton(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.pill),
            shape = KiyoriUiShapes.pill,
            color = mist.pillFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, tint.copy(alpha = 0.42f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(bounded = true, color = tint),
                        role = Role.Button,
                        onClick = onClick,
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DownloadDetailMetaRow(
    label: String,
    value: String,
    tabular: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            style = if (tabular) {
                KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun DownloadDetailActionRow(
    icon: ImageVector,
    title: String,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    showDivider: Boolean = true,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 17.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = titleColor,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 58.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.cardHairline,
            )
        }
    }
}

@Composable
internal fun DownloadSortDialog(
    currentMode: BrowserDownloadSortMode,
    onDismiss: () -> Unit,
    onSelect: (BrowserDownloadSortMode) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val greenTone = KiyoriSemanticTone.GREEN.resolveColors()
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = "排序方式",
            modifier = Modifier.widthIn(min = 280.dp, max = 360.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BrowserDownloadSortMode.entries.forEach { mode ->
                    val selected = mode == currentMode
                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = if (selected) greenTone.container else mist.cardFill,
                        border = BorderStroke(
                            KiyoriSurfaceTokens.outlineWidth,
                            if (selected) greenTone.icon.copy(alpha = 0.45f) else mist.cardHairline,
                        ),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriPressScale(interaction)
                            .clip(KiyoriUiShapes.control)
                            .clickable(
                                interactionSource = interaction,
                                indication = ripple(),
                                role = Role.RadioButton,
                            ) { onSelect(mode) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = downloadSortModeLabel(mode),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) greenTone.content else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Box(modifier = Modifier.size(8.dp).background(DownloadAccentColor, CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DownloadConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onRecordsOnly: (() -> Unit)? = null,
    onConfirm: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Warning,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = title,
            modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                )
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    onRecordsOnly?.let { action ->
                        DownloadDialogActionCell(
                            title = "仅删除记录",
                            color = MaterialTheme.colorScheme.onSurface,
                            background = mist.cardFill,
                            borderColor = mist.cardHairline,
                            onClick = action,
                        )
                    }
                    KiyoriPrimaryButton(
                        text = confirmLabel,
                        destructive = true,
                        onClick = onConfirm,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DownloadDialogActionCell(
                        title = "返回",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        background = mist.pillFill,
                        borderColor = mist.pillHairline,
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadDialogActionCell(
    title: String,
    color: Color,
    background: Color,
    borderColor: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = KiyoriUiShapes.control,
        color = background,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .kiyoriPressScale(interaction)
            .clip(KiyoriUiShapes.control)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                color = color,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun DownloadActionDialog(
    actions: List<BrowserDownloadDrawerAction>,
    columns: Int,
    onDismiss: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = "请选择操作",
            modifier = Modifier.fillMaxWidth(if (columns == 1) 0.78f else 0.86f).widthIn(max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    actions.chunked(columns).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowActions.forEach { action ->
                                val interaction = remember { MutableInteractionSource() }
                                Surface(
                                    shape = KiyoriUiShapes.control,
                                    color = mist.cardFill,
                                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .kiyoriPressScale(interaction)
                                        .clip(KiyoriUiShapes.control)
                                        .clickable(
                                            interactionSource = interaction,
                                            indication = ripple(),
                                            role = Role.Button,
                                            onClick = action.onClick,
                                        ),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = action.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            repeat(columns - rowActions.size) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RenameBrowserDownloadDialog(
    item: BrowserDownloadItem,
    mode: BrowserDownloadRenameMode,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    var input by rememberSaveable(item.id, item.fileName, mode) {
        mutableStateOf(browserDownloadRenameInput(item.fileName, mode))
    }
    val error = remember(item.fileName, mode, input) { browserDownloadRenameError(item.fileName, mode, input) }
    val target = buildBrowserDownloadRenameTarget(item.fileName, mode, input)
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = if (mode == BrowserDownloadRenameMode.SUFFIX) "修改后缀" else "重命名",
            modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().imePadding()) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
                    KiyoriOutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = error != null,
                        supportingText = {
                            Text(error ?: "保存为 $target")
                        },
                    )
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("取消")
                    }
                    KiyoriPrimaryButton(
                        text = "确定",
                        enabled = error == null && target != item.fileName,
                        onClick = { onConfirm(target) },
                    )
                }
            }
        }
    }
}

internal fun downloadCategoryVisual(category: BrowserDownloadCategory): Pair<ImageVector, KiyoriSemanticTone> =
    when (category) {
        BrowserDownloadCategory.VIDEO -> Icons.Outlined.VideoFile to KiyoriSemanticTone.BLUE
        BrowserDownloadCategory.AUDIO -> Icons.Outlined.AudioFile to KiyoriSemanticTone.PINK
        BrowserDownloadCategory.IMAGE -> Icons.Outlined.Image to KiyoriSemanticTone.ORANGE
        BrowserDownloadCategory.APPLICATION -> Icons.Outlined.Android to KiyoriSemanticTone.GREEN
        BrowserDownloadCategory.ARCHIVE -> Icons.Outlined.FolderZip to KiyoriSemanticTone.PURPLE
        BrowserDownloadCategory.DOCUMENT -> Icons.Outlined.Description to KiyoriSemanticTone.CYAN
        BrowserDownloadCategory.OTHER -> Icons.Outlined.InsertDriveFile to KiyoriSemanticTone.BLUE
    }

internal fun downloadSortModeLabel(mode: BrowserDownloadSortMode): String =
    when (mode) {
        BrowserDownloadSortMode.NEWEST -> "最新优先"
        BrowserDownloadSortMode.OLDEST -> "最早优先"
        BrowserDownloadSortMode.NAME -> "按名称"
    }

internal fun downloadStatusFilterLabel(filter: BrowserDownloadStatusFilter): String =
    when (filter) {
        BrowserDownloadStatusFilter.ALL -> "全部"
        BrowserDownloadStatusFilter.ACTIVE -> "进行中"
        BrowserDownloadStatusFilter.QUEUED -> "等待中"
        BrowserDownloadStatusFilter.PAUSED -> "已暂停"
        BrowserDownloadStatusFilter.FAILED -> "失败"
        BrowserDownloadStatusFilter.CANCELED -> "已取消"
    }

internal fun downloadCategoryLabel(category: BrowserDownloadCategory): String =
    when (category) {
        BrowserDownloadCategory.VIDEO -> "视频"
        BrowserDownloadCategory.AUDIO -> "音频"
        BrowserDownloadCategory.IMAGE -> "图片"
        BrowserDownloadCategory.APPLICATION -> "应用"
        BrowserDownloadCategory.ARCHIVE -> "压缩包"
        BrowserDownloadCategory.DOCUMENT -> "文档"
        BrowserDownloadCategory.OTHER -> "其他"
    }

internal fun drawerStatusLabel(status: String): String =
    when (status) {
        "queued" -> "等待中"
        "connecting" -> "连接中"
        "downloading" -> "下载中"
        "paused" -> "已暂停"
        "completed" -> "已完成"
        "failed" -> "下载失败"
        "canceled" -> "已取消"
        else -> error("Unsupported browser download status: $status")
    }

@Composable
internal fun drawerStatusColor(status: String): Color =
    when (status) {
        "completed" -> DownloadAccentColor
        "failed" -> MaterialTheme.colorScheme.error
        "downloading", "connecting" -> KiyoriSemanticTone.BLUE.resolveColors().icon
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

internal fun drawerProgressText(item: BrowserDownloadItem): String {
    val sizeText =
        if (item.totalBytes > 0L) {
            "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}"
        } else {
            formatBytes(item.downloadedBytes)
        }
    val percentText =
        if (item.progress == null) {
            ""
        } else {
            "${(item.progress * 100f).toInt()}% · "
        }
    val speedText =
        if (item.speedBytesPerSecond > 0L) {
            " · ${formatBytes(item.speedBytesPerSecond)}/s"
        } else {
            ""
        }
    return "$percentText$sizeText$speedText"
}

internal fun drawerMetaText(item: BrowserDownloadItem, showTime: Boolean): String {
    val values = mutableListOf<String>()
    val size = if (item.totalBytes > 0L) item.totalBytes else item.downloadedBytes
    if (size > 0L) {
        values += formatBytes(size)
    }
    values += downloadCategoryLabel(browserDownloadCategory(item))
    if (showTime) {
        values += formatBrowserDownloadTime(item.completedAt ?: item.createdAt)
    }
    return values.joinToString(" · ")
}

internal fun formatBrowserDownloadTime(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
