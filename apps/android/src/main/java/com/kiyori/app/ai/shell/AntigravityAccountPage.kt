package com.kiyori.app.ai.shell

import com.kiyori.app.ai.navigation.LoginBrowserPicker
import com.kiyori.app.ai.navigation.copyLoginSecret

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.integration.ai.accounts.AntigravityOverview
import com.kiyori.platform.engines.HostRuntimeProxyRelay
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors

private val AntigravityOverview.badge get() = when {
    report.busy -> AccountBadgeStyle.BRAND
    failed -> AccountBadgeStyle.ERROR
    connected -> AccountBadgeStyle.SUCCESS
    else -> AccountBadgeStyle.NEUTRAL
}

@Composable
internal fun AntigravityAccountRow(onClick: () -> Unit) {
    val state by AntigravityAccountOwner.get(LocalContext.current).overview.collectAsStateWithLifecycle()
    KiyoriAccountDirectoryRow(
        title = "Antigravity", subtitle = "使用 Google 账号登录官方运行时",
        icon = Icons.Outlined.RocketLaunch, iconTone = KiyoriSemanticTone.PURPLE,
        statusText = state.summary, statusStyle = state.badge, onClick = onClick,
    )
}

@Composable
internal fun AntigravityAccountPage() {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val colors = LocalKiyoriSettingsColors.current
    val owner = remember(context) { AntigravityAccountOwner.get(context) }
    val componentCheck = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode != Activity.RESULT_CANCELED) owner.componentChecked(it.resultCode == Activity.RESULT_OK)
    }
    val state by owner.overview.collectAsStateWithLifecycle()
    val report = state.report
    val login = report[Step.LOGIN]
    val proxy = remember(context, report.busy) { HostRuntimeProxyRelay.currentProxySummary(context) }
    var minimized by remember(report.url) { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var expanded by remember(state.failed) { mutableStateOf(state.failed) }
    var copied by remember(state) { mutableStateOf(false) }
    LaunchedEffect(owner) { owner.start(Operation.CHECK) }

    KiyoriCollapsingSettingsPage(
        title = "Antigravity", onBack = navigation.onClick, navigationIcon = navigation.icon,
    ) {
        item(key = "antigravity_account") {
            ConnectedAccountDetailHero(
                icon = Icons.Outlined.RocketLaunch, iconTone = KiyoriSemanticTone.PURPLE,
                title = "Google 账号", subtitle = "登录凭据由本机 Antigravity 管理",
                statusText = state.summary, statusStyle = state.badge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if (report.busy && report.url == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                val message = state.failure ?: report.checks.values.firstOrNull {
                    it.result == Result.FAILED || it.result == Result.RUNNING
                }?.detail ?: login.detail
                if (message.isNotEmpty()) {
                    Text(message, style = MaterialTheme.typography.bodyMedium,
                        color = if (state.failed) MaterialTheme.colorScheme.error else colors.secondaryText)
                }
                if (report.busy) {
                    if (report.url != null) {
                        Button({ minimized = false }, Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                            Text("继续 Google 授权")
                        }
                    }
                    TextButton(onClick = owner::cancel) { Text(if (report.url != null) "取消登录" else "取消") }
                } else {
                    if (state.failure == null && (report.canLogin || login.result == Result.FAILED)) {
                        Button({ owner.start(Operation.LOGIN) }, Modifier.fillMaxWidth()) {
                            Text(if (login.result == Result.FAILED) "重试 Google 登录" else "使用 Google 账号登录")
                        }
                    }
                    if (state.canCheckComponent) {
                        Button({ owner.openComponentCheck { componentCheck.launch(it) } }, Modifier.fillMaxWidth()) {
                            Text("启动配套组件并复查")
                        }
                    }
                    OutlinedButton({ owner.start(Operation.CHECK) }, Modifier.fillMaxWidth()) { Text("重新检查") }
                    if (state.connected) {
                        TextButton({ confirmLogout = true }) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        item(key = "antigravity_diagnostics") {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = KiyoriUiShapes.card, color = colors.cardBackground) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val passed = Step.entries.count { report[it].result == Result.PASSED }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("运行时自检 · $passed/${Step.entries.size}", style = MaterialTheme.typography.titleMedium)
                            Text(state.component, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起详情" else "查看详情")
                        }
                    }
                    if (expanded) for (step in Step.entries) {
                        HorizontalDivider()
                        val check = report[step]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(step.label, Modifier.weight(1f))
                            Text(check.result.label, style = MaterialTheme.typography.labelLarge,
                                color = when (check.result) {
                                    Result.FAILED -> MaterialTheme.colorScheme.error
                                    Result.PASSED -> MaterialTheme.colorScheme.primary
                                    else -> colors.secondaryText
                                })
                        }
                        if (check.detail.isNotBlank() && check.result != Result.FAILED) {
                            Text(check.detail, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                    }
                    HorizontalDivider()
                    Text("网络跟随内置浏览器", style = MaterialTheme.typography.titleSmall)
                    Text(proxy, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    if (expanded && state.route != "跟随内置浏览器") {
                        Text(state.route, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                    if (expanded) TextButton(onClick = {
                        context.copyPlainTextToClipboard("Antigravity", state.diagnostic())
                        copied = true
                    }) { Text(if (copied) "已复制" else "复制脱敏诊断") }
                }
            }
        }
        item {
            Text("登录后将创建空会话验证连接，不发送聊天消息。聊天引擎暂未开放。",
                Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
    }

    report.url?.let { link -> AuthorizationDialog(link, owner, minimized) { minimized = true } }
    if (confirmLogout) KiyoriConfirmDialog(
        title = "退出 Antigravity 登录？", message = "将退出此配套组件中的 Google 账号，不影响其他应用。",
        confirmText = "退出登录", destructive = true,
        onConfirm = { confirmLogout = false; owner.start(Operation.LOGOUT) },
        onDismiss = { confirmLogout = false },
    )
}

@Composable
private fun AuthorizationDialog(link: String, owner: AntigravityAccountOwner, minimized: Boolean, onMinimize: () -> Unit) {
    val context = LocalContext.current
    var code by remember(link) { mutableStateOf("") }
    var picking by remember(link) { mutableStateOf(false) }
    var message by remember(link) { mutableStateOf<String?>(null) }
    var opened by remember(link) { mutableStateOf(false) }
    if (minimized) return
    KiyoriAlertDialog(
        title = { Text("Google 授权") },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false),
        onDismissRequest = onMinimize,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("在 Google 页面完成授权，复制一次性授权码后返回。授权限时 15 分钟。")
                OutlinedButton({ picking = true }, Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                    Text(if (opened) "重新打开授权网页" else "打开 Google 授权网页")
                }
                Text("网页使用所选浏览器的网络，凭据交换跟随 Kiyori 内置浏览器代理。",
                    style = MaterialTheme.typography.bodySmall)
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                OutlinedTextField(
                    value = code, onValueChange = { code = it.trim().take(4096) }, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(if (code.isNotEmpty() && !LoginInput.validCode(code)) "请只粘贴授权码，不要粘贴网址" else "仅限本人使用，请勿分享") },
                    label = { Text("一次性授权码") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = code.isNotEmpty() && !LoginInput.validCode(code),
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )
            }
        },
        confirmButton = {
            Button({ owner.submit(code); code = "" }, shape = KiyoriUiShapes.control, enabled = LoginInput.validCode(code)) { Text("提交并验证") }
        },
        dismissButton = { TextButton(onMinimize) { Text("稍后继续") } },
    )
    if (picking) LoginBrowserPicker(
        onDismiss = { picking = false },
        onSelect = { browser ->
            picking = false
            message = try {
                require(LoginInput.challenge(link) == link)
                context.startActivity(browser.intent(link))
                opened = true
                null
            } catch (_: RuntimeException) { "授权页打开失败，请重新选择浏览器" }
        },
        onCopyLink = {
            picking = false
            message = if (context.copyLoginSecret("Google 授权链接", link)) "链接已复制，请在可信浏览器中打开" else "无法复制，请重新选择浏览器"
        },
    )
}
