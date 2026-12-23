package com.kiyori.integration.ai

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.ai.shell.AccountBadgeStyle
import com.kiyori.app.ai.shell.ConnectedAccountDetailHero
import com.kiyori.app.ai.shell.KiyoriAccountDirectoryRow
import com.kiyori.app.ai.shell.KiyoriConnectedAccountSummaryCard
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.anime.*
import com.kiyori.ui.components.LocalIsCurrentScreen

/** 根页统一账号目录行：只投影同一 Bangumi 账号 owner，绝不复制凭据、同步配置或浏览器会话。 */
@Composable
internal fun KiyoriBangumiAccountRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val account = remember(context) { AnimeBangumiAccount.getInstance(context.applicationContext) }
    val network = remember { AnimeNetwork() }
    val state by account.state.collectAsState()
    LaunchedEffect(active, account) {
        if (active) account.refresh(network)
    }
    val status = when {
        !state.loaded || state.checking -> R.string.kiyori_account_connection_status_verifying to AccountBadgeStyle.NEUTRAL
        state.error != null -> R.string.kiyori_account_connection_status_reauth to AccountBadgeStyle.ERROR
        state.profile != null -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    KiyoriAccountDirectoryRow(
        title = stringResource(R.string.kiyori_account_service_bangumi),
        subtitle = stringResource(R.string.kiyori_account_service_bangumi_desc),
        statusText = stringResource(status.first),
        statusStyle = status.second,
        icon = Icons.Outlined.Movie,
        iconTone = KiyoriSemanticTone.ORANGE,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 兼容入口：单卡形式投影 Bangumi 账号摘要。 */
@Composable
internal fun KiyoriBangumiAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val account = remember(context) { AnimeBangumiAccount.getInstance(context.applicationContext) }
    val network = remember { AnimeNetwork() }
    val state by account.state.collectAsState()
    LaunchedEffect(active, account) {
        if (active) account.refresh(network)
    }
    val status = when {
        !state.loaded || state.checking -> R.string.kiyori_account_connection_status_verifying to AccountBadgeStyle.NEUTRAL
        state.error != null -> R.string.kiyori_account_connection_status_reauth to AccountBadgeStyle.ERROR
        state.profile != null -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_service_bangumi),
        subtitle = stringResource(R.string.kiyori_account_service_bangumi_desc),
        statusText = stringResource(status.first),
        statusStyle = status.second,
        icon = Icons.Outlined.Movie,
        iconTone = KiyoriSemanticTone.ORANGE,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 设置详情与兼容旧入口共用同一账号 owner；登录/退出仍由 AnimeMinePage 的共享弹窗完成。 */
@Composable
internal fun KiyoriBangumiAccountSection() {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val account = remember(context) { AnimeBangumiAccount.getInstance(context) }
    val network = remember { AnimeNetwork() }
    val state by account.state.collectAsState()
    var login by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var browserError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(active, revision) { if (active) account.refresh(network) }

    val colors = LocalKiyoriSettingsColors.current
    val profile = state.profile
    val status = when {
        !state.loaded || state.checking -> R.string.kiyori_account_connection_status_verifying to AccountBadgeStyle.NEUTRAL
        state.error != null -> R.string.kiyori_account_connection_status_reauth to AccountBadgeStyle.ERROR
        profile != null -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ConnectedAccountDetailHero(
            icon = Icons.Outlined.Movie,
            iconTone = KiyoriSemanticTone.ORANGE,
            title = profile?.nickname ?: stringResource(R.string.kiyori_account_provider_bangumi),
            subtitle = when {
                profile != null -> "@${profile.username} · ${state.mode?.label.orEmpty()}"
                state.error != null -> state.error.orEmpty()
                else -> stringResource(R.string.kiyori_account_provider_bangumi_desc)
            },
            statusText = stringResource(status.first),
            statusStyle = status.second,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            browserError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (state.checking) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }

        KiyoriSettingsGroupSection(
            title = stringResource(R.string.kiyori_account_detail_actions_title),
            description = "",
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = { browserError = null; login = true },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (profile == null) {
                                R.string.kiyori_account_provider_bangumi_sign_in
                            } else {
                                R.string.kiyori_account_provider_bangumi_manage
                            },
                        ),
                    )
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
                    stringResource(R.string.kiyori_account_provider_bangumi_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                Text(
                    stringResource(R.string.kiyori_account_detail_bangumi_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
    }
    if (login) AnimeBangumiLoginDialog(state, network, { login = false }, { revision++ }, onBrowser = { site ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(site), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
            login = false
        } catch (_: android.content.ActivityNotFoundException) {
            browserError = "无法打开内置浏览器，请从浏览器首页访问 Bangumi"; login = false
        } catch (_: SecurityException) {
            browserError = "系统不允许打开内置浏览器"; login = false
        }
    })
}
