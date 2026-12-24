package com.kiyori.feature.toolbox.music

import com.kiyori.design.theme.KiyoriUiShapes
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriStateMessage

internal fun musicSourceTone(source: String): KiyoriSemanticTone = when (source) {
    "wy" -> KiyoriSemanticTone.RED
    "tx" -> KiyoriSemanticTone.GREEN
    "kg" -> KiyoriSemanticTone.BLUE
    "kw" -> KiyoriSemanticTone.ORANGE
    "mg" -> KiyoriSemanticTone.PURPLE
    "direct" -> KiyoriSemanticTone.CYAN
    else -> KiyoriSemanticTone.CYAN
}

internal fun musicSourceShortLabel(source: String): String = when (source) {
    "wy" -> "网易"
    "tx" -> "QQ"
    "kg" -> "酷狗"
    "kw" -> "酷我"
    "mg" -> "咪咕"
    "direct" -> "直链"
    else -> "本地"
}

/** 精致的平台着色微徽章，用于歌曲行、音源卡片与详情页。 */
@Composable
internal fun MusicSourceBadge(source: String, modifier: Modifier = Modifier) {
    val colors = musicSourceTone(source).resolveColors()
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.extraSmall,
        color = colors.container.copy(alpha = 0.72f),
    ) {
        Text(
            text = musicSourceShortLabel(source),
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp),
            fontWeight = FontWeight.SemiBold,
            color = colors.icon,
            maxLines = 1,
        )
    }
}

/** 音质能力微徽章（HR / SQ / HQ），直观提示平台高解析/无损资源。 */
@Composable
internal fun MusicQualityBadge(badge: String, modifier: Modifier = Modifier) {
    val tone = when (badge) {
        "HR" -> KiyoriSemanticTone.ORANGE
        "SQ" -> KiyoriSemanticTone.GREEN
        else -> KiyoriSemanticTone.BLUE
    }
    val colors = tone.resolveColors()
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.extraSmall,
        color = Color.Transparent,
        border = BorderStroke(0.75.dp, colors.icon.copy(alpha = 0.72f)),
    ) {
        Text(
            text = badge,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            fontWeight = FontWeight.Bold,
            color = colors.icon,
            maxLines = 1,
        )
    }
}

