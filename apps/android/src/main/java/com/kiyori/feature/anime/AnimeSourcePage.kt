package com.kiyori.feature.anime

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.network.KiyoriNetworkRuleMode
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriMediaTopBar
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.*

private const val ANIME_EPISODE_PAGE_SIZE = 50

/** 每个规则的独立检索会话，搜索与选集完全不调用 Bangumi；支持直达内置浏览器与规则模式分流。 */
@Composable
internal fun AnimeSourcePage(
    rule: AnimeRule,
    state: AnimeLibraryState,
    repo: AnimeRepository,
    network: AnimeNetwork,
    initialItem: AnimeSourceItem? = null,
    onOpenWeb: (AnimeRule, String) -> Unit = { _, _ -> },
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),
    onSetHostProxy: ((String, KiyoriNetworkRuleMode?) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val active = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    val resolver = remember(context) { AnimeBrowserResolver(context) }
    val engine = remember(network, resolver) {
        AnimeRuleEngine { spec ->
            val cookie = if (spec.includeCookies) resolver.cookies(spec.url) else ""
            network.request(spec.copy(headers = spec.headers + if (cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)))
        }
    }
    var query by rememberSaveable(rule.key) { mutableStateOf("") }
    var submitted by rememberSaveable(rule.key) { mutableStateOf("") }
    var itemName by rememberSaveable(rule.key) { mutableStateOf(initialItem?.name.orEmpty()) }
    var itemUrl by rememberSaveable(rule.key) { mutableStateOf(initialItem?.source.orEmpty()) }
    var revision by rememberSaveable(rule.key) { mutableIntStateOf(0) }
    var results by remember(rule.key) { mutableStateOf<List<AnimeSourceItem>?>(null) }
    var loadedSearch by remember(rule.raw) { mutableStateOf<Pair<String, Int>?>(null) }
    var roads by remember(rule.key) { mutableStateOf<List<AnimeRoad>?>(null) }
    var roadIndex by rememberSaveable(rule.key, itemUrl) { mutableIntStateOf(0) }
    var reverse by rememberSaveable(rule.key, itemUrl) { mutableStateOf(false) }
    var rangePage by rememberSaveable(rule.key, itemUrl, roadIndex) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<AnimePendingChallenge?>(null) }
    val verificationActive by rememberUpdatedState(active)
    val currentRule by rememberUpdatedState(rule)
    var operation by remember { mutableStateOf<Job?>(null) }
    var operationLabel by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    var proxyMenu by remember { mutableStateOf(false) }

    val host = rule.host
    val hostRouting = resolveAnimeHostProxyRouting(host, proxySnapshot)
    val currentWebUrl = remember(rule.base, itemUrl) {
        if (itemUrl.isNotBlank()) runCatching { animeUrl(itemUrl, rule.base) }.getOrDefault(rule.base)
        else rule.base
    }

    fun currentChallenge(pending: AnimePendingChallenge): Boolean =
        verificationActive && pending.matches(currentRule, generation, revision) &&
            when (val action = pending.challenge.action) {
                is AnimeChallengeAction.Search -> itemUrl.isBlank() && submitted == action.keyword
                is AnimeChallengeAction.Chapters -> itemUrl == action.source
            }
    fun cancel() { captcha = null; generation++; operation?.cancel(); operation = null; operationLabel = "" }
    fun run(label: String, block: suspend () -> Unit) {
        cancel(); val current = generation; operationLabel = label; error = null
        operation = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (current == generation) error = e.message ?: "操作失败"
                KiyoriLogger.e("AnimeSourcePage", label, e)
            }
            finally { if (current == generation) operationLabel = "" }
        }
    }
    val back = {
        focus.clearFocus()
        when {
            operationLabel.isNotEmpty() -> cancel()
            captcha != null -> captcha = null
            itemUrl.isNotBlank() -> { itemUrl = ""; itemName = ""; roads = null; error = null }
            else -> onBack()
        }
    }
    BackHandler(active, onBack = back)
    DisposableEffect(Unit) { onDispose { operation?.cancel() } }
    LaunchedEffect(rule.raw, itemUrl, submitted, revision, active) {
        cancel(); loading = false; error = null
        val current = generation
        val submittedRevision = revision
        if (!active) return@LaunchedEffect
        if (itemUrl.isBlank() && submitted.isBlank()) return@LaunchedEffect
        // 从选集返回时保留该来源已加载的检索，不重复请求，也不丢失列表。
        if (itemUrl.isBlank() && loadedSearch == (submitted to revision) && results != null) return@LaunchedEffect
        loading = true
        if (itemUrl.isNotBlank()) roads = null else results = null
        try {
            if (itemUrl.isNotBlank()) {
                val parsed = withContext(Dispatchers.IO) { engine.chapters(rule, itemUrl) }
                require(parsed.isNotEmpty() && parsed.any { it.episodes.isNotEmpty() }) { "此来源没有可用线路或剧集" }
                roads = parsed; roadIndex = roadIndex.coerceIn(parsed.indices)
            } else {
                results = withContext(Dispatchers.IO) { engine.search(rule, submitted).map { it.copy(ruleKey = rule.key) }.distinctBy { it.source } }
                loadedSearch = submitted to revision
            }
        } catch (e: CancellationException) { throw e }
        catch (e: AnimeCaptchaRequired) {
            ensureActive()
            val pending = AnimePendingChallenge(e, current, submittedRevision)
            if (currentChallenge(pending)) captcha = pending
        }
        catch (e: Exception) { error = e.message ?: "来源加载失败"; KiyoriLogger.e("AnimeSourcePage", "读取 ${rule.name}", e) }
        finally { loading = false }
    }
    fun submit() {
        val keyword = query.trim()
        if (keyword.isBlank()) return
        if (keyword.length > 200) { error = "搜索词不能超过 200 字符"; return }
        cancel(); focus.clearFocus(); submitted = keyword; itemUrl = ""; itemName = ""; revision++
    }
    val subject = if (itemUrl.isBlank()) null else AnimeSourceItem(itemName, itemUrl, rule.key).subject(rule)
    val mist = kiyoriMistBackdropColors()
    Box(Modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            KiyoriMediaTopBar(
                title = if (itemUrl.isBlank()) rule.name else itemName,
                subtitle = if (itemUrl.isBlank()) host.takeIf { it.isNotBlank() } else rule.name,
                onBack = back,
            ) {
                KiyoriTopBarIconButton({ onOpenWeb(rule, currentWebUrl) }) {
                    Icon(Icons.Outlined.Language, "打开${rule.name}网站", tint = kiyoriIconColor(Icons.Outlined.Language))
                }
                if (proxySnapshot.isRuleModeActive && host.isNotBlank() && onSetHostProxy != null) {
                    Box {
                        KiyoriTopBarIconButton({ proxyMenu = true }) {
                            Icon(Icons.AutoMirrored.Outlined.AltRoute, "配置代理规则", tint = MaterialTheme.colorScheme.primary)
                        }
                        KiyoriPopupMenu(proxyMenu, { proxyMenu = false }) {
                            KiyoriMenuItem(
                                text = { Text("规则模式：走代理") },
                                onClick = { proxyMenu = false; onSetHostProxy(host, KiyoriNetworkRuleMode.PROXY) },
                                selected = hostRouting == AnimeHostProxyRouting.CUSTOM_PROXY,
                            )
                            KiyoriMenuItem(
                                text = { Text("规则模式：直连") },
                                onClick = { proxyMenu = false; onSetHostProxy(host, KiyoriNetworkRuleMode.DIRECT) },
                                selected = hostRouting == AnimeHostProxyRouting.CUSTOM_DIRECT,
                            )
                            KiyoriMenuItem(
                                text = { Text("规则模式：跟随订阅") },
                                onClick = { proxyMenu = false; onSetHostProxy(host, null) },
                                selected = hostRouting == AnimeHostProxyRouting.SUBSCRIPTION_RULE,
                            )
                        }
                    }
                }
                KiyoriTopBarIconButton({ revision++ }) {
                    Icon(Icons.Outlined.Refresh, "刷新来源", tint = kiyoriIconColor(Icons.Outlined.Refresh))
                }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { err ->
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton({ revision++ }) { Text("重试来源") }
                            TextButton({ onOpenWeb(rule, currentWebUrl) }) { Text("在内置浏览器打开网站") }
                        }
                    }
                }
            }
            if (notice.isNotBlank()) AnimeMessage(notice) { notice = "" }
            if (itemUrl.isBlank()) {
                AnimeSearchBox(
                    query, { query = it }, "在 ${rule.name} 内搜索", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    trailing = {
                        IconButton(::submit, enabled = query.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, "搜索此来源", Modifier.size(19.dp))
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                )
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(host.ifBlank { rule.base }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            "v${rule.version} · API ${rule.apiVersion} · ${rule.searchMode.uppercase()}/${rule.chapterMode.uppercase()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        AnimeHostProxyBadge(hostRouting)
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { onOpenWeb(rule, rule.base) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Outlined.Language, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("访问官网")
                                }
                            }
                        }
                    }
                    if (!loading && error == null && results == null) {
                        item { AnimeMessage("输入名称，直接检索此来源的番剧，或点击「访问官网」用内置浏览器浏览") }
                    }
                    if (!loading && error == null && results?.isEmpty() == true) {
                        item {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("此来源没有找到「$submitted」", style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton({ onOpenWeb(rule, rule.base) }) {
                                    Icon(Icons.Outlined.Language, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("去官网直接查找")
                                }
                            }
                        }
                    }
                    items(results.orEmpty(), key = { it.source }) { item ->
                        KiyoriGlassCard(
                            onClick = { cancel(); itemName = item.name; itemUrl = item.source; roadIndex = 0; rangePage = 0 },
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.PlayCircleOutline, null, tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text("${rule.name} · 查看选集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else if (subject != null) {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(rule.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            AnimeChoiceMenu(
                                state.library.firstOrNull { it.subject.id == subject.id }?.status ?: "加入追番",
                                collectionFilters.drop(1) + "取消追番",
                            ) { status ->
                                run("保存来源追番") { repo.collect(subject, status) }
                            }
                            TextButton({ onOpenWeb(rule, currentWebUrl) }) {
                                Icon(Icons.Outlined.Language, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("详情页")
                            }
                        }
                    }
                    roads?.let { available ->
                        item {
                            AnimeRoadStrip(available, roadIndex) { index ->
                                cancel(); roadIndex = index; rangePage = 0
                            }
                        }
                        val road = available[roadIndex]
                        val allIndices = road.episodes.indices.toList().let { if (reverse) it.reversed() else it }
                        val rangeChunks = if (allIndices.size > ANIME_EPISODE_PAGE_SIZE) allIndices.chunked(ANIME_EPISODE_PAGE_SIZE)
                            else listOf(allIndices)
                        val activeRange = rangePage.coerceIn(rangeChunks.indices)
                        val visibleIndices = rangeChunks.getOrElse(activeRange) { allIndices }
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${road.episodes.size} 集", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                TextButton({ reverse = !reverse; rangePage = 0 }) { Text(if (reverse) "正序" else "倒序") }
                            }
                        }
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
                        items(visibleIndices, key = { it }) { index ->
                            val episode = road.episodes[index]
                            val history = state.history.firstOrNull {
                                it.subject.id == subject.id && it.rule == rule.key && it.source == itemUrl && it.road == roadIndex && it.episode == index
                            }
                            KiyoriGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 14.dp,
                                containerColor = if (history != null) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else null,
                            ) {
                                Column {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = {
                                                run("解析播放资源") {
                                                    AnimePlayback.getInstance(context).play(subject, rule, itemUrl, roadIndex, road, index, history?.position ?: 0.0)
                                                }
                                            },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        ) {
                                            Column(Modifier.fillMaxWidth()) {
                                                Text(episode.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (history != null) {
                                                    val time = "${history.position.toInt() / 60}:${(history.position.toInt() % 60).toString().padStart(2, '0')}"
                                                    Text("已看 $time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                run("解析下载资源") {
                                                    AnimePlayback.getInstance(context).download(subject, rule, itemUrl, roadIndex, road, index)
                                                    notice = "已加入下载队列"
                                                }
                                            },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Download, "下载${episode.name}", Modifier.size(20.dp))
                                        }
                                        IconButton(
                                            onClick = { onOpenWeb(rule, episode.url) },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Language, "打开${episode.name}网页", Modifier.size(20.dp))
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
                    }
                }
            }
        }
    }
    }
    if (operationLabel.isNotBlank()) KiyoriAlertDialog(
        onDismissRequest = ::cancel,
        title = { Text(operationLabel) },
        text = { CircularProgressIndicator() },
        confirmButton = { TextButton(::cancel) { Text("取消") } },
    )
    captcha?.takeIf(::currentChallenge)?.let { pending ->
        key(pending) {
            AnimeVerificationDialog(pending.challenge, { if (captcha === pending) captcha = null }) { html ->
                if (captcha !== pending || !currentChallenge(pending)) return@AnimeVerificationDialog
                run("读取来源验证结果") {
                    val reading = pending.reading(generation)
                    val result = reading.resumeIfCurrent(engine, html, ::currentChallenge) ?: return@run
                    when (result) {
                        is AnimeVerifiedResult.Search -> {
                            results = result.items.distinctBy { it.source }
                            loadedSearch = submitted to revision
                        }
                        is AnimeVerifiedResult.Chapters -> {
                            roads = result.roads
                            roadIndex = roadIndex.coerceIn(result.roads.indices)
                        }
                    }
                }
            }
        }
    }
}
