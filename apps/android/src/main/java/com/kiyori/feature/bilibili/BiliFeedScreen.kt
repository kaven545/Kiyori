package com.kiyori.feature.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BiliBrowseApi
import com.kiyori.platform.bilibili.BiliBrowseController
import com.kiyori.platform.bilibili.BiliBrowsePage
import com.kiyori.platform.bilibili.BiliBrowseState
import com.kiyori.platform.bilibili.BiliFeed
import com.kiyori.platform.bilibili.BiliItem
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.bangumiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliFeedScreen(feed: BiliFeed, onBack: () -> Unit, onRootChanged: (Boolean) -> Unit) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    val accounts = remember { BilibiliAccountRepository.getInstance(context) }
    val account by accounts.account.collectAsState()
    val api = remember { BangumiApi.getInstance(context) }
    val browse = remember { BiliBrowseApi(api) }
    val library = remember { BiliLibraryApi(api) }
    val home = remember { BiliBrowseController<BiliItem>(scope, { it.key }) }
    val search = remember { BiliBrowseController<BiliItem>(scope, { it.key }) }
    var loaded by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var accountVersion by remember { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var keyword by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    val homeScroll = rememberLazyGridState()
    val searchScroll = rememberLazyGridState()
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(accountVersion) {
        try { accounts.load(); loaded = true; accountError = null }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { accountError = bangumiError(e) }
    }
    LaunchedEffect(account, loaded) {
        if (!loaded) return@LaunchedEffect
        home.reset { browse.feed(feed, it) }
        if (submitted.isNotBlank()) {
            val query = submitted
            search.reset { val page = library.search(query, it); BiliBrowsePage(page.items, page.next != null) }
        }
    }
    LaunchedEffect(active, loaded, searching, target) {
        home.activate(active && loaded && !searching && target.isBlank())
        search.activate(active && loaded && searching && target.isBlank() && submitted.isNotBlank())
    }
    DisposableEffect(Unit) { onDispose { home.cancel(); search.cancel() } }
    SideEffect { onRootChanged(!searching && target.isBlank()) }
    fun back() {
        focus.clearFocus()
        when { target.isNotBlank() -> target = ""; searching -> searching = false; else -> onBack() }
    }
    BackHandler(active && target.isBlank()) { back() }
    if (target.isNotBlank()) { BiliResourceScreen(target, ::back); return }
    LaunchedEffect(active, searching) { if (active && searching && submitted.isBlank()) requester.requestFocus() }
    fun submit() {
        if (keyword.isBlank()) return
        focus.clearFocus(); submitted = keyword.trim()
        val query = submitted
        search.reset { val page = library.search(query, it); BiliBrowsePage(page.items, page.next != null) }
        search.activate(active && loaded)
        scope.launch { searchScroll.scrollToItem(0) }
    }
    Scaffold(containerColor = com.kiyori.design.theme.kiyoriSurfaceColors().groupedPage, topBar = {
        if (searching) BiliSearchTopBar(keyword, { keyword = it }, "搜索视频", requester, ::back, ::submit)
        else BiliTopBar("哔哩哔哩 · ${feed.label}", ::back) {
            BiliBrowseActions("搜索视频") { searching = true }
        }
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val controller = if (searching) search else home
            val state by controller.state.collectAsState()
            val scroll = if (searching) searchScroll else homeScroll
            val columns = if (maxWidth < 600.dp) 2 else (maxWidth.value / 200f).toInt().coerceAtLeast(3)
            val nearEnd by remember(scroll) { derivedStateOf {
                val layout = scroll.layoutInfo
                // 首屏不足一屏时只显示手动加载，避免页脚入视口自动连发多页请求。
                (scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0) &&
                    layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 6
            } }
            LaunchedEffect(active, nearEnd, state.page, state.loading, searching) {
                if (active && nearEnd && state.loaded) controller.load(automatic = true)
            }
            val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
            PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = controller::refresh) {
                LazyVerticalGrid(GridCells.Fixed(columns), state = scroll,
                    modifier = Modifier.fillMaxSize().background(com.kiyori.design.theme.kiyoriSurfaceColors().groupedPage),
                    contentPadding = PaddingValues(start = 6.dp, top = 6.dp, end = 6.dp, bottom = 6.dp + bottomClearance),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.items, key = { it.key }) { item -> BiliVideoCard(item) { target = item.target; focus.clearFocus() } }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        if (accountError != null) BiliError(accountError!!) { accountVersion++ }
                        else if (!loaded) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        else BiliBrowseFooter(state, { controller.load() }, controller::refresh,
                            if (searching && submitted.isBlank()) "输入关键词搜索视频" else "暂无可展示的视频")
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T> BiliBrowseFooter(state: BiliBrowseState<T>, load: () -> Unit, refresh: () -> Unit, empty: String) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            state.loading -> CircularProgressIndicator(Modifier.size(28.dp))
            state.error != null -> BiliError(state.error, load)
            state.limitReached -> { Text("已保留 ${state.items.size} 条内容，刷新可开始新一轮浏览"); TextButton(onClick = refresh) { Text("刷新列表") } }
            state.autoPaused -> { Text("本批没有新增内容，已暂停自动加载"); TextButton(onClick = load) { Text("继续加载") } }
            state.items.isEmpty() -> Text(empty)
            !state.hasMore -> Text("已经到底了", style = MaterialTheme.typography.bodySmall)
            else -> TextButton(onClick = load) { Text("加载更多") }
        }
    }
}
