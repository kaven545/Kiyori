package com.kiyori.feature.files.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.fileManagerNameError
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 单一提交入口；失败保留输入，布局随字体增长。 */
@Composable
fun FileManagerNewEntryDialog(
    showDialog: Boolean,
    entryName: String,
    onEntryNameChange: (String) -> Unit,
    onCreateFile: () -> Unit,
    onCreateFolder: () -> Unit,
    onDismiss: () -> Unit,
    isCreating: Boolean,
    error: String?,
    unknown: Boolean,
    location: FileManagerLocation? = null,
) {
    if (!showDialog) return
    var folder by rememberSaveable { mutableStateOf(true) }
    val validation = fileManagerNameError(entryName)
    KiyoriAlertDialog(
        onDismissRequest = { if (!isCreating) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !isCreating, dismissOnClickOutside = false),
        title = { Text("新建") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                location?.let { FileManagerLocationCard("目录", it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.kiyori.ui.components.KiyoriCapsuleChip(label = "文件夹", selected = folder, enabled = !isCreating && !unknown, onClick = { folder = true })
                    com.kiyori.ui.components.KiyoriCapsuleChip(label = "空白文件", selected = !folder, enabled = !isCreating && !unknown, onClick = { folder = false })
                }
                val err = error ?: if (entryName.isNotEmpty()) validation else null
                KiyoriOutlinedTextField(
                    value = entryName,
                    onValueChange = onEntryNameChange,
                    enabled = !isCreating && !unknown,
                    label = { Text(if (folder) "文件夹名称" else "文件名（含扩展名）") },
                    supportingText = err?.let { msg -> { Text(msg) } },
                    isError = err != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (!isCreating && !unknown && validation == null) { if (folder) onCreateFolder() else onCreateFile() }
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isCreating && !unknown && validation == null,
                onClick = { if (folder) onCreateFolder() else onCreateFile() },
            ) { Text(if (isCreating) "创建中…" else "创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !isCreating) { Text(if (unknown) "关闭" else "取消") } },
    )
}
