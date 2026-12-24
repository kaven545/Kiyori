package com.kiyori.feature.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.converter.ChatFormat
import com.ai.assistance.operit.data.converter.ExportFormat
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.MemorySpace
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriAlertDialog

@Composable
fun DeleteConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_delete_confirm_title)) },
        text = { Text(stringResource(R.string.backup_delete_confirm_message)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(stringResource(R.string.backup_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.backup_cancel)) }
        }
    )
}

@Composable
fun MemoryImportStrategyDialog(
    onDismiss: () -> Unit,
    onConfirm: (ImportStrategy) -> Unit
) {
    var selectedStrategy by remember { mutableStateOf(ImportStrategy.SKIP) }
    val texts = rememberMemoryImportStrategyTexts()

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_memory_import_strategy_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = texts.question,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StrategyOption(
                        title = texts.skipTitle,
                        description = texts.skipDesc,
                        selected = selectedStrategy == ImportStrategy.SKIP,
                        onClick = { selectedStrategy = ImportStrategy.SKIP }
                    )

                    StrategyOption(
                        title = texts.updateTitle,
                        description = texts.updateDesc,
                        selected = selectedStrategy == ImportStrategy.UPDATE,
                        onClick = { selectedStrategy = ImportStrategy.UPDATE }
                    )

                    StrategyOption(
                        title = texts.createNewTitle,
                        description = texts.createNewDesc,
                        selected = selectedStrategy == ImportStrategy.CREATE_NEW,
                        onClick = { selectedStrategy = ImportStrategy.CREATE_NEW }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedStrategy) }) {
                Text(stringResource(R.string.backup_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.backup_cancel)) }
        }
    )
}

@Composable
fun StrategyOption(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val mist = kiyoriMistBackdropColors()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = KiyoriUiShapes.control,
        colors = CardDefaults.cardColors(
            containerColor = if (selected)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            else
                mist.cardFill
        ),
        border = if (selected)
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        else
            BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ProfileSelectionDialog(
    title: String,
    profiles: List<MemorySpace>,
    selectedProfileId: String,
    onProfileSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val mist = kiyoriMistBackdropColors()
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isSelected = selectedProfileId == profile.id
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(vertical = 4.dp)
                            .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onProfileSelected(profile.id) }),
                        shape = KiyoriUiShapes.control,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected)
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                            else
                                mist.cardFill
                        ),
                        border = if (isSelected)
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        else
                            BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.backup_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.backup_cancel))
            }
        }
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ChatHistoryExportSelectionDialog(
    chatHistories: List<ChatHistory>,
    selectedChatIds: Set<String>,
    onSelectionChanged: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_select_chat_records)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.backup_select_chat_records_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.selected_chats_count,
                        selectedChatIds.size,
                        chatHistories.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = { onSelectionChanged(chatHistories.map { it.id }.toSet()) },
                        enabled = chatHistories.isNotEmpty(),
                    ) {
                        Text(stringResource(R.string.select_all_current_list))
                    }
                    TextButton(
                        onClick = { onSelectionChanged(emptySet()) },
                        enabled = selectedChatIds.isNotEmpty(),
                    ) {
                        Text(stringResource(R.string.backup_clear_selection))
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    items(chatHistories, key = { it.id }) { history ->
                        ChatHistoryExportOption(
                            history = history,
                            selected = history.id in selectedChatIds,
                            onSelectionChange = { selected ->
                                onSelectionChanged(
                                    if (selected) {
                                        selectedChatIds + history.id
                                    } else {
                                        selectedChatIds - history.id
                                    },
                                )
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = selectedChatIds.isNotEmpty(),
            ) {
                Text(stringResource(R.string.backup_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.backup_cancel))
            }
        },
    )
}

@Composable
private fun ChatHistoryExportOption(
    history: ChatHistory,
    selected: Boolean,
    onSelectionChange: (Boolean) -> Unit,
) {
    val title = if (history.title.isBlank()) {
        stringResource(R.string.unnamed_conversation)
    } else {
        history.title
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = onSelectionChange),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = if (selected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun ExportFormatDialog(
    selectedFormat: ExportFormat,
    onFormatSelected: (ExportFormat) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_select_export_format)) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.backup_select_format_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                item {
                    FormatOption(
                        format = ExportFormat.JSON,
                        title = stringResource(R.string.backup_format_json),
                        description = stringResource(R.string.backup_format_json_desc),
                        selected = selectedFormat == ExportFormat.JSON,
                        onClick = { onFormatSelected(ExportFormat.JSON) }
                    )
                }

                item {
                    FormatOption(
                        format = ExportFormat.MARKDOWN,
                        title = stringResource(R.string.backup_format_markdown),
                        description = stringResource(R.string.backup_format_markdown_desc),
                        selected = selectedFormat == ExportFormat.MARKDOWN,
                        onClick = { onFormatSelected(ExportFormat.MARKDOWN) }
                    )
                }

                item {
                    FormatOption(
                        format = ExportFormat.HTML,
                        title = stringResource(R.string.backup_format_html),
                        description = stringResource(R.string.backup_format_html_desc),
                        selected = selectedFormat == ExportFormat.HTML,
                        onClick = { onFormatSelected(ExportFormat.HTML) }
                    )
                }

                item {
                    FormatOption(
                        format = ExportFormat.TXT,
                        title = stringResource(R.string.backup_format_txt),
                        description = stringResource(R.string.backup_format_txt_desc),
                        selected = selectedFormat == ExportFormat.TXT,
                        onClick = { onFormatSelected(ExportFormat.TXT) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.backup_export))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.backup_cancel))
            }
        }
    )
}

