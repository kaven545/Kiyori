package com.ai.assistance.operit.ui.features.toolbox.bangumi

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.ui.features.toolbox.bilibili.*
import com.ai.assistance.operit.ui.components.kiyoriIconColor
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.kiyori.design.theme.KiyoriSearchGeometry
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
internal fun BangumiScreen(onBack: () -> Unit, onRootChanged: (Boolean) -> Unit = {}) {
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
    val searchFocus = remember { FocusRequester() }
    val home = remember { BangumiPager(scope).apply { activate(false) } }
    val search = remember { BangumiPager(scope).apply { activate(false) } }
    val index = remember { BangumiPager(scope).apply { activate(false) } }
    var route by rememberSaveable { mutableStateOf("home") }
    var resourceTarget by rememberSaveable { mutableStateOf("") }
    SideEffect { onRootChanged(route == "home" && resourceTarget.isBlank()) }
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
    var timelineLoadedKey by remember { mutableStateOf("") }
    var filterVersion by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<BangumiSeason?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailVersion by remember { mutableIntStateOf(0) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var allEpisodes by rememberSaveable { mutableStateOf(false) }
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }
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
    val detailHolder = rememberSaveableStateHolder()
    val detailStateKey = "$seasonId:$episodeRef:${account?.uid}:${account?.verifiedAt}"
    DisposableEffect(detailStateKey) { onDispose { detailHolder.removeState(detailStateKey) } }
    LaunchedEffect(active, route, resourceTarget) {
        home.activate(active && route == "home" && resourceTarget.isBlank())
        search.activate(active && route == "search" && resourceTarget.isBlank())
        index.activate(active && route == "index" && resourceTarget.isBlank())
    }
    DisposableEffect(Unit) { onDispose { home.activate(false); search.activate(false); index.activate(false) } }
    fun back() {
        focus.clearFocus()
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
    fun resolveLink() {
        if (linkLoading || link.isBlank()) return
        focus.clearFocus()
        linkLoading = true; linkError = null
        val input = link
        linkJob = scope.launch {
            try {
                val ref = api.resolveLink(input)
                parent = "home"; seasonId = ref.id; episodeRef = ref.episode
                allEpisodes = false; reverse = false; descriptionExpanded = false
                detail = null; detailError = null; route = "detail"
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { linkError = bangumiError(e) }
            finally { linkLoading = false }
        }
    }
    fun submitSearch() {
        val query = keyword.trim()
        if (query.isEmpty()) return
        focus.clearFocus()
        submittedKeyword = query
        search.reset { api.search(query, it) }
        scope.launch { searchScroll.scrollToItem(0) }
    }
    LaunchedEffect(route, active) {
        if (route == "search" && active && submittedKeyword.isBlank()) searchFocus.requestFocus()
    }
    LaunchedEffect(route) { if (route != "home") linkJob?.cancel() }
    LaunchedEffect(Unit) {
        try { accounts.load() }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { accountError = bangumiError(e) }
        finally { accountLoaded = true }
    }
    LaunchedEffect(accountLoaded, account) {
        if (!accountLoaded) return@LaunchedEffect
        playGeneration++; playJob?.cancel(); playing = false
        days = emptyList(); timelineLoadedKey = ""; timelineError = null
        home.reset(api::recommend)
        if (submittedKeyword.isNotBlank()) { val query = submittedKeyword; search.reset { api.search(query, it) } }
        if (selected.isNotEmpty()) { val params = selected; index.reset { api.index(it, params) } }
    }
    LaunchedEffect(active) { if (!active) { playGeneration++; playJob?.cancel(); playing = false; linkJob?.cancel(); login = false } }
    LaunchedEffect(timelineVersion, accountLoaded, account, active, route, resourceTarget) {
        if (!accountLoaded || !active || route != "home" || resourceTarget.isNotBlank()) return@LaunchedEffect
        val key = "${account?.uid}:${account?.valid}:${account?.verifiedAt}:$timelineVersion"
        if (timelineLoadedKey == key) return@LaunchedEffect
        timelineLoading = true; timelineError = null
        try { days = api.timeline(); dayIndex = days.indexOfFirst { it.today }.coerceAtLeast(0); timelineLoadedKey = key }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { timelineError = bangumiError(error) }
        finally { timelineLoading = false }
    }
    LaunchedEffect(route, filterVersion, active) {
        if (!active || route != "index" || filters.isNotEmpty()) return@LaunchedEffect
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
    BackHandler(enabled = active && !login && resourceTarget.isBlank()) { back() }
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
                        source = PlayerMediaSource.BILIBILI, externalAudioUri = media.audio, bilibiliCid = episode.cid, persistPlaybackHistory = false,
                        downloadBlockedReason = if (media.preview) "当前账号仅返回试看资源，请检查权限后重新解析完整视频" else null,
                        originalSource = "https://www.bilibili.com/bangumi/play/ep${episode.id}", originalSourceType = "bilibili_episode",
                        onlineSubtitles = {
                            val library = BiliLibraryApi(api)
                            library.subtitles(BiliPart(episode.cid, episode.displayTitle, aid = episode.aid, epId = episode.id)).map { subtitle ->
                                PlayerOnlineSubtitle(subtitle.title, subtitle.language) { library.subtitleText(subtitle, BiliSubtitleFormat.SRT) }
                            }
                        })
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
    if (resourceTarget.isNotBlank()) {
        BiliResourceScreen(resourceTarget) { resourceTarget = "" }
        return
    }
    Scaffold(modifier = Modifier.fillMaxSize(), snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        if (route == "search") BiliSearchTopBar(keyword, { keyword = it }, "搜索番剧", searchFocus, ::back, ::submitSearch)
        else BiliTopBar(when (route) { "index" -> "索引"; "detail" -> if (allEpisodes) "全部剧集" else "番剧详情"; else -> "哔哩哔哩 · 番剧" }, ::back) {
            if (route == "detail") IconButton(onClick = { resourceTarget = (if (episodeRef) "ep" else "ss") + seasonId }) {
                Icon(Icons.Outlined.Download, "资源、下载与评论", tint = kiyoriIconColor(Icons.Outlined.Download))
            }
            IconButton(onClick = { route = "search" }) {
                Icon(Icons.Outlined.Search, "搜索番剧", Modifier.size(KiyoriSearchGeometry.icon.dp), tint = kiyoriIconColor(Icons.Outlined.Search))
            }
        }
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val columns = if (maxWidth < 600.dp) 3 else (maxWidth.value / 150f).toInt().coerceAtLeast(4)
            val timelineCoverWidth = (maxWidth - 24.dp - 16.dp) / columns
            when (route) {
                "detail" -> {
                    val season = detail
                    if (season == null) BangumiStatus(detailError, detailError == null) { detailVersion++ }
                    else detailHolder.SaveableStateProvider(detailStateKey) { BangumiDetail(season, allEpisodes, { allEpisodes = true }, reverse, { reverse = !reverse },
                        descriptionExpanded, { descriptionExpanded = !descriptionExpanded }, quality, { quality = it },
                        { id -> if (id != season.card.id) {
                            playGeneration++; playJob?.cancel(); playing = false
                            detail = null; detailError = null; seasonId = id; episodeRef = false
                            allEpisodes = false; reverse = false; descriptionExpanded = false
                        } }, ::play) }
                }
                else -> {
                    val pager = when (route) { "search" -> search; "index" -> index; else -> home }
                    val state by pager.state.collectAsState()
                    val scroll = when (route) { "search" -> searchScroll; "index" -> indexScroll; else -> homeScroll }
                    val nearEnd by remember(scroll) { derivedStateOf {
                        val info = scroll.layoutInfo
                        info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
                    } }
                    LaunchedEffect(nearEnd, state.page, route, active) { if (active && nearEnd && state.started) pager.loadMore() }
                    PullToRefreshBox(isRefreshing = state.loading && state.items.isNotEmpty(), onRefresh = {
                        pager.refresh(); if (route == "home") timelineVersion++
                    }) {
                        LazyVerticalGrid(columns = GridCells.Fixed(if (route == "search") 1 else columns), state = scroll,
                            contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (route == "home") {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Column {
                                        BiliAccountCard(account, accountLoaded, accountError, active) { login = true }
                                        Spacer(Modifier.height(12.dp))
                                        BiliParseField(link, { link = it; linkError = null }, bangumi = true, loading = linkLoading, error = linkError, onSubmit = ::resolveLink)
                                        Spacer(Modifier.height(18.dp))
                                        BangumiSectionTitle("追番时间表", Icons.Outlined.CalendarMonth)
                                        if (timelineLoading || timelineError != null) BangumiStatus(timelineError, timelineLoading) { timelineVersion++ }
                                        if (days.isNotEmpty()) {
                                            LazyRow(modifier = Modifier.padding(vertical = 6.dp).selectableGroup(), state = rememberLazyListState(initialFirstVisibleItemIndex = dayIndex), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                items(days.size) { i -> val day = days[i]
                                                    BangumiChoiceChip(dayIndex == i, "${day.date} ${if (day.today) "今天" else "周" + "一二三四五六日".getOrElse(day.week - 1) { ' ' }}") { dayIndex = i }
                                                }
                                            }
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                items(days.getOrNull(dayIndex)?.items.orEmpty(), key = { "${it.id}-${it.episodeId}" }) { card -> BangumiCoverCard(card, Modifier.width(timelineCoverWidth), onClick = { open(card) }) }
                                            }
                                            if (days.getOrNull(dayIndex)?.items.isNullOrEmpty()) Text("当天暂无更新", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            BangumiSectionTitle("推荐", Icons.Outlined.AutoAwesome)
                                            TextButton(onClick = { route = "index" }) { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp), tint = kiyoriIconColor(Icons.Outlined.Tune)); Text("索引") }
                                        }
                                    }
                                }
                            }
                            if (route == "index") item(span = { GridItemSpan(maxLineSpan) }) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (filtersLoading || filtersError != null) BangumiStatus(filtersError, filtersLoading) { filterVersion++ }
                                    val visible = if (expanded || filters.size <= 5) filters else filters.take((filters.size + 1) / 2)
                                    visible.forEach { filter ->
                                        LazyRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            items(filter.values, key = { it.first }) { value -> BangumiChoiceChip(selected[filter.field] == value.first, value.second, {
                                                selected = selected + (filter.field to value.first)
                                                val params = selected; index.reset { api.index(it, params) }
                                                scope.launch { indexScroll.scrollToItem(0) }
                                            }) }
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
    Column(modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = card.id > 0, onClick = onClick)) {
        BangumiPoster(card)
        Text(card.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        if (card.subtitle.isNotBlank()) Text(card.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BangumiSectionTitle(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = kiyoriIconColor(icon))
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BangumiPoster(card: BangumiCard, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(10.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        AsyncImage(card.cover, card.title, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        if (card.badge.isNotBlank()) Surface(Modifier.align(Alignment.TopEnd).padding(4.dp).widthIn(max = 80.dp),
            color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(4.dp)) {
            Text(card.badge, Modifier.padding(horizontal = 5.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (card.corner.isNotBlank() || card.score.isNotBlank()) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))) {
            Row(Modifier.padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.corner, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                if (card.score.isNotBlank()) Text(card.score, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

/** 紧凑视觉高度随字体增长；每行仍留出间隔，不裁切大字号或中文上下沿。 */
@Composable
internal fun BangumiChoiceChip(selected: Boolean, label: String, onClick: () -> Unit) {
    Surface(modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (selected) null else BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.heightIn(min = 30.dp).padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
private fun BangumiSearchCard(card: BangumiCard, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BangumiPoster(card.copy(corner = ""), Modifier.width(78.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(card.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            if (card.subtitle.isNotBlank()) Text(card.subtitle, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BangumiDetail(season: BangumiSeason, all: Boolean, showAll: () -> Unit, reverse: Boolean, toggleReverse: () -> Unit,
    expanded: Boolean, toggleDescription: () -> Unit, quality: Int, selectQuality: (Int) -> Unit, selectSeason: (Long) -> Unit, play: (BangumiEpisode) -> Unit) {
    // 全部选集拥有独立滚动位置；返回详情仍留在用户离开的选集区域。
    val detailScroll = rememberLazyListState()
    val episodesScroll = rememberLazyListState()
    val scroll = if (all) episodesScroll else detailScroll
    val scope = rememberCoroutineScope()
    val ranges = remember(season.episodes.size) { biliEpisodeRanges(season.episodes.size) }
    var rangeStart by rememberSaveable(season.card.id) { mutableIntStateOf(0) }
    val range = ranges.firstOrNull { it.start == rangeStart } ?: ranges.firstOrNull()
    val grouped = ranges.size > 1
    val groupsScroll = rememberLazyListState()
    LaunchedEffect(reverse, range?.start) {
        if (grouped && range != null) {
            val index = ranges.indexOf(range)
            groupsScroll.animateScrollToItem(if (reverse) ranges.lastIndex - index else index)
        }
    }
    val groupEpisodes = if (grouped && range != null) season.episodes.subList(range.start, range.endExclusive) else season.episodes
    val episodes = if (reverse) groupEpisodes.reversed() else groupEpisodes
    // 分组切换定位到选集标题，顶部简介/系列作品无需再次滚过；完整播放队列仍由外层持有。
    val episodeHeaderIndex = if (all) 0 else 1 + (if (season.statistics.isNotBlank()) 1 else 0) +
        (if (season.description.isNotBlank()) 1 else 0) + (if (season.seasons.size > 1) 1 else 0)
    LazyColumn(state = scroll, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!all) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BangumiPoster(season.card, Modifier.width(92.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(season.card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (season.card.subtitle.isNotBlank()) Text(season.card.subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                        if (season.metadata.isNotBlank()) Text(season.metadata, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${season.episodes.size} 集可选", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (season.statistics.isNotBlank()) item {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Text(season.statistics, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (season.description.isNotBlank()) item {
                var overflow by remember(season.card.id) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BangumiSectionTitle("简介", Icons.Outlined.Description)
                    Text(season.description, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
                    if (expanded || overflow) TextButton(onClick = toggleDescription, modifier = Modifier.align(Alignment.End)) {
                        Text(if (expanded) "收起简介" else "展开简介")
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                    }
                }
            }
            if (season.seasons.size > 1) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BangumiSectionTitle("系列作品 · ${season.seasons.size}", Icons.Outlined.VideoLibrary)
                    LazyRow(state = rememberLazyListState(initialFirstVisibleItemIndex = season.seasons.indexOfFirst { it.id == season.card.id }.coerceAtLeast(0)),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(season.seasons, key = { it.id }) { card ->
                            val selected = card.id == season.card.id
                            // 宽度约束属于整张卡；文字内边距不能挤进封面尺寸或形成嵌套点击。
                            Surface(onClick = { selectSeason(card.id) }, modifier = Modifier.width(100.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(if (selected) 1.5.dp else 0.5.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                                Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BangumiPoster(card)
                                    Text(card.title, Modifier.fillMaxWidth().padding(horizontal = 2.dp), minLines = 2, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                                    if (selected) Text("当前季", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                        }
                    }
                }
            }
        }
        stickyHeader(key = "episodes-header") {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    BangumiSectionTitle("选集（${season.episodes.size}）", Icons.Outlined.PlayCircle)
                    TextButton(onClick = toggleReverse) {
                        Icon(Icons.Outlined.SwapVert, null, Modifier.size(18.dp), tint = kiyoriIconColor(Icons.Outlined.SwapVert))
                        Text(if (reverse) "倒序" else "正序")
                    }
                }
                Text("播放画质（以账号实际可用档位为准）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(listOf(32 to "480P", 64 to "720P", 80 to "1080P", 120 to "4K")) { (qn, label) ->
                    BangumiChoiceChip(quality == qn, label) { selectQuality(qn) }
                } }
                if (grouped) LazyRow(Modifier.selectableGroup(), state = groupsScroll, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(if (reverse) ranges.reversed() else ranges, key = { it.start }) { section ->
                        BangumiChoiceChip(range?.start == section.start, section.label) {
                            rangeStart = section.start
                            scope.launch { scroll.scrollToItem(episodeHeaderIndex) }
                        }
                    }
                }
            }
        }
        items(if (all || grouped) episodes else episodes.take(12), key = { it.id }) { ep ->
            OutlinedCard(onClick = { play(ep) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.PlayCircle, null, Modifier.size(20.dp), tint = kiyoriIconColor(Icons.Outlined.PlayCircle))
                    Text(ep.displayTitle, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (ep.badge.isNotBlank()) Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(5.dp)) {
                        Text(ep.badge, Modifier.widthIn(max = 76.dp).padding(horizontal = 6.dp, vertical = 3.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (season.episodes.isEmpty()) item { Text("暂无可播放剧集") }
        if (!all && !grouped && episodes.size > 12) item { TextButton(onClick = showAll, modifier = Modifier.fillMaxWidth()) { Text("查看全部 ${episodes.size} 集") } }
    }
}
