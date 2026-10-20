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
import com.kiyori.integration.ai.github.GitHubDeviceChallenge
import com.kiyori.integration.ai.github.githubAccountError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun GitHubDeviceLoginDialog(onDismissRequest: () -> Unit, onLoginSuccess: (() -> Unit)?) {
    val context = LocalContext.current
    val coordinator = remember(context) { GitHubOAuthCoordinator(context) }
    var challenge by remember { mutableStateOf<GitHubDeviceChallenge?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var browserError by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(true) }
    var restart by remember { mutableIntStateOf(0) }

    // 生命周期取消整个请求/轮询协程，owner 只清理本轮代际；不把验证码保存到进程恢复状态。
    LaunchedEffect(restart) {
        challenge = null; error = null; browserError = null; running = true
        try {
            coordinator.loginWithDevice { value ->
                withContext(Dispatchers.Main.immediate) { challenge = value }
            }.fold(
                onSuccess = { onLoginSuccess?.invoke(); onDismissRequest() },
                onFailure = { error = githubAccountError(it) },
            )
        } finally { running = false }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("GitHub 验证码授权") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("在 GitHub 官方页面输入下面的验证码，核对应用和权限后确认。授权完成后返回 Kiyori，此页面会自动更新。")
                challenge?.let { value ->
                    SelectionContainer { Text(value.userCode, style = MaterialTheme.typography.headlineMedium) }
                    Text("验证码约 ${maxOf(1, value.expiresIn / 60)} 分钟内有效。请只输入本次由 Kiyori 显示的验证码。", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(enabled = running, modifier = Modifier.fillMaxWidth(), onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("GitHub 一次性验证码", value.userCode))
                        Toast.makeText(context, "验证码已复制", Toast.LENGTH_SHORT).show()
                    }) { Text("复制验证码") }
                    Button(enabled = running, modifier = Modifier.fillMaxWidth(), onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value.verificationUri)))
                            browserError = null
                        } catch (_: Exception) { browserError = "无法打开浏览器，请手动访问 https://github.com/login/device 并输入验证码" }
                    }) { Text("打开 GitHub 确认授权") }
                    Text("https://github.com/login/device", style = MaterialTheme.typography.bodySmall)
                }
                if (running) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (challenge == null) "正在获取验证码…" else "正在等待 GitHub 授权…")
                }
                browserError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("取消、失败或验证码过期均保留原账号。重新获取会使本机此前的登录会话失效。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (!running) TextButton(onClick = { restart++ }) { Text("重新获取验证码") }
        },
        dismissButton = { TextButton(onClick = onDismissRequest) { Text(if (running) "取消登录" else "关闭") } },
    )
}
