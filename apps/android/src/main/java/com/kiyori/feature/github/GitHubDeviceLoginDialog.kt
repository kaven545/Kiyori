package com.kiyori.feature.github

import com.kiyori.ui.components.accounts.AccountSite
import com.kiyori.ui.components.accounts.LocalAccountWeb
import com.kiyori.ui.components.accounts.DeviceCodeActions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.integration.ai.github.GitHubDeviceLoginState
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import kotlinx.coroutines.launch

@Composable
internal fun GitHubDeviceLoginDialog(onDismissRequest: () -> Unit, onLoginSuccess: (() -> Unit)?) {
    val context = LocalContext.current
    val coordinator = remember(context) { GitHubOAuthCoordinator(context) }
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context) }
    val web = LocalAccountWeb.current
    val state by auth.deviceLoginState.collectAsState()
    GitHubDeviceLoginDialogContent(
        state = state,
        onDismissRequest = onDismissRequest,
        onLoginSuccess = onLoginSuccess,
        onOpenBrowser = { requireNotNull(web).open(AccountSite.GITHUB) },
        onCancelLogin = { coordinator.cancelDeviceLogin() },
        onRestartLogin = { coordinator.startDeviceLogin() },
    )
}

@Composable
internal fun GitHubDeviceLoginDialogContent(
    state: GitHubDeviceLoginState,
    onDismissRequest: () -> Unit,
    onLoginSuccess: (() -> Unit)?,
    onOpenBrowser: (String) -> Unit,
    onCancelLogin: suspend () -> Unit,
    onRestartLogin: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    val dismiss by rememberUpdatedState(onDismissRequest)
    val loginSuccess by rememberUpdatedState(onLoginSuccess)
    var cancelling by remember { mutableStateOf(false) }
    val running = state.running

    // 这里只观察结果；弹窗收起或销毁不影响账号 owner 持有的轮询。
    LaunchedEffect(state.completed) {
        if (state.completed) { loginSuccess?.invoke(); dismiss() }
    }

    fun cancel() {
        if (cancelling) return
        cancelling = true
        scope.launch {
            try { onCancelLogin(); dismiss() }
            finally { cancelling = false }
        }
    }

    KiyoriAlertDialog(
        // 返回键/阴影只收起展示；只有明确点击“取消登录”才停止授权。
        onDismissRequest = { if (!cancelling) dismiss() },
        properties = DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn,
            dismissOnBackPress = !cancelling,
            dismissOnClickOutside = !cancelling,
        ),
        title = { Text("GitHub 验证码授权", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("在 GitHub 官方页面输入下面的验证码，核对应用和权限后确认。授权完成后返回 Kiyori，此页面会自动更新。")
                state.challenge?.let { value ->
                    // 与轮询使用同一单调时钟和截止时间，重新展开不会重置有效期。
                    fun secondsLeft() = ((value.deadlineMs - System.nanoTime() / 1_000_000 + 999) / 1000).coerceAtLeast(0)
                    val seconds by produceState(secondsLeft(), value) {
                        while (this.value > 0) {
                            kotlinx.coroutines.delay(1000)
                            this.value = secondsLeft()
                        }
                    }
                    DeviceCodeActions(
                        value.userCode, AccountSite.GITHUB, "剩余 ${seconds / 60} 分 ${seconds % 60} 秒",
                        enabled = seconds > 0 && running && !cancelling && value.verificationUri == AccountSite.GITHUB.url,
                        onOpen = onOpenBrowser,
                    )
                }
                AnimatedVisibility(
                    visible = running,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(if (state.challenge == null) "正在获取验证码…" else "正在等待 GitHub 授权…")
                    }
                }
                AnimatedVisibility(
                    visible = state.problem != null,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    state.problem?.let {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                it.publicMessage,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                Text("在普通标签完成授权，点左上角返回。收起弹窗后仍会等待，只有取消登录才会停止。", style = MaterialTheme.typography.bodySmall)
                Text("取消、失败或验证码过期均保留原账号。重新获取会使本机此前的登录会话失效。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (!running) {
                KiyoriDialogConfirmButton(
                    text = "重新获取验证码",
                    enabled = !cancelling,
                    onClick = {
                        scope.launch { onRestartLogin() }
                    },
                )
            }
        },
        dismissButton = {
            KiyoriDialogDismissButton(
                text = if (running) "取消登录" else "关闭",
                enabled = !cancelling,
                onClick = { cancel() },
            )
        },
    )
}
