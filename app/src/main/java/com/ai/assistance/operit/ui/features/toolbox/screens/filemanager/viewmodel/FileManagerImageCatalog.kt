package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel

import androidx.compose.runtime.*
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import java.nio.file.Paths
import kotlinx.coroutines.*

/** 从文件系统派生的会话快照，不另建数据库或文件操作后端。生命周期归 FileManagerViewModel。 */
class FileManagerImageCatalog(
    private val root: String,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val settings: () -> FileManagerSettings,
    private val scan: suspend (String, FileManagerSettings) -> FileManagerImageIndex = { path, preferences ->
        scanFileManagerImages(Paths.get(path), preferences)
    },
) {
    var index by mutableStateOf(FileManagerImageIndex(root)); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var loaded by mutableStateOf(false); private set
    var selected by mutableStateOf<Set<String>>(emptySet()); private set
    var directory by mutableStateOf("")
    var query by mutableStateOf("")
    var showingLocation by mutableStateOf(false)
    var filterDraft by mutableStateOf(FileManagerFilterDraft()); private set
    var filter by mutableStateOf(FileManagerFilter()); private set
    val hasFilter: Boolean get() = filter.active
    fun applyFilter(draft: FileManagerFilterDraft) {
        val compiled = draft.compile()
        filterDraft = draft; filter = compiled; clearSelection()
    }
    fun matchingFiles(directory: String? = null): List<FileItem> = index.files.filter {
        fileManagerImageMatches(it, directory, query, filter)
    }
    private var requestedPolicy: Triple<Boolean, Boolean, Set<com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry>>? = null
    private var accessKey: String? = null
    private var dirty = true

    /** 浏览页在可见期间置位；只有可见时才立即重扫，后台失效等到下一次进入分类或首页统计。 */
    var active by mutableStateOf(false); private set
    fun attach() { active = true; ensureLoaded() }
    fun detach() { active = false }

    /** 页面切换只订阅同一快照；仅影响扫描范围的设置和权限变化令它失效。 */
    fun ensureLoaded(permissionKey: String = "") {
        val preferences = settings()
        val policy = Triple(preferences.showHiddenFiles, preferences.showManuallyHiddenFiles, preferences.manuallyHiddenFiles)
        if (requestedPolicy != policy || accessKey != permissionKey) {
            requestedPolicy = policy; accessKey = permissionKey
            // 权限/隐藏策略缩小后不能继续展示旧范围的内容。
            index = FileManagerImageIndex(root); loaded = false; clearSelection(); dirty = true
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
    fun scrollPosition(key: String) = scrollPositions[key] ?: FileManagerScrollPosition()
    fun saveScroll(key: String, position: FileManagerScrollPosition) {
        scrollPositions[key] = position
        if (scrollPositions.size > 64) scrollPositions.remove(scrollPositions.keys.first())
    }
    private var generation = 0L
    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        val ticket = ++generation
        loading = true; error = null
        val preferences = settings()
        requestedPolicy = Triple(preferences.showHiddenFiles, preferences.showManuallyHiddenFiles, preferences.manuallyHiddenFiles)
        dirty = false
        job = scope.launch {
            try {
                val result = withContext(dispatcher) { scan(root, preferences) }
                ensureActive()
                if (ticket != generation) return@launch
                index = result; loaded = true
                while (directory.isNotEmpty() && result.files.none { it.name.startsWith("$directory/") }) {
                    directory = directory.substringBeforeLast('/', "")
                }
                selected = selected.intersect(result.files.mapTo(hashSetOf()) { it.name })
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                if (ticket == generation) error = failure.message ?: "图片索引失败，请检查权限后重试"
            } finally { if (ticket == generation) loading = false }
        }
    }
    /** 中断的扫描没有产出；必须重新标记为待扫描，否则缓存判定会把空快照当成已完成结果。 */
    fun cancel() { generation++; job?.cancel(); job = null; loading = false; dirty = true }
    fun toggle(name: String) { selected = if (name in selected) selected - name else selected + name }
    fun select(files: List<FileItem>) { selected = files.mapTo(linkedSetOf()) { it.name } }
    fun addAll(files: List<FileItem>) { selected = selected + files.map { it.name } }
    fun invert(files: List<FileItem>) {
        val names = files.mapTo(linkedSetOf()) { it.name }
        selected = (selected - names) + (names - selected)
    }
    fun clearSelection() { selected = emptySet() }
    fun selectedFiles(): List<FileItem> = index.files.filter { it.name in selected }
}
