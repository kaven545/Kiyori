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
        job = scope.launch {
            try {
                val result = withContext(dispatcher) { scan(root, preferences) }
                ensureActive()
                if (ticket != generation) return@launch
                index = result; loaded = true
                selected = selected.intersect(result.files.mapTo(hashSetOf()) { it.name })
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                if (ticket == generation) error = failure.message ?: "图片索引失败，请检查权限后重试"
            } finally { if (ticket == generation) loading = false }
        }
    }
    fun cancel() { generation++; job?.cancel(); loading = false }
    fun toggle(name: String) { selected = if (name in selected) selected - name else selected + name }
    fun select(files: List<FileItem>) { selected = files.mapTo(linkedSetOf()) { it.name } }
    fun clearSelection() { selected = emptySet() }
    fun selectedFiles(): List<FileItem> = index.files.filter { it.name in selected }
}
