package com.kiyori.feature.settings.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterCardManagementCard(
    totalCharacterCardCount: Int,
    operationState: CharacterCardOperation,
    operationMessage: String,
    onExport: () -> Unit,
    onImport: () -> Unit,
    enabled: Boolean = true,
) {
    val characterCardsTitle = stringResource(R.string.backup_character_cards_title)
    val isBusy =
        operationState == CharacterCardOperation.EXPORTING ||
            operationState == CharacterCardOperation.IMPORTING
    val actionsEnabled = enabled && !isBusy

    KiyoriSettingsSectionCard(
        title = characterCardsTitle,
        subtitle = stringResource(R.string.backup_character_cards_subtitle),
        icon = Icons.Default.Person,
        iconTone = KiyoriSemanticTone.PURPLE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text =
                    stringResource(
                        R.string.backup_character_cards_current_count,
                        totalCharacterCardCount,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ManagementButton(
                    text = stringResource(R.string.backup_export),
                    icon = Icons.Default.CloudDownload,
                    onClick = onExport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
                ManagementButton(
                    text = stringResource(R.string.backup_import),
                    icon = Icons.Default.CloudUpload,
                    onClick = onImport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = operationState != CharacterCardOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (operationState) {
                        CharacterCardOperation.EXPORTING ->
                            OperationProgressView(
                                message = stringResource(R.string.backup_exporting, characterCardsTitle),
                            )
                        CharacterCardOperation.IMPORTING ->
                            OperationProgressView(
                                message = stringResource(R.string.backup_importing, characterCardsTitle),
                            )
                        CharacterCardOperation.EXPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_export_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudDownload,
                            )
                        CharacterCardOperation.IMPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_import_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudUpload,
                            )
                        CharacterCardOperation.FAILED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_operation_failed),
                                message = operationMessage,
                                icon = Icons.Default.Info,
                                isError = true,
                            )
                        else -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataManagementCard(
    totalChatCount: Int,
    operationState: ChatHistoryOperation,
    operationMessage: String,
    isLongTextExport: Boolean,
    longTextExportProgress: Float,
    longTextExportProcessedCharacters: Long,
    longTextExportTotalCharacters: Long,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean = true,
) {
    val chatTitle = stringResource(R.string.backup_chat_history)
    val isBusy =
        operationState == ChatHistoryOperation.EXPORTING ||
            operationState == ChatHistoryOperation.IMPORTING ||
            operationState == ChatHistoryOperation.DELETING
    val actionsEnabled = enabled && !isBusy

    KiyoriSettingsSectionCard(
        title = chatTitle,
        subtitle = stringResource(R.string.backup_chat_history_subtitle),
        icon = Icons.Default.History,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.backup_chat_current_count, totalChatCount),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ManagementButton(
                    text = stringResource(R.string.backup_export),
                    icon = Icons.Default.CloudDownload,
                    onClick = onExport,
                    enabled = actionsEnabled && totalChatCount > 0,
                    modifier = Modifier.weight(1f),
                )
                ManagementButton(
                    text = stringResource(R.string.backup_import),
                    icon = Icons.Default.CloudUpload,
                    onClick = onImport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
            }

            ManagementButton(
                text = stringResource(R.string.backup_delete_all),
                icon = Icons.Outlined.Delete,
                onClick = onDelete,
                enabled = actionsEnabled && totalChatCount > 0,
                isDestructive = true,
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedVisibility(visible = operationState != ChatHistoryOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (operationState) {
                        ChatHistoryOperation.EXPORTING ->
                            if (isLongTextExport) {
                                TextExportProgressView(
                                    progress = longTextExportProgress,
                                    processedCharacters = longTextExportProcessedCharacters,
                                    totalCharacters = longTextExportTotalCharacters,
                                )
                            } else {
                                OperationProgressView(message = stringResource(R.string.backup_exporting, chatTitle))
                            }
                        ChatHistoryOperation.IMPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_importing, chatTitle))
                        ChatHistoryOperation.DELETING ->
                            OperationProgressView(message = stringResource(R.string.backup_deleting))
                        ChatHistoryOperation.EXPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_export_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudDownload,
                            )
                        ChatHistoryOperation.IMPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_import_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudUpload,
                            )
                        ChatHistoryOperation.DELETED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_delete_success),
                                message = operationMessage,
                                icon = Icons.Outlined.Delete,
                            )
                        ChatHistoryOperation.FAILED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_operation_failed),
                                message = operationMessage,
                                icon = Icons.Default.Info,
                                isError = true,
                            )
                        else -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryManagementCard(
    totalMemoryCount: Int,
    totalLinkCount: Int,
    operationState: MemoryOperation,
    operationMessage: String,
    onExport: () -> Unit,
    onImport: () -> Unit,
    enabled: Boolean = true,
) {
    val memoryTitle = stringResource(R.string.backup_memory_library)
    val isBusy =
        operationState == MemoryOperation.EXPORTING ||
            operationState == MemoryOperation.IMPORTING
    val actionsEnabled = enabled && !isBusy

    KiyoriSettingsSectionCard(
        title = memoryTitle,
        subtitle = stringResource(R.string.backup_memory_library_subtitle),
        icon = Icons.Default.Psychology,
        iconTone = KiyoriSemanticTone.CYAN,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.backup_memory_current_count, totalMemoryCount, totalLinkCount),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ManagementButton(
                    text = stringResource(R.string.backup_export),
                    icon = Icons.Default.CloudDownload,
                    onClick = onExport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
                ManagementButton(
                    text = stringResource(R.string.backup_import),
                    icon = Icons.Default.CloudUpload,
                    onClick = onImport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = operationState != MemoryOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (operationState) {
                        MemoryOperation.EXPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_exporting, memoryTitle))
                        MemoryOperation.IMPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_importing, memoryTitle))
                        MemoryOperation.EXPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_export_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudDownload,
                            )
                        MemoryOperation.IMPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_import_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudUpload,
                            )
                        MemoryOperation.FAILED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_operation_failed),
                                message = operationMessage,
                                icon = Icons.Default.Info,
                                isError = true,
                            )
                        else -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelConfigManagementCard(
    totalConfigCount: Int,
    operationState: ModelConfigOperation,
    operationMessage: String,
    onExport: () -> Unit,
    onImport: () -> Unit,
    enabled: Boolean = true,
) {
    val modelConfigTitle = stringResource(R.string.backup_model_config)
    val isBusy =
        operationState == ModelConfigOperation.EXPORTING ||
            operationState == ModelConfigOperation.IMPORTING
    val actionsEnabled = enabled && !isBusy

    KiyoriSettingsSectionCard(
        title = modelConfigTitle,
        subtitle = stringResource(R.string.backup_model_config_subtitle),
        icon = Icons.Outlined.Settings,
        iconTone = KiyoriSemanticTone.ORANGE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.backup_model_config_current_count, totalConfigCount),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ManagementButton(
                    text = stringResource(R.string.backup_export),
                    icon = Icons.Default.CloudDownload,
                    onClick = onExport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
                ManagementButton(
                    text = stringResource(R.string.backup_import),
                    icon = Icons.Default.CloudUpload,
                    onClick = onImport,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = operationState != ModelConfigOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (operationState) {
                        ModelConfigOperation.EXPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_exporting, modelConfigTitle))
                        ModelConfigOperation.IMPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_importing, modelConfigTitle))
                        ModelConfigOperation.EXPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_export_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudDownload,
                            )
                        ModelConfigOperation.IMPORTED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_import_success),
                                message = operationMessage,
                                icon = Icons.Default.CloudUpload,
                            )
                        ModelConfigOperation.FAILED ->
                            OperationResultCard(
                                title = stringResource(R.string.backup_operation_failed),
                                message = operationMessage,
                                icon = Icons.Default.Info,
                                isError = true,
                            )
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
fun ManagementButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    isWarning: Boolean = false,
    enabled: Boolean = true,
) {
    val colors =
        when {
            isDestructive ->
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            isWarning ->
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            else -> ButtonDefaults.filledTonalButtonColors()
        }

    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        colors = colors,
        shape = KiyoriUiShapes.control,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
        Text(text)
    }
}

