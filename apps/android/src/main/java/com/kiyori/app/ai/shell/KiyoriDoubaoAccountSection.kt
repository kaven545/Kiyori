package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.mutateDoubaoAccount
import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.settings.SettingsTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun KiyoriDoubaoAccountRow(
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
    KiyoriAccountDirectoryRow(
        title = stringResource(R.string.kiyori_account_service_doubao),
        subtitle = stringResource(R.string.kiyori_account_service_doubao_desc),
        statusText = stringResource(status.first),
        statusStyle = status.second,
        icon = Icons.Outlined.RecordVoiceOver,
        iconTone = KiyoriSemanticTone.CYAN,
        onClick = onClick,
        modifier = modifier,
    )
}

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
        title = stringResource(R.string.kiyori_account_service_doubao),
        subtitle = stringResource(R.string.kiyori_account_service_doubao_desc),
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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ConnectedAccountDetailHero(
            icon = Icons.Outlined.RecordVoiceOver,
            iconTone = KiyoriSemanticTone.CYAN,
            title = current?.name ?: stringResource(R.string.kiyori_account_provider_doubao),
            subtitle = stringResource(R.string.kiyori_account_provider_doubao_desc),
            statusText = stringResource(status.first),
            statusStyle = status.second,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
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
            if (current == null) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { dialog = true; error = null },
                        enabled = !loading && !busy,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_account_provider_doubao_sign_in))
                    }
                }
            } else {
                KiyoriSettingsActionRow(
                    title = stringResource(R.string.kiyori_account_provider_manage_account),
                    description = "从内置浏览器一键导入或更新豆包 Cookie",
                    icon = Icons.Outlined.ManageAccounts,
                    iconTone = KiyoriSemanticTone.CYAN,
                    enabled = !busy,
                    onClick = { dialog = true; error = null },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = if (busy) "正在验证…" else "重新验证连接状态",
                    description = "校验当前豆包账号的语音识别与语音合成权限",
                    icon = Icons.Outlined.Refresh,
                    iconTone = KiyoriSemanticTone.BLUE,
                    loading = busy,
                    enabled = !busy,
                    onClick = { action { repository.credential()?.let { repository.login(it) } } },
                )
            }
        }

        if (current != null || error != null) {
            KiyoriSettingsGroupSection(title = "", description = "") {
                KiyoriSettingsActionRow(
                    title = if (current != null) "移除本地账号" else "清除无法读取的本地账号",
                    description = "删除本机加密凭据，语音识别将恢复游客模式",
                    icon = Icons.Outlined.DeleteOutline,
                    destructive = true,
                    enabled = !busy,
                    onClick = { remove = true },
                )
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
    if (dialog) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { if (!busy) { dialog = false; cookie = "" } },
            confirmDismiss = { !busy },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "连接豆包账号",
                onClose = {
                    if (!busy) {
                        cookie = ""
                        dismissDrawer()
                    }
                },
                compact = true,
                showScrollHandle = true,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "登录态仅用于豆包官网的账号验证、语音识别（STT）和网页语音合成（TTS）。网页接口受账号额度及官网规则限制。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = "方式一：从 Kiyori 内置浏览器一键导入（推荐）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    Button(
                        enabled = !busy,
                        onClick = { action { repository.importBrowser(); cookie = ""; dialog = false } },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("一键读取浏览器并登录")
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.doubao.com/chat/"), context, MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                                )
                                dialog = false
                                cookie = ""
                            } catch (failure: Exception) {
                                error = "无法打开浏览器，请从浏览器首页访问豆包"
                            }
                        },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("打开 Kiyori 浏览器登录豆包")
                    }
                    Text(
                        text = "请使用 Kiyori 普通浏览模式登录后返回一键读取；不会访问无痕模式、外部浏览器或其他应用的 Cookie。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
                    Text(
                        text = "方式二：手动粘贴 Cookie",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    SettingsTextField(
                        title = "粘贴完整 Cookie（包含 sessionid）",
                        value = cookie,
                        onValueChange = { if (it.length <= 32768) cookie = it },
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Button(
                        enabled = !busy && cookie.isNotBlank(),
                        onClick = { action { repository.login(cookie); cookie = ""; dialog = false } },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("验证 Cookie 并登录")
                    }
                }
            }
        }
    }
    if (remove) {
        KiyoriConfirmDialog(
            title = "移除本地豆包账号？",
            message = "删除本机加密凭据，语音转文字恢复未登录时的游客入口。不会退出浏览器网页。",
            confirmText = "移除",
            dismissText = "取消",
            destructive = true,
            onConfirm = { remove = false; action { repository.logout() } },
            onDismiss = { remove = false },
        )
    }
}

private fun doubaoFailureMessage(failure: Exception): String =
    failure.message?.takeIf { it.length < 140 && !it.contains("http", true) }
        ?: "豆包账号操作失败，请检查网络后重试"
