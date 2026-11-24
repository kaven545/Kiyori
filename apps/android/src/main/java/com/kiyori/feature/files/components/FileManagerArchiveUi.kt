package com.kiyori.feature.files.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.kiyori.feature.files.CategoryDestinationPicker
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerActionState
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.fileManagerIsLocal
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField

@Composable
internal fun ArchivePasswordField(value: String, onChange: (String) -> Unit, enabled: Boolean = true,
    label: String = "密码（留空自动匹配密码箱）") {
    var visible by remember { mutableStateOf(false) }
    KiyoriOutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, enabled = enabled,
        singleLine = true, visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
        trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            if (visible) "隐藏密码" else "显示密码") } })
}

@Composable
internal fun ArchiveCheck(value: Boolean, label: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value, enabled = enabled, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(value, null, enabled = enabled); Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerArchiveActionOptions(manager: FileManagerViewModel, state: FileManagerActionState) {
    var picker by remember(state.id) { mutableStateOf(false) }
    val enabled = !state.running && !state.unknown && state.results.isEmpty()
    val destination = state.archiveDestination ?: state.location
    val other = manager.otherArchiveLocation()
    val compatible = fileManagerIsLocal(other.environment) || other.environment == "linux"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FileManagerLocationCard("保存到", destination)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ manager.updateArchiveAction(destination = state.location) }, enabled = enabled) { Text("源目录") }
            OutlinedButton({ manager.updateArchiveAction(destination = other) }, enabled = enabled && compatible) { Text("另一窗口路径") }
            OutlinedButton({ picker = true }, enabled = enabled) { Text("选择手机路径") }
        }
        if (state.kind == FileManagerActionKind.EXTRACT) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(state.archiveIntoDirectory, { manager.updateArchiveAction(intoDirectory = true) }, enabled = enabled, label = { Text("解压到当前目录") })
                FilterChip(!state.archiveIntoDirectory, { manager.updateArchiveAction(intoDirectory = false) }, enabled = enabled, label = { Text("解压到文件夹") })
            }
            Text(if (state.archiveIntoDirectory) "直接放入上方目标目录；遇到同名项目整包停止，不合并或覆盖。" else "在上方目标目录中创建新文件夹，保留压缩包目录结构。",
                style = MaterialTheme.typography.bodySmall)
            ArchiveCheck(state.archiveDeleteSource, "解压后删除源文件（移至回收站）", enabled) { manager.updateArchiveAction(deleteSource = it) }
        }
        ArchivePasswordField(state.archivePassword, { manager.updateArchiveAction(password = it) }, enabled,
            if (state.kind == FileManagerActionKind.ZIP) "设置 ZIP 密码（留空不加密）" else "密码（留空自动匹配密码箱）")
        if (state.kind == FileManagerActionKind.ZIP && state.archivePassword.isNotEmpty()) {
            ArchivePasswordField(state.archivePasswordConfirmation, { manager.updateArchiveAction(confirmation = it) }, enabled, "确认 ZIP 密码")
            if (state.archivePassword != state.archivePasswordConfirmation) Text("两次输入的密码需一致", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (state.archivePassword.isNotEmpty())
            ArchiveCheck(state.archiveRememberPassword, "成功后保存到密码管理箱", enabled) { manager.updateArchiveAction(remember = it) }
        Text(if (state.kind == FileManagerActionKind.ZIP) "支持 ZIP；密码保护使用 AES-256。请妥善保存密码。" else
            "自动尝试符合文件名条件的已有密码。格式、加密方式或分卷不受支持时会明确提示。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(
            onClick = {
                manager.archiveVaultOnUsePassword = { selected ->
                    if (state.kind == FileManagerActionKind.ZIP) {
                        manager.updateArchiveAction(password = selected, confirmation = selected)
                    } else {
                        manager.updateArchiveAction(password = selected)
                    }
                }
                manager.archiveVaultVisible = true
            },
            enabled = enabled,
        ) { Text("管理或选用已有密码") }
    }
    if (picker) CategoryDestinationPicker("/", false, { picker = false }, title = "选择归档保存路径",
        onChoose = { manager.updateArchiveAction(destination = FileManagerLocation(it, null)); picker = false },
        initialPath = if (fileManagerIsLocal(destination.environment)) destination.path else manager.initialPath)
}

/** 仅承载密码表单，归档列表始终使用主页面原有双窗格。 */
@Composable
internal fun FileManagerArchivePrompts(manager: FileManagerViewModel) {
    val session = manager.archiveSession
    val state = session.state
    var dismissed by remember(session, state?.location, session.requestVersion) { mutableStateOf(false) }
    if (manager.isBrowsingArchive && state?.needsPassword == true && !state.loading && !dismissed) {
        KiyoriAlertDialog(onDismissRequest = { dismissed = true },
            properties = DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            title = { Text("压缩包需要密码") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.name)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                ArchivePasswordField(state.password, session::password)
                ArchiveCheck(state.rememberPassword, "打开文件或解压成功后保存密码", onChange = session::remember)
                TextButton(
                    onClick = {
                        manager.archiveVaultOnUsePassword = { selected -> session.password(selected) }
                        manager.archiveVaultVisible = true
                    },
                ) { Text("从密码管理箱选择") }
            } },
            confirmButton = { TextButton(session::load) { Text("打开") } },
            dismissButton = { TextButton({ dismissed = true }) { Text("取消") } })
    }
    if (manager.archiveVaultVisible) {
        ArchivePasswordVaultDialog(
            onDismiss = {
                manager.archiveVaultVisible = false
                manager.archiveVaultOnUsePassword = null
            },
            onUsePassword = manager.archiveVaultOnUsePassword,
        )
    }
}
