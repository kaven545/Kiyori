package com.kiyori.feature.bilibili

import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.app.ai.shell.KiyoriFileSearchTopBar
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.accounts.bilibili.BilibiliAccount
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliProfile
import com.kiyori.platform.bilibili.bangumiError
import com.kiyori.ui.components.*
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException

/** 与 AppContent（语音转文本等工具）保持相同标题、返回键、背景和状态栏几何。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Column {
        TopAppBar(windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            title = { Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                com.kiyori.ui.components.KiyoriGlassIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
            },
            actions = { KiyoriTopBarActions(content = actions) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent,
                scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface))
        HorizontalDivider(thickness = 0.5.dp, color = mist.cardHairline)
    }
}

/** 五个根栏共用相同顺序、图标与触摸槽位，避免页面各自调整后产生跳动。 */
@Composable
internal fun BiliBrowseActions(searchLabel: String, onSearch: () -> Unit) {
    val downloads = LocalBiliOpenDownloads.current
    KiyoriTopBarIconButton(onClick = downloads) {
        Icon(Icons.Outlined.Download, "下载", tint = kiyoriIconColor(Icons.Outlined.Download))
    }
    KiyoriTopBarIconButton(onClick = onSearch) {
        Icon(Icons.Outlined.Search, searchLabel, tint = kiyoriIconColor(Icons.Outlined.Search))
    }
}

@Composable
internal fun BiliAccountCard(account: BilibiliAccount?, loaded: Boolean, error: String?, active: Boolean, onLogin: () -> Unit) {
    val context = LocalContext.current
    val api = remember { BiliLibraryApi(BangumiApi.getInstance(context)) }
    var profile by remember { mutableStateOf<BiliProfile?>(null) }
    var profileError by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(account, loaded, active, version) {
        profile = null; profileError = null
        if (!loaded || !active || account?.valid != true) return@LaunchedEffect
        try { profile = api.profile(account.uid) }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { profileError = bangumiError(e) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            onClick = onLogin,
            enabled = loaded,
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.card,
            color = com.kiyori.design.theme.kiyoriSurfaceColors().card,
            border = androidx.compose.foundation.BorderStroke(
                com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (profile?.avatar?.isNotBlank() == true) AsyncImage(profile!!.avatar, "账号头像", Modifier.size(48.dp).clip(KiyoriUiShapes.pill))
                else Icon(Icons.Outlined.AccountCircle, null, Modifier.size(48.dp), tint = kiyoriIconColor(Icons.Outlined.AccountCircle))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(account?.name ?: "登录哔哩哔哩", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when {
                        !loaded -> "正在读取账号…"
                        account == null -> "扫码 / Cookie / 浏览器登录信息"
                        !account.valid -> "登录已失效，点击重新登录"
                        else -> "UID ${account.uid} · Lv.${account.level}" + if (account.vip) " · 大会员" else ""
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    profile?.let { Text("关注 ${it.following} · 粉丝 ${it.followers}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        profileError?.let { message -> BiliError("账号资料：$message") { version++ } }
    }
}

@Composable
internal fun BiliParseField(value: String, onValueChange: (String) -> Unit, bangumi: Boolean = false, loading: Boolean = false,
    error: String? = null, onSubmit: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KiyoriSearchField(value, onValueChange, Modifier.fillMaxWidth(), enabled = !loading,
            placeholder = if (bangumi) "解析番剧链接 / ss / ep 号" else "解析视频链接 / BV / av / ss / ep",
            leadingIcon = { Icon(Icons.Outlined.Link, null, Modifier.size(20.dp), tint = kiyoriIconColor(Icons.Outlined.Link)) },
            trailingIcon = { if (loading) CircularProgressIndicator(Modifier.wrapContentSize().size(20.dp), strokeWidth = 2.dp)
                else IconButton(onClick = onSubmit, enabled = value.isNotBlank(), modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "解析链接", Modifier.size(20.dp), tint = if (value.isBlank()) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else kiyoriIconColor(Icons.Outlined.Link))
                } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { if (!loading && value.isNotBlank()) onSubmit() }))
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun BiliSearchTopBar(value: String, onValueChange: (String) -> Unit, placeholder: String, focus: FocusRequester,
    onBack: () -> Unit, onSubmit: () -> Unit) {
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
    KiyoriFileSearchTopBar(onBack = onBack, backLabel = "返回",
        trailingAction = { IconButton(onClick = onSubmit, enabled = value.isNotBlank()) {
            Icon(Icons.Outlined.Search, placeholder, Modifier.size(KiyoriSearchGeometry.icon.dp))
        } }) {
        // 直接复用文档工作台的顶栏和输入几何，空值也预留清空槽位，避免输入时重排。
        Row(Modifier.heightIn(min = KiyoriSearchGeometry.fieldHeight.dp).padding(start = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(value, onValueChange, Modifier.weight(1f).padding(vertical = 8.dp).focusRequester(focus), singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                } })
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (value.isNotEmpty()) IconButton(onClick = { onValueChange(""); focus.requestFocus() }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "清空关键词", Modifier.size(18.dp))
                }
            }
        }
    }
    }
}
