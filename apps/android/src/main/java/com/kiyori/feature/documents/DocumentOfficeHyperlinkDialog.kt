package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 仅持有超链接插入表单；链接合法性与命令完成回执由命令校验层与 Writer 队列负责。 */
@Composable
internal fun DocumentOfficeHyperlinkDialog(workspace: DocumentWorkspace, onDismiss: () -> Unit) {
    var displayText by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("https://") }
    var submitting by remember { mutableStateOf(false) }
    val normalizedUrl = remember(urlInput) {
        val trimmed = urlInput.trim()
        runCatching { documentWebLink(trimmed) }.getOrNull()
    }
    val textValid = displayText.isNotBlank() && displayText.length <= 1024 && displayText.none { it == '\n' || it == '\r' || it == '\u0000' }
    val urlValid = normalizedUrl != null && normalizedUrl.length <= 4096
    val valid = textValid && urlValid
    val enabled = !submitting && !workspace.busy
    KiyoriAlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("插入超链接") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "在原生光标处插入 HTTP(S) 超链接，插入后可通过撤销恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KiyoriOutlinedTextField(
                    value = displayText,
                    onValueChange = { if (it.length <= 1024 && '\u0000' !in it) displayText = it.replace('\n', ' ').replace('\r', ' ') },
                    label = { Text("显示文字") },
                    placeholder = { Text("例如：参考资料") },
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                KiyoriOutlinedTextField(
                    value = urlInput,
                    onValueChange = { if (it.length <= 4096 && '\u0000' !in it) urlInput = it },
                    label = { Text("链接地址（http:// 或 https://）") },
                    singleLine = true,
                    enabled = enabled,
                    isError = urlInput.isNotBlank() && urlInput != "https://" && !urlValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = enabled && valid,
                onClick = {
                    val safeUrl = normalizedUrl ?: return@TextButton
                    if (submitting || workspace.busy || !valid) return@TextButton
                    submitting = true
                    val accepted = workspace.executeOfficeCommand(
                        ".uno:SetHyperlink",
                        mapOf(
                            "Hyperlink.Text" to DocumentOfficeArgument.Text(displayText.trim()),
                            "Hyperlink.URL" to DocumentOfficeArgument.Text(safeUrl),
                        ),
                    ) { failure ->
                        submitting = false
                        if (failure == null) onDismiss()
                    }
                    if (!accepted) submitting = false
                },
            ) { Text(if (submitting) "正在插入…" else "插入") }
        },
        dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") } },
    )
}
