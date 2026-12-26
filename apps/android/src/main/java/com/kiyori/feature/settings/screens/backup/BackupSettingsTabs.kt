package com.kiyori.feature.settings.screens.backup

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.audit.ConversationAuditStorageSummary
import com.kiyori.data.backup.BackupDirectoryStats
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.feature.settings.components.BackupFilesStatisticsCard
import com.kiyori.feature.settings.components.CharacterCardManagementCard
import com.kiyori.feature.settings.components.CharacterCardOperation
import com.kiyori.feature.settings.components.ChatHistoryOperation
import com.kiyori.feature.settings.components.DataManagementCard
import com.kiyori.feature.settings.components.FaqCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.ManagementButton
import com.kiyori.feature.settings.components.MemoryManagementCard
import com.kiyori.feature.settings.components.MemoryOperation
import com.kiyori.feature.settings.components.ModelConfigManagementCard
import com.kiyori.feature.settings.components.ModelConfigOperation
import com.kiyori.feature.settings.components.OperationProgressView
import com.kiyori.feature.settings.components.OperationResultCard
import com.kiyori.feature.settings.components.OverviewCard
import com.kiyori.feature.settings.components.RoomDbBackupListItem
import com.kiyori.feature.settings.screens.RawSnapshotOperation
import com.kiyori.feature.settings.screens.RoomDatabaseBackupOperation
import com.kiyori.feature.settings.screens.RoomDatabaseRestoreOperation
import com.kiyori.platform.storage.KiyoriBackupPaths
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class BackupSettingsTab(
    val titleRes: Int,
    val icon: ImageVector,
) {
    OVERVIEW(R.string.backup_tab_overview, Icons.Outlined.Dashboard),
    MODULES(R.string.backup_tab_modules, Icons.Outlined.Inventory2),
    SYSTEM(R.string.backup_tab_system, Icons.Outlined.Security),
}

