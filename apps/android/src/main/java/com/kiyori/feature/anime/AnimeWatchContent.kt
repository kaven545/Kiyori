package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.network.KiyoriNetworkRuleMode
import com.kiyori.ui.components.KiyoriOutlinedTextField

private const val WATCH_EPISODE_PAGE_SIZE = 50

/** 来源搜索与选集从资料正文移入底部面板，播放/下载保留原始索引与历史身份，支持直达来源官网与规则模式快捷分流。 */
@Composable
internal fun AnimeWatchContent(
    subject: AnimeSubject,
    library: AnimeLibraryState,
    rules: List<AnimeRule>,
    selectedRule: String,
    onRule: (String) -> Unit,
    keyword: String,
    onKeyword: (String) -> Unit,
    sources: List<AnimeSourceItem>?,
    roads: List<AnimeRoad>?,
    roadIndex: Int,
    onRoad: (Int) -> Unit,
    onSearch: () -> Unit,
    onSource: (AnimeSourceItem) -> Unit,
    onPlay: (Int) -> Unit,
    onDownload: (Int) -> Unit,
    onBatchDownload: (Set<Int>) -> Unit,
    onRules: () -> Unit,
    onAlias: (String) -> Unit,
    onEditAliases: () -> Unit,
    sourcePage: String,
    error: String? = null,
    notice: String = "",
    statuses: Map<String, String> = emptyMap(),
    onRetrySource: (String) -> Unit = {},
    onClose: () -> Unit = {},
    busy: String = "",
    onSourcesBack: () -> Unit = {},
    onEpisodeWeb: (Int) -> Unit = {},
    onOpenSourceWeb: (AnimeRule) -> Unit = {},
    onOpenDetailWeb: () -> Unit = {},
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),
    onProxyClick: () -> Unit = {},
    onSetHostProxy: ((String, KiyoriNetworkRuleMode?) -> Unit)? = null,
) {
    var batchMode by remember(roads, roadIndex) { mutableStateOf(false) }
    var selectedEpisodes by remember(roads, roadIndex) { mutableStateOf(emptySet<Int>()) }
    var reverse by remember(roads, roadIndex) { mutableStateOf(false) }
    var onlyWithResults by remember { mutableStateOf(false) }
    var rangePage by remember(roads, roadIndex, reverse) { mutableIntStateOf(0) }
    val selected = roads?.getOrNull(roadIndex)
    val groupedSources = remember(sources) { sources.orEmpty().groupBy { it.ruleKey } }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var firstExpanded by remember { mutableStateOf(false) }
    val sourceScroll = rememberLazyListState()
    val episodeScroll = key(selectedRule, sourcePage, roadIndex) { rememberLazyListState() }
    LaunchedEffect(sources) {
        if (sources.isNullOrEmpty()) firstExpanded = false
        else if (!firstExpanded) {
            expanded = setOf(sources.first().ruleKey)
            firstExpanded = true
            sourceScroll.scrollToItem(0)
        }
    }
    val visibleRules = remember(rules, groupedSources, onlyWithResults) {
        if (!onlyWithResults) rules
        else rules.filter { groupedSources[it.key].orEmpty().isNotEmpty() }
    }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 每集有播放、下载、网页三个独立动作；先保证真实操作宽度，再决定列数。
        // 不能在窄屏硬塞两列后依赖越界触控扩张，否则相邻动作会重叠。
        val episodeColumns = (maxWidth / (192f * fontScale).dp).toInt().coerceIn(1, 3)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (roads != null) IconButton(onSourcesBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回播放来源") }
                Column(Modifier.weight(1f)) {
                    Text(if (roads == null) "播放来源" else "线路与选集", style = MaterialTheme.typography.titleMedium)
                    val pending = statuses.values.count { it == "检索中…" }
                    val hitRuleCount = groupedSources.count { it.value.isNotEmpty() }
                    Text(
                        if (roads != null) "${rules.firstOrNull { it.key == selectedRule }?.name.orEmpty()} · ${selected?.episodes?.size ?: 0} 集"
                        else if (pending > 0) "检索中 ${rules.size - pending}/${rules.size} · $hitRuleCount 源有结果 (${sources.orEmpty().size})"
                        else "${rules.size} 个来源 · $hitRuleCount 源命中 (${sources.orEmpty().size} 条)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onProxyClick, modifier = Modifier.size(48.dp)) {
                    Icon(
                        if (proxySnapshot.isRuleModeActive || proxySnapshot.isGlobalModeActive) Icons.Outlined.VpnKey else Icons.Outlined.Public,
                        contentDescription = "网络代理状态",
                        modifier = Modifier.size(19.dp),
                        tint = if (proxySnapshot.isRuleModeActive || proxySnapshot.isGlobalModeActive)
                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClose) { Icon(Icons.Outlined.Close, "关闭播放来源") }
            }
            if (busy.isNotBlank()) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(busy, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall)
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = if (roads == null) sourceScroll else episodeScroll,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
                if (notice.isNotBlank()) item { Text(notice, style = MaterialTheme.typography.bodySmall) }
                if (roads == null) {
                    item {
                        KiyoriOutlinedTextField(
                            keyword, onKeyword, Modifier.fillMaxWidth(), singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            trailingIcon = {
                                IconButton(onSearch, enabled = keyword.isNotBlank()) {
                                    Icon(Icons.Outlined.Search, "搜索全部来源")
                                }
                            },
                        )
                    }
                    item {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            AnimeChoiceMenu("别名检索", library.subjectAliases(subject), onAlias)
                            TextButton(onEditAliases) { Text("管理别名") }
                            TextButton(onRules) { Text("规则") }
                            if (sources.orEmpty().isNotEmpty()) {
                                com.kiyori.ui.components.KiyoriCapsuleChip(
                                    label = "仅看有结果",
                                    selected = onlyWithResults,
                                    onClick = { onlyWithResults = !onlyWithResults },
                                    compact = true,
                                )
                            }
                        }
                    }
                    if (rules.isEmpty()) item { AnimeMessage("请先在规则管理中添加来源") }
                    visibleRules.forEach { rule ->
                        val results = groupedSources[rule.key].orEmpty()
                        val status = statuses[rule.key] ?: if (results.isEmpty()) "待检索" else "${results.size} 个结果"
                        val hostRouting = resolveAnimeHostProxyRouting(rule.host, proxySnapshot)
                        item(key = "source:${rule.key}") {
                            Surface(
                                onClick = { expanded = if (rule.key in expanded) expanded - rule.key else expanded + rule.key },
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                                color = if (results.isNotEmpty()) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                rule.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            AnimeHostProxyBadge(hostRouting)
                                        }
                                        Text(
                                            animeSourceStatusLabel(status),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (status.startsWith("检索失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (status == "检索中…") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    IconButton(onClick = { onOpenSourceWeb(rule) }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Outlined.Language, "打开${rule.name}官网", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                    Icon(if (rule.key in expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                                    IconButton({ onRetrySource(rule.key) }, enabled = status != "检索中…", modifier = Modifier.size(48.dp)) {
                                        Icon(
                                            if (status == "需要验证") Icons.Outlined.VerifiedUser else Icons.Outlined.Refresh,
                                            if (status == "需要验证") "验证${rule.name}" else "重试${rule.name}",
                                            Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (rule.key in expanded && (status.startsWith("检索失败") || status == "需要验证")) {
                            item(key = "error:${rule.key}") {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (status.startsWith("检索失败")) {
                                        Text(
                                            status.removePrefix("检索失败："),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton({ onOpenSourceWeb(rule) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                            Text("浏览器打开官网")
                                        }
                                        if (proxySnapshot.isRuleModeActive && rule.host.isNotBlank() && onSetHostProxy != null) {
                                            TextButton(
                                                onClick = {
                                                    val next = if (hostRouting == AnimeHostProxyRouting.CUSTOM_PROXY) KiyoriNetworkRuleMode.DIRECT
                                                    else KiyoriNetworkRuleMode.PROXY
                                                    onSetHostProxy(rule.host, next)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            ) {
                                                Text(if (hostRouting == AnimeHostProxyRouting.CUSTOM_PROXY) "规则改直连" else "规则改走代理")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (rule.key in expanded) items(results, key = { "${it.ruleKey}:${it.name}:${it.source}" }) { item ->
                            Surface(
                                onClick = { onSource(item) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                enabled = busy.isBlank(),
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onSourcesBack) { Text("切换来源") }
                            TextButton(onOpenDetailWeb) {
                                Icon(Icons.Outlined.Language, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("打开详情页")
                            }
                            Spacer(Modifier.weight(1f))
                            Text("${selected?.episodes?.size ?: 0} 集", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    item {
                        AnimeRoadStrip(roads, roadIndex, onRoad)
                    }
                    if (selected != null) {
                        item {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton({ reverse = !reverse }) { Text(if (reverse) "恢复正序" else "倒序选集") }
                                TextButton({ batchMode = !batchMode; selectedEpisodes = emptySet() }) { Text(if (batchMode) "取消批量" else "批量下载") }
                                if (batchMode) {
                                    TextButton({
                                        selectedEpisodes = if (selectedEpisodes.size == selected.episodes.size) emptySet()
                                        else selected.episodes.indices.toSet()
                                    }) { Text("全选") }
                                    Button({ onBatchDownload(selectedEpisodes) }, enabled = selectedEpisodes.isNotEmpty()) {
                                        Text("下载 ${selectedEpisodes.size} 集")
                                    }
                                }
                            }
                        }
                        val allIndices = selected.episodes.indices.toList().let { if (reverse) it.reversed() else it }
                        val rangeChunks = if (allIndices.size > WATCH_EPISODE_PAGE_SIZE) allIndices.chunked(WATCH_EPISODE_PAGE_SIZE)
                            else listOf(allIndices)
                        val activeRange = rangePage.coerceIn(rangeChunks.indices)
                        val visibleIndices = rangeChunks.getOrElse(activeRange) { allIndices }
                        if (rangeChunks.size > 1) {
                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(rangeChunks.indices.toList()) { idx ->
                                        val chunk = rangeChunks[idx]
                                        val label = "${chunk.first() + 1}-${chunk.last() + 1}"
                                        com.kiyori.ui.components.KiyoriCapsuleChip(
                                            label = label,
                                            selected = idx == activeRange,
                                            onClick = { rangePage = idx },
                                            compact = true,
                                        )
                                    }
                                }
                            }
                        }
                        items(visibleIndices.chunked(episodeColumns), key = { "episode-row:${it.first()}" }) { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { index ->
                                    val episode = selected.episodes[index]
                                    val history = library.history.firstOrNull {
                                        it.subject.id == subject.id && it.rule == selectedRule && it.source == sourcePage && it.road == roadIndex && it.episode == index && it.episodeName == episode.name
                                    }
                                    Surface(
                                        onClick = {
                                            if (batchMode) selectedEpisodes = if (index in selectedEpisodes) selectedEpisodes - index else selectedEpisodes + index
                                            else onPlay(index)
                                        },
                                        modifier = Modifier.weight(1f),
                                        enabled = busy.isBlank(),
                                        shape = KiyoriUiShapes.control,
                                        color = if (history != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    ) {
                                        Column {
                                            Column(Modifier.padding(8.dp)) {
                                                Text(episode.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                history?.let {
                                                    Text("已看 ${it.position.toInt() / 60} 分钟", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                }
                                                FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    if (batchMode) Checkbox(index in selectedEpisodes, { checked ->
                                                        selectedEpisodes = if (checked) selectedEpisodes + index else selectedEpisodes - index
                                                    })
                                                    else IconButton({ onPlay(index) }, enabled = busy.isBlank(), modifier = Modifier.size(48.dp)) {
                                                        Icon(Icons.Outlined.PlayArrow, "播放${episode.name}", Modifier.size(20.dp))
                                                    }
                                                    IconButton({ onDownload(index) }, enabled = busy.isBlank(), modifier = Modifier.size(48.dp)) {
                                                        Icon(Icons.Outlined.Download, "下载${episode.name}", Modifier.size(20.dp))
                                                    }
                                                    IconButton({ onEpisodeWeb(index) }, modifier = Modifier.size(48.dp)) {
                                                        Icon(Icons.Outlined.Language, "打开${episode.name}网页", Modifier.size(20.dp))
                                                    }
                                                }
                                            }
                                            if (history != null && history.duration > 0) {
                                                LinearProgressIndicator(
                                                    progress = { (history.position / history.duration).toFloat().coerceIn(0f, 1f) },
                                                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                repeat(episodeColumns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
