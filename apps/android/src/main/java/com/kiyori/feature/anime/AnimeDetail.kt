package com.kiyori.feature.anime

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.StarHalf
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.LocalIsCurrentScreen
import kotlinx.coroutines.flow.distinctUntilChanged

private val detailTabs = listOf("概览","吐槽","角色","关联","制作")

/** Kazumi InfoPage 的封面头部、固定资料标签与独立 SourceSheet；本组件仅持有展示状态。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AnimeDetail(
    subject: AnimeSubject,episodes: List<AnimeEpisodeInfo>,related: List<AnimeSubject>,error: String?,library: AnimeLibraryState,
    rules: List<AnimeRule>,selectedRule: String,onRule: (String) -> Unit,keyword: String,onKeyword: (String) -> Unit,
    sources: List<AnimeSourceItem>?,roads: List<AnimeRoad>?,roadIndex: Int,onRoad: (Int) -> Unit,
    onCollect: (String) -> Unit,onSearch: () -> Unit,onSource: (AnimeSourceItem) -> Unit,
    onPlay: (Int) -> Unit,onDownload: (Int) -> Unit,onRelated: (AnimeSubject) -> Unit,onRules: () -> Unit,
    staff: List<AnimeInformationItem> = emptyList(),characters: List<AnimeInformationItem> = emptyList(),
    comments: List<AnimeInformationItem> = emptyList(),onComments: () -> Unit = {},onBatchDownload: (Set<Int>) -> Unit = {},
    onReview: () -> Unit = {},onCharacter: (AnimeInformationItem) -> Unit = {},onAlias: (String) -> Unit = {},sourcePage: String = "",
    onEditAliases: () -> Unit = {},onRetry: () -> Unit = {},onEpisode: (AnimeEpisodeInfo) -> Unit = {},onTag: (String) -> Unit = {},
    commentsLoading: Boolean = false,commentsHasMore: Boolean = true,commentsError: String? = null,
    sourceError: String? = null,sourceNotice: String = "",
    sourceStatuses: Map<String,String> = emptyMap(),onRetrySource: (String) -> Unit = {},onCloseWatch: () -> Unit = {},sourceBusy: String = "",
    topBar: @Composable () -> Unit = {},onSourcesBack: () -> Unit = {},onEpisodeWeb: (Int) -> Unit = {},
    onOpenSourceWeb: (AnimeRule) -> Unit = {},onOpenDetailWeb: () -> Unit = {},
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),onProxyClick: () -> Unit = {},
    onSetHostProxy: ((String, com.kiyori.platform.network.KiyoriNetworkRuleMode?) -> Unit)? = null,
    onResumeHistory: ((AnimeHistoryEntry) -> Unit)? = null,
) {
    var tab by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    var watchVisible by rememberSaveable(subject.id) { mutableStateOf(false) }
    var watchMounted by remember { mutableStateOf(false) }
    // 每个资料页保留自己的位置，长评论列表不会把新打开的角色页推到中途。
    val tabScroll = detailTabs.indices.map { index -> key(subject.id,index) { rememberLazyListState() } }
    val scroll = tabScroll[tab]
    val active = LocalIsCurrentScreen.current
    val requestComments by rememberUpdatedState(onComments)
    LaunchedEffect(watchVisible,subject.id) {
        if(watchVisible) { watchMounted = true; if(keyword.isNotBlank()) onSearch() }
    }
    LaunchedEffect(tab,subject.id,comments.size,commentsLoading,commentsHasMore,commentsError,active) {
        if(tab != 1 || !active || commentsLoading || !commentsHasMore || commentsError != null) return@LaunchedEffect
        snapshotFlow { comments.isEmpty() || (scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0) &&
            scroll.layoutInfo.let { it.totalItemsCount > 0 && (it.visibleItemsInfo.lastOrNull()?.index ?: -1) >= it.totalItemsCount - 2 } }
            .distinctUntilChanged().collect { if(it) requestComments() }
    }
    Box(Modifier.fillMaxSize()) {
        Scaffold(containerColor = com.kiyori.design.theme.kiyoriSurfaceColors().groupedPage,topBar = topBar,contentWindowInsets = WindowInsets(0,0,0,0)) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
        LazyColumn(state = scroll,modifier = Modifier.fillMaxSize(),contentPadding = PaddingValues(bottom = 100.dp)) {
            item(key = "header") { AnimeDetailHeader(subject,library.library.firstOrNull { it.subject.id == subject.id }?.status,onCollect) }
            stickyHeader(key = "tabs") { Surface(color = MaterialTheme.colorScheme.surface) {
                PrimaryTabRow(selectedTabIndex = tab) {
                    detailTabs.forEachIndexed { index,label -> Tab(selected = index == tab,onClick = { tab = index }) {
                        Text(label,Modifier.padding(horizontal = 4.dp,vertical = 14.dp),style = MaterialTheme.typography.labelLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    } }
                }
            } }
            error?.let { item(key = "error") { Column(Modifier.padding(horizontal = 16.dp)) { AnimeMessage(it); TextButton(onRetry) { Text("重新加载详情资料") } } } }
            when(tab) {
                0 -> {
                    val lastWatch = library.history.filter { it.subject.id == subject.id }.maxByOrNull { it.updated }
                    if (lastWatch != null && onResumeHistory != null) {
                        item(key = "resume") {
                            Surface(
                                onClick = { onResumeHistory(lastWatch) },
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Outlined.PlayCircleOutline, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "继续观看 · ${lastWatch.episodeName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        val mins = lastWatch.position.toInt() / 60
                                        val secs = (lastWatch.position.toInt() % 60).toString().padStart(2, '0')
                                        Text(
                                            "上次看到 $mins:$secs · 来源 ${library.rules.firstOrNull { it.key == lastWatch.rule }?.name ?: lastWatch.rule}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        )
                                    }
                                    Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                    }
                    item(key = "summary") { Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("简介",style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold)
                        SelectionContainer { Text(subject.summary.ifBlank { "暂无简介" },style = MaterialTheme.typography.bodyMedium) }
                        if(subject.tags.isNotEmpty()) {
                            Text("标签",style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold)
                            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) { subject.tags.forEach { tag ->
                                    Surface(onClick = { onTag(tag) },shape = KiyoriUiShapes.small,color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Text(tag,Modifier.padding(horizontal = 10.dp,vertical = 6.dp),style = MaterialTheme.typography.labelMedium)
                                    }
                                } }
                            }
                        }
                        if(subject.information.isNotBlank()) {
                            Text("条目信息",style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold)
                            Surface(shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                SelectionContainer { Text(subject.information,Modifier.fillMaxWidth().padding(16.dp),style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    } }
                    if(episodes.isNotEmpty()) {
                        item { Text("剧集资料",Modifier.padding(horizontal = 16.dp,vertical = 8.dp),style = MaterialTheme.typography.titleMedium) }
                        items(episodes,key = { "episode:${it.id}" }) { ep ->
                            ListItem(headlineContent = { Text(ep.title) },leadingContent = { Text(ep.number.toString().removeSuffix(".0"),color = MaterialTheme.colorScheme.primary) },
                                trailingContent = { IconButton({ onEpisode(ep) }) { Icon(Icons.Outlined.ChatBubbleOutline,"查看${ep.title}分集评论") } })
                        }
                    }
                }
                1 -> {
                    item { TextButton(onReview,Modifier.padding(horizontal = 16.dp,vertical = 8.dp)) { Text("评分与吐槽") } }
                    items(comments.indices.toList(),key = { "comment:$it" }) { i ->
                        Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp),shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(comments[i].title,style = MaterialTheme.typography.titleSmall,color = MaterialTheme.colorScheme.primary)
                                SelectionContainer { Text(comments[i].description,style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                    item(key = "comments-footer") { Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            commentsError != null -> { Text(commentsError); TextButton(onComments) { Text("重试评论") } }
                            commentsLoading -> CircularProgressIndicator(Modifier.size(24.dp),strokeWidth = 2.dp)
                            !commentsHasMore -> Text(if(comments.isEmpty()) "暂无评论" else "已显示全部评论",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> TextButton(onComments) { Text("加载更多评论") }
                        }
                    } }
                }
                2 -> {
                    if(characters.isEmpty()) item { AnimeMessage("暂无角色资料") }
                    items(characters.indices.toList(),key = { "character:$it" }) { i -> AnimePersonRow(characters[i],true) { onCharacter(characters[i]) } }
                }
                3 -> {
                    if(related.isEmpty()) item { AnimeMessage("暂无关联番剧") }
                    items(related,key = { "related:${it.id}" }) { item ->
                        Surface(onClick = { onRelated(item) },modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp),shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.padding(8.dp),horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(animeDisplayImage(item.cover),item.name,Modifier.width(64.dp).height(92.dp).clip(KiyoriUiShapes.control),contentScale = ContentScale.Crop)
                                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(item.name,style = MaterialTheme.typography.titleSmall,fontWeight = FontWeight.SemiBold)
                                    Text(item.date,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Outlined.ChevronRight,null,tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                4 -> {
                    if(staff.isEmpty()) item { AnimeMessage("暂无制作人员资料") }
                    items(staff.indices.toList(),key = { "staff:$it" }) { AnimePersonRow(staff[it],false,{}) }
                }
            }
        }
        ExtendedFloatingActionButton(onClick = { watchVisible = true },modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            icon = { Icon(Icons.Outlined.PlayArrow,null) },text = { Text("开始观看") })
        }
        }
    // 抽屉可见状态和退出动画分离，关闭即停止来源请求与返回消费。
    if(watchMounted) {
        val close = { watchVisible = false; onCloseWatch() }
        BackHandler(active && watchVisible,onBack = { if(roads != null) onSourcesBack() else close() })
        BoxWithConstraints(Modifier.fillMaxSize()) {
        com.kiyori.ui.components.KiyoriDraggableBottomDrawer(watchVisible,
            com.kiyori.ui.components.resolveKiyoriBottomDrawerPartialFraction(maxWidth.value,maxHeight.value),
            onDismissRequest = close,onHidden = { if(!watchVisible) watchMounted = false }) {
            AnimeWatchContent(subject,library,rules,selectedRule,onRule,keyword,onKeyword,sources,roads,roadIndex,onRoad,
                onSearch,onSource,onPlay,onDownload,onBatchDownload,onRules,onAlias,onEditAliases,sourcePage,sourceError,sourceNotice,
                sourceStatuses,onRetrySource,close,sourceBusy,onSourcesBack,onEpisodeWeb,
                onOpenSourceWeb,onOpenDetailWeb,proxySnapshot,onProxyClick,onSetHostProxy)
        }
        }
    }
    }
}

@Composable private fun AnimeDetailHeader(subject: AnimeSubject,status: String?,onCollect: (String) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        if(subject.cover.isNotBlank()) {
            AsyncImage(animeDisplayImage(subject.cover),null,Modifier.matchParentSize().blur(30.dp),contentScale = ContentScale.Crop,alpha = .35f)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface.copy(alpha = .5f),MaterialTheme.colorScheme.surface))))
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp,end = 16.dp,top = 16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(subject.name,style = MaterialTheme.typography.headlineSmall,fontWeight = FontWeight.SemiBold)
            Layout(content = {
                AsyncImage(animeDisplayImage(subject.cover),"${subject.name}封面",Modifier.clip(KiyoriUiShapes.card),contentScale = ContentScale.Crop)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if(subject.originalName.isNotBlank() && subject.originalName != subject.name) Text(subject.originalName,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("放送开始",style = MaterialTheme.typography.labelMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(subject.date.ifBlank { "尚未公布" },style = MaterialTheme.typography.titleMedium,color = MaterialTheme.colorScheme.primary)
                    if(subject.episodes > 0) Text("全 ${subject.episodes} 集",style = MaterialTheme.typography.bodySmall)
                    if(subject.score.isFinite() && subject.score > 0) {
                        Text(if(subject.ratingCount > 0) "${subject.ratingCount} 人评分" else "Bangumi 评分",style = MaterialTheme.typography.labelMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(String.format(java.util.Locale.ROOT,"%.1f",subject.score),style = MaterialTheme.typography.headlineSmall,color = MaterialTheme.colorScheme.primary)
                            Row(Modifier.align(Alignment.CenterVertically)) { repeat(5) { index ->
                                val stars = subject.score.coerceIn(0.0,10.0)/2
                                Icon(if(stars >= index+1) Icons.Outlined.Star else if(stars > index) Icons.AutoMirrored.Outlined.StarHalf else Icons.Outlined.StarBorder,
                                    null,Modifier.size(18.dp),tint = MaterialTheme.colorScheme.primary)
                            } }
                        }
                    }
                    if(subject.rank > 0) Text("排名 #${subject.rank}",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.primary)
                }
                // 外层保留48dp点击高度，避免Material默认居中留白令按钮视觉底边偏离封面。
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    AnimeCollectButton(status,onCollect)
                }
            },modifier = Modifier.fillMaxWidth()) { measurables,constraints ->
                val gap = 16.dp.roundToPx()
                val posterWidth = (constraints.maxWidth * .4f).toInt().coerceAtMost(180.dp.roundToPx())
                val infoWidth = constraints.maxWidth - posterWidth - gap
                val info = measurables[1].measure(Constraints.fixedWidth(infoWidth))
                val button = measurables[2].measure(Constraints.fixedWidth(infoWidth))
                // 先测量真实文字和按钮，再统一封面与右栏高度；大字体不会把追番按钮挤到封面下方。
                val height = maxOf((posterWidth / .65f).toInt(),info.height + 8.dp.roundToPx() + button.height)
                val poster = measurables[0].measure(Constraints.fixed(posterWidth,height))
                layout(constraints.maxWidth,height) {
                    poster.placeRelative(0,0); info.placeRelative(posterWidth + gap,0)
                    button.placeRelative(posterWidth + gap,height - button.height)
                }
            }
        }
    }
}

@Composable private fun AnimeCollectButton(status: String?,onCollect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Button(onClick = { expanded = true },modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),contentPadding = PaddingValues(horizontal = 12.dp,vertical = 8.dp)) {
            Icon(if(status == null) Icons.Outlined.Add else Icons.Outlined.Bookmark,null,Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text(status ?: "加入追番",style = MaterialTheme.typography.labelLarge)
        }
        KiyoriPopupMenu(expanded,{ expanded = false }) {
            (collectionFilters.drop(1) + "取消追番").forEach { value ->
                KiyoriMenuItem(text = { Text(value) },onClick = { expanded = false; onCollect(value) },
                    selected = status == value)
            }
        }
    }
}

@Composable private fun AnimePersonRow(item: AnimeInformationItem,clickable: Boolean,onClick: () -> Unit) {
    Surface(onClick = onClick,enabled = clickable && item.id > 0,modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp),shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(12.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if(item.image.isNotBlank()) AsyncImage(animeDisplayImage(item.image),null,Modifier.size(56.dp).clip(KiyoriUiShapes.control),contentScale = ContentScale.Crop)
            else Icon(Icons.Outlined.PersonOutline,null,Modifier.size(40.dp),tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title,style = MaterialTheme.typography.titleSmall)
                Text(item.description,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(clickable) Icon(Icons.Outlined.ChevronRight,null)
        }
    }
}
