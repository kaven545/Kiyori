package com.kiyori.runtime.player

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** 只持有音乐业务资料与界面会话；播放队列/时间/音量仍由 PlayerSession 持有。 */
internal class MusicWorkspace private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = MusicLibraryStore(context)
    private val writes = Mutex()
    private val sources = MusicSourceClient(context)
    private val ready = CompletableDeferred<Unit>()
    internal val toolReferences = MusicToolReferences()
    internal val toolCatalogReferences = MusicToolCatalogReferences()
    internal val toolLyrics = MusicToolLyrics()
    private var document = JSONObject()
    private var localMatches = JSONObject()
    var localMatchRevision by mutableIntStateOf(0); private set
    val localDetails = mutableStateMapOf<String, MusicLocalDetails>()
    private var localJob: Deferred<MusicLocalDetails>? = null
    private var localJobUri = ""
    var sourceLibrary by mutableStateOf(MusicSourceLibrary(emptyList(), "")); private set
    val activeSource get() = sourceLibrary.items.firstOrNull { it.id == sourceLibrary.activeId }
    private val script get() = activeSource?.script.orEmpty()
    private var sourceRevision = 0L
    var loaded by mutableStateOf(false); private set
    private var writable = false
    private var committingSource by mutableStateOf(false)
    var restoringLists by mutableStateOf(false); private set
    private var previousLists: MusicLibraryImport? = null
    var canUndoListImport by mutableStateOf(false); private set
    val canEdit: Boolean get() = loaded && writable && !restoringLists && !committingSource
    private fun allowEdit(): Boolean {
        if (canEdit) return true
        error = if (restoringLists || committingSource) "音乐资料正在保存，请稍后重试" else if (loaded) "音乐资料读取失败，修改已阻止以保留原数据" else "音乐资料正在读取，请稍后重试"
        return false
    }
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null); private set
    private var activeTab by mutableStateOf("搜索")
    var tab: String
        get() = activeTab
        set(value) {
            if (activeTab != value) notice = null
            activeTab = value
        }
    var query by mutableStateOf(""); private set
    var platform by mutableStateOf("all"); private set
    private var platformManuallySelected = false
    var searchType by mutableStateOf(MusicSearchType.SONG); private set
    var hotSearches by mutableStateOf(emptyList<String>()); private set
    var hotSearchesLoading by mutableStateOf(false); private set
    private var hotSearchPlatformLoaded = ""
    private var hotSearchJob: Job? = null
    var searchSuggestions by mutableStateOf(emptyList<String>()); private set
    private var suggestionJob: Job? = null
    var chartPlatform by mutableStateOf("wy"); private set
    var chartCatalog by mutableStateOf(emptyList<MusicChartInfo>()); private set
    var selectedChart by mutableStateOf<MusicChartInfo?>(null); private set
    var chartsLoading by mutableStateOf(false); private set
    var chartHasMore by mutableStateOf(false); private set
    private var chartPage = 0
    private var chartJob: Job? = null
    var discoverPlatform by mutableStateOf("wy"); private set
    var discoverCategory by mutableStateOf("全部"); private set
    var discoverOrder by mutableStateOf("hot"); private set
    var discoverPlaylists by mutableStateOf(emptyList<MusicDiscoveryPlaylist>()); private set
    var discoverLoading by mutableStateOf(false); private set
    var discoverHasMore by mutableStateOf(false); private set
    var discoverError by mutableStateOf<String?>(null); private set
    private var discoverPage = 0
    private var discoverRevision = 0L
    private var discoverJob: Job? = null
    var entries by mutableStateOf(emptyList<MusicCatalogEntry>()); private set
    var searched by mutableStateOf(false); private set
    var searchWarning by mutableStateOf<String?>(null); private set
    var searchHasMore by mutableStateOf(false); private set
    private var sourcePages = emptyMap<String, Int>()
    private var exhaustedSources = emptySet<String>()
    private var resultType = MusicSearchType.SONG
    var catalogEntry by mutableStateOf<MusicCatalogEntry?>(null); private set
    var catalogTracks by mutableStateOf(emptyList<MusicTrack>()); private set
    var catalogLoading by mutableStateOf(false); private set
    var catalogError by mutableStateOf<String?>(null); private set
    var catalogHasMore by mutableStateOf(false); private set
    private var catalogPage = 0
    private var catalogRevision = 0L
    private var catalogJob: Job? = null
    var results by mutableStateOf(emptyList<MusicTrack>()); private set
    var total by mutableIntStateOf(0); private set
    var page by mutableIntStateOf(0); private set
    var searching by mutableStateOf(false); private set
    private var searchJob: Job? = null
    private var searchRevision = 0L
    private var resultQuery = ""
    private var resultPlatform = ""
    var favorites by mutableStateOf(emptyList<MusicTrack>()); private set
    var playlists by mutableStateOf(emptyList<MusicUserList>()); private set
    var selectedList by mutableStateOf("")
    var history by mutableStateOf(emptyList<MusicTrack>()); private set
    var searches by mutableStateOf(emptyList<String>()); private set
    var settings by mutableStateOf(JSONObject()); private set
    val sourceName get() = activeSource?.name.orEmpty()
    val sourceEnabled get() = activeSource != null
    val sourceCapabilities get() = activeSource?.let { JSONObject(it.capabilities) } ?: JSONObject()
    var importing by mutableStateOf(false); private set
    var sleepDeadline by mutableLongStateOf(0); private set
    private var sleepJob: Job? = null
    init { scope.launch {
        try {
            document = withContext(Dispatchers.IO) { store.read() }
            favorites = tracks(document.optJSONArray("favorites")); history = tracks(document.optJSONArray("history"))
            playlists = document.optJSONArray("playlists")?.let { array -> List(array.length()) { i ->
                val item = array.getJSONObject(i)
                MusicUserList(item.getString("id"), item.getString("name"), tracks(item.optJSONArray("tracks")))
            } }.orEmpty()
            settings = document.optJSONObject("settings") ?: JSONObject()
            localMatches = document.optJSONObject("localMatches") ?: JSONObject()
            searches = document.optJSONArray("searches")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
            sourceLibrary = MusicSourceLibrary.read(document)
            writable = true
            val preferred = defaultSearchPlatform()
            if (!platformManuallySelected) platform = preferred
            val discoveryDefault = preferred.takeIf { it in MUSIC_DISCOVERY_PLATFORMS } ?: "wy"
            chartPlatform = discoveryDefault
            discoverPlatform = discoveryDefault
        } catch (_: Exception) { error = "音乐资料无法读取，原文件已保留；请检查应用密钥或恢复数据" }
        finally { loaded = true; ready.complete(Unit) }
    } }

    fun defaultSearchPlatform(): String =
        text("search.defaultPlatform", "all").takeIf { it in MUSIC_SEARCH_SOURCES } ?: "all"

    fun setDefaultSearchPlatform(value: String) {
        if (value !in MUSIC_SEARCH_SOURCES) return
        setting("search.defaultPlatform", value)
        if (!searched && query.isBlank()) {
            platform = if (value == "all" || value in searchType.sources()) value else "wy"
        }
    }

    fun remainingSleepMillis(): Long = (sleepDeadline - System.currentTimeMillis()).coerceAtLeast(0L)

    fun availablePlayQualities(track: MusicTrack): List<MusicQuality> {
        if (!sourceEnabled || track.localUri.isNotBlank()) return emptyList()
        return musicDownloadQualities(sourceCapabilities, track.source, musicQualityBytes(safeMusicInfoJson(track.info)))
    }

    fun flag(key: String, default: Boolean = true) = settings.optBoolean(key, default)
    fun text(key: String, default: String) = settings.optString(key, default)
    fun number(key: String, default: Double) = settings.optDouble(key, default)
    fun setting(key: String, value: Any) {
        setting(mapOf(key to value))
    }

    /** 联动设置一次发布、一次保存，避免拖动坐标和重置样式出现半更新。 */
    fun setting(values: Map<String, Any>) {
        if (!allowEdit()) return

        settings = JSONObject(settings.toString()).apply { values.forEach { (key, value) -> put(key, value) } }; persist()
    }
    fun takeNotice(): String? = notice.also { notice = null }

    fun dismissMessage() { error = null; notice = null }

    /** AI 查询使用调用方协程，不改页面关键词、列表或请求代际；历史仍遵循同一隐私偏好。 */
    suspend fun searchForTool(source: String, term: String, page: Int): MusicCatalogPage =
        searchCatalogForTool(source, MusicSearchType.SONG, term, page)

    suspend fun searchCatalogForTool(source: String, type: MusicSearchType, term: String, page: Int): MusicCatalogPage {
        awaitToolReady()
        if (page == 1 && canEdit && flag("search.history")) {
            searches = (listOf(term) + searches.filterNot { it == term }).take(30)
            persist()
        }
        return withContext(Dispatchers.IO) {
            if (source == "all") {
                val pages = type.sources().associateWith { page }
                val batch = searchMusicBatch("all", type, pages, emptySet()) { id, p ->
                    MusicCatalogSearch.search(id, type, term, p)
                }
                MusicCatalogPage(
                    tracks = batch.tracks,
                    entries = batch.entries,
                    total = batch.tracks.size + batch.entries.size,
                    hasMore = type.sources().any { it !in batch.exhausted },
                )
            } else {
                MusicCatalogSearch.search(source, type, term, page)
            }
        }
    }

    suspend fun awaitToolReady() {
        ready.await()
        musicToolCheck(writable, "LIBRARY_UNAVAILABLE", "音乐资料读取失败，请在音乐页面检查或恢复资料")
    }

    /** 在替换队列前验证能力；不隐式切换音源或降低音质。网络解析仍由 PlayerSession 执行。 */
    fun validateToolPlayback(tracks: List<MusicTrack>) {
        tracks.filter { it.localUri.isBlank() }.forEach { track ->
            musicToolCheck(sourceEnabled, "SOURCE_REQUIRED", "请在音乐播放器设置中导入并启用 LX 音源，再重新播放")
            val capability = sourceCapabilities.optJSONObject(track.source)
            val actions = capability?.optJSONArray("actions") ?: JSONArray()
            musicToolCheck((0 until actions.length()).any { actions.optString(it) == "musicUrl" },
                "PLATFORM_UNSUPPORTED", "当前音源不支持此平台播放；请明确选择受支持的平台或手动切换音源")
            val qualities = capability?.optJSONArray("qualitys") ?: JSONArray()
            musicToolCheck((0 until qualities.length()).any { qualities.optString(it) == text("player.quality", "320k") },
                "QUALITY_UNSUPPORTED", "当前音源不支持所选播放音质，请在音乐设置中选择音源支持的音质")
        }
    }
    private fun persist() {
        // 解密/读取失败不能用空资料覆盖仍可恢复的原文件。
        if (!loaded || !writable) return
        previousLists = null; canUndoListImport = false
        val snapshot = librarySnapshot()
        scope.launch { try { writes.withLock { withContext(Dispatchers.IO) { store.write(snapshot) } } }
            catch (_: Exception) { error = "音乐资料保存失败，请检查存储空间" } }
    }
    private fun librarySnapshot(savedFavorites: List<MusicTrack> = favorites, savedLists: List<MusicUserList> = playlists): JSONObject =
        JSONObject().put("version", 1).put("settings", JSONObject(settings.toString()))
            .put("favorites", JSONArray(savedFavorites.map { it.json() })).put("history", JSONArray(history.map { it.json() }))
            .put("playlists", JSONArray(savedLists.map { list -> JSONObject().put("id", list.id).put("name", list.name).put("tracks", JSONArray(list.tracks.map { it.json() })) }))
            .put("searches", JSONArray(searches)).put("localMatches", JSONObject(localMatches.toString())).also { sourceLibrary.writeTo(it) }

    suspend fun importLists(backup: MusicListBackup, replace: Boolean) {
        check(canEdit && !importing) { "音乐资料尚未就绪或正在导入音源" }
        restoringLists = true
        try {
            writes.withLock {
                val result = MusicListBackups.merge(favorites, playlists, backup, replace)
                val snapshot = librarySnapshot(result.favorites, result.playlists)
                val previous = MusicLibraryImport(favorites, playlists)
                // 文件落盘与发布内存是一项提交；页面退出不能造成磁盘已变而界面仍保留旧列表。
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) { store.write(snapshot) }
                    favorites = result.favorites
                    playlists = result.playlists
                    previousLists = previous; canUndoListImport = true
                    error = null
                    notice = "已导入 ${backup.lists.size} 个列表、${backup.trackCount} 首歌曲"
                }
            }
        } finally { restoringLists = false }
    }
    suspend fun undoListImport() {
        check(canEdit && !importing) { "音乐资料尚未就绪" }
        val previous = checkNotNull(previousLists) { "撤销记录已失效" }
        restoringLists = true
        try {
            writes.withLock {
                val snapshot = librarySnapshot(previous.favorites, previous.playlists)
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) { store.write(snapshot) }
                    favorites = previous.favorites; playlists = previous.playlists
                    previousLists = null; canUndoListImport = false
                    error = null; notice = "已撤销上次列表导入"
                }
            }
        } finally { restoringLists = false }
    }
    fun toggleFavorite(track: MusicTrack) {
        if (!allowEdit()) return

        if (favorites.size >= 2000 && favorites.none { it.key == track.key }) {
            error = "收藏已达 2000 首，请先移除部分收藏"; return
        }
        favorites = if (favorites.any { it.key == track.key }) favorites.filterNot { it.key == track.key }
            else listOf(track) + favorites
        persist()
    }
    fun clearHistory() {
        if (!allowEdit()) return
        history = emptyList(); persist() }
    fun createList(name: String) {
        if (!allowEdit()) return

        if (playlists.size >= 100) { error = "列表已达 100 个，请先移除部分列表"; return }
        require(name.trim().isNotEmpty() && name.trim().length <= 80)
        val list = MusicUserList(UUID.randomUUID().toString(), name.trim(), emptyList())
        playlists = playlists + list; selectedList = list.id; persist()
    }
    fun renameList(id: String, name: String) {
        if (!allowEdit()) return

        require(name.trim().isNotEmpty() && name.trim().length <= 80)
        playlists = playlists.map { if (it.id == id) it.copy(name = name.trim()) else it }; persist()
    }
    fun deleteList(id: String) {
        if (!allowEdit()) return
        playlists = playlists.filterNot { it.id == id }; if (selectedList == id) selectedList = ""; persist() }
    fun removeFromList(id: String, track: MusicTrack) {
        if (!allowEdit()) return

        playlists = playlists.map { if (it.id == id) it.copy(tracks = it.tracks.filterNot { item -> item.key == track.key }) else it }; persist()
    }

    fun addTracksToLibrary(listId: String?, tracks: List<MusicTrack>): Boolean {
        if (!allowEdit()) return false
        if (tracks.isEmpty()) return false
        val existing = if (listId == null) favorites else playlists.firstOrNull { it.id == listId }?.tracks
            ?: run { error = "目标列表已不存在，请重新选择"; return false }
        val merged = try { mergeMusicTracks(existing, tracks) }
        catch (failure: IllegalArgumentException) { error = failure.message; return false }
        if (listId == null) favorites = merged
        else playlists = playlists.map { if (it.id == listId) it.copy(tracks = merged) else it }
        error = null; notice = "已添加 ${merged.size - existing.size} 首歌曲${if (merged.size == existing.size) "，所选歌曲已在列表中" else ""}"
        persist()
        return true
    }

    fun removeLibraryTracks(listId: String?, keys: Set<String>): Boolean {
        if (!allowEdit()) return false
        if (listId != null && playlists.none { it.id == listId }) { error = "列表已不存在"; return false }
        if (listId == null) favorites = favorites.filterNot { it.key in keys }
        else playlists = playlists.map { if (it.id == listId) it.copy(tracks = it.tracks.filterNot { track -> track.key in keys }) else it }
        error = null; notice = "所选歌曲已从列表移除"
        persist()
        return true
    }

    fun removeHistoryTracks(keys: Set<String>): Boolean {
        if (!allowEdit()) return false
        history = history.filterNot { it.key in keys }
        error = null; notice = "所选播放记录已移除"; persist()
        return true
    }

    fun positionLibraryTracks(listId: String?, keys: Set<String>, atEnd: Boolean): Boolean {
        if (!allowEdit()) return false
        if (listId != null && playlists.none { it.id == listId }) { error = "列表已不存在"; return false }
        if (listId == null) favorites = positionMusicTracks(favorites, keys, atEnd)
        else playlists = playlists.map { if (it.id == listId) it.copy(tracks = positionMusicTracks(it.tracks, keys, atEnd)) else it }
        error = null; notice = if (atEnd) "所选歌曲已移至列表末尾" else "所选歌曲已移至列表顶部"
        persist()
        return true
    }
    fun clearSearches() {
        if (!allowEdit()) return
        searches = emptyList(); persist() }
    fun removeSearches(terms: Set<String>) {
        if (!allowEdit()) return
        searches = searches.filterNot { it in terms }; persist()
    }
    fun updateQuery(value: String) {
        if (query == value) return
        query = value
        // 编辑立即失效旧代际；清空不触发网络，也不能由先前响应恢复列表。
        resetSearch()
        closeCatalog()
        loadSearchSuggestions(value)
    }
    private fun loadSearchSuggestions(value: String) {
        suggestionJob?.cancel()
        val term = value.trim()
        if (term.isEmpty() || term.length > 80) {
            searchSuggestions = emptyList()
            return
        }
        val source = platform
        suggestionJob = scope.launch {
            delay(280)
            val list = withContext(Dispatchers.IO) { MusicCatalogApi.searchSuggestions(source, term) }
            if (query.trim() == term && !searched) searchSuggestions = list
        }
    }
    fun loadHotSearches(force: Boolean = false) {
        val target = platform
        if (!force && hotSearchPlatformLoaded == target && hotSearches.isNotEmpty()) return
        hotSearchJob?.cancel()
        if (target != hotSearchPlatformLoaded) hotSearches = emptyList()
        hotSearchesLoading = true
        hotSearchJob = scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { MusicCatalogApi.hotSearch(target) }
                if (platform == target) {
                    hotSearches = list
                    hotSearchPlatformLoaded = target
                }
            } finally {
                if (platform == target) hotSearchesLoading = false
            }
        }
    }
    private fun resetSearch() {
        searchJob?.cancel(); searchRevision++; searching = false
        results = emptyList(); entries = emptyList(); total = 0; page = 0
        sourcePages = emptyMap(); exhaustedSources = emptySet(); searchHasMore = false
        searched = false; searchWarning = null; error = null
    }
    fun search(more: Boolean = false) {
        if (more && (searching || !searchHasMore)) return
        suggestionJob?.cancel(); searchSuggestions = emptyList()
        searchJob?.cancel(); val ticket = ++searchRevision
        val term = query.trim(); if (term.isEmpty()) { resetSearch(); return }
        if (term.length > 200) { searching = false; error = "搜索词最多 200 个字符"; return }
        val source = platform
        val type = searchType
        val append = more && term == resultQuery && source == resultPlatform && type == resultType
        val next = if (append) page + 1 else 1
        if (!append) { results = emptyList(); entries = emptyList(); total = 0; page = 0; sourcePages = emptyMap(); exhaustedSources = emptySet() }
        searching = true; searched = true; error = null; searchWarning = null
        val pages = sourcePages; val exhausted = exhaustedSources
        if (!more && canEdit && flag("search.history")) { searches = (listOf(term) + searches.filterNot { it == term }).take(30); persist() }
        searchJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { searchMusicBatch(source, type, pages, exhausted) { id, p -> MusicCatalogSearch.search(id, type, term, p) } }
                ensureActive()
                if (ticket == searchRevision) {
                    val previousCount = if (append) results.size + entries.size else 0
                    results = ((if (append) results else emptyList()) + result.tracks).distinctBy { it.key }
                    entries = ((if (append) entries else emptyList()) + result.entries).distinctBy { it.key }
                    sourcePages = result.nextPages; exhaustedSources = result.exhausted
                    searchHasMore = (if (source == "all") type.sources() else listOf(source)).any { it !in exhaustedSources }
                    searchWarning = result.failed.takeIf { it.isNotEmpty() }?.joinToString("、") { MUSIC_SEARCH_SOURCES[it].orEmpty() }?.let { "$it 暂未返回结果；点击重试搜索继续加载" }
                    total = results.size + entries.size
                    // 触底自动分页不能在服务端重复页/空页时持续请求；保留显式重试，不假报加载完毕。
                    if (append && total == previousCount && searchHasMore && searchWarning == null) {
                        searchWarning = "本页未返回新结果，自动加载已暂停，可点击重试搜索"
                    }
                    page = next; resultQuery = term; resultPlatform = source; resultType = type
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (ticket == searchRevision) error = "${MUSIC_SEARCH_SOURCES[source]}${type.label}搜索失败，请检查网络、平台服务或登录限制后重试" }
            finally { if (ticket == searchRevision) searching = false }
        }
    }
    fun retrySearch() = search(more = page > 0 && searchHasMore)
    fun selectPlatform(value: String) {
        if (value == platform || (value != "all" && value !in searchType.sources())) return
        platformManuallySelected = true
        platform = value; resetSearch(); closeCatalog(); searchSuggestions = emptyList()
        if (query.isNotBlank()) search() else loadHotSearches()
    }
    fun selectSearchType(value: MusicSearchType) {
        if (searchType == value) return
        searchType = value
        if (platform != "all" && platform !in value.sources()) {
            val preferred = defaultSearchPlatform()
            platform = if (preferred == "all" || preferred in value.sources()) preferred else "wy"
        }
        resetSearch(); closeCatalog(); search()
    }
    fun selectTab(value: String) {
        if (tab == value) return
        resetSearch(); closeCatalog()
        tab = value; error = null
        if (value == "搜索") {
            if (query.isNotBlank()) search() else loadHotSearches()
        }
        if (value == "发现" && discoverPlaylists.isEmpty()) loadDiscoverPlaylists(false)
        if (value == "排行榜") loadChartsForPlatform(chartPlatform)
    }

    fun selectChartPlatform(source: String) {
        if (source !in MUSIC_DISCOVERY_PLATFORMS) return
        if (chartPlatform == source && chartCatalog.isNotEmpty()) return
        chartPlatform = source
        selectedChart = null
        loadChartsForPlatform(source)
    }

    fun loadChartsForPlatform(source: String = chartPlatform, refresh: Boolean = false) {
        chartJob?.cancel()
        chartsLoading = true; error = null
        val target = source.takeIf { it in MUSIC_DISCOVERY_PLATFORMS } ?: "wy"
        chartPlatform = target
        chartJob = scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { MusicDiscoveryApi.charts(target, refresh) }
                if (chartPlatform == target) {
                    chartCatalog = list
                    val pick = selectedChart?.takeIf { it.source == target } ?: list.firstOrNull()
                    if (pick != null) openChart(pick)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (chartPlatform == target) error = "排行榜列表加载失败，请重试" }
            finally { if (chartPlatform == target) chartsLoading = false }
        }
    }

    fun openChart(chart: MusicChartInfo, more: Boolean = false) {
        if (more && (searching || !chartHasMore)) return
        searchJob?.cancel(); val ticket = ++searchRevision
        val next = if (more && selectedChart?.key == chart.key) chartPage + 1 else 1
        selectedChart = chart
        if (next == 1) { results = emptyList(); total = 0; chartPage = 0; chartHasMore = false }
        searching = true; error = null
        searchJob = scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { MusicDiscoveryApi.chartTracks(chart.source, chart.id, next, chart.period) }
                ensureActive()
                if (ticket == searchRevision) {
                    val prev = if (next > 1) results else emptyList()
                    results = (prev + data.tracks).distinctBy { it.key }
                    total = data.total.coerceAtLeast(results.size)
                    chartPage = next
                    chartHasMore = data.hasMore && results.size > prev.size
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (ticket == searchRevision) error = "榜单歌曲加载失败，请重试" }
            finally { if (ticket == searchRevision) searching = false }
        }
    }

    fun selectDiscoverPlatform(source: String) {
        if (source !in MUSIC_DISCOVERY_PLATFORMS || discoverPlatform == source) return
        discoverPlatform = source
        discoverCategory = "全部"
        loadDiscoverPlaylists(false)
    }

    fun selectDiscoverCategory(category: String) {
        if (discoverCategory == category) return
        discoverCategory = category
        loadDiscoverPlaylists(false)
    }

    fun selectDiscoverOrder(order: String) {
        val nextOrder = if (order == "new") "new" else "hot"
        if (discoverOrder == nextOrder) return
        discoverOrder = nextOrder
        loadDiscoverPlaylists(false)
    }

    fun loadDiscoverPlaylists(more: Boolean = false) {
        if (more && (discoverLoading || !discoverHasMore)) return
        discoverJob?.cancel()
        val ticket = ++discoverRevision
        val next = if (more) discoverPage + 1 else 1
        val targetSource = discoverPlatform
        val targetCategory = if (targetSource == "wy" && discoverCategory != "全部") discoverCategory else ""
        val targetOrder = discoverOrder
        if (!more) { discoverPlaylists = emptyList(); discoverPage = 0; discoverHasMore = false }
        discoverLoading = true; discoverError = null
        discoverJob = scope.launch {
            try {
                val pageData = withContext(Dispatchers.IO) {
                    MusicDiscoveryApi.discoverPlaylists(targetSource, targetCategory, targetOrder, next)
                }
                ensureActive()
                if (ticket == discoverRevision) {
                    val prev = if (more) discoverPlaylists else emptyList()
                    discoverPlaylists = (prev + pageData.items).distinctBy { it.key }
                    discoverPage = next
                    discoverHasMore = pageData.hasMore && discoverPlaylists.size > prev.size
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (ticket == discoverRevision) discoverError = "发现歌单加载失败，请检查网络后重试" }
            finally { if (ticket == discoverRevision) discoverLoading = false }
        }
    }

    fun searchSameTrackOnPlatform(track: MusicTrack, targetPlatform: String) {
        val term = "${track.title} ${track.artist}".trim().take(200)
        if (term.isBlank()) return
        tab = "搜索"
        searchType = MusicSearchType.SONG
        platformManuallySelected = true
        platform = targetPlatform.takeIf { it in MUSIC_SEARCH_SOURCES } ?: "all"
        query = term
        resetSearch()
        closeCatalog()
        search()
    }

    fun openCatalog(entry: MusicCatalogEntry) {
        closeCatalog(); catalogEntry = entry; loadCatalog()
    }
    fun closeCatalog() {
        catalogJob?.cancel(); catalogRevision++; catalogEntry = null
        catalogTracks = emptyList(); catalogPage = 0; catalogHasMore = false; catalogLoading = false; catalogError = null
    }
    fun loadCatalog(more: Boolean = false) {
        val entry = catalogEntry ?: return
        if (catalogLoading || (more && !catalogHasMore)) return
        val ticket = ++catalogRevision
        val next = if (more) catalogPage + 1 else 1
        catalogLoading = true; catalogError = null
        catalogJob = scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { MusicCatalogSearch.detail(entry, next) }; ensureActive()
                if (ticket == catalogRevision) {
                    val previous = if (more) catalogTracks else emptyList()
                    catalogTracks = (previous + data.tracks).distinctBy { it.key }
                    // 服务端若重复上一页，停止续页以免无限追加和浪费请求。
                    catalogHasMore = data.hasMore && catalogTracks.size > previous.size
                    catalogPage = next
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (ticket == catalogRevision) catalogError = "${entry.type.label}加载失败，请检查网络或平台访问限制" }
            finally { if (ticket == catalogRevision) catalogLoading = false }
        }
    }
    fun loadChart(id: String) {
        searchJob?.cancel(); val ticket = ++searchRevision; searching = true; results = emptyList(); error = null
        searchJob = scope.launch {
            try { val tracks = withContext(Dispatchers.IO) { MusicCatalogApi.charts(id) }; ensureActive()
                if (ticket == searchRevision) { results = tracks.distinctBy { it.key }; total = results.size; page = 0 }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (ticket == searchRevision) error = "歌单加载失败，请重试" }
            finally { if (ticket == searchRevision) searching = false }
        }
    }

    private suspend fun sourceTransaction(action: suspend () -> MusicSourceLibrary) {
        check(canEdit && !importing) { "音乐资料尚未就绪或正在保存" }
        importing = true; error = null; notice = null
        try {
            val next = action()
            writes.withLock {
                committingSource = true
                val snapshot = next.writeTo(librarySnapshot())
                // 先持久化再切换内存；下载、校验或保存失败均保留原音源。
                commitMusicSourceChange(persist = { withContext(Dispatchers.IO) { store.write(snapshot) } }) {
                    sourceLibrary = next; sourceRevision++
                    sources.invalidate()
                    previousLists = null; canUndoListImport = false
                }
            }
        } finally { importing = false; committingSource = false }
    }
    private suspend fun downloadedSource(url: String): Pair<String, String> {
        val parsed = try { url.trim().toHttpUrl() } catch (_: IllegalArgumentException) { throw MusicSourceException(MusicSourceFailure.INPUT) }
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) throw MusicSourceException(MusicSourceFailure.INPUT)
        val content = try { withContext(Dispatchers.IO) { MusicHttp.bytes(Request.Builder().url(parsed).build(), 512 * 1024).toString(Charsets.UTF_8) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { throw MusicSourceException(MusicSourceFailure.DOWNLOAD) }
        return content to parsed.toString()
    }
    suspend fun importSource(content: String, replaceId: String? = null) = sourceTransaction {
        installSource(content, "", replaceId)
    }
    suspend fun importSourceUrl(url: String, replaceId: String? = null) = sourceTransaction {
        val (content, normalized) = downloadedSource(url)
        installSource(content, normalized, replaceId)
    }
    private suspend fun installSource(content: String, url: String, replaceId: String?): MusicSourceLibrary {
        val previous = if (replaceId != null) sourceLibrary.items.firstOrNull { it.id == replaceId }
            ?: error("音源已不存在") else sourceLibrary.items.firstOrNull { (url.isNotEmpty() && it.url == url) || it.script == content }
        if (url.isNotBlank() && sourceLibrary.items.any { it.url == url && it.id != previous?.id }) {
            throw MusicSourceException(MusicSourceFailure.DUPLICATE)
        }
        if (previous == null && sourceLibrary.items.size >= 20) throw MusicSourceException(MusicSourceFailure.LIMIT)
        if (content.toByteArray(Charsets.UTF_8).size > 512 * 1024 || content.isBlank()) throw MusicSourceException(MusicSourceFailure.INPUT)
        val capabilities = sources.execute(content).optJSONObject("sources") ?: throw MusicSourceException(MusicSourceFailure.CAPABILITIES)
        if (capabilities.keys().asSequence().none { it in MUSIC_PLATFORMS }) throw MusicSourceException(MusicSourceFailure.CAPABILITIES)
        val item = MusicSource.create(content, capabilities, url.ifBlank { previous?.url.orEmpty() }, previous)
        val items = if (previous == null) sourceLibrary.items + item else sourceLibrary.items.map { if (it.id == previous.id) item else it }
        return MusicSourceLibrary(items, if (previous == null && sourceLibrary.activeId.isBlank()) item.id else sourceLibrary.activeId)
    }
    suspend fun updateSource(id: String) {
        val item = sourceLibrary.items.firstOrNull { it.id == id } ?: error("音源已不存在")
        check(item.url.isNotBlank()) { "本地音源请选择脚本文件更新" }
        importSourceUrl(item.url, id)
    }
    suspend fun selectSource(id: String) = sourceTransaction {
        require(id.isEmpty() || sourceLibrary.items.any { it.id == id })
        sourceLibrary.copy(activeId = id)
    }
    suspend fun removeSource(id: String) = sourceTransaction {
        sourceLibrary.copy(items = sourceLibrary.items.filterNot { it.id == id },
            activeId = sourceLibrary.activeId.takeUnless { it == id }.orEmpty())
    }

    /** 补全 LX v1/v2 双规范 musicInfo 字段，确保旧曲库记录与新搜索结果都能被各类自定义脚本稳定解析。 */
    private fun buildLxMusicInfo(track: MusicTrack): JSONObject {
        val info = runCatching { JSONObject(track.info) }.getOrDefault(JSONObject())
        val songmid = info.optString("songmid").ifBlank { track.id }
        val interval = info.optString("interval").ifBlank {
            if (track.duration > 0) "%02d:%02d".format(java.util.Locale.ROOT, track.duration.toInt() / 60, track.duration.toInt() % 60) else ""
        }
        info.put("id", track.id)
            .put("songmid", songmid)
            .put("name", track.title)
            .put("singer", track.artist)
            .put("albumName", track.album)
            .put("source", track.source)
            .put("interval", interval)
            .put("img", track.cover)
        if (track.source == "kg" && info.optString("hash").isBlank()) {
            info.put("hash", track.id)
        }
        val meta = info.optJSONObject("meta") ?: JSONObject()
        if (!meta.has("songId")) meta.put("songId", info.opt("songId") ?: songmid)
        if (!meta.has("albumName")) meta.put("albumName", track.album)
        if (!meta.has("picUrl")) meta.put("picUrl", track.cover)
        if (track.source == "kg" && !meta.has("hash")) meta.put("hash", info.optString("hash", track.id))
        info.optString("copyrightId").takeIf { it.isNotBlank() }?.let { if (!meta.has("copyrightId")) meta.put("copyrightId", it) }
        info.optString("strMediaMid").takeIf { it.isNotBlank() }?.let { if (!meta.has("strMediaMid")) meta.put("strMediaMid", it) }
        info.put("meta", meta)
        return info
    }

    /** 使用当前启用音源探测一个受支持平台的公开歌曲，验证音源实际可解析，结果完全脱敏。 */
    suspend fun testActiveSource(): String {
        ready.await()
        check(sourceEnabled && script.isNotEmpty()) { "请先导入并启用 LX 音源" }
        val probes = listOf(
            MusicTrack("0039MnYb0qxYhV", "tx", "晴天", "周杰伦", "叶惠美", duration = 269.0, info = """{"songmid":"0039MnYb0qxYhV"}"""),
            MusicTrack("1901371647", "wy", "孤勇者", "陈奕迅", "孤勇者", duration = 256.0, info = """{"songmid":"1901371647"}"""),
            MusicTrack("202070671", "kw", "孤勇者", "陈奕迅", "孤勇者", duration = 256.0, info = """{"songmid":"202070671"}"""),
        )
        val caps = sourceCapabilities
        val target = probes.firstOrNull { p ->
            val obj = caps.optJSONObject(p.source) ?: return@firstOrNull false
            val acts = obj.optJSONArray("actions") ?: return@firstOrNull false
            (0 until acts.length()).any { acts.optString(it) == "musicUrl" }
        } ?: error("当前音源未声明支持的测试平台")
        val qualities = caps.getJSONObject(target.source).optJSONArray("qualitys") ?: JSONArray()
        val preferred = text("player.quality", "320k")
        val quality = (0 until qualities.length()).map { qualities.optString(it) }
            .let { list -> list.firstOrNull { it == preferred } ?: list.firstOrNull { it == "320k" } ?: list.firstOrNull { it == "128k" } ?: list.firstOrNull() }
            ?: error("音源未声明可用音质")
        val resolved = resolve(target, quality)
        require(resolved.startsWith("http://") || resolved.startsWith("https://")) { "音源未返回有效播放地址" }
        return "测试通过：已成功解析 ${MUSIC_PLATFORMS[target.source]} $quality 播放地址"
    }

    suspend fun resolve(track: MusicTrack, requestedQuality: String? = null): String {
        ready.await()
        val quality = requestedQuality ?: text("player.quality", "320k")
        if (track.localUri.isNotBlank()) return track.localUri
        check(sourceEnabled && script.isNotEmpty()) { "请先导入并启用 LX 音源" }
        val source = sourceCapabilities.optJSONObject(track.source) ?: error("音源不支持该平台")
        val actions = source.optJSONArray("actions") ?: JSONArray()
        check((0 until actions.length()).any { actions.optString(it) == "musicUrl" }) { "音源未提供播放地址能力" }
        val qualitys = source.optJSONArray("qualitys") ?: JSONArray()
        check((0 until qualitys.length()).any { qualitys.optString(it) == quality }) { "音源不支持所选音质 $quality，请在设置中选择" }
        val ticket = sourceRevision
        val musicInfo = buildLxMusicInfo(track)
        val result = sources.execute(script, JSONObject().put("action", "musicUrl").put("source", track.source)
            .put("info", JSONObject().put("type", quality).put("musicInfo", musicInfo)))
        check(ticket == sourceRevision && sourceEnabled) { "音源已切换或禁用，请重新播放" }
        val rawValue = result.optString("value").trim()
        require(rawValue.isNotEmpty()) { "音源未返回有效播放地址" }
        val url = rawValue.toHttpUrl()
        require(url.username.isEmpty() && url.password.isEmpty())
        return url.toString()
    }
    suspend fun downloadQualities(track: MusicTrack): List<MusicQuality> {
        ready.await()
        check(track.localUri.isBlank()) { "本地文件已经保存在设备上" }
        check(sourceEnabled) { "请先导入并启用 LX 音源" }
        val capabilities = sourceCapabilities
        val ticket = sourceRevision
        val sizes = musicQualityBytes(JSONObject(track.info)).toMutableMap()
        if (track.source == "wy") {
            val response = withContext(Dispatchers.IO) { JSONObject(MusicHttp.text(
                "https://music.163.com/api/song/music/detail/get?songId=${java.net.URLEncoder.encode(track.id, "UTF-8")}")) }
            check(response.optInt("code") == 200) { "歌曲音质资料读取失败，请重试" }
            sizes.putAll(musicQualityBytes(response.optJSONObject("data") ?: JSONObject()))
        }
        if (track.source == "kg") {
            val payload = JSONObject().put("behavior", "play").put("clientver", "20049").put("area_code", "1").put("quality", "128")
                .put("resource", JSONArray().put(JSONObject().put("id", 0).put("type", "audio").put("hash", JSONObject(track.info).optString("hash", track.id))))
                .put("qualities", JSONArray(listOf("128", "320", "flac", "high", "dolby", "viper_atmos", "viper_clear")))
            val response = withContext(Dispatchers.IO) { MusicCatalogApi.postJson("https://gateway.kugou.com/goodsmstore/v1/get_res_privilege?appid=1005&clientver=20049&clienttime=${System.currentTimeMillis()}&mid=NeZha", payload) }
            check(response.optInt("error_code", -1) == 0) { "酷狗音质资料读取失败" }
            val goods = response.optJSONArray("data")?.optJSONObject(0)?.optJSONArray("relate_goods") ?: JSONArray()
            for (i in 0 until goods.length()) goods.optJSONObject(i)?.let { item ->
                val type = mapOf("128" to "128k", "320" to "320k", "flac" to "flac", "high" to "hires", "viper_atmos" to "atmos", "viper_clear" to "master")[item.optString("quality")]
                val size = item.optJSONObject("info")?.optLong("filesize") ?: 0L
                if (type != null && size > 0) sizes[type] = size
            }
        }
        check(ticket == sourceRevision) { "音源已切换，请重新选择音质" }
        return musicDownloadQualities(capabilities, track.source, sizes).also { check(it.isNotEmpty()) { "当前音源未提供该平台的下载音质" } }
    }
    fun requests(tracks: List<MusicTrack>) = tracks.take(2000).map { track -> PlayerMediaRequest(UUID.randomUUID().toString(),
        track.localUri.ifBlank { "music://${track.source}/${track.id}" }, track.title, source = PlayerMediaSource.MUSIC,
        artist = track.artist, persistPlaybackHistory = false, originalSource = track.json().toString(), originalSourceType = "music-track") }
    fun played(track: MusicTrack) {
        scope.launch {
            ready.await()
            writes.withLock { } // 等待列表事务提交，不能在导入时丢失刚播放的历史。
            if (!allowEdit()) return@launch
            history = (listOf(track) + history.filterNot { it.key == track.key }).take(500)
            persist()
        }
    }
    fun localTrack(track: MusicTrack?): MusicTrack? = track?.let { localDetails[it.localUri]?.track ?: it }

    fun relatedOnlineTrack(track: MusicTrack): MusicTrack? {
        if (track.localUri.isBlank()) return track
        val saved = localMatches.optJSONObject(track.localUri)
        if (saved?.optBoolean("disabled") == true) return null
        return saved?.optJSONObject("track")?.let(MusicTrack::fromJson)
            ?: localDetails[track.localUri]?.online
            ?: JSONObject(track.info).optJSONObject("downloadTrack")?.let(MusicTrack::fromJson)
    }

    /** 列表投影只消费已保存的用户选择；不能抢占当前播放歌曲的资料协程。 */
    fun localLibraryTrack(track: MusicTrack, downloaded: MusicTrack? = null): MusicTrack {
        val saved = localMatches.optJSONObject(track.localUri)
        if (saved?.optBoolean("disabled") == true) return track
        val chosen = saved?.optJSONObject("track")?.let(MusicTrack::fromJson)
        return when {
            chosen != null && chosen.key != downloaded?.key -> mergeLocalMusic(track, chosen)
            downloaded != null -> projectDownloadedMusic(track, downloaded)
            else -> track
        }
    }

    fun openLocal(uri: String, name: String) {
        val track = MusicTrack(uri, "local", name.substringBeforeLast('.', name), localUri = uri)
        val session = PlayerSession.getInstance(context)
        session.playMusic(requests(listOf(track)), repeat = session.music.value.repeat, volume = session.music.value.volume)
        tab = "本地音乐"
    }

    suspend fun loadLocalDetails(track: MusicTrack, refresh: Boolean = false): MusicLocalDetails = withContext(Dispatchers.Main.immediate) {
        ready.await()
        if (!track.localUri.startsWith("file:") && !track.localUri.startsWith("content:")) return@withContext MusicLocalDetails(track)
        if (!refresh) localDetails[track.localUri]?.takeUnless { it.loading }?.let { return@withContext it }
        if (!refresh && localJobUri == track.localUri && localJob?.isActive == true) return@withContext localJob!!.await()
        localJob?.cancelAndJoin()
        localJobUri = track.localUri
        localDetails[track.localUri] = MusicLocalDetails(track, loading = true, message = "正在读取本地资料…")
        val job = scope.async {
            try {
                val local = readLocalMusic(context, track)
                ensureActive()
                localDetails[track.localUri] = local.copy(loading = true, message = "正在匹配歌曲资料…")
                val saved = localMatches.optJSONObject(track.localUri)
                val disabled = saved?.optBoolean("disabled") == true
                var online = if (disabled) null else saved?.optJSONObject("track")?.let(MusicTrack::fromJson) ?: local.online
                var message = local.message
                val cachedLyrics = saved?.optString("lyrics").orEmpty() to saved?.optString("translation").orEmpty()
                if (online == null && !disabled && flag("local.autoMatch") && (local.track.cover.isBlank() || local.lyrics.first.isBlank())) {
                    val term = "${local.track.title} ${local.track.artist}".trim().take(200)
                    try {
                        val candidates = withContext(Dispatchers.IO) { MusicCatalogApi.search(text("local.platform", "wy"), term, 1).tracks }
                        online = matchLocalMusic(local.track, candidates)
                        message = if (online == null) "未找到唯一匹配，可手动选择在线歌曲" else "已自动匹配在线资料"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { message = "在线匹配失败，可重试；本地播放不受影响" }
                }
                var lyrics = local.lyrics
                if (lyrics.first.isBlank() && !disabled && cachedLyrics.first.isNotBlank()) lyrics = cachedLyrics
                if (online != null && lyrics.first.isBlank()) {
                    val selectedOnline = online
                    try { lyrics = withContext(Dispatchers.IO) { MusicCatalogApi.lyric(selectedOnline) } }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { message = "已关联歌曲，在线歌词获取失败，可重试" }
                }
                ensureActive()
                val result = local.copy(track = online?.let {
                    if (it == local.online) projectDownloadedMusic(local.track, it) else mergeLocalMusic(local.track, it)
                } ?: local.track,
                    lyrics = lyrics, online = online, message = message.ifBlank {
                        if (disabled) "仅使用本地资料" else if (online != null) "已关联在线歌曲" else "使用本地资料"
                    })
                localDetails[track.localUri] = result
                while (localDetails.size > 100) localDetails.keys.firstOrNull { it != track.localUri }?.let(localDetails::remove)
                if (online != null && canEdit) saveLocalMatch(track.localUri, online, lyrics)
                result
            } catch (cancelled: CancellationException) {
                localDetails.remove(track.localUri)
                throw cancelled
            } catch (_: Exception) {
                MusicLocalDetails(track, message = "本地资料读取失败，请检查文件授权；可重试").also { localDetails[track.localUri] = it }
            }
        }
        localJob = job
        job.await()
    }

    private fun saveLocalMatch(uri: String, online: MusicTrack?, lyrics: Pair<String, String> = "" to "") {
        // 缓存有界且与曲库一同加密；超大歌词不截断，只跳过持久缓存。
        val record = JSONObject().put("disabled", online == null).put("updated", System.currentTimeMillis())
        online?.let { record.put("track", it.json()) }
        if ((lyrics.first + lyrics.second).toByteArray().size <= 64 * 1024) record.put("lyrics", lyrics.first).put("translation", lyrics.second)
        localMatches.put(uri, record)
        localMatchRevision++
        while (localMatches.length() > 32) localMatches.keys().asSequence().minByOrNull { localMatches.getJSONObject(it).optLong("updated") }?.let(localMatches::remove)
        persist()
    }

    suspend fun matchLocal(track: MusicTrack, online: MusicTrack?) {
        ready.await()
        check(canEdit) { "音乐资料尚未就绪" }
        localJob?.cancelAndJoin()
        saveLocalMatch(track.localUri, online)
        val result = loadLocalDetails(track, refresh = true)
        PlayerSession.getInstance(context).updateLocalMusicDetails(track.localUri, result.track)
    }

    suspend fun lyrics(track: MusicTrack): Pair<String, String> = if (track.localUri.isNotBlank())
        (withContext(Dispatchers.Main.immediate) { localDetails[track.localUri]?.lyrics?.takeIf { it.first.isNotBlank() } }
            ?: loadLocalDetails(track).lyrics) else withContext(Dispatchers.IO) { MusicCatalogApi.lyric(track) }

    suspend fun lyricsFull(track: MusicTrack): MusicLyrics = if (track.localUri.isNotBlank()) {
        val pair = lyrics(track)
        MusicLyrics(pair.first, pair.second)
    } else withContext(Dispatchers.IO) { MusicCatalogApi.downloadLyrics(track) }

    suspend fun download(track: MusicTrack, lyricOnly: Boolean = false, requestedQuality: String? = null) {
        ready.await()
        val manager = BrowserDownloadManager.getInstance(context)
        val capturedSettings = JSONObject(settings.toString())
        val destination = com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore.getInstance(context).musicDestination()
        val name = musicDownloadBaseName(track, capturedSettings.optString("download.name", "title-artist"))
        if (lyricOnly) {
            val lyrics = if (track.localUri.isNotBlank()) lyrics(track).let { MusicLyrics(it.first, it.second) }
                else withContext(Dispatchers.IO) { MusicCatalogApi.downloadLyrics(track) }
            val text = mergeMusicLyrics(lyrics, capturedSettings.optBoolean("lyric.translation", true), capturedSettings.optBoolean("download.romanized", false))
            check(text.isNotBlank()) { "暂无可下载歌词" }
            manager.startInlineDownload("kiyori.music", "music-lyric", "$name.lrc", "application/x-subrip", text.toByteArray(), destinationPolicy = destination)
            notice = "歌词已加入下载任务"
            return
        }
        check(track.source != "local") { "本地文件已经保存在设备上" }
        val quality = requestedQuality ?: capturedSettings.optString("download.quality", capturedSettings.optString("player.quality", "320k"))
        val url = resolve(track, quality)
        val extension = Uri.parse(url).lastPathSegment?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in setOf("mp3", "flac", "m4a", "aac", "ogg", "wav", "opus") }
        // 未知容器交给下载器响应 MIME 确认，不按用户选择的音质伪造扩展名。
        val options = MusicDownloadOptions.capture(track, capturedSettings, quality)
        manager.startHttpDownload("kiyori.music", url, name + (extension?.let { ".$it" } ?: ".audio"), null, emptyMap(),
            destination, options.json().toString())
        notice = "音乐已加入下载任务"
    }
    fun sleep(minutes: Int) {
        sleepJob?.cancel(); sleepDeadline = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0
        if (minutes > 0) sleepJob = scope.launch { delay(minutes * 60_000L)
            val session = PlayerSession.getInstance(context)
            session.pauseMusic()
            sleepDeadline = 0
        }
    }
    private fun tracks(array: JSONArray?): List<MusicTrack> = if (array == null) emptyList() else List(array.length()) { MusicTrack.fromJson(array.getJSONObject(it)) }
    companion object {
        @Volatile private var instance: MusicWorkspace? = null
        fun getInstance(context: Context): MusicWorkspace = instance ?: synchronized(this) { instance ?: MusicWorkspace(context.applicationContext).also { instance = it } }
        fun track(request: PlayerMediaRequest?): MusicTrack? = if (request?.originalSourceType == "music-track") runCatching { MusicTrack.fromJson(JSONObject(request.originalSource)) }.getOrNull() else null
    }
}
