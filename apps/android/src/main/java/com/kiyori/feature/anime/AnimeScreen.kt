package com.kiyori.feature.anime

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriAlertDialog

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.*
import com.kiyori.ui.components.LocalIsCurrentScreen
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** 宿主注入来源保持的设置入口；番剧页面不直接依赖产品壳。 */
internal val LocalAnimeOpenSettingsHome = staticCompositionLocalOf<(() -> Unit)?> { null }

internal enum class AnimeTab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    INDEX("索引", Icons.Outlined.Explore, Icons.Rounded.Explore),
    TIMELINE("时间表", Icons.Outlined.CalendarMonth, Icons.Rounded.CalendarMonth),
    COLLECTION("追番", Icons.Outlined.FavoriteBorder, Icons.Rounded.Favorite),
    RULES("规则", Icons.Outlined.Extension, Icons.Rounded.Extension),
    MINE("我的", Icons.Outlined.AccountCircle, Icons.Rounded.AccountCircle),
}
internal enum class AnimePage(val title: String,val icon: ImageVector,val description: String) {
    SEARCH("搜索番剧",Icons.Outlined.Search,"按名称查找番剧"),
    IMAGE_SEARCH("以图搜番",Icons.Outlined.ImageSearch,"通过动画截图识别番剧"),
    HISTORY("历史记录",Icons.Outlined.History,"继续观看与进度记录"),
    DOWNLOADS("离线下载",Icons.Outlined.Download,"管理与播放离线番剧"),
    RULES("规则管理",Icons.Outlined.Extension,"导入、编辑和更新 Kazumi 规则"),
    COLLECTION_SYNC("追番同步",Icons.Outlined.Sync,"Bangumi 收藏、评分与自动同步"),
    DEVICE_SYNC("多设备同步",Icons.Outlined.CloudSync,"文件备份与 WebDAV 资料互通"),
    STORAGE("存储管理",Icons.Outlined.Storage,"番剧资料与下载文件"),
    SETTINGS("设置",Icons.Outlined.Settings,"打开 Kiyori 设置首页"),
}
internal val animeTags = listOf("热门番组","日常","原创","校园","搞笑","奇幻","百合","恋爱","悬疑","热血","后宫","机战","轻改","偶像","治愈","异世界")
internal val collectionFilters = listOf("全部","在看","想看","看过","搁置","抛弃")
internal val collectionSorts = listOf("最近变更","番剧名称","评分最高","开播时间")
private val weekdays = listOf("周一","周二","周三","周四","周五","周六","周日")

