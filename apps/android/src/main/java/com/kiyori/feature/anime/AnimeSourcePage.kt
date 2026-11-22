package com.kiyori.feature.anime

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kiyori.feature.bilibili.BiliTopBar
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.*

/** 每个规则的独立检索会话，搜索与选集完全不调用 Bangumi。 */
@Composable internal fun AnimeSourcePage(rule: AnimeRule,state: AnimeLibraryState,repo: AnimeRepository,network: AnimeNetwork,
    initialItem: AnimeSourceItem? = null,onBack: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val active = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    val resolver = remember(context) { AnimeBrowserResolver(context) }
    val engine = remember(network,resolver) { AnimeRuleEngine { spec ->
        val cookie = if(spec.includeCookies) resolver.cookies(spec.url) else ""
        network.request(spec.copy(headers = spec.headers + if(cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)))
    } }
    var query by rememberSaveable(rule.key) { mutableStateOf("") }
    var submitted by rememberSaveable(rule.key) { mutableStateOf("") }
    var itemName by rememberSaveable(rule.key) { mutableStateOf(initialItem?.name.orEmpty()) }
    var itemUrl by rememberSaveable(rule.key) { mutableStateOf(initialItem?.source.orEmpty()) }
    var revision by rememberSaveable(rule.key) { mutableIntStateOf(0) }
    var results by remember(rule.key) { mutableStateOf<List<AnimeSourceItem>?>(null) }
    var loadedSearch by remember(rule.raw) { mutableStateOf<Pair<String,Int>?>(null) }
    var roads by remember(rule.key) { mutableStateOf<List<AnimeRoad>?>(null) }
    var roadIndex by rememberSaveable(rule.key,itemUrl) { mutableIntStateOf(0) }
    var reverse by rememberSaveable(rule.key,itemUrl) { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<AnimeCaptchaRequired?>(null) }
    var operation by remember { mutableStateOf<Job?>(null) }
    var operationLabel by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    fun cancel() { generation++; operation?.cancel(); operation = null; operationLabel = "" }
    fun run(label: String,block: suspend () -> Unit) {
        cancel(); val current = generation; operationLabel = label; error = null
        operation = scope.launch {
            try { block() }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { if(current == generation) error = e.message ?: "操作失败"; KiyoriLogger.e("AnimeSourcePage",label,e) }
            finally { if(current == generation) operationLabel = "" }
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
    BackHandler(active,onBack = back)
    DisposableEffect(Unit) { onDispose { operation?.cancel() } }
    LaunchedEffect(rule.raw,itemUrl,submitted,revision,active) {
        cancel(); loading = false; error = null; captcha = null
        if(!active) return@LaunchedEffect
        if(itemUrl.isBlank() && submitted.isBlank()) return@LaunchedEffect
        // 从选集返回时保留该来源已加载的检索，不重复请求，也不丢失列表。
        if(itemUrl.isBlank() && loadedSearch == (submitted to revision) && results != null) return@LaunchedEffect
        loading = true
        if(itemUrl.isNotBlank()) roads = null else results = null
        try {
            if(itemUrl.isNotBlank()) {
                val parsed = withContext(Dispatchers.IO) { engine.chapters(rule,itemUrl) }
                require(parsed.isNotEmpty() && parsed.any { it.episodes.isNotEmpty() }) { "此来源没有可用线路或剧集" }
                roads = parsed; roadIndex = roadIndex.coerceIn(parsed.indices)
            } else {
                results = withContext(Dispatchers.IO) { engine.search(rule,submitted).map { it.copy(ruleKey = rule.key) }.distinctBy { it.source } }
                loadedSearch = submitted to revision
            }
        } catch(e: CancellationException) { throw e }
        catch(e: AnimeCaptchaRequired) { captcha = e }
        catch(e: Exception) { error = e.message ?: "来源加载失败"; KiyoriLogger.e("AnimeSourcePage","读取 ${rule.name}",e) }
        finally { loading = false }
    }
    fun submit() {
        val keyword = query.trim()
        if(keyword.isBlank()) return
        if(keyword.length > 200) { error = "搜索词不能超过 200 字符"; return }
        cancel(); focus.clearFocus(); submitted = keyword; itemUrl = ""; itemName = ""; revision++
    }
    val subject = if(itemUrl.isBlank()) null else AnimeSourceItem(itemName,itemUrl,rule.key).subject(rule)
    Scaffold(modifier = Modifier.imePadding(),topBar = { BiliTopBar(if(itemUrl.isBlank()) rule.name else itemName,back) {
        KiyoriTopBarIconButton({ revision++ }) { Icon(Icons.Outlined.Refresh,"刷新来源",tint = kiyoriIconColor(Icons.Outlined.Refresh)) }
    } },contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { AnimeMessage(it); TextButton({ revision++ }) { Text("重试来源") } }
            if(notice.isNotBlank()) AnimeMessage(notice) { notice = "" }
            if(itemUrl.isBlank()) {
                AnimeSearchBox(query,{ query = it },"在 ${rule.name} 内搜索",Modifier.padding(horizontal = 12.dp,vertical = 6.dp),
                    trailing = { IconButton(::submit,enabled = query.isNotBlank()) { Icon(Icons.AutoMirrored.Outlined.ArrowForward,"搜索此来源",Modifier.size(19.dp)) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),keyboardActions = KeyboardActions(onSearch = { submit() }))
                LazyColumn(Modifier.weight(1f),contentPadding = PaddingValues(horizontal = 12.dp,vertical = 4.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(java.net.URI(rule.base).host.orEmpty(),style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if(!loading && error == null && results == null) item { AnimeMessage("输入名称，直接检索此来源的番剧") }
                    if(!loading && error == null && results?.isEmpty() == true) item { AnimeMessage("此来源没有找到“$submitted”") }
                    items(results.orEmpty(),key = { it.source }) { item ->
                        Surface(onClick = { cancel(); itemName = item.name; itemUrl = item.source; roadIndex = 0 },
                            shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 10.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Outlined.PlayCircleOutline,null,tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) { Text(item.name); Text("${rule.name} · 查看选集",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                Icon(Icons.Outlined.ChevronRight,null)
                            }
                        }
                    }
                }
            } else if(subject != null) {
                LazyColumn(Modifier.weight(1f),contentPadding = PaddingValues(12.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(rule.name,style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary) }
                    item { AnimeChoiceMenu(state.library.firstOrNull { it.subject.id == subject.id }?.status ?: "加入追番",collectionFilters.drop(1) + "取消追番") { status ->
                        run("保存来源追番") { repo.collect(subject,status) }
                    } }
                    roads?.let { available ->
                        item { AnimeFilterStrip(available.map { it.name },available[roadIndex].name) { name -> roadIndex = available.indexOfFirst { it.name == name } } }
                        val road = available[roadIndex]
                        item { Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                            Text("${road.episodes.size} 集",Modifier.weight(1f),style = MaterialTheme.typography.titleSmall)
                            TextButton({ reverse = !reverse }) { Text(if(reverse) "正序" else "倒序") }
                        } }
                        val indices = road.episodes.indices.toList().let { if(reverse) it.reversed() else it }
                        items(indices,key = { it }) { index ->
                            val episode = road.episodes[index]
                            val history = state.history.firstOrNull { it.subject.id == subject.id && it.rule == rule.key && it.source == itemUrl && it.road == roadIndex && it.episode == index }
                            Surface(shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment = Alignment.CenterVertically) {
                                    TextButton({ run("解析播放资源") { AnimePlayback.getInstance(context).play(subject,rule,itemUrl,roadIndex,road,index,history?.position ?: 0.0) } },Modifier.weight(1f)) {
                                        Column(Modifier.fillMaxWidth()) { Text(episode.name)
                                            if(history != null) Text("已看 ${history.position.toInt()/60} 分钟",style = MaterialTheme.typography.labelSmall) }
                                    }
                                    IconButton({ run("解析下载资源") { AnimePlayback.getInstance(context).download(subject,rule,itemUrl,roadIndex,road,index); notice = "已加入下载队列" } }) {
                                        Icon(Icons.Outlined.Download,"下载${episode.name}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if(operationLabel.isNotBlank()) KiyoriAlertDialog(onDismissRequest = ::cancel,title = { Text(operationLabel) },text = { CircularProgressIndicator() },
        confirmButton = { TextButton(::cancel) { Text("取消") } })
    captcha?.let { request -> AnimeVerificationDialog(request,{ captcha = null }) { html ->
        run("读取来源验证结果") {
            results = withContext(Dispatchers.IO) { engine.parseSearch(rule,html,request.request).map { it.copy(ruleKey = rule.key) }.distinctBy { it.source } }
            loadedSearch = submitted to revision
            captcha = null
        }
    } }
}
