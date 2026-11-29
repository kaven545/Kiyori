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
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.feature.anime.*
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind

/** 设置只展示同一账号 owner；不复制凭据、同步配置或浏览器会话。 */
@Composable internal fun KiyoriBangumiAccountSection() {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val account = remember(context) { AnimeBangumiAccount.getInstance(context) }
    val network = remember { AnimeNetwork() }
    val state by account.state.collectAsState()
    var login by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var browserError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(active,revision) { if(active) account.refresh(network) }
    KiyoriSettingsGroupSection("Bangumi 账号","与工具箱番剧共用账号；同步在番剧的我的页面管理。") {
        KiyoriSettingsRow(
            title = state.profile?.nickname ?: "登录 Bangumi",
            description = when {
                state.checking || !state.loaded -> "正在验证登录…"
                state.error != null -> "验证未通过，点击管理账号；本地资料仍可使用"
                state.profile == null -> "令牌 / Cookie 登录"
                else -> "@${state.profile?.username} · ${state.mode?.label.orEmpty()}"
            },
            kind = KiyoriSettingsRowKind.NAVIGATION,
            icon = Icons.Outlined.Movie,
            iconTone = KiyoriSemanticTone.ORANGE,
            value = animeBangumiConnectionLabel(state),
            enabled = state.loaded,
            onClick = { browserError = null; login = true },
        )
        browserError?.let { Text(it,Modifier.padding(horizontal = 18.dp,vertical = 8.dp),color = MaterialTheme.colorScheme.error) }
    }
    if(login) AnimeBangumiLoginDialog(state,network,{ login = false },{ revision++ },onBrowser = { site ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(site),context,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
            login = false
        } catch(_: android.content.ActivityNotFoundException) { browserError = "无法打开内置浏览器，请从浏览器首页访问 Bangumi"; login = false }
        catch(_: SecurityException) { browserError = "系统不允许打开内置浏览器"; login = false }
    })
}
