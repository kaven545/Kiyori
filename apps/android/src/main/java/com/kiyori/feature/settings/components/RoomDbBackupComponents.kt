package com.kiyori.feature.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.kiyoriIconColor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun RoomDbBackupListItem(
    file: File,
    onRestoreClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = LocalKiyoriSettingsColors.current
    val parsed =
        remember(file.name) {
            val name = file.name
            when {
                name.startsWith("room_db_backup_") && name.endsWith(".zip") -> {
                    Pair(
                        R.string.backup_room_db_backup_type_auto,
                        name.removePrefix("room_db_backup_").removeSuffix(".zip"),
                    )
                }
                name.startsWith("room_db_manual_backup_") && name.endsWith(".zip") -> {
                    val raw = name.removePrefix("room_db_manual_backup_").removeSuffix(".zip")
                    val formatted =
                        try {
                            // 兼容旧版 yyyy-MM-dd_HH-mm-ss 与新版 yyyy-MM-dd_HH-mm-ss_SSS_<hex>（DB-09）
                            val baseTimestamp = raw.take(19)
                            val input = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
                            val output = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                            input.parse(baseTimestamp)?.let(output::format) ?: raw
                        } catch (_: Exception) {
                            raw
                        }
                    Pair(R.string.backup_room_db_backup_type_manual, formatted)
                }
                else -> Pair(R.string.backup_room_db_backup_type_manual, name)
            }
        }
    val typeLabel = stringResource(parsed.first)
    val displayTime = parsed.second

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = colors.pageBackground,
        border = BorderStroke(0.8.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Storage,
                contentDescription = null,
                tint = kiyoriIconColor(Icons.Default.Storage),
                modifier = Modifier.size(20.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.backup_room_db_restore_to_day, "$typeLabel $displayTime"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(
                onClick = onRestoreClick,
                enabled = enabled,
            ) {
                Icon(
                    imageVector = Icons.Default.Restore,
                    contentDescription = stringResource(R.string.backup_room_db_restore_confirm_action),
                    tint = if (enabled) colors.accent else colors.secondaryText,
                )
            }
        }
    }
}