@Composable
internal fun BackupSettingsTabBar(
    selectedTab: BackupSettingsTab,
    onSelectTab: (BackupSettingsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = BackupSettingsTab.entries.map { stringResource(it.titleRes) }
    AssistantSections(
        titles = labels,
        selected = selectedTab.ordinal,
        onSelect = { onSelectTab(BackupSettingsTab.entries[it]) },
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
internal fun BackupOverviewTab(
    totalChatCount: Int,
    totalCharacterCardCount: Int,
    totalMemoryCount: Int,
    totalMemoryLinkCount: Int,
    totalModelConfigCount: Int,
    activeProfileName: String,
    directoryStats: BackupDirectoryStats,
    isScanning: Boolean,
    conversationAuditStorageSummary: ConversationAuditStorageSummary?,
    onRefreshDirectoryStats: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OverviewCard(
                totalChatCount = totalChatCount,
                totalCharacterCardCount = totalCharacterCardCount,
                totalMemoryCount = totalMemoryCount,
                totalLinkCount = totalMemoryLinkCount,
                activeProfileName = activeProfileName,
                totalModelConfigCount = totalModelConfigCount,
            )
        }
        item {
            BackupFilesStatisticsCard(
                chatBackupCount = directoryStats.chatBackupFileCount,
                characterCardBackupCount = directoryStats.characterCardBackupFileCount,
                memoryBackupCount = directoryStats.memoryBackupFileCount,
                modelConfigBackupCount = directoryStats.modelConfigBackupFileCount,
                roomDbBackupCount = directoryStats.roomDbBackupFileCount,
                unreadableDirCount = directoryStats.unreadableDirCount,
                isScanning = isScanning,
                onRefresh = onRefreshDirectoryStats,
            )
        }
        item {
            KiyoriSettingsSectionCard(
                title = stringResource(R.string.conversation_audit_storage_title),
                subtitle = stringResource(R.string.conversation_audit_storage_subtitle),
                icon = Icons.Default.Storage,
                iconTone = KiyoriSemanticTone.ORANGE,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (conversationAuditStorageSummary == null) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Text(
                            text =
                                stringResource(
                                    R.string.conversation_audit_storage_summary,
                                    conversationAuditStorageSummary.auditCount,
                                    Formatter.formatShortFileSize(
                                        context,
                                        conversationAuditStorageSummary.totalStoredPayloadBytes,
                                    ),
                                    conversationAuditStorageSummary.abnormalAuditCount,
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primaryText,
                        )
                        val largestChatId = conversationAuditStorageSummary.largestChatId
                        Text(
                            text =
                                if (largestChatId == null) {
                                    stringResource(R.string.conversation_audit_storage_largest_none)
                                } else {
                                    stringResource(
                                        R.string.conversation_audit_storage_largest,
                                        largestChatId,
                                        Formatter.formatShortFileSize(
                                            context,
                                            conversationAuditStorageSummary.largestChatStoredPayloadBytes,
                                        ),
                                    )
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
        }
        item {
            KiyoriSettingsSectionCard(
                title = stringResource(R.string.ki_backup_tier_guide_title),
                icon = Icons.Outlined.Security,
                iconTone = KiyoriSemanticTone.GREEN,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ki_backup_tier_guide_modules),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primaryText,
                    )
                    KiyoriSettingsSectionDivider()
                    Text(
                        text = stringResource(R.string.ki_backup_tier_guide_room),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primaryText,
                    )
                    KiyoriSettingsSectionDivider()
                    Text(
                        text = stringResource(R.string.ki_backup_tier_guide_raw),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }
        item {
            FaqCard(initiallyExpanded = false)
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
internal fun BackupModulesTab(
    totalChatCount: Int,
    chatOperationState: ChatHistoryOperation,
    chatOperationMessage: String,
    isLongTextExport: Boolean,
    longTextExportProgress: Float,
    longTextExportProcessedCharacters: Long,
    longTextExportTotalCharacters: Long,
    onExportChats: () -> Unit,
    onImportChats: () -> Unit,
    onDeleteChats: () -> Unit,
    totalCharacterCardCount: Int,
    characterCardOperationState: CharacterCardOperation,
    characterCardOperationMessage: String,
    onExportCharacterCards: () -> Unit,
    onImportCharacterCards: () -> Unit,
    totalMemoryCount: Int,
    totalMemoryLinkCount: Int,
    memoryOperationState: MemoryOperation,
    memoryOperationMessage: String,
    onExportMemories: () -> Unit,
    onImportMemories: () -> Unit,
    totalModelConfigCount: Int,
    modelConfigOperationState: ModelConfigOperation,
    modelConfigOperationMessage: String,
    onExportModelConfigs: () -> Unit,
    onImportModelConfigs: () -> Unit,
    actionsEnabled: Boolean,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DataManagementCard(
                totalChatCount = totalChatCount,
                operationState = chatOperationState,
                operationMessage = chatOperationMessage,
                isLongTextExport = isLongTextExport,
                longTextExportProgress = longTextExportProgress,
                longTextExportProcessedCharacters = longTextExportProcessedCharacters,
                longTextExportTotalCharacters = longTextExportTotalCharacters,
                onExport = onExportChats,
                onImport = onImportChats,
                onDelete = onDeleteChats,
                enabled = actionsEnabled,
            )
        }
        item {
            CharacterCardManagementCard(
                totalCharacterCardCount = totalCharacterCardCount,
                operationState = characterCardOperationState,
                operationMessage = characterCardOperationMessage,
                onExport = onExportCharacterCards,
                onImport = onImportCharacterCards,
                enabled = actionsEnabled,
            )
        }
        item {
            MemoryManagementCard(
                totalMemoryCount = totalMemoryCount,
                totalLinkCount = totalMemoryLinkCount,
                operationState = memoryOperationState,
                operationMessage = memoryOperationMessage,
                onExport = onExportMemories,
                onImport = onImportMemories,
                enabled = actionsEnabled,
            )
        }
        item {
            ModelConfigManagementCard(
                totalConfigCount = totalModelConfigCount,
                operationState = modelConfigOperationState,
                operationMessage = modelConfigOperationMessage,
                onExport = onExportModelConfigs,
                onImport = onImportModelConfigs,
                enabled = actionsEnabled,
            )
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupSystemTab(
    isRoomDbDailyBackupEnabled: Boolean?,
    isSavingDailyBackup: Boolean,
    dailyBackupError: String?,
    roomDbMaxBackupCount: Int?,
    isSavingMaxBackupCount: Boolean,
    roomDbLastSuccessTime: Long,
    roomDbLastError: String,
    recentRoomDbBackups: List<File>,
    roomDbBackupOperationState: RoomDatabaseBackupOperation,
    roomDbBackupOperationMessage: String,
    roomDbRestoreOperationState: RoomDatabaseRestoreOperation,
    roomDbRestoreOperationMessage: String,
    onToggleDailyBackup: (Boolean) -> Unit,
    onDecreaseMaxBackupCount: () -> Unit,
    onIncreaseMaxBackupCount: () -> Unit,
    onBackupRoomDbNow: () -> Unit,
    onRestoreRoomDbFromFile: () -> Unit,
    onRestoreRecentRoomDbFile: (File) -> Unit,
    rawSnapshotOperationState: RawSnapshotOperation,
    rawSnapshotOperationMessage: String,
    onBackupRawSnapshotNow: () -> Unit,
    onRestoreRawSnapshotFromFile: () -> Unit,
    isCriticalOperationRunning: Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    val timeText =
        remember(roomDbLastSuccessTime) {
            if (roomDbLastSuccessTime <= 0L) {
                "-"
            } else {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(roomDbLastSuccessTime))
            }
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            KiyoriSettingsSectionCard(
                title = stringResource(R.string.backup_room_db_title),
                subtitle =
                    roomDbMaxBackupCount?.let { stringResource(R.string.backup_room_db_subtitle, it) }
                        ?: stringResource(R.string.ki_backup_loading_retention),
                icon = Icons.Default.Storage,
                iconTone = KiyoriSemanticTone.BLUE,
            ) {
                KiyoriSettingsSwitchRow(
                    title = stringResource(R.string.backup_room_db_enable_daily),
                    description = stringResource(R.string.backup_room_db_enable_daily_desc),
                    checked = isRoomDbDailyBackupEnabled == true,
                    enabled = isRoomDbDailyBackupEnabled != null && !isSavingDailyBackup && !isCriticalOperationRunning,
                    onCheckedChange = onToggleDailyBackup,
                )
                KiyoriSettingsSectionDivider()

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.backup_room_db_max_backup_count),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = colors.primaryText,
                        )
                        Text(
                            text = stringResource(R.string.backup_room_db_max_backup_count_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = colors.pageBackground,
                        border = BorderStroke(0.8.dp, colors.divider),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val maxCountLabel = stringResource(R.string.backup_room_db_max_backup_count)
                            IconButton(
                                onClick = onDecreaseMaxBackupCount,
                                enabled =
                                    roomDbMaxBackupCount != null &&
                                        roomDbMaxBackupCount > 1 &&
                                        !isSavingMaxBackupCount &&
                                        !isCriticalOperationRunning,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "$maxCountLabel -1",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = roomDbMaxBackupCount?.toString() ?: "…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accent,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                            IconButton(
                                onClick = onIncreaseMaxBackupCount,
                                enabled =
                                    roomDbMaxBackupCount != null &&
                                        roomDbMaxBackupCount < 100 &&
                                        !isSavingMaxBackupCount &&
                                        !isCriticalOperationRunning,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "$maxCountLabel +1",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                KiyoriSettingsSectionDivider()

                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.backup_room_db_low_level_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = stringResource(R.string.backup_room_db_storage_policy, KiyoriBackupPaths.roomDbPath().absolutePath),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    dailyBackupError?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ManagementButton(
                            text = stringResource(R.string.backup_room_db_backup_now),
                            icon = Icons.Default.CloudDownload,
                            onClick = onBackupRoomDbNow,
                            enabled = !isCriticalOperationRunning,
                            modifier = Modifier.weight(1f),
                        )
                        ManagementButton(
                            text = stringResource(R.string.backup_room_db_restore_from_file),
                            icon = Icons.Default.FileOpen,
                            onClick = onRestoreRoomDbFromFile,
                            enabled = !isCriticalOperationRunning,
                            isWarning = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    AnimatedVisibility(visible = recentRoomDbBackups.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.backup_room_db_recent_auto_backups),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = colors.secondaryText,
                            )
                            recentRoomDbBackups.forEach { file ->
                                RoomDbBackupListItem(
                                    file = file,
                                    enabled = !isCriticalOperationRunning,
                                    onRestoreClick = { onRestoreRecentRoomDbFile(file) },
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = roomDbBackupOperationState != RoomDatabaseBackupOperation.IDLE) {
                        when (roomDbBackupOperationState) {
                            RoomDatabaseBackupOperation.BACKING_UP ->
                                OperationProgressView(message = stringResource(R.string.backup_room_db_backing_up))
                            RoomDatabaseBackupOperation.SUCCESS ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_export_success),
                                    message = roomDbBackupOperationMessage,
                                    icon = Icons.Default.CloudDownload,
                                )
                            RoomDatabaseBackupOperation.FAILED ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_operation_failed),
                                    message = roomDbBackupOperationMessage,
                                    icon = Icons.Default.Info,
                                    isError = true,
                                )
                            else -> Unit
                        }
                    }

                    AnimatedVisibility(visible = roomDbRestoreOperationState != RoomDatabaseRestoreOperation.IDLE) {
                        when (roomDbRestoreOperationState) {
                            RoomDatabaseRestoreOperation.RESTORING ->
                                OperationProgressView(message = stringResource(R.string.backup_room_db_restoring))
                            RoomDatabaseRestoreOperation.SUCCESS ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_room_db_restore_success),
                                    message = roomDbRestoreOperationMessage,
                                    icon = Icons.Default.Restore,
                                )
                            RoomDatabaseRestoreOperation.FAILED ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_room_db_restore_failed),
                                    message = roomDbRestoreOperationMessage,
                                    icon = Icons.Default.Info,
                                    isError = true,
                                )
                            else -> Unit
                        }
                    }

                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = colors.pageBackground,
                        border = BorderStroke(0.7.dp, colors.divider),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.ki_backup_receipt_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primaryText,
                                )
                                val (receiptLabel, receiptTone) = when {
                                    roomDbLastError.isNotBlank() ->
                                        stringResource(R.string.ki_backup_receipt_error) to KiyoriSemanticTone.RED
                                    roomDbLastSuccessTime > 0L ->
                                        stringResource(R.string.ki_backup_receipt_ok) to KiyoriSemanticTone.GREEN
                                    else ->
                                        stringResource(R.string.ki_backup_receipt_never) to KiyoriSemanticTone.ORANGE
                                }
                                AssistantStatusPill(
                                    text = receiptLabel,
                                    tone = receiptTone,
                                    showDot = true,
                                )
                            }
                            Text(
                                text = stringResource(R.string.backup_room_db_last_success, timeText),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            if (roomDbLastError.isNotBlank()) {
                                AssistantInlineBanner(
                                    message = stringResource(R.string.backup_room_db_last_error, roomDbLastError),
                                    tone = KiyoriSemanticTone.RED,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            KiyoriSettingsSectionCard(
                title = stringResource(R.string.backup_raw_snapshot_title),
                subtitle = stringResource(R.string.backup_raw_snapshot_subtitle),
                icon = Icons.Outlined.Archive,
                iconTone = KiyoriSemanticTone.ORANGE,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.backup_raw_snapshot_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ManagementButton(
                            text = stringResource(R.string.backup_raw_snapshot_backup_now),
                            icon = Icons.Default.CloudDownload,
                            onClick = onBackupRawSnapshotNow,
                            enabled = !isCriticalOperationRunning,
                            modifier = Modifier.weight(1f),
                        )
                        ManagementButton(
                            text = stringResource(R.string.backup_raw_snapshot_restore_from_file),
                            icon = Icons.Default.FileOpen,
                            onClick = onRestoreRawSnapshotFromFile,
                            enabled = !isCriticalOperationRunning,
                            isWarning = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    AnimatedVisibility(visible = rawSnapshotOperationState != RawSnapshotOperation.IDLE) {
                        when (rawSnapshotOperationState) {
                            RawSnapshotOperation.BACKING_UP ->
                                OperationProgressView(
                                    message =
                                        rawSnapshotOperationMessage.ifBlank {
                                            stringResource(R.string.backup_raw_snapshot_backing_up)
                                        },
                                )
                            RawSnapshotOperation.RESTORING ->
                                OperationProgressView(
                                    message =
                                        rawSnapshotOperationMessage.ifBlank {
                                            stringResource(R.string.backup_raw_snapshot_restoring)
                                        },
                                )
                            RawSnapshotOperation.BACKUP_SUCCESS ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_export_success),
                                    message = rawSnapshotOperationMessage,
                                    icon = Icons.Default.CloudDownload,
                                )
                            RawSnapshotOperation.RESTORE_SUCCESS ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_import_success),
                                    message = rawSnapshotOperationMessage,
                                    icon = Icons.Default.Restore,
                                )
                            RawSnapshotOperation.FAILED ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_operation_failed),
                                    message = rawSnapshotOperationMessage,
                                    icon = Icons.Default.Info,
                                    isError = true,
                                )
                            else -> Unit
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}
