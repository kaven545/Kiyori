package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.capability.engines.WorkspaceMutationOutcome
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriOutlinedTextField

/**
 * Shared baseline-verified text editor panel keyed cleanly by edit session identity.
 *
 * When a concurrent external modification is detected via [WorkspaceChangesEngine.saveEditedFileVerified],
 * renders an explicit conflict banner offering "重新加载最新内容" or "另存为副本" instead of silently
 * overwriting disk state.
 */
@Composable
internal fun WorkspaceTextEditorPanel(
    fileName: String,
    draftText: String,
    onDraftChange: (String) -> Unit,
    conflictOutcome: WorkspaceMutationOutcome.Conflict?,
    saveErrorMessage: String?,
    onReloadLatest: () -> Unit,
    onSaveConflictCopy: (() -> Unit)? = null,
    onDismissError: () -> Unit = {},
    codeEditorSlot: (@Composable (code: String, fileName: String, onCodeChange: (String) -> Unit, modifier: Modifier) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (conflictOutcome != null) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "文件已被外部修改，已阻止覆盖保存",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = "你可以重新加载磁盘中的最新版本，或将当前草稿另存为副本。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = onReloadLatest) {
                            Text("加载最新内容")
                        }
                        if (onSaveConflictCopy != null) {
                            OutlinedButton(onClick = onSaveConflictCopy) {
                                Text("另存为副本")
                            }
                        }
                    }
                }
            }
        } else if (!saveErrorMessage.isNullOrBlank()) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = saveErrorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismissError) {
                        Text("关闭")
                    }
                }
            }
        }

        if (codeEditorSlot != null) {
            codeEditorSlot(
                draftText,
                fileName,
                onDraftChange,
                Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            KiyoriOutlinedTextField(
                value = draftText,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
            )
        }
    }
}