@Composable
fun ImportFormatDialog(
    selectedFormat: ChatFormat,
    onFormatSelected: (ChatFormat) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_select_import_format)) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.backup_import_format_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                item {
                    ImportFormatOption(
                        format = ChatFormat.KIYORI_AUDIT,
                        title = stringResource(R.string.backup_format_kiyori_audit),
                        description = stringResource(R.string.backup_format_kiyori_audit_desc),
                        selected = selectedFormat == ChatFormat.KIYORI_AUDIT,
                        onClick = { onFormatSelected(ChatFormat.KIYORI_AUDIT) }
                    )
                }

                item {
                    ImportFormatOption(
                        format = ChatFormat.OPERIT,
                        title = stringResource(R.string.backup_format_operit),
                        description = stringResource(R.string.backup_format_operit_desc),
                        selected = selectedFormat == ChatFormat.OPERIT,
                        onClick = { onFormatSelected(ChatFormat.OPERIT) }
                    )
                }

                item {
                    ImportFormatOption(
                        format = ChatFormat.CHATGPT,
                        title = stringResource(R.string.backup_format_chatgpt),
                        description = stringResource(R.string.backup_format_chatgpt_desc),
                        selected = selectedFormat == ChatFormat.CHATGPT,
                        onClick = { onFormatSelected(ChatFormat.CHATGPT) }
                    )
                }

                item {
                    ImportFormatOption(
                        format = ChatFormat.CHATBOX,
                        title = stringResource(R.string.backup_format_chatbox),
                        description = stringResource(R.string.backup_format_chatbox_desc),
                        selected = selectedFormat == ChatFormat.CHATBOX,
                        onClick = { onFormatSelected(ChatFormat.CHATBOX) }
                    )
                }

                item {
                    ImportFormatOption(
                        format = ChatFormat.MARKDOWN,
                        title = stringResource(R.string.backup_format_markdown),
                        description = stringResource(R.string.backup_format_markdown_desc),
                        selected = selectedFormat == ChatFormat.MARKDOWN,
                        onClick = { onFormatSelected(ChatFormat.MARKDOWN) }
                    )
                }

                item {
                    ImportFormatOption(
                        format = ChatFormat.GENERIC_JSON,
                        title = stringResource(R.string.backup_format_generic_json),
                        description = stringResource(R.string.backup_format_generic_json_desc),
                        selected = selectedFormat == ChatFormat.GENERIC_JSON,
                        onClick = { onFormatSelected(ChatFormat.GENERIC_JSON) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.backup_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.backup_cancel))
            }
        }
    )
}

@Composable
fun ImportFormatOption(
    format: ChatFormat,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else
                MaterialTheme.colorScheme.surface
        ),
        border = if (selected)
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        else
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun FormatOption(
    format: ExportFormat,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else
                MaterialTheme.colorScheme.surface
        ),
        border = if (selected)
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        else
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ModelConfigExportWarningDialog(
    exportPath: String,
    onDismiss: () -> Unit,
    onConfirm: (() -> Unit)? = null,
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp),
            )
        },
        title = {
            Text(
                text = stringResource(R.string.backup_model_config_warning_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.backup_model_config_warning_contains),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                Column(
                    modifier = Modifier.padding(start = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SecurityWarningItem(
                        text = stringResource(R.string.backup_model_config_warning_api_key),
                        icon = Icons.Outlined.Key,
                    )
                    SecurityWarningItem(
                        text = stringResource(R.string.backup_model_config_warning_api_endpoint),
                        icon = Icons.Outlined.Public,
                    )
                    SecurityWarningItem(
                        text = stringResource(R.string.backup_model_config_warning_model_params),
                        icon = Icons.Outlined.Tune,
                    )
                    SecurityWarningItem(
                        text = stringResource(R.string.backup_model_config_warning_custom_params),
                        icon = Icons.Outlined.Build,
                    )
                }

                Card(
                    colors =
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.backup_model_config_warning_security_tips),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Text(
                            text = stringResource(R.string.backup_model_config_warning_tips),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.backup_model_config_warning_export_path),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
                Card(
                    colors =
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                ) {
                    Text(
                        text = exportPath,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { (onConfirm ?: onDismiss).invoke() },
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = if (onConfirm != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        contentColor = if (onConfirm != null) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                    ),
            ) {
                Text(
                    if (onConfirm != null) {
                        "确认导出（含明文密钥）"
                    } else {
                        stringResource(R.string.backup_model_config_warning_confirm)
                    },
                )
            }
        },
        dismissButton =
            if (onConfirm != null) {
                {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.backup_room_db_restore_cancel_action))
                    }
                }
            } else {
                null
            },
    )
}

@Composable
fun SecurityWarningItem(
    text: String,
    icon: ImageVector = Icons.Default.Info,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
