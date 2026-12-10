package com.kiyori.feature.demo.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton

/** Command result dialog that shows command execution output with scrollable content */
@Composable
fun CommandResultDialog(
        showDialog: Boolean,
        onDismiss: () -> Unit,
        title: String,
        content: String,
        context: Context,
        isExecuting: Boolean = false,
        showButtons: Boolean = true,
        allowCopy: Boolean = true
) {
    if (showDialog) {
        val reducedMotion = rememberKiyoriReducedMotion()
        var copied by remember(content) { mutableStateOf(false) }
        var copyError by remember(content) { mutableStateOf<String?>(null) }

        KiyoriAlertDialog(
                onDismissRequest = { if (showButtons && !isExecuting) onDismiss() },
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        AnimatedVisibility(
                            visible = isExecuting,
                            enter = KiyoriMotion.panelEnter(reducedMotion),
                            exit = KiyoriMotion.panelExit(reducedMotion),
                        ) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .heightIn(min = 150.dp, max = 350.dp)
                                .fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                            ) {
                                item {
                                    if (allowCopy) {
                                        SelectionContainer {
                                            Text(
                                                text = content,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = content,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                        AnimatedVisibility(
                            visible = copyError != null,
                            enter = KiyoriMotion.panelEnter(reducedMotion),
                            exit = KiyoriMotion.panelExit(reducedMotion),
                        ) {
                            copyError?.let { errorText ->
                                Text(
                                    text = errorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    if (showButtons && !isExecuting) {
                        KiyoriDialogConfirmButton(
                            text = stringResource(R.string.dialog_confirm),
                            onClick = onDismiss,
                        )
                    }
                },
                dismissButton = {
                    if (showButtons && !isExecuting && allowCopy) {
                        KiyoriDialogDismissButton(
                            text = stringResource(
                                if (copied) R.string.kiyori_dialog_copied else R.string.dialog_copy,
                            ),
                            onClick = {
                                try {
                                    context.copyPlainTextToClipboard(
                                        context.getString(R.string.dialog_command_result),
                                        content,
                                    )
                                    copied = true
                                    copyError = null
                                } catch (e: Exception) {
                                    copyError = context.getString(R.string.dialog_copy_failed, e.message ?: "")
                                }
                            },
                        )
                    }
                },
                properties =
                        DialogProperties(
                                dismissOnBackPress = showButtons && !isExecuting,
                                dismissOnClickOutside = showButtons && !isExecuting,
                                usePlatformDefaultWidth = false,
                        ),
                modifier = Modifier
                    .safeDrawingPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth(0.95f)
        )
    }
}

/** Error card that displays when a feature requires permissions that aren't granted */
@Composable
fun FeatureErrorCard(message: String) {
    Card(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.card,
            colors =
                    CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                    )
    ) {
        Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(16.dp)
        )
    }
}

/** Sample commands card that displays a list of example commands the user can tap */
@Composable
fun SampleCommandsCard(commands: List<Pair<String, String>>, onCommandSelected: (String) -> Unit) {
    val surfaces = kiyoriSurfaceColors()
    Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            shape = KiyoriUiShapes.card,
            colors =
                    CardDefaults.cardColors(
                            containerColor = surfaces.card
                    )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.dialog_select_sample_command),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(modifier = Modifier.height(8.dp))

            commands.forEach { (command, description) ->
                OutlinedButton(
                        onClick = { onCommandSelected(command) },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(vertical = 4.dp)
                ) {
                    Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.Start
                    ) {
                        Text(description, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            command,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
