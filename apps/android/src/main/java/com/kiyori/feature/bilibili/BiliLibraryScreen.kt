package com.kiyori.feature.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.BilibiliLoginDialog
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BiliDetail
import com.kiyori.platform.bilibili.BiliItem
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliLibraryController
import com.kiyori.platform.bilibili.BiliPart
import com.kiyori.platform.bilibili.BiliShelf
import com.kiyori.platform.bilibili.BiliVideoSearchController
import com.kiyori.platform.bilibili.bangumiError
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** bilibilias 用户首页/内容列表的原生移植，颜色、导航和登录沿用 Kiyori。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliLibraryScreen(onBack: () -> Unit, onRootChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    val accountRepository = remember { BilibiliAccountRepository.getInstance(context) }
    val account by accountRepository.account.collectAsState()
    val api = remember { BiliLibraryApi(BangumiApi.getInstance(context)) }
    val controller = remember { BiliLibraryController(scope, api::page).apply { activate(false) } }
    val state by controller.state.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<BiliDetail?>(null) }
    var commentsPart by remember { mutableStateOf<BiliPart?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailVersion by remember { mutableIntStateOf(0) }
    var login by remember { mutableStateOf(false) }
    var accountLoaded by remember { mutableStateOf(false) }
    val openDownloads = LocalBiliOpenDownloads.current
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var keyword by rememberSaveable { mutableStateOf("") }
    var submittedKeyword by rememberSaveable { mutableStateOf("") }
    var searchReturnTarget by rememberSaveable { mutableStateOf("") }
    SideEffect { onRootChanged(target.isBlank() && !searching && state.shelf == null && commentsPart == null) }
    val searchController = remember { BiliVideoSearchController(scope, api::search) }
    val searchState by searchController.state.collectAsState()
    val searchGridState = rememberLazyGridState()
    fun submitSearch() {
        if (keyword.isBlank()) return
        focus.clearFocus()
        submittedKeyword = keyword.trim()
        searchController.search(submittedKeyword)
        scope.launch { searchGridState.scrollToItem(0) }
    }
    fun parseInput() {
        if (input.isBlank()) return
        focus.clearFocus()
        target = input.trim()
    }
    LaunchedEffect(searching, target, active) {
        if (searching && target.isBlank() && active && submittedKeyword.isBlank()) searchFocus.requestFocus()
    }
    LaunchedEffect(accountLoaded, account) {
        searchController.cancel()
        if (accountLoaded && submittedKeyword.isNotBlank()) searchController.search(submittedKeyword, active && searching && target.isBlank())
    }
    LaunchedEffect(active, searching, target) {
        if (!active || !searching || target.isNotBlank()) searchController.cancel()
        else if (!searchState.loaded && submittedKeyword.isNotBlank()) searchController.load()
    }
    var accountError by remember { mutableStateOf<String?>(null) }
    var ownerUid by rememberSaveable { mutableLongStateOf(-1) }
    var savedShelf by rememberSaveable { mutableStateOf("") }
    var savedFolder by rememberSaveable { mutableLongStateOf(0) }
    var listQuery by rememberSaveable { mutableStateOf("") }
    val libraryGridState = rememberLazyGridState()
    val libraryNearEnd by remember { derivedStateOf {
        val layout = libraryGridState.layoutInfo
        (libraryGridState.firstVisibleItemIndex > 0 || libraryGridState.firstVisibleItemScrollOffset > 0) &&
            layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 6
    } }
    LaunchedEffect(libraryNearEnd, state.next, state.loading, state.loaded, state.error, active, target, searching, listQuery) {
        // 筛选仅作用于已加载内容，不能因筛选后列表变短而遍历整个账号历史。
        if (active && target.isBlank() && !searching && listQuery.isBlank() && libraryNearEnd &&
            state.loaded && !state.loading && state.error == null && state.next != null) controller.load()
    }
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
        commentsPart = null
        if (!accountLoaded) return@LaunchedEffect
        val uid = account?.takeIf { it.valid }?.uid ?: 0
        if (ownerUid != -1L && uid != ownerUid) { target = ""; savedShelf = ""; savedFolder = 0 }
        ownerUid = uid
        controller.account(uid, account?.verifiedAt ?: 0)
        if (savedShelf.isNotBlank() && uid > 0) controller.open(BiliShelf.valueOf(savedShelf),
            savedFolder.takeIf { it > 0 }?.let { BiliItem("folder:$it", "收藏夹", "", "", folderId = it) })
    }
    LaunchedEffect(active, searching, target) {
        controller.activate(active && !searching && target.isBlank())
        if (!active) login = false
    }
    DisposableEffect(Unit) { onDispose { controller.cancel(); searchController.cancel() } }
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
            commentsPart != null -> commentsPart = null
            target.isNotBlank() -> { target = ""; detail = null }
            searching -> { searching = false; target = searchReturnTarget; searchReturnTarget = ""; focus.clearFocus() }
            state.folder != null -> openShelf(BiliShelf.FOLDERS)
            state.shelf != null -> openShelf(null)
            else -> onBack()
        }
    }
    BackHandler(active && !login && commentsPart == null) { back() }
    commentsPart?.let { part ->
        BiliCommentsScreen(part, detail?.title.orEmpty(), api, active) { commentsPart = null }
        return
    }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, topBar = {
        if (searching && target.isBlank()) BiliSearchTopBar(keyword, { keyword = it }, "搜索视频", searchFocus, ::back, ::submitSearch)
        else BiliTopBar(if (target.isNotBlank()) "视频详情" else state.folder?.title ?: state.shelf?.label ?: "哔哩哔哩 · 我的", ::back) {
            BiliBrowseActions("搜索视频") { if (!searching) searchReturnTarget = target; target = ""; searching = true }
        }
    }, snackbarHost = { SnackbarHost(snack) }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val columns = if (maxWidth < 600.dp) 2 else (maxWidth.value / 200f).toInt().coerceAtLeast(3)
            when {
                target.isNotBlank() -> {
                    val current = detail
                    if (current != null) key(target, account?.uid, account?.verifiedAt) {
                        detailState.SaveableStateProvider(detailStateKey) {
                            BiliDetailContent(current, api, active, onDownloads = openDownloads, onComments = { commentsPart = it }, onSeason = { target = "ss$it" })
                        }
                    } else if (detailError != null) BiliError(detailError!!) { detailVersion++ }
                    else CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                searching -> {
                    val nearEnd by remember { derivedStateOf {
                        val layout = searchGridState.layoutInfo
                        (searchGridState.firstVisibleItemIndex > 0 || searchGridState.firstVisibleItemScrollOffset > 0) &&
                            layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) >= layout.totalItemsCount - 6
                    } }
                    LaunchedEffect(nearEnd, searchState.next, searchState.loaded, searchState.loading, searchState.error, active) {
                        if (active && nearEnd && searchState.loaded && !searchState.loading && searchState.error == null) searchController.load()
                    }
                    LazyVerticalGrid(columns = GridCells.Fixed(columns), state = searchGridState, modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(searchState.items, key = { it.key }) { item -> BiliVideoCard(item) { focus.clearFocus(); target = item.target } }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                when {
                                    searchState.loading -> CircularProgressIndicator(Modifier.size(28.dp))
                                    searchState.error != null -> BiliError(searchState.error!!, searchController::load)
                                    searchState.loaded && searchState.items.isEmpty() -> Text("没有找到相关视频，试试其他关键词", style = MaterialTheme.typography.bodyMedium)
                                    searchState.loaded && searchState.next == null -> Text("已显示全部搜索结果", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                state.shelf == null -> {
                    val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + bottomClearance),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item {
                            BiliAccountCard(account, accountLoaded, accountError, active) { login = true }
                            Text("与设置和默认 AI 工具包共用账号", Modifier.padding(top = 6.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        item { BiliParseField(input, { input = it }, onSubmit = ::parseInput) }
                        item {
                            Text("我的内容", style = MaterialTheme.typography.titleMedium)
                            BiliShelfGrid { shelf ->
                                if (account?.valid == true) openShelf(shelf) else login = true
                            }
                        }
                }
                }
                else -> LazyVerticalGrid(columns = GridCells.Fixed(columns), state = libraryGridState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        KiyoriSearchField(listQuery, { listQuery = it }, placeholder = "筛选已加载内容（${state.items.size}）",
                            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) }, modifier = Modifier.weight(1f),
                            trailingIcon = { Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                if (listQuery.isNotEmpty()) IconButton(onClick = { listQuery = "" }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.Close, "清空筛选", Modifier.size(18.dp))
                                }
                            } })
                        IconButton(onClick = controller::refresh, enabled = !state.loading) { Icon(Icons.Outlined.Refresh, "刷新", tint = kiyoriIconColor(Icons.Outlined.Refresh)) }
                        }
                    }
                    val visibleItems = state.items.filter { it.title.contains(listQuery, true) || it.description.contains(listQuery, true) }
                    if (visibleItems.isEmpty() && listQuery.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Text("已加载内容中没有匹配项，清空筛选可继续浏览", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
                    items(visibleItems, key = { it.key }) { item ->
                        BiliVideoCard(item) {
                            when {
                                item.folderId > 0 -> openShelf(BiliShelf.FOLDERS, item)
                                item.target.isNotBlank() -> target = item.target
                                else -> scope.launch { snack.showSnackbar("此记录不是可解析的视频或番剧") }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (state.loading) CircularProgressIndicator(Modifier.padding(16.dp))
                            else if (state.error != null) BiliError(state.error!!, controller::retry)
                            else if (state.loaded && state.items.isEmpty()) Text("暂无${state.shelf?.label}内容", Modifier.padding(24.dp))
                            else if (state.next == null) Text(if (state.shelf in setOf(BiliShelf.LIKES, BiliShelf.COINS)) "已显示接口返回的近期记录" else "已全部加载", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    if (login && active) BilibiliLoginDialog(accountRepository) { login = false }
}

@Composable
internal fun BiliShelfGrid(onOpen: (BiliShelf) -> Unit) {
    com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(Modifier.padding(top = 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val available = maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale
            val count = when {
                available >= 320 -> 4
                available >= 240 -> 3
                else -> 2
            }
            Column {
                BiliShelf.entries.chunked(count).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { shelf ->
                            Column(Modifier.weight(1f).clickable {
                                onOpen(shelf)
                            }.padding(horizontal = 4.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(shelfIcon(shelf), null, tint = kiyoriIconColor(shelfIcon(shelf)))
                                Text(shelf.label, style = MaterialTheme.typography.labelLarge,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                        if (row.size < count) Spacer(Modifier.weight((count - row.size).toFloat()))
                    }
                }
            }
        }
    }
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
    com.kiyori.ui.components.KiyoriStateMessage(
        title = "内容加载失败",
        description = message.takeUnless { it == "内容加载失败" }.orEmpty(),
        action = { TextButton(onClick = retry) { Text("重试") } },
    )
}
