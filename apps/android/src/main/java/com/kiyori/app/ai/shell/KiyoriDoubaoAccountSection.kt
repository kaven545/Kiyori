package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.mutateDoubaoAccount
import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.settings.SettingsTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun KiyoriDoubaoAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { DoubaoAccountRepository.getInstance(context.applicationContext) }
    val account by repository.account.collectAsState()
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        try {
            mutateDoubaoAccount(repository) { repository.load() }
            loadFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }
    val status = when {
        loading -> R.string.kiyori_account_connection_status_loading to AccountBadgeStyle.NEUTRAL
        loadFailed && account == null -> R.string.kiyori_account_connection_status_failed to AccountBadgeStyle.ERROR
        account != null -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_provider_doubao),
        subtitle = account?.name ?: stringResource(R.string.kiyori_account_provider_doubao_desc),
        statusText = stringResource(status.first),
        statusStyle = status.second,
        icon = Icons.Outlined.RecordVoiceOver,
        iconTone = KiyoriSemanticTone.CYAN,
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriDoubaoAccountSection() {
    val context = LocalContext.current
    val repository = remember(context) { DoubaoAccountRepository.getInstance(context) }
    val account by repository.account.collectAsState()
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 凭据只保留在当前输入会话，禁止 SavedState、rememberSaveable 或剪贴板回显。
    var cookie by remember { mutableStateOf("") }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { mutateDoubaoAccount(repository, block) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = doubaoFailureMessage(failure) }
            finally { busy = false }
        }
    }
    LaunchedEffect(repository) {
        try {
            mutateDoubaoAccount(repository) { repository.load() }
            loadFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            loadFailed = true
            error = doubaoFailureMessage(failure)
        } finally {
            loading = false
        }
    }
    val current = account
    val colors = LocalKiyoriSettingsColors.current
    val status = when {
        loading -> R.string.kiyori_account_connection_status_loading to AccountBadgeStyle.NEUTRAL
        loadFailed && current == null -> R.string.kiyori_account_connection_status_failed to AccountBadgeStyle.ERROR
        current != null -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConnectedAccountDetailHero(
            icon = Icons.Outlined.RecordVoiceOver,
            iconTone = KiyoriSemanticTone.CYAN,
            title = current?.name ?: stringResource(R.string.kiyori_account_provider_doubao),
            subtitle = stringResource(R.string.kiyori_account_provider_doubao_desc),
            statusText = stringResource(status.first),
            statusStyle = status.second,
        ) {
            current?.let {
                Text(
                    text = "上次验证：${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(it.verifiedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        KiyoriSettingsGroupSection(
            title = stringResource(R.string.kiyori_account_detail_actions_title),
            description = "",
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (current == null) {
                    Button(
                        onClick = { dialog = true; error = null },
                        enabled = !loading && !busy,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.kiyori_account_provider_doubao_sign_in))
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { dialog = true; error = null },
                            enabled = !busy,
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text(stringResource(R.string.kiyori_account_provider_manage_account))
                        }
                        TextButton(
                            onClick = { action { repository.credential()?.let { repository.login(it) } } },
                            enabled = !busy,
                        ) { Text(if (busy) "正在验证…" else "重新验证登录") }
                        TextButton(
                            onClick = { remove = true },
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("移除本地账号") }
                    }
                }
                if (error != null && current == null) {
                    TextButton(
                        onClick = { remove = true },
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("清除无法读取的本地账号") }
                }
            }
        }

        KiyoriSettingsGroupSection(
            title = stringResource(R.string.kiyori_account_detail_about_title),
            description = "",
        ) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.kiyori_account_provider_doubao_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                Text(
                    stringResource(R.string.kiyori_account_detail_local_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
    }
    if (dialog) KiyoriAlertDialog(onDismissRequest = { if (!busy) { dialog = false; cookie = "" } }, title = { Text("登录豆包") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("登录态仅用于豆包官网的账号验证、语音识别和语音合成。网页接口受账号额度及官网规则限制。", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = !busy, onClick = { action { repository.importBrowser(); cookie = ""; dialog = false } }) { Text("一键读取浏览器并登录") }
            TextButton(enabled = !busy, onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.doubao.com/chat/"), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    dialog = false; cookie = ""
                } catch (failure: Exception) { error = "无法打开浏览器，请从浏览器首页访问豆包" }
            }) { Text("打开 Kiyori 浏览器登录豆包") }
            Text("请使用 Kiyori 普通浏览模式登录后返回一键读取；不会访问无痕模式、外部浏览器或其他应用的 Cookie。", style = MaterialTheme.typography.bodySmall)
            SettingsTextField(title = "粘贴完整 Cookie（包含 sessionid）", value = cookie,
                onValueChange = { if (it.length <= 32768) cookie = it }, enabled = !busy, visualTransformation = PasswordVisualTransformation())
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(onClick = { action { repository.login(cookie); cookie = ""; dialog = false } }, enabled = !busy && cookie.isNotBlank()) { Text("验证并登录") } },
        dismissButton = { TextButton(onClick = { dialog = false; cookie = "" }, enabled = !busy) { Text("关闭") } })
    if (remove) KiyoriAlertDialog(onDismissRequest = { remove = false }, title = { Text("移除本地豆包账号？") }, text = { Text("删除本机加密凭据，语音转文字恢复未登录时的游客入口。不会退出浏览器网页。") },
        confirmButton = { TextButton(onClick = { remove = false; action { repository.logout() } }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("移除") } }, dismissButton = { TextButton(onClick = { remove = false }) { Text("取消") } })
}

private fun doubaoFailureMessage(failure: Exception): String =
    failure.message?.takeIf { it.length < 140 && !it.contains("http", true) }
        ?: "豆包账号操作失败，请检查网络后重试"
