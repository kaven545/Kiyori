package com.kiyori.feature.files.viewmodel

import androidx.compose.runtime.*
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerScrollPosition
import com.kiyori.feature.files.models.FileManagerShortcutScope
import com.kiyori.feature.files.models.fileManagerCategoryMatches
import com.kiyori.feature.files.models.scanFileManagerCategories
import java.nio.file.Paths
import kotlinx.coroutines.*

/** 从文件系统派生的会话快照，不另建数据库或文件操作后端。生命周期归 FileManagerViewModel。 */
class FileManagerCategoryCatalog(
    private val root: String,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val settings: () -> FileManagerSettings,
    private val scan: suspend (String, FileManagerSettings) -> FileManagerCategoryIndex = { path, preferences ->
        scanFileManagerCategories(Paths.get(path), preferences)
    },
) {
    var allIndex by mutableStateOf(FileManagerCategoryIndex(root)); private set
    var category by mutableStateOf(FileManagerCategory.IMAGE); private set
    var shortcut by mutableStateOf<FileManagerShortcutScope?>(null); private set
    val sessionKey get() = shortcut?.let { "shortcut:${it.id}" } ?: category.name
    val label get() = shortcut?.title ?: category.label
    val fileLabel get() = if (shortcut != null) "文件" else category.label
    val baseDirectory get() = shortcut?.baseDirectory.orEmpty()
    private var displaySettings by mutableStateOf(settings())
    private val visibleCategories by derivedStateOf {
        allIndex.byCategory.mapValues { (kind, files) -> kind.visibleFiles(files, displaySettings) }
    }
    fun updateDisplayPolicy(preferences: FileManagerSettings) {
        if (displaySettings.imageMinBytes == preferences.imageMinBytes && displaySettings.documentMinBytes == preferences.documentMinBytes) return
        displaySettings = preferences
        sessions.forEach { (kind, state) ->
            val available = visibleCategories[kind].orEmpty().mapTo(hashSetOf()) { it.name }
            state.selection = state.selection.copy(names = state.selection.names.intersect(available))
        }
    }
    val index by derivedStateOf {
        val scope = shortcut
        if (scope == null) allIndex.copy(files = visibleCategories[category].orEmpty(), directories = emptyList())
        else allIndex.copy(files = allIndex.files.filter { scope.contains(it.name) },
            directories = allIndex.directories.filter { scope.contains(it.name) || it.name in scope.roots })
    }
    val counts by derivedStateOf { visibleCategories.mapValues { it.value.size } }
    fun enter(category: FileManagerCategory) { shortcut = null; this.category = category; showingLocation = false }
    fun enterShortcut(scope: FileManagerShortcutScope) {
        val previous = shortcutScopes.put(scope.id, scope)
        shortcut = scope
        if (previous != scope) shortcutSessions[scope.id] = Session().apply { directory = scope.baseDirectory }
        showingLocation = false
    }
    private class Session {
        var selection by mutableStateOf(Selection())
        var directory by mutableStateOf("")
        var query by mutableStateOf("")
        var filterDraft by mutableStateOf(FileManagerFilterDraft())
        var filter by mutableStateOf(FileManagerFilter())
    }
    private val sessions = FileManagerCategory.entries.associateWith { Session() }
    private val shortcutSessions = mutableMapOf<String, Session>()
    private val shortcutScopes = mutableMapOf<String, FileManagerShortcutScope>()
    private val session get() = shortcut?.let { shortcutSessions.getValue(it.id) } ?: sessions.getValue(category)
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var loaded by mutableStateOf(false); private set
    // 模式和集合一次发布；零选择仍是选择模式，Back 必须退出模式而不是离开图片页。
    private data class Selection(val active: Boolean = false, val names: Set<String> = emptySet())
    private var selection: Selection
        get() = session.selection
        set(value) { session.selection = value }
    val selected: Set<String> get() = selection.names
    val selectionMode: Boolean get() = selection.active
    fun exitSelection() { selection = Selection() }
    var directory: String
        get() = session.directory
        set(value) {
            val base = baseDirectory
            require(base.isEmpty() || value == base || value.startsWith("$base/")) { "不能离开快捷访问目录" }
            session.directory = value
        }
    var query: String
        get() = session.query
        set(value) { session.query = value }
    var showingLocation by mutableStateOf(false)
    val filterDraft get() = session.filterDraft
    val filter get() = session.filter
    val hasFilter: Boolean get() = filter.active
    fun applyFilter(draft: FileManagerFilterDraft) {
        val compiled = draft.compile()
        session.filterDraft = draft; session.filter = compiled; exitSelection()
    }
    fun matchingFiles(directory: String? = null): List<FileItem> = index.files.filter {
        fileManagerCategoryMatches(it, directory, query, filter)
    }

    /** 页面返回与顶栏返回共用此顺序；全部图片模式不能被不可见的目录层级截住。 */
    fun navigateBack(folders: Boolean): Boolean {
        when {
            selectionMode -> exitSelection()
            folders && directory != baseDirectory -> directory = directory.substringBeforeLast('/', "")
            query.isNotEmpty() -> query = ""
            hasFilter -> applyFilter(FileManagerFilterDraft())
            else -> return false
        }
        return true
    }
    private data class HiddenPolicy(val dot: Boolean, val system: Boolean, val manual: Boolean,
        val entries: Set<com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry>)
    private fun hiddenPolicy(settings: FileManagerSettings) = HiddenPolicy(settings.showHiddenFiles,
        settings.showSystemHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles)
    private var requestedPolicy: HiddenPolicy? = null
    private var accessKey: String? = null
    private var dirty = true

    /** 浏览页在可见期间置位；只有可见时才立即重扫，后台失效等到下一次进入分类或首页统计。 */
    var active by mutableStateOf(false); private set
    private var attachedPages = 0
    // 模态文档搜索与其来源文件页可同时订阅；任一页面退出不能停掉另一个页面的刷新。
    fun attach(permissionKey: String = "") { attachedPages++; active = true; ensureLoaded(permissionKey) }
    fun detach() { attachedPages = (attachedPages - 1).coerceAtLeast(0); active = attachedPages > 0 }

    /** 页面切换只订阅同一快照；仅影响扫描范围的设置和权限变化令它失效。 */
    fun ensureLoaded(permissionKey: String = "") {
        val preferences = settings()
        updateDisplayPolicy(preferences)
        val policy = hiddenPolicy(preferences)
        if (requestedPolicy != policy || accessKey != permissionKey) {
            requestedPolicy = policy; accessKey = permissionKey
            // 权限/隐藏策略缩小后不能继续展示旧范围的内容。
            allIndex = FileManagerCategoryIndex(root); loaded = false
            (sessions.values + shortcutSessions.values).forEach { it.selection = Selection() }; dirty = true
            if (loading) cancel()
        }
        if (dirty && !loading) refresh()
    }

    /** 写操作结束后快照必然过期；可见时立即重扫，否则留到下次 [ensureLoaded] 再付出整盘代价。 */
    fun invalidate() {
        dirty = true
        if (active && !loading) refresh()
    }
    private val scrollPositions = linkedMapOf<String, FileManagerScrollPosition>()
    fun scrollPosition(key: String) = scrollPositions["$sessionKey|$key"] ?: FileManagerScrollPosition()
    fun saveScroll(key: String, position: FileManagerScrollPosition) {
        scrollPositions["$sessionKey|$key"] = position
        if (scrollPositions.size > 64) scrollPositions.remove(scrollPositions.keys.first())
    }
    private var generation = 0L
    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        val ticket = ++generation
        loading = true; error = null
        val preferences = settings()
        requestedPolicy = hiddenPolicy(preferences)
        dirty = false
        job = scope.launch {
            try {
                val result = withContext(dispatcher) { scan(root, preferences).also { it.byCategory; it.directoryCounts } }
                ensureActive()
                if (ticket != generation) return@launch
                allIndex = result; loaded = true
                sessions.forEach { (kind, state) ->
                    val files = kind.visibleFiles(result.byCategory[kind].orEmpty(), displaySettings)
                    while (state.directory.isNotEmpty() && files.none { it.name.startsWith("${state.directory}/") }) {
                        state.directory = state.directory.substringBeforeLast('/', "")
                    }
                    state.selection = state.selection.copy(names = state.selection.names.intersect(files.mapTo(hashSetOf()) { it.name }))
                }
                shortcutSessions.forEach { (id, state) ->
                    val scope = shortcutScopes.getValue(id)
                    val files = result.files.filter { scope.contains(it.name) }
                    while (state.directory != scope.baseDirectory &&
                        result.directories.none { it.name == state.directory } && files.none { it.name.startsWith("${state.directory}/") }) {
                        state.directory = state.directory.substringBeforeLast('/', "")
                    }
                    state.selection = state.selection.copy(names = state.selection.names.intersect(files.mapTo(hashSetOf()) { it.name }))
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                if (ticket == generation) error = failure.message ?: "分类索引失败，请检查权限后重试"
            } finally {
                if (ticket == generation) {
                    loading = false
                    // 扫描期间发生写入时，此结果已过期；结束后补扫，不能丢失失效标记。
                    if (dirty && active) refresh()
                }
            }
        }
    }
    /** 中断的扫描没有产出；必须重新标记为待扫描，否则缓存判定会把空快照当成已完成结果。 */
    fun cancel() { generation++; job?.cancel(); job = null; loading = false; dirty = true }
    fun toggle(name: String) { selection = Selection(true, if (name in selected) selected - name else selected + name) }
    fun select(files: List<FileItem>) { selection = Selection(true, files.mapTo(linkedSetOf()) { it.name }) }
    fun addAll(files: List<FileItem>) { selection = Selection(true, selected + files.map { it.name }) }
    fun invert(files: List<FileItem>) {
        val names = files.mapTo(linkedSetOf()) { it.name }
        selection = Selection(true, (selected - names) + (names - selected))
    }
    fun clearSelection() { selection = selection.copy(names = emptySet()) }
    private val selectedFileSnapshot by derivedStateOf {
        val names = selected
        if (names.isEmpty()) emptyList() else index.files.filter { it.name in names }
    }
    fun selectedFiles(): List<FileItem> = selectedFileSnapshot
}
