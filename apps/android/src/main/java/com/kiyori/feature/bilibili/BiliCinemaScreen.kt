package com.kiyori.feature.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.feature.bilibili.bangumi.BangumiChoiceChip
import com.kiyori.feature.bilibili.bangumi.BangumiCoverCard
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BangumiCard
import com.kiyori.platform.bilibili.BangumiFilter
import com.kiyori.platform.bilibili.BiliBrowseApi
import com.kiyori.platform.bilibili.BiliBrowseController
import com.kiyori.platform.bilibili.BiliBrowseState
import com.kiyori.platform.bilibili.BiliCinema
import com.kiyori.platform.bilibili.bangumiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun BiliCinemaScreen(onBack: () -> Unit, onRootChanged: (Boolean) -> Unit) {
    val active = LocalIsCurrentScreen.current
    var category by rememberSaveable { mutableStateOf(BiliCinema.MOVIE) }
    var visited by rememberSaveable { mutableIntStateOf(1) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    val requester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val api = remember { BiliBrowseApi(BangumiApi.getInstance(context)) }
    val scope = rememberCoroutineScope()
    val search = remember { BiliBrowseController<BangumiCard>(scope, { "${it.id}" }) }
    val searchState by search.state.collectAsState()
    val searchScroll = rememberLazyGridState()
    val accounts = remember { BilibiliAccountRepository.getInstance(context) }
    val account by accounts.account.collectAsState()
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var accountVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(accountVersion) {
        try { accounts.load(); loaded = true; error = null }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { error = bangumiError(e) }
    }
    LaunchedEffect(loaded, account, submitted) {
        if (loaded && submitted.isNotBlank()) { val query = submitted; search.reset { api.searchCinema(query, it) } }
    }
    LaunchedEffect(active, searching, target, loaded, submitted) {
        search.activate(active && searching && target.isBlank() && loaded && submitted.isNotBlank())
    }
    DisposableEffect(Unit) { onDispose { search.cancel() } }
    SideEffect { onRootChanged(!searching && target.isBlank()) }
    fun back() { focus.clearFocus(); when { target.isNotBlank() -> target = ""; searching -> searching = false; else -> onBack() } }
    BackHandler(active && target.isBlank()) { back() }
    val browseVisible = !searching && target.isBlank()
    Column(Modifier.fillMaxSize().background(com.kiyori.design.theme.kiyoriSurfaceColors().groupedPage)) {
        // 分类和搜索组件保持组合；深层页覆盖后暂停所有读取，返回不丢筛选/列表/滚动位置。
        Box(Modifier.weight(1f)) {
            BiliRetainedPage(browseVisible) {
                Column(Modifier.fillMaxSize()) {
                    BiliTopBar("哔哩哔哩 · 影视", ::back) {
                        BiliBrowseActions("搜索影视") { searching = true }
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(BiliCinema.entries) { item -> BangumiChoiceChip(category == item, item.label) {
                            visited = visited or (1 shl item.ordinal); category = item
                        } }
                    }
                    Box(Modifier.weight(1f)) {
                        BiliCinema.entries.forEach { item -> if (visited and (1 shl item.ordinal) != 0) key(item) {
                            BiliRetainedPage(category == item) {
                                BiliCinemaCategory(item, api, active && browseVisible && category == item && loaded,
                                    "${account?.uid}:${account?.valid}:${account?.verifiedAt}", error, { accountVersion++ }) { target = "ss${it.id}" }
                            }
                        } }
                    }
                }
            }
            BiliRetainedPage(searching && target.isBlank()) {
                Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                    BiliSearchTopBar(keyword, { keyword = it }, "搜索电影、电视剧、纪录片、综艺", requester, ::back, {
                        if (keyword.isNotBlank()) {
                            focus.clearFocus()
                            if (submitted == keyword.trim()) search.refresh() else submitted = keyword.trim()
                            scope.launch { searchScroll.scrollToItem(0) }
                        }
                    })
                    BiliCinemaGrid(searchState, searchScroll, active && searching && target.isBlank(), {},
                        { search.load(it) }, search::refresh, if (submitted.isBlank()) "输入关键词搜索影视" else "没有找到相关影视") { target = "ss${it.id}" }
                }
            }
            if (target.isNotBlank()) BiliResourceScreen(target, ::back)
        }
    }
    LaunchedEffect(active, searching, target) { if (active && searching && target.isBlank() && submitted.isBlank()) requester.requestFocus() }
}

@Composable
private fun BiliCinemaCategory(category: BiliCinema, api: BiliBrowseApi, active: Boolean, accountKey: String,
    accountError: String?, retryAccount: () -> Unit, open: (BangumiCard) -> Unit) {
    val scope = rememberCoroutineScope()
    val controller = remember { BiliBrowseController<BangumiCard>(scope, { "${it.id}" }) }
    val state by controller.state.collectAsState()
    val scroll = rememberLazyGridState()
    var filters by remember { mutableStateOf<List<BangumiFilter>>(emptyList()) }
    var selected by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var filterError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(accountKey) {
        // 即使后台账号变化也清掉旧内容，但将新请求延迟到该分类再次可见。
        val params = selected
        controller.reset { api.cinema(category, it, params) }
    }
    LaunchedEffect(active, version) {
        if (!active || filters.isNotEmpty()) return@LaunchedEffect
        loading = true; filterError = null
        try {
            filters = api.conditions(category)
            selected = filters.associate { it.field to it.values.first().first }
            val params = selected
            controller.reset { api.cinema(category, it, params) }
        } catch (c: CancellationException) { throw c }
        catch (e: Exception) { filterError = bangumiError(e) }
        finally { loading = false }
    }
    LaunchedEffect(active, filters.isNotEmpty()) { controller.activate(active && filters.isNotEmpty()) }
    DisposableEffect(Unit) { onDispose { controller.cancel() } }
    BiliCinemaGrid(state, scroll, active, {
        when {
            accountError != null -> BiliError(accountError, retryAccount)
            filterError != null -> BiliError(filterError!!) { version++ }
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        filters.forEach { filter ->
            LazyRow(contentPadding = PaddingValues(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(filter.values, key = { it.first }) { value ->
                    BangumiChoiceChip(selected[filter.field] == value.first, value.second) {
                        selected = selected + (filter.field to value.first)
                        val params = selected
                        controller.reset { api.cinema(category, it, params) }
                        scope.launch { scroll.scrollToItem(0) }
                    }
                }
            }
        }
    }, { controller.load(it) }, controller::refresh, "暂无${category.label}内容", open)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BiliCinemaGrid(state: BiliBrowseState<BangumiCard>, scroll: LazyGridState, active: Boolean,
    header: @Composable () -> Unit, load: (Boolean) -> Unit, refresh: () -> Unit, empty: String, open: (BangumiCard) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (maxWidth < 600.dp) 3 else (maxWidth.value / 150f).toInt().coerceAtLeast(4)
        val nearEnd by remember { derivedStateOf {
            val layout = scroll.layoutInfo
            (scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0) &&
                layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 6
        } }
        LaunchedEffect(active, nearEnd, state.page, state.loading) { if (active && nearEnd && state.loaded) load(true) }
        val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
        PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = refresh) {
            LazyVerticalGrid(GridCells.Fixed(columns), state = scroll, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + bottomClearance),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { Column { header() } }
                items(state.items, key = { it.id }) { card -> BangumiCoverCard(card, onClick = { open(card) }) }
                item(span = { GridItemSpan(maxLineSpan) }) { BiliBrowseFooter(state, { load(false) }, refresh, empty) }
            }
        }
    }
}