@Composable
internal fun AnimeScreen(offlinePreview: Boolean = false,networkOverride: AnimeNetwork? = null,onOpenEpisodeWeb: (AnimeRule,String) -> Unit = { _,_ -> },onBrowserLogin: (String) -> Unit = {},onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember(context) { AnimeRepository.getInstance(context) }
    val network = remember(networkOverride,repo) {
        networkOverride ?: AnimeNetwork(
            bangumiAccess = { repo.state.value.bangumiAccess },
            rulesMirror = { repo.state.value.rulesMirror },
        )
    }
    val browserResolver = remember(context) { AnimeBrowserResolver(context) }
    val proxySnapshot = rememberAnimeProxySnapshot(offlinePreview)
    var proxyDialogVisible by remember { mutableStateOf(false) }
    var verifiedSources by remember { mutableStateOf(emptySet<String>()) }
    val library by repo.state.collectAsState()
    val automaticSync = remember(context,offlinePreview) { if(offlinePreview) null else AnimeAutomaticSync.getInstance(context) }
    val automaticError by (automaticSync?.error ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsState()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(AnimeTab.INDEX) }
    var page by rememberSaveable { mutableStateOf<AnimePage?>(null) }
    var indexTags by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var indexYear by rememberSaveable { mutableIntStateOf(0) }
    var indexRating by rememberSaveable { mutableIntStateOf(0) }
    var indexSort by rememberSaveable { mutableStateOf("heat") }
    var indexMonths by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    var indexWeekdays by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    var indexExpanded by rememberSaveable { mutableStateOf(false) }
    var sourceRuleKey by rememberSaveable { mutableStateOf<String?>(null) }
    var initialSourceName by rememberSaveable { mutableStateOf("") }
    var initialSourceUrl by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableIntStateOf(LocalDate.now().dayOfWeek.value - 1) }
    var seasonMode by rememberSaveable { mutableStateOf(false) }
    var seasonYear by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    var seasonQuarter by rememberSaveable { mutableIntStateOf((LocalDate.now().monthValue-1)/3+1) }
    var collectionFilter by rememberSaveable { mutableStateOf("在看") }
    var sort by rememberSaveable { mutableStateOf(collectionSorts.first()) }
    var collectionQuery by rememberSaveable { mutableStateOf("") }
    var hideWatched by rememberSaveable { mutableStateOf(false) }
    var hideAbandoned by rememberSaveable { mutableStateOf(false) }
    var reviewVisible by remember { mutableStateOf(false) }
    var aliasVisible by remember { mutableStateOf(false) }
    var episodeDialog by remember { mutableStateOf<Int?>(null) }
    var character by remember { mutableStateOf<AnimeInformationItem?>(null) }
    var keyword by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var subjectId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedRule by rememberSaveable { mutableStateOf("all") }
    var sourceKeyword by rememberSaveable { mutableStateOf("") }
    var sourceItems by remember { mutableStateOf<List<AnimeSourceItem>?>(null) }
    var sourceStatuses by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var sourceArrival by remember { mutableStateOf<List<String>>(emptyList()) }
    val sourceJobs = remember { mutableMapOf<String,Job>() }
    var sourceGeneration by remember { mutableIntStateOf(0) }
    val sourceSemaphore = remember { Semaphore(12) }
    var source by rememberSaveable { mutableStateOf("") }
    var roads by remember { mutableStateOf<List<AnimeRoad>?>(null) }
    var roadIndex by rememberSaveable { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<AnimeSubject?>(null) }
    var episodes by remember { mutableStateOf<List<AnimeEpisodeInfo>>(emptyList()) }
    var related by remember { mutableStateOf<List<AnimeSubject>>(emptyList()) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailRefresh by remember { mutableIntStateOf(0) }
    var staff by remember { mutableStateOf<List<AnimeInformationItem>>(emptyList()) }
    var characters by remember { mutableStateOf<List<AnimeInformationItem>>(emptyList()) }
    var comments by remember { mutableStateOf<List<AnimeInformationItem>>(emptyList()) }
    var commentsOffset by remember { mutableIntStateOf(0) }
    var commentsHasMore by remember { mutableStateOf(true) }
    var commentsLoading by remember { mutableStateOf(false) }
    var commentsError by remember { mutableStateOf<String?>(null) }
    var commentsJob by remember { mutableStateOf<Job?>(null) }
    var commentsGeneration by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<List<AnimeSubject>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var offset by remember { mutableIntStateOf(0) }
    var searchSort by rememberSaveable { mutableStateOf("heat") }
    var searchTags by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var searchMonths by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    var searchWeekdays by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    var searchYear by rememberSaveable { mutableIntStateOf(0) }
    var searchRating by rememberSaveable { mutableIntStateOf(0) }
    var searchFiltersVisible by rememberSaveable { mutableStateOf(false) }
    var searchFiltersMounted by remember { mutableStateOf(false) }
    var searchEditing by rememberSaveable { mutableStateOf(true) }
    var historyBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var utilityBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var pageParents by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var calendar by remember { mutableStateOf<Map<Int,List<AnimeSubject>>>(emptyMap()) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var paginationJob by remember { mutableStateOf<Job?>(null) }
    var paginationGeneration by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var operation by remember { mutableStateOf<Job?>(null) }
    var operationLabel by remember { mutableStateOf("") }
    var operationModal by remember { mutableStateOf(true) }
    var operationGeneration by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<AnimePendingChallenge?>(null) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val requester = remember { FocusRequester() }
    val pageStates = rememberSaveableStateHolder()
    val active = LocalIsCurrentScreen.current
    val verificationActive by rememberUpdatedState(active)
    LaunchedEffect(active,library.loading) { if(active && !library.loading && library.error == null) automaticSync?.trigger() }
    val selected = library.rules.firstOrNull { it.key == selectedRule }
    val enabledRules = remember(library.rules, library.disabled) { library.rules.filter { it.key !in library.disabled } }
    val orderedSourceRules = remember(enabledRules, sourceArrival) { orderAnimeSourceRules(enabledRules,sourceArrival) }
    LaunchedEffect(library.loading) {
        if(!library.loading) { collectionFilter = library.collectionPreferences.filter; sort = library.collectionPreferences.sort }
    }
    fun cancelSources() {
        captcha = null
        sourceGeneration++; sourceJobs.values.forEach { it.cancel() }; sourceJobs.clear()
        sourceStatuses = sourceStatuses.mapValues { (_,status) -> if(status == "检索中…") "已取消" else status }
    }
    DisposableEffect(Unit) { onDispose { sourceJobs.values.forEach { it.cancel() } } }
    fun cancelOperation() {
        cancelSources()
        paginationGeneration++; paginationJob?.cancel(); paginationJob = null; loadingMore = false
        operationGeneration++
        operation?.cancel(); operation = null; operationLabel = ""
    }
    fun currentChallenge(pending: AnimePendingChallenge): Boolean {
        val key = pending.challenge.rule.key
        val action = pending.challenge.action
        return verificationActive && key !in library.disabled && subjectId != null &&
            (action !is AnimeChallengeAction.Search || sourceKeyword.trim() == action.keyword) &&
            pending.matches(library.rules.firstOrNull { it.raw == pending.challenge.rule.raw }, operationGeneration, sourceGeneration, subjectId)
    }
    fun runOperation(label: String,modal: Boolean,history: AnimeHistoryEntry? = null,block: suspend () -> Unit) {
        captcha = null
        val target = subjectId
        val sources = sourceGeneration
        operation?.cancel(); val generation = ++operationGeneration; operationLabel = label; operationModal = modal; error = null
        operation = scope.launch {
            try { block() }
            catch(e: CancellationException) { throw e }
            catch(e: AnimeCaptchaRequired) {
                ensureActive()
                val pending = AnimePendingChallenge(e, generation, sources, target, history)
                if (currentChallenge(pending)) captcha = pending
            }
            catch(e: Exception) {
                if(generation == operationGeneration) error = e.message ?: "操作失败，请重试"
                KiyoriLogger.e("AnimeScreen",label,e)
            }
            finally { if(generation == operationGeneration) operationLabel = "" }
        }
    }
    fun run(label: String,block: suspend () -> Unit) = runOperation(label,true,block = block)
    fun engine() = AnimeRuleEngine { request ->
        val cookies = if(request.includeCookies) browserResolver.cookies(request.url) else ""
        network.request(request.copy(headers = request.headers + if(cookies.isBlank()) emptyMap() else mapOf("Cookie" to cookies)))
    }
    fun searchSources(ruleKey: String? = null) {
        val subject = detail ?: return
        val query = sourceKeyword.trim()
        if(query.isBlank()) return
        val targets = enabledRules.filter { ruleKey == null || it.key == ruleKey }
        if (captcha?.challenge?.rule?.key == ruleKey) captcha = null
        if(ruleKey == null) {
            cancelSources(); sourceArrival = emptyList(); selectedRule = "all"; sourceItems = emptyList(); roads = null; error = null; notice = ""
            sourceStatuses = targets.associate { it.key to "检索中…" }
        }
        val generation = sourceGeneration
        val operationAtSearch = operationGeneration
        // 各源并发且独立发布；限制同时请求数量，关闭抽屉/切条目取消真实HTTP请求。
        targets.forEach { rule ->
            sourceJobs[rule.key]?.cancel()
            sourceItems = sourceItems.orEmpty().filterNot { it.ruleKey == rule.key }
            sourceStatuses = sourceStatuses + (rule.key to "检索中…")
            sourceJobs[rule.key] = scope.launch {
                try {
                    val items = sourceSemaphore.withPermit { engine().search(rule,query).map { it.copy(ruleKey = rule.key) } }
                    ensureActive()
                    if(generation == sourceGeneration) {
                        sourceItems = (sourceItems.orEmpty().filterNot { it.ruleKey == rule.key } + items).distinctBy { Triple(it.ruleKey,it.name,it.source) }
                        if(items.isNotEmpty()) {
                            verifiedSources = verifiedSources + rule.key
                            if(rule.key !in sourceArrival) sourceArrival = sourceArrival + rule.key
                        }
                        sourceStatuses = sourceStatuses + (rule.key to if(items.isEmpty()) "无结果" else "${items.size} 个结果")
                    }
                } catch(e: CancellationException) { throw e }
                catch(e: AnimeCaptchaRequired) {
                    ensureActive()
                    if(generation == sourceGeneration) {
                        sourceStatuses = sourceStatuses + (rule.key to "需要验证")
                        val pending = AnimePendingChallenge(e, operationAtSearch, generation, subject.id)
                        if(ruleKey != null && currentChallenge(pending)) captcha = pending
                    }
                } catch(e: Exception) {
                    if(generation == sourceGeneration) sourceStatuses = sourceStatuses + (rule.key to "检索失败：${e.message ?: "请求失败"}")
                    KiyoriLogger.e("AnimeScreen","检索来源 ${rule.name}",e)
                }
            }
        }
        if(query !in library.subjectAliases(subject)) scope.launch {
            try { repo.saveAliases(subject,library.subjectAliases(subject) + query) }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { KiyoriLogger.e("AnimeScreen","保存来源搜索别名",e) }
        }
    }
    val back: () -> Unit = {
        focus.clearFocus()
        when {
            page == AnimePage.SEARCH && subjectId == null && historyBack?.invoke() == true -> Unit
            character != null -> character = null
            operationLabel.isNotEmpty() -> cancelOperation()
            captcha != null -> captcha = null
            utilityBack?.invoke() == true -> Unit
            // 来源/选集已属于底部面板，关闭面板后 Back 直接退详情，不消费不可见的旧子层。
            subjectId != null -> { subjectId = null; detail = null; roads = null; sourceItems = null; source = "" }
            page != null -> {
                page = pageParents.lastOrNull()?.let(AnimePage::valueOf)
                pageParents = ArrayList(pageParents.dropLast(1))
            }
            else -> onBack()
        }
    }
    BackHandler(enabled = active,onBack = back)
    val open: (AnimePage) -> Unit = {
        if(page != null && page != it) pageParents = ArrayList(pageParents + requireNotNull(page).name)
        cancelOperation(); focus.clearFocus(); page = it; error = null; notice = ""
        if(it == AnimePage.SEARCH) searchEditing = true
    }
    val openSubject: (AnimeSubject) -> Unit = {
        cancelOperation()
        if(it.isSourceSubject) {
            if(library.rules.none { rule -> rule.key == it.sourceRule }) error = "此来源的规则已移除，请重新导入"
            else { sourceRuleKey = it.sourceRule; initialSourceName = it.name; initialSourceUrl = it.sourceUrl }
        } else {
            subjectId = it.id; detail = it; sourceKeyword = it.name; sourceItems = null; roads = null; error = null; reviewVisible = false; aliasVisible = false; episodeDialog = null; character = null
        }
    }
    fun submitSearch(value: String) {
        val normalized = value.trim()
        if(normalized.isBlank()) return
        if(normalized.length > 200) { error = "搜索词不能超过 200 字符"; return }
        focus.clearFocus(); keyboard?.hide(); keyword = normalized; submitted = normalized; searchEditing = false; refresh++
        // 用户提交才记录；筛选和分页不重复写入，隐私策略由唯一持久 owner 决定。
        if(!offlinePreview) scope.launch {
            try { repo.rememberSearch(normalized) }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { error = "搜索历史保存失败"; KiyoriLogger.e("AnimeScreen","保存搜索历史",e) }
        }
    }
    LaunchedEffect(enabledRules.map { it.key }) {
        if(selectedRule != "all" && enabledRules.none { it.key == selectedRule }) selectedRule = "all"
    }
    LaunchedEffect(library.loading,library.rules.map { it.key }) {
        if(!library.loading && sourceRuleKey != null && library.rules.none { it.key == sourceRuleKey }) {
            sourceRuleKey = null; initialSourceName = ""; initialSourceUrl = ""; error = "来源规则已移除"
        }
    }
    // 筛选/导航切换同时取消分页，防止旧查询追加到新列表；详情覆盖时也停止列表请求。
    LaunchedEffect(tab,page,indexTags,indexYear,indexMonths,indexWeekdays,indexRating,indexSort,sourceRuleKey,submitted,searchSort,refresh,seasonMode,seasonYear,seasonQuarter,searchTags,searchYear,searchRating,searchMonths,searchWeekdays,searchEditing,active,library.bangumiAccess) {
        cancelOperation()
    }
    LaunchedEffect(tab,page,indexTags,indexYear,indexMonths,indexWeekdays,indexRating,indexSort,sourceRuleKey,submitted,searchSort,refresh,seasonMode,seasonYear,seasonQuarter,searchTags,searchYear,searchRating,searchMonths,searchWeekdays,searchEditing,subjectId,active,library.bangumiAccess) {
        loading = false
        if(!active || subjectId != null || sourceRuleKey != null) return@LaunchedEffect
        if(page == AnimePage.SEARCH && searchEditing) return@LaunchedEffect
        offset = 0; result = emptyList(); total = 0; error = null
        calendar = emptyMap()
        if(offlinePreview) {
            return@LaunchedEffect
        }
        if(page == AnimePage.SEARCH && submitted.isBlank()) return@LaunchedEffect
        if(page != AnimePage.SEARCH && (page != null || tab !in listOf(AnimeTab.INDEX,AnimeTab.TIMELINE))) return@LaunchedEffect
        loading = true
        try {
            if(tab == AnimeTab.TIMELINE && page == null) calendar = if(seasonMode) network.seasonCalendar(seasonYear,seasonQuarter) else network.calendar()
            else {
                val response = if(page == AnimePage.SEARCH) network.search(submitted,sort = searchSort,year = searchYear,minRating = searchRating,tags = searchTags,months = searchMonths.toSet(),weekdays = searchWeekdays.toSet())
                    else network.search("",sort = indexSort,year = indexYear,minRating = indexRating,tags = indexTags,months = indexMonths.toSet(),weekdays = indexWeekdays.toSet())
                result = response.subjects.distinctBy { it.id }; total = response.total; offset = response.nextOffset
            }
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { error = e.message ?: "内容加载失败" }
        finally { loading = false }
    }
    LaunchedEffect(subjectId,detailRefresh,library.bangumiAccess) {
        commentsGeneration++; commentsJob?.cancel(); commentsJob = null; commentsLoading = false
        val id = subjectId ?: return@LaunchedEffect
        if(offlinePreview) return@LaunchedEffect
        detailError = null; episodes = emptyList(); related = emptyList(); staff = emptyList(); characters = emptyList(); comments = emptyList(); commentsOffset = 0
        commentsHasMore = true; commentsError = null
        try {
            detail = network.subject(id); sourceKeyword = detail?.name.orEmpty()
            supervisorScope {
                suspend fun load(label: String,block: suspend () -> Unit) {
                    try { block() } catch(e: CancellationException) { throw e }
                    catch(e: Exception) { detailError = listOfNotNull(detailError,"$label：${e.message ?: "加载失败"}").joinToString("\n") }
                }
                launch { load("剧集信息") { episodes = network.episodes(id) } }; launch { load("关联条目") { related = network.related(id) } }
                launch { load("制作人员") { staff = network.staff(id) } }; launch { load("角色") { characters = network.characters(id) } }
            }
        }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { detailError = e.message ?: "详情加载失败" }
    }
    // 分页不占用来源/播放操作，也不弹模态框；取消与发布代际独立核对。
    fun loadMore() {
        if(loading || loadingMore || offset >= total || !active || subjectId != null) return
        val next = offset
        val generation = ++paginationGeneration
        loadingMore = true; error = null
        paginationJob = scope.launch {
            try {
                val response = if(page == AnimePage.SEARCH) network.search(submitted,offset = next,sort = searchSort,year = searchYear,minRating = searchRating,tags = searchTags,months = searchMonths.toSet(),weekdays = searchWeekdays.toSet())
                    else network.search("",offset = next,sort = indexSort,year = indexYear,minRating = indexRating,tags = indexTags,months = indexMonths.toSet(),weekdays = indexWeekdays.toSet())
                ensureActive()
                require(response.nextOffset > next || response.nextOffset >= response.total) { "分页未推进，请重试" }
                if(generation == paginationGeneration) {
                    result = (result + response.subjects).distinctBy { it.id }; total = response.total; offset = response.nextOffset
                }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { if(generation == paginationGeneration) error = e.message ?: "下一页加载失败" }
            finally { if(generation == paginationGeneration) loadingMore = false }
        }
    }
    fun loadComments() {
        val id = subjectId ?: return
        if(commentsLoading || !commentsHasMore || !active) return
        val generation = ++commentsGeneration; val next = commentsOffset
        commentsLoading = true; commentsError = null
        commentsJob = scope.launch {
            try {
                val response = network.comments(id,next)
                ensureActive()
                if(generation == commentsGeneration && subjectId == id) {
                    comments = comments + response; commentsOffset += response.size; commentsHasMore = response.size == 20
                }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { if(generation == commentsGeneration) commentsError = e.message ?: "评论加载失败" }
            finally { if(generation == commentsGeneration) commentsLoading = false }
        }
    }
    fun play(epIndex: Int,download: Boolean) {
        val subject = detail ?: return; val rule = selected ?: return; val road = roads?.getOrNull(roadIndex) ?: return
        val history = library.history.firstOrNull { it.subject.id == subject.id && it.rule == rule.key && it.source == source && it.road == roadIndex && it.episode == epIndex }
        runOperation(if(download) "解析下载资源" else "解析播放资源",false) {
            val playback = AnimePlayback.getInstance(context)
            if(download) { playback.download(subject,rule,source,roadIndex,road,epIndex); notice = "已加入下载队列" }
            else playback.play(subject,rule,source,roadIndex,road,epIndex,history?.position ?: 0.0)
        }
    }
    val setHostProxy: (String, com.kiyori.platform.network.KiyoriNetworkRuleMode?) -> Unit = { host, mode ->
        run("更新代理规则") {
            notice = applyAnimeHostProxyRule(context, host, mode)
        }
    }
    fun resumeHistory(history: AnimeHistoryEntry) {
        val rule = library.rules.firstOrNull { it.key == history.rule }
        val offline = library.downloads.entries.firstOrNull { (taskId, entry) ->
            entry.identity == history.identity && entry.episodeName == history.episodeName &&
                com.kiyori.runtime.browser.browser.BrowserDownloadManager.getInstance(context).completedDownloadUri(taskId) != null
        }
        if (offline != null) run("离线继续观看") { AnimePlayback.getInstance(context).playDownload(offline.key) }
        else if (rule == null) error = "此观看来源的规则已移除，请重新导入"
        else if (history.subject.isSourceSubject) openSubject(history.subject)
        else {
            openSubject(history.subject); selectedRule = rule.key
            runOperation("恢复观看来源", true, history) {
                val parsed = withContext(Dispatchers.IO) { engine().chapters(rule, history.source) }
                history.requireOriginalEpisode(parsed)
                source = history.source; roads = parsed; roadIndex = history.road
                AnimePlayback.getInstance(context).play(history.subject, rule, source, roadIndex, parsed[roadIndex], history.episode, history.position)
            }
        }
    }
    sourceRuleKey?.let { key ->
        val rule = library.rules.firstOrNull { it.key == key }
        if(rule != null) {
            androidx.compose.runtime.key(key) { AnimeSourcePage(rule,library,repo,network,
                initialSourceUrl.takeIf(String::isNotBlank)?.let { AnimeSourceItem(initialSourceName,it,key) },
                onOpenWeb = onOpenEpisodeWeb,proxySnapshot = proxySnapshot,onSetHostProxy = setHostProxy) {
                sourceRuleKey = null; initialSourceName = ""; initialSourceUrl = ""
            } }
            return
        }
    }
    LaunchedEffect(page,searchEditing,subjectId,active) {
        if(page == AnimePage.SEARCH && searchEditing && subjectId == null && active) { requester.requestFocus(); keyboard?.show() }
    }
    LaunchedEffect(searchFiltersVisible) { if(searchFiltersVisible) searchFiltersMounted = true }
    val showBottomBar = page == null && subjectId == null
    val tabPagerState = rememberPagerState(
        initialPage = tab.ordinal,
        pageCount = { AnimeTab.entries.size },
    )
    LaunchedEffect(tabPagerState) {
        snapshotFlow { tabPagerState.settledPage }
            .distinctUntilChanged()
            .collect { settledIdx ->
                val settledTab = AnimeTab.entries.getOrNull(settledIdx) ?: return@collect
                if (tab != settledTab) tab = settledTab
            }
    }
    LaunchedEffect(tab) {
        if (tabPagerState.settledPage != tab.ordinal && tabPagerState.targetPage != tab.ordinal) {
            tabPagerState.animateScrollToPage(tab.ordinal)
        }
    }
    val activeBottomTab = AnimeTab.entries.getOrElse(tabPagerState.targetPage) { tab }
    val floatingClearance = if (showBottomBar) rememberKiyoriFloatingBottomBarClearance() else 0.dp
    CompositionLocalProvider(
        LocalAnimeBangumiAccess provides library.bangumiAccess,
        LocalKiyoriFloatingBottomBarClearance provides floatingClearance,
    ) {
    val mist = kiyoriMistBackdropColors()
    val shouldCaptureGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
    val animeBgBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    val animeContentBackdrop = if (shouldCaptureGlass) rememberLayerBackdrop() else null
    val animeBackdrop = if (animeBgBackdrop != null && animeContentBackdrop != null) {
        rememberCombinedBackdrop(animeBgBackdrop, animeContentBackdrop)
    } else {
        animeBgBackdrop ?: animeContentBackdrop
    }
    Box(Modifier.fillMaxSize()) {
    Box(
        Modifier
            .fillMaxSize()
            .then(if (animeBgBackdrop != null) Modifier.layerBackdrop(animeBgBackdrop) else Modifier)
            .background(MaterialTheme.colorScheme.background)
            .kiyoriMistBackdrop(mist),
    )
    CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides animeBgBackdrop) {
    Scaffold(
        modifier = Modifier
            .imePadding()
            .then(if (animeContentBackdrop != null) Modifier.layerBackdrop(animeContentBackdrop) else Modifier),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,topBar = {
        if(subjectId != null) Unit
        else if(page == AnimePage.SEARCH) KiyoriMediaSearchTopBar(
            value = keyword,
            onValueChange = { keyword = it; searchEditing = true; error = null; notice = "" },
            placeholder = "搜索番剧",
            focusRequester = requester,
            onBack = back,
            onSubmit = { submitSearch(keyword) },
        ) else KiyoriMediaTopBar(title = page?.title ?: "番剧 · ${activeBottomTab.label}", onBack = back) {
            if(page == null) {
                val ink = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
                KiyoriTopBarIconButton(onClick = { open(AnimePage.SEARCH) }, tooltip = "搜索番剧") { Icon(Icons.Outlined.Search,"搜索番剧",tint = ink) }
                KiyoriTopBarIconButton(onClick = { open(AnimePage.HISTORY) }, tooltip = "历史记录") { Icon(Icons.Outlined.History,"历史记录",tint = ink) }
                KiyoriTopBarIconButton(onClick = { open(AnimePage.DOWNLOADS) }, tooltip = "离线下载") { Icon(Icons.Outlined.Download,"离线下载",tint = ink) }
                KiyoriTopBarIconButton(onClick = { refresh++ }, tooltip = "刷新") { Icon(Icons.Outlined.Refresh,"刷新",tint = ink) }
            }
        }
    },
        contentWindowInsets = if (showBottomBar) {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        } else {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val reducedMotion = rememberKiyoriReducedMotion()
            AnimatedVisibility(
                visible = library.error != null,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                library.error?.let { AnimeErrorBanner(it) }
            }
            AnimatedVisibility(
                visible = automaticError != null,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                automaticError?.let { AnimeErrorBanner(it) }
            }
            AnimatedVisibility(
                visible = subjectId == null && error != null,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                error?.let { AnimeErrorBanner(it) { error = null } }
            }
            AnimatedVisibility(
                visible = subjectId == null && notice.isNotEmpty(),
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                if (notice.isNotEmpty()) AnimeNoticeBanner(notice) { notice = "" }
            }
            AnimatedVisibility(
                visible = loading || library.loading,
                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            ) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            when {
                subjectId != null -> {
                    val subject = detail
                    if (subject == null) {
                        val message = detailError
                        if (message == null) {
                            KiyoriStateMessage(title = "加载番剧详情…", badge = {
                                CircularProgressIndicator(Modifier.size(28.dp))
                            })
                        } else {
                            KiyoriStateMessage(
                                title = "无法加载番剧详情",
                                description = message,
                                action = { TextButton(onClick = { detailRefresh++ }) { Text("重试") } },
                            )
                        }
                    }
                    else AnimeDetail(subject,episodes,related,detailError,library,orderedSourceRules,selectedRule,{ cancelOperation(); selectedRule = it; sourceItems = null; roads = null },
                        sourceKeyword,{ sourceKeyword = it },sourceItems,roads,roadIndex,{ cancelOperation(); roadIndex = it },
                        onCollect = { status -> run("保存追番") { repo.collect(subject,status) } },
                        onSearch = { searchSources() },
                        onSource = { item -> val rule = library.rules.firstOrNull { it.key == item.ruleKey } ?: selected
                            if(rule != null) runOperation("解析选集",false) {
                            val parsed = withContext(Dispatchers.IO) { engine().chapters(rule,item.source) }
                            require(parsed.isNotEmpty()) { "此来源没有可用线路或剧集" }; selectedRule = rule.key; source = item.source; roads = parsed; roadIndex = 0
                        } },onPlay = { play(it,false) },onDownload = { play(it,true) },onRelated = openSubject,
                        onRules = { open(AnimePage.RULES); subjectId = null },staff = staff,characters = characters,comments = comments,
                        onBatchDownload = { indices -> val rule = selected; val road = roads?.getOrNull(roadIndex)
                            if(rule != null && road != null) run("解析批量下载") {
                                var count = 0; val failures = mutableListOf<String>()
                                for(i in indices.sorted()) try { AnimePlayback.getInstance(context).download(subject,rule,source,roadIndex,road,i); count++ }
                                catch(e: CancellationException) { throw e } catch(e: Exception) { failures += "${road.episodes[i].name}：${e.message}" }
                                notice = "已加入 $count 集下载任务" +
                                    if(failures.isEmpty()) "" else "\n${failures.joinToString("\n")}"
                            }
                        },
                        onComments = ::loadComments,commentsLoading = commentsLoading,commentsHasMore = commentsHasMore,commentsError = commentsError,
                        sourceError = error,sourceNotice = notice,sourceStatuses = sourceStatuses,onRetrySource = { searchSources(it) },
                        onCloseWatch = { cancelSources(); if(!operationModal) cancelOperation() },sourceBusy = operationLabel.takeUnless { operationModal }.orEmpty(),
                        topBar = { KiyoriMediaTopBar(subject.name, back) { AnimeDetailActions(subject,::run) { notice = it } } },
                        onSourcesBack = { operation?.cancel(); operationGeneration++; operationLabel = ""; roads = null; error = null },
                        onEpisodeWeb = { index -> roads?.getOrNull(roadIndex)?.episodes?.getOrNull(index)?.let { ep ->
                            operation?.cancel(); operationGeneration++; operationLabel = ""; selected?.let { onOpenEpisodeWeb(it,ep.url) }
                        } },
                        onOpenSourceWeb = { rule -> onOpenEpisodeWeb(rule, rule.base) },
                        onOpenDetailWeb = {
                            selected?.let { rule ->
                                val target = if (source.isNotBlank()) runCatching { animeUrl(source, rule.base) }.getOrDefault(rule.base) else rule.base
                                onOpenEpisodeWeb(rule, target)
                            }
                        },
                        proxySnapshot = proxySnapshot,onProxyClick = { proxyDialogVisible = true },
                        onSetHostProxy = setHostProxy,onResumeHistory = ::resumeHistory,
                        sourcePage = source,onReview = { reviewVisible = true },onCharacter = { item ->
                            if(item.id > 0) run("读取角色资料") { character = network.character(item.id) }
                        },onAlias = { sourceKeyword = it; searchSources() },onEditAliases = { aliasVisible = true },onRetry = { detailRefresh++ },onEpisode = { episodeDialog = it.number.toInt() },
                        onTag = { value -> cancelOperation(); subjectId = null; detail = null; page = AnimePage.SEARCH; submitSearch("tag:$value") })
                }
                page == AnimePage.SEARCH -> {
                    if(searchEditing || submitted.isBlank()) AnimeSearchHistory(library,::submitSearch,
                        onRemove = { values -> runOperation("删除搜索历史",false) { repo.removeSearches(values) } },
                        onPrivateMode = { runOperation("切换无痕模式",false) { repo.update { it.copy(privateMode = !it.privateMode) } } },
                        registerBack = { historyBack = it })
                    else {
                        val visible = result.filter { subject ->
                            val status = library.library.firstOrNull { it.subject.id == subject.id }?.status
                            !(hideWatched && status == "看过" || hideAbandoned && status == "抛弃")
                        }
                        AnimeSearchResultBar(visible.size,loading,searchSort,{ value ->
                            // 显式图标排序应覆盖手动输入的sort token，避免点选后仍被旧token接管。
                            submitted = submitted.replace(Regex("(?i)(^|\\s)sort:[^\\s]+")) { "${it.groupValues[1]}sort:$value" }
                            keyword = submitted; searchSort = value
                        },AnimeSearchFilters(searchTags,searchYear,searchRating,searchMonths,searchWeekdays,hideWatched,hideAbandoned).active,
                            { focus.clearFocus(); searchFiltersVisible = true })
                        key(submitted,searchSort,searchTags,searchYear,searchMonths,searchWeekdays,searchRating) {
                            AnimeSubjectList(visible,openSubject,loading,error,"没有匹配的“$submitted”",
                                offset < total,::loadMore,loadingMore = loadingMore,paginationToken = offset)
                        }
                    }
                }
                page == AnimePage.IMAGE_SEARCH -> AnimeImageSearch(network,::run) { name -> open(AnimePage.SEARCH); submitSearch(name) }
                page != null -> AnimeUtilityPage(requireNotNull(page),repo,library,network,::run,{ notice = it },{ error = it },
                    onHistory = ::resumeHistory,onOpenPage = open,onBrowserLogin = onBrowserLogin,registerBack = { utilityBack = it },onLeave = back,
                    onOpenSourceWeb = onOpenEpisodeWeb,proxySnapshot = proxySnapshot,onOpenProxyDialog = { proxyDialogVisible = true },onSetHostProxy = setHostProxy)
                else -> HorizontalPager(
                    state = tabPagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    userScrollEnabled = showBottomBar,
                    beyondViewportPageCount = 1,
                    key = { idx -> AnimeTab.entries[idx].name },
                ) { pageIdx ->
                    val pageTab = AnimeTab.entries[pageIdx]
                    pageStates.SaveableStateProvider(pageTab.name) {
                        when(pageTab) {
                            AnimeTab.INDEX -> AnimeSubjectList(result,openSubject,loading,error,"暂无索引内容",offset < total,::loadMore,
                                loadingMore = loadingMore,paginationToken = offset,filters = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val latestWatch = library.history.maxByOrNull { it.updated }
                                        if (latestWatch != null) {
                                            Surface(
                                                onClick = { resumeHistory(latestWatch) },
                                                shape = com.kiyori.design.theme.KiyoriUiShapes.card,
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Icon(Icons.Outlined.PlayCircleOutline, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                        Text(
                                                            "继续观看 · ${latestWatch.subject.name}",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            maxLines = 1,
                                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                        )
                                                        val mins = latestWatch.position.toInt() / 60
                                                        val secs = (latestWatch.position.toInt() % 60).toString().padStart(2, '0')
                                                        Text(
                                                            "${latestWatch.episodeName} · $mins:$secs",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                                            maxLines = 1,
                                                        )
                                                    }
                                                    Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                                }
                                            }
                                        }
                                        AnimeIndexFilters(indexTags,{ indexTags = ArrayList(it) },indexYear,{ indexYear = it },indexRating,{ indexRating = it },indexSort,{ indexSort = it },
                                            indexMonths,{ indexMonths = ArrayList(it) },indexWeekdays,{ indexWeekdays = ArrayList(it) },indexExpanded,{ indexExpanded = it })
                                    }
                                })
                            AnimeTab.TIMELINE -> Column(Modifier.fillMaxSize()) {
                                val todayIndex = LocalDate.now().dayOfWeek.value - 1
                                LazyRow(verticalAlignment = Alignment.CenterVertically, contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    item { AnimeChoiceMenu(if(seasonMode) "季度时间表" else "每周放送",listOf("每周放送","季度时间表")) { seasonMode = it == "季度时间表" } }
                                    if(seasonMode) {
                                        item { AnimeChoiceMenu("${seasonYear}年",(2000..LocalDate.now().year+1).reversed().map { "${it}年" }) { seasonYear = it.removeSuffix("年").toInt() } }
                                        item { AnimeChoiceMenu(listOf("冬季","春季","夏季","秋季")[seasonQuarter-1],listOf("冬季","春季","夏季","秋季")) { seasonQuarter = listOf("冬季","春季","夏季","秋季").indexOf(it)+1 } }
                                    } else if (day != todayIndex) {
                                        item { TextButton({ day = todayIndex }) { Text("回到今天") } }
                                    }
                                    item {
                                        val count = calendar[day + 1].orEmpty().size
                                        if (count > 0) Text("${weekdays[day]} · $count 部", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
                                    }
                                }
                                AnimeFilterStrip(weekdays,weekdays[day],{ day = weekdays.indexOf(it) })
                                AnimeSubjectList(calendar[day+1].orEmpty(),openSubject,loading,error,"${weekdays[day]}暂无放送",false,{})
                            }
                            AnimeTab.COLLECTION -> AnimeCollectionPage(library,collectionQuery,{ collectionQuery = it },
                                library.collectionPreferences.copy(filter = collectionFilter,sort = sort),{ preferences ->
                                    collectionFilter = preferences.filter; sort = preferences.sort
                                    run("保存追番显示设置") { repo.update { it.copy(collectionPreferences = preferences) } }
                                },openSubject,::run,repo)
                            AnimeTab.RULES -> AnimeRulesPage(
                                state = library,
                                onOpen = { rule -> cancelOperation(); sourceRuleKey = rule.key; initialSourceName = ""; initialSourceUrl = "" },
                                onManage = { open(AnimePage.RULES) },
                                onOpenWebsite = { rule -> onOpenEpisodeWeb(rule, rule.base) },
                                onQuickUpdate = {
                                    run("检查并更新全部规则") {
                                        val batch = network.updateAllRules(library.repository, library.rules)
                                        if (batch.updatedRules.isNotEmpty()) {
                                            repo.importRules(org.json.JSONArray(batch.updatedRules.map { it.json }).toString())
                                        }
                                        notice = buildString {
                                            append("更新 ${batch.updatedRules.size} 条，已是最新 ${batch.upToDateCount} 条")
                                            if (batch.notInCatalogCount > 0) append("，不在仓库 ${batch.notInCatalogCount} 条")
                                            if (batch.failures.isNotEmpty()) append("，失败 ${batch.failures.size} 条")
                                        }
                                    }
                                },
                                proxySnapshot = proxySnapshot,
                                onOpenProxyDialog = { proxyDialogVisible = true },
                                onSetHostProxy = setHostProxy,
                                verifiedSources = verifiedSources,
                            )
                            AnimeTab.MINE -> AnimeMine(open,library,network,offlinePreview,onBrowserLogin,proxySnapshot) { proxyDialogVisible = true }
                        }
                    }
                }
            }
        }
    }
    }
    if (showBottomBar) {
        CompositionLocalProvider(
            com.kiyori.design.theme.LocalLiquidGlassBackdrop provides animeBackdrop,
        ) {
            AnimeBottomBar(
                selected = activeBottomTab,
                onSelect = { targetTab ->
                    tab = targetTab
                    scope.launch { tabPagerState.animateScrollToPage(targetTab.ordinal) }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    if(searchFiltersMounted && page == AnimePage.SEARCH && subjectId == null) {
        AnimeSearchFilterDrawer(AnimeSearchFilters(searchTags,searchYear,searchRating,searchMonths,searchWeekdays,hideWatched,hideAbandoned),
            visible = searchFiltersVisible,onDismiss = { searchFiltersVisible = false },
            onHidden = { if(!searchFiltersVisible) searchFiltersMounted = false },onApply = { filters ->
                searchTags = ArrayList(filters.tags); searchYear = filters.year; searchRating = filters.rating
                searchMonths = ArrayList(filters.months); searchWeekdays = ArrayList(filters.weekdays)
                hideWatched = filters.hideWatched; hideAbandoned = filters.hideAbandoned
            })
    }
    }
    if(operationLabel.isNotEmpty() && operationModal) KiyoriAlertDialog(onDismissRequest = ::cancelOperation,title = { Text(operationLabel) },
        text = { Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(Modifier.size(28.dp)); Text("正在处理，请稍候")
        } },confirmButton = { TextButton(::cancelOperation) { Text("取消") } })
    captcha?.takeIf(::currentChallenge)?.let { pending ->
        androidx.compose.runtime.key(pending) {
            AnimeVerificationDialog(pending.challenge, { if (captcha === pending) captcha = null }) { html ->
                if (captcha !== pending || !currentChallenge(pending)) return@AnimeVerificationDialog
                run("读取验证结果") {
                    val reading = pending.reading(operationGeneration)
                    val result = reading.resumeIfCurrent(engine(), html, ::currentChallenge) ?: return@run
                    val key = pending.challenge.rule.key
                    when (result) {
                        is AnimeVerifiedResult.Search -> {
                            sourceItems = sourceItems.orEmpty().filterNot { it.ruleKey == key } + result.items
                            verifiedSources = verifiedSources + key
                            if (key !in sourceArrival) sourceArrival = sourceArrival + key
                            sourceStatuses = sourceStatuses + (key to "${result.items.size} 个结果")
                        }
                        is AnimeVerifiedResult.Chapters -> {
                            pending.history?.requireOriginalEpisode(result.roads)
                            selectedRule = key
                            source = result.source
                            roads = result.roads
                            roadIndex = pending.history?.road ?: 0
                        }
                    }
                }
            }
        }
    }
    character?.let { AnimeCharacterDialog(it,network) { character = null } }
    if(reviewVisible) detail?.let { subject ->
        AnimeReviewDialog(subject,library.library.firstOrNull { it.subject.id == subject.id },{ reviewVisible = false },error,operationLabel.isNotEmpty()) { status,review,publish ->
            run(if(publish) "发布 Bangumi 评分吐槽" else "保存本地评分吐槽") {
                val entry = AnimeLibraryEntry(subject,status,System.currentTimeMillis(),review)
                if(publish) {
                    AnimeBangumiAccount.getInstance(context).withSession { session -> publishAnimeReview(network,session,entry) }
                }
                repo.saveReview(subject,status,review); reviewVisible = false
                notice = if(publish) "评分吐槽已发布并保存" else "评分吐槽已保存到本地"
            }
        }
    }
    if(aliasVisible) detail?.let { subject ->
        AnimeAliasDialog(subject,library.subjectAliases(subject),{ aliasVisible = false }) { values -> run("保存别名") { repo.saveAliases(subject,values) } }
    }
    episodeDialog?.let { number -> detail?.let { subject -> AnimeEpisodeDialog(subject,number) { episodeDialog = null } } }
    if (proxyDialogVisible) {
        AnimeProxyOverviewDialog(
            snapshot = proxySnapshot,
            onDismiss = { proxyDialogVisible = false },
            onOpenSettings = LocalAnimeOpenSettingsHome.current,
            onNotice = { notice = it },
        )
    }
    }
}

private val animeBottomTabs: List<KiyoriMediaBottomTab<AnimeTab>> = AnimeTab.entries.map { tab ->
    KiyoriMediaBottomTab(id = tab, label = tab.label, icon = tab.icon, selectedIcon = tab.selectedIcon)
}

@Composable internal fun AnimeBottomBar(
    selected: AnimeTab,
    modifier: Modifier = Modifier,
    onSelect: (AnimeTab) -> Unit,
) {
    KiyoriMediaBottomBar(
        tabs = animeBottomTabs,
        selectedId = selected,
        onSelect = onSelect,
        modifier = modifier,
    )
}
@Composable internal fun AnimeFilterStrip(values: List<String>,selected: String,onSelect: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp,vertical = 4.dp),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(values,key = { it }) { value ->
            KiyoriMediaChoiceChip(selected = selected == value, label = value, onClick = { onSelect(value) })
        }
    }
}
/** 线路名是站点提供的展示值；重复的 chs 等名称仍代表独立线路，身份沿用历史/播放的原始索引。 */
@Composable internal fun AnimeRoadStrip(roads: List<AnimeRoad>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val counts = remember(roads) { roads.groupingBy { it.name }.eachCount() }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(roads.size, key = { it }) { index ->
            val name = roads[index].name
            val label = if (counts.getValue(name) > 1) "$name · 线路${index + 1}" else name
            KiyoriMediaChoiceChip(selected = selectedIndex == index, label = label, onClick = { onSelect(index) })
        }
    }
}
@Composable internal fun AnimeChoiceMenu(value: String,values: List<String>,onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded = true }, shape = KiyoriUiShapes.control, contentPadding = PaddingValues(horizontal = 8.dp,vertical = 2.dp)) { Text(value,style = MaterialTheme.typography.labelLarge); Icon(Icons.Outlined.ArrowDropDown,"选择$value",Modifier.size(18.dp)) }
        KiyoriPopupMenu(expanded,{ expanded = false }) { values.forEach { item -> KiyoriMenuItem(text = { Text(item) },
            onClick = { expanded = false; onSelect(item) },selected = value == item) } }
    }
}
@Composable internal fun AnimeMessage(text: String,onDismiss: (() -> Unit)? = null) {
    if (onDismiss != null) {
        AnimeNoticeBanner(text, onDismiss)
    } else {
        KiyoriStateMessage(title = text)
    }
}

