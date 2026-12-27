package com.kiyori.feature.bilibili

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.accounts.bilibili.BilibiliAccount
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliProfile
import com.kiyori.platform.bilibili.bangumiError
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriMediaSearchTopBar
import com.kiyori.ui.components.KiyoriMediaTopBar
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException

/** 薄封装至共享媒体顶栏 [KiyoriMediaTopBar]，保持模块内调用方零破坏且视觉与安全区完全一致。 */
@Composable
internal fun BiliTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    KiyoriMediaTopBar(
        title = title,
        onBack = onBack,
        actions = actions,
    )
}

/** 五个根栏共用相同顺序、图标与触摸槽位，遵循全站主题自适应顶栏墨色规范与长按名称提示。 */
@Composable
internal fun BiliBrowseActions(searchLabel: String, onSearch: () -> Unit) {
    val downloads = LocalBiliOpenDownloads.current
    val ink = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
    KiyoriTopBarIconButton(onClick = downloads, tooltip = "下载") {
        Icon(Icons.Outlined.Download, "下载", tint = ink)
    }
    KiyoriTopBarIconButton(onClick = onSearch, tooltip = searchLabel) {
        Icon(Icons.Outlined.Search, searchLabel, tint = ink)
    }
}

@Composable
internal fun BiliAccountCard(
    account: BilibiliAccount?,
    loaded: Boolean,
    error: String?,
    active: Boolean,
    onLogin: () -> Unit,
) {
    val context = LocalContext.current
    val api = remember { BiliLibraryApi(BangumiApi.getInstance(context)) }
    var profile by remember { mutableStateOf<BiliProfile?>(null) }
    var profileError by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(account, loaded, active, version) {
        profile = null
        profileError = null
        if (!loaded || !active || account?.valid != true) return@LaunchedEffect
        try {
            profile = api.profile(account.uid)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            profileError = bangumiError(e)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KiyoriGlassCard(
            onClick = onLogin,
            enabled = loaded,
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (profile?.avatar?.isNotBlank() == true) {
                    AsyncImage(
                        model = profile!!.avatar,
                        contentDescription = "账号头像",
                        modifier = Modifier
                            .size(48.dp)
                            .clip(KiyoriUiShapes.pill),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = kiyoriIconColor(Icons.Outlined.AccountCircle),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = account?.name ?: "登录哔哩哔哩",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            !loaded -> "正在读取账号…"
                            account == null -> "扫码 / Cookie / 浏览器登录信息"
                            !account.valid -> "登录已失效，点击重新登录"
                            else -> "UID ${account.uid} · Lv.${account.level}" + if (account.vip) " · 大会员" else ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    profile?.let {
                        Text(
                            text = "关注 ${it.following} · 粉丝 ${it.followers}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        profileError?.let { message -> BiliError("账号资料：$message") { version++ } }
    }
}

@Composable
internal fun BiliParseField(
    value: String,
    onValueChange: (String) -> Unit,
    bangumi: Boolean = false,
    loading: Boolean = false,
    error: String? = null,
    onSubmit: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KiyoriSearchField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus },
            enabled = !loading,
            placeholder = if (bangumi) "番剧链接或编号" else "视频链接或编号",
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = kiyoriIconColor(Icons.Outlined.Link),
                )
            },
            trailingIcon = {
                if (loading) {
                    CircularProgressIndicator(Modifier.wrapContentSize().size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(
                        onClick = onSubmit,
                        enabled = value.isNotBlank(),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "解析链接",
                            modifier = Modifier.size(20.dp),
                            tint = if (value.isBlank()) {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            } else {
                                kiyoriIconColor(Icons.Outlined.Link)
                            },
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (!loading && value.isNotBlank()) onSubmit() }),
        )
        if (focused && error == null) Text(if (bangumi) "支持 ss、ep 号" else "支持 BV、av、ss、ep 号",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** 委托至中性共享搜索顶栏 [KiyoriMediaSearchTopBar]，彻底解除对壳层文件搜索顶栏的越权依赖。 */
@Composable
internal fun BiliSearchTopBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focus: FocusRequester,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
) {
    KiyoriMediaSearchTopBar(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        focusRequester = focus,
        onBack = onBack,
        onSubmit = onSubmit,
    )
}