@Composable
fun OperationResultCard(
    title: String,
    message: String,
    icon: ImageVector,
    isError: Boolean = false,
) {
    val containerColor =
        if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        }
    val contentColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, contentColor.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.padding(top = 2.dp).size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                )
                if (message.isNotBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKiyoriSettingsColors.current.primaryText,
                    )
                }
            }
        }
    }
}

@Composable
fun OperationProgressView(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = LocalKiyoriSettingsColors.current.pageBackground,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKiyoriSettingsColors.current.primaryText,
            )
        }
    }
}

@Composable
private fun TextExportProgressView(
    progress: Float,
    processedCharacters: Long,
    totalCharacters: Long,
) {
    val percentage = (progress.coerceIn(0f, 1f) * 100).roundToInt()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = LocalKiyoriSettingsColors.current.pageBackground,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text =
                    stringResource(
                        R.string.backup_text_export_progress,
                        percentage,
                        processedCharacters,
                        totalCharacters,
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = LocalKiyoriSettingsColors.current.primaryText,
            )
        }
    }
}

@Composable
fun FaqCard(
    initiallyExpanded: Boolean = false,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.backup_faq_title),
        subtitle = stringResource(R.string.backup_faq_subtitle),
        icon = Icons.Outlined.HelpOutline,
        iconTone = KiyoriSemanticTone.BLUE,
        trailingHeader = {
            TextButton(onClick = { expanded = !expanded }) {
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
    ) {
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FaqItem(
                    question = stringResource(R.string.backup_faq_why),
                    answer = stringResource(R.string.backup_faq_why_answer),
                )
                KiyoriSettingsSectionDivider(insetStart = false)
                FaqItem(
                    question = stringResource(R.string.backup_faq_where),
                    answer = stringResource(R.string.backup_faq_where_answer),
                )
                KiyoriSettingsSectionDivider(insetStart = false)
                FaqItem(
                    question = stringResource(R.string.backup_faq_duplicate),
                    answer = stringResource(R.string.backup_faq_duplicate_answer),
                )
            }
        }
    }
}

@Composable
fun FaqItem(question: String, answer: String) {
    val colors = LocalKiyoriSettingsColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = question,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.primaryText,
        )
        Text(
            text = answer,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
    }
}