@Composable internal fun AnimeErrorBanner(text: String, onDismiss: (() -> Unit)? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = if (onDismiss != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (onDismiss != null) {
                IconButton(onDismiss) { Icon(Icons.Outlined.Close, "关闭提示") }
            }
        }
    }
}

@Composable internal fun AnimeNoticeBanner(text: String, onDismiss: (() -> Unit)? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = if (onDismiss != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Info, null, Modifier.size(18.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (onDismiss != null) {
                IconButton(onDismiss) { Icon(Icons.Outlined.Close, "关闭提示") }
            }
        }
    }
}
internal const val ANIME_COVER_COLUMNS = 3

@Composable internal fun AnimeSubjectCard(subject: AnimeSubject,onClick: () -> Unit,modifier: Modifier = Modifier) {
    if(subject.isSourceSubject) {
        KiyoriGlassCard(
            onClick = onClick,
            modifier = modifier,
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.PlayCircleOutline,null,Modifier.size(28.dp),tint = MaterialTheme.colorScheme.primary)
                Text(subject.name,style = MaterialTheme.typography.bodySmall)
                Text(subject.sourceRule,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    // 使用中性共享海报卡 KiyoriMediaPosterCard，彻底解除独立番剧对哔哩哔哩组件的耦合。
    KiyoriMediaPosterCard(
        title = subject.name,
        coverUrl = animeDisplayImage(subject.cover),
        subtitle = subject.date,
        corner = if(subject.episodes > 0) "${subject.episodes} 集" else "",
        score = if(subject.score.isFinite() && subject.score > 0) String.format(java.util.Locale.ROOT,"%.1f",subject.score) else "",
        enabled = subject.id > 0,
        modifier = modifier,
        onClick = onClick,
    )
}

@Composable internal fun AnimeSubjectList(subjects: List<AnimeSubject>,open: (AnimeSubject) -> Unit,
    loading: Boolean,error: String?,empty: String,hasMore: Boolean,more: () -> Unit,filters: (@Composable () -> Unit)? = null,
    loadingMore: Boolean = false,paginationToken: Int = subjects.size) {
    val grid = rememberLazyGridState()
    val request by rememberUpdatedState(more)
    LaunchedEffect(grid,hasMore,loading,loadingMore,error,paginationToken) {
        if(!hasMore || loading || loadingMore || error != null) return@LaunchedEffect
        // 原始偏移仍是分页身份；首屏和筛选后短列表由可见按钮加载，避免持续扫过所有页。
        snapshotFlow { (grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 0) &&
            grid.layoutInfo.let { it.totalItemsCount > 0 && (it.visibleItemsInfo.lastOrNull()?.index ?: -1) >= it.totalItemsCount - 2 } }
            .distinctUntilChanged().collect { atEnd -> if(atEnd) request() }
    }
    val bottomClearance = LocalKiyoriFloatingBottomBarClearance.current
    LazyVerticalGrid(
        columns = GridCells.Fixed(ANIME_COVER_COLUMNS),
        state = grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + bottomClearance),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if(filters != null) item(span = { GridItemSpan(maxLineSpan) }) { filters() }
        if(subjects.isEmpty() && !loading && error == null && !hasMore) item(span = { GridItemSpan(maxLineSpan) }) { AnimeMessage(empty) }
        items(subjects,key = { it.id }) { subject -> AnimeSubjectCard(subject,{ open(subject) }) }
        if(hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
            if(error != null) TextButton(more, Modifier.fillMaxWidth(), enabled = !loadingMore, shape = KiyoriUiShapes.control) { Text("重试下一页") }
            // 加载按钮必须随系统字体增高，固定页脚会裁掉大字体下的文字。
            else Box(Modifier.fillMaxWidth().heightIn(min = 48.dp),contentAlignment = Alignment.Center) {
                if(loadingMore) CircularProgressIndicator(Modifier.size(24.dp),strokeWidth = 2.dp)
                else TextButton(onClick = more, shape = KiyoriUiShapes.control) { Text("加载更多") }
            }
        }
    }
}
@Composable internal fun RowScope.AnimeMineQuickCard(title: String,subtitle: String,icon: ImageVector,onClick: () -> Unit) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        shape = KiyoriUiShapes.groupCard,
        color = mist.cardFill,
        border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon,null,Modifier.size(22.dp),tint = kiyoriIconColor(icon))
            Column(Modifier.weight(1f)) { Text(title,style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.onSurface,fontWeight = FontWeight.SemiBold)
                Text(subtitle,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable internal fun AnimeMineGroup(pages: List<AnimePage>,open: (AnimePage) -> Unit) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        shape = KiyoriUiShapes.groupCard,
        color = mist.cardFill,
        border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
    ) {
        Column { pages.forEachIndexed { index,page ->
            AnimeMineSettingRow(page,open)
            if(index < pages.lastIndex) HorizontalDivider(Modifier.padding(start = 48.dp,end = 16.dp),thickness = KiyoriSurfaceTokens.outlineWidth,color = mist.rowDivider)
        } }
    }
}
@Composable private fun AnimeMineSettingRow(page: AnimePage,open: (AnimePage) -> Unit) {
    Surface(onClick = { open(page) },color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(page.icon,null,Modifier.size(20.dp),tint = kiyoriIconColor(page.icon))
            Column(Modifier.weight(1f)) { Text(page.title,style = MaterialTheme.typography.bodyLarge); Text(page.description,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,Modifier.size(19.dp),tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
