package com.kiyori.feature.toolbox.music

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
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
        shape = RoundedCornerShape(4.dp),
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

/** 正在播放曲目的三柱动态音律波形，遵循系统减动效偏好。 */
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

/** 歌单 / 专辑 / 歌手沉浸式头部卡片，集成一键播放、收藏与添加到列表。 */
@Composable
internal fun MusicCatalogHeaderCard(
    entry: MusicCatalogEntry,
    trackCount: Int,
    canEdit: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onFavoriteAll: () -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MusicCover(entry.cover, Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MusicSourceBadge(entry.source)
                        Text(entry.type.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (trackCount > 0) Text("· $trackCount 首", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = onPlayAll,
                    enabled = trackCount > 0,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("播放全部", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onFavoriteAll,
                    enabled = trackCount > 0 && canEdit,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Icon(Icons.Filled.FavoriteBorder, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("收藏", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onAddToPlaylist,
                    enabled = trackCount > 0 && canEdit,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("加歌单", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("返回", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** 发现歌单广场视图：支持四大平台、热门/最新切换与分类筛选的双列卡片流。 */
@Composable
internal fun MusicDiscoverView(
    workspace: MusicWorkspace,
    listState: LazyListState,
    onOpenPlaylist: (MusicDiscoveryPlaylist) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        // 平台与排序行
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MUSIC_DISCOVERY_PLATFORMS.forEach { (id, name) ->
                FilterChip(
                    selected = workspace.discoverPlatform == id,
                    onClick = { workspace.selectDiscoverPlatform(id) },
                    label = { Text(name, style = MaterialTheme.typography.labelMedium) },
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
        if (workspace.discoverLoading && workspace.discoverPlaylists.isEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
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
private fun SegmentedOrderToggle(order: String, onOrder: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(2.dp)) {
            listOf("hot" to "最热", "new" to "最新").forEach { (id, label) ->
                val active = order == id
                Surface(
                    shape = RoundedCornerShape(8.dp),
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

/** 多平台排行榜选择器栏（用于排行榜页面顶部）。 */
@Composable
internal fun MusicChartsSelectorHeader(workspace: MusicWorkspace) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MUSIC_DISCOVERY_PLATFORMS.forEach { (id, name) ->
                FilterChip(
                    selected = workspace.chartPlatform == id,
                    onClick = { workspace.selectChartPlatform(id) },
                    label = { Text(name, style = MaterialTheme.typography.labelMedium) },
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
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            if (active) 1.dp else 0.5.dp,
                            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { workspace.openChart(chart) },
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
    }
}
