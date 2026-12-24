package com.kiyori.app.ai.shell

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.AttemptState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException

@Composable
internal fun KiyoriCodexAccountRow(
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val owner = remember(context) { EngineAssembly.getInstance(context).managedCodexOwner }
    val codex by owner.overview.collectAsStateWithLifecycle()
    val authorizedCount = codex.directory.records.count { it.authorized }
    val (statusText, statusStyle) = when {
        codex.storageFailed ->
            stringResource(R.string.kiyori_account_connection_status_failed) to AccountBadgeStyle.ERROR
        codex.isBusy || codex.pendingUserCode != null ->
            stringResource(R.string.kiyori_account_connection_status_authorizing) to AccountBadgeStyle.BRAND
        authorizedCount > 0 ->
            stringResource(R.string.kiyori_account_status_count, authorizedCount) to AccountBadgeStyle.SUCCESS
        codex.directory.records.any { it.logoutPendingRemoteConfirm } ->
            stringResource(R.string.kiyori_account_status_logout_pending) to AccountBadgeStyle.WARNING
        else ->
            stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
    }
    KiyoriAccountDirectoryRow(
        title = stringResource(R.string.kiyori_account_service_codex),
        subtitle = stringResource(R.string.kiyori_account_service_codex_desc),
        statusText = statusText,
        statusStyle = statusStyle,
        painter = painterResource(R.drawable.ic_account_openai),
        iconTone = KiyoriSemanticTone.GREEN,
        onClick = onClick,
    )
}

@Composable
internal fun KiyoriDeepSeekAccountRow(
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.deepSeek.collectAsStateWithLifecycle()
    LaunchedEffect(directory) {
        try {
            val count = directory.deepSeekApiProjection.listConfigs().size
            directory.deepSeekBridge.updateApiConfigCount(count)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Keep existing projected count on transient read failures.
        }
    }
    val active = overview.activeRegistration
    val (statusText, statusStyle) = when {
        overview.busy ->
            stringResource(R.string.kiyori_account_connection_status_verifying) to AccountBadgeStyle.BRAND
        active != null && active.hasInferenceGrant ->
            stringResource(R.string.kiyori_account_connection_status_connected) to AccountBadgeStyle.SUCCESS
        active != null && active.identity == IdentityState.REAUTH_REQUIRED ->
            stringResource(R.string.kiyori_account_connection_status_reauth) to AccountBadgeStyle.WARNING
        overview.hostAvailable ->
            stringResource(R.string.kiyori_account_status_pending_login) to AccountBadgeStyle.WARNING
        overview.apiConfigCount > 0 ->
            stringResource(R.string.kiyori_account_status_api_short) to AccountBadgeStyle.BRAND
        else ->
            stringResource(R.string.kiyori_account_status_unpaired) to AccountBadgeStyle.NEUTRAL
    }
    KiyoriAccountDirectoryRow(
        title = stringResource(R.string.kiyori_account_service_deepseek_harness),
        subtitle = stringResource(R.string.kiyori_account_service_deepseek_desc),
        statusText = statusText,
        statusStyle = statusStyle,
        painter = painterResource(R.drawable.ic_account_deepseek),
        iconTone = KiyoriSemanticTone.BLUE,
        onClick = onClick,
    )
}

@Composable
internal fun AccountLabelDialog(
    initial: String,
    title: String,
    allowEmpty: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var label by remember(initial) { mutableStateOf(initial) }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            KiyoriOutlinedTextField(
                value = label,
                onValueChange = { label = it.take(40) },
                singleLine = true,
                colors = kiyoriSettingsOutlinedTextFieldColors(),
                label = { Text("本机备注") },
                supportingText = { Text("仅在本机显示，请勿填写密码或密钥") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(label.trim()) },
                enabled = allowEmpty || label.isNotBlank(),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun AccountRemovalDialog(
    remove: Boolean,
    title: String,
    effect: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val action = if (remove) "移除账号" else "退出登录"
    KiyoriConfirmDialog(
        title = "$action · $title",
        message = effect + if (remove) "同时删除本机账号记录和备注。" else "账号记录和备注会保留。",
        confirmText = action,
        dismissText = "取消",
        destructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
