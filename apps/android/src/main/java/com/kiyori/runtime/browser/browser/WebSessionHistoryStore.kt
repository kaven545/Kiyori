package com.kiyori.runtime.browser.browser

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmark
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkCollection
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkFolder
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionSearchRecord
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.applyWebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.removeWebSessionHistoryEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.resolveWebSessionHistoryMediaOrigin
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.updateWebSessionHistoryTitle
import com.kiyori.capability.browser.presentation.KiyoriBrowserSearchSource
import com.kiyori.platform.logging.KiyoriLogger
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.webSessionHistoryDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "web_session_browser_store")

internal sealed interface BookmarkReadState {
    val collection: WebSessionBookmarkCollection? get() = null
    data object Loading : BookmarkReadState
    data object Unreadable : BookmarkReadState
    data class Ready(override val collection: WebSessionBookmarkCollection) : BookmarkReadState
}

internal class WebSessionHistoryStore private constructor(private val context: Context) {

    companion object {
        private val KEY_BOOKMARKS = stringPreferencesKey("bookmarks_json")
        private val KEY_BOOKMARK_FOLDERS = stringPreferencesKey("bookmark_folders_json")
        private val KEY_HISTORY = stringPreferencesKey("history_json")
        private val KEY_SEARCH_ENGINE = stringPreferencesKey("search_engine")
        private val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history_json")
        private const val MAX_HISTORY_ENTRIES = 500
        private const val MAX_SEARCH_HISTORY_ENTRIES = 12

        @Volatile private var instance: WebSessionHistoryStore? = null

        fun getInstance(context: Context): WebSessionHistoryStore {
            return instance ?: synchronized(this) {
                instance ?: WebSessionHistoryStore(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // 磁盘错误由订阅者显示，不能用空 Preferences 代替。写入只经过 DataStore.edit。
    private val snapshots: Flow<Preferences?> =
        context.webSessionHistoryDataStore.data.map<Preferences, Preferences?> { it }.catch { error ->
            if (error !is IOException) throw error
            KiyoriLogger.w("BrowserLibrary", "读取存储失败 type=${error.javaClass.simpleName}")
            emit(null)
        }

    // 两个 JSON 字段来自同一次 Preferences 提交，避免界面组合新目录与旧书签。
    val bookmarkStateFlow: Flow<BookmarkReadState> =
        snapshots
            .map { prefs -> prefs?.let { it[KEY_BOOKMARK_FOLDERS] to it[KEY_BOOKMARKS] } }
            .distinctUntilChanged()
            .map { snapshot ->
                val (folders, bookmarks) = snapshot ?: return@map BookmarkReadState.Unreadable
                readLibraryView("bookmarks") {
                    val current = decodeBookmarkCollection(folders, bookmarks, sorted = true)
                    // 目录统计随同快照在后台构建，打开抽屉不再同步遍历每一个子树。
                    current.totals
                    BookmarkReadState.Ready(current)
                } ?: BookmarkReadState.Unreadable
            }.flowOn(Dispatchers.Default)

    val bookmarksFlow: Flow<List<WebSessionBookmark>> =
        bookmarkStateFlow.map { it.collection?.bookmarks.orEmpty() }.distinctUntilChanged()

    val bookmarkFoldersFlow: Flow<List<WebSessionBookmarkFolder>> =
        bookmarkStateFlow.map { it.collection?.folders.orEmpty() }.distinctUntilChanged()

    // null 快照表示存储读取失败。非空快照内缺少键才是首次使用。
    private data class StoredRows(val json: String?)

    private fun <T> observeRows(
        key: Preferences.Key<String>,
        section: String,
        decode: (String?) -> List<T>,
    ): Flow<List<T>?> =
        snapshots.map { prefs -> prefs?.let { StoredRows(it[key]) } }.distinctUntilChanged().map { rows ->
            rows?.let { readLibraryView(section) { decode(it.json) } }
        }.flowOn(Dispatchers.Default)

    val historySnapshotFlow: Flow<List<WebSessionHistoryEntry>?> =
        observeRows(KEY_HISTORY, "history") { raw -> decodeHistory(raw).sortedByDescending { it.visitedAt } }

    val historyFlow: Flow<List<WebSessionHistoryEntry>> = historySnapshotFlow.map { it.orEmpty() }

    val searchEngineFlow: Flow<WebSessionSearchEngine> =
        snapshots.map { it?.get(KEY_SEARCH_ENGINE) }.distinctUntilChanged().map {
            WebSessionSearchEngine.fromId(it)
        }

    val searchSnapshotFlow: Flow<List<WebSessionSearchRecord>?> =
        observeRows(KEY_SEARCH_HISTORY, "search") { raw ->
            decodeSearchHistory(raw).sortedByDescending { it.createdAt }
        }

    val searchHistoryFlow: Flow<List<WebSessionSearchRecord>> = searchSnapshotFlow.map { it.orEmpty() }

    suspend fun recordVisit(url: String, title: String, isReload: Boolean) {
        val normalizedUrl = normalizeUrl(url) ?: return
        if (isReload) {
            updateTitle(normalizedUrl, title)
            return
        }

        context.webSessionHistoryDataStore.edit { preferences ->
            val current = readLibraryView("history") { decodeHistory(preferences[KEY_HISTORY]) } ?: return@edit
            val now = System.currentTimeMillis()
            val previous = current.firstOrNull {
                it.category == WebSessionHistoryCategory.WEB && it.url == normalizedUrl
            }
            val normalizedTitle = title.trim().takeUnless { it.isEmpty() || it == normalizedUrl }
                ?: previous?.title?.takeIf { it.isNotBlank() } ?: normalizedUrl
            val updated = buildList {
                add(
                    WebSessionHistoryEntry(
                        url = normalizedUrl,
                        title = normalizedTitle,
                        visitedAt = BrowserRecordOrder.visitTime(now, previous?.visitedAt),
                        category = WebSessionHistoryCategory.WEB,
                    )
                )
                addAll(
                    current.filterNot { entry ->
                        entry.category == WebSessionHistoryCategory.WEB &&
                            entry.url == normalizedUrl
                    }
                )
            }
            preferences[KEY_HISTORY] = json.encodeToString(updated.take(MAX_HISTORY_ENTRIES))
        }
    }

    suspend fun recordMediaPlayback(
        uri: String,
        title: String,
        sourcePageUrl: String,
    ) {
        val normalizedUri = normalizeHistoryTarget(uri) ?: return
        val normalizedSourcePageUrl =
            normalizeUrl(sourcePageUrl).orEmpty()
        context.webSessionHistoryDataStore.edit { preferences ->
            val current = readLibraryView("history") { decodeHistory(preferences[KEY_HISTORY]) } ?: return@edit
            val now = System.currentTimeMillis()
            val mediaOrigin = resolveWebSessionHistoryMediaOrigin(normalizedUri)
            val updated = buildList {
                add(
                    WebSessionHistoryEntry(
                        url = normalizedUri,
                        title = normalizeTitle(title, normalizedUri),
                        visitedAt = BrowserRecordOrder.visitTime(now, current.firstOrNull {
                            it.category == WebSessionHistoryCategory.VIDEO && it.url == normalizedUri
                        }?.visitedAt),
                        category = WebSessionHistoryCategory.VIDEO,
                        mediaOrigin = mediaOrigin,
                        sourcePageUrl = normalizedSourcePageUrl,
                    )
                )
                addAll(
                    current.filterNot { entry ->
                        entry.url == normalizedUri &&
                            (
                                entry.category == WebSessionHistoryCategory.WEB ||
                                    entry.category == WebSessionHistoryCategory.VIDEO
                            )
                    }
                )
            }
            preferences[KEY_HISTORY] = json.encodeToString(updated.take(MAX_HISTORY_ENTRIES))
        }
    }

    suspend fun updateTitle(url: String, title: String) {
        val normalizedUrl = normalizeUrl(url) ?: return
        val normalizedTitle = title.trim().takeIf { it.isNotEmpty() && it != normalizedUrl } ?: return
        context.webSessionHistoryDataStore.edit { preferences ->
            val current = readLibraryView("history") { decodeHistory(preferences[KEY_HISTORY]) } ?: return@edit
            val updated = updateWebSessionHistoryTitle(current, normalizedUrl, normalizedTitle)
            if (updated !== current) preferences[KEY_HISTORY] = json.encodeToString(updated)
        }
    }

    suspend fun applyBookmarkMutation(mutation: WebSessionBookmarkMutation) {
        // 已确认的书签操作属于应用级存储。关闭抽屉可以取消界面，底层事务继续提交。
        withContext(NonCancellable) {
            context.webSessionHistoryDataStore.edit { preferences ->
                val current = decodeBookmarkCollection(
                    preferences[KEY_BOOKMARK_FOLDERS], preferences[KEY_BOOKMARKS],
                )
                val updated = current.applyStoredBookmarkMutation(mutation, System.currentTimeMillis())
                if (mutation is WebSessionBookmarkMutation.SaveBookmark ||
                    mutation is WebSessionBookmarkMutation.UpdateBookmark
                ) {
                    // 保存策略以原对象表示无效 URL、目标或文件夹；把拒绝交还给仍持有草稿的弹窗。
                    check(updated !== current) { "Bookmark editor target is no longer valid" }
                }
                if (updated === current) return@edit
                check(updated.validStructure()) { "书签目录或记录身份无效" }
                if (current.folders != updated.folders) {
                    preferences[KEY_BOOKMARK_FOLDERS] = json.encodeToString(updated.folders)
                }
                if (current.bookmarks != updated.bookmarks) {
                    preferences[KEY_BOOKMARKS] = json.encodeToString(updated.bookmarks)
                }
            }
        }
    }

    suspend fun deleteHistoryEntries(entryKeys: Set<WebSessionHistoryEntryKey>) {
        removeHistorySnapshot(entryKeys)
    }

    suspend fun removeHistorySnapshot(entryKeys: Set<WebSessionHistoryEntryKey>): Int {
        if (entryKeys.isEmpty()) return 0
        val selected = entryKeys.toSet()
        return withContext(NonCancellable) {
            var removed = 0
            context.webSessionHistoryDataStore.edit { preferences ->
                val current = decodeHistory(preferences[KEY_HISTORY])
                val updated = removeWebSessionHistoryEntries(current, selected)
                removed = current.size - updated.size
                if (removed > 0) preferences[KEY_HISTORY] = json.encodeToString(updated)
            }
            removed
        }
    }

    suspend fun setSearchEngine(engine: WebSessionSearchEngine) {
        context.webSessionHistoryDataStore.edit { preferences ->
            preferences[KEY_SEARCH_ENGINE] = engine.id
        }
    }

    suspend fun addSearchHistory(
        query: String,
        targetUrl: String,
        engineId: String,
        source: KiyoriBrowserSearchSource,
    ) {
        val normalizedQuery = query.trim()
        val normalizedTargetUrl = targetUrl.trim()
        val normalizedEngineId = engineId.trim()
        if (
            normalizedQuery.isBlank() ||
                normalizedTargetUrl.isBlank() ||
                normalizedEngineId.isBlank()
        ) {
            return
        }

        context.webSessionHistoryDataStore.edit { preferences ->
            val current = decodeSearchHistory(preferences[KEY_SEARCH_HISTORY])
            val now = System.currentTimeMillis()
            val recordId = BrowserRecordOrder.unusedId(now, current.mapTo(hashSetOf()) { it.id })
            val updated = buildList {
                add(
                    WebSessionSearchRecord(
                        id = recordId,
                        query = normalizedQuery,
                        targetUrl = normalizedTargetUrl,
                        createdAt = now,
                        engineId = normalizedEngineId,
                        source = source,
                    )
                )
                addAll(
                    current.filterNot {
                        it.query == normalizedQuery || it.targetUrl == normalizedTargetUrl
                    }
                )
            }
            preferences[KEY_SEARCH_HISTORY] = json.encodeToString(
                updated.take(MAX_SEARCH_HISTORY_ENTRIES)
            )
        }
    }

    suspend fun deleteSearchHistory(records: Set<WebSessionSearchRecord>) {
        removeSearchSnapshot(records)
    }

    suspend fun removeSearchSnapshot(records: Set<WebSessionSearchRecord>): Int {
        if (records.isEmpty()) return 0
        val frozen = records.toSet()
        var removed = 0
        // 旧记录可能共用毫秒 ID。使用整条快照比较，避免删除刷新后同一查询的新记录。
        withContext(NonCancellable) {
            context.webSessionHistoryDataStore.edit { preferences ->
                val current = decodeSearchHistory(preferences[KEY_SEARCH_HISTORY])
                val updated = current.filterNot { it in frozen }
                removed = current.size - updated.size
                if (removed > 0) preferences[KEY_SEARCH_HISTORY] = json.encodeToString(updated)
            }
        }
        return removed
    }

    suspend fun clearSearchHistory() {
        context.webSessionHistoryDataStore.edit { preferences ->
            val raw = preferences[KEY_SEARCH_HISTORY] ?: return@edit
            if (decodeSearchHistory(raw).isNotEmpty()) {
                preferences[KEY_SEARCH_HISTORY] = json.encodeToString(emptyList<WebSessionSearchRecord>())
            }
        }
    }

    private fun decodeHistory(raw: String?): List<WebSessionHistoryEntry> =
        decodeStoredBrowserRows(json, raw)

    private fun decodeSearchHistory(raw: String?): List<WebSessionSearchRecord> =
        decodeStoredBrowserRows(json, raw)

    private fun normalizeUrl(raw: String): String? = BookmarkAddress.normalize(raw.trim(), false)

    private fun normalizeHistoryTarget(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val normalizedWebUrl = normalizeUrl(trimmed)
        if (normalizedWebUrl != null) return normalizedWebUrl
        val scheme = trimmed.substringBefore(':').lowercase(Locale.ROOT)
        return trimmed.takeIf { scheme == "content" || scheme == "file" }
    }

    private fun normalizeTitle(title: String, fallbackUrl: String): String {
        val trimmed = title.trim()
        return if (trimmed.isBlank()) fallbackUrl else trimmed
    }
}

internal fun normalizeWebSessionBookmarkUrl(raw: String): String? =
    BookmarkAddress.normalize(raw.trim(), true)

private val BookmarkStoreJson = Json { ignoreUnknownKeys = true }

private val manualBookmarkOrder =
    compareBy<WebSessionBookmark> { it.order }.thenByDescending { it.updatedAt }.thenBy { it.id }

internal fun WebSessionBookmarkCollection.applyStoredBookmarkMutation(
    mutation: WebSessionBookmarkMutation,
    now: Long,
): WebSessionBookmarkCollection {
    val merged = applyWebSessionBookmarkMutation(this, mutation, now)
    if (mutation !is WebSessionBookmarkMutation.ImportArchive || merged.bookmarks == bookmarks) return merged

    // 合并按旧手动序逐条配对。并列项更新标题或图标后，updatedAt 可能让下次导入命中另一条。
    // 用事务前的记录还原相对位置，新项沿用合并计划分配的尾序。只重排回读会换位的同级。
    val previous = bookmarks.associateBy { it.id }
    val positions = mutableMapOf<Long, Long>()
    val groups = merged.bookmarks.filter { it.secret == mutation.secret }.groupBy { it.folderId }
    for (siblings in groups.values) {
        if (siblings.size < 2 || siblings.none { previous[it.id]?.updatedAt != it.updatedAt }) continue
        val expected = siblings.map { previous[it.id] ?: it }.sortedWith(manualBookmarkOrder).map { it.id }
        val actual = siblings.sortedWith(manualBookmarkOrder).map { it.id }
        if (actual != expected) positions.putAll(BrowserRecordOrder.permutation(actual, expected))
    }
    if (positions.isEmpty()) return merged
    return merged.copy(bookmarks = merged.bookmarks.map { row ->
        positions[row.id]?.let { row.copy(order = it) } ?: row
    })
}

/** 缺少键表示尚未保存。已有键的空白、损坏 JSON 或错误类型必须中止事务。 */
internal inline fun <reified T> decodeStoredBrowserRows(json: Json, raw: String?): List<T> =
    if (raw == null) emptyList() else json.decodeFromString<List<T>>(raw)

internal fun decodeBookmarkCollection(
    folders: String?,
    bookmarks: String?,
    sorted: Boolean = false,
): WebSessionBookmarkCollection {
    val folderRows = decodeStoredBrowserRows<WebSessionBookmarkFolder>(BookmarkStoreJson, folders)
    val bookmarkRows = decodeStoredBrowserRows<WebSessionBookmark>(BookmarkStoreJson, bookmarks)
    val collection = WebSessionBookmarkCollection(
        folders = if (!sorted) folderRows else folderRows.sortedWith(
            compareBy<WebSessionBookmarkFolder> { it.order }.thenBy { it.createdAt }.thenBy { it.id },
        ),
        bookmarks = if (!sorted) bookmarkRows else bookmarkRows.sortedWith(manualBookmarkOrder),
    )
    require(collection.validStructure()) { "书签目录结构或记录身份无效" }
    return collection
}

/** 读取失败与真正的空列表分开。只读投影和被动历史回调可报告失败，写事务不能消费替代数据。 */
private inline fun <T> readLibraryView(section: String, action: () -> T): T? =
    try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (invalid: IllegalArgumentException) {
        KiyoriLogger.w("BrowserLibrary", "读取失败 section=$section type=${invalid.javaClass.simpleName}")
        null
    }
