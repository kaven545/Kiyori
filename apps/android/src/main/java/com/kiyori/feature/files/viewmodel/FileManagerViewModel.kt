package com.kiyori.feature.files.viewmodel

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.FileSearchData
import com.ai.assistance.operit.core.tools.FileSearchNameMode
import com.ai.assistance.operit.core.tools.FindFilesResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.folderSort
import com.ai.assistance.operit.data.preferences.moveFolderSorts
import com.ai.assistance.operit.data.preferences.withSort
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerHistory
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerSearchRecord
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerTaskRecord
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.fileManagerTaskStatus
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FILE_MANAGER_INLINE_PROJECTION_LIMIT
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerActionState
import com.kiyori.feature.files.models.FileManagerBackAction
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerConflictAction
import com.kiyori.feature.files.models.FileManagerConflictDecision
import com.kiyori.feature.files.models.FileManagerCopyConflict
import com.kiyori.feature.files.models.FileManagerCopyRequest
import com.kiyori.feature.files.models.FileManagerDirectoryProjection
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerHiddenPathMatcher
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.FileManagerOpenRequest
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.feature.files.models.FileManagerPaneState
import com.kiyori.feature.files.models.FileManagerRecycleSummary
import com.kiyori.feature.files.models.FileManagerRenameRequest
import com.kiyori.feature.files.models.FileManagerRenameState
import com.kiyori.feature.files.models.FileManagerScrollPosition
import com.kiyori.feature.files.models.FileManagerSearchForm
import com.kiyori.feature.files.models.FileManagerShareRequest
import com.kiyori.feature.files.models.FileManagerSortMode
import com.kiyori.feature.files.models.FileManagerTransferDraft
import com.kiyori.feature.files.models.FileManagerTransferItemResult
import com.kiyori.feature.files.models.FileManagerTransferOutcome
import com.kiyori.feature.files.models.FileManagerTransferState
import com.kiyori.feature.files.models.TabItem
import com.kiyori.feature.files.models.fileManagerBackAction
import com.kiyori.feature.files.models.fileManagerBatchRenameError
import com.kiyori.feature.files.models.fileManagerBatchRenameName
import com.kiyori.feature.files.models.fileManagerCanNavigateUp
import com.kiyori.feature.files.models.fileManagerCategoryCanExtract
import com.kiyori.feature.files.models.fileManagerCopyName
import com.kiyori.feature.files.models.fileManagerIndexedNameValid
import com.kiyori.feature.files.models.fileManagerIsLocal
import com.kiyori.feature.files.models.fileManagerJoinPath
import com.kiyori.feature.files.models.fileManagerLocationLabel
import com.kiyori.feature.files.models.fileManagerNameError
import com.kiyori.feature.files.models.fileManagerParentPath
import com.kiyori.feature.files.models.fileManagerSourceSelection
import com.kiyori.feature.files.models.fileManagerSupportsManagedFiles
import com.kiyori.feature.files.models.fileManagerTransferError
import com.kiyori.feature.files.models.fileOpenFormat
import com.kiyori.feature.files.models.from
import com.kiyori.feature.files.models.mergeFileManagerSelection
import com.kiyori.feature.files.models.projectFileManagerDirectory
import com.kiyori.feature.files.models.resolveFileOpenKind
import com.kiyori.feature.files.models.scanFileManagerCategories
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.builtin.standard.FileCopyErrorCode
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf

