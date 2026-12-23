package com.kiyori.integration.ai

import com.kiyori.app.ai.navigation.rememberBrowserChoice
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.kiyori.app.ai.shell.AccountBadgeStyle
import com.kiyori.app.ai.shell.ConnectedAccountDetailHero
import com.kiyori.app.ai.shell.KiyoriAccountDirectoryRow
import com.kiyori.app.ai.shell.KiyoriConnectedAccountSummaryCard
import com.kiyori.app.ai.shell.KiyoriSettingsActionRow
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.github.GitHubLoginWebViewDialog
import com.kiyori.feature.github.GitHubOAuthCoordinator
import com.kiyori.integration.ai.github.*
import com.kiyori.ui.components.KiyoriAlertDialog
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 根页统一账号目录行：只读取 GitHub 原 owner 的状态，唯一主动作是进入详情。 */
@Composable
internal fun KiyoriGitHubAccountRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context.applicationContext) }
    val state by auth.accountState.collectAsState(initial = GitHubAccountState())
    val deviceLogin by auth.deviceLoginState.collectAsState()
    val status = githubAccountSummaryStatus(state, deviceLogin.running)
    KiyoriAccountDirectoryRow(
        title = stringResource(R.string.kiyori_account_service_github),
        subtitle = stringResource(R.string.kiyori_account_service_github_desc),
        statusText = stringResource(status.textRes),
        statusStyle = status.style,
        icon = Icons.Outlined.Code,
        iconTone = KiyoriSemanticTone.BLUE,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 兼容入口：单卡形式展示 GitHub 摘要。 */
@Composable
internal fun KiyoriGitHubAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context.applicationContext) }
    val state by auth.accountState.collectAsState(initial = GitHubAccountState())
    val deviceLogin by auth.deviceLoginState.collectAsState()
    val status = githubAccountSummaryStatus(state, deviceLogin.running)
    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_service_github),
        subtitle = stringResource(R.string.kiyori_account_service_github_desc),
        statusText = stringResource(status.textRes),
        statusStyle = status.style,
        icon = Icons.Outlined.Code,
        iconTone = KiyoriSemanticTone.BLUE,
        onClick = onClick,
        modifier = modifier,
    )
}

private data class GitHubAccountSummaryStatus(
    @androidx.annotation.StringRes val textRes: Int,
    val style: AccountBadgeStyle,
)

private fun githubAccountSummaryStatus(
    state: GitHubAccountState,
    deviceLoginRunning: Boolean,
): GitHubAccountSummaryStatus = when {
    !state.loaded -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_loading,
        AccountBadgeStyle.NEUTRAL,
    )
    state.problem == GitHubAccountProblem.STORAGE -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_failed,
        AccountBadgeStyle.ERROR,
    )
    deviceLoginRunning -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_authorizing,
        AccountBadgeStyle.WARNING,
    )
    state.pendingExternal -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_waiting_browser,
        AccountBadgeStyle.WARNING,
    )
    state.connected -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_connected,
        AccountBadgeStyle.SUCCESS,
    )
    state.problem != null && state.user != null -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_reauth,
        AccountBadgeStyle.ERROR,
    )
    state.user != null -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_reauth,
        AccountBadgeStyle.WARNING,
    )
    else -> GitHubAccountSummaryStatus(
        R.string.kiyori_account_connection_status_disconnected,
        AccountBadgeStyle.NEUTRAL,
    )
}

