package com.kiyori.integration.ai

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.github.GitHubLoginWebViewDialog
import com.kiyori.feature.github.GitHubOAuthCoordinator
import com.kiyori.integration.ai.github.*
import com.kiyori.ui.components.KiyoriAlertDialog
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 我的账号与兼容详情页复用同一表面，不复制登录/退出逻辑。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriGitHubAccountSection() {
    val context = LocalContext.current
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context) }
    val coordinator = remember(context) { GitHubOAuthCoordinator(context) }
    val state by auth.accountState.collectAsState(initial = GitHubAccountState())
    val deviceLogin by auth.deviceLoginState.collectAsState()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val colors = LocalKiyoriSettingsColors.current
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }

    fun action(success: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true; message = null; error = false
        scope.launch {
            try { block(); message = success }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { message = githubAccountError(failure); error = true }
            finally { busy = false }
        }
    }

    DisposableEffect(auth, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scope.launch {
                try { auth.load() } catch (_: GitHubAccountException) { /* 状态流显示可恢复的存储错误。 */ }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun open(url: String) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { message = "无法打开浏览器，请检查浏览器是否可用"; error = true }
    }

    KiyoriSettingsGroupSection(title = "GitHub 账号", description = "用于扩展市场的发布、管理与通知；凭据在本机加密保存。") {
        val user = state.user
        KiyoriSettingsRow(
            title = user?.name?.takeIf(String::isNotBlank) ?: user?.login ?: "登录 GitHub",
            description = when {
                !state.loaded -> "正在读取本机账号…"
                state.problem == GitHubAccountProblem.STORAGE -> state.problem!!.publicMessage
                deviceLogin.running -> "正在等待 GitHub 验证码授权；点击继续查看"
                state.problem != null -> state.problem!!.publicMessage
                state.pendingExternal -> "等待浏览器授权；返回后可验证或重新发起"
                user != null -> "@${user.login} · 点击查看账号资料"
                else -> "GitHub 官方授权，或验证个人访问令牌登录"
            },
            kind = KiyoriSettingsRowKind.NAVIGATION,
            icon = Icons.Default.AccountCircle,
            value = when {
                !state.loaded -> "读取中"
                state.problem == GitHubAccountProblem.STORAGE -> "读取失败"
                deviceLogin.running -> "等待授权"
                state.connected -> "已连接"
                user != null -> "需重新授权"
                else -> "未连接"
            },
            enabled = state.loaded && !busy && !login,
            onClick = { if (user == null || deviceLogin.running) login = true else details = !details },
        )
        val showFooterDetails =
            (details && user != null) ||
                state.verifiedAt > 0 ||
                busy ||
                user != null ||
                state.problem != null ||
                state.pendingExternal ||
                deviceLogin.running ||
                message != null ||
                (!login && deviceLogin.problem != null)
        if (showFooterDetails) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (details && user != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(rememberAsyncImagePainter(user.avatarUrl), "GitHub 头像",
                            Modifier.size(48.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        Column {
                            Text("@${user.login}", style = MaterialTheme.typography.titleSmall)
                            Text("ID ${user.id}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                    }
                    user.bio?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    user.email?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Text("公开仓库 ${user.publicRepos?.toString() ?: "—"} · 关注者 ${user.followers?.toString() ?: "—"} · 正在关注 ${user.following?.toString() ?: "—"}",
                        style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    if (state.loginAt > 0) Text("上次登录：${accountDate(state.loginAt)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    state.expiresAt?.let { Text("授权到期：${accountDate(it)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText) }
                    Text("授权用途：读取个人资料与邮箱、公开仓库发布和通知。具体权限以 GitHub 授权页为准。",
                        style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    Text(if (state.kind == GitHubCredentialKind.PERSONAL_TOKEN) "登录方式：个人访问令牌（classic）" else "登录方式：GitHub OAuth",
                        style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
                if (state.verifiedAt > 0) Text("上次验证：${accountDate(state.verifiedAt)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.connected) TextButton(enabled = !busy && !login, onClick = {
                        action("GitHub 登录有效，资料已更新") { coordinator.refreshAccount().getOrThrow() }
                    }) { Text("重新验证登录") }
                    if (user != null) TextButton(enabled = !busy && !login, onClick = { message = null; login = true }) {
                        Text(if (state.connected) "切换账号 / 重新授权" else "重新授权")
                    }
                    if (user != null || state.problem != null) TextButton(
                        enabled = !busy && !login,
                        onClick = { remove = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("移除本地账号") }
                    if (state.problem == GitHubAccountProblem.STORAGE) TextButton(enabled = !busy, onClick = { action { auth.load() } }) { Text("重试读取") }
                    if (state.pendingExternal || deviceLogin.running) TextButton(enabled = !busy && !login, onClick = {
                        action("已取消待完成的 GitHub 登录") { coordinator.cancel() }
                    }) { Text("取消待完成的登录") }
                }
                if (user != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { open("https://github.com/${Uri.encode(user.login)}") }) { Text("GitHub 主页") }
                    TextButton(onClick = { open(if (state.kind == GitHubCredentialKind.PERSONAL_TOKEN) "https://github.com/settings/tokens" else "https://github.com/settings/applications") }) {
                        Text(if (state.kind == GitHubCredentialKind.PERSONAL_TOKEN) "管理访问令牌" else "管理 GitHub 授权")
                    }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = if (error) MaterialTheme.colorScheme.error else colors.secondaryText) }
                if (!login) deviceLogin.problem?.let { Text(it.publicMessage, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error) }
                if (user != null) {
                    Text("移除仅清除 Kiyori 本机凭据，不退出浏览器，也不撤销 GitHub 网站上的授权。",
                        style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
            }
        }
    }
    if (login) GitHubLoginWebViewDialog(onDismissRequest = { login = false }, onLoginSuccess = { message = "GitHub 登录成功"; error = false })
    if (remove) KiyoriAlertDialog(onDismissRequest = { remove = false }, title = { Text("移除本地 GitHub 账号？") },
        text = { Text("清除本机保存的账号、令牌及待完成的登录。扩展市场的发布、管理和通知需要重新登录；浏览器登录与已发布内容不受影响。") },
        confirmButton = { TextButton(onClick = { remove = false; action("已移除本地 GitHub 账号") { auth.logout() } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("移除") } },
        dismissButton = { TextButton(onClick = { remove = false }) { Text("取消") } })
}

private fun accountDate(value: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(value))
