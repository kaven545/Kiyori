package com.ai.assistance.operit.ui.features.toolbox.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.main.shell.BilibiliLoginDialog
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** bilibilias 用户首页/内容列表的原生移植，颜色、导航和登录沿用 Kiyori。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliLibraryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    val accountRepository = remember { BilibiliAccountRepository.getInstance(context) }
    val account by accountRepository.account.collectAsState()
    val api = remember { BiliLibraryApi(BangumiApi.getInstance(context)) }
    val controller = remember { BiliLibraryController(scope, api::page) }
    val state by controller.state.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<BiliDetail?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailVersion by remember { mutableIntStateOf(0) }
    var login by remember { mutableStateOf(false) }
    var downloads by rememberSaveable { mutableStateOf(false) }
    var accountLoaded by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var profile by remember { mutableStateOf<BiliProfile?>(null) }
    var profileError by remember { mutableStateOf<String?>(null) }
    var profileVersion by remember { mutableIntStateOf(0) }
    var ownerUid by rememberSaveable { mutableLongStateOf(-1) }
    var savedShelf by rememberSaveable { mutableStateOf("") }
    var savedFolder by rememberSaveable { mutableLongStateOf(0) }
    var listQuery by rememberSaveable { mutableStateOf("") }
    val libraryGridState = rememberLazyGridState()
    val detailState = rememberSaveableStateHolder()
    val detailStateKey = "$target:${account?.uid}:${account?.verifiedAt}"
    DisposableEffect(detailStateKey) { onDispose { detailState.removeState(detailStateKey) } }
    LaunchedEffect(state.shelf, state.folder?.key) { libraryGridState.scrollToItem(0) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        try { accountRepository.load() } catch (c: CancellationException) { throw c }
        catch (e: Exception) { accountError = bangumiError(e) }
        finally { accountLoaded = true }
    }
    LaunchedEffect(accountLoaded, account?.uid, account?.valid, account?.verifiedAt) {
        if (!accountLoaded) return@LaunchedEffect
        val uid = account?.takeIf { it.valid }?.uid ?: 0
        if (ownerUid != -1L && uid != ownerUid) { target = ""; savedShelf = ""; savedFolder = 0 }
        ownerUid = uid
        controller.account(uid, account?.verifiedAt ?: 0)
        if (savedShelf.isNotBlank() && uid > 0) controller.open(BiliShelf.valueOf(savedShelf),
            savedFolder.takeIf { it > 0 }?.let { BiliItem("folder:$it", "收藏夹", "", "", folderId = it) })
    }
    LaunchedEffect(active) {
        if (!active) { controller.cancel(); login = false }
        else if (state.shelf != null && !state.loaded) controller.load()
    }
    LaunchedEffect(accountLoaded, account?.uid, account?.verifiedAt, active, profileVersion) {
        profile = null; profileError = null
        val current = account ?: return@LaunchedEffect
        if (!accountLoaded || !current.valid || !active) return@LaunchedEffect
        try { profile = api.profile(current.uid) }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { profileError = bangumiError(e) }
    }
    LaunchedEffect(target, detailVersion, active, accountLoaded, account?.verifiedAt) {
        if (target.isBlank() || !active || !accountLoaded) return@LaunchedEffect
        detail = null; detailError = null
        try { detail = api.detail(target) }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { detailError = bangumiError(e) }
    }
    fun openShelf(shelf: BiliShelf?, folder: BiliItem? = null) {
        listQuery = ""
        savedShelf = shelf?.name.orEmpty(); savedFolder = folder?.folderId ?: 0
        controller.open(shelf, folder)
    }
    fun back() {
        when {
            downloads -> downloads = false
            target.isNotBlank() -> { target = ""; detail = null }
            state.folder != null -> openShelf(BiliShelf.FOLDERS)
            state.shelf != null -> openShelf(null)
            else -> onBack()
        }
    }
    BackHandler(active && !login) { back() }
    Scaffold(topBar = {
        TopAppBar(title = { Text(when {
            downloads -> "哔哩下载"
            target.isNotBlank() -> "资源详情"
            else -> state.folder?.title ?: state.shelf?.label ?: "哔哩资源"
        }, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = {
            IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
        }, actions = {
            if (!downloads) IconButton(onClick = { login = true }, enabled = accountLoaded) { Icon(Icons.Outlined.AccountCircle, "哔哩哔哩账号") }
            IconButton(onClick = { downloads = true }) { Icon(Icons.Outlined.Download, "下载任务") }
            if (state.shelf != null && target.isBlank() && !downloads) IconButton(onClick = controller::refresh, enabled = !state.loading) {
                Icon(Icons.Outlined.Refresh, "刷新")
            }
        })
    }, snackbarHost = { SnackbarHost(snack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                downloads -> BiliDownloads(active)
                target.isNotBlank() -> {
                    val current = detail
                    if (current != null) key(target, account?.uid, account?.verifiedAt) {
                        detailState.SaveableStateProvider(detailStateKey) {
                            BiliDetailContent(current, api, active, onDownloads = { downloads = true })
                        }
                    } else if (detailError != null) BiliError(detailError!!) { detailVersion++ }
                    else CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                state.shelf == null -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth(), onClick = { login = true }) {
                            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (profile?.avatar?.isNotBlank() == true) AsyncImage(profile!!.avatar, "账号头像", Modifier.size(56.dp).clip(CircleShape))
                                else Icon(Icons.Outlined.AccountCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    Text(account?.name ?: "登录哔哩哔哩", style = MaterialTheme.typography.titleLarge)
                                    Text(when {
                                        !accountLoaded -> "正在读取账号…"
                                        account == null -> "扫码 / Cookie / 浏览器登录信息"
                                        account?.valid != true -> "登录已失效，点击重新登录"
                                        else -> "UID ${account?.uid} · Lv.${account?.level}" + if (account?.vip == true) " · 大会员" else ""
                                    }, style = MaterialTheme.typography.bodySmall)
                                    profile?.let { Text("关注 ${it.following} · 粉丝 ${it.followers}", style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                    accountError?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                    profileError?.let { message -> item { BiliError("账号资料：$message") { profileVersion++ } } }
                    item {
                        OutlinedTextField(input, { input = it }, modifier = Modifier.fillMaxWidth(), label = { Text("解析视频或番剧") },
                            placeholder = { Text("BV / av / ss / ep 号或分享链接") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { if (input.isNotBlank()) target = input.trim() }),
                            trailingIcon = { IconButton(enabled = input.isNotBlank(), onClick = { target = input.trim() }) { Icon(Icons.Outlined.Link, "解析链接") } })
                    }
                    item {
                        Text("我的内容", style = MaterialTheme.typography.titleMedium)
                        Text("与设置、哔哩番剧及默认配置的 AI 工具包共用账号", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(BiliShelf.entries.chunked(2)) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { shelf ->
                                OutlinedCard(onClick = {
                                    if (account?.valid == true) openShelf(shelf) else login = true
                                }, modifier = Modifier.weight(1f)) {
                                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(shelfIcon(shelf), null, tint = MaterialTheme.colorScheme.primary)
                                        Text(shelf.label)
                                    }
                                }
                            }
                        }
                    }
                    item { Text("选择内容后可播放或下载视频、音频与字幕。资源质量以当前账号实际权限为准。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                else -> LazyVerticalGrid(columns = GridCells.Adaptive(155.dp), state = libraryGridState, contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedTextField(listQuery, { listQuery = it }, label = { Text("筛选已加载内容（${state.items.size}）") },
                            singleLine = true, leadingIcon = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.fillMaxWidth())
                    }
                    val visibleItems = state.items.filter { it.title.contains(listQuery, true) || it.description.contains(listQuery, true) }
                    if (visibleItems.isEmpty() && listQuery.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Text("已加载内容中没有匹配项，可以继续加载更多", style = MaterialTheme.typography.bodySmall) }
                    items(visibleItems, key = { it.key }) { item ->
                        OutlinedCard(onClick = {
                            when {
                                item.folderId > 0 -> openShelf(BiliShelf.FOLDERS, item)
                                item.target.isNotBlank() -> target = item.target
                                else -> scope.launch { snack.showSnackbar("此记录不是可解析的视频或番剧") }
                            }
                        }) {
                            if (item.cover.isNotBlank()) AsyncImage(item.cover, null, Modifier.fillMaxWidth().aspectRatio(16f / 10f), contentScale = ContentScale.Crop)
                            else Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Folder, null, Modifier.size(40.dp)) }
                            Column(Modifier.padding(12.dp)) {
                                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text(item.description, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (state.loading) CircularProgressIndicator(Modifier.padding(16.dp))
                            else if (state.error != null) BiliError(state.error!!, controller::retry)
                            else if (state.loaded && state.items.isEmpty()) Text("暂无${state.shelf?.label}内容", Modifier.padding(24.dp))
                            else if (state.next != null) TextButton(onClick = { controller.load() }) { Text("加载更多") }
                            else Text(if (state.shelf in setOf(BiliShelf.LIKES, BiliShelf.COINS)) "已显示接口返回的近期记录" else "已全部加载", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    if (login && active) BilibiliLoginDialog(accountRepository) { login = false }
}

private fun shelfIcon(shelf: BiliShelf) = when (shelf) {
    BiliShelf.LIKES -> Icons.Outlined.ThumbUp
    BiliShelf.COINS -> Icons.Outlined.Paid
    BiliShelf.FOLDERS -> Icons.Outlined.Folder
    BiliShelf.HISTORY -> Icons.Outlined.History
    BiliShelf.BANGUMI -> Icons.Outlined.LiveTv
    BiliShelf.DRAMA -> Icons.Outlined.Movie
    BiliShelf.WATCH_LATER -> Icons.Outlined.WatchLater
    BiliShelf.UPLOADS -> Icons.Outlined.VideoLibrary
}

@Composable
internal fun BiliError(message: String, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = retry) { Text("重试") }
    }
}