/** GitHub 详情页。保留原 owner / 生命周期 / 登录与移除动作，只移除旧的原地展开折叠。 */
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

    val chooseBrowser = rememberBrowserChoice()
    fun open(url: String) {
        chooseBrowser { browser ->
            try { context.startActivity(browser.intent(url)) }
            catch (_: RuntimeException) { message = "无法打开浏览器，请检查浏览器是否可用"; error = true }
        }
    }

    val user = state.user
    val summaryStatus = githubAccountSummaryStatus(state, deviceLogin.running)
    val heroTitle = user?.name?.takeIf(String::isNotBlank)
        ?: user?.login
        ?: stringResource(R.string.kiyori_account_provider_github)
    val heroSubtitle = when {
        user != null -> "@${user.login} · ID ${user.id}"
        state.pendingExternal -> stringResource(R.string.kiyori_account_connection_status_waiting_browser)
        else -> stringResource(R.string.kiyori_account_provider_github_desc)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ConnectedAccountDetailHero(
            icon = Icons.Outlined.Code,
            iconTone = KiyoriSemanticTone.BLUE,
            title = heroTitle,
            subtitle = heroSubtitle,
            statusText = stringResource(summaryStatus.textRes),
            statusStyle = summaryStatus.style,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            if (state.problem != null && user != null) {
                Text(
                    text = state.problem!!.publicMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.loaded && user != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(
                        rememberAsyncImagePainter(user.avatarUrl),
                        "GitHub 头像",
                        Modifier.size(48.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop,
                    )
                    Column {
                        Text("@${user.login}", style = MaterialTheme.typography.titleSmall)
                        Text("ID ${user.id}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
                user.bio?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                user.email?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(
                    "公开仓库 ${user.publicRepos?.toString() ?: "—"} · 关注者 ${user.followers?.toString() ?: "—"} · 正在关注 ${user.following?.toString() ?: "—"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                if (state.loginAt > 0) {
                    Text("上次登录：${accountDate(state.loginAt)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
                state.expiresAt?.let {
                    Text("授权到期：${accountDate(it)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
                Text(
                    "授权用途：读取个人资料与邮箱、公开仓库发布和通知。具体权限以 GitHub 授权页为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                Text(
                    if (state.kind == GitHubCredentialKind.PERSONAL_TOKEN) "登录方式：个人访问令牌（classic）" else "登录方式：GitHub OAuth",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            if (state.verifiedAt > 0) {
                Text("上次验证：${accountDate(state.verifiedAt)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error) MaterialTheme.colorScheme.error else colors.secondaryText,
                )
            }
            if (!login) deviceLogin.problem?.let {
                Text(it.publicMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }

        KiyoriSettingsGroupSection(
            title = stringResource(R.string.kiyori_account_detail_actions_title),
            description = "",
        ) {
            var hasActionRow = false
            if (state.loaded && user == null && state.problem != GitHubAccountProblem.STORAGE) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Button(
                        enabled = !busy && !login,
                        onClick = { message = null; login = true },
                        shape = com.kiyori.design.theme.KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_account_provider_github_sign_in))
                    }
                }
                hasActionRow = true
            }
            if (state.connected) {
                if (hasActionRow) KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = if (busy) "正在验证…" else "重新验证登录状态",
                    description = "刷新 GitHub 资料并验证当前授权令牌",
                    icon = Icons.Outlined.Refresh,
                    iconTone = KiyoriSemanticTone.BLUE,
                    loading = busy,
                    enabled = !busy && !login,
                    onClick = {
                        action("GitHub 登录有效，资料已更新") { coordinator.refreshAccount().getOrThrow() }
                    },
                )
                hasActionRow = true
            }
            if (user != null) {
                if (hasActionRow) KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = if (state.connected) "切换账号 / 重新授权" else "重新授权",
                    description = "使用设备验证码、OAuth 或个人访问令牌重新连接",
                    icon = Icons.Outlined.ManageAccounts,
                    iconTone = KiyoriSemanticTone.CYAN,
                    enabled = !busy && !login,
                    onClick = { message = null; login = true },
                )
                hasActionRow = true
            }
            if (state.problem == GitHubAccountProblem.STORAGE) {
                if (hasActionRow) KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = "重试读取本地凭据",
                    description = "重新从设备安全存储加载 GitHub 账号",
                    icon = Icons.Outlined.Refresh,
                    iconTone = KiyoriSemanticTone.ORANGE,
                    enabled = !busy,
                    onClick = { action { auth.load() } },
                )
                hasActionRow = true
            }
            if (state.pendingExternal || deviceLogin.running) {
                if (hasActionRow) KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = "取消待完成的登录",
                    description = "中止正在等待回调或设备验证的 GitHub 授权流程",
                    icon = Icons.Outlined.Cancel,
                    iconTone = KiyoriSemanticTone.ORANGE,
                    enabled = !busy && !login,
                    onClick = {
                        action("已取消待完成的 GitHub 登录") { coordinator.cancel() }
                    },
                )
            }
        }

        if (user != null) {
            KiyoriSettingsGroupSection(
                title = "网页管理",
                description = "",
            ) {
                KiyoriSettingsActionRow(
                    title = "GitHub 个人主页",
                    description = "在浏览器中打开 github.com/${user.login}",
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    iconTone = KiyoriSemanticTone.BLUE,
                    onClick = { open("https://github.com/${Uri.encode(user.login)}") },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = if (state.kind == GitHubCredentialKind.PERSONAL_TOKEN) "管理访问令牌" else "管理 GitHub 授权",
                    description = "前往 GitHub 设置查看或撤销已授权应用",
                    icon = Icons.Outlined.Key,
                    iconTone = KiyoriSemanticTone.PURPLE,
                    onClick = {
                        open(
                            if (state.kind == GitHubCredentialKind.PERSONAL_TOKEN) {
                                "https://github.com/settings/tokens"
                            } else {
                                "https://github.com/settings/applications"
                            },
                        )
                    },
                )
            }
        }

        if (user != null || state.problem != null) {
            KiyoriSettingsGroupSection(title = "", description = "") {
                KiyoriSettingsActionRow(
                    title = "移除本地账号",
                    description = "仅清除 Kiyori 本机凭据，不影响浏览器登录状态",
                    icon = Icons.Outlined.DeleteOutline,
                    destructive = true,
                    enabled = !busy && !login,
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
                    stringResource(R.string.kiyori_account_provider_github_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                Text(
                    "移除仅清除 Kiyori 本机凭据，不退出浏览器，也不撤销 GitHub 网站上的授权。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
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