class FileManagerViewModel(
    private val context: Context,
    private val initialStoragePath: String = Environment.getExternalStorageDirectory().absolutePath,
    private val directoryDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val settingsStore: FileManagerPreferences? = null,
    private val historyStore: FileManagerHistoryStore? = null,
    private val directorySizeClock: () -> Long = System::nanoTime,
    private val loadDirectoriesOnStart: Boolean = true,
    private val categoryScanner: suspend (String, FileManagerSettings) -> FileManagerCategoryIndex = { root, settings ->
        scanFileManagerCategories(java.nio.file.Paths.get(root), settings)
    },
    private val executeDirectoryTool: suspend (AITool) -> ToolResult = { tool ->
        AIToolHandler.getInstance(context).executeTool(tool)
    },
) : ViewModel() {

    private val archiveSessions = mutableMapOf<FileManagerPane, FileManagerArchiveSession>()
    internal val archiveSession: FileManagerArchiveSession get() = archiveSessionFor(activePane)
    internal var archiveVaultVisible by mutableStateOf(false)
    internal var archiveVaultOnUsePassword by mutableStateOf<((String) -> Unit)?>(null)
    val isBrowsingArchive: Boolean get() = activePaneState.archive != null
    private fun archiveSessionFor(pane: FileManagerPane): FileManagerArchiveSession = archiveSessions.getOrPut(pane) {
        lateinit var session: FileManagerArchiveSession
        session = FileManagerArchiveSession(context, viewModelScope, directoryDispatcher,
            stateChanged = { state -> archiveSessions.entries.firstOrNull { it.value === session }?.key?.let { target ->
                if (!closed && state != null && paneState(target).archive == state.location) {
                    updatePane(target) { it.copy(entries = state.rows, isLoading = state.loading, refreshing = false,
                        error = state.error, directoryRevision = it.directoryRevision + 1) }
                    if (!state.loading && (state.error == null || (state.needsPassword && state.rows.isNotEmpty()))) projectPane(target)
                    else if (state.error != null) {
                        clearPaneSelection(target)
                        updatePane(target) { it.copy(files = emptyList(), filesByName = emptyMap(), folderCount = 0, fileCount = 0, totalCount = 0) }
                    }
                }
            } },
            navigate = { location -> archiveSessions.entries.firstOrNull { it.value === session }?.key?.let { target ->
                navigateArchive(target, location)
            } })
        session
    }

    private fun paneLocation(state: FileManagerPaneState) = FileManagerLocation(state.path, state.environment, state.archive)
    private fun navigateArchive(pane: FileManagerPane, archive: FileManagerArchiveLocation) =
        navigatePaneTo(pane, archive.displayPath, "archive", recordHistory = true, archive = archive)

    val categoryCatalog = FileManagerCategoryCatalog(initialStoragePath, viewModelScope, directoryDispatcher,
        { settingsStore?.current ?: FileManagerSettings() }, categoryScanner)
    /** 图库挂载期间由它呈现同一组操作弹窗，后台来源页不得重复挂载。 */
    var imageViewerActive by mutableStateOf(false)
        internal set

    private fun indexedFiles(items: List<FileItem>, acrossCategories: Boolean = false): List<FileItem> {
        val current = (if (acrossCategories) categoryCatalog.allIndex else categoryCatalog.index).files.associateBy { it.name }
        if (items.any { it.name !in current }) {
            openError = "文件列表已变化或所选文件不在当前范围内，请刷新后重新选择。"
            return emptyList()
        }
        val targets = items.mapNotNull { current[it.name] }.distinctBy { it.name }
        if (targets.any { !fileManagerIndexedNameValid(it) }) {
            openError = "所选文件含有文件工具不支持的路径字符，请在原目录检查名称。"
            return emptyList()
        }
        return targets
    }

    /** 只有首页搜索显式扩大到全索引；分类操作仍校验当前分类，拒绝过期跨类选择。 */
    fun openIndexedFile(file: FileItem, acrossCategories: Boolean = false, preferredKind: FileManagerOpenKind? = null) {
        val current = indexedFiles(listOf(file), acrossCategories).singleOrNull() ?: return
        if (pendingOpen != null || isWriting) return
        if (preferredKind == null && fileManagerCategoryCanExtract(current)) {
            contentGeneration++
            navigateArchive(activePane, FileManagerArchiveLocation(fileManagerJoinPath(initialStoragePath, current.name), current.displayName, null))
            showCategoryLocation()
            return
        }
        openManagedContent(fileManagerJoinPath(initialStoragePath, current.name), current.displayName, preferredKind ?: resolveFileOpenKind(current.displayName, null, settingsStore?.current?.openDefaults.orEmpty()), null)
    }

    /** 解压复用原引擎，以源文件所在目录为目标基准，不把分类相对路径当文件名。 */
    fun extractIndexedArchive(file: FileItem, acrossCategories: Boolean = false) {
        if (isWriting) return
        val current = indexedFiles(listOf(file), acrossCategories).singleOrNull() ?: return
        if (!fileManagerCategoryCanExtract(current)) return
        val path = fileManagerJoinPath(initialStoragePath, current.name)
        actionReadJob?.cancel()
        actionState = FileManagerActionState(++actionGeneration, FileManagerActionKind.EXTRACT,
            current.copy(name = current.displayName), FileManagerLocation(path.substringBeforeLast('/'), null),
            outputName = com.kiyori.runtime.tools.builtin.standard.archiveBaseName(current.displayName),
            archiveOtherLocation = captureOtherArchiveLocation())
        readActionInspection(false)
    }

    fun shareIndexedFiles(items: List<FileItem>, acrossCategories: Boolean = false) {
        if (isWriting || pendingShare != null) return
        val targets = indexedFiles(items, acrossCategories)
        if (targets.isEmpty()) return
        pendingShare = FileManagerShareRequest(fileManagerJoinPath(initialStoragePath, targets.first().name),
            if (targets.size == 1) targets.first().displayName else "${targets.size} 项文件", null,
            targets.drop(1).map { fileManagerJoinPath(initialStoragePath, it.name) })
    }

    fun beginCategoryAction(items: List<FileItem>, kind: FileManagerActionKind, acrossCategories: Boolean = false) {
        if (isWriting || kind !in setOf(FileManagerActionKind.DELETE, FileManagerActionKind.PROPERTIES,
                FileManagerActionKind.RENAME, FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT)) return
        val targets = indexedFiles(items, acrossCategories)
        if (targets.isEmpty()) return
        if (kind == FileManagerActionKind.EXTRACT && targets.any { !fileManagerCategoryCanExtract(it) }) return
        actionReadJob?.cancel()
        actionState = FileManagerActionState(++actionGeneration, kind, targets.first(), FileManagerLocation(initialStoragePath, null),
            outputName = when (kind) {
                FileManagerActionKind.RENAME -> "{name} ({n}){ext}"
                FileManagerActionKind.ZIP -> if (targets.size == 1) targets.first().displayName + ".zip" else "归档.zip"
                FileManagerActionKind.EXTRACT -> com.kiyori.runtime.tools.builtin.standard.archiveBaseName(targets.first().displayName)
                else -> ""
            }, files = targets, archiveOtherLocation = captureOtherArchiveLocation(),
            archiveDestination = if (targets.size == 1) FileManagerLocation(
                fileManagerJoinPath(initialStoragePath, targets.first().name).substringBeforeLast('/'), null) else null)
        readActionInspection(false)
    }

    fun beginRenameIndexedFiles(items: List<FileItem>, acrossCategories: Boolean = false) {
        if (isWriting) return
        val targets = indexedFiles(items, acrossCategories)
        if (targets.size > 1) { beginCategoryAction(targets, FileManagerActionKind.RENAME, acrossCategories); return }
        val file = targets.singleOrNull() ?: return
        // 索引身份包含父目录，单文件改名只把 basename 交给现有同目录改名引擎。
        val path = fileManagerJoinPath(initialStoragePath, file.name)
        renameState = FileManagerRenameState(
            request = FileManagerRenameRequest(path.substringAfterLast('/'), FileManagerLocation(path.substringBeforeLast('/'), null)),
            newName = path.substringAfterLast('/'),
        )
    }

    fun prepareCategoryTransfer(items: List<FileItem>, destination: String, move: Boolean, acrossCategories: Boolean = false) {
        if (isWriting) return
        val targets = indexedFiles(items, acrossCategories)
        if (targets.isEmpty()) return
        pendingCopy = FileManagerCopyRequest(targets, FileManagerLocation(initialStoragePath, null),
            FileManagerLocation(destination, null), moveRequested = move, indexedFiles = true)
    }

    /** 历史记录不一定在共享存储索引中；只接收整批有效的来源，不修改目录窗格。 */
    fun shareSourceFiles(sources: List<FileManagerLocation>) {
        if (isWriting || pendingShare != null) return
        val selection = fileManagerSourceSelection(sources) ?: return
        val paths = selection.files.map { fileManagerJoinPath(selection.location.path, it.name) }
        pendingShare = FileManagerShareRequest(paths.first(),
            if (paths.size == 1) selection.files.first().displayName else "${paths.size} 项文件",
            selection.location.environment, paths.drop(1))
    }

    fun prepareSourceTransfer(sources: List<FileManagerLocation>, destination: String, move: Boolean) {
        if (isWriting) return
        val selection = fileManagerSourceSelection(sources) ?: return
        pendingCopy = FileManagerCopyRequest(selection.files, selection.location,
            FileManagerLocation(destination, null), moveRequested = move, indexedFiles = true)
    }

    fun beginSourceAction(sources: List<FileManagerLocation>, kind: FileManagerActionKind) {
        if (isWriting || kind !in setOf(FileManagerActionKind.DELETE, FileManagerActionKind.PROPERTIES,
                FileManagerActionKind.RENAME)) return
        val selection = fileManagerSourceSelection(sources) ?: return
        val single = selection.files.singleOrNull()
        if (kind == FileManagerActionKind.RENAME && single != null) {
            val path = fileManagerJoinPath(selection.location.path, single.name)
            renameState = FileManagerRenameState(FileManagerRenameRequest(single.displayName,
                FileManagerLocation(path.substringBeforeLast('/').ifEmpty { "/" }, selection.location.environment)), single.displayName)
            return
        }
        actionReadJob?.cancel()
        actionState = FileManagerActionState(++actionGeneration, kind, selection.files.first(), selection.location,
            outputName = if (kind == FileManagerActionKind.RENAME) "{name} ({n}){ext}" else "", files = selection.files)
        readActionInspection(false)
    }

    fun locateIndexedFile(relativePath: String, directory: Boolean = false) {
        if (isWriting) return
        if (directory) {
            if (categoryCatalog.index.files.none { it.name.startsWith("$relativePath/") } &&
                categoryCatalog.index.directories.none { it.name == relativePath }) return
        } else if (indexedFiles(listOf(FileItem(relativePath, false))).isEmpty()) return
        val path = fileManagerJoinPath(initialStoragePath, relativePath)
        navigateToPath(if (directory) path else path.substringBeforeLast('/'), null)
        showCategoryLocation()
        // 定位时保留完整目录；筛选可令用户误以为其他文件消失。
        setDirectoryFilter("")
        if (!directory) categoryReveal = Triple(activePane, FileManagerLocation(path.substringBeforeLast('/'), null), path.substringAfterLast('/'))
    }

    private var categoryReveal: Triple<FileManagerPane, FileManagerLocation, String>? = null

    private var categoryLocationEntry: Pair<FileManagerPane, FileManagerLocation>? = null

    /** 记录从分类页进入的位置；在其中继续浏览时先退目录，到达入口再回分类页。 */
    fun showCategoryLocation() {
        categoryLocationEntry = activePane to paneLocation(activePaneState)
        categoryCatalog.showingLocation = true
    }

    private fun initialPane(left: Boolean) = FileManagerPaneState(
        (if (left) settingsStore?.current?.leftStartPath else settingsStore?.current?.rightStartPath)
            ?.takeIf { it.isNotBlank() } ?: initialStoragePath, null,
        sortMode = settingsStore?.current?.sortMode ?: FileManagerSortMode.NAME,
        sortDescending = settingsStore?.current?.sortDescending ?: false)
    // 投影在后台完成；发布时只比较快照身份，不能在 Main 再深比较数万条 List。
    private var leftPane by mutableStateOf(initialPane(true), androidx.compose.runtime.referentialEqualityPolicy())
    private var rightPane by mutableStateOf(initialPane(false), androidx.compose.runtime.referentialEqualityPolicy())

    var activePane by mutableStateOf(FileManagerPane.LEFT)
        private set

    val leftPaneState: FileManagerPaneState
        get() = leftPane
    val rightPaneState: FileManagerPaneState
        get() = rightPane
    val initialPath: String
        get() = initialStoragePath

    val currentPath: String
        get() = paneState(activePane).path
    val currentEnvironment: String?
        get() = paneState(activePane).environment
    val isRecycleBin: Boolean get() = currentEnvironment == "recycle"
    val canCreateHere: Boolean get() = !isWriting && !isLoading && error == null && !isRecycleBin && !isBrowsingArchive
    val canPasteHere: Boolean get() = canCreateHere && fileManagerSupportsManagedFiles(currentEnvironment) &&
        fileManagerSupportsManagedFiles(clipboardSourceEnvironment) && clipboardFiles.isNotEmpty()

    fun openRecycleBin() = navigateToPath("/回收站", "recycle")

    /** 首页与回收站消费同一投影，不切换窗格位置，也不受浏览筛选影响。 */
    suspend fun readRecycleSummary(): FileManagerRecycleSummary = withContext(directoryDispatcher) {
        FileManagerRecycleSummary.from(readRecycleEntries())
    }

    /** 存储入口撤销后同时清理两栏历史与剪贴板，避免另一栏继续使用已经释放的授权。 */
    fun detachStorageEnvironment(environment: String?) {
        if (environment == null || isWriting) return
        fun matches(location: FileManagerLocation) = location.environment == environment ||
            location.archive?.outputLocation?.environment == environment
        FileManagerPane.entries.forEach { pane ->
            if (matches(paneLocation(paneState(pane)))) navigatePaneTo(pane, initialStoragePath, null, recordHistory = false)
            updatePane(pane) { it.copy(backStack = it.backStack.filterNot(::matches),
                forwardStack = it.forwardStack.filterNot(::matches)) }
        }
        if (clipboardSourceEnvironment == environment) clearClipboard()
        tabs.removeAll { it.environment == environment || it.archive?.outputLocation?.environment == environment }
        if (tabs.isEmpty()) tabs.add(TabItem(initialStoragePath, context.getString(R.string.file_manager_home), null))
        activeTabIndex = activeTabIndex.coerceIn(tabs.indices)
        contextMenuFile = null; showBottomActionMenu = false
    }

    /** 各存储卷及旧记录共用一个列表投影，记录身份包含根位置，避免跨卷 UUID 冲突。 */
    private fun readRecycleEntries(): List<FileItem> =
        com.kiyori.runtime.tools.builtin.standard.fileRecycleRoots(context).flatMap { root ->
            try {
            com.kiyori.runtime.tools.builtin.standard.LocalFileRecycleBin.list(root).map { record ->
                val payload = root.resolve(record.id).resolve("payload")
                try {
                    check(record.problem == null) { record.problem.orEmpty() }
                    val attributes = java.nio.file.Files.readAttributes(payload, java.nio.file.attribute.BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    FileItem(payload.toString(), attributes.isDirectory, attributes.size(), record.deletedAt,
                        fullPath = payload.toString(), displayName = File(record.originalPath).name, recycledOriginalPath = record.originalPath)
                } catch (failure: Exception) {
                    FileItem(payload.toString(), false, fullPath = root.resolve(record.id).toString(),
                        displayName = "需检查的回收项目", recycledOriginalPath = record.originalPath,
                        recycleProblem = failure.message ?: "无法读取回收内容，请检查记录目录")
                }
            }
            } catch (failure: Exception) {
                listOf(FileItem(root.toString(), false, fullPath = root.toString(), displayName = "回收位置无法读取",
                    recycledOriginalPath = root.toString(), recycleProblem = "${failure.message ?: "存储不可用"}；请检查权限或存储连接后刷新。"))
            }
        }

    fun contextItems(): List<FileItem> {
        val file = contextMenuFile ?: return emptyList()
        val pane = paneState(contextMenuPane)
        if (pane.isLoading || pane.error != null) return emptyList()
        val selected = selectedFilesFor(contextMenuPane)
        val targets = if (selected.any { it.name == file.name }) selected else listOf(file)
        return targets.mapNotNull { target -> pane.files.firstOrNull { it.name == target.name && it.name != ".." } }
    }
    val files: List<FileItem>
        get() = paneState(activePane).files
    val isLoading: Boolean
        get() = paneState(activePane).isLoading
    val error: String?
        get() = paneState(activePane).error

    // 选择状态按窗格隔离；否则两栏中同名 FileItem 会因 data class 相等而同时高亮。
    private var leftSelectedFiles by mutableStateOf<List<FileItem>>(emptyList())
    private var rightSelectedFiles by mutableStateOf<List<FileItem>>(emptyList())
    private var leftSelectedFile by mutableStateOf<FileItem?>(null)
    private var rightSelectedFile by mutableStateOf<FileItem?>(null)
    val isMultiSelectMode: Boolean
        get() = selectionModeForPane(activePane)
    // 每个区间由两次滑动确定；完成后清除锚点，下次滑动开始新区间。
    // 记录名称而不是列表索引，刷新或排序后仍能定位同一项，不会产生越界范围。
    private var leftSelectionAnchorName by mutableStateOf<String?>(null)
    private var rightSelectionAnchorName by mutableStateOf<String?>(null)

    val selectedFiles: List<FileItem>
        get() = selectedFilesFor(activePane)
    val selectedFile: FileItem?
        get() = selectedFileFor(activePane)

    fun selectionForPane(pane: FileManagerPane): List<FileItem> = selectedFilesFor(pane)

    fun selectionModeForPane(pane: FileManagerPane): Boolean =
        selectedFilesFor(pane).isNotEmpty()

    var transferState by mutableStateOf(FileManagerTransferState())
        private set
    var pendingCopy by mutableStateOf<FileManagerCopyRequest?>(null)
        private set
    var copyConflict by mutableStateOf<FileManagerCopyConflict?>(null)
        private set
    var showTransferDetails by mutableStateOf(false)
    private var conflictDecision: CompletableDeferred<FileManagerConflictDecision?>? = null
    private var conflictVersion = 0L
    private var closed = false
    var renameState by mutableStateOf(FileManagerRenameState())
        private set
    val isWriting: Boolean get() = transferState.running || renameState.running || isCreating || actionState?.running == true

    var actionState by mutableStateOf<FileManagerActionState?>(null)
        private set
    var transferDraft by mutableStateOf<FileManagerTransferDraft?>(null)
        private set
    var pendingShare by mutableStateOf<FileManagerShareRequest?>(null)
        private set
    private var actionGeneration = 0L
    private var actionReadJob: Job? = null

    fun finishShare(error: String? = null) { pendingShare = null; openError = error }

    fun beginContextTransfer(move: Boolean) {
        val file = contextMenuFile ?: return
        activatePane(contextMenuPane)
        // 长按已选项目时，复制/移动整个当前栏选择；长按未选项目只操作该项目。
        beginTransfer(contextItems(), move)
    }

    fun beginSelectionTransfer(move: Boolean) = beginTransfer(selectedFiles.toList(), move)

    private fun beginTransfer(items: List<FileItem>, move: Boolean) {
        if (isWriting || isLoading || error != null || !fileManagerSupportsManagedFiles(currentEnvironment)) return
        val current = items.mapNotNull { item -> files.firstOrNull { it.name == item.name && it.name != ".." } }
        if (current.isEmpty()) return
        val other = paneState(if (activePane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT)
        transferDraft = FileManagerTransferDraft(current, FileManagerLocation(currentPath, currentEnvironment),
            FileManagerLocation(other.path, other.environment), move, activePane)
        showBottomActionMenu = false
    }

    fun dismissTransferDraft() { transferDraft = null }
    fun browseTransferDestination() {
        val draft = transferDraft ?: return
        clipboardVersion++
        clipboardFiles.clear(); clipboardFiles.addAll(draft.files)
        clipboardSourcePath = draft.source.path; clipboardSourceEnvironment = draft.source.environment; isCutOperation = draft.move
        transferDraft = null
        val sourcePane = paneState(draft.sourcePane)
        if (sourcePane.path == draft.source.path && sourcePane.environment == draft.source.environment)
            clearPaneSelection(draft.sourcePane)
    }
    fun useOtherTransferDestination() {
        val draft = transferDraft ?: return
        transferDraft = null
        pendingCopy = FileManagerCopyRequest(draft.files, draft.source, draft.other, draft.move)
    }

    fun beginContextAction(kind: FileManagerActionKind, shareAfter: Boolean = false) {
        if (isWriting) return
        val targets = contextItems()
        val file = targets.firstOrNull() ?: return
        val pane = paneState(contextMenuPane)
        if (pane.isLoading || pane.error != null || pane.files.none { it.name == file.name }) return
        if (pane.environment == "recycle" && kind !in setOf(FileManagerActionKind.RESTORE, FileManagerActionKind.PURGE, FileManagerActionKind.PROPERTIES)) return
        if (pane.environment != "recycle" && (!fileManagerSupportsManagedFiles(pane.environment) || kind in setOf(FileManagerActionKind.RESTORE, FileManagerActionKind.PURGE))) return
        actionReadJob?.cancel()
        val otherPane = paneState(if (contextMenuPane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT)
        actionState = FileManagerActionState(++actionGeneration, kind, file, FileManagerLocation(pane.path, pane.environment),
            outputName = when (kind) {
                FileManagerActionKind.RENAME -> "{name} ({n}){ext}"
                FileManagerActionKind.EXTRACT -> com.kiyori.runtime.tools.builtin.standard.archiveBaseName(file.displayName)
                else -> file.displayName + ".zip"
            }, shareAfter = shareAfter, archiveOtherLocation = FileManagerLocation(otherPane.path, otherPane.environment),
            files = targets)
        showBottomActionMenu = false
        readActionInspection(false)
    }

    fun readActionInspection(hash: Boolean) {
        val state = actionState ?: return
        if (state.running || state.unknown) return
        actionReadJob?.cancel()
        if (state.results.isNotEmpty()) return
        actionState = state.copy(loading = true, inspection = null, inspections = emptyMap(), error = null)
        actionReadJob = viewModelScope.launch {
            try {
                val inspections = withContext(directoryDispatcher) { state.files.associate { file ->
                    check(file.recycleProblem == null) { file.recycleProblem.orEmpty() }
                    val result = executeDirectoryTool(AITool("file_info", withEnvParams(listOf(
                        ToolParameter("path", actionPath(state, file)),
                        ToolParameter("info_mode", if (hash && !file.isDirectory) "manager_sha256" else "manager"),
                    ), if (state.location.environment == "recycle") "android" else state.location.environment)))
                    val inspection = result.result as? com.ai.assistance.operit.core.tools.FileInspectionData
                    check(result.success && inspection != null) { "${file.displayName}：${result.error ?: "读取属性失败"}" }
                    file.name to inspection
                } }
                if (closed || actionState?.id != state.id) return@launch
                actionState = actionState?.copy(loading = false, inspection = inspections.values.first(), inspections = inspections)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                if (!closed && actionState?.id == state.id) actionState = actionState?.copy(loading = false, error = error.message ?: "读取失败")
            }
        }
    }

    fun updateActionName(name: String) {
        if (actionState?.running == false && actionState?.unknown == false) actionState = actionState?.copy(outputName = name, error = null)
    }
    fun updateActionPermanentDelete(permanent: Boolean) {
        val state = actionState ?: return
        if (state.running || state.unknown || state.results.isNotEmpty() || state.kind != FileManagerActionKind.DELETE) return
        actionState = state.copy(permanentDelete = permanent)
    }
    fun updateArchiveAction(destination: FileManagerLocation? = actionState?.archiveDestination,
        intoDirectory: Boolean = actionState?.archiveIntoDirectory ?: false,
        deleteSource: Boolean = actionState?.archiveDeleteSource ?: false,
        password: String = actionState?.archivePassword.orEmpty(),
        remember: Boolean = actionState?.archiveRememberPassword ?: false,
        confirmation: String = actionState?.archivePasswordConfirmation.orEmpty(),
    ) {
        val state = actionState ?: return
        if (state.running || state.unknown || state.results.isNotEmpty()) return
        // ARC-02: 来自预览缓存的嵌套压缩包不允许勾选“删除源压缩包”；ARC-05: 保留完整输入供显式长度校验，禁止静默截断。
        actionState = state.copy(archiveDestination = destination, archiveIntoDirectory = intoDirectory,
            archiveDeleteSource = if (state.archiveFromPreview) false else deleteSource,
            archivePassword = password, archiveRememberPassword = remember,
            archivePasswordConfirmation = confirmation, error = null)
    }
    fun otherArchiveLocation(): FileManagerLocation {
        actionState?.archiveOtherLocation?.let { return it }
        return captureOtherArchiveLocation()
    }
    private fun captureOtherArchiveLocation(): FileManagerLocation {
        val pane = paneState(if (activePane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT)
        return FileManagerLocation(pane.path, pane.environment)
    }
    fun extractBrowsingArchive() {
        val s = archiveSession.state ?: return
        if (s.loading || isWriting) return
        actionReadJob?.cancel()
        val fromPreview = s.location.parent != null
        val sourceOutputDir = FileManagerLocation(s.outputPath, s.outputEnvironment)
        actionState = FileManagerActionState(++actionGeneration, FileManagerActionKind.EXTRACT,
            FileItem(s.path.substringAfterLast('/'), false), FileManagerLocation(s.path.substringBeforeLast('/'), s.environment),
            outputName = com.kiyori.runtime.tools.builtin.standard.archiveBaseName(s.name), archivePassword = s.password,
            archiveRememberPassword = s.rememberPassword,
            archiveDestination = sourceOutputDir, archiveOtherLocation = captureOtherArchiveLocation(),
            archiveFromPreview = fromPreview, archiveSourceDirectory = sourceOutputDir)
        readActionInspection(false)
    }
    private fun actionPath(state: FileManagerActionState, file: FileItem): String =
        if (state.location.environment == "recycle") requireNotNull(file.fullPath) else fileManagerJoinPath(state.location.path, file.name)
    // 分类来源可能同名；确认和结果保留根内相对路径，回收记录则继续展示原名称。
    private fun actionItemLabel(file: FileItem): String = if (file.recycledOriginalPath == null) file.name else file.displayName
    fun dismissAction() {
        if (actionState?.running == true) return
        actionReadJob?.cancel(); actionState = null; actionGeneration++
    }

    fun stopActionAfterCurrent() {
        actionState?.takeIf { it.running }?.let { actionState = it.copy(stopRequested = true) }
    }

    fun openActionRecycleBin() {
        val state = actionState ?: return
        if (state.running || state.kind != FileManagerActionKind.DELETE || state.permanentDelete || state.results.isEmpty()) return
        dismissAction()
        openRecycleBin()
    }
    fun shareContextItem() {
        val file = contextMenuFile ?: return
        val pane = paneState(contextMenuPane)
        if (!fileManagerSupportsManagedFiles(pane.environment)) { openError = "此位置暂不支持系统分享"; return }
        if (file.isDirectory || contextItems().size > 1) { beginContextAction(FileManagerActionKind.ZIP, shareAfter = true); return }
        pendingShare = FileManagerShareRequest(fileManagerJoinPath(pane.path, file.name), file.name, pane.environment)
        showBottomActionMenu = false
    }
    fun confirmContextAction() {
        val state = actionState ?: return
        if (state.inspection == null || state.files.any { it.name !in state.inspections }) return
        if (state.loading || state.completed || state.unknown || state.error != null || state.results.isNotEmpty() || isWriting) return
        if (state.kind !in setOf(FileManagerActionKind.DELETE, FileManagerActionKind.RESTORE, FileManagerActionKind.PURGE, FileManagerActionKind.RENAME, FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT)) return
        if (state.kind == FileManagerActionKind.RENAME) {
            fileManagerBatchRenameError(state.files, state.outputName)?.let { actionState = state.copy(error = it); return }
        }
        if (state.kind == FileManagerActionKind.ZIP || state.kind == FileManagerActionKind.EXTRACT) {
            if (state.kind == FileManagerActionKind.ZIP && !state.outputName.endsWith(".zip", true)) {
                actionState = state.copy(error = "压缩包名称需以 .zip 结尾"); return
            }
            // ARC-05: 显式校验密码长度上限，禁止静默截断造成“两串不同密码被当作一致”。
            if (state.archivePassword.length > com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH ||
                state.archivePasswordConfirmation.length > com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH) {
                actionState = state.copy(error = "密码长度不能超过 ${com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH} 个字符"); return
            }
            if (state.kind == FileManagerActionKind.ZIP && state.archivePassword != state.archivePasswordConfirmation) {
                actionState = state.copy(error = "两次输入的压缩密码不一致"); return
            }
            if (state.archiveFromPreview && state.archiveDeleteSource) {
                actionState = state.copy(error = "嵌套预览压缩包不能删除外层归档中的条目"); return
            }
            val nameUsed = state.kind == FileManagerActionKind.ZIP || !state.archiveIntoDirectory && state.files.size == 1
            val error = if (nameUsed) fileManagerNameError(state.outputName) else null
            if (error != null) { actionState = state.copy(error = error); return }
        }
        val archiveLocation = state.archiveDestination ?: state.location
        if (state.kind in setOf(FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT) &&
            !(fileManagerSupportsManagedFiles(archiveLocation.environment) && fileManagerSupportsManagedFiles(state.location.environment))) {
            actionState = state.copy(error = "目标必须是手机存储或本地 Linux 目录，请重新选择"); return
        }
        val destination = if (state.kind == FileManagerActionKind.EXTRACT && state.archiveIntoDirectory) archiveLocation.path
            else fileManagerJoinPath(archiveLocation.path, state.outputName)
        val batch = if (state.kind == FileManagerActionKind.ZIP) listOf(state.file) else state.files
        actionState = state.copy(running = true, error = null)
        viewModelScope.launch {
            withContext(NonCancellable) {
                val permanentDelete = state.kind == FileManagerActionKind.DELETE && (
                    state.permanentDelete ||
                        state.location.environment == "linux" ||
                        fileManagerIsSandbox(state.location.environment)
                    )
                val taskRecord = beginTaskRecord(when (state.kind) {
                    FileManagerActionKind.DELETE -> if (permanentDelete) "永久删除" else "删除"
                    FileManagerActionKind.RESTORE -> "恢复"
                    FileManagerActionKind.PURGE -> "永久删除"; FileManagerActionKind.RENAME -> "重命名"
                    FileManagerActionKind.ZIP -> "压缩"; FileManagerActionKind.EXTRACT -> "解压"
                    else -> state.kind.name
                }, state.location, if (state.kind in setOf(FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT)) archiveLocation else null, state.files.size)
                // SnapshotStateList 的 toList 是不可变持久快照；逐项发布不复制已完成的整批结果。
                val results = mutableStateListOf<FileManagerTransferItemResult>()
                var passwordRequired = false
                try {
                    for ((index, file) in batch.withIndex()) {
                        if (closed || actionState?.stopRequested == true) break
                        actionState = actionState?.copy(currentName = actionItemLabel(file))
                        val source = actionPath(state, file)
                        val target = if (state.kind == FileManagerActionKind.RESTORE) file.recycledOriginalPath.orEmpty()
                            else if (state.kind == FileManagerActionKind.RENAME) fileManagerJoinPath(source.substringBeforeLast('/'), fileManagerBatchRenameName(file, index, state.outputName))
                            else if (state.kind == FileManagerActionKind.DELETE || state.kind == FileManagerActionKind.PURGE) ""
                            else if (state.kind == FileManagerActionKind.EXTRACT && batch.size > 1)
                                if (state.archiveIntoDirectory) archiveLocation.path else fileManagerJoinPath(archiveLocation.path,
                                    com.kiyori.runtime.tools.builtin.standard.archiveBaseName(file.displayName)) else destination
                        // FILE-10: 批量重命名模板未改变名称的项目直接标记为已跳过，不提交到 rename_no_replace 制造伪失败。
                        if (state.kind == FileManagerActionKind.RENAME && target == source) {
                            results += FileManagerTransferItemResult(actionItemLabel(file), FileManagerTransferOutcome.SKIPPED, "名称未变化，已跳过", target)
                            if (!closed && actionState?.id == state.id) actionState = actionState?.copy(results = results.toList())
                            continue
                        }
                        val parameters = when (state.kind) {
                            FileManagerActionKind.DELETE, FileManagerActionKind.PURGE -> listOf(
                                ToolParameter("path", source), ToolParameter("recursive", file.isDirectory.toString()),
                                ToolParameter("delete_mode", when {
                                    state.kind == FileManagerActionKind.PURGE -> "purge_recycled"
                                    permanentDelete -> "checked"
                                    else -> "recycle"
                                }),
                                ToolParameter("fingerprint", requireNotNull(state.inspections[file.name]).fingerprint),
                            )
                            FileManagerActionKind.RESTORE -> listOf(ToolParameter("source", source), ToolParameter("destination", target), ToolParameter("move_mode", "restore_recycled"),
                                ToolParameter("fingerprint", requireNotNull(state.inspections[file.name]).fingerprint))
                            FileManagerActionKind.RENAME -> listOf(ToolParameter("source", source), ToolParameter("destination", target), ToolParameter("move_mode", "rename_no_replace"))
                            else -> buildList {
                                add(ToolParameter("source", source))
                                add(ToolParameter("destination", target))
                                add(ToolParameter("source_environment", state.location.environment ?: "android"))
                                add(ToolParameter("dest_environment", archiveLocation.environment ?: "android"))
                                // ARC-11: 仅压缩多源时传递完整 sources JSON；单包解压只传本项 source 与确认指纹 (ARC-04)。
                                if (state.kind == FileManagerActionKind.ZIP) {
                                    add(ToolParameter("sources", Json.encodeToString(state.files.map { actionPath(state, it) })))
                                } else {
                                    state.inspections[file.name]?.fingerprint?.takeIf { it.isNotBlank() }?.let {
                                        add(ToolParameter("fingerprint", it))
                                    }
                                }
                                add(ToolParameter("zip_mode", if (state.kind == FileManagerActionKind.EXTRACT) "extract_no_replace" else "no_replace"))
                                add(ToolParameter("archive_into_directory", state.archiveIntoDirectory.toString()))
                                add(ToolParameter("archive_delete_source", (state.archiveDeleteSource && !state.archiveFromPreview).toString()))
                                add(ToolParameter("archive_remember_password", state.archiveRememberPassword.toString()))
                            }
                        }
                        val toolName = when (state.kind) {
                            FileManagerActionKind.DELETE, FileManagerActionKind.PURGE -> "delete_file"
                            FileManagerActionKind.RESTORE, FileManagerActionKind.RENAME -> "move_file"
                            else -> "zip_files"
                        }
                        val outcome = try {
                            val ticket = state.archivePassword.takeIf { it.isNotEmpty() }?.let(com.kiyori.data.preferences.ArchivePasswordTickets::put)
                            val result = try { withContext(directoryDispatcher) { executeDirectoryTool(AITool(toolName, withEnvParams(
                                parameters + listOfNotNull(ticket?.let { ToolParameter("archive_password_ticket", it) }),
                                if (state.location.environment == "recycle") "android" else state.location.environment))) } }
                            finally { com.kiyori.data.preferences.ArchivePasswordTickets.take(ticket) }
                            val operation = result.result as? FileOperationData
                            if (batch.size == 1 && state.kind == FileManagerActionKind.EXTRACT &&
                                operation?.errorCode == "ARCHIVE_PASSWORD_REQUIRED" && operation.stagingPath == null && !result.success)
                                passwordRequired = true
                            val status = when {
                                operation == null || operation.stagingPath != null || result.success != operation.successful -> FileManagerTransferOutcome.UNKNOWN
                                result.success && operation.successful -> FileManagerTransferOutcome.COMPLETED
                                else -> FileManagerTransferOutcome.FAILED
                            }
                            FileManagerTransferItemResult(actionItemLabel(file), status, result.error ?: operation?.details,
                                target.takeIf { it.isNotEmpty() }, operation?.stagingPath)
                        } catch (failure: Exception) {
                            FileManagerTransferItemResult(actionItemLabel(file), FileManagerTransferOutcome.UNKNOWN, "未取得可靠结果，请检查文件；不会自动重试", target)
                        }
                        results += outcome
                        if (!closed && actionState?.id == state.id) actionState = actionState?.copy(results = results.toList())
                        // FILE-07: 分段增量持久化已完成边界，降低进程中断后无法还原已处理范围的风险。
                        if (results.size % 25 == 0 || outcome.outcome != FileManagerTransferOutcome.COMPLETED || outcome.stagingPath != null) {
                            saveTaskRecord(taskRecord.copy(results = results.toList()))
                        }
                        // 未知副作用立即停止批次；失败项不自动重试，已完成项不重复提交。
                        if (outcome.outcome == FileManagerTransferOutcome.UNKNOWN) break
                    }
                } finally {
                    val submitted = results.size
                    results += batch.drop(submitted).map { FileManagerTransferItemResult(actionItemLabel(it), FileManagerTransferOutcome.NOT_STARTED,
                        if (results.any { result -> result.outcome == FileManagerTransferOutcome.UNKNOWN }) "前项结果未确认，未提交" else "已停止，未提交") }
                    finishTaskRecord(taskRecord, results)
                    if (!closed && actionState?.id == state.id) {
                        val completed = results.isNotEmpty() &&
                            results.all { (it.outcome == FileManagerTransferOutcome.COMPLETED || it.outcome == FileManagerTransferOutcome.SKIPPED) && it.stagingPath == null } &&
                            results.any { it.outcome == FileManagerTransferOutcome.COMPLETED }
                        actionState = state.copy(running = false, completed = completed,
                            results = if (passwordRequired) emptyList() else results.toList(),
                            archivePassword = if (passwordRequired) state.archivePassword else "", archivePasswordConfirmation = "",
                            stopRequested = actionState?.stopRequested == true,
                            unknown = results.any { it.outcome == FileManagerTransferOutcome.UNKNOWN },
                            error = if (completed) null else results.firstOrNull { it.outcome == FileManagerTransferOutcome.FAILED || it.outcome == FileManagerTransferOutcome.UNKNOWN }?.let {
                                "${it.name}：${it.message ?: "结果未确认，请检查来源与回收站"}"
                            })
                        if (completed && state.shareAfter) pendingShare = FileManagerShareRequest(destination, state.outputName, archiveLocation.environment)
                        categoryCatalog.exitSelection()
                        categoryCatalog.invalidate()
                        refreshLocation(state.location)
                        if (state.kind in setOf(FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT)) refreshLocation(archiveLocation)
                        state.files.map { it.name.substringBeforeLast('/', "") }.filter { it.isNotEmpty() }.distinct().forEach {
                            refreshLocation(FileManagerLocation(fileManagerJoinPath(state.location.path, it), state.location.environment))
                        }
                        if (state.kind == FileManagerActionKind.DELETE && !permanentDelete) refreshLocation(FileManagerLocation("/回收站", "recycle"))
                        if (state.kind == FileManagerActionKind.RESTORE) state.files.mapNotNull { it.recycledOriginalPath?.substringBeforeLast('/') }.distinct().forEach { parent ->
                            refreshLocation(FileManagerLocation(parent, null))
                        }
                    }
                }
            }
        }
    }

    var pendingOpen by mutableStateOf<FileManagerOpenRequest?>(null)
        private set
    var openError by mutableStateOf<String?>(null)
        private set
    private var contentGeneration = 0L

    fun dismissOpenError() { openError = null }

    fun finishOpen(id: Long, error: String? = null) {
        if (pendingOpen?.id != id) return
        pendingOpen = null
        openError = error
    }

    /** 行点击按当前窗格模式分流；菜单中的显式打开仍直接使用 openEntry。 */
    fun clickEntry(file: FileItem) {
        if (file.name != ".." && isMultiSelectMode) toggleSelection(file) else openEntry(file)
    }

    fun openEntry(file: FileItem, preferredKind: FileManagerOpenKind? = null) {
        if (isRecycleBin) {
            contextMenuPane = activePane; contextMenuFile = file
            beginContextAction(FileManagerActionKind.RESTORE)
            return
        }
        if (isLoading || error != null || pendingOpen != null) return
        val current = files.firstOrNull { it.name == file.name } ?: return
        val request = ++contentGeneration
        if (current.isDirectory) { navigateToDirectory(current); return }
        if (isBrowsingArchive) {
            archiveSession.openEntry(current.name) { path, name ->
                // 提取完成可能晚于另一栏的新打开请求；旧预览不能覆盖当前文档或播放器。
                if (!closed && contentGeneration == request && pendingOpen == null) openManagedContent(path, name,
                    preferredKind ?: resolveFileOpenKind(name, null, settingsStore?.current?.openDefaults.orEmpty()), null, archivePreview = true)
            }
            return
        }
        val path = fileManagerJoinPath(currentPath, current.name)
        val environment = currentEnvironment
        if (!fileManagerSupportsManagedFiles(environment)) {
            openError = if (environment?.startsWith("network:") == true) "网络存储当前支持目录浏览，远程内容打开尚未接入。" else "此位置暂未接入内容打开，请先复制到手机存储。"
            return
        }
        if (preferredKind == null && fileManagerCategoryCanExtract(current)) {
            navigateArchive(activePane, FileManagerArchiveLocation(path, current.displayName, environment))
            return
        }
        openManagedContent(path, current.name, preferredKind ?: resolveFileOpenKind(current.name, null, settingsStore?.current?.openDefaults.orEmpty()), environment)
    }

    /** 文档只传递来源给唯一工作台；不在文件管理会话复制编辑缓冲区。 */
    private fun openManagedContent(path: String, name: String, kind: FileManagerOpenKind, environment: String?, archivePreview: Boolean = false) {
        openError = null
        pendingOpen = FileManagerOpenRequest(++contentGeneration, path, name, kind, environment, archivePreview = archivePreview)
    }

    fun openSourceFile(path: String, name: String, environment: String?, kind: FileManagerOpenKind) {
        if (pendingOpen == null && !isWriting) openManagedContent(path, name, kind, environment)
    }

    // 剪贴板状态
    var clipboardFiles = mutableStateListOf<FileItem>()
    var isCutOperation by mutableStateOf(false)
    var clipboardSourcePath by mutableStateOf<String?>(null)
    var clipboardSourceEnvironment by mutableStateOf<String?>(null)

    // 显示状态
    var itemSize by mutableFloatStateOf(settingsStore?.current?.itemSize ?: 1f)
        private set
    val minItemSize = 0.5f
    val maxItemSize = 1.3f
    val itemSizeStep = 0.1f
    val sortDescending: Boolean get() = paneState(activePane).sortDescending
    val filterQuery: String get() = paneState(activePane).filterQuery
    val canNavigateUp: Boolean get() = canNavigateUp(activePane)
    var showHiddenFiles by mutableStateOf(settingsStore?.current?.showHiddenFiles ?: true)
    var showSystemHiddenFiles by mutableStateOf(settingsStore?.current?.showSystemHiddenFiles ?: true)
        private set
    var showManuallyHiddenFiles by mutableStateOf(settingsStore?.current?.showManuallyHiddenFiles ?: false)
        private set
    var manuallyHiddenFiles by mutableStateOf(settingsStore?.current?.manuallyHiddenFiles ?: emptySet())
        private set
    val sortMode: FileManagerSortMode get() = paneState(activePane).sortMode
    val activePaneState: FileManagerPaneState get() = paneState(activePane)

    // 相同路径可能来自手机、Ubuntu 或不同 SAF 书签，位置必须包含环境和窗格。
    private val scrollPositions = mutableMapOf<Triple<FileManagerPane, FileManagerLocation, String>, FileManagerScrollPosition>()
    private val directoryJobs = mutableMapOf<FileManagerPane, Job>()
    private val directoryRequestVersions = mutableMapOf<FileManagerPane, Long>()
    private val directoryReadsPending = mutableSetOf<FileManagerPane>()
    private val startedPanes = mutableSetOf<FileManagerPane>()

    /** 首页分类计数不需要读取隐藏的两个目录；实际打开浏览器时再启动各栏一次。 */
    fun ensureDirectoriesLoaded() {
        FileManagerPane.entries.forEach { if (it !in startedPanes) loadPaneDirectory(it) }
    }
    private val projectionJobs = mutableMapOf<FileManagerPane, Job>()
    private val projectionVersions = mutableMapOf<FileManagerPane, Long>()
    private data class DirectorySizeSnapshot(val recordedAt: Long, val bytes: Long?, val needsValidation: Boolean = false)
    private val directorySizes = linkedMapOf<FileManagerLocation, DirectorySizeSnapshot>()
    private val directorySizeMutex = Mutex()
    private var directorySizeInvalidationVersion = 0L

    /** 滚动只复用结果；前台目录刷新才定期核验内容，父目录时间不能代表深层子文件大小变化。 */
    suspend fun loadVisibleDirectorySizes(pane: FileManagerPane, names: List<String>, revalidate: Boolean = false) {
        val initial = paneState(pane)
        if (closed || initial.isLoading || initial.refreshing || isWriting) return
        val version = directoryRequestVersions[pane]
        val requestedNames = names.toHashSet()
        val updates = mutableMapOf<String, DirectorySizeSnapshot>()
        var lastPublishedAt = directorySizeClock()
        suspend fun publishSizeUpdates() {
            if (updates.isEmpty()) return
            val current = paneState(pane)
            val entries = withContext(directoryDispatcher) { current.entries.map { file ->
                ensureActive()
                updates[file.name]?.let { file.copy(directoryContentSize = it.bytes, directorySizeUnavailable = it.bytes == null) } ?: file
            } }
            if (closed || directoryRequestVersions[pane] != version || paneState(pane).entries !== current.entries) return
            updatePane(pane) { it.copy(entries = entries) }
            projectPane(pane, freezeInteraction = false)
            updates.clear()
            lastPublishedAt = directorySizeClock()
        }
        for (file in requestedNames.mapNotNull { initial.filesByName[it] }.filter { it.isDirectory }) {
            val location = FileManagerLocation(file.fullPath ?: "${initial.path.trimEnd('/')}/${file.name}", initial.environment)
            val snapshot = directorySizeMutex.withLock {
                if (closed || isWriting || directoryRequestVersions[pane] != version) return@withLock null
                val cached = directorySizes[location]
                if (cached != null && !cached.needsValidation &&
                    (!revalidate || directorySizeClock() - cached.recordedAt < 30_000_000_000L)) cached
                else {
                    val invalidationVersion = directorySizeInvalidationVersion
                    val bytes = if (!fileManagerSupportsManagedFiles(initial.environment) && initial.environment != "recycle") null else try {
                        // 比自动目录刷新周期短，避免每次自动刷新都在超时前取消同一大目录的统计。
                        val result = withTimeoutOrNull(2_000L) { withContext(directoryDispatcher) {
                            executeDirectoryTool(AITool("file_info", withEnvParams(listOf(ToolParameter("path", location.path),
                                ToolParameter("info_mode", "manager_size")), if (initial.environment == "recycle") "android" else initial.environment)))
                        } }
                        (result?.result as? com.ai.assistance.operit.core.tools.FileInspectionData)
                            ?.takeIf { result.success && it.directory && it.path == location.path && it.bytes >= 0 }?.bytes
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { AppLogger.e("FileManagerViewModel", "目录大小统计失败", failure); null }
                    // 手动刷新或本地写入可以在扫描挂起期间使结果失效，旧扫描不得重新填回缓存。
                    if (closed || directorySizeInvalidationVersion != invalidationVersion) return@withLock null
                    DirectorySizeSnapshot(directorySizeClock(), bytes).also {
                        directorySizes[location] = it
                        while (directorySizes.size > 256) directorySizes.remove(directorySizes.keys.first())
                    }
                }
            } ?: return
            val current = paneState(pane)
            if (closed || directoryRequestVersions[pane] != version || current.path != initial.path || current.environment != initial.environment) return
            if (file.directoryContentSize != snapshot.bytes || file.directorySizeUnavailable != (snapshot.bytes == null)) {
                updates[file.name] = snapshot
            }
            // 快速缓存命中合并发布；慢扫描完成即展示，不能等所有可见目录都超时后才显示首项。
            if (directorySizeClock() - lastPublishedAt >= 100_000_000L) publishSizeUpdates()
        }
        publishSizeUpdates()
    }

    private fun withDirectorySizes(entries: List<FileItem>, path: String, environment: String?,
        sizes: Map<FileManagerLocation, DirectorySizeSnapshot>): List<FileItem> =
        entries.map { file ->
            if (!file.isDirectory) file else {
                val location = FileManagerLocation(file.fullPath ?: "${path.trimEnd('/')}/${file.name}", environment)
                sizes[location]?.let { snapshot ->
                    file.copy(directoryContentSize = snapshot.bytes, directorySizeUnavailable = snapshot.bytes == null)
                } ?: file
            }
        }

    private fun invalidateDirectorySizes(location: FileManagerLocation) {
        directorySizeInvalidationVersion++
        directorySizes.replaceAll { key, snapshot ->
            val sameEnvironment = key.environment == location.environment ||
                fileManagerIsLocal(key.environment) && fileManagerIsLocal(location.environment)
            val path = location.path.trimEnd('/')
            val cachedPath = key.path.trimEnd('/')
            if (sameEnvironment && (cachedPath == path || cachedPath.startsWith("$path/") || path.startsWith("$cachedPath/")))
                snapshot.copy(needsValidation = true) else snapshot
        }
    }

    // 标签页状态保留既有外部行为，当前活动标签跟随活动窗格路径。
    var tabs = mutableStateListOf(TabItem(initialStoragePath, context.getString(R.string.file_manager_home), null))
    var activeTabIndex by mutableIntStateOf(0)

    // 上下文菜单状态
    var showBottomActionMenu by mutableStateOf(false)
    var contextMenuFile by mutableStateOf<FileItem?>(null)

    /** 底栏只打开动作菜单，不改变两栏选择，也不沿用过期的长按对象。 */
    fun openActionMenu() {
        contextMenuPane = activePane
        contextMenuFile = if (isLoading || error != null) null else selectedFiles.firstOrNull()?.let { selected ->
            files.firstOrNull { it.name == selected.name && it.name != ".." }
        }
        showBottomActionMenu = true
    }
    var contextMenuPane by mutableStateOf(FileManagerPane.LEFT)

    // 对话框状态
    var showNewEntryDialog by mutableStateOf(false)
    var newEntryName by mutableStateOf("")
    var isCreating by mutableStateOf(false)
        private set
    var creationUnknown by mutableStateOf(false)
        private set
    var creationError by mutableStateOf<String?>(null)
    var creationLocation by mutableStateOf<FileManagerLocation?>(null)
        private set
    var showCompressDialog by mutableStateOf(false)
    var compressFileName by mutableStateOf("")

    // 搜索状态
    var history by mutableStateOf(FileManagerHistory())
        private set
    var historyError by mutableStateOf<String?>(null)
        private set
    private var searchDialogLocation: FileManagerLocation? = null
    private var searchDialogPane = FileManagerPane.LEFT
    val searchDialogLocationLabel: String get() = fileManagerLocationLabel(searchDialogLocation ?: FileManagerLocation(currentPath, currentEnvironment))
    val searchDialogPaneLabel: String get() = if (searchDialogPane == FileManagerPane.LEFT) "左列" else "右列"

    private suspend fun saveSearchRecord(record: FileManagerSearchRecord) {
        try { historyStore?.putSearch(record) }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            historyError = "搜索历史保存失败，请检查应用存储空间"
            AppLogger.e("FileManagerHistory", "Search history write failed: ${error.javaClass.simpleName}")
        }
    }
    private suspend fun beginTaskRecord(title: String, source: FileManagerLocation, destination: FileManagerLocation?, total: Int): FileManagerTaskRecord {
        val record = FileManagerTaskRecord(java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), title, source, destination, total)
        saveTaskRecord(record)
        return record
    }
    private suspend fun saveTaskRecord(record: FileManagerTaskRecord) {
        try { historyStore?.putTask(record) }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            historyError = "任务历史保存失败，请检查应用存储空间；文件操作结果请查看当前任务"
            AppLogger.e("FileManagerHistory", "Task history write failed: ${error.javaClass.simpleName}")
        }
    }
    private suspend fun finishTaskRecord(record: FileManagerTaskRecord, results: List<FileManagerTransferItemResult>) =
        saveTaskRecord(record.copy(status = fileManagerTaskStatus(results), results = results, finishedAt = System.currentTimeMillis()))

    fun removeSearchRecord(id: String? = null) = changeHistory { removeSearch(id) }
    fun removeTaskRecord(id: String? = null) = changeHistory { removeTask(id) }
    /** FILE-08: 历史文件损坏或超大时归档原文件并重建空历史，供用户在抽屉确认后恢复写入能力。 */
    fun archiveAndResetCorruptHistory() {
        viewModelScope.launch {
            try {
                val archived = historyStore?.archiveCorruptAndReset()
                historyError = if (archived != null) "原损坏历史已归档至 $archived，已重建空历史" else null
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                historyError = "历史归档重建失败：${error.message ?: "请检查应用存储空间"}"
            }
        }
    }
    private fun changeHistory(action: suspend FileManagerHistoryStore.() -> Unit) {
        viewModelScope.launch {
            try { historyStore?.action(); historyError = null }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                historyError = "历史记录更新失败，请检查应用存储空间"
                AppLogger.e("FileManagerHistory", "History update failed: ${error.javaClass.simpleName}")
            }
        }
    }
    fun openSearchRecord(record: FileManagerSearchRecord) {
        cancelSearch()
        showingSavedSearch = true
        searchOriginPane = activePane
        searchLocation = record.location
        searchDialogLocation = record.location
        searchDialogPane = activePane
        searchForm = record.form
        searchQuery = record.query; searchDialogQuery = record.query
        searchResults.addAll(record.results)
        searchSummary = "保存的结果 · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(record.time))} · ${record.status} · ${fileManagerLocationLabel(record.location)}"
        searchLimitations = record.limitations
        searchError = record.error
        showSearchResultsDialog = true
    }
    fun repeatSavedSearch() { searchFiles(searchDialogQuery, searchDialogLocation, searchDialogPane) }
    fun submitSearchDialog() { searchFiles(searchDialogQuery, searchDialogLocation, searchDialogPane) }
    private var searchJob: Job? = null
    private var searchVersion = 0L
    private var searchLocation: FileManagerLocation? = null
    val searchHasLocalThumbnails: Boolean get() = searchLocation?.let { fileManagerIsLocal(it.environment) } == true
    private var searchOriginPane = FileManagerPane.LEFT
    private var showingSavedSearch = false
    var searchError by mutableStateOf<String?>(null)
        private set
    var searchQuery by mutableStateOf("")
    var isSearching by mutableStateOf(false)
    var searchResults = mutableStateListOf<FileItem>()
    var showSearchDialog by mutableStateOf(false)
    var searchDialogQuery by mutableStateOf("")
    var showSearchResultsDialog by mutableStateOf(false)
    var searchForm by mutableStateOf(FileManagerSearchForm())
    var searchSummary by mutableStateOf("")
        private set
    var searchLimitations by mutableStateOf<List<String>>(emptyList())
        private set
    var isCaseSensitive: Boolean
        get() = searchForm.caseSensitive
        set(value) { searchForm = searchForm.copy(caseSensitive = value) }
    var useWildcard: Boolean
        get() = searchForm.nameMode == FileSearchNameMode.GLOB
        set(value) { searchForm = searchForm.copy(nameMode = if (value) FileSearchNameMode.GLOB else FileSearchNameMode.CONTAINS) }

    fun beginSearchDialog() {
        searchDialogLocation = FileManagerLocation(currentPath, currentEnvironment)
        searchDialogPane = activePane
        searchDialogQuery = searchQuery
        showSearchDialog = true
    }
    fun editSearch() { showSearchResultsDialog = false; showSearchDialog = true }


    private fun paneState(pane: FileManagerPane): FileManagerPaneState =
        if (pane == FileManagerPane.LEFT) leftPane else rightPane

    private fun selectedFilesFor(pane: FileManagerPane): List<FileItem> =
        if (pane == FileManagerPane.LEFT) leftSelectedFiles else rightSelectedFiles

    private fun setSelectedFiles(pane: FileManagerPane, files: List<FileItem>) {
        if (pane == FileManagerPane.LEFT) {
            leftSelectedFiles = files
        } else {
            rightSelectedFiles = files
        }
    }

    private fun selectedFileFor(pane: FileManagerPane): FileItem? =
        if (pane == FileManagerPane.LEFT) leftSelectedFile else rightSelectedFile

    private fun setSelectedFile(pane: FileManagerPane, file: FileItem?) {
        if (pane == FileManagerPane.LEFT) {
            leftSelectedFile = file
        } else {
            rightSelectedFile = file
        }
    }

    private fun selectionAnchorFor(pane: FileManagerPane): String? =
        if (pane == FileManagerPane.LEFT) leftSelectionAnchorName else rightSelectionAnchorName

    private fun setSelectionAnchor(pane: FileManagerPane, name: String?) {
        if (pane == FileManagerPane.LEFT) {
            leftSelectionAnchorName = name
        } else {
            rightSelectionAnchorName = name
        }
    }

    private fun updatePane(
        pane: FileManagerPane,
        transform: (FileManagerPaneState) -> FileManagerPaneState,
    ) {
        if (pane == FileManagerPane.LEFT) {
            leftPane = transform(leftPane)
        } else {
            rightPane = transform(rightPane)
        }
    }

    private fun withEnvParams(
        base: List<ToolParameter>,
        environment: String? = currentEnvironment,
    ): List<ToolParameter> {
        if (environment.isNullOrBlank()) return base
        return base + ToolParameter("environment", environment) +
            if (environment == "linux") listOf(ToolParameter("local_linux_only", "true")) else emptyList()
    }

    fun saveScrollPosition(
        pane: FileManagerPane,
        location: FileManagerLocation,
        position: FileManagerScrollPosition,
        filter: String = paneState(pane).scrollKey,
        presentationVersion: Long = paneState(pane).presentationVersion,
    ) {
        val current = paneState(pane)
        if (current.path != location.path || current.environment != location.environment ||
            current.isLoading || current.error != null || current.scrollKey != filter || current.presentationVersion != presentationVersion
        ) return
        scrollPositions[Triple(pane, location, filter)] = position
    }

    fun scrollPosition(pane: FileManagerPane, location: FileManagerLocation, filter: String = paneState(pane).scrollKey): FileManagerScrollPosition =
        scrollPositions[Triple(pane, location, filter)] ?: FileManagerScrollPosition()

    fun paneCanGoBack(pane: FileManagerPane = activePane): Boolean =
        paneState(pane).backStack.isNotEmpty() || paneState(pane).archive != null

    fun paneCanGoForward(pane: FileManagerPane = activePane): Boolean =
        paneState(pane).forwardStack.isNotEmpty()

    fun activatePane(pane: FileManagerPane) {
        if (activePane != pane) {
            activePane = pane
            // 切换焦点只改变投影，两栏分别保留选择和滑动锚点。
        }
    }

    fun clearActiveSelection() {
        clearPaneSelection(activePane)
    }

    /** 长按菜单的单项选择不继承滑动范围锚点，也不取消已经选择的项目。 */
    fun addSingleSelection(file: FileItem) {
        if (isLoading || error != null || file.name == "..") return
        val currentItem = activePaneState.filesByName[file.name] ?: return
        setSelectionAnchor(activePane, null)
        val selected = selectedFilesFor(activePane)
        if (selected.none { it.name == currentItem.name }) setSelectedFiles(activePane, selected + currentItem)
        setSelectedFile(activePane, null)
    }

    fun clearSelection() {
        clearPaneSelection(FileManagerPane.LEFT)
        clearPaneSelection(FileManagerPane.RIGHT)
    }

    private fun clearPaneSelection(pane: FileManagerPane) {
        setSelectedFile(pane, null)
        setSelectedFiles(pane, emptyList())
        setSelectionAnchor(pane, null)
    }

    fun toggleSelection(file: FileItem) {
        if (isLoading || error != null || file.name == "..") return
        val pane = activePane
        val currentItem = paneState(pane).filesByName[file.name] ?: return
        val current = selectedFilesFor(pane)
        val updated = if (current.any { selected -> selected.name == file.name }) {
            current.filterNot { selected -> selected.name == file.name }
        } else {
            current + currentItem
        }
        setSelectedFiles(pane, updated)
        setSelectedFile(pane, null)
        // 最后一项被点击取消时结束本次选择，下一次滑动不能继承旧区间起点。
        if (updated.isEmpty()) setSelectionAnchor(pane, null)
    }

    /** 首次滑动建立起点；滑动另一项完成区间，之后重新等待下一对起止点。 */
    fun selectFile(file: FileItem) {
        if (isLoading || error != null || file.name == "..") return
        val pane = activePane
        val paneFiles = paneState(pane).files
        val targetIndex = paneFiles.indexOfFirst { candidate -> candidate.name == file.name }
        if (targetIndex < 0) return
        val anchorIndex = selectionAnchorFor(pane)?.let { anchorName ->
            paneFiles.indexOfFirst { candidate -> candidate.name == anchorName }
        }
        if (anchorIndex == null || anchorIndex < 0) {
            setSelectionAnchor(pane, file.name)
            val current = selectedFilesFor(pane)
            if (current.none { selected -> selected.name == file.name }) {
                setSelectedFiles(pane, current + paneFiles[targetIndex])
            }
        } else {
            val rangeStart = minOf(anchorIndex, targetIndex)
            val rangeEnd = maxOf(anchorIndex, targetIndex)
            val range = paneFiles.subList(rangeStart, rangeEnd + 1)
                .filter { candidate -> candidate.name != ".." }
            val current = selectedFilesFor(pane)
            setSelectedFiles(
                pane,
                mergeFileManagerSelection(current, range),
            )
            // 重复滑动起点只保持选中；到达另一项才完成区间并释放起点。
            if (targetIndex != anchorIndex) setSelectionAnchor(pane, null)
        }
        setSelectedFile(pane, null)
    }

    fun invertSelection() {
        if (isLoading || error != null) return
        val names = selectedFiles.map { it.name }.toSet()
        setSelectedFiles(activePane, files.filter { it.name != ".." && it.name !in names })
        setSelectedFile(activePane, null)
        setSelectionAnchor(activePane, null)
    }

    fun selectAll() {
        if (isLoading || error != null) return
        val pane = activePane
        setSelectionAnchor(pane, null)
        setSelectedFiles(pane, paneState(pane).files.filter { file -> file.name != ".." })
        setSelectedFile(pane, null)
    }

    fun applySelection(items: List<FileItem>) {
        if (isLoading || error != null) return
        val pane = activePane
        val available = paneState(pane).filesByName
        val sanitized = items.mapNotNull { candidate ->
            if (candidate.name == "..") null else available[candidate.name]
        }.distinctBy { it.name }
        setSelectionAnchor(pane, null)
        setSelectedFiles(pane, sanitized)
        setSelectedFile(pane, null)
    }

    fun canNavigateUp(pane: FileManagerPane): Boolean =
        paneState(pane).let { fileManagerCanNavigateUp(FileManagerLocation(it.path, it.environment)) }

    private fun reconcileSelection(pane: FileManagerPane, available: Map<String, FileItem>) {
        if (selectedFilesFor(pane).isEmpty() && selectedFileFor(pane) == null && selectionAnchorFor(pane) == null) return
        // 不保留旧 FileItem 元数据，也不能让已隐藏/删除的项目参与下一次批量操作。
        setSelectedFiles(pane, selectedFilesFor(pane).mapNotNull { available[it.name] })
        setSelectedFile(pane, selectedFileFor(pane)?.let { available[it.name] })
        if (selectionAnchorFor(pane) !in available) setSelectionAnchor(pane, null)
    }

    private fun projectPane(pane: FileManagerPane, freezeInteraction: Boolean = true) {
        projectionJobs.remove(pane)?.cancel()
        val ticket = (projectionVersions[pane] ?: 0L) + 1L
        projectionVersions[pane] = ticket
        val request = directoryRequestVersions[pane]
        val state = paneState(pane)
        val hidden = showHiddenFiles
        val systemHidden = showSystemHiddenFiles
        val manuallyHidden = showManuallyHiddenFiles
        val hiddenEntries = manuallyHiddenFiles
        fun publish(projection: FileManagerDirectoryProjection) {
            val current = paneState(pane)
            if (closed || projectionVersions[pane] != ticket || directoryRequestVersions[pane] != request ||
                current.path != state.path || current.environment != state.environment) return
            updatePane(pane) { it.copy(entries = projection.entries, files = projection.files, filesByName = projection.byName,
                folderCount = projection.folderCount, fileCount = projection.fileCount, totalCount = projection.totalCount,
                isLoading = if (it.archive != null) archiveSessions[pane]?.state?.loading == true else pane in directoryReadsPending && it.isLoading) }
            reconcileSelection(pane, projection.byName)
            categoryReveal?.takeIf { it.first == pane && it.second == FileManagerLocation(state.path, state.environment) }?.let { reveal ->
                val index = projection.files.indexOfFirst { it.name == reveal.third }
                if (index >= 0) {
                    categoryReveal = null
                    setSelectedFiles(pane, listOf(projection.files[index]))
                    saveScrollPosition(pane, reveal.second, FileManagerScrollPosition(index, 0))
                }
            }
        }
        if (state.entries.size <= FILE_MANAGER_INLINE_PROJECTION_LIMIT) {
            publish(projectFileManagerDirectory(state, hidden, manuallyHidden, hiddenEntries, systemHidden))
        } else {
            // 大目录计算期间保留旧画面，但冻结基于过期投影的操作。取消和双代际同时保护 A-B-A 导航。
            if (freezeInteraction) updatePane(pane) { it.copy(isLoading = true) }
            projectionJobs[pane] = viewModelScope.launch {
                val projection = withContext(directoryDispatcher) {
                    projectFileManagerDirectory(state, hidden, manuallyHidden, hiddenEntries, systemHidden) { ensureActive() }
                }
                publish(projection)
            }
        }
    }

    fun setDirectoryFilter(query: String) {
        updatePane(activePane) { it.copy(filter = FileManagerFilter(name = query),
            filterDraft = FileManagerFilterDraft(name = query), presentationVersion = it.presentationVersion + 1) }
        projectPane(activePane)
    }

    fun applyDirectoryFilter(pane: FileManagerPane, location: FileManagerLocation, draft: FileManagerFilterDraft) {
        val state = paneState(pane)
        if (state.path != location.path || state.environment != location.environment) return
        val filter = draft.compile()
        updatePane(pane) { it.copy(filter = filter, filterDraft = draft, presentationVersion = it.presentationVersion + 1) }
        projectPane(pane)
    }

    private fun changeSettings(transform: (FileManagerSettings) -> FileManagerSettings) {
        val updated = if (settingsStore != null) {
            settingsStore.update(transform)
            settingsStore.current
        } else transform(FileManagerSettings(showHiddenFiles = showHiddenFiles, showSystemHiddenFiles = showSystemHiddenFiles, sortMode = sortMode, sortDescending = sortDescending, itemSize = itemSize, showManuallyHiddenFiles = showManuallyHiddenFiles, manuallyHiddenFiles = manuallyHiddenFiles))
        applySettings(updated)
    }

    private fun applySettings(settings: FileManagerSettings) {
        categoryCatalog.updateDisplayPolicy(settings)
        val hiddenChanged = showHiddenFiles != settings.showHiddenFiles ||
            showSystemHiddenFiles != settings.showSystemHiddenFiles ||
            showManuallyHiddenFiles != settings.showManuallyHiddenFiles || manuallyHiddenFiles != settings.manuallyHiddenFiles
        showHiddenFiles = settings.showHiddenFiles
        showSystemHiddenFiles = settings.showSystemHiddenFiles
        showManuallyHiddenFiles = settings.showManuallyHiddenFiles
        manuallyHiddenFiles = settings.manuallyHiddenFiles
        itemSize = settings.itemSize
        // 当前路径覆盖优先；全局变更只影响未覆盖路径，不触发额外文件 IO。
        FileManagerPane.entries.forEach { pane ->
            val state = paneState(pane)
            val local = settings.folderSort(state.path, state.environment)
            val mode = local?.mode ?: settings.sortMode
            val descending = local?.descending ?: settings.sortDescending
            if (state.sortMode != mode || state.sortDescending != descending) {
                updatePane(pane) { it.copy(sortMode = mode, sortDescending = descending) }
                projectPane(pane)
            } else if (hiddenChanged) projectPane(pane)
        }
    }

    fun toggleHiddenFiles() = changeSettings { it.copy(showHiddenFiles = !it.showHiddenFiles) }

    fun setShowDotHidden(show: Boolean) = changeSettings { it.copy(showHiddenFiles = show) }
    fun setShowSystemHidden(show: Boolean) = changeSettings { it.copy(showSystemHiddenFiles = show) }
    fun setShowManuallyHidden(show: Boolean) = changeSettings { it.copy(showManuallyHiddenFiles = show) }

    fun hideSelectedFiles() {
        val state = paneState(activePane)
        if (isWriting || state.environment == "recycle") return
        val additions = selectedFilesFor(activePane).filter { it.name != ".." }.map {
            FileManagerHiddenEntry(it.fullPath ?: "${state.path.trimEnd('/')}/${it.name}", state.environment)
        }
        changeSettings { it.copy(manuallyHiddenFiles = it.manuallyHiddenFiles + additions, showManuallyHiddenFiles = false) }
    }

    fun editHiddenEntry(original: FileManagerHiddenEntry, path: String) {
        require(path.startsWith('/') && path.split('/').none { it == "." || it == ".." || it.contains('\u0000') }) {
            "请输入具体项目的绝对路径，不使用 . 或 .."
        }
        val normalized = "/" + path.split('/').filter { it.isNotEmpty() }.joinToString("/")
        require(normalized.length > 1) { "请选择具体文件或文件夹，不能隐藏整个根目录" }
        if (original !in manuallyHiddenFiles) return
        changeSettings { it.copy(manuallyHiddenFiles = it.manuallyHiddenFiles - original + original.copy(path = normalized)) }
    }

    fun removeHiddenEntry(entry: FileManagerHiddenEntry) = changeSettings { it.copy(manuallyHiddenFiles = it.manuallyHiddenFiles - entry) }

    fun cycleSortMode() = selectSortMode(FileManagerSortMode.entries[(sortMode.ordinal + 1) % FileManagerSortMode.entries.size])

    // 快捷排序作用于当前所在目录，和抽屉里「仅应用于此文件夹」保持同一语义，不改动全局默认。
    fun selectSortMode(mode: FileManagerSortMode) {
        if (sortMode == mode) return
        applySort(activePane, mode, mode != FileManagerSortMode.NAME, folderOnly = true)
    }

    fun toggleSortDirection() {
        applySort(activePane, sortMode, !sortDescending, folderOnly = true)
    }

    fun hasFolderSort(location: FileManagerLocation): Boolean =
        settingsStore?.current?.folderSort(location.path, location.environment) != null

    fun resetFolderSort(pane: FileManagerPane, location: FileManagerLocation) {
        val state = paneState(pane)
        if (state.path != location.path || state.environment != location.environment) return
        changeSettings { settings -> settings.copy(folderSorts = settings.folderSorts.filterNot { it.matches(location.path, location.environment) }) }
    }

    fun applySort(pane: FileManagerPane, mode: FileManagerSortMode, descending: Boolean,
        folderOnly: Boolean,
        location: FileManagerLocation = FileManagerLocation(paneState(pane).path, paneState(pane).environment),
    ) {
        val state = paneState(pane)
        if (state.path != location.path || state.environment != location.environment) return
        if (settingsStore != null) changeSettings { it.withSort(location.path, location.environment, mode, descending, folderOnly) }
        else {
            updatePane(pane) { it.copy(sortMode = mode, sortDescending = descending) }
            projectPane(pane)
        }
    }

    fun refreshPane(pane: FileManagerPane = activePane) {
        val state = paneState(pane)
        if (closed || state.isLoading || state.refreshing) return
        invalidateDirectorySizes(FileManagerLocation(state.path, state.environment))
        loadPaneDirectory(pane, background = true, manualRefresh = true)
    }

    /** 对调完整会话投影；旧请求仍属于物理栏，必须先作废，迟到结果不能串栏。 */
    fun swapPanes() {
        if (isWriting) return
        val loading = FileManagerPane.entries.associateWith { paneState(it).isLoading || directoryJobs[it]?.isActive == true }
        FileManagerPane.entries.forEach { pane ->
            directoryRequestVersions[pane] = (directoryRequestVersions[pane] ?: 0) + 1
            directoryJobs.remove(pane)?.cancel()
            projectionJobs.remove(pane)?.cancel()
            directoryReadsPending.remove(pane)
        }
        val oldLeft = leftPane
        val leftArchive = archiveSessions.remove(FileManagerPane.LEFT)
        val rightArchive = archiveSessions.remove(FileManagerPane.RIGHT)
        if (rightArchive != null) archiveSessions[FileManagerPane.LEFT] = rightArchive
        if (leftArchive != null) archiveSessions[FileManagerPane.RIGHT] = leftArchive
        leftPane = rightPane.copy(refreshing = false, presentationVersion = oldLeft.presentationVersion + 1)
        rightPane = oldLeft.copy(refreshing = false, presentationVersion = rightPane.presentationVersion + 1)
        val selected = leftSelectedFiles; leftSelectedFiles = rightSelectedFiles; rightSelectedFiles = selected
        val single = leftSelectedFile; leftSelectedFile = rightSelectedFile; rightSelectedFile = single
        val anchor = leftSelectionAnchorName; leftSelectionAnchorName = rightSelectionAnchorName; rightSelectionAnchorName = anchor
        val positions = scrollPositions.toMap(); scrollPositions.clear()
        positions.forEach { (key, value) -> scrollPositions[Triple(otherPane(key.first), key.second, key.third)] = value }
        activePane = otherPane(activePane)
        contextMenuPane = otherPane(contextMenuPane)
        searchOriginPane = otherPane(searchOriginPane)
        searchDialogPane = otherPane(searchDialogPane)
        categoryLocationEntry = categoryLocationEntry?.let { otherPane(it.first) to it.second }
        categoryReveal = categoryReveal?.let { Triple(otherPane(it.first), it.second, it.third) }
        networkRefreshTimes.clear()
        FileManagerPane.entries.forEach { pane -> if (loading[otherPane(pane)] == true) loadPaneDirectory(pane, background = !paneState(pane).isLoading) }
        syncActiveTab(activePane)
    }

    private fun otherPane(pane: FileManagerPane) = if (pane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT

    /** 将活动窗格的位置复制给另一栏；焦点和两栏既有内容不交换。 */
    fun mirrorActivePaneToOther() {
        val sourcePane = activePane
        val targetPane = if (sourcePane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT
        val source = paneState(sourcePane)
        navigatePaneTo(targetPane, source.path, source.environment, recordHistory = true, archive = source.archive)
    }

    // 取消负责及时停止工作，代际校验负责拒绝同路径刷新或 A-B-A 导航中晚到的结果。
    /** 前台自动刷新复用原请求代际；不取消正在加载的目录、不在写入中重复扫描。 */
    private val networkRefreshTimes = mutableMapOf<FileManagerPane, Long>()
    fun refreshVisibleDirectories() {
        if (closed || isWriting || showBottomActionMenu) return
        FileManagerPane.entries.forEach { pane ->
            if (paneState(pane).archive != null) return@forEach
            val paneEnv = paneState(pane).environment
            if (paneEnv?.startsWith("network:") == true || fileManagerIsSandbox(paneEnv)) {
                val now = System.nanoTime()
                if (now - (networkRefreshTimes[pane] ?: 0L) < 30_000_000_000L) return@forEach
                networkRefreshTimes[pane] = now
            }
            if (directoryJobs[pane]?.isActive != true) loadPaneDirectory(pane, background = true)
        }
    }

    fun loadPaneDirectory(
        pane: FileManagerPane,
        path: String = paneState(pane).path,
        environment: String? = paneState(pane).environment,
        postLoadError: String? = null,
        background: Boolean = false,
        manualRefresh: Boolean = false,
    ) {
        val archive = paneState(pane).archive
        if (archive != null && path == archive.displayPath && environment == "archive") {
            directoryJobs.remove(pane)?.cancel()
            projectionJobs.remove(pane)?.cancel()
            directoryReadsPending.remove(pane)
            directoryRequestVersions[pane] = (directoryRequestVersions[pane] ?: 0L) + 1L
            archiveSessionFor(pane).open(archive, refresh = manualRefresh)
            return
        }
        if (environment == "archive") { openError = "归档位置已失效，请从原目录重新打开压缩包"; return }
        projectionJobs.remove(pane)?.cancel()
        directoryJobs.remove(pane)?.cancel()
        startedPanes.add(pane)
        val requestVersion = (directoryRequestVersions[pane] ?: 0L) + 1L
        directoryRequestVersions[pane] = requestVersion
        directoryReadsPending.add(pane)
        settingsStore?.current?.let { settings ->
            val local = settings.folderSort(path, environment)
            updatePane(pane) { it.copy(sortMode = local?.mode ?: settings.sortMode, sortDescending = local?.descending ?: settings.sortDescending) }
        }
        updatePane(pane) { it.copy(refreshing = manualRefresh) }
        if (!background) updatePane(pane) { state -> state.copy(isLoading = true, error = null) }
        directoryJobs[pane] = viewModelScope.launch {
            withContext(directoryDispatcher) {
                try {
                    val listFilesTool =
                        AITool(
                            name = "list_files",
                            parameters = withEnvParams(
                                listOf(ToolParameter("path", path)),
                                environment,
                            ),
                        )
                    AppLogger.d("ToolboxFileManager", "Loading directory pane=$pane request=$requestVersion")
                    val result = if (environment == "recycle") null else executeDirectoryTool(listFilesTool)
                    AppLogger.d(
                        "ToolboxFileManager",
                        "Directory result pane=$pane request=$requestVersion success=${result?.success}",
                    )
                    // 文件 stat、条目转换及排序全部留在后台，Main 只接收完成后的列表快照。
                    val visibleFiles =
                        if (environment == "recycle") {
                            readRecycleEntries()
                        } else if (result?.success == true) {
                            val directoryListing = result.result as DirectoryListingData
                            val noMedia = (environment.isNullOrBlank() || environment == "android") &&
                                fileManagerDirectoryHasNoMedia(File(path))
                            val fileList = directoryListing.entries.map { entry ->
                                ensureActive()
                                val localTimestamp = entry.lastModifiedEpochMillis ?: if (environment == null) {
                                    File(path, entry.name).lastModified()
                                } else {
                                    0L
                                }
                                val rawTimestamp = entry.lastModified.toLongOrNull()?.let { raw ->
                                    if (raw in 1L..10_000_000_000L) raw * 1000L else raw
                                } ?: 0L
                                FileItem(
                                    name = entry.name,
                                    isDirectory = entry.isDirectory,
                                    size = entry.size,
                                    lastModified = localTimestamp.takeIf { it > 0L } ?: rawTimestamp,
                                    lastModifiedLabel = entry.lastModified,
                                    noMedia = noMedia,
                                )
                            }
                            fileList
                        } else {
                            null
                        }
                    ensureActive()
                    val sizes = withContext(Dispatchers.Main) { directorySizes.toMap() }
                    val sizedFiles = visibleFiles?.let { withDirectorySizes(it, path, environment, sizes) }
                    withContext(Dispatchers.Main) publish@{
                        val state = paneState(pane)
                        if (directoryRequestVersions[pane] != requestVersion ||
                            state.path != path || state.environment != environment
                        ) return@publish
                        directoryReadsPending.remove(pane)
                        if (sizedFiles != null) {
                            // 新目录快照必须带回已知大小，否则每次自动刷新都会短暂显示“大小 —”。
                            updatePane(pane) { current ->
                                current.copy(
                                    entries = sizedFiles,
                                    directoryRevision = current.directoryRevision + 1,
                                    refreshing = false,
                                    error = postLoadError,
                                )
                            }
                            projectPane(pane, freezeInteraction = state.isLoading)
                        } else {
                            clearPaneSelection(pane)
                            updatePane(pane) { current ->
                                current.copy(
                                    isLoading = false,
                                    refreshing = false,
                                    error = result?.error ?: context.getString(R.string.file_manager_operation_failed),
                                )
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e("FileManagerViewModel", "Error loading directory", e)
                    withContext(Dispatchers.Main) {
                        if (directoryRequestVersions[pane] == requestVersion && paneState(pane).path == path && paneState(pane).environment == environment) {
                            directoryReadsPending.remove(pane)
                            clearPaneSelection(pane)
                        }
                        updatePane(pane) { current ->
                            if (directoryRequestVersions[pane] != requestVersion ||
                                current.path != path || current.environment != environment
                            ) {
                                current
                            } else {
                                current.copy(
                                    isLoading = false,
                                    refreshing = false,
                                    error = "Error: ${e.message}",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun loadCurrentDirectory(
        path: String = currentPath,
        environment: String? = currentEnvironment,
    ) {
        loadPaneDirectory(activePane, path, environment)
    }

    private fun navigatePaneTo(
        pane: FileManagerPane,
        path: String,
        environment: String?,
        recordHistory: Boolean,
        archive: FileManagerArchiveLocation? = null,
    ) {
        if (categoryReveal?.first == pane) categoryReveal = null
        val current = paneState(pane)
        if (current.path == path && current.environment == environment && current.archive == archive) {
            loadPaneDirectory(pane, path, environment)
            return
        }
        clearPaneSelection(pane)
        val location = paneLocation(current)
        if (archive == null) archiveSessions[pane]?.close()
        updatePane(pane) {
            it.copy(
                path = path,
                environment = environment,
                archive = archive,
                files = emptyList(),
                entries = emptyList(),
                folderCount = 0, fileCount = 0, totalCount = 0, filesByName = emptyMap(),
                filter = FileManagerFilter(), filterDraft = FileManagerFilterDraft(),
                backStack = if (recordHistory) it.backStack + location else it.backStack,
                forwardStack = if (recordHistory) emptyList() else it.forwardStack,
                error = null,
            )
        }
        syncActiveTab(pane)
        loadPaneDirectory(pane, path, environment)
    }

    fun navigateToDirectory(dir: FileItem) {
        if (!dir.isDirectory) return
        if (dir.name == "..") {
            navigateUp()
            return
        }
        activePaneState.archive?.let { archive ->
            if (activePaneState.filesByName[dir.name]?.isDirectory != true) return
            navigateArchive(activePane, archive.copy(directory = listOf(archive.directory, dir.name).filter { it.isNotEmpty() }.joinToString("/")))
            return
        }
        navigatePaneTo(
            pane = activePane,
            path = fileManagerJoinPath(currentPath, dir.name),
            environment = currentEnvironment,
            recordHistory = true,
        )
    }

    // 向上按钮到达手机存储初始目录后不再截断，继续沿目录树向上直到系统根目录 "/"。
    fun navigateUp(): Boolean {
        if (isRecycleBin) return navigateBackDirectory()
        val state = paneState(activePane)
        state.archive?.let { archive ->
            when {
                archive.directory.isNotEmpty() -> navigateArchive(activePane, archive.copy(directory = archive.directory.substringBeforeLast('/', "")))
                archive.parent != null -> navigateArchive(activePane, archive.parent)
                else -> navigatePaneTo(activePane, archive.outputLocation.path, archive.outputLocation.environment, recordHistory = true)
            }
            return true
        }
        val parentPath = fileManagerParentPath(state.path) ?: return false
        navigatePaneTo(activePane, parentPath, state.environment, recordHistory = true)
        return true
    }

    fun navigateBack(returnToCategory: Boolean = false): Boolean {
        if (leftSelectedFiles.isNotEmpty() || rightSelectedFiles.isNotEmpty() ||
            leftSelectedFile != null || rightSelectedFile != null
        ) {
            // 有选择时首次 Back 只清空选择，不改变目录或筛选。
            clearSelection()
            return true
        }
        if (activePaneState.hasFilter) {
            setDirectoryFilter("")
            return true
        }
        if (isSearching || showSearchResultsDialog) {
            cancelSearch()
            return true
        }
        if (returnToCategory && categoryLocationEntry ==
            (activePane to paneLocation(activePaneState))) return false
        return navigateBackDirectory()
    }

    /** 底栏方向键只负责目录历史，不改变系统 Back 的选择取消语义。 */
    fun navigateBackDirectory(): Boolean {
        val pane = activePane
        val state = paneState(pane)
        when (fileManagerBackAction(state, initialStoragePath)) {
            FileManagerBackAction.EXIT -> return false
            FileManagerBackAction.INITIAL_STORAGE -> {
                navigatePaneTo(pane, initialStoragePath, null, recordHistory = false)
                return true
            }
            else -> Unit
        }
        val previous = state.backStack.lastOrNull()
        if (previous == null) {
            return navigateUp()
        }
        val current = paneLocation(state)
        clearPaneSelection(pane)
        if (previous.archive == null) archiveSessions[pane]?.close()
        updatePane(pane) {
            it.copy(
                path = previous.path,
                environment = previous.environment,
                archive = previous.archive,
                files = emptyList(),
                entries = emptyList(),
                folderCount = 0, fileCount = 0, totalCount = 0, filesByName = emptyMap(),
                filter = FileManagerFilter(), filterDraft = FileManagerFilterDraft(),
                backStack = it.backStack.dropLast(1),
                forwardStack = it.forwardStack + current,
                error = null,
            )
        }
        syncActiveTab(pane)
        loadPaneDirectory(pane, previous.path, previous.environment)
        return true
    }

    fun navigateForward(): Boolean {
        val pane = activePane
        val state = paneState(pane)
        val next = state.forwardStack.lastOrNull() ?: return false
        val current = paneLocation(state)
        clearPaneSelection(pane)
        if (next.archive == null) archiveSessions[pane]?.close()
        updatePane(pane) {
            it.copy(
                path = next.path,
                environment = next.environment,
                archive = next.archive,
                files = emptyList(),
                entries = emptyList(),
                folderCount = 0, fileCount = 0, totalCount = 0, filesByName = emptyMap(),
                filter = FileManagerFilter(), filterDraft = FileManagerFilterDraft(),
                backStack = it.backStack + current,
                forwardStack = it.forwardStack.dropLast(1),
                error = null,
            )
        }
        syncActiveTab(pane)
        loadPaneDirectory(pane, next.path, next.environment)
        return true
    }

    fun navigateToPath(path: String, environment: String? = currentEnvironment) {
        if (path.isEmpty()) return
        if (environment == "archive") {
            val archive = activePaneState.archive ?: return
            // 内层包的路径栏也能回到外层包；不能把外层虚拟路径交给真实目录工具。
            val target = generateSequence(archive) { it.parent }.firstOrNull {
                val root = it.copy(directory = "").displayPath
                path == root.trimEnd('/') || path.startsWith(root)
            }
            if (target != null) {
                val root = target.copy(directory = "").displayPath
                val directory = if (path == root.trimEnd('/')) "" else path.removePrefix(root).trim('/')
                if (directory.split('/').any { it == "." || it == ".." }) { openError = "请输入归档内的有效目录"; return }
                navigateArchive(activePane, target.copy(directory = directory))
            } else {
                navigateToPath(path, archive.outputLocation.environment)
            }
            return
        }
        if (environment == "recycle" && path != "/回收站") {
            openError = "回收站只提供恢复与彻底删除。浏览普通目录请先从存储抽屉切换位置。"
            return
        }
        val trimmedInput = path.trim()
        val unwrappedPath = if (trimmedInput.startsWith("file://", ignoreCase = true)) {
            runCatching { java.net.URI(trimmedInput.replace(" ", "%20")).path }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: ("/" + trimmedInput.substringAfter("file://").trimStart('/'))
        } else {
            trimmedInput
        }
        val absolutePath = when {
            unwrappedPath.startsWith("/") || unwrappedPath.startsWith("~") -> unwrappedPath
            else -> "/$unwrappedPath"
        }
        val normalizedPath = when {
            absolutePath == "/" -> "/"
            absolutePath.endsWith("/") -> absolutePath.dropLast(1)
            else -> absolutePath
        }
        navigatePaneTo(activePane, normalizedPath, environment, recordHistory = true)
    }

    private fun syncActiveTab(pane: FileManagerPane) {
        if (pane != activePane || activeTabIndex !in tabs.indices) return
        val state = paneState(pane)
        val updatedTabs = tabs.toMutableList()
        updatedTabs[activeTabIndex] = updatedTabs[activeTabIndex].copy(
            path = state.path,
            environment = state.environment,
            archive = state.archive,
        )
        tabs.clear()
        tabs.addAll(updatedTabs)
    }

    fun addTab(
        path: String = initialStoragePath,
        title: String = context.getString(R.string.file_manager_new_tab),
    ) {
        tabs.add(TabItem(path, title, null))
        activeTabIndex = tabs.size - 1
        navigatePaneTo(activePane, path, null, recordHistory = true)
    }

    fun closeTab(index: Int) {
        if (tabs.size <= 1 || index !in tabs.indices) return
        tabs.removeAt(index)
        activeTabIndex = activeTabIndex.coerceAtMost(tabs.lastIndex)
        val tab = tabs[activeTabIndex]
        navigatePaneTo(activePane, tab.path, tab.environment, recordHistory = true, archive = tab.archive)
    }

    fun switchTab(index: Int) {
        if (index !in tabs.indices) return
        activeTabIndex = index
        val tab = tabs[index]
        navigatePaneTo(activePane, tab.path, tab.environment, recordHistory = true, archive = tab.archive)
    }

    fun createNewFolder(folderName: String) = createEntry(folderName, directory = true)

    fun createNewFile(fileName: String) = createEntry(fileName, directory = false)

    fun beginCreateEntry() {
        if (!canCreateHere) return
        creationLocation = FileManagerLocation(currentPath, currentEnvironment)
        newEntryName = ""
        creationError = null
        creationUnknown = false
        showNewEntryDialog = true
    }

    fun dismissCreateEntry() {
        if (isCreating) return
        if (creationUnknown) creationLocation?.let(::refreshLocation)
        showNewEntryDialog = false
        creationLocation = null
    }

    private fun createEntry(name: String, directory: Boolean) {
        if (isWriting || creationUnknown || closed) return
        creationError = fileManagerNameError(name)
        if (creationError != null) return
        val location = creationLocation ?: FileManagerLocation(currentPath, currentEnvironment)
        if (location.environment == "archive" || location.archive != null) { creationError = "压缩包内不能新建项目，请先解压"; return }
        if (location.environment == "recycle") { creationError = "回收站不能新建项目"; return }
        creationLocation = location
        isCreating = true
        creationError = null
        viewModelScope.launch {
            // 已经提交的创建不能因页面清理丢失终态，更不能把未知结果展示为可安全重试。
            withContext(NonCancellable) {
                val taskRecord = beginTaskRecord(if (directory) "新建文件夹" else "新建文件", location, location, 1)
                var outcome = FileManagerTransferOutcome.UNKNOWN
                try {
                    val parameters = listOf(
                        ToolParameter("path", fileManagerJoinPath(location.path, name)),
                        ToolParameter("create_mode", "no_replace"),
                    )
                    val result = withContext(directoryDispatcher) {
                        executeDirectoryTool(AITool(
                            name = if (directory) "make_directory" else "create_file",
                            parameters = withEnvParams(parameters, location.environment),
                        ))
                    }
                    // FILE-09: 与批量写操作保持同一结构化终态校验，防止外层/内层状态矛盾或携带残留被当作成功。
                    val operation = result.result as? FileOperationData
                    outcome = when {
                        operation != null && (operation.stagingPath != null || result.success != operation.successful) -> FileManagerTransferOutcome.UNKNOWN
                        result.success -> FileManagerTransferOutcome.COMPLETED
                        else -> FileManagerTransferOutcome.FAILED
                    }
                    if (outcome == FileManagerTransferOutcome.COMPLETED) {
                        showNewEntryDialog = false
                        creationLocation = null
                    } else if (outcome == FileManagerTransferOutcome.UNKNOWN) {
                        creationUnknown = true
                        creationError = result.error?.takeIf { it.isNotBlank() }
                            ?: operation?.details?.takeIf { it.isNotBlank() }
                            ?: "创建结果未确认，请关闭并检查目录；不会自动重试"
                    } else {
                        creationError = result.error?.takeIf { it.isNotBlank() } ?: "创建失败，请检查名称和访问权限"
                    }
                } catch (e: Exception) {
                    AppLogger.e("FileManagerViewModel", "Create result unavailable: ${e.javaClass.simpleName}")
                    creationUnknown = true
                    creationError = "创建结果未确认，请关闭并检查目录；不会自动重试"
                } finally {
                    finishTaskRecord(taskRecord, listOf(FileManagerTransferItemResult(name, outcome, creationError, fileManagerJoinPath(location.path, name))))
                    isCreating = false
                    if (!closed) {
                        categoryCatalog.invalidate()
                        refreshLocation(location)
                    }
                }
            }
        }
    }

    fun cancelSearch() {
        searchVersion++
        searchJob?.cancel()
        searchJob = null
        isSearching = false
        searchError = null
        searchResults.clear()
        showSearchResultsDialog = false
        searchLocation = null
        searchSummary = ""
        searchLimitations = emptyList()
        showingSavedSearch = false
    }

    fun searchFiles(query: String, requestedLocation: FileManagerLocation? = null, requestedPane: FileManagerPane = activePane) {
        if ((if (requestedLocation != null) requestedLocation.environment else currentEnvironment) == "archive") {
            openError = "归档内请使用顶栏筛选搜索当前目录；递归与内容搜索请先解压。"
            return
        }
        val options = try { searchForm.options(query) } catch (failure: IllegalArgumentException) {
            searchError = failure.message; return
        }
        cancelSearch()
        val version = searchVersion
        val location = requestedLocation ?: FileManagerLocation(currentPath, currentEnvironment)
        val originPane = requestedPane
        val submittedForm = searchForm
        searchDialogLocation = location; searchDialogPane = originPane
        val local = location.environment.isNullOrBlank() || location.environment == "android"
        searchQuery = query
        searchDialogQuery = query
        searchLocation = location
        searchOriginPane = originPane
        searchSummary = "${if (options.recursive) "包含子目录" else "仅当前目录"} · ${location.path}"
        isSearching = true
        showSearchResultsDialog = true
        searchJob = viewModelScope.launch {
            var record = FileManagerSearchRecord(java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), query, submittedForm, location)
            try {
                saveSearchRecord(record)
                val result = withContext(directoryDispatcher) {
                    // 远端/SAF 保留既有名称搜索；未实现的高级条件明确拒绝，不忽略条件返回伪匹配。
                    if (!local) require(options.content.isEmpty() && options.minimumBytes == null && options.maximumBytes == null &&
                        options.modifiedAfter == null && options.modifiedBefore == null && options.nameMode != FileSearchNameMode.REGEX) {
                        "此位置暂仅支持名称搜索；大小、时间、内容和正则请使用手机存储"
                    }
                    val parameters = if (local) listOf(ToolParameter("path", location.path),
                        ToolParameter("search_mode", "manager"), ToolParameter("search_options", Json.encodeToString(options)))
                    else listOf(ToolParameter("path", location.path),
                        ToolParameter("pattern", if (options.nameMode == FileSearchNameMode.GLOB) query else "*$query*"),
                        ToolParameter("case_insensitive", (!options.caseSensitive).toString()),
                        ToolParameter("max_depth", if (options.recursive) "-1" else "0"))
                    executeDirectoryTool(AITool("find_files", withEnvParams(parameters, location.environment)))
                }
                ensureActive()
                if (version != searchVersion || closed) return@launch
                check(result.success) { result.error ?: "搜索失败" }
                val data = result.result
                if (data is FileSearchData) {
                    searchSummary += " · 扫描 ${data.scanned} 项 · 跳过 ${data.skipped} 项"
                    searchLimitations = data.limitations
                }
                val hiddenMatcher = FileManagerHiddenPathMatcher(
                    if (showManuallyHiddenFiles || location.environment == "recycle") emptySet() else manuallyHiddenFiles, location.environment)
                val displayedFiles = withContext(directoryDispatcher) {
                    val files = when (data) {
                        is FileSearchData -> {
                            data.entries.distinctBy { it.path }.map {
                                ensureActive()
                                FileItem(it.path.substringAfterLast('/'), it.directory, size = it.size, lastModified = it.modified, fullPath = it.path)
                            }
                        }
                        is FindFilesResultData -> data.files.distinct().filter { path ->
                            options.includeHidden || path.removePrefix(location.path).split('/').none { it.startsWith('.') && it.isNotEmpty() }
                        }.map { FileItem(it.substringAfterLast('/'), isDirectory = false, fullPath = it) }
                        else -> error("搜索结果格式无效")
                    }
                    files.filter { file ->
                        ensureActive()
                        !hiddenMatcher.contains(file.fullPath ?: "${location.path.trimEnd('/')}/${file.name}")
                    }
                }
                if (version != searchVersion || closed) return@launch
                searchResults.addAll(displayedFiles)
                record = record.copy(results = displayedFiles, total = displayedFiles.size, status = if (searchLimitations.isEmpty()) "完成" else "部分结果",
                    summary = searchSummary, limitations = searchLimitations)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (version == searchVersion && !closed) {
                    AppLogger.e("FileManagerViewModel", "Search failed: ${failure.javaClass.simpleName}")
                    searchError = failure.message ?: "搜索失败，请检查位置和权限"
                    record = record.copy(status = "失败", error = searchError)
                }
            } finally {
                if (record.status == "搜索中") record = record.copy(status = "已取消")
                withContext(NonCancellable) { saveSearchRecord(record) }
                if (version == searchVersion) isSearching = false
            }
        }
    }

    fun navigateToFileDirectory(filePath: String) {
        val location = searchLocation ?: return
        val result = searchResults.firstOrNull { it.fullPath == filePath } ?: return
        if (showingSavedSearch) {
            val version = searchVersion
            val origin = searchOriginPane
            val parent = filePath.substringBeforeLast('/').ifBlank { "/" }
            if (isSearching) return
            isSearching = true
            searchJob = viewModelScope.launch {
                try {
                    val response = withContext(directoryDispatcher) { executeDirectoryTool(AITool("list_files",
                        withEnvParams(listOf(ToolParameter("path", parent)), location.environment))) }
                    if (version != searchVersion || closed) return@launch
                    check(response.success) { response.error ?: "无法核对保存结果，请检查存储与权限" }
                    val current = (response.result as? DirectoryListingData)?.entries?.firstOrNull { it.name == result.name }
                    check(current != null && current.isDirectory == result.isDirectory) { "此搜索结果已失效或类型改变，请重新搜索" }
                    showingSavedSearch = false
                    isSearching = false
                    searchOriginPane = origin
                    navigateToFileDirectory(filePath)
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    if (version == searchVersion) searchError = failure.message ?: "无法核对保存结果"
                } finally { if (version == searchVersion) isSearching = false }
            }
            return
        }
        // 结果属于原搜索环境；切换活动栏后也不能把 SAF/Linux 路径当作手机路径。
        val directoryPath = if (result.isDirectory) filePath else filePath.substringBeforeLast('/').ifBlank { "/" }
        activatePane(searchOriginPane)
        navigatePaneTo(searchOriginPane, directoryPath, location.environment, recordHistory = true)
        // 用户明确选择了隐藏搜索结果，定位时需同步可见性，否则名称筛选后会得到空列表。
        if (!result.isDirectory && result.name.startsWith('.') && !showHiddenFiles) toggleHiddenFiles()
        if (!showManuallyHiddenFiles && manuallyHiddenFiles.any { it.contains(filePath, location.environment) }) setShowManuallyHidden(true)
        if (!result.isDirectory) setDirectoryFilter(result.name)
        cancelSearch()
    }

    private var clipboardVersion = 0L

    fun setClipboard(files: List<FileItem>, isCut: Boolean) {
        if (isBrowsingArchive) { openError = "请先解压到目标目录，再复制或移动其中的文件"; return }
        clipboardVersion++
        clipboardFiles.clear()
        clipboardFiles.addAll(files.filter { it.name != ".." })
        clipboardSourcePath = currentPath
        clipboardSourceEnvironment = currentEnvironment
        isCutOperation = isCut
    }

    fun clearClipboard() {
        clipboardVersion++
        clipboardFiles.clear()
        clipboardSourcePath = null
        clipboardSourceEnvironment = null
        isCutOperation = false
    }

    fun beginCopySelection() {
        if (isLoading || error != null || selectedFiles.isEmpty()) return
        setClipboard(selectedFiles.toList(), isCut = false)
        clearPaneSelection(activePane)
    }

    fun beginCopyContextItem() {
        val file = contextMenuFile ?: return
        activatePane(contextMenuPane)
        setClipboard(listOf(file), isCut = false)
        showBottomActionMenu = false
    }

    fun requestPaste() {
        if (!canCreateHere || clipboardFiles.isEmpty()) return
        val source = clipboardSourcePath ?: return
        pendingCopy = FileManagerCopyRequest(clipboardFiles.toList(),
            FileManagerLocation(source, clipboardSourceEnvironment), FileManagerLocation(currentPath, currentEnvironment), isCutOperation, clipboardVersion)
    }

    fun dismissPaste() { pendingCopy = null }

    fun confirmPaste() {
        val request = pendingCopy ?: return
        if (isWriting || fileManagerTransferError(request) != null) return
        pendingCopy = null
        startCopy(request)
    }

    /** 兼容内部调用；UI 必须先 requestPaste 展示固定来源与目标。 */
    fun pasteFiles() {
        if (transferState.running || clipboardFiles.isEmpty()) return
        val source = clipboardSourcePath ?: return
        startCopy(FileManagerCopyRequest(clipboardFiles.toList(),
            FileManagerLocation(source, clipboardSourceEnvironment), FileManagerLocation(currentPath, currentEnvironment), isCutOperation, clipboardVersion))
    }

    fun stopTransferAfterCurrent() {
        if (!transferState.running) return
        transferState = transferState.copy(stopRequested = true)
        // 等待冲突时没有正在写的项目，可立即停止；已提交工具必须等待真实结果。
        conflictDecision?.complete(null)
    }

    fun openTransferDestination() {
        if (transferState.running) return
        val destination = transferState.destination ?: return
        showTransferDetails = false
        navigateToPath(destination.path, destination.environment)
    }

    fun resolveCopyConflict(newName: String?) {
        if (newName != null && fileManagerNameError(newName) != null) return
        val conflict = copyConflict ?: return
        resolveTransferConflict(conflict.id, FileManagerConflictDecision(
            if (newName == null) FileManagerConflictAction.SKIP else FileManagerConflictAction.KEEP_BOTH, newName = newName))
    }

    fun resolveTransferConflict(id: Long, decision: FileManagerConflictDecision) {
        val conflict = copyConflict ?: return
        if (conflict.id != id || transferState.stopRequested ||
            (decision.action == FileManagerConflictAction.REPLACE && !conflict.canReplace) ||
            (decision.newName != null && fileManagerNameError(decision.newName) != null)) return
        conflictDecision?.complete(decision)
    }

    private fun startCopy(request: FileManagerCopyRequest) {
        if (isWriting || closed) return
        val batch = request.files.filter { it.name != ".." }.distinctBy { it.name }
        if (batch.isEmpty()) return
        fileManagerTransferError(request)?.let { openError = it; return }
        val clipboardAtStart = request.clipboardVersion
        transferState = FileManagerTransferState(total = batch.size, running = true,
            source = request.source, destination = request.destination, move = request.moveRequested)
        val results = mutableStateListOf<FileManagerTransferItemResult>()
        fun appendTransferResult(result: FileManagerTransferItemResult) {
            results.add(result)
            transferState = transferState.copy(results = results.toList())
        }
        showTransferDetails = true
        viewModelScope.launch {
            val following = mutableMapOf<Boolean, FileManagerConflictDecision>()
            // FILE-01 / FILE-02: 追踪本批已发布目标与尚未处理的其余所选源路径，防止前序成果或待处理源被“替换”覆盖。
            val publishedTargets = HashSet<String>()
            val sameEnvBatch = (request.source.environment ?: "android") == (request.destination.environment ?: "android")
            val sourceBaseNorm = fileManagerNormalizePath(request.source.path)
            val destBaseNorm = fileManagerNormalizePath(request.destination.path)
            val batchNormalizedSources = batch.map { fileManagerNormalizePath(fileManagerJoinPath(sourceBaseNorm, it.name)) }
            val taskRecord = withContext(NonCancellable) { beginTaskRecord(if (request.moveRequested) "移动" else "复制", request.source, request.destination, batch.size) }
            try {
                for ((batchIndex, file) in batch.withIndex()) {
                    ensureActive()
                    if (transferState.stopRequested || closed) break
                    transferState = transferState.copy(currentName = file.name)
                    val originalTargetName = if (request.indexedFiles) file.displayName else file.name
                    var targetName = originalTargetName
                    var replacement: FileManagerCopyConflict? = null
                    var copyNumber = 0
                    var keepingBoth = false
                    var itemFinished = false
                    val remainingOtherSources = if (!sameEnvBatch) emptySet() else batchNormalizedSources.drop(batchIndex + 1).toSet()
                    while (!itemFinished && !transferState.stopRequested && !closed) {
                        val target = fileManagerJoinPath(request.destination.path, targetName)
                        val targetNorm = fileManagerNormalizePath(fileManagerJoinPath(destBaseNorm, targetName))
                        val isBatchPublishedTarget = targetNorm in publishedTargets
                        val isTargetSelectedSource = sameEnvBatch && targetNorm in remainingOtherSources
                        var copied: ToolResult? = null
                        var rejected: String? = null
                        var submitted = false
                        var sameItem = false
                        // 当前工具调用不可被 UI stop 或 ViewModel 清理截断结果发布，否则可能把已写入误报为未执行。
                        withContext(NonCancellable) {
                            try {
                                copied = withContext(directoryDispatcher) {
                                    require((if (request.indexedFiles) fileManagerIndexedNameValid(file) else fileManagerNameError(file.name) == null) &&
                                        fileManagerNameError(targetName) == null) { "项目名称无效" }
                                    val source = fileManagerJoinPath(request.source.path, file.name)
                                    val sameEnvironment = (request.source.environment ?: "android") == (request.destination.environment ?: "android")
                                    val local = request.source.environment == null || request.source.environment == "android"
                                    val sourceNormalized = if (local) File(source).canonicalPath.replace(File.separatorChar, '/') else source
                                    val targetNormalized = if (local && sameEnvironment) File(target).canonicalPath.replace(File.separatorChar, '/') else target
                                    require(!sameEnvironment || !file.isDirectory ||
                                        !targetNormalized.startsWith(sourceNormalized.trimEnd('/') + "/")) {
                                        "目标不能是源项目或其子目录"
                                    }
                                    require(!request.moveRequested || !sameEnvironment || sourceNormalized != targetNormalized) { "来源与目标相同，无需移动" }
                                    if (sameEnvironment && sourceNormalized == targetNormalized) {
                                        sameItem = true
                                        return@withContext ToolResult("copy_file", false,
                                            FileOperationData("copy", path = source, successful = false, details = "目标已存在",
                                                errorCode = FileCopyErrorCode.CONFLICT), "目标已存在")
                                    }
                                    // FILE-01 / FILE-02: 绝不允许对本批已发布成果或其他待处理所选源路径执行 replace_confirmed。
                                    if (replacement != null && (isBatchPublishedTarget || isTargetSelectedSource)) {
                                        return@withContext ToolResult(if (request.moveRequested) "move_file" else "copy_file", false,
                                            FileOperationData("copy", path = source, successful = false, details = "目标属于本批次已发布成果或待处理源文件，不能替换",
                                                errorCode = FileCopyErrorCode.CONFLICT), "目标已存在")
                                    }
                                    val parameters = listOf(
                                        ToolParameter("source", source), ToolParameter("destination", target),
                                        ToolParameter("recursive", file.isDirectory.toString()),
                                        ToolParameter(if (request.moveRequested) "move_mode" else "copy_mode", if (replacement != null) "replace_confirmed" else if (request.moveRequested) "move_no_replace" else "no_replace"),
                                        ToolParameter("source_environment", request.source.environment ?: "android"),
                                        ToolParameter("dest_environment", request.destination.environment ?: "android"),
                                    ) + (replacement?.let { listOf(
                                        ToolParameter("source_fingerprint", requireNotNull(it.source).fingerprint),
                                        ToolParameter("destination_fingerprint", requireNotNull(it.existing).fingerprint),
                                    ) } ?: emptyList())
                                    submitted = true
                                    executeDirectoryTool(AITool(if (request.moveRequested) "move_file" else "copy_file", parameters))
                                }
                            } catch (e: IllegalArgumentException) {
                                if (submitted) {
                                    appendTransferResult(FileManagerTransferItemResult(file.name,
                                        FileManagerTransferOutcome.UNKNOWN, "结果未确认，请检查目标后再操作", target))
                                    itemFinished = true
                                } else rejected = e.message ?: "项目参数无效"
                            } catch (e: Exception) {
                                AppLogger.e("FileManagerViewModel", "Copy result unavailable: ${e.javaClass.simpleName}")
                                // 工具可能已经写入但返回丢失；不能标为普通失败或自动重新提交。
                                appendTransferResult(FileManagerTransferItemResult(file.name,
                                    FileManagerTransferOutcome.UNKNOWN, "结果未确认，请检查目标后再操作", target))
                                itemFinished = true
                            }
                            val response = copied
                            val operation = response?.result as? FileOperationData
                            // 写入必须返回一致的结构化终态，不能把字符串成功或矛盾标记当成已完成。
                            if (!itemFinished && submitted &&
                                (operation == null || response.success != operation.successful)) {
                                appendTransferResult(FileManagerTransferItemResult(file.name,
                                    FileManagerTransferOutcome.UNKNOWN, response?.error ?: operation?.details ?: "结果未确认，请检查来源与目标", target, operation?.stagingPath))
                                itemFinished = true
                            }
                            if (!itemFinished && (response?.success == true || rejected != null ||
                                    operation?.errorCode != FileCopyErrorCode.CONFLICT || operation.stagingPath != null)) {
                                val itemOutcome = if (response?.success == true) FileManagerTransferOutcome.COMPLETED
                                    else if (operation?.errorCode == FileCopyErrorCode.SOURCE_RETAINED) FileManagerTransferOutcome.COPIED_SOURCE_RETAINED
                                    else FileManagerTransferOutcome.FAILED
                                if (itemOutcome == FileManagerTransferOutcome.COMPLETED || itemOutcome == FileManagerTransferOutcome.COPIED_SOURCE_RETAINED) {
                                    publishedTargets += targetNorm
                                }
                                appendTransferResult(FileManagerTransferItemResult(file.name,
                                    itemOutcome,
                                    rejected ?: if (response?.success == true) operation?.details else response?.error ?: "操作失败，请检查来源与目标",
                                    target, operation?.stagingPath))
                                itemFinished = true
                            }
                        }
                        if (itemFinished) {
                            val lastResult = transferState.results.lastOrNull()
                            // FILE-07: 分段持久化已完成进度，降低进程中断后无法定位已处理边界的风险。
                            if (transferState.results.size % 25 == 0 ||
                                lastResult?.let { it.outcome != FileManagerTransferOutcome.COMPLETED || it.stagingPath != null } == true) {
                                withContext(NonCancellable) { saveTaskRecord(taskRecord.copy(results = transferState.results)) }
                            }
                            if (lastResult?.let { it.outcome == FileManagerTransferOutcome.UNKNOWN || it.stagingPath != null } == true) stopTransferAfterCurrent()
                            continue
                        }
                        // 自动编号只重试明确且无残留的冲突，绝不重试未知提交结果。
                        if (transferState.stopRequested || closed) break
                        if (keepingBoth && copyNumber >= 10_000) {
                            appendTransferResult(FileManagerTransferItemResult(file.name, FileManagerTransferOutcome.FAILED,
                                "同名副本过多，请整理目标目录后再操作", target))
                            itemFinished = true
                            continue
                        }
                        if (keepingBoth && copyNumber < 10_000) {
                            targetName = fileManagerCopyName(originalTargetName, file.isDirectory, ++copyNumber)
                            continue
                        }
                        keepingBoth = false
                        replacement = null
                        val decision = CompletableDeferred<FileManagerConflictDecision?>()
                        conflictDecision = decision
                        val sourceFullPath = fileManagerJoinPath(request.source.path, file.name)
                        val conflict = FileManagerCopyConflict(file.name, targetName, file.isDirectory,
                            id = ++conflictVersion, index = transferState.results.size + 1, total = batch.size,
                            sameLocation = sameItem,
                            sourceDisplayPath = sourceFullPath,
                            batchPublishedTarget = isBatchPublishedTarget,
                            targetIsSelectedSource = isTargetSelectedSource)
                        copyConflict = conflict
                        // 检查允许取消；等待大目录统计时仍可跳过、保留两份或停止。
                        val inspectionJob = launch {
                            try {
                                suspend fun inspect(path: String, environment: String?): com.ai.assistance.operit.core.tools.FileInspectionData {
                                    ensureActive()
                                    val response = withContext(directoryDispatcher) { executeDirectoryTool(AITool("file_info",
                                        withEnvParams(listOf(ToolParameter("path", path), ToolParameter("info_mode", "manager")), environment))) }
                                    ensureActive()
                                    check(response.success) { response.error ?: "无法读取项目属性" }
                                    return response.result as? com.ai.assistance.operit.core.tools.FileInspectionData ?: error("未取得可靠的项目属性")
                                }
                                val sourceInfo = inspect(sourceFullPath, request.source.environment)
                                if (copyConflict?.id == conflict.id) copyConflict = conflict.copy(source = sourceInfo)
                                val targetInfo = inspect(target, request.destination.environment)
                                if (copyConflict?.id == conflict.id) {
                                    copyConflict = conflict.copy(source = sourceInfo, existing = targetInfo, loading = false)
                                    // FILE-01 / FILE-02: canReplace 已排除本批已发布成果与待处理源，自动替换不会误覆盖。
                                    following[file.isDirectory]?.takeIf {
                                        it.action == FileManagerConflictAction.REPLACE && copyConflict?.canReplace == true
                                    }?.let { decision.complete(it) }
                                }
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                if (copyConflict?.id == conflict.id) copyConflict = copyConflict?.copy(loading = false,
                                    error = error.message ?: "属性读取失败，请跳过或保留两份")
                            }
                        }
                        following[file.isDirectory]?.takeIf { it.action != FileManagerConflictAction.REPLACE }?.let { decision.complete(it) }
                        var confirmed: FileManagerCopyConflict? = null
                        val choice = try { decision.await().also { confirmed = copyConflict } } finally {
                            inspectionJob.cancel()
                            copyConflict = null
                            conflictDecision = null
                        }
                        if (transferState.stopRequested || closed || choice == null) break
                        if (choice.applyToFollowing) following[file.isDirectory] = choice.copy(newName = null)
                        when (choice.action) {
                            FileManagerConflictAction.SKIP -> {
                                appendTransferResult(FileManagerTransferItemResult(file.name, FileManagerTransferOutcome.SKIPPED,
                                    "已跳过同名项目", target))
                                itemFinished = true
                            }
                            FileManagerConflictAction.REPLACE -> replacement = requireNotNull(confirmed).also { check(it.canReplace) }
                            FileManagerConflictAction.KEEP_BOTH -> {
                                keepingBoth = true
                                targetName = choice.newName ?: fileManagerCopyName(originalTargetName, file.isDirectory, ++copyNumber)
                            }
                        }
                    }
                }
            } finally {
                copyConflict = null
                conflictDecision = null
                val recorded = transferState.results.map { it.name }.toSet()
                val notStarted = batch.filterNot { it.name in recorded }.map {
                    FileManagerTransferItemResult(it.name, FileManagerTransferOutcome.NOT_STARTED, "已停止，未提交操作")
                }
                val finishedTransfer = transferState.copy(running = false, currentName = null,
                    results = transferState.results + notStarted)
                // 终态落盘前保持写入锁，避免新任务覆盖后续剪贴板清理使用的批次结果。
                withContext(NonCancellable) { finishTaskRecord(taskRecord, finishedTransfer.results) }
                transferState = finishedTransfer
                if (request.moveRequested && clipboardVersion == clipboardAtStart && isCutOperation &&
                    clipboardSourcePath == request.source.path && clipboardSourceEnvironment == request.source.environment) {
                    val consumed = transferState.results.filter { it.outcome in setOf(FileManagerTransferOutcome.COMPLETED, FileManagerTransferOutcome.UNKNOWN, FileManagerTransferOutcome.COPIED_SOURCE_RETAINED) }.map { it.name }.toSet()
                    clipboardFiles.removeAll { it.name in consumed }
                    if (clipboardFiles.isEmpty()) clearClipboard()
                }
                if (!closed) {
                    categoryCatalog.exitSelection()
                    categoryCatalog.invalidate()
                    refreshLocation(request.destination)
                    if (request.moveRequested) refreshLocation(request.source)
                    if (request.indexedFiles && request.moveRequested) batch.map { it.name.substringBeforeLast('/', "") }.distinct().forEach {
                        refreshLocation(FileManagerLocation(fileManagerJoinPath(request.source.path, it).trimEnd('/').ifEmpty { "/" }, request.source.environment))
                    }
                }
            }
        }
    }

    fun beginRenameContextItem() {
        if (isWriting) return
        if (contextItems().size > 1) { beginContextAction(FileManagerActionKind.RENAME); return }
        val file = contextMenuFile ?: return
        if (file.name == "..") return
        val pane = paneState(contextMenuPane)
        if (pane.archive != null) { openError = "压缩包内不能重命名，请先解压"; return }
        renameState = FileManagerRenameState(
            request = FileManagerRenameRequest(file.name, FileManagerLocation(pane.path, pane.environment)),
            newName = file.name,
        )
        showBottomActionMenu = false
    }

    fun updateRenameName(name: String) {
        if (!renameState.running && !renameState.unknown) renameState = renameState.copy(newName = name, error = null)
    }

    fun dismissRename() {
        if (renameState.running) return
        renameState.request?.let { if (renameState.unknown) refreshLocation(it.location) }
        renameState = FileManagerRenameState()
    }

    fun confirmRename() {
        if (isWriting || renameState.unknown || closed) return
        val request = renameState.request ?: return
        if (request.location.environment == "archive" || request.location.archive != null) {
            renameState = renameState.copy(error = "压缩包内不能重命名，请先解压"); return
        }
        val name = renameState.newName
        val error = fileManagerNameError(name) ?: if (name == request.name) "请输入不同的名称" else null
        if (error != null) {
            renameState = renameState.copy(error = error)
            return
        }
        renameState = renameState.copy(running = true, error = null)
        viewModelScope.launch {
            withContext(NonCancellable) {
                val taskRecord = beginTaskRecord("重命名", request.location, request.location, 1)
                var outcome = FileManagerTransferOutcome.UNKNOWN
                var finalRename = renameState
                try {
                    val result = withContext(directoryDispatcher) {
                        executeDirectoryTool(AITool("move_file", withEnvParams(listOf(
                            ToolParameter("source", fileManagerJoinPath(request.location.path, request.name)),
                            ToolParameter("destination", fileManagerJoinPath(request.location.path, name)),
                            ToolParameter("move_mode", "rename_no_replace"),
                        ), request.location.environment)))
                    }
                    // FILE-09: 与批量操作保持一致的结构化终态校验，且将辅助排序偏好更新与文件写入事实隔离。
                    val operation = result.result as? FileOperationData
                    outcome = when {
                        operation != null && (operation.stagingPath != null || result.success != operation.successful) -> FileManagerTransferOutcome.UNKNOWN
                        result.success -> FileManagerTransferOutcome.COMPLETED
                        else -> FileManagerTransferOutcome.FAILED
                    }
                    if (outcome == FileManagerTransferOutcome.COMPLETED) {
                        runCatching {
                            settingsStore?.update { it.moveFolderSorts(
                                fileManagerJoinPath(request.location.path, request.name),
                                fileManagerJoinPath(request.location.path, name), request.location.environment) }
                        }.onFailure { prefError ->
                            AppLogger.w("FileManagerViewModel", "Folder sort preference update skipped after rename: ${prefError.javaClass.simpleName}")
                        }
                        finalRename = FileManagerRenameState()
                        // 旧名称选择不能残留，否则下一次批量操作会指向已经不存在的项目。
                        FileManagerPane.entries.forEach { pane ->
                            val state = paneState(pane)
                            if (state.path == request.location.path && state.environment == request.location.environment) {
                                setSelectedFiles(pane, selectedFilesFor(pane).filterNot { it.name == request.name })
                                if (selectedFileFor(pane)?.name == request.name) setSelectedFile(pane, null)
                                setSelectionAnchor(pane, null)
                            }
                        }
                    } else if (outcome == FileManagerTransferOutcome.UNKNOWN) {
                        finalRename = renameState.copy(
                            running = false,
                            unknown = true,
                            error = result.error ?: operation?.details ?: "重命名结果未确认，请关闭并检查目录；不会自动重试",
                        )
                    } else finalRename = renameState.copy(running = false, error = result.error ?: "重命名失败，请检查名称和权限")
                } catch (e: Exception) {
                    AppLogger.e("FileManagerViewModel", "Rename result unavailable: ${e.javaClass.simpleName}")
                    finalRename = renameState.copy(running = false, unknown = true,
                        error = "重命名结果未确认，请关闭并检查目录；不会自动重试")
                } finally {
                    finishTaskRecord(taskRecord, listOf(FileManagerTransferItemResult(request.name, outcome, finalRename.error, fileManagerJoinPath(request.location.path, name))))
                    renameState = finalRename
                    if (!closed) {
                        if (outcome == FileManagerTransferOutcome.COMPLETED || outcome == FileManagerTransferOutcome.UNKNOWN) {
                            categoryCatalog.exitSelection()
                            categoryCatalog.invalidate()
                        }
                        refreshLocation(request.location)
                    }
                }
            }
        }
    }

    private fun refreshLocation(location: FileManagerLocation) {
        invalidateDirectorySizes(location)
        FileManagerPane.entries.forEach { pane ->
            val state = paneState(pane)
            if (state.path == location.path && (state.environment == location.environment ||
                    fileManagerIsLocal(state.environment) && fileManagerIsLocal(location.environment))) loadPaneDirectory(pane)
        }
    }

    override fun onCleared() {
        closed = true
        archiveSessions.values.forEach { it.dispose() }
        archiveSessions.clear()
        stopTransferAfterCurrent()
    }

    init {
        historyStore?.let { store ->
            viewModelScope.launch {
                try { store.load() }
                catch (error: Exception) {
                    if (error is CancellationException) throw error
                    historyError = "历史记录读取失败，原记录未覆盖"
                    AppLogger.e("FileManagerHistory", "History read failed: ${error.javaClass.simpleName}")
                }
                store.state.collect { history = it }
            }
        }
        settingsStore?.let { preferences ->
            viewModelScope.launch { preferences.state.collect { if (!closed) applySettings(it) } }
        }
        if (loadDirectoriesOnStart) ensureDirectoriesLoaded()
    }
}
