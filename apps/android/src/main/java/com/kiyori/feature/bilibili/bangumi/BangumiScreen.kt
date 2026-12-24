package com.kiyori.feature.bilibili.bangumi

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.bilibili.*
import com.kiyori.feature.bilibili.BiliBrowseActions
import com.kiyori.feature.bilibili.BiliResourceScreen
import com.kiyori.feature.bilibili.BiliSearchTopBar
import com.kiyori.feature.bilibili.BiliTopBar
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BangumiCard
import com.kiyori.platform.bilibili.BangumiDay
import com.kiyori.platform.bilibili.BangumiFilter
import com.kiyori.platform.bilibili.BangumiPager
import com.kiyori.platform.bilibili.bangumiError
import com.kiyori.platform.bilibili.text
import com.kiyori.ui.components.KiyoriFilterExpansion
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException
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
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    val home = remember { BangumiPager(scope).apply { activate(false) } }
    val search = remember { BangumiPager(scope).apply { activate(false) } }
    val index = remember { BangumiPager(scope).apply { activate(false) } }
    var route by rememberSaveable { mutableStateOf("home") }
    var resourceTarget by rememberSaveable { mutableStateOf("") }
    SideEffect { onRootChanged(route == "home" && resourceTarget.isBlank()) }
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
    val homeScroll = rememberLazyGridState()
    val indexScroll = rememberLazyGridState()
    val searchScroll = rememberLazyGridState()
    LaunchedEffect(active, route, resourceTarget) {
        home.activate(active && route == "home" && resourceTarget.isBlank())
        search.activate(active && route == "search" && resourceTarget.isBlank())
        index.activate(active && route == "index" && resourceTarget.isBlank())
    }
    DisposableEffect(Unit) { onDispose { home.activate(false); search.activate(false); index.activate(false) } }
    fun back() {
        focus.clearFocus()
        if (route != "home") route = "home" else onBack()
    }
    fun open(card: BangumiCard) {
        focus.clearFocus()
        resourceTarget = if (card.episodeId > 0) "ep${card.episodeId}" else "ss${card.id}"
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
    LaunchedEffect(timelineVersion) {
        try { accounts.load(); accountError = null }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { accountError = bangumiError(e) }
        finally { accountLoaded = true }
    }
    LaunchedEffect(accountLoaded, account) {
        if (!accountLoaded) return@LaunchedEffect
        days = emptyList(); timelineLoadedKey = ""; timelineError = null
        home.reset(api::recommend)
        if (submittedKeyword.isNotBlank()) { val query = submittedKeyword; search.reset { api.search(query, it) } }
        if (selected.isNotEmpty()) { val params = selected; index.reset { api.index(it, params) } }
    }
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
    BackHandler(enabled = active && resourceTarget.isBlank()) { back() }
    if (resourceTarget.isNotBlank()) {
        BiliResourceScreen(resourceTarget) { resourceTarget = "" }
        return
    }
    val mist = kiyoriMistBackdropColors()
    Box(Modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
    Scaffold(modifier = Modifier.fillMaxSize(), containerColor = Color.Transparent, topBar = {
        if (route == "search") BiliSearchTopBar(keyword, { keyword = it }, "搜索番剧", searchFocus, ::back, ::submitSearch)
        else BiliTopBar(if (route == "index") "索引" else "哔哩哔哩 · 番剧", ::back) {
            BiliBrowseActions("搜索番剧") { route = "search" }
        }
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val columns = if (maxWidth < 600.dp) 3 else (maxWidth.value / 150f).toInt().coerceAtLeast(4)
            val timelineCoverWidth = (maxWidth - 24.dp - 16.dp) / columns
            val pager = when (route) { "search" -> search; "index" -> index; else -> home }
            val state by pager.state.collectAsState()
            val scroll = when (route) { "search" -> searchScroll; "index" -> indexScroll; else -> homeScroll }
            val nearEnd by remember(scroll) { derivedStateOf {
                val info = scroll.layoutInfo
                (scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0) &&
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
                                BangumiSectionTitle("追番时间表", Icons.Outlined.CalendarMonth)
                                if (timelineLoading || timelineError != null || accountError != null) BangumiStatus(accountError ?: timelineError, timelineLoading) { timelineVersion++ }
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
                            if (filters.size > 5) KiyoriFilterExpansion(expanded,{ expanded = !expanded },Modifier.align(Alignment.CenterHorizontally))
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

@Composable
internal fun BangumiStatus(error: String?, loading: Boolean, retry: () -> Unit) {
    if (loading) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp))
        }
    } else if (error != null) {
        KiyoriStateMessage(
            title = "内容加载失败",
            description = error.takeUnless { it == "内容加载失败" }.orEmpty(),
            action = { TextButton(onClick = retry) { Text("重试") } },
        )
    }
}

@Composable
internal fun BangumiCoverCard(card: BangumiCard, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Card(onClick = onClick, enabled = card.id > 0, modifier = modifier, shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = mistColors.cardFill, disabledContainerColor = mistColors.cardFill),
        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        BangumiPoster(card)
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            if (card.subtitle.isNotBlank()) Text(card.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
    Box(modifier.fillMaxWidth().aspectRatio(0.72f).clip(KiyoriUiShapes.control)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        AsyncImage(card.cover, card.title, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        if (card.badge.isNotBlank()) Surface(Modifier.align(Alignment.TopEnd).padding(4.dp).widthIn(max = 80.dp),
            color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = KiyoriUiShapes.extraSmall) {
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
        shape = KiyoriUiShapes.pill,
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
    val mist = kiyoriMistBackdropColors()
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.groupCard,
        color = mist.cardFill,
        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
    ) {
    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BangumiPoster(card.copy(corner = ""), Modifier.width(78.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(card.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            if (card.subtitle.isNotBlank()) Text(card.subtitle, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    }
}
