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
    val destination = state.archiveDestination ?: state.archiveSourceDirectory ?: state.location
    val sourceDirectoryTarget = state.archiveSourceDirectory ?: state.location
    val other = manager.otherArchiveLocation()
    val compatible = fileManagerIsLocal(other.environment) || other.environment == "linux"
    val maxPwdLen = com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH
    val passwordTooLong = state.archivePassword.length > maxPwdLen || state.archivePasswordConfirmation.length > maxPwdLen
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FileManagerLocationCard("保存到", destination)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ manager.updateArchiveAction(destination = sourceDirectoryTarget) }, enabled = enabled) {
                Text(if (state.archiveFromPreview) "外层压缩包目录" else "源目录")
            }
            OutlinedButton({ manager.updateArchiveAction(destination = other) }, enabled = enabled && compatible) { Text("另一窗口路径") }
            OutlinedButton({ picker = true }, enabled = enabled) { Text("选择手机路径") }
        }
        if (state.kind == FileManagerActionKind.EXTRACT) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.kiyori.ui.components.KiyoriCapsuleChip(label = "解压到当前目录", selected = state.archiveIntoDirectory, enabled = enabled, onClick = { manager.updateArchiveAction(intoDirectory = true) })
                com.kiyori.ui.components.KiyoriCapsuleChip(label = "新建文件夹", selected = !state.archiveIntoDirectory, enabled = enabled, onClick = { manager.updateArchiveAction(intoDirectory = false) })
            }
            if (!state.archiveFromPreview) {
                ArchiveCheck(state.archiveDeleteSource, "解压后删除源压缩包", enabled) { manager.updateArchiveAction(deleteSource = it) }
            }
        }
        ArchivePasswordField(state.archivePassword, { manager.updateArchiveAction(password = it) }, enabled,
            if (state.kind == FileManagerActionKind.ZIP) "密码（可选）" else "密码（留空自动匹配）")
        if (state.kind == FileManagerActionKind.ZIP && state.archivePassword.isNotEmpty()) {
            ArchivePasswordField(state.archivePasswordConfirmation, { manager.updateArchiveAction(confirmation = it) }, enabled, "确认密码")
            if (state.archivePassword != state.archivePasswordConfirmation) Text("两次密码不一致", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (passwordTooLong) {
            Text("密码长度不能超过 $maxPwdLen 个字符，请缩短后再确认", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (state.archivePassword.isNotEmpty())
            ArchiveCheck(state.archiveRememberPassword, "保存到密码箱", enabled) { manager.updateArchiveAction(remember = it) }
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
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) { Text("从密码箱选择") }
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
        KiyoriAlertDialog(onDismissRequest = { dismissed = true; session.clearPendingEntry() },
            properties = DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            title = { Text("压缩包需要密码") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.name)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                ArchivePasswordField(state.password, session::password)
                if (state.password.length > com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH) {
                    Text(
                        "密码长度不能超过 ${com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH} 个字符",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                ArchiveCheck(state.rememberPassword, "打开文件或解压成功后保存密码", onChange = session::remember)
                TextButton(
                    onClick = {
                        manager.archiveVaultOnUsePassword = { selected -> session.password(selected) }
                        manager.archiveVaultVisible = true
                    },
                ) { Text("从密码管理箱选择") }
            } },
            confirmButton = {
                TextButton(
                    onClick = session::load,
                    enabled = state.password.length <= com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH,
                ) { Text("打开") }
            },
            dismissButton = { TextButton({ dismissed = true; session.clearPendingEntry() }) { Text("取消") } })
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
