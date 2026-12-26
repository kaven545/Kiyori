package com.kiyori.feature.anime

import com.kiyori.ui.components.accounts.LocalAccountWeb
import com.kiyori.ui.components.accounts.AccountSite

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.runtime.browser.browser.WEB_SESSION_ANDROID_USER_AGENT
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.*

@Composable internal fun AnimeMine(open: (AnimePage) -> Unit,state: AnimeLibraryState,network: AnimeNetwork,
    offlinePreview: Boolean,onBrowserLogin: (String) -> Unit,
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),onOpenProxyDialog: () -> Unit = {}) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val account = remember(context) { AnimeBangumiAccount.getInstance(context) }
    val savedAccount by account.state.collectAsState()
    val accountState = if(offlinePreview) AnimeBangumiAccountState(loaded = true) else savedAccount
    var login by rememberSaveable { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val downloads by remember(context) { com.kiyori.runtime.browser.browser.BrowserDownloadManager.getInstance(context) }.taskSnapshots.collectAsState()
    val downloadCount = downloads.count { it.sessionId?.startsWith("anime:") == true }
    val openSettings = LocalAnimeOpenSettingsHome.current
    LaunchedEffect(active,version) { if(active && !offlinePreview) account.refresh(network) }
    val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("account") { AnimeBangumiAccountCard(accountState) { login = true } }
        item("link") { AnimeVideoLinkField() }
        item("library") {
            AnimeMineOverview(state)
        }
        item("proxy") {
            AnimeProxyStatusStrip(proxySnapshot, onOpenProxyDialog)
        }
        item("quick") { Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimeMineQuickCard("历史","${state.history.size} 条记录",Icons.Outlined.History) { open(AnimePage.HISTORY) }
            AnimeMineQuickCard("下载",if(downloadCount == 0) "暂无任务" else "$downloadCount 个任务",Icons.Outlined.Download) { open(AnimePage.DOWNLOADS) }
        } }
        item("tools") { AnimeMineSectionTitle("工具与来源"); AnimeMineGroup(listOf(AnimePage.IMAGE_SEARCH,AnimePage.RULES),open) }
        item("data") { AnimeMineSectionTitle("资料与同步"); AnimeMineGroup(listOf(AnimePage.COLLECTION_SYNC,AnimePage.DEVICE_SYNC,AnimePage.STORAGE),open) }
        item("settings") { AnimeMineGroup(listOf(AnimePage.SETTINGS)) { requireNotNull(openSettings).invoke() } }
    }
    val accountWeb = LocalAccountWeb.current
    if(login) AnimeBangumiLoginDialog(accountState,network,
        onDismiss = { login = false },onChanged = { version++ },onBrowser = { site ->
            if (accountWeb != null) accountWeb.open(AccountSite.forUrl(site)) else onBrowserLogin(site)
        },
        onSync = { login = false; open(AnimePage.COLLECTION_SYNC) })
}

