package com.ai.assistance.operit.ui.features.toolbox.bangumi

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.platform.bilibili.*
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.features.player.PlayerActivity
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.main.shell.BilibiliLoginDialog
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 对照 xiaomiao-player 的番剧页面结构移植；沿用 Kiyori 主题、路由与唯一播放器。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BangumiScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val api = remember { BangumiApi.getInstance(context) }
    val accounts = remember { BilibiliAccountRepository.getInstance(context) }
    val account by accounts.account.collectAsState()
    var accountLoaded by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var login by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val home = remember { BangumiPager(scope) }
    val search = remember { BangumiPager(scope) }
    val index = remember { BangumiPager(scope) }
    var route by rememberSaveable { mutableStateOf("home") }
    var parent by rememberSaveable { mutableStateOf("home") }
    var seasonId by rememberSaveable { mutableLongStateOf(0) }
    var episodeRef by rememberSaveable { mutableStateOf(false) }
    var keyword by rememberSaveable { mutableStateOf("") }
    var submittedKeyword by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf<List<BangumiFilter>>(emptyList()) }
    var selected by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var filtersError by remember { mutableStateOf<String?>(null) }
    var filtersLoading by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var days by remember { mutableStateOf<List<BangumiDay>>(emptyList()) }
    var dayIndex by rememberSaveable { mutableIntStateOf(0) }
    var timelineError by remember { mutableStateOf<String?>(null) }
    var timelineLoading by remember { mutableStateOf(true) }
    var timelineVersion by remember { mutableIntStateOf(0) }
    var filterVersion by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<BangumiSeason?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailVersion by remember { mutableIntStateOf(0) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var allEpisodes by rememberSaveable { mutableStateOf(false) }
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var linkError by remember { mutableStateOf<String?>(null) }
    var linkLoading by remember { mutableStateOf(false) }
    var linkJob by remember { mutableStateOf<Job?>(null) }
    var playing by remember { mutableStateOf(false) }
    var playJob by remember { mutableStateOf<Job?>(null) }
    var playGeneration by remember { mutableLongStateOf(0) }
    var quality by rememberSaveable { mutableIntStateOf(80) }
    val snackbar = remember { SnackbarHostState() }
    val homeScroll = rememberLazyGridState()
    val indexScroll = rememberLazyGridState()
    val searchScroll = rememberLazyGridState()
    fun back() {
        playGeneration++; playJob?.cancel(); playing = false
        when {
            route == "detail" && allEpisodes -> allEpisodes = false
            route == "detail" -> { route = parent; detail = null }
            route != "home" -> route = "home"
            else -> onBack()
        }
    }
    fun open(card: BangumiCard) {
        parent = route; seasonId = card.id; episodeRef = false; detail = null; detailError = null
        reverse = false; allEpisodes = false; descriptionExpanded = false; route = "detail"
    }
    fun submitSearch() {
        val query = keyword.trim()
        if (query.isEmpty()) return
        focus.clearFocus()
        submittedKeyword = query
        search.reset { api.search(query, it) }
        scope.launch { searchScroll.scrollToItem(0) }
    }
    LaunchedEffect(Unit) {
        try { accounts.load() }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { accountError = bangumiError(e) }
        finally { accountLoaded = true }
    }
    LaunchedEffect(accountLoaded, account) {
        if (!accountLoaded) return@LaunchedEffect
        playGeneration++; playJob?.cancel(); playing = false
        home.reset(api::recommend)
        if (submittedKeyword.isNotBlank()) { val query = submittedKeyword; search.reset { api.search(query, it) } }
        if (selected.isNotEmpty()) { val params = selected; index.reset { api.index(it, params) } }
    }
    LaunchedEffect(active) { if (!active) { playGeneration++; playJob?.cancel(); playing = false; linkJob?.cancel(); linkDialog = false; login = false } }
    LaunchedEffect(timelineVersion, accountLoaded, account, active) {
        if (!accountLoaded || !active) return@LaunchedEffect
        timelineLoading = true; timelineError = null
        days = emptyList()
        try { days = api.timeline(); dayIndex = days.indexOfFirst { it.today }.coerceAtLeast(0) }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { timelineError = bangumiError(error) }
        finally { timelineLoading = false }
    }
    LaunchedEffect(route, filterVersion) {
        if (route != "index" || filters.isNotEmpty()) return@LaunchedEffect
        filtersLoading = true; filtersError = null
        try {
            filters = api.conditions().filter { it.field.isNotBlank() && it.values.isNotEmpty() }
            selected = filters.associate { it.field to it.values.first().first }
            val params = selected; index.reset { api.index(it, params) }
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) { filtersError = bangumiError(error) }
        finally { filtersLoading = false }
    }
    LaunchedEffect(route, seasonId, episodeRef, detailVersion, accountLoaded, account, active) {
        if (route != "detail" || !accountLoaded || !active) return@LaunchedEffect
        detail = null; detailError = null
        try { detail = api.season(seasonId, episodeRef) }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { detailError = bangumiError(error) }
    }
    BackHandler(enabled = active && !login) { back() }
    fun play(ep: BangumiEpisode) {
        val season = detail ?: return
        if (playing) return
        playing = true
        val generation = ++playGeneration
        playJob = scope.launch {
            try {
                val selectedQuality = quality
                suspend fun resolve(episode: BangumiEpisode): PlayerMediaRequest {
                    val media = api.playback(episode, selectedQuality)
                    return PlayerMediaRequest("bilibili-ep-${episode.id}-${System.nanoTime()}", media.video,
                        "${season.card.title} · ${episode.displayTitle}",
                        headers = mapOf("User-Agent" to BANGUMI_UA, "Referer" to "https://www.bilibili.com/"),
                        source = PlayerMediaSource.BILIBILI, externalAudioUri = media.audio, persistPlaybackHistory = false,
                        originalSource = "https://www.bilibili.com/bangumi/play/ep${episode.id}", originalSourceType = "bilibili_episode")
                }
                val current = resolve(ep)
                val queue = season.episodes.map { episode ->
                    val base = if (episode.id == ep.id) current else PlayerMediaRequest("bilibili-ep-${episode.id}",
                        "https://www.bilibili.com/bangumi/play/ep${episode.id}", "${season.card.title} · ${episode.displayTitle}",
                        source = PlayerMediaSource.BILIBILI, persistPlaybackHistory = false)
                    base.copy(resolveForPlayback = { resolve(episode) })
                }
                PlayerSession.getInstance(context).openQueue(queue, season.episodes.indexOfFirst { it.id == ep.id }, PlayerPresentation.FULLSCREEN_PLAYER)
                context.startActivity(PlayerActivity.createReuseSessionIntent(context))
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { if (generation == playGeneration) { playing = false; snackbar.showSnackbar(bangumiError(error)) } }
            finally { if (generation == playGeneration) playing = false }
        }
    }
    Scaffold(modifier = Modifier.fillMaxSize(), snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(title = {
            if (route == "search") TextField(keyword, { keyword = it }, placeholder = { Text("搜索番剧") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface))
            else Text(when (route) { "index" -> "索引"; "detail" -> if (allEpisodes) "全部剧集" else "番剧详情"; else -> "哔哩番剧" })
        }, navigationIcon = { IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") } }, actions = {
            IconButton(onClick = { login = true }, enabled = accountLoaded) { Icon(Icons.Outlined.AccountCircle, "哔哩哔哩账号") }
            if (route == "home") IconButton(onClick = { linkDialog = true }) { Icon(Icons.Outlined.Link, "解析番剧链接") }
            if (route == "home" || route == "search") IconButton(onClick = { if (route == "search") submitSearch() else route = "search" }) { Icon(Icons.Outlined.Search, "搜索") }
        })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (route) {
                "detail" -> {
                    val season = detail
                    if (season == null) BangumiStatus(detailError, detailError == null) { detailVersion++ }
                    else BangumiDetail(season, allEpisodes, { allEpisodes = true }, reverse, { reverse = !reverse },
                        descriptionExpanded, { descriptionExpanded = !descriptionExpanded }, quality, { quality = it },
                        { id -> seasonId = id; episodeRef = false; allEpisodes = false }, ::play)
                }
                else -> {
                    val pager = when (route) { "search" -> search; "index" -> index; else -> home }
                    val state by pager.state.collectAsState()
                    val scroll = when (route) { "search" -> searchScroll; "index" -> indexScroll; else -> homeScroll }
                    val nearEnd by remember(scroll) { derivedStateOf {
                        val info = scroll.layoutInfo
                        info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
                    } }
                    LaunchedEffect(nearEnd, state.page, route) { if (nearEnd && state.started) pager.loadMore() }
                    PullToRefreshBox(isRefreshing = state.loading && state.items.isNotEmpty(), onRefresh = {
                        pager.refresh(); if (route == "home") timelineVersion++
                    }) {
                        LazyVerticalGrid(columns = if (route == "search") GridCells.Fixed(1) else GridCells.Adaptive(108.dp), state = scroll,
                            contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (route == "home") {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Column {
                                        OutlinedCard(onClick = { login = true }, enabled = accountLoaded, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                                            ListItem(headlineContent = { Text(account?.name ?: "登录哔哩哔哩") },
                                                supportingContent = { Text(accountError ?: when {
                                                    !accountLoaded -> "正在读取账号…"
                                                    account == null -> "与设置、哔哩资源和 AI 工具包共用账号"
                                                    account?.valid != true -> "登录已失效，点击重新登录"
                                                    else -> if (account?.vip == true) "大会员 · 与设置账号同步" else "已登录 · 与设置账号同步"
                                                }) }, leadingContent = { Icon(Icons.Outlined.AccountCircle, null) })
                                        }
                                        Text("追番时间表", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        if (timelineLoading || timelineError != null) BangumiStatus(timelineError, timelineLoading) { timelineVersion++ }
                                        if (days.isNotEmpty()) {
                                            LazyRow(state = rememberLazyListState(initialFirstVisibleItemIndex = dayIndex), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(days.size) { i -> val day = days[i]
                                                    FilterChip(dayIndex == i, { dayIndex = i }, label = { Text("${day.date} ${if (day.today) "今天" else "周" + "一二三四五六日".getOrElse(day.week - 1) { ' ' }}") })
                                                }
                                            }
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                items(days.getOrNull(dayIndex)?.items.orEmpty(), key = { "${it.id}-${it.episodeId}" }) { card -> BangumiCoverCard(card, Modifier.width(110.dp), onClick = { open(card) }) }
                                            }
                                            if (days.getOrNull(dayIndex)?.items.isNullOrEmpty()) Text("当天暂无更新", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("推荐", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            TextButton(onClick = { route = "index" }) { Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp)); Text("索引") }
                                        }
                                    }
                                }
                            }
                            if (route == "index") item(span = { GridItemSpan(maxLineSpan) }) {
                                Column {
                                    if (filtersLoading || filtersError != null) BangumiStatus(filtersError, filtersLoading) { filterVersion++ }
                                    val visible = if (expanded || filters.size <= 5) filters else filters.take((filters.size + 1) / 2)
                                    visible.forEach { filter ->
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(filter.values, key = { it.first }) { value -> FilterChip(selected[filter.field] == value.first, {
                                                selected = selected + (filter.field to value.first)
                                                val params = selected; index.reset { api.index(it, params) }
                                                scope.launch { indexScroll.scrollToItem(0) }
                                            }, label = { Text(value.second) }) }
                                        }
                                    }
                                    if (filters.size > 5) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(if (expanded) "收起" else "展开") }
                                }
                            }
                            items(state.items, key = { it.id }) { card ->
                                if (route == "search") BangumiSearchCard(card) { open(card) }
                                else BangumiCoverCard(card, onClick = { open(card) })
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                when {
                                    state.loading || state.error != null -> BangumiStatus(state.error, state.loading, pager::retry)
                                    !state.started && route == "search" -> Text("输入关键词搜索番剧", Modifier.padding(24.dp))
                                    state.started && state.items.isEmpty() -> Text(if (route == "search") "没有找到相关番剧" else "暂无内容", Modifier.padding(24.dp))
                                    state.started && state.hasNext -> TextButton(onClick = pager::loadMore, modifier = Modifier.fillMaxWidth()) { Text("加载更多") }
                                    state.started -> Text("已经到底了", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (login && active) BilibiliLoginDialog(accounts) { login = false; accountError = null }
    if (playing) AlertDialog(onDismissRequest = { playGeneration++; playJob?.cancel(); playing = false }, title = { Text("正在解析播放地址") },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {},
        dismissButton = { TextButton(onClick = { playGeneration++; playJob?.cancel(); playing = false }) { Text("取消") } })
    if (linkDialog) AlertDialog(onDismissRequest = { linkJob?.cancel(); linkDialog = false }, title = { Text("解析番剧链接") }, text = {
        OutlinedTextField(link, { link = it; linkError = null }, enabled = !linkLoading, label = { Text("番剧链接或 ss / ep 号") }, isError = linkError != null,
            supportingText = { Text(linkError ?: "支持番剧 ss / ep 链接与 b23.tv 短链") })
    }, confirmButton = { TextButton(enabled = !linkLoading, onClick = {
        linkLoading = true; linkError = null
        linkJob = scope.launch {
            try {
                val ref = api.resolveLink(link)
                parent = "home"; seasonId = ref.id; episodeRef = ref.episode; allEpisodes = false; detail = null; route = "detail"; linkDialog = false
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { linkError = bangumiError(error) }
            finally { linkLoading = false }
        }
    }) { Text(if (linkLoading) "解析中…" else "解析") } }, dismissButton = { TextButton(onClick = { linkJob?.cancel(); linkDialog = false }) { Text("取消") } })
}

@Composable
internal fun BangumiStatus(error: String?, loading: Boolean, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (loading) CircularProgressIndicator(Modifier.size(28.dp))
        else if (error != null) { Text(error); TextButton(onClick = retry) { Text("重试") } }
    }
}

@Composable
internal fun BangumiCoverCard(card: BangumiCard, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = card.id > 0, onClick = onClick)) {
        Box {
            AsyncImage(card.cover, card.title, Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest), contentScale = ContentScale.Crop)
            if (card.badge.isNotBlank()) Surface(Modifier.align(Alignment.TopEnd).padding(3.dp), color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(4.dp)) {
                Text(card.badge, Modifier.padding(horizontal = 4.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
            if (card.corner.isNotBlank()) Surface(Modifier.align(Alignment.BottomStart), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
                Text(card.corner, Modifier.padding(3.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        Text(card.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        Text(card.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BangumiSearchCard(card: BangumiCard, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AsyncImage(card.cover, card.title, Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentScale = ContentScale.Crop)
        Column { Text(card.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (card.score.isNotBlank()) Text("★ ${card.score}", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun BangumiDetail(season: BangumiSeason, all: Boolean, showAll: () -> Unit, reverse: Boolean, toggleReverse: () -> Unit,
    expanded: Boolean, toggleDescription: () -> Unit, quality: Int, selectQuality: (Int) -> Unit, selectSeason: (Long) -> Unit, play: (BangumiEpisode) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!all) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AsyncImage(season.card.cover, season.card.title, Modifier.size(108.dp, 150.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentScale = ContentScale.Crop)
                    Column { Text(season.card.title, style = MaterialTheme.typography.titleLarge)
                        if (season.card.score.isNotBlank()) Text("★ ${season.card.score}", color = MaterialTheme.colorScheme.primary)
                        Text(season.card.subtitle, style = MaterialTheme.typography.bodySmall)
                        Text(season.metadata, style = MaterialTheme.typography.bodySmall)
                        Text(season.statistics, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { Column { Text(season.description, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = toggleDescription) { Text(if (expanded) "收起简介" else "展开简介") } } }
            if (season.seasons.isNotEmpty()) item { Column { Text("多季", style = MaterialTheme.typography.titleMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(season.seasons, key = { it.id }) { card ->
                    OutlinedCard(onClick = { selectSeason(card.id) }, border = androidx.compose.foundation.BorderStroke(if (card.id == season.card.id) 2.dp else 1.dp,
                        if (card.id == season.card.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                        BangumiCoverCard(card, Modifier.width(100.dp)) { selectSeason(card.id) }
                    }
                } }
            } }
        }
        item {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("选集（${season.episodes.size}）", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = toggleReverse) { Text(if (reverse) "倒序" else "正序") }
                }
                Text("播放画质（以账号实际可用档位为准）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(listOf(32 to "480P", 64 to "720P", 80 to "1080P", 120 to "4K")) { (qn, label) ->
                    FilterChip(quality == qn, { selectQuality(qn) }, label = { Text(label) })
                } }
            }
        }
        val episodes = if (reverse) season.episodes.reversed() else season.episodes
        items(if (all) episodes else episodes.take(12), key = { it.id }) { ep ->
            OutlinedCard(onClick = { play(ep) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.PlayCircle, "播放")
                    Text(ep.displayTitle, Modifier.weight(1f))
                    if (ep.badge.isNotBlank()) Text(ep.badge, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (season.episodes.isEmpty()) item { Text("暂无可播放剧集") }
        if (!all && episodes.size > 12) item { TextButton(onClick = showAll, modifier = Modifier.fillMaxWidth()) { Text("查看全部 ${episodes.size} 集") } }
    }
}
