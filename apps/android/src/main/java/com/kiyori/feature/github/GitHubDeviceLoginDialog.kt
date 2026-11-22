package com.kiyori.feature.github

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.kiyori.integration.ai.github.GitHubDeviceLoginState
import com.kiyori.ui.components.KiyoriAlertDialog
import kotlinx.coroutines.launch

@Composable
internal fun GitHubDeviceLoginDialog(onDismissRequest: () -> Unit, onLoginSuccess: (() -> Unit)?) {
    val context = LocalContext.current
    val coordinator = remember(context) { GitHubOAuthCoordinator(context) }
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context) }
    val state by auth.deviceLoginState.collectAsState()
    GitHubDeviceLoginDialogContent(
        state = state,
        onDismissRequest = onDismissRequest,
        onLoginSuccess = onLoginSuccess,
        onOpenBrowser = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    val loginSuccess by rememberUpdatedState(onLoginSuccess)
    var browserError by remember { mutableStateOf<String?>(null) }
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
        title = { Text("GitHub 验证码授权") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("在 GitHub 官方页面输入下面的验证码，核对应用和权限后确认。授权完成后返回 Kiyori，此页面会自动更新。")
                state.challenge?.let { value ->
                    SelectionContainer { Text(value.userCode, style = MaterialTheme.typography.headlineMedium) }
                    Text("本次验证码总有效期约 ${maxOf(1, value.expiresIn / 60)} 分钟，从获取时起算。请只输入本次由 Kiyori 显示的验证码。", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(enabled = running && !cancelling, modifier = Modifier.fillMaxWidth(), onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("GitHub 一次性验证码", value.userCode))
                        Toast.makeText(context, "验证码已复制", Toast.LENGTH_SHORT).show()
                    }) { Text("复制验证码") }
                    Button(enabled = running && !cancelling, modifier = Modifier.fillMaxWidth(), onClick = {
                        try {
                            onOpenBrowser(value.verificationUri)
                            browserError = null
                            // 同 Activity 的浏览器不会自动移除 Dialog，必须主动释放遮罩和焦点。
                            dismiss()
                        } catch (_: Exception) { browserError = "无法打开浏览器，请手动访问 https://github.com/login/device 并输入验证码" }
                    }) { Text("打开 GitHub 确认授权") }
                    Text("https://github.com/login/device", style = MaterialTheme.typography.bodySmall)
                }
                if (running) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (state.challenge == null) "正在获取验证码…" else "正在等待 GitHub 授权…")
                }
                browserError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.problem?.let { Text(it.publicMessage, color = MaterialTheme.colorScheme.error) }
                Text("打开浏览器后会自动收起弹窗并继续等待授权；返回“我的账号”可查看进度。返回键或点击弹窗外部只收起弹窗，点击“取消登录”才会停止等待。", style = MaterialTheme.typography.bodySmall)
                Text("取消、失败或验证码过期均保留原账号。重新获取会使本机此前的登录会话失效。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (!running) TextButton(enabled = !cancelling, onClick = {
                browserError = null
                scope.launch { onRestartLogin() }
            }) { Text("重新获取验证码") }
        },
        dismissButton = { TextButton(enabled = !cancelling, onClick = { cancel() }) { Text(if (running) "取消登录" else "关闭") } },
    )
}
