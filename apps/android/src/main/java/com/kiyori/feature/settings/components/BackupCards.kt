package com.kiyori.feature.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.kiyoriIconColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverviewCard(
    totalChatCount: Int,
    totalCharacterCardCount: Int,
    totalMemoryCount: Int,
    totalLinkCount: Int,
    activeProfileName: String,
    totalModelConfigCount: Int? = null,
) {
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.backup_data_overview),
        subtitle = stringResource(R.string.backup_current_profile, activeProfileName),
        icon = Icons.Default.Storage,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            maxItemsInEachRow = 2,
        ) {
            StatChip(
                icon = Icons.Default.History,
                title = "$totalChatCount",
                subtitle = stringResource(R.string.backup_chat_count),
                modifier = Modifier.weight(1f),
            )
            StatChip(
                icon = Icons.Default.Person,
                title = "$totalCharacterCardCount",
                subtitle = stringResource(R.string.backup_character_card_count),
                modifier = Modifier.weight(1f),
            )
            StatChip(
                icon = Icons.Default.Psychology,
                title = "$totalMemoryCount",
                subtitle = stringResource(R.string.backup_memory_count),
                modifier = Modifier.weight(1f),
            )
            StatChip(
                icon = Icons.Default.Link,
                title = "$totalLinkCount",
                subtitle = stringResource(R.string.backup_memory_link_count),
                modifier = Modifier.weight(1f),
            )
            if (totalModelConfigCount != null) {
                StatChip(
                    icon = Icons.Outlined.Settings,
                    title = "$totalModelConfigCount",
                    subtitle = stringResource(R.string.backup_model_config),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupFilesStatisticsCard(
    chatBackupCount: Int,
    characterCardBackupCount: Int,
    memoryBackupCount: Int,
    modelConfigBackupCount: Int,
    roomDbBackupCount: Int,
    unreadableDirCount: Int = 0,
    isScanning: Boolean,
    onRefresh: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.backup_files_statistics),
        subtitle = stringResource(R.string.backup_files_statistics_subtitle),
        icon = Icons.Default.Folder,
        iconTone = KiyoriSemanticTone.CYAN,
        trailingHeader = {
            if (isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(end = 8.dp).size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.backup_refresh),
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = 2,
            ) {
                BackupFileStatItem(
                    icon = Icons.Default.History,
                    count = chatBackupCount,
                    label = stringResource(R.string.backup_chat_files),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                BackupFileStatItem(
                    icon = Icons.Default.Person,
                    count = characterCardBackupCount,
                    label = stringResource(R.string.backup_character_card_files),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                BackupFileStatItem(
                    icon = Icons.Default.Psychology,
                    count = memoryBackupCount,
                    label = stringResource(R.string.backup_memory_files),
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                )
                BackupFileStatItem(
                    icon = Icons.Outlined.Settings,
                    count = modelConfigBackupCount,
                    label = stringResource(R.string.backup_model_config_files),
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f),
                )
                BackupFileStatItem(
                    icon = Icons.Default.Storage,
                    count = roomDbBackupCount,
                    label = stringResource(R.string.backup_room_db_files),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (!isScanning) {
                val totalFiles = chatBackupCount + characterCardBackupCount + memoryBackupCount +
                    modelConfigBackupCount + roomDbBackupCount
                if (unreadableDirCount > 0) {
                    AssistantInlineBanner(
                        message = stringResource(R.string.ki_backup_unreadable_banner, unreadableDirCount),
                        tone = KiyoriSemanticTone.RED,
                        actionLabel = stringResource(R.string.backup_refresh),
                        onAction = onRefresh,
                    )
                } else if (totalFiles == 0) {
                    AssistantInlineBanner(
                        message = stringResource(R.string.ki_backup_empty_directory_hint),
                        tone = KiyoriSemanticTone.CYAN,
                    )
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = kiyoriMistBackdropColors().sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, kiyoriMistBackdropColors().cardHairline),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.padding(top = 1.dp).size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.backup_files_location_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BackupFileStatItem(
    icon: ImageVector,
    count: Int,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = color.copy(alpha = 0.08f),
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, color.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$count",
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleMedium),
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalKiyoriSettingsColors.current.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun StatChip(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = mistColors.sunkenFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = kiyoriIconColor(icon),
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleMedium),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 36.dp,
            iconSize = 20.dp,
            toneIsAuthoritative = true,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryText,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
