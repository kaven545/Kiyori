package com.kiyori.feature.files.models

import com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry

/** 一次目录快照的派生结果；不持有 IO 或独立的持久状态。 */
internal data class FileManagerDirectoryProjection(
    val entries: List<FileItem>,
    val files: List<FileItem>,
    val byName: Map<String, FileItem>,
    val folderCount: Int,
    val fileCount: Int,
    val totalCount: Int,
)

internal const val FILE_MANAGER_INLINE_PROJECTION_LIMIT = 256

internal class FileManagerHiddenPathMatcher(hidden: Set<FileManagerHiddenEntry>, environment: String?) {
    private val normalizedEnvironment = environment?.takeUnless { it.isBlank() || it == "android" }
    private val paths = hidden.asSequence()
        .filter { it.environment?.takeUnless { env -> env.isBlank() || env == "android" } == normalizedEnvironment }
        .map { it.path }.toHashSet()

    fun contains(candidate: String): Boolean {
        if (paths.isEmpty()) return false
        var path = candidate
        while (path.isNotEmpty()) {
            if (path in paths) return true
            path = path.substringBeforeLast('/', "")
        }
        return false
    }
}

internal fun projectFileManagerDirectory(
    state: FileManagerPaneState,
    showHidden: Boolean,
    showManuallyHidden: Boolean,
    hidden: Set<FileManagerHiddenEntry>,
    showSystemHidden: Boolean = true,
    checkActive: () -> Unit = {},
): FileManagerDirectoryProjection {
    val hiddenPaths = FileManagerHiddenPathMatcher(
        if (showManuallyHidden || state.environment == "recycle") emptySet() else hidden, state.environment)
    // 隐藏项按祖先路径集合查找，避免每个文件遍历全部隐藏规则（N×H）。
    fun manuallyHidden(file: FileItem): Boolean {
        return hiddenPaths.contains(file.fullPath ?: "${state.path.trimEnd('/')}/${file.name}")
    }
    var comparisons = 0
    val comparator = fileManagerComparator(state.sortMode, state.sortDescending)
    val sorted = state.entries.sortedWith { left, right ->
        if (++comparisons % 1024 == 0) checkActive()
        comparator.compare(left, right)
    }
    val files = ArrayList<FileItem>(sorted.size + 1)
    val byName = HashMap<String, FileItem>()
    if (fileManagerCanNavigateUp(FileManagerLocation(state.path, state.environment))) files.add(FileItem("..", true))
    var folders = 0
    var count = 0
    var total = 0
    sorted.forEachIndexed { index, file ->
        if (index % 256 == 0) checkActive()
        if (file.name == "." || file.name == ".." ||
            (!showHidden && file.recycledOriginalPath == null && file.name.startsWith('.')) ||
            (!showSystemHidden && file.recycledOriginalPath == null && file.noMedia && file.isNoMediaContent()) ||
            manuallyHidden(file)) return@forEachIndexed
        total++
        if (!state.filter.matches(file)) return@forEachIndexed
        files.add(file)
        byName[file.name] = file
        if (file.isDirectory) folders++ else count++
    }
    checkActive()
    return FileManagerDirectoryProjection(sorted, files, byName, folders, count, total)
}

/** 区间选择保留原选择顺序，只追加尚未选中的身份。 */
internal fun mergeFileManagerSelection(current: List<FileItem>, range: List<FileItem>): List<FileItem> {
    val names = current.mapTo(HashSet(current.size)) { it.name }
    return buildList(current.size + range.size) {
        addAll(current)
        for (file in range) if (file.name != ".." && names.add(file.name)) add(file)
    }
}

internal fun fileManagerAllSelected(files: List<FileItem>, selected: List<FileItem>): Boolean {
    if (selected.isEmpty()) return false
    val names = selected.mapTo(HashSet(selected.size)) { it.name }
    var found = false
    for (file in files) if (file.name != "..") {
        found = true
        if (file.name !in names) return false
    }
    return found
}