@Composable private fun AnimeMineSectionTitle(title: String) {
    Text(title,Modifier.padding(start = 4.dp,bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun AnimeMineOverview(state: AnimeLibraryState) {
    AnimePanel("本地资料") {
        when {
            state.loading -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在读取本地资料…",style = MaterialTheme.typography.bodySmall) }
            state.error != null -> Text("本地资料读取失败，原资料保留；请刷新重试",color = MaterialTheme.colorScheme.error)
            else -> {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for((label,count) in listOf("追番" to state.library.size,"观看" to state.history.map { it.subject.id }.distinct().size,
                        "来源" to state.rules.count { it.key !in state.disabled })) Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(count.toString(),style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.SemiBold)
                        Text(label,style = MaterialTheme.typography.labelMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if(state.privateMode) Text("无痕观看已开启",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable internal fun AnimeBangumiAccountCard(state: AnimeBangumiAccountState,onLogin: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(
            modifier = Modifier
                .fillMaxWidth()
                .clip(com.kiyori.design.theme.KiyoriUiShapes.groupCard)
                .clickable(enabled = state.loaded, onClick = onLogin),
        ) {
            Row(Modifier.padding(16.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val profile = state.profile
                if(!profile?.avatar.isNullOrBlank()) AsyncImage(animeDisplayImage(profile.avatar),"Bangumi 账号头像",Modifier.size(48.dp).clip(CircleShape))
                else Icon(Icons.Outlined.AccountCircle,null,Modifier.size(48.dp),tint = kiyoriIconColor(Icons.Outlined.AccountCircle))
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(profile?.nickname ?: "登录 Bangumi",style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold,maxLines = 2,overflow = TextOverflow.Ellipsis)
                    Text(when {
                        !state.loaded || state.checking -> "正在读取账号…"
                        state.error != null -> "账号验证未通过，点击管理"
                        profile == null -> "令牌、Cookie 或浏览器登录"
                        else -> "@${profile.username} · ${state.mode?.label.orEmpty()} · ${animeBangumiConnectionLabel(state)}"
                    },style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if(profile == null) Text("不登录也可正常使用番剧",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,Modifier.size(20.dp),tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.error?.let { Text(it,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.error) }
    }
}

@Composable private fun AnimeVideoLinkField() {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit() {
        if(busy || value.isBlank()) return
        focus.clearFocus(); busy = true; error = null
        job = scope.launch {
            try { playAnimeVideoLink(context,value) }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { error = "解析或播放失败，请确认是完整的视频链接、登录信息仍有效；需要验证的站点请先在浏览器打开" }
            finally { busy = false }
        }
    }
    LaunchedEffect(active) { if(!active) job?.cancel() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KiyoriSearchField(value,{ value = it; error = null },Modifier.fillMaxWidth(),enabled = !busy,
            placeholder = "粘贴视频链接，解析并播放",
            leadingIcon = { Icon(Icons.Outlined.Link,null,Modifier.size(20.dp),tint = kiyoriIconColor(Icons.Outlined.Link)) },
            trailingIcon = { if(busy) CircularProgressIndicator(Modifier.wrapContentSize().size(20.dp),strokeWidth = 2.dp)
                else IconButton(::submit,enabled = value.isNotBlank(),modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Outlined.ArrowForward,"解析并播放",Modifier.size(20.dp)) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri,autoCorrectEnabled = false,imeAction = ImeAction.Go),keyboardActions = KeyboardActions(onGo = { submit() }))
        Text("支持视频直链和播放网页，沿用浏览器登录信息",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
        if(busy) TextButton({ job?.cancel() }) { Text("取消解析") }
        error?.let { Text(it,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.error) }
    }
}

@Composable internal fun AnimeBangumiLoginDialog(state: AnimeBangumiAccountState,network: AnimeNetwork,onDismiss: () -> Unit,
    onChanged: () -> Unit,onBrowser: (String) -> Unit,onSync: (() -> Unit)? = null) {
    val context = LocalContext.current
    val account = remember(context) { AnimeBangumiAccount.getInstance(context) }
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(AnimeBangumiLoginMode.TOKEN) }
    var raw by remember { mutableStateOf("") }
    var ua by remember { mutableStateOf(WEB_SESSION_ANDROID_USER_AGENT) }
    var site by remember { mutableStateOf(animeBangumiBrowserSites.first()) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var reveal by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var logout by remember { mutableStateOf(false) }
    fun perform(block: suspend () -> Unit) {
        if(busy) return
        busy = true; error = null
        job = scope.launch {
            try { block(); onChanged(); onDismiss() }
            catch(e: CancellationException) { throw e }
            catch(e: IllegalArgumentException) { error = e.message ?: "登录信息无效" }
            catch(e: Exception) { error = if(mode == AnimeBangumiLoginMode.COOKIE) "验证失败，请检查网络、Cookie 和原登录 UA；原账号保留" else "验证失败，请检查网络及 Access Token 是否有效；原账号保留" }
            finally { busy = false }
        }
    }
    KiyoriAlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn,
            dismissOnClickOutside = false, dismissOnBackPress = !busy,
        ),
        title = { Text(if(state.profile == null) "登录 Bangumi" else "Bangumi 账号") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.profile?.let { Text("${it.nickname} · @${it.username}") }
            if(state.profile != null && onSync != null) OutlinedButton(onSync,Modifier.fillMaxWidth(),enabled = !busy) { Text("管理账号与本地资料同步") }
            Text("登录信息只在本机加密保存，登录不会上传或覆盖本地资料。",style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for(choice in listOf(AnimeBangumiLoginMode.TOKEN,AnimeBangumiLoginMode.COOKIE)) com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = choice.label,
                    selected = mode == choice,
                    onClick = { mode = choice; raw = ""; reveal = false; error = null },
                    enabled = !busy,
                    compact = true,
                )
            }
            KiyoriOutlinedTextField(raw,{ if(it.length <= if(mode == AnimeBangumiLoginMode.COOKIE) 16384 else 4096) raw = it },Modifier.fillMaxWidth(),label = { Text("粘贴 ${mode.label}") },enabled = !busy,singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,autoCorrectEnabled = false),
                visualTransformation = if(reveal) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton({ reveal = !reveal },enabled = !busy) { Icon(if(reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,if(reveal) "隐藏登录信息" else "显示登录信息") } })
            if(mode == AnimeBangumiLoginMode.COOKIE) {
                KiyoriOutlinedTextField(ua,{ ua = it },Modifier.fillMaxWidth(),label = { Text("浏览器 UA",maxLines = 1) },enabled = !busy,maxLines = 3)
                Text("默认是内置浏览器安卓 UA；从其他浏览器复制旧站 Cookie 时请填写原 UA。",style = MaterialTheme.typography.bodySmall)
                if(!busy) AnimeChoiceMenu(site,animeBangumiBrowserSites) { site = it }
                else Text(site,style = MaterialTheme.typography.bodySmall)
                OutlinedButton({ perform { account.login(network,animeBrowserBangumiSession(context,site)) } },Modifier.fillMaxWidth(),enabled = !busy) { Text("获取浏览器 Cookie 并登录") }
                TextButton({ onBrowser(site) },Modifier.fillMaxWidth(),enabled = !busy) { Text("打开普通标签登录，返回后导入") }
            } else {
                Text("推荐使用 Access Token，支持官方收藏接口，无需匹配浏览器 UA。",style = MaterialTheme.typography.bodySmall)
                TextButton({ onBrowser("https://next.bgm.tv/demo/access-token") },Modifier.fillMaxWidth(),enabled = !busy) { Text("获取 Access Token，返回后粘贴") }
            }
            error?.let { Text(it,color = MaterialTheme.colorScheme.error,style = MaterialTheme.typography.bodySmall) }
            if(busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); TextButton({ job?.cancel() }) { Text("取消验证") } }
            if(state.mode != null) TextButton({ logout = true },enabled = !busy) { Text("退出本机账号") }
        } },confirmButton = { TextButton({ perform { account.login(network,if(mode == AnimeBangumiLoginMode.COOKIE) AnimeBangumiSession.cookie(raw,ua) else AnimeBangumiSession.token(raw)) } },enabled = !busy && raw.isNotBlank()) { Text("验证并登录") } },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(if(state.profile == null) "暂不登录" else "关闭") } })
    if(logout) KiyoriAlertDialog(onDismissRequest = { logout = false },title = { Text("退出本机 Bangumi 账号？") },
        text = { Text("移除番剧登录凭据并关闭账号自动同步；本地追番、观看历史、WebDAV 配置和浏览器登录信息保留。") },
        confirmButton = { TextButton({ logout = false; perform { account.logout() } }) { Text("退出") } },dismissButton = { TextButton({ logout = false }) { Text("取消") } })
}