/** 顶部单点直达快捷导航胶囊栏：免展开侧栏即可一键切换核心音乐频道。 */
@Composable
internal fun MusicQuickTabStrip(
    currentTab: String,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val destinations = remember {
        listOf(
            "搜索" to "搜索",
            "发现" to "发现",
            "排行榜" to "榜单",
            "我的列表" to "我的",
            "播放历史" to "历史",
            "歌单" to "导入",
            "本地音乐" to "本地",
            "下载管理" to "下载",
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
        destinations.forEach { (tabId, label) ->
            val selected = currentTab == tabId
            Surface(
                shape = KiyoriUiShapes.pill,
                color = if (selected) MaterialTheme.colorScheme.primary else mistColors.pillFill,
                border = if (selected) null else BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mistColors.pillHairline),
                modifier = Modifier.heightIn(min = 38.dp).clip(KiyoriUiShapes.pill).clickable { onSelectTab(tabId) },
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 正在播放曲目的三柱动态音律波形，遵循暂停状态与系统减动效偏好。 */
@Composable
internal fun MusicPlayingWave(playing: Boolean, modifier: Modifier = Modifier) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val color = MaterialTheme.colorScheme.primary
    if (!playing || reducedMotion) {
        Row(modifier.height(14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            listOf(0.45f, 0.9f, 0.65f).forEach { ratio ->
                Box(Modifier.width(2.5.dp).fillMaxHeight(ratio).clip(RoundedCornerShape(1.5.dp)).background(color))
            }
        }
        return
    }
    val transition = rememberInfiniteTransition(label = "musicWave")
    val bar1 by transition.animateFloat(0.28f, 1f, infiniteRepeatable(tween(460, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b1")
    val bar2 by transition.animateFloat(0.95f, 0.32f, infiniteRepeatable(tween(580, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b2")
    val bar3 by transition.animateFloat(0.4f, 0.88f, infiniteRepeatable(tween(410, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b3")
    Row(modifier.height(14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        listOf(bar1, bar2, bar3).forEach { ratio ->
            Box(Modifier.width(2.5.dp).fillMaxHeight(ratio).clip(RoundedCornerShape(1.5.dp)).background(color))
        }
    }
}

/** 歌单 / 专辑 / 歌手沉浸式头部卡片，带封面色板微渐变、总时长统计、一键播放/随机、收藏与加歌单。 */
@Composable
internal fun MusicCatalogHeaderCard(
    entry: MusicCatalogEntry,
    trackCount: Int,
    durationSummary: String = "",
    canEdit: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onFavoriteAll: () -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    val palette = rememberMusicCoverPalette(entry.cover)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Box(
            Modifier.background(
                Brush.horizontalGradient(
                    listOf(palette.primary.copy(alpha = 0.12f), Color.Transparent),
                ),
            ),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MusicCover(entry.cover, Modifier.size(76.dp).clip(RoundedCornerShape(14.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MusicSourceBadge(entry.source)
                            Text(entry.type.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (trackCount > 0) {
                                Text(
                                    buildString {
                                        append("· $trackCount 首")
                                        if (durationSummary.isNotBlank()) append(" · 约$durationSummary")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            MusicCatalogApi.clean(entry.title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (entry.subtitle.isNotBlank()) {
                            Text(
                                MusicCatalogApi.clean(entry.subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = onPlayAll,
                        enabled = trackCount > 0,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("播放全部", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onShufflePlay,
                        enabled = trackCount > 1,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Rounded.Shuffle, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("随机", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onFavoriteAll,
                        enabled = trackCount > 0 && canEdit,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Filled.FavoriteBorder, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("收藏", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onAddToPlaylist,
                        enabled = trackCount > 0 && canEdit,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("加歌单", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("返回", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/** 「我的列表」头部概览卡片：统计首数与时长、一键顺序/随机播放、发现重复曲目一键清理。 */
@Composable
internal fun MusicMyLibraryHeaderCard(
    title: String,
    trackCount: Int,
    durationSummary: String,
    duplicateCount: Int,
    canEdit: Boolean,
    isCustomList: Boolean,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onCleanDuplicates: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildString {
                            append("共 $trackCount 首")
                            if (durationSummary.isNotBlank()) append(" · 约 $durationSummary")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isCustomList) {
                    IconButton(onClick = onRename, enabled = canEdit, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Edit, "重命名列表", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDelete, enabled = canEdit, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, "删除列表", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onPlayAll,
                    enabled = trackCount > 0,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 38.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("播放全部", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onShufflePlay,
                    enabled = trackCount > 1,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 38.dp),
                ) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("随机播放", style = MaterialTheme.typography.labelMedium)
                }
                if (duplicateCount > 0 && canEdit) {
                    AssistChip(
                        onClick = onCleanDuplicates,
                        leadingIcon = { Icon(Icons.Outlined.CleaningServices, null, Modifier.size(15.dp), tint = KiyoriSemanticTone.ORANGE.resolveColors().icon) },
                        label = { Text("去重 ($duplicateCount)", style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        }
    }
}

/** 发现歌单广场视图：支持四大平台、热门/最新切换、分类筛选、骨架屏加载与触底自动翻页。 */
@Composable
internal fun MusicDiscoverView(
    workspace: MusicWorkspace,
    listState: LazyListState,
    onOpenPlaylist: (MusicDiscoveryPlaylist) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 滚动临近底部自动翻页
    val nearBottom by remember(listState, workspace.discoverPlaylists.size) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 2 && lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(nearBottom, workspace.discoverHasMore, workspace.discoverLoading, workspace.discoverError) {
        if (nearBottom && workspace.discoverHasMore && !workspace.discoverLoading && workspace.discoverError == null) {
            workspace.loadDiscoverPlaylists(true)
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MUSIC_DISCOVERY_PLATFORMS.forEach { (id, name) ->
                KiyoriCapsuleChip(
                    label = name,
                    selected = workspace.discoverPlatform == id,
                    onClick = { workspace.selectDiscoverPlatform(id) },
                    compact = true,
                )
            }
            Spacer(Modifier.width(4.dp))
            SegmentedOrderToggle(workspace.discoverOrder, workspace::selectDiscoverOrder)
        }
        if (workspace.discoverPlatform == "wy") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MUSIC_WY_PLAYLIST_CATEGORIES.forEach { cat ->
                    val selected = workspace.discoverCategory == cat
                    AssistChip(
                        onClick = { workspace.selectDiscoverCategory(cat) },
                        label = {
                            Text(
                                cat,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        border = BorderStroke(
                            if (selected) 1.dp else 0.5.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    )
                }
            }
        }
        workspace.discoverError?.let { msg ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(msg, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { workspace.loadDiscoverPlaylists(workspace.discoverPlaylists.isNotEmpty()) }) { Text("重试") }
            }
        }
        val rows = workspace.discoverPlaylists.chunked(2)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (rows.isEmpty() && workspace.discoverLoading) {
                items(3) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MusicDiscoverSkeletonCard(Modifier.weight(1f))
                        MusicDiscoverSkeletonCard(Modifier.weight(1f))
                    }
                }
            }
            itemsIndexed(rows, key = { idx, pair -> pair.firstOrNull()?.key ?: "row-$idx" }) { _, pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { playlist ->
                        MusicDiscoveryPlaylistCard(
                            playlist = playlist,
                            onClick = { onOpenPlaylist(playlist) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (rows.isEmpty() && !workspace.discoverLoading && workspace.discoverError == null) {
                item {
                    KiyoriStateMessage(
                        title = "暂无推荐歌单",
                        description = "切换平台或分类，或点击下方按钮刷新歌单广场",
                        icon = Icons.Outlined.Explore,
                    )
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { workspace.loadDiscoverPlaylists(false) }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("刷新发现")
                        }
                    }
                }
            }
            if (workspace.discoverHasMore) {
                item(key = "discover-more") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        if (workspace.discoverLoading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else OutlinedButton(onClick = { workspace.loadDiscoverPlaylists(true) }) { Text("加载更多歌单") }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicDiscoverSkeletonCard(modifier: Modifier = Modifier) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val alpha = if (reducedMotion) 0.55f else {
        val transition = rememberInfiniteTransition(label = "discoverSkeleton")
        val value by transition.animateFloat(
            initialValue = 0.38f,
            targetValue = 0.82f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "skeletonAlpha",
        )
        value
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)),
            )
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth(0.85f).height(12.dp).clip(KiyoriUiShapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)))
                Box(Modifier.fillMaxWidth(0.55f).height(10.dp).clip(KiyoriUiShapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)))
            }
        }
    }
}

@Composable
private fun SegmentedOrderToggle(order: String, onOrder: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(2.dp)) {
            listOf("hot" to "最热", "new" to "最新").forEach { (id, label) ->
                val active = order == id
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                    modifier = Modifier.clickable { onOrder(id) },
                ) {
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicDiscoveryPlaylistCard(
    playlist: MusicDiscoveryPlaylist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                MusicCover(playlist.cover, Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)))
                Box(
                    Modifier.fillMaxWidth().height(36.dp).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.46f), Color.Transparent))),
                )
                if (playlist.playCount > 0) {
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.48f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(Icons.Outlined.Headphones, null, Modifier.size(11.dp), tint = Color.White)
                        Text(formatMusicPlayCount(playlist.playCount), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = Color.White)
                    }
                }
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(30.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                    shadowElevation = 2.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, "打开歌单", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    playlist.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    playlist.author.takeIf(String::isNotBlank),
                    playlist.trackCount.takeIf { it > 0 }?.let { "${it}首" },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 多平台排行榜选择器栏与当前榜单概览卡片。 */
@Composable
internal fun MusicChartsSelectorHeader(
    workspace: MusicWorkspace,
    trackCount: Int = 0,
    onPlayAll: (() -> Unit)? = null,
    onShufflePlay: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MUSIC_DISCOVERY_PLATFORMS.forEach { (id, name) ->
                KiyoriCapsuleChip(
                    label = name,
                    selected = workspace.chartPlatform == id,
                    onClick = { workspace.selectChartPlatform(id) },
                    compact = true,
                )
            }
            Spacer(Modifier.width(4.dp))
            IconButton(
                onClick = { workspace.loadChartsForPlatform(workspace.chartPlatform, refresh = true) },
                enabled = !workspace.chartsLoading,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Outlined.Refresh, "刷新榜单", Modifier.size(18.dp))
            }
        }
        if (workspace.chartCatalog.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                workspace.chartCatalog.forEach { chart ->
                    val active = workspace.selectedChart?.key == chart.key
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            if (active) 1.dp else 0.5.dp,
                            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier.clip(KiyoriUiShapes.card).clickable { workspace.openChart(chart) },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (chart.cover.isNotBlank()) {
                                MusicCover(chart.cover, Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)))
                            } else {
                                Icon(
                                    Icons.Outlined.Leaderboard, null, Modifier.size(18.dp),
                                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column {
                                Text(
                                    chart.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                                if (chart.updateFrequency.isNotBlank()) {
                                    Text(
                                        chart.updateFrequency,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        workspace.selectedChart?.let { activeChart ->
            val toneColors = musicSourceTone(activeChart.source).resolveColors()
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Row(
                    Modifier
                        .background(Brush.horizontalGradient(listOf(toneColors.container.copy(alpha = 0.45f), Color.Transparent)))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MusicCover(activeChart.cover, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MusicSourceBadge(activeChart.source)
                            Text(activeChart.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            listOfNotNull(
                                activeChart.updateFrequency.takeIf(String::isNotBlank),
                                trackCount.takeIf { it > 0 }?.let { "已加载 $it 首" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (onPlayAll != null && trackCount > 0) {
                        FilledTonalIconButton(onClick = onPlayAll, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.PlayArrow, "播放全部榜单歌曲", Modifier.size(20.dp))
                        }
                    }
                    if (onShufflePlay != null && trackCount > 1) {
                        IconButton(onClick = onShufflePlay, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Shuffle, "随机播放榜单", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
