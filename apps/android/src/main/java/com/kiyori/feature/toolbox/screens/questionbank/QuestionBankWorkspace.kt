package com.kiyori.feature.toolbox.screens.questionbank

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

@Immutable
data class QuestionBankUiState(
    val initialized: Boolean = false,
    val catalogLoaded: Boolean = false,
    val initializationError: String? = null,
    val revision: Long = 0L,
    val bannerMessage: String? = null,
    // Stats & today summary
    val catalogStats: CatalogStats = CatalogStats(),
    val todaySummary: TodayStudySummary? = null,
    val searchIndexStatus: SearchIndexStatus = SearchIndexStatus(),
    val comfortSettings: PracticeComfortSettings = PracticeComfortSettings(),
    val allCollections: List<CollectionSummary> = emptyList(),
    val importRuns: List<ImportRunSummary> = emptyList(),
    val storageStats: QuestionBankStorageStats = QuestionBankStorageStats(),
    // Settings folder manager
    val manageFolderPath: String = "",
    val manageFolderEntries: List<LibraryEntry> = emptyList(),
    // Library browse
    val browseStyle: LibraryBrowseStyle = LibraryBrowseStyle.DIRECTORY,
    val currentFolderPath: String = "",
    val libraryEntries: List<LibraryEntry> = emptyList(),
    val categoryRoots: List<LibraryEntry> = emptyList(),
    val selectedCategoryExam: String = "",
    val selectedCategoryKind: String = "",
    val categoryKinds: List<LibraryEntry> = emptyList(),
    val categorySubjects: List<LibraryEntry> = emptyList(),
    val expandedSubjectNodes: Map<String, List<LibraryTreeNode>> = emptyMap(),
    val expandedNestedCategoryFolders: Set<String> = emptySet(),
    // Collection outline
    val activeOutline: CollectionOutline? = null,
    val outlineMode: PracticeMode = PracticeMode.PRACTICE,
    val outlineOrderMode: PracticeOrderMode = PracticeOrderMode.TYPE,
    val outlineOrderedSlots: List<OutlineQuestionSlot> = emptyList(),
    // Practice session
    val activeSession: PracticeSessionState? = null,
    val sessionDrafts: Map<Int, String> = emptyMap(),
    val sessionBusy: Boolean = false,
    val showReviewScreen: Boolean = false,
    // Search (persisted preferences)
    val searchQuery: String = "",
    val searchMode: SearchMode = SearchMode.KEYWORD,
    val searchFields: Set<SearchField> = SearchField.ALL,
    val displayFields: Set<SearchField> = SearchField.ALL,
    val selectedQuestionTypes: Set<String> = emptySet(), // empty = 全部
    val searchSettingsExpanded: Boolean = true,
    val searchLoading: Boolean = false,
    val searchResults: List<QuestionItem> = emptyList(),
    val searchLastQuery: String = "",
    val searchUsedMode: SearchMode = SearchMode.KEYWORD,
    // Personal study sub-pages (incl. dual-view saved library tree)
    val favorites: List<StudyItemRecord> = emptyList(),
    val favoriteOccurrenceIds: Set<Long> = emptySet(),
    val wrongItems: List<StudyItemRecord> = emptyList(),
    val savedLibraryKind: String = "",
    val savedFolderPath: String = "",
    val savedLibraryEntries: List<LibraryEntry> = emptyList(),
    val notes: List<QuestionNoteRecord> = emptyList(),
    val sessionHistory: List<PracticeSessionSummary> = emptyList(),
    val historyFilter: String = "all",
    val weakPoints: WeakPointSummary? = null,
    // Multi-version conflict viewer
    val activeQuestionVersions: QuestionConflictDetail? = null,
    // AI tutor
    val aiConversations: List<AiConversationRecord> = emptyList(),
    val activeAiConversationId: String? = null,
    val activeAiMessages: List<AiMessageRecord> = emptyList(),
    val aiStreamingText: String = "",
    val aiStreaming: Boolean = false,
    val aiRagEnabled: Boolean = true,
    // In-practice AI sheet
    val sheetAiConversationId: String? = null,
    val sheetAiMessages: List<AiMessageRecord> = emptyList(),
    val sheetAiStreamingText: String = "",
    val sheetAiStreaming: Boolean = false,
    // Import & Builder & Vector
    val importBusy: Boolean = false,
    val importProgressText: String = "",
    val importPreview: ImportPreviewReport? = null,
    val stagedImportFile: File? = null,
    val vectorConfig: VectorIndexConfig = VectorIndexConfig(),
    val vectorStatus: VectorIndexStatus = VectorIndexStatus(),
)

/**
 * 题库唯一状态所有者（进程单例），供「工具箱 → 题库」Compose UI 与 AI 工具 `question_bank` 共用。
 */
class QuestionBankWorkspace internal constructor(
    private val appContext: Context?,
    val db: QuestionBankDatabase,
    val vectorIndex: QuestionBankVectorIndex,
    private val cacheDirProvider: () -> File,
    private val exportsDirProvider: () -> File,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(QuestionBankUiState())
    val state: StateFlow<QuestionBankUiState> = _state.asStateFlow()
    private val searches = SearchRequests(scope, _state, ::runSearch)

    private var aiStreamJob: Job? = null
    private var sheetAiStreamJob: Job? = null
    private var vectorBuildJob: Job? = null
    private var ftsIndexJob: Job? = null
    private var importJob: Job? = null
    private var overviewJob: Job? = null
    private val snapshotLock = ReentrantLock()
    @Volatile
    private var ftsStopRequested: Boolean = false
    @Volatile
    private var vectorPauseRequested: Boolean = false
    @Volatile
    private var prefsLoaded: Boolean = false
    private val folderNavGen = AtomicLong(0L)
    private val manageFolderNavGen = AtomicLong(0L)
    private val savedFolderNavGen = AtomicLong(0L)
    private val vectorBuildGen = AtomicLong(0L)
    private val importGen = AtomicLong(0L)

    fun initializeAsync() {
        refreshOverviewAsync()
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = null) }
    }

    fun emitBanner(message: String) {
        _state.update { it.copy(bannerMessage = message) }
    }

    @Synchronized
    fun refreshOverviewAsync() {
        // 重入页面或重复点击重试共用一个加载任务，避免大库统计排队重复执行。
        if (overviewJob?.isActive == true) return
        _state.update { it.copy(initializationError = null) }
        overviewJob = scope.launch {
            runCatching { refreshAllSnapshot() }.onFailure { err ->
                if (err is CancellationException) throw err
                val message = "题库加载失败：${err.message}"
                _state.update { it.copy(initializationError = message, bannerMessage = message) }
            }
        }
    }

    internal fun refreshAllSnapshot() = snapshotLock.withLock {
        db.ensureInitialized()
        val allCols = db.listAllCollections()
        val folderGenBefore = folderNavGen.get()
        val currentPath = _state.value.currentFolderPath
        val entries = db.browseLibrary(currentPath)
        val manageGenBefore = manageFolderNavGen.get()
        val managePath = _state.value.manageFolderPath
        val manageEntries = db.browseLibrary(managePath)
        val roots = db.browseLibrary("")
        val selectedExam = _state.value.selectedCategoryExam.takeIf { exam -> roots.any { it.name == exam } }
            ?: roots.firstOrNull { it.isFolder }?.name.orEmpty()
        val kinds = if (selectedExam.isNotEmpty()) db.browseLibrary(selectedExam) else emptyList()
        val selectedKind = _state.value.selectedCategoryKind.takeIf { k -> kinds.any { it.name == k } }
            ?: kinds.firstOrNull { it.isFolder }?.name.orEmpty()
        val subjects = when {
            selectedExam.isNotEmpty() && selectedKind.isNotEmpty() -> db.browseLibrary("$selectedExam/$selectedKind")
            selectedExam.isNotEmpty() -> kinds
            else -> emptyList()
        }
        // 同步刷新已展开的分类学科子树，避免重命名或删题后停留在过期节点
        val refreshedExpanded = _state.value.expandedSubjectNodes.keys
            .filter { path -> subjects.any { it.isFolder && it.path == path } }
            .associateWith { path -> db.browseLibraryTree(path, maxDepth = 8) }
        // 目录独立发布：全库去重/分组统计、导入批次和向量清单校验不能阻塞首屏。
        // 后续概览更新不再写回这些字段，避免覆盖加载期间发生的目录导航。
        _state.update { cur ->
            val keepLibraryEntries = folderNavGen.get() != folderGenBefore || cur.currentFolderPath != currentPath
            val keepManageEntries = manageFolderNavGen.get() != manageGenBefore || cur.manageFolderPath != managePath
            cur.copy(
                catalogLoaded = true,
                initializationError = null,
                allCollections = allCols,
                libraryEntries = if (keepLibraryEntries) cur.libraryEntries else entries,
                manageFolderEntries = if (keepManageEntries) cur.manageFolderEntries else manageEntries,
                categoryRoots = roots,
                selectedCategoryExam = selectedExam,
                selectedCategoryKind = selectedKind,
                categoryKinds = kinds,
                categorySubjects = subjects,
                expandedSubjectNodes = refreshedExpanded,
            )
        }
        val stats = db.getCatalogStats()
        val today = db.getTodaySummary()
        val importRuns = db.listImportRuns()
        val vConfig = loadVectorConfig()
        val vStatus = vectorIndex.loadStatus(stats.totalQuestions)
        val storage = db.getStorageStats(vectorIndex.storageSizeBytes())
        val idxStatus = db.getSearchIndexStatus(building = ftsIndexJob?.isActive == true && !ftsStopRequested)
        val comfort = loadComfortSettings()
        val convs = db.listAiConversations()
        val activeConvId = _state.value.activeAiConversationId?.takeIf { id -> convs.any { it.conversationId == id } }
            ?: convs.firstOrNull()?.conversationId
        val activeMsgs = activeConvId?.let { db.listAiMessages(it) }.orEmpty()
        // BANK-17: 使用轻量全量收藏 ID 查询，解除 1000 条截断限制并过滤过期/已替换原题。
        val favIds = db.listStudyItemOccurrenceIds("favorite")

        val restoredSearchPrefs = if (!prefsLoaded) {
            prefsLoaded = true
            loadSearchPrefs()
        } else null

        _state.update { cur ->
            val base = cur.copy(
                initialized = true,
                revision = cur.revision + 1,
                catalogStats = stats,
                todaySummary = today,
                importRuns = importRuns,
                storageStats = storage,
                searchIndexStatus = idxStatus,
                comfortSettings = comfort,
                favoriteOccurrenceIds = favIds,
                aiConversations = convs,
                activeAiConversationId = activeConvId,
                activeAiMessages = activeMsgs,
                vectorConfig = vConfig,
                vectorStatus = if (cur.vectorStatus.building) cur.vectorStatus else vStatus,
            )
            if (restoredSearchPrefs != null) {
                val validMode = if (restoredSearchPrefs.mode != SearchMode.KEYWORD && !vStatus.ready) {
                    SearchMode.KEYWORD
                } else restoredSearchPrefs.mode
                base.copy(
                    searchMode = validMode,
                    selectedQuestionTypes = restoredSearchPrefs.types,
                    searchFields = restoredSearchPrefs.searchFields,
                    displayFields = restoredSearchPrefs.displayFields,
                    searchSettingsExpanded = restoredSearchPrefs.expanded,
                )
            } else base
        }

        // 仅当未手动暂停/取消时才自动续建待建索引（用户暂停或取消后绝不擅自重启）
        if (idxStatus.engine == "fts4_pending" && !idxStatus.paused && ftsIndexJob?.isActive != true) {
            startBackgroundFtsIndex(reset = false)
        }
    }

    /** 启动或续建后台 FTS4 全文索引（每批 400 题 + docid O(log N) 索引，毫秒级响应暂停与取消）。 */
    fun startBackgroundFtsIndex(reset: Boolean = false) {
        if (!reset && ftsIndexJob?.isActive == true && !ftsStopRequested) {
            return
        }
        ftsStopRequested = false
        ftsIndexJob?.cancel()
        ftsIndexJob = scope.launch {
            try {
                if (reset) {
                    val resetStatus = db.resetFts4IndexProgress()
                    _state.update { it.copy(searchIndexStatus = resetStatus.copy(engine = "fts4_building", building = true, paused = false)) }
                } else {
                    val resumedStatus = db.setFts4UserPaused(false)
                    if (resumedStatus.isReady) {
                        _state.update { it.copy(searchIndexStatus = resumedStatus) }
                        return@launch
                    }
                    _state.update { it.copy(searchIndexStatus = resumedStatus.copy(engine = "fts4_building", building = true, paused = false)) }
                }
                while (isActive && !ftsStopRequested) {
                    val (status, hasMore) = db.stepBuildFts4IndexBatch(
                        batchSize = 400,
                        shouldContinue = { isActive && !ftsStopRequested },
                    )
                    _state.update { it.copy(searchIndexStatus = status) }
                    if (!hasMore || ftsStopRequested) break
                    yield()
                }
                if (ftsStopRequested) {
                    val pausedStatus = db.setFts4UserPaused(true)
                    _state.update { it.copy(searchIndexStatus = pausedStatus) }
                }
            } catch (_: CancellationException) {
                val status = db.getSearchIndexStatus(building = false)
                _state.update { it.copy(searchIndexStatus = status) }
            } catch (err: Exception) {
                _state.update {
                    it.copy(searchIndexStatus = db.getSearchIndexStatus(building = false, lastError = err.message))
                }
            }
        }
    }

    /** 暂停全文索引构建（立即中断当前批次、保留已完成进度，且绝不自动重启）。 */
    fun pauseBackgroundFtsIndex() {
        ftsStopRequested = true
        val prevJob = ftsIndexJob
        ftsIndexJob = null
        prevJob?.cancel()
        _state.update { cur ->
            val st = cur.searchIndexStatus
            if (st.engine == "fts4_building" || st.building) {
                cur.copy(searchIndexStatus = st.copy(engine = "fts4_paused", building = false, paused = true))
            } else cur
        }
        scope.launch {
            prevJob?.join()
            val pausedStatus = db.setFts4UserPaused(true)
            _state.update { it.copy(searchIndexStatus = pausedStatus, bannerMessage = "已暂停全文索引优化，进度已保存") }
        }
    }

    /** 取消全文索引构建并清理未完成的索引数据，不再自动重启。 */
    fun cancelBackgroundFtsIndex() {
        ftsStopRequested = true
        val prevJob = ftsIndexJob
        ftsIndexJob = null
        prevJob?.cancel()
        _state.update { cur ->
            val st = cur.searchIndexStatus
            cur.copy(searchIndexStatus = st.copy(engine = "fts4_paused", indexedCount = 0, building = false, paused = true))
        }
        scope.launch {
            prevJob?.join()
            val cleared = db.cancelAndClearFts4Index()
            _state.update { it.copy(searchIndexStatus = cleared, bannerMessage = "已取消索引构建（当前仍可直接关键词搜题）") }
        }
    }

    fun updateComfortSettings(transform: (PracticeComfortSettings) -> PracticeComfortSettings) {
        val next = transform(_state.value.comfortSettings)
        _state.update { it.copy(comfortSettings = next) }
        scope.launch {
            db.putSetting("practice_font_scale", next.fontScaleLevel.coerceIn(0, 3).toString())
            db.putSetting("practice_swipe_enabled", if (next.swipeEnabled) "1" else "0")
            db.putSetting("practice_speed_delay_ms", next.speedAdvanceDelayMs.toString())
            db.putSetting("wrong_auto_remove_streak", next.wrongAutoRemoveStreak.coerceIn(0, 10).toString())
        }
    }

    // ==================== Library Navigation ====================

    fun setBrowseStyle(style: LibraryBrowseStyle) {
        _state.update { it.copy(browseStyle = style) }
    }

    fun openFolder(path: String) {
        val normalized = QuestionBankOrdering.normalizeLibraryParent(path)
        val gen = folderNavGen.incrementAndGet()
        // 同步更新当前目录路径，避免连续快速按返回键读到过期路径
        _state.update { it.copy(currentFolderPath = normalized) }
        scope.launch {
            val entries = db.browseLibrary(normalized)
            // 导航同步拥有路径。异步查询只能发布列表，且每次 CAS 重试都要重新核对导航身份。
            _state.update { current ->
                if (folderNavGen.get() == gen && current.currentFolderPath == normalized) {
                    current.copy(libraryEntries = entries)
                } else current
            }
        }
    }

    fun navigateUpFolder(): Boolean {
        val current = _state.value.currentFolderPath
        if (current.isEmpty()) return false
        val parent = current.substringBeforeLast('/', "")
        openFolder(parent)
        return true
    }

    fun selectCategoryExam(exam: String) {
        scope.launch {
            val kinds = db.browseLibrary(exam)
            val firstKind = kinds.firstOrNull { it.isFolder }?.name.orEmpty()
            val subjects = if (firstKind.isNotEmpty()) db.browseLibrary("$exam/$firstKind") else kinds
            _state.update {
                it.copy(
                    selectedCategoryExam = exam,
                    selectedCategoryKind = firstKind,
                    categoryKinds = kinds,
                    categorySubjects = subjects,
                    expandedSubjectNodes = emptyMap(),
                    expandedNestedCategoryFolders = emptySet(),
                )
            }
        }
    }

    fun selectCategoryKind(kind: String) {
        scope.launch {
            val exam = _state.value.selectedCategoryExam
            val subjects = db.browseLibrary("$exam/$kind")
            _state.update {
                it.copy(
                    selectedCategoryKind = kind,
                    categorySubjects = subjects,
                    expandedSubjectNodes = emptyMap(),
                    expandedNestedCategoryFolders = emptySet(),
                )
            }
        }
    }

    fun toggleCategorySubject(path: String) {
        val current = _state.value.expandedSubjectNodes
        if (path in current) {
            _state.update { it.copy(expandedSubjectNodes = current - path) }
            return
        }
        scope.launch {
            val subtree = db.browseLibraryTree(path, maxDepth = 8)
            _state.update { it.copy(expandedSubjectNodes = it.expandedSubjectNodes + (path to subtree)) }
        }
    }

    fun toggleNestedCategoryFolder(path: String) {
        _state.update { st ->
            val next = if (path in st.expandedNestedCategoryFolders) {
                st.expandedNestedCategoryFolders - path
            } else {
                st.expandedNestedCategoryFolders + path
            }
            st.copy(expandedNestedCategoryFolders = next)
        }
    }

    // ==================== Settings Folder & Import-Batch Management ====================

    private fun refreshAfterCatalogDeletion() {
        // 目录读取可能已在另一个协程完成，禁止旧导航结果在删除后恢复失效路径。
        folderNavGen.incrementAndGet()
        manageFolderNavGen.incrementAndGet()
        savedFolderNavGen.incrementAndGet()
        searches.invalidate()
        val snapshot = _state.value
        val session = snapshot.activeSession?.let { db.getPracticeSession(it.sessionId) }
            ?.takeIf { it.items.isNotEmpty() }
        val survivingPositions = session?.items?.mapTo(HashSet()) { it.position }.orEmpty()
        val survivingIds = db.getOccurrenceQuestions(snapshot.searchResults.map { it.occurrenceId }, includeSolution = false)
            .mapTo(HashSet()) { it.occurrenceId }
        _state.update { current ->
            current.copy(
                activeSession = if (current.activeSession?.sessionId == snapshot.activeSession?.sessionId) session else current.activeSession,
                sessionDrafts = if (current.activeSession?.sessionId == snapshot.activeSession?.sessionId) {
                    current.sessionDrafts.filterKeys { it in survivingPositions }
                } else current.sessionDrafts,
                searchResults = if (current.searchResults === snapshot.searchResults) {
                    current.searchResults.filter { it.occurrenceId in survivingIds }
                } else current.searchResults,
                expandedSubjectNodes = emptyMap(),
                expandedNestedCategoryFolders = emptySet(),
            )
        }
        refreshAllSnapshot()
    }

    fun openManageFolder(path: String) {
        val normalized = QuestionBankOrdering.normalizeLibraryParent(path)
        val gen = manageFolderNavGen.incrementAndGet()
        _state.update { it.copy(manageFolderPath = normalized) }
        scope.launch {
            val entries = db.browseLibrary(normalized)
            _state.update { current ->
                if (manageFolderNavGen.get() == gen && current.manageFolderPath == normalized) {
                    current.copy(manageFolderEntries = entries)
                } else current
            }
        }
    }

    fun navigateUpManageFolder(): Boolean {
        val current = _state.value.manageFolderPath
        if (current.isEmpty()) return false
        val parent = current.substringBeforeLast('/', "")
        openManageFolder(parent)
        return true
    }

    fun deleteFolder(folderPath: String) {
        scope.launch {
            runCatching {
                val (cols, qs) = db.deleteFolder(folderPath)
                val normalized = QuestionBankOrdering.normalizeLibraryParent(folderPath)
                _state.update { st ->
                    val nextCurrent = if (st.currentFolderPath == normalized || st.currentFolderPath.startsWith("$normalized/")) {
                        normalized.substringBeforeLast('/', "")
                    } else st.currentFolderPath
                    val nextManage = if (st.manageFolderPath == normalized || st.manageFolderPath.startsWith("$normalized/")) {
                        normalized.substringBeforeLast('/', "")
                    } else st.manageFolderPath
                    st.copy(
                        currentFolderPath = nextCurrent,
                        manageFolderPath = nextManage,
                        activeOutline = null,
                        outlineOrderedSlots = emptyList(),
                        expandedSubjectNodes = emptyMap(),
                    )
                }
                refreshAfterCatalogDeletion()
                emitBanner("已删除文件夹「${normalized.substringAfterLast('/')}」（共 $cols 份题集、清理 $qs 道独有题）")
            }.onFailure { err -> emitBanner("删除文件夹失败：${err.message}") }
        }
    }

    fun renameFolder(oldFolderPath: String, newFolderName: String) {
        scope.launch {
            runCatching {
                val count = db.renameFolder(oldFolderPath, newFolderName)
                if (count > 0) {
                    val parent = QuestionBankOrdering.normalizeLibraryParent(oldFolderPath).substringBeforeLast('/', "")
                    val nextPath = if (parent.isEmpty()) newFolderName.trim() else "$parent/${newFolderName.trim()}"
                    _state.update { st ->
                        st.copy(
                            manageFolderPath = if (st.manageFolderPath == oldFolderPath) nextPath else st.manageFolderPath,
                            currentFolderPath = if (st.currentFolderPath == oldFolderPath) nextPath else st.currentFolderPath,
                            expandedSubjectNodes = emptyMap(),
                        )
                    }
                    refreshAllSnapshot()
                    emitBanner("已重命名文件夹并同步更新 $count 份题集")
                }
            }.onFailure { err -> emitBanner("重命名文件夹失败：${err.message}") }
        }
    }

    fun deleteCollectionsBatch(collectionIds: List<String>) {
        if (collectionIds.isEmpty()) return
        scope.launch {
            runCatching {
                val (cols, qs) = db.deleteCollectionsBatch(collectionIds)
                if (_state.value.activeOutline?.collection?.collectionId in collectionIds) {
                    closeCollectionOutline()
                }
                refreshAfterCatalogDeletion()
                emitBanner("已批量删除 $cols 份题集（清理 $qs 道独有题）")
            }.onFailure { err -> emitBanner("批量删除失败：${err.message}") }
        }
    }

    fun deleteImportRun(runId: String, sourceName: String) {
        scope.launch {
            runCatching {
                val (cols, qs) = db.deleteImportRun(runId)
                _state.update {
                    it.copy(
                        currentFolderPath = "",
                        manageFolderPath = "",
                        activeOutline = null,
                        outlineOrderedSlots = emptyList(),
                        expandedSubjectNodes = emptyMap(),
                    )
                }
                refreshAfterCatalogDeletion()
                emitBanner("已整批删除「$sourceName」（$cols 份题集、清理 $qs 道独有题）")
            }.onFailure { err -> emitBanner("删除导入批次失败：${err.message}") }
        }
    }

    fun clearAllCatalog() {
        ftsStopRequested = true
        val prevFts = ftsIndexJob
        ftsIndexJob = null
        prevFts?.cancel()
        vectorPauseRequested = false
        val prevVec = vectorBuildJob
        vectorBuildJob = null
        prevVec?.cancel()
        scope.launch {
            prevFts?.join()
            prevVec?.join()
            runCatching {
                db.clearAllCatalogData()
                searches.invalidate(clearResults = true)
                vectorIndex.deleteIndex()
                _state.update {
                    it.copy(
                        currentFolderPath = "",
                        manageFolderPath = "",
                        activeOutline = null,
                        outlineOrderedSlots = emptyList(),
                        expandedSubjectNodes = emptyMap(),
                        expandedNestedCategoryFolders = emptySet(),
                        activeSession = null,
                    )
                }
                refreshAllSnapshot()
                emitBanner("已清空全部题库文件并释放存储空间（个人学习记录与笔记已保留）")
            }.onFailure { err -> emitBanner("清空题库失败：${err.message}") }
        }
    }

    // ==================== Collection Outline & Ordering ====================

    fun openCollectionOutline(collectionId: String, savedKind: String = "") {
        scope.launch {
            val outline = db.getCollectionOutline(collectionId, savedKind)
            if (outline == null) {
                emitBanner("找不到指定题集")
                return@launch
            }
            val orderMode = _state.value.outlineOrderMode
            val ordered = QuestionBankOrdering.sortOutlineSlots(outline.items, orderMode)
            _state.update {
                it.copy(
                    activeOutline = outline,
                    outlineOrderedSlots = ordered,
                )
            }
        }
    }

    fun closeCollectionOutline() {
        _state.update { it.copy(activeOutline = null, outlineOrderedSlots = emptyList()) }
    }

    fun setOutlineMode(mode: PracticeMode) {
        _state.update { it.copy(outlineMode = mode) }
    }

    /** 四个排序按钮交互：点击已激活按钮切换正倒序，点击随机立即重新洗牌并展示全部题号。 */
    fun selectOutlineSortButton(group: String) {
        val outline = _state.value.activeOutline ?: return
        val cur = _state.value.outlineOrderMode
        val next = when (group) {
            "position" -> if (cur == PracticeOrderMode.SEQUENTIAL) PracticeOrderMode.POSITION_DESC else PracticeOrderMode.SEQUENTIAL
            "type" -> if (cur == PracticeOrderMode.TYPE) PracticeOrderMode.TYPE_DESC else PracticeOrderMode.TYPE
            "year" -> if (cur == PracticeOrderMode.YEAR_DESC) PracticeOrderMode.YEAR_ASC else PracticeOrderMode.YEAR_DESC
            "random" -> PracticeOrderMode.RANDOM
            else -> PracticeOrderMode.SEQUENTIAL
        }
        val sorted = QuestionBankOrdering.sortOutlineSlots(outline.items, next)
        _state.update { it.copy(outlineOrderMode = next, outlineOrderedSlots = sorted) }
    }

    fun resetActiveCollectionProgress() {
        val outline = _state.value.activeOutline ?: return
        scope.launch {
            db.resetCollectionProgress(outline.collection.collectionId)
            val refreshed = db.getCollectionOutline(outline.collection.collectionId, outline.savedKind)
            val ordered = refreshed?.let { QuestionBankOrdering.sortOutlineSlots(it.items, _state.value.outlineOrderMode) }.orEmpty()
            _state.update {
                it.copy(
                    activeOutline = refreshed,
                    outlineOrderedSlots = ordered,
                    bannerMessage = "已重置当前题集练习进度（历史试卷、收藏与错题均已保留）",
                )
            }
            refreshAllSnapshot()
        }
    }

    // ==================== Practice Session Lifecycle ====================

    fun startPracticeFromOutline(startOccurrenceId: Long? = null) {
        val st = _state.value
        val outline = st.activeOutline ?: return
        if (st.outlineOrderedSlots.isEmpty()) {
            emitBanner("当前题集暂无可练习题目")
            return
        }
        scope.launch {
            runCatching {
                val frozenRandom = if (st.outlineOrderMode == PracticeOrderMode.RANDOM) {
                    st.outlineOrderedSlots.map { it.occurrenceId }
                } else null
                val session = db.createPracticeSession(
                    collectionId = outline.collection.collectionId,
                    mode = st.outlineMode,
                    orderMode = st.outlineOrderMode,
                    startOccurrenceId = startOccurrenceId,
                    frozenOccurrenceOrder = frozenRandom,
                    savedKind = outline.savedKind,
                )
                _state.update {
                    it.copy(
                        activeSession = session,
                        sessionDrafts = emptyMap(),
                        showReviewScreen = false,
                        sheetAiConversationId = null,
                        sheetAiMessages = emptyList(),
                        sheetAiStreamingText = "",
                    )
                }
            }.onFailure { err -> emitBanner("开始练习失败：${err.message}") }
        }
    }

    fun resumePracticeSession(sessionId: String) {
        scope.launch {
            val session = db.getPracticeSession(sessionId)
            if (session == null) {
                emitBanner("练习记录不存在")
                return@launch
            }
            _state.update {
                it.copy(
                    activeSession = session,
                    sessionDrafts = emptyMap(),
                    showReviewScreen = session.status == "complete",
                )
            }
        }
    }

    fun openSingleQuestionStudy(occurrenceId: Long, title: String, mode: PracticeMode = PracticeMode.PRACTICE, savedKind: String = "") {
        scope.launch {
            runCatching {
                val session = db.createAdHocSession(listOf(occurrenceId), title, mode, savedKind)
                _state.update {
                    it.copy(
                        activeSession = session,
                        sessionDrafts = emptyMap(),
                        showReviewScreen = false,
                    )
                }
            }.onFailure { err -> emitBanner("打开题目失败：${err.message}") }
        }
    }

    fun openSavedItemsSession(kind: String, mode: PracticeMode = PracticeMode.PRACTICE) {
        scope.launch {
            val items = db.listStudyItems(kind, limit = 500)
            if (items.isEmpty()) {
                emitBanner(if (kind == "wrong") "错题本暂无题目" else "收藏夹暂无题目")
                return@launch
            }
            val title = if (kind == "wrong") "错题专项练习 (${items.size}题)" else "收藏夹专项练习 (${items.size}题)"
            val session = db.createAdHocSession(items.map { it.occurrenceId }, title, mode, kind)
            _state.update { it.copy(activeSession = session, sessionDrafts = emptyMap(), showReviewScreen = false) }
        }
    }

    fun setSessionDraft(position: Int, answer: String) {
        _state.update { st ->
            val next = st.sessionDrafts.toMutableMap()
            if (answer.isBlank()) next.remove(position) else next[position] = answer
            st.copy(sessionDrafts = next)
        }
    }

    fun submitAnswer(position: Int, answer: String, elapsedMs: Long = 0L, onSubmitted: ((PracticeSessionState) -> Unit)? = null) {
        val session = _state.value.activeSession ?: return
        scope.launch {
            _state.update { it.copy(sessionBusy = true) }
            runCatching {
                val updated = db.submitSessionAnswer(session.sessionId, position, answer, elapsedMs)
                _state.update { st ->
                    st.copy(
                        activeSession = updated,
                        sessionDrafts = st.sessionDrafts - position,
                        sessionBusy = false,
                    )
                }
                refreshTodayAndOutlineSilently()
                withContext(Dispatchers.Main) { onSubmitted?.invoke(updated) }
            }.onFailure { err ->
                _state.update { it.copy(sessionBusy = false, bannerMessage = "提交失败：${err.message}") }
            }
        }
    }

    fun finishActiveSession(durationMs: Long) {
        val st = _state.value
        val session = st.activeSession ?: return
        scope.launch {
            _state.update { it.copy(sessionBusy = true) }
            runCatching {
                val finished = db.finishPracticeSession(
                    sessionId = session.sessionId,
                    pendingAnswers = st.sessionDrafts,
                    durationMs = durationMs,
                )
                _state.update {
                    it.copy(
                        activeSession = finished,
                        sessionDrafts = emptyMap(),
                        sessionBusy = false,
                        showReviewScreen = true,
                    )
                }
                refreshAllSnapshot()
                refreshActiveOutlineSilently()
            }.onFailure { err ->
                _state.update { it.copy(sessionBusy = false, bannerMessage = "交卷失败：${err.message}") }
            }
        }
    }

    fun updateActiveSessionCursor(position: Int, durationMs: Long) {
        val session = _state.value.activeSession ?: return
        val clampedPos = position.coerceIn(1, session.totalQuestions.coerceAtLeast(1))
        val clampedDuration = durationMs.coerceAtLeast(session.durationMs)
        _state.update { st ->
            val cur = st.activeSession
            if (cur != null && cur.sessionId == session.sessionId &&
                (cur.lastPosition != clampedPos || cur.durationMs != clampedDuration)
            ) {
                st.copy(activeSession = cur.copy(lastPosition = clampedPos, durationMs = clampedDuration))
            } else st
        }
        scope.launch {
            runCatching { db.updateSessionCursor(session.sessionId, clampedPos, clampedDuration) }
        }
    }

    fun setShowReviewScreen(show: Boolean) {
        _state.update { it.copy(showReviewScreen = show) }
    }

    fun closeActiveSession() {
        sheetAiStreamJob?.cancel()
        _state.update {
            it.copy(
                activeSession = null,
                sessionDrafts = emptyMap(),
                showReviewScreen = false,
                sheetAiStreaming = false,
                sheetAiStreamingText = "",
            )
        }
        refreshOverviewAsync()
        scope.launch { refreshActiveOutlineSilently() }
    }

    fun toggleFavoriteInSession(occurrenceId: Long) {
        scope.launch {
            runCatching {
                val added = db.toggleFavorite(occurrenceId)
                val session = _state.value.activeSession
                val refreshedSession = session?.let { db.getPracticeSession(it.sessionId) }
                _state.update {
                    val nextFavs = if (added) it.favoriteOccurrenceIds + occurrenceId else it.favoriteOccurrenceIds - occurrenceId
                    it.copy(
                        activeSession = refreshedSession ?: it.activeSession,
                        favoriteOccurrenceIds = nextFavs,
                        bannerMessage = if (added) "已加入收藏夹" else "已取消收藏",
                    )
                }
                refreshTodayAndOutlineSilently()
                loadStudySubPageData()
            }.onFailure { err -> emitBanner("操作失败：${err.message}") }
        }
    }

    fun removeWrongInSession(occurrenceId: Long) {
        scope.launch {
            db.removeStudyItem("wrong", occurrenceId)
            val session = _state.value.activeSession
            val refreshedSession = session?.let { db.getPracticeSession(it.sessionId) }
            _state.update {
                it.copy(
                    activeSession = refreshedSession ?: it.activeSession,
                    bannerMessage = "已从错题本移除",
                )
            }
            refreshTodayAndOutlineSilently()
            loadStudySubPageData()
        }
    }

    fun saveNoteInSession(occurrenceId: Long, body: String) {
        scope.launch {
            runCatching {
                db.saveNote(occurrenceId, body)
                val session = _state.value.activeSession
                val refreshedSession = session?.let { db.getPracticeSession(it.sessionId) }
                _state.update {
                    it.copy(
                        activeSession = refreshedSession ?: it.activeSession,
                        bannerMessage = if (body.isBlank()) "已删除笔记" else "已保存私有笔记",
                    )
                }
                refreshTodayAndOutlineSilently()
                loadStudySubPageData()
            }.onFailure { err -> emitBanner("保存笔记失败：${err.message}") }
        }
    }

    // ==================== Search ====================

    internal class SearchInput(val query: String, state: QuestionBankUiState) {
        val searchMode = state.searchMode
        val searchFields = state.searchFields.toSet()
        val selectedQuestionTypes = state.selectedQuestionTypes.toSet()
        val needSolution = state.displayFields.any { it != SearchField.STEM }
        val vectorReady = state.vectorStatus.ready
    }

    /** 同步领取代次并登记任务。锁内只改请求和界面状态，不等待旧查询、数据库或网络。 */
    internal class SearchRequests(
        private val scope: CoroutineScope,
        private val state: MutableStateFlow<QuestionBankUiState>,
        private val search: suspend (SearchInput) -> List<QuestionItem>,
    ) {
        private val lock = Any()
        private var searchEpoch = 0L
        private var searchJob: Job? = null
        // 在途或最近一次成功提交的条件，独立于尚未提交的输入与筛选器。
        private var activeInput: SearchInput? = null

        fun edit(query: String) {
            if (query.isEmpty()) submit("")
            else synchronized(lock) { state.update { it.copy(searchQuery = query) } }
        }

        fun invalidate(clearResults: Boolean = false) {
            val previous = synchronized(lock) {
                searchEpoch++
                val old = searchJob
                searchJob = null
                activeInput = null
                state.update {
                    if (clearResults) it.copy(searchLoading = false, searchResults = emptyList(), searchLastQuery = "")
                    else it.copy(searchLoading = false)
                }
                old
            }
            previous?.cancel()
        }

        fun submit(explicitQuery: String? = null) = replace(explicitQuery, changedOccurrence = null)

        fun onQuestionChanged(occurrenceId: Long) = replace(explicitQuery = null, changedOccurrence = occurrenceId)

        private fun replace(explicitQuery: String?, changedOccurrence: Long?) {
            val (previous, next) = synchronized(lock) {
                // 搜题结果取规范版本，首个来源的位置版本可能不同。变更后整轮重查，不能按版本相等筛选。
                val input = if (changedOccurrence != null) activeInput else {
                    val snapshot = state.value
                    val query = (explicitQuery ?: snapshot.searchQuery).trim()
                    if (query.isEmpty()) null else SearchInput(query, snapshot)
                }
                val epoch = ++searchEpoch
                val old = searchJob
                activeInput = input
                val job = if (input == null) null else {
                    scope.launch(start = CoroutineStart.LAZY) {
                        try {
                            val results = search(input)
                            ensureActive()
                            finish(epoch) { current ->
                                current.copy(
                                    searchLoading = false, searchResults = results, searchLastQuery = input.query,
                                    searchUsedMode = input.searchMode,
                                )
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            ensureActive()
                            finish(epoch, failed = true) { it.copy(searchLoading = false, bannerMessage = "搜题失败：${error.message}") }
                        }
                    }
                }
                searchJob = job
                state.update { current ->
                    when {
                        changedOccurrence != null -> current.copy(
                            searchLoading = job != null,
                            searchResults = current.searchResults.filterNot { item ->
                                item.occurrenceId == changedOccurrence || item.sources.any { it.occurrenceId == changedOccurrence }
                            },
                        )
                        input == null -> current.copy(searchQuery = "", searchLoading = false, searchResults = emptyList(), searchLastQuery = "")
                        else -> current.copy(searchQuery = input.query, searchLoading = true)
                    }
                }
                old to job
            }
            previous?.cancel()
            next?.invokeOnCompletion {
                // 包括尚未开始就取消的任务。旧任务不能关闭后来请求的加载状态。
                synchronized(lock) {
                    if (searchJob === next) {
                        searchJob = null
                        activeInput = null
                        state.update { it.copy(searchLoading = false) }
                    }
                }
            }
            next?.start()
        }

        private fun finish(epoch: Long, failed: Boolean = false, update: (QuestionBankUiState) -> QuestionBankUiState) {
            synchronized(lock) {
                if (epoch != searchEpoch) return
                searchJob = null
                if (failed) activeInput = null
                state.update(update)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        searches.edit(query)
    }

    fun setSearchMode(mode: SearchMode) {
        _state.update { st ->
            val fields = if (mode != SearchMode.KEYWORD && SearchField.STEM !in st.searchFields) {
                st.searchFields + SearchField.STEM
            } else st.searchFields
            st.copy(searchMode = mode, searchFields = fields)
        }
        persistSearchPrefsAsync()
    }

    fun toggleSearchType(typeLabel: String?) {
        _state.update { st ->
            if (typeLabel == null) {
                st.copy(selectedQuestionTypes = emptySet())
            } else {
                val next = if (st.selectedQuestionTypes.isEmpty()) {
                    setOf(typeLabel)
                } else if (typeLabel in st.selectedQuestionTypes) {
                    st.selectedQuestionTypes - typeLabel
                } else {
                    st.selectedQuestionTypes + typeLabel
                }
                st.copy(selectedQuestionTypes = next)
            }
        }
        persistSearchPrefsAsync()
    }

    fun toggleSearchField(field: SearchField?) {
        _state.update { st ->
            val next = if (field == null) {
                SearchField.ALL
            } else if (st.searchFields == SearchField.ALL) {
                setOf(field)
            } else if (field in st.searchFields) {
                val reduced = st.searchFields - field
                if (reduced.isEmpty()) SearchField.ALL else reduced
            } else {
                st.searchFields + field
            }
            st.copy(searchFields = next)
        }
        persistSearchPrefsAsync()
    }

    fun toggleDisplayField(field: SearchField?) {
        _state.update { st ->
            val next = if (field == null) {
                SearchField.ALL
            } else if (st.displayFields == SearchField.ALL) {
                setOf(field)
            } else if (field in st.displayFields) {
                val reduced = st.displayFields - field
                if (reduced.isEmpty()) SearchField.ALL else reduced
            } else {
                st.displayFields + field
            }
            st.copy(displayFields = next)
        }
        persistSearchPrefsAsync()
    }

    fun toggleSearchSettingsExpanded() {
        _state.update { it.copy(searchSettingsExpanded = !it.searchSettingsExpanded) }
        persistSearchPrefsAsync()
    }

    fun resetSearchSettings() {
        _state.update {
            it.copy(
                searchMode = SearchMode.KEYWORD,
                selectedQuestionTypes = emptySet(),
                searchFields = SearchField.ALL,
                displayFields = SearchField.ALL,
                searchSettingsExpanded = true,
            )
        }
        persistSearchPrefsAsync()
    }

    fun executeSearch(explicitQuery: String? = null) {
        searches.submit(explicitQuery)
    }

    private suspend fun runSearch(input: SearchInput): List<QuestionItem> {
        val task = currentCoroutineContext()
        fun keyword() = db.searchKeyword(
            query = input.query,
            limit = 40,
            searchFields = input.searchFields,
            questionTypes = input.selectedQuestionTypes,
            includeSolution = input.needSolution,
        )
        task.ensureActive()
        return when (input.searchMode) {
            SearchMode.KEYWORD -> keyword()
            SearchMode.SEMANTIC -> {
                val cfg = loadVectorConfig()
                val apiKey = readVectorApiKey()
                require(input.vectorReady && cfg.baseUrl.isNotBlank()) {
                    "语义索引尚未就绪，请先在「设置 → 索引与搜索优化」中配置并构建向量索引"
                }
                task.ensureActive()
                val hits = vectorIndex.searchSemantic(input.query, cfg.baseUrl, apiKey, cfg.model, limit = 50)
                task.ensureActive()
                val loaded = db.getQuestionsByIds(
                    hits.map { it.first },
                    includeSolution = input.needSolution,
                    scores = hits.associate { it.first to (it.second to "semantic") },
                )
                filterByQuestionTypes(loaded, input.selectedQuestionTypes).take(40)
            }
            SearchMode.HYBRID -> {
                val kw = keyword()
                task.ensureActive()
                val cfg = loadVectorConfig()
                val apiKey = readVectorApiKey()
                if (input.vectorReady && cfg.baseUrl.isNotBlank()) {
                    task.ensureActive()
                    val semHits = vectorIndex.searchSemantic(input.query, cfg.baseUrl, apiKey, cfg.model, limit = 40)
                    task.ensureActive()
                    val fused = vectorIndex.fuseRrf(kw.map { it.questionId }, semHits.map { it.first }, limit = 50)
                    val loaded = db.getQuestionsByIds(
                        fused.map { it.first },
                        includeSolution = input.needSolution,
                        scores = fused.associate { it.first to (it.second to "hybrid") },
                    )
                    filterByQuestionTypes(loaded, input.selectedQuestionTypes).take(40)
                } else {
                    kw
                }
            }
        }
    }

    // ==================== Personal Study Sub-Pages ====================

    fun loadStudySubPageData(historyFilter: String = _state.value.historyFilter) {
        scope.launch {
            val favs = db.listStudyItems("favorite", limit = 300)
            val wrongs = db.listStudyItems("wrong", limit = 300)
            val notes = db.listNotes(limit = 300)
            val history = db.listSessionHistory(historyFilter, limit = 100)
            val savedGen = savedFolderNavGen.get()
            val saved = _state.value
            val savedEntries = if (saved.savedLibraryKind.isNotBlank()) {
                db.browseSavedLibrary(saved.savedLibraryKind, saved.savedFolderPath)
            } else emptyList()
            val weak = runCatching { db.getWeakPointsAnalysis() }.getOrNull()
            _state.update {
                it.copy(
                    favorites = favs,
                    wrongItems = wrongs,
                    notes = notes,
                    sessionHistory = history,
                    historyFilter = historyFilter,
                    savedLibraryEntries = if (savedFolderNavGen.get() == savedGen &&
                        it.savedLibraryKind == saved.savedLibraryKind && it.savedFolderPath == saved.savedFolderPath
                    ) savedEntries else it.savedLibraryEntries,
                    weakPoints = weak,
                )
            }
        }
    }

    fun openSavedFolder(kind: String, path: String = "") {
        val normalized = QuestionBankOrdering.normalizeLibraryParent(path)
        val gen = savedFolderNavGen.incrementAndGet()
        _state.update {
            it.copy(
                savedLibraryKind = kind,
                savedFolderPath = normalized,
            )
        }
        scope.launch {
            val entries = db.browseSavedLibrary(kind, normalized)
            _state.update { current ->
                if (savedFolderNavGen.get() == gen && current.savedLibraryKind == kind &&
                    current.savedFolderPath == normalized
                ) current.copy(savedLibraryEntries = entries) else current
            }
        }
    }

    fun navigateUpSavedFolder(): Boolean {
        val saved = _state.value
        val current = saved.savedFolderPath
        val kind = saved.savedLibraryKind
        if (current.isEmpty() || kind.isEmpty()) return false
        val parent = current.substringBeforeLast('/', "")
        openSavedFolder(kind, parent)
        return true
    }

    fun clearAllSavedItems(kind: String) {
        scope.launch {
            val count = db.clearAllStudyItems(kind)
            _state.update { st ->
                if (st.savedLibraryKind == kind) {
                    st.copy(savedFolderPath = "", savedLibraryEntries = emptyList())
                } else st
            }
            loadStudySubPageData()
            refreshAllSnapshot()
            emitBanner(if (kind == "wrong") "已清空错题本（$count 题）" else "已清空收藏夹（$count 题）")
        }
    }

    fun startMockExam(config: MockExamConfig, onStarted: (() -> Unit)? = null) {
        scope.launch {
            runCatching {
                val session = db.createMockExamSession(config)
                _state.update {
                    it.copy(
                        activeSession = session,
                        sessionDrafts = emptyMap(),
                        showReviewScreen = false,
                        sheetAiConversationId = null,
                        sheetAiMessages = emptyList(),
                        sheetAiStreamingText = "",
                    )
                }
                withContext(Dispatchers.Main) { onStarted?.invoke() }
            }.onFailure { err -> emitBanner("智能组卷失败：${err.message}") }
        }
    }

    fun loadQuestionVersions(questionId: String) {
        scope.launch {
            runCatching {
                val detail = db.getQuestionVersions(questionId)
                _state.update { it.copy(activeQuestionVersions = detail) }
            }.onFailure { err -> emitBanner("读取版本差异失败：${err.message}") }
        }
    }

    fun dismissQuestionVersions() {
        _state.update { it.copy(activeQuestionVersions = null) }
    }

    fun updateSingleQuestion(
        occurrenceId: Long,
        rawType: String,
        stem: String,
        options: List<String>,
        answer: String,
        point: String,
        explanation: String,
        sourceCode: String = "",
        imageIds: List<String>? = null,
        onDone: (() -> Unit)? = null,
    ) {
        scope.launch {
            runCatching {
                db.updateOccurrenceQuestion(
                    occurrenceId = occurrenceId,
                    rawType = rawType,
                    stem = stem,
                    options = options,
                    answer = answer,
                    point = point,
                    explanation = explanation,
                    sourceCode = sourceCode,
                    imageIds = imageIds,
                )
                searches.onQuestionChanged(occurrenceId)
                val session = _state.value.activeSession?.let { db.getPracticeSession(it.sessionId) }
                _state.update { it.copy(activeSession = session ?: it.activeSession, bannerMessage = "已更新题目内容") }
                refreshAllSnapshot()
                refreshActiveOutlineSilently()
                withContext(Dispatchers.Main) { onDone?.invoke() }
            }.onFailure { err -> emitBanner("保存题目失败：${err.message}") }
        }
    }

    fun deleteSingleQuestion(occurrenceId: Long, onDone: (() -> Unit)? = null) {
        scope.launch {
            runCatching {
                val ok = db.deleteOccurrence(occurrenceId)
                if (ok) {
                    searches.onQuestionChanged(occurrenceId)
                    // 若当前正处于刷题会话中，同步刷新或关闭已清空的会话，避免残留已删题目
                    val curSession = _state.value.activeSession
                    if (curSession != null && curSession.items.any { it.question.occurrenceId == occurrenceId }) {
                        val reloaded = db.getPracticeSession(curSession.sessionId)
                        _state.update { st ->
                            st.copy(
                                activeSession = reloaded?.takeIf { it.items.isNotEmpty() },
                                showReviewScreen = if (reloaded == null || reloaded.items.isEmpty()) false else st.showReviewScreen,
                            )
                        }
                    }
                    refreshAllSnapshot()
                    refreshActiveOutlineSilently()
                    emitBanner("已删除该题")
                    withContext(Dispatchers.Main) { onDone?.invoke() }
                }
            }.onFailure { err -> emitBanner("删除题目失败：${err.message}") }
        }
    }

    fun renameOrMoveCollection(
        collectionId: String,
        newTitle: String,
        newExam: String,
        newKind: String,
        newSubject: String,
    ) {
        scope.launch {
            runCatching {
                db.renameOrMoveCollection(collectionId, newTitle, newExam, newKind, newSubject)
                refreshAllSnapshot()
                refreshActiveOutlineSilently()
                emitBanner("已更新题集信息与路径")
            }.onFailure { err -> emitBanner("修改题集失败：${err.message}") }
        }
    }

    fun mergeCollections(sourceIds: List<String>, targetId: String, deleteSources: Boolean) {
        scope.launch {
            runCatching {
                val added = db.mergeCollections(sourceIds, targetId, deleteSources)
                refreshAllSnapshot()
                emitBanner("已合并写入 $added 道题目")
            }.onFailure { err -> emitBanner("合并题集失败：${err.message}") }
        }
    }

    fun storeImageFromUri(uri: Uri, onStored: (String) -> Unit) {
        val ctx = appContext ?: return
        scope.launch {
            runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("无法读取图片")
                require(bytes.size <= 8 * 1024 * 1024) { "图片不能超过 8 MB" }
                val id = db.storeImageBytes(bytes)
                withContext(Dispatchers.Main) { onStored(id) }
            }.onFailure { err -> emitBanner("添加图片失败：${err.message}") }
        }
    }

    fun archiveSession(sessionId: String, archived: Boolean) {
        scope.launch {
            db.setSessionArchived(sessionId, archived)
            loadStudySubPageData()
            refreshAllSnapshot()
            emitBanner(if (archived) "已归档练习记录" else "已恢复练习记录")
        }
    }

    fun archiveAllSessions(statusFilter: String = "all") {
        scope.launch {
            val count = db.archiveAllSessions(statusFilter)
            loadStudySubPageData()
            refreshAllSnapshot()
            emitBanner(if (count > 0) "已一键归档 $count 条练习记录" else "当前没有可归档的练习记录")
        }
    }

    fun restoreAllArchivedSessions() {
        scope.launch {
            val count = db.restoreAllArchivedSessions()
            loadStudySubPageData()
            refreshAllSnapshot()
            emitBanner(if (count > 0) "已恢复 $count 条已归档记录" else "没有已归档的练习记录")
        }
    }

    fun deleteArchivedSession(sessionId: String) {
        scope.launch {
            val ok = db.deleteArchivedSession(sessionId)
            loadStudySubPageData()
            refreshAllSnapshot()
            emitBanner(if (ok) "已永久删除归档记录" else "仅已归档记录可永久删除")
        }
    }

    fun clearAllArchivedSessions() {
        scope.launch {
            val count = db.clearAllArchivedSessions()
            loadStudySubPageData()
            refreshAllSnapshot()
            emitBanner("已清空 $count 条已归档记录")
        }
    }

    fun updateStudyGoals(dailyQuestions: Int, dailyDurationMinutes: Int) {
        scope.launch {
            db.updateStudyGoals(dailyQuestions, dailyDurationMinutes)
            refreshAllSnapshot()
            emitBanner("已更新每日学习目标")
        }
    }

    // ==================== AI Assistant (Full Tab & In-Practice Drawer) ====================

    fun toggleAiRag() {
        _state.update { it.copy(aiRagEnabled = !it.aiRagEnabled) }
    }

    fun createNewAiConversation() {
        scope.launch {
            val created = db.createAiConversation("新学习对话")
            val convs = db.listAiConversations()
            _state.update {
                it.copy(
                    aiConversations = convs,
                    activeAiConversationId = created.conversationId,
                    activeAiMessages = emptyList(),
                    aiStreamingText = "",
                )
            }
        }
    }

    fun selectAiConversation(conversationId: String) {
        scope.launch {
            val msgs = db.listAiMessages(conversationId)
            _state.update {
                it.copy(
                    activeAiConversationId = conversationId,
                    activeAiMessages = msgs,
                    aiStreamingText = "",
                )
            }
        }
    }

    fun renameAiConversation(conversationId: String, newTitle: String) {
        scope.launch {
            db.renameAiConversation(conversationId, newTitle)
            _state.update { it.copy(aiConversations = db.listAiConversations()) }
        }
    }

    fun deleteAiConversation(conversationId: String) {
        scope.launch {
            db.deleteAiConversation(conversationId)
            val convs = db.listAiConversations()
            val nextId = if (_state.value.activeAiConversationId == conversationId) {
                convs.firstOrNull()?.conversationId
            } else _state.value.activeAiConversationId
            val msgs = nextId?.let { db.listAiMessages(it) }.orEmpty()
            _state.update {
                it.copy(
                    aiConversations = convs,
                    activeAiConversationId = nextId,
                    activeAiMessages = msgs,
                )
            }
        }
    }

    fun sendAiMessage(prompt: String, onCancelledRestoreDraft: ((String) -> Unit)? = null) {
        val ctx = appContext ?: return
        val cleaned = prompt.trim()
        if (cleaned.isEmpty() || _state.value.aiStreaming) return
        aiStreamJob?.cancel()
        aiStreamJob = scope.launch {
            val convId = _state.value.activeAiConversationId ?: db.createAiConversation(cleaned.take(20)).conversationId
            val history = db.listAiMessages(convId)
            if (history.isEmpty()) {
                db.renameAiConversation(convId, cleaned.take(24))
            }
            _state.update {
                it.copy(
                    activeAiConversationId = convId,
                    aiConversations = db.listAiConversations(),
                    aiStreaming = true,
                    aiStreamingText = "",
                )
            }
            try {
                val res = QuestionBankAiEngine.streamStudyAnswer(
                    context = ctx,
                    db = db,
                    userQuestion = cleaned,
                    history = history,
                    boundQuestion = null,
                    enableRag = _state.value.aiRagEnabled,
                ) { delta ->
                    _state.update { st -> st.copy(aiStreamingText = st.aiStreamingText + delta) }
                }
                db.appendAiExchange(convId, cleaned, res.content, res.citations)
                _state.update {
                    it.copy(
                        aiStreaming = false,
                        aiStreamingText = "",
                        activeAiMessages = db.listAiMessages(convId),
                        aiConversations = db.listAiConversations(),
                    )
                }
            } catch (_: CancellationException) {
                // 停止生成不保存半截记录，恢复原问题草稿
                _state.update { it.copy(aiStreaming = false, aiStreamingText = "") }
                withContext(Dispatchers.Main) { onCancelledRestoreDraft?.invoke(cleaned) }
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        aiStreaming = false,
                        aiStreamingText = "",
                        bannerMessage = "AI 回答失败：${err.message}",
                    )
                }
                withContext(Dispatchers.Main) { onCancelledRestoreDraft?.invoke(cleaned) }
            }
        }
    }

    fun stopAiStreaming() {
        aiStreamJob?.cancel()
    }

    fun regenerateLastAiAnswer() {
        val ctx = appContext ?: return
        val convId = _state.value.activeAiConversationId ?: return
        if (_state.value.aiStreaming) return
        val msgs = db.listAiMessages(convId)
        val lastAsst = msgs.lastOrNull()?.takeIf { it.role == "assistant" } ?: return
        val lastUser = msgs.dropLast(1).lastOrNull()?.takeIf { it.role == "user" } ?: return
        val priorHistory = msgs.dropLast(2)

        aiStreamJob?.cancel()
        aiStreamJob = scope.launch {
            _state.update { it.copy(aiStreaming = true, aiStreamingText = "") }
            try {
                val res = QuestionBankAiEngine.streamStudyAnswer(
                    context = ctx,
                    db = db,
                    userQuestion = lastUser.content,
                    history = priorHistory,
                    enableRag = _state.value.aiRagEnabled,
                ) { delta ->
                    _state.update { st -> st.copy(aiStreamingText = st.aiStreamingText + delta) }
                }
                db.replaceLastAssistantMessage(convId, lastAsst.messageId, res.content, res.citations)
                _state.update {
                    it.copy(
                        aiStreaming = false,
                        aiStreamingText = "",
                        activeAiMessages = db.listAiMessages(convId),
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(aiStreaming = false, aiStreamingText = "") }
            } catch (err: Exception) {
                _state.update { it.copy(aiStreaming = false, aiStreamingText = "", bannerMessage = "重新生成失败：${err.message}") }
            }
        }
    }

    /** 刷题答案解锁后打开题内 AI 抽屉：恢复同一 occurrence 最近绑定会话，不自动调用模型。 */
    fun openPracticeAiSheet(question: QuestionItem) {
        scope.launch {
            val conv = db.getOrCreateOccurrenceConversation(
                occurrenceId = question.occurrenceId,
                collectionId = question.collectionId,
                title = "讲题：${question.stem.take(20)}",
            )
            val msgs = db.listAiMessages(conv.conversationId)
            _state.update {
                it.copy(
                    sheetAiConversationId = conv.conversationId,
                    sheetAiMessages = msgs,
                    sheetAiStreamingText = "",
                    sheetAiStreaming = false,
                )
            }
        }
    }

    fun sendPracticeAiMessage(question: QuestionItem, prompt: String, onCancelledRestoreDraft: ((String) -> Unit)? = null) {
        val ctx = appContext ?: return
        val cleaned = prompt.trim()
        if (cleaned.isEmpty() || _state.value.sheetAiStreaming) return
        sheetAiStreamJob?.cancel()
        sheetAiStreamJob = scope.launch {
            val convId = _state.value.sheetAiConversationId
                ?: db.getOrCreateOccurrenceConversation(question.occurrenceId, question.collectionId, "讲题：${question.stem.take(20)}").conversationId
            val history = db.listAiMessages(convId)
            _state.update { it.copy(sheetAiConversationId = convId, sheetAiStreaming = true, sheetAiStreamingText = "") }
            try {
                val res = QuestionBankAiEngine.streamStudyAnswer(
                    context = ctx,
                    db = db,
                    userQuestion = cleaned,
                    history = history,
                    boundQuestion = question,
                    enableRag = true,
                ) { delta ->
                    _state.update { st -> st.copy(sheetAiStreamingText = st.sheetAiStreamingText + delta) }
                }
                db.appendAiExchange(convId, cleaned, res.content, res.citations)
                _state.update {
                    it.copy(
                        sheetAiStreaming = false,
                        sheetAiStreamingText = "",
                        sheetAiMessages = db.listAiMessages(convId),
                        aiConversations = db.listAiConversations(),
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(sheetAiStreaming = false, sheetAiStreamingText = "") }
                withContext(Dispatchers.Main) { onCancelledRestoreDraft?.invoke(cleaned) }
            } catch (err: Exception) {
                _state.update { it.copy(sheetAiStreaming = false, sheetAiStreamingText = "", bannerMessage = "讲题失败：${err.message}") }
                withContext(Dispatchers.Main) { onCancelledRestoreDraft?.invoke(cleaned) }
            }
        }
    }

    fun stopPracticeAiStreaming() {
        sheetAiStreamJob?.cancel()
    }

    fun regenerateLastPracticeAiAnswer(question: QuestionItem) {
        val ctx = appContext ?: return
        val convId = _state.value.sheetAiConversationId ?: return
        if (_state.value.sheetAiStreaming) return
        val msgs = db.listAiMessages(convId)
        val lastAsst = msgs.lastOrNull()?.takeIf { it.role == "assistant" } ?: return
        val lastUser = msgs.dropLast(1).lastOrNull()?.takeIf { it.role == "user" } ?: return
        val priorHistory = msgs.dropLast(2)

        sheetAiStreamJob?.cancel()
        sheetAiStreamJob = scope.launch {
            _state.update { it.copy(sheetAiStreaming = true, sheetAiStreamingText = "") }
            try {
                val res = QuestionBankAiEngine.streamStudyAnswer(
                    context = ctx,
                    db = db,
                    userQuestion = lastUser.content,
                    history = priorHistory,
                    boundQuestion = question,
                    enableRag = true,
                ) { delta ->
                    _state.update { st -> st.copy(sheetAiStreamingText = st.sheetAiStreamingText + delta) }
                }
                db.replaceLastAssistantMessage(convId, lastAsst.messageId, res.content, res.citations)
                _state.update {
                    it.copy(
                        sheetAiStreaming = false,
                        sheetAiStreamingText = "",
                        sheetAiMessages = db.listAiMessages(convId),
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(sheetAiStreaming = false, sheetAiStreamingText = "") }
            } catch (err: Exception) {
                _state.update { it.copy(sheetAiStreaming = false, sheetAiStreamingText = "", bannerMessage = "重新生成失败：${err.message}") }
            }
        }
    }

    // ==================== Import, Builder & Export ====================

    fun cancelImport() {
        importGen.incrementAndGet()
        importJob?.cancel()
    }

    fun stageImportFromUri(uri: Uri) {
        val ctx = appContext ?: return
        val prevJob = importJob
        prevJob?.cancel()
        val gen = importGen.incrementAndGet()
        // BANK-05: 选中新文件立即清空旧预检卡与旧暂存文件，防止失败后残留旧卡或继承旧替换选项。
        _state.value.stagedImportFile?.delete()
        _state.update {
            it.copy(
                importBusy = true,
                importProgressText = "正在读取并预检文件…",
                importPreview = null,
                stagedImportFile = null,
            )
        }
        importJob = scope.launch {
            prevJob?.join()
            if (importGen.get() != gen) return@launch
            try {
                val displayName = resolveDisplayName(ctx, uri) ?: "import.xlsx"
                val stagingDir = File(cacheDirProvider(), "import-staging").apply { mkdirs() }
                stagingDir.listFiles()?.forEach { it.delete() }
                val ext = displayName.substringAfterLast('.', "").lowercase().let { if (it.isEmpty()) "" else ".$it" }
                val staged = File(stagingDir, "staged_${System.currentTimeMillis()}_${gen}$ext")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(staged).use { output ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                        }
                    }
                } ?: error("无法读取所选文件")
                ensureActive()

                val preview = QuestionBankParsers.previewFile(
                    file = staged,
                    displayName = displayName,
                    sqliteDetailedInspector = { db.inspectExternalCatalogSqliteDetailed(it) },
                )
                if (importGen.get() != gen) {
                    staged.delete()
                    return@launch
                }
                _state.update {
                    it.copy(
                        importBusy = false,
                        importProgressText = "",
                        importPreview = preview,
                        stagedImportFile = staged,
                    )
                }
            } catch (_: CancellationException) {
                if (importGen.get() == gen) {
                    _state.update { it.copy(importBusy = false, importProgressText = "", bannerMessage = "已取消文件预检") }
                }
            } catch (err: Exception) {
                if (importGen.get() == gen) {
                    _state.update {
                        it.copy(
                            importBusy = false,
                            importProgressText = "",
                            bannerMessage = "预检失败：${err.message}",
                        )
                    }
                }
            }
        }
    }

    fun reanalyzeStagedImport(customMapping: Map<String, String>) {
        val file = _state.value.stagedImportFile ?: return
        val name = _state.value.importPreview?.fileName ?: file.name
        scope.launch {
            runCatching {
                val preview = QuestionBankParsers.previewFile(
                    file = file,
                    displayName = name,
                    customMapping = customMapping,
                    sqliteDetailedInspector = { db.inspectExternalCatalogSqliteDetailed(it) },
                )
                _state.update { it.copy(importPreview = preview, bannerMessage = "已按自定义映射重新预检（有效 ${preview.validRows} 条）") }
            }.onFailure { err -> emitBanner("重新映射失败：${err.message}") }
        }
    }

    fun commitStagedImport(
        exam: String,
        collectionKind: String,
        subject: String,
        title: String,
        customMapping: Map<String, String>? = null,
        replaceExistingSqlite: Boolean = false,
    ) {
        val file = _state.value.stagedImportFile ?: return
        val preview = _state.value.importPreview ?: return
        val prevJob = importJob
        prevJob?.cancel()
        val gen = importGen.incrementAndGet()
        importJob = scope.launch {
            prevJob?.join()
            if (importGen.get() != gen) return@launch
            _state.update { it.copy(importBusy = true, importProgressText = "正在导入题库…") }
            try {
                val checkActive = {
                    if (importGen.get() != gen) throw CancellationException("Import superseded")
                    if (!isActive) throw CancellationException("Import cancelled")
                }
                val result = importLocalFileSync(
                    file = file,
                    displayName = preview.fileName,
                    exam = exam,
                    collectionKind = collectionKind,
                    subject = subject,
                    title = title,
                    customMapping = customMapping ?: preview.suggestedMapping,
                    replaceExistingSqlite = replaceExistingSqlite,
                    onProgress = { msg ->
                        if (importGen.get() == gen) {
                            _state.update { it.copy(importProgressText = msg) }
                        }
                    },
                    checkActive = checkActive,
                )
                file.delete()
                refreshAllSnapshot()
                if (importGen.get() == gen) {
                    _state.update {
                        it.copy(
                            importBusy = false,
                            importProgressText = "",
                            importPreview = null,
                            stagedImportFile = null,
                            bannerMessage = result.summary,
                        )
                    }
                }
            } catch (_: CancellationException) {
                if (importGen.get() == gen) {
                    _state.update { it.copy(importBusy = false, importProgressText = "", bannerMessage = "已取消导入任务") }
                }
            } catch (err: Exception) {
                if (importGen.get() == gen) {
                    _state.update {
                        it.copy(
                            importBusy = false,
                            importProgressText = "",
                            bannerMessage = "导入失败：${err.message}",
                        )
                    }
                }
            }
        }
    }

    fun clearStagedImport() {
        _state.value.stagedImportFile?.delete()
        _state.update { it.copy(importPreview = null, stagedImportFile = null) }
    }

    /** 供 UI 与 AI 工具共用的统一本地文件导入入口。 */
    internal fun importLocalFileSync(
        file: File,
        displayName: String = file.name,
        exam: String = "",
        collectionKind: String = "",
        subject: String = "",
        title: String = "",
        customMapping: Map<String, String>? = null,
        replaceExistingSqlite: Boolean = false,
        onProgress: (String) -> Unit = {},
        checkActive: () -> Unit = {},
    ): ImportCommitResult {
        checkActive()
        val ext = "." + displayName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            ".sqlite3", ".sqlite", ".db" -> db.importExternalMedicalCatalogSqlite(
                sourceFile = file,
                replaceExisting = replaceExistingSqlite,
                onProgress = onProgress,
                checkActive = checkActive,
            )
            ".zip" -> {
                onProgress("正在解压并解析 ZIP 题库目录…")
                val tempDir = File(cacheDirProvider(), "zip-import-${System.currentTimeMillis()}")
                try {
                    val batch = QuestionBankParsers.parseZipArchive(file, tempDir, checkActive = checkActive)
                    require(batch.items.isNotEmpty()) {
                        batch.errors.firstOrNull() ?: "ZIP 归档中未找到有效题目"
                    }
                    // BANK-09: 整个 ZIP 批次在单一事务内原子提交，任一文件写入失败或取消则整批回滚，重试绝不重复追加。
                    db.runCatalogAtomicBatch {
                        var totalCols = 0
                        var totalQs = 0
                        var totalOccs = 0
                        var totalImgs = 0
                        var totalConflicts = 0
                        var totalSkippedRows = batch.skippedRowCount
                        var imagesUploaded = false
                        batch.items.forEachIndexed { idx, item ->
                            checkActive()
                            onProgress("正在导入 (${idx + 1}/${batch.items.size})：${item.relativePath}")
                            val relPath = if (exam.isNotBlank() && !item.relativePath.startsWith("$exam/")) {
                                "$exam/${item.relativePath}"
                            } else item.relativePath
                            val col = db.createOrGetCollection(relativePath = relPath, extension = item.extension)
                            val r = db.addQuestionsToCollection(
                                collectionId = col.collectionId,
                                rawQuestions = item.questions,
                                imagesById = if (!imagesUploaded) batch.imagesById else emptyMap(),
                            )
                            imagesUploaded = true
                            totalCols++
                            totalQs += r.questionsAdded
                            totalOccs += r.occurrencesAdded
                            totalImgs += r.imagesAdded
                            totalConflicts += r.conflictsRecorded
                            totalSkippedRows += r.skippedRows
                        }
                        val skipNote = buildString {
                            if (totalSkippedRows > 0) append("，跳过异常行 $totalSkippedRows 条")
                            if (batch.errors.isNotEmpty()) append("（另有 ${batch.errors.size} 条文件/行提示）")
                        }
                        ImportCommitResult(
                            collectionsAdded = totalCols,
                            questionsAdded = totalQs,
                            occurrencesAdded = totalOccs,
                            imagesAdded = totalImgs,
                            conflictsRecorded = totalConflicts,
                            skippedRows = totalSkippedRows + batch.errors.size,
                            summary = "ZIP 批量导入完成：$totalCols 个题集、$totalOccs 条原题（新增规范题 $totalQs 道）$skipNote",
                        )
                    }
                } finally {
                    tempDir.deleteRecursively()
                }
            }
            else -> {
                onProgress("正在解析 $displayName…")
                checkActive()
                val parsed = QuestionBankParsers.parseSingleFileRecords(file, ext, customMapping)
                require(parsed.questions.isNotEmpty()) {
                    parsed.errors.firstOrNull() ?: "文件中未解析出有效题目"
                }
                checkActive()
                val resolvedTitle = title.ifBlank { displayName.substringBeforeLast('.') }
                val resolvedExam = exam.ifBlank { "导入题库" }
                val parts = listOf(resolvedExam, collectionKind.trim(), subject.trim(), "$resolvedTitle$ext")
                    .filter { it.isNotEmpty() }
                val col = db.createOrGetCollection(
                    relativePath = parts.joinToString("/"),
                    exam = resolvedExam,
                    collectionKind = collectionKind,
                    subject = subject,
                    title = resolvedTitle,
                    extension = ext,
                )
                val r = db.addQuestionsToCollection(col.collectionId, parsed.questions)
                val totalSkipped = r.skippedRows + parsed.errors.size
                val skipSuffix = if (totalSkipped > 0) "，另有 $totalSkipped 行未导入" else ""
                r.copy(
                    collectionsAdded = 1,
                    skippedRows = totalSkipped,
                    summary = "已导入「$resolvedTitle」：${r.occurrencesAdded} 条原题（新增规范题 ${r.questionsAdded} 道）$skipSuffix",
                )
            }
        }
    }

    fun loadBuiltInDemoBank() {
        scope.launch {
            _state.update { it.copy(importBusy = true, importProgressText = "正在载入示例题库…") }
            runCatching {
                val r = QuestionBankParsers.loadDemoQuestions(db)
                refreshAllSnapshot()
                _state.update { it.copy(importBusy = false, importProgressText = "", bannerMessage = r.summary) }
            }.onFailure { err ->
                _state.update { it.copy(importBusy = false, importProgressText = "", bannerMessage = "载入失败：${err.message}") }
            }
        }
    }

    fun createCollectionAndAddQuestions(
        exam: String,
        collectionKind: String,
        subject: String,
        title: String,
        questions: List<RawQuestionInput>,
        onDone: ((CollectionSummary) -> Unit)? = null,
    ) {
        scope.launch {
            runCatching {
                val resolvedExam = exam.trim().ifBlank { "自建题库" }
                val resolvedTitle = title.trim().ifBlank { "未命名题集" }
                val relPath = listOf(resolvedExam, collectionKind.trim(), subject.trim(), "$resolvedTitle.manual")
                    .filter { it.isNotEmpty() }.joinToString("/")
                val col = db.createOrGetCollection(
                    relativePath = relPath,
                    exam = resolvedExam,
                    collectionKind = collectionKind.trim(),
                    subject = subject.trim(),
                    title = resolvedTitle,
                    extension = ".manual",
                )
                val r = if (questions.isNotEmpty()) db.addQuestionsToCollection(col.collectionId, questions) else null
                refreshAllSnapshot()
                emitBanner(
                    if (r != null) "已保存到「${col.title}」：写入 ${r.occurrencesAdded} 道题"
                    else "已创建题集「${col.title}」",
                )
                withContext(Dispatchers.Main) { onDone?.invoke(col) }
            }.onFailure { err -> emitBanner("创建失败：${err.message}") }
        }
    }

    fun addManualQuestionToCollection(collectionId: String, question: RawQuestionInput) {
        scope.launch {
            runCatching {
                val r = db.addQuestionsToCollection(collectionId, listOf(question))
                refreshAllSnapshot()
                refreshActiveOutlineSilently()
                emitBanner("已添加题目（共新增 ${r.occurrencesAdded} 题）")
            }.onFailure { err -> emitBanner("添加题目失败：${err.message}") }
        }
    }

    fun generateQuestionsWithAi(
        topic: String,
        count: Int,
        preferredType: String,
        targetExam: String,
        targetSubject: String,
        targetTitle: String,
    ) {
        val ctx = appContext ?: return
        scope.launch {
            _state.update { it.copy(importBusy = true, importProgressText = "正在调用 Kiyori AI 生成 $count 道题目…") }
            runCatching {
                val generated = QuestionBankAiEngine.generateStructuredQuestions(ctx, topic, count, preferredType)
                val resolvedTitle = targetTitle.trim().ifBlank { "AI出题_${topic.take(12)}" }
                val resolvedExam = targetExam.trim().ifBlank { "AI 智建题库" }
                val relPath = listOf(resolvedExam, targetSubject.trim(), "$resolvedTitle.manual")
                    .filter { it.isNotEmpty() }.joinToString("/")
                val col = db.createOrGetCollection(
                    relativePath = relPath,
                    exam = resolvedExam,
                    subject = targetSubject.trim(),
                    title = resolvedTitle,
                    extension = ".manual",
                )
                val r = db.addQuestionsToCollection(col.collectionId, generated)
                refreshAllSnapshot()
                _state.update {
                    it.copy(
                        importBusy = false,
                        importProgressText = "",
                        bannerMessage = "AI 已生成并写入「${col.title}」共 ${r.occurrencesAdded} 道题",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        importBusy = false,
                        importProgressText = "",
                        bannerMessage = "AI 自动出题失败：${err.message}",
                    )
                }
            }
        }
    }

    fun deleteCollection(collectionId: String) {
        scope.launch {
            runCatching {
                if (db.deleteCollection(collectionId)) {
                    if (_state.value.activeOutline?.collection?.collectionId == collectionId) {
                        closeCollectionOutline()
                    }
                    refreshAfterCatalogDeletion()
                    emitBanner("已删除题集")
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                emitBanner("删除题集失败：${error.message}")
            }
        }
    }

    fun exportCatalog(format: String, collectionId: String = "") {
        scope.launch {
            runCatching {
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                val ext = if (format.equals("csv", ignoreCase = true)) "csv" else "jsonl"
                val file = File(exportsDirProvider(), "question_bank_catalog_$stamp.$ext")
                val count = QuestionBankParsers.exportCatalogToFile(db, file, ext, collectionId)
                emitBanner("已导出 $count 条题目至 ${file.absolutePath}")
            }.onFailure { err -> emitBanner("导出题库失败：${err.message}") }
        }
    }

    fun exportStudyData(format: String) {
        scope.launch {
            runCatching {
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                val ext = if (format.equals("csv", ignoreCase = true)) "csv" else "jsonl"
                val file = File(exportsDirProvider(), "question_bank_study_$stamp.$ext")
                val count = QuestionBankParsers.exportStudyDataToFile(db, file, ext)
                emitBanner("已导出 $count 条学习记录至 ${file.absolutePath}")
            }.onFailure { err -> emitBanner("导出学习数据失败：${err.message}") }
        }
    }

    // ==================== Semantic Vector Config & Build ====================

    private val vectorKeyVault: QuestionBankVectorKeyVault? = appContext?.let { QuestionBankVectorKeyVault(it) }

    /** BANK-19: 暴露为 internal，供 AI 工具与 UI 共享同一安全密钥读取路径。 */
    internal fun readVectorApiKey(): String {
        val vault = vectorKeyVault
        if (vault != null) {
            val stored = vault.readKey()
            if (stored.isNotEmpty()) {
                if (db.getSetting("vector_api_key").isNotEmpty()) {
                    db.putSetting("vector_api_key", "")
                }
                return stored
            }
            val legacy = db.getSetting("vector_api_key").trim()
            if (legacy.isNotEmpty()) {
                vault.writeKey(legacy)
                db.putSetting("vector_api_key", "")
                return legacy
            }
            return ""
        }
        return db.getSetting("vector_api_key")
    }

    private fun writeVectorApiKey(apiKey: String) {
        val vault = vectorKeyVault
        if (vault != null) {
            vault.writeKey(apiKey)
            db.putSetting("vector_api_key", "")
        } else {
            db.putSetting("vector_api_key", apiKey.trim())
        }
    }

    fun saveVectorConfig(
        baseUrl: String,
        apiKey: String?,
        model: String,
        batchSize: Int = _state.value.vectorConfig.batchSize,
        concurrency: Int = _state.value.vectorConfig.concurrency,
        clearApiKey: Boolean = false,
    ) {
        scope.launch {
            runCatching {
                val trimmedUrl = baseUrl.trim()
                if (trimmedUrl.isNotBlank()) QuestionBankVectorIndex.deriveEmbeddingsUrl(trimmedUrl)
                val previousUrl = db.getSetting("vector_base_url").trim()
                val endpointChanged = previousUrl.isNotEmpty() && !previousUrl.equals(trimmedUrl, ignoreCase = true)
                db.putSetting("vector_base_url", trimmedUrl)
                // BANK-20: 切换嵌入服务地址且未输入新密钥，或用户主动要求清除时，自动清除旧服务凭据，禁止将旧密钥发往新服务。
                when {
                    clearApiKey -> writeVectorApiKey("")
                    !apiKey.isNullOrBlank() -> writeVectorApiKey(apiKey.trim())
                    endpointChanged -> writeVectorApiKey("")
                }
                db.putSetting("vector_model", model.trim().ifBlank { "Qwen/Qwen3-Embedding-0.6B" })
                db.putSetting("vector_batch_size", batchSize.coerceIn(8, 256).toString())
                db.putSetting("vector_concurrency", concurrency.coerceIn(1, 8).toString())
                vectorIndex.clearQueryCache()
                val msg = if (endpointChanged && apiKey.isNullOrBlank() && !clearApiKey) {
                    "已切换服务地址并清除原服务密钥，如需鉴权请填写新服务密钥"
                } else {
                    "已保存语义嵌入服务配置"
                }
                _state.update { it.copy(vectorConfig = loadVectorConfig(), bannerMessage = msg) }
            }.onFailure { err -> emitBanner("保存配置失败：${err.message}") }
        }
    }

    fun testVectorConnection() {
        scope.launch {
            val cfg = loadVectorConfig()
            val apiKey = readVectorApiKey()
            runCatching {
                val (dims, latencyMs) = vectorIndex.testConnection(cfg.baseUrl, apiKey, cfg.model)
                emitBanner("嵌入服务连通正常：维度 $dims · 延迟 ${latencyMs}ms")
            }.onFailure { err ->
                emitBanner("嵌入服务测试失败：${err.message}")
            }
        }
    }

    fun startBuildVectorIndex() {
        if (_state.value.vectorStatus.building) return
        vectorPauseRequested = false
        val buildGen = vectorBuildGen.incrementAndGet()
        val prevJob = vectorBuildJob
        prevJob?.cancel()
        vectorBuildJob = scope.launch {
            prevJob?.join()
            if (vectorBuildGen.get() != buildGen) return@launch
            val cfg = loadVectorConfig()
            val apiKey = readVectorApiKey()
            _state.update {
                it.copy(vectorStatus = it.vectorStatus.copy(building = true, paused = false, progressMessage = "准备并发构建向量索引…", lastError = null))
            }
            try {
                val status = vectorIndex.buildIndex(
                    db = db,
                    baseUrl = cfg.baseUrl,
                    apiKey = apiKey,
                    model = cfg.model,
                    batchSize = cfg.batchSize,
                    concurrency = cfg.concurrency,
                ) { done, total, msg ->
                    if (vectorBuildGen.get() != buildGen) return@buildIndex
                    _state.update {
                        it.copy(
                            vectorStatus = it.vectorStatus.copy(
                                building = true,
                                paused = false,
                                progressCount = done,
                                totalQuestions = total,
                                progressMessage = msg,
                            ),
                        )
                    }
                }
                if (vectorBuildGen.get() != buildGen) return@launch
                val storageStats = db.getStorageStats(vectorIndex.storageSizeBytes())
                _state.update {
                    it.copy(
                        vectorStatus = status,
                        storageStats = storageStats,
                        bannerMessage = "语义索引构建完成（共 ${status.indexedCount} 道题）",
                    )
                }
            } catch (_: CancellationException) {
                // 若已被新一轮构建或删除代际接管，旧协程取消分支不得覆盖新状态。
                if (vectorBuildGen.get() != buildGen) return@launch
                val wasPause = vectorPauseRequested
                val loaded = vectorIndex.loadStatus(_state.value.catalogStats.totalQuestions)
                val storageStats = db.getStorageStats(vectorIndex.storageSizeBytes())
                _state.update {
                    it.copy(
                        vectorStatus = loaded.copy(building = false, paused = wasPause),
                        storageStats = storageStats,
                        bannerMessage = if (wasPause) {
                            "已暂停语义索引构建（已保存 ${loaded.indexedCount} 条向量进度）"
                        } else {
                            "已取消语义索引构建"
                        },
                    )
                }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                if (vectorBuildGen.get() != buildGen) return@launch
                val reason = err.message ?: err.javaClass.simpleName
                val loaded = vectorIndex.loadStatus(_state.value.catalogStats.totalQuestions)
                val storageStats = db.getStorageStats(vectorIndex.storageSizeBytes())
                _state.update {
                    it.copy(
                        vectorStatus = loaded.copy(
                            building = false,
                            lastError = reason,
                        ),
                        storageStats = storageStats,
                        bannerMessage = "构建向量索引失败：$reason",
                    )
                }
            }
        }
    }

    fun pauseBuildVectorIndex() {
        vectorPauseRequested = true
        vectorBuildJob?.cancel()
    }

    fun cancelBuildVectorIndex() {
        vectorPauseRequested = false
        vectorBuildJob?.cancel()
    }

    fun deleteVectorIndex() {
        vectorPauseRequested = false
        vectorBuildGen.incrementAndGet()
        val prevJob = vectorBuildJob
        vectorBuildJob = null
        prevJob?.cancel()
        scope.launch {
            prevJob?.join()
            vectorIndex.deleteIndex()
            val loaded = vectorIndex.loadStatus(_state.value.catalogStats.totalQuestions)
            val storageStats = db.getStorageStats(vectorIndex.storageSizeBytes())
            _state.update {
                it.copy(
                    vectorStatus = loaded,
                    storageStats = storageStats,
                    bannerMessage = "已删除本地语义向量索引",
                )
            }
        }
    }

    // ==================== Helpers ====================

    private data class PersistedSearchPrefs(
        val mode: SearchMode,
        val types: Set<String>,
        val searchFields: Set<SearchField>,
        val displayFields: Set<SearchField>,
        val expanded: Boolean,
    )

    private fun loadSearchPrefs(): PersistedSearchPrefs {
        val mode = SearchMode.fromWire(db.getSetting("search_mode", "keyword"))
        val types = db.getSetting("search_types", "")
            .split('|').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val sFields = db.getSetting("search_fields", "")
            .split(',').mapNotNull { SearchField.fromWire(it) }.toSet().ifEmpty { SearchField.ALL }
        val dFields = db.getSetting("display_fields", "")
            .split(',').mapNotNull { SearchField.fromWire(it) }.toSet().ifEmpty { SearchField.ALL }
        val expanded = db.getSetting("search_settings_expanded", "1") != "0"
        return PersistedSearchPrefs(mode, types, sFields, dFields, expanded)
    }

    private fun persistSearchPrefsAsync() {
        val st = _state.value
        scope.launch {
            runCatching {
                db.putSetting("search_mode", st.searchMode.wire)
                db.putSetting("search_types", st.selectedQuestionTypes.joinToString("|"))
                db.putSetting("search_fields", st.searchFields.joinToString(",") { it.wire })
                db.putSetting("display_fields", st.displayFields.joinToString(",") { it.wire })
                db.putSetting("search_settings_expanded", if (st.searchSettingsExpanded) "1" else "0")
            }
        }
    }

    private fun loadComfortSettings(): PracticeComfortSettings {
        val fontLevel = db.getSetting("practice_font_scale", "1").toIntOrNull()?.coerceIn(0, 3) ?: 1
        val swipe = db.getSetting("practice_swipe_enabled", "1") != "0"
        val delayMs = db.getSetting("practice_speed_delay_ms", "350").toLongOrNull()?.let {
            if (it in setOf(0L, 350L, 800L)) it else 350L
        } ?: 350L
        val streak = db.getSetting("wrong_auto_remove_streak", "0").toIntOrNull()?.coerceIn(0, 10) ?: 0
        return PracticeComfortSettings(fontLevel, swipe, delayMs, streak)
    }

    private fun loadVectorConfig(): VectorIndexConfig {
        val baseUrl = db.getSetting("vector_base_url")
        val key = readVectorApiKey()
        val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
        val batchSize = db.getSetting("vector_batch_size", "64").toIntOrNull()?.coerceIn(8, 256) ?: 64
        val concurrency = db.getSetting("vector_concurrency", "4").toIntOrNull()?.coerceIn(1, 8) ?: 4
        val masked = if (key.length > 8) "${key.take(4)}••••${key.takeLast(4)}" else if (key.isNotEmpty()) "••••" else ""
        return VectorIndexConfig(
            baseUrl = baseUrl,
            apiKeyMasked = masked,
            hasApiKey = key.isNotEmpty(),
            model = model,
            batchSize = batchSize,
            concurrency = concurrency,
        )
    }

    private fun refreshTodayAndOutlineSilently() {
        val today = db.getTodaySummary()
        _state.update { it.copy(todaySummary = today, revision = it.revision + 1) }
        refreshActiveOutlineSilently()
    }

    private fun refreshActiveOutlineSilently() {
        val cur = _state.value.activeOutline ?: return
        val updated = db.getCollectionOutline(cur.collection.collectionId, cur.savedKind) ?: return
        val ordered = QuestionBankOrdering.sortOutlineSlots(updated.items, _state.value.outlineOrderMode)
        _state.update { it.copy(activeOutline = updated, outlineOrderedSlots = ordered) }
    }

    private fun filterByQuestionTypes(items: List<QuestionItem>, types: Set<String>): List<QuestionItem> {
        if (types.isEmpty()) return items
        val normalized = types.map { QuestionBankOrdering.questionTypeLabel(it, it) }.toSet()
        return items.filter { it.typeLabel in normalized }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        @Volatile
        private var instance: QuestionBankWorkspace? = null

        /** SNAP-03: 在应用快照恢复维护窗口内排空后台作业并关闭长期存活的题库 SQLite 连接。 */
        fun closeActiveInstanceForMaintenance() {
            val active = instance ?: return
            active.ftsStopRequested = true
            active.vectorPauseRequested = true
            active.importGen.incrementAndGet()
            active.searches.invalidate()
            runCatching { active.importJob?.cancel() }
            runCatching { active.ftsIndexJob?.cancel() }
            runCatching { active.vectorBuildJob?.cancel() }
            active.db.close()
        }

        fun getInstance(context: Context): QuestionBankWorkspace {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext
                    val rootDir = KiyoriPaths.questionBankRootDir(appCtx)
                    val db = QuestionBankDatabase(rootDir, AndroidQbSqliteDriver)
                    val vectorIndex = QuestionBankVectorIndex(rootDir)
                    QuestionBankWorkspace(
                        appContext = appCtx,
                        db = db,
                        vectorIndex = vectorIndex,
                        cacheDirProvider = { KiyoriPaths.questionBankCacheDir(appCtx) },
                        exportsDirProvider = { KiyoriPaths.questionBankExportsDir() },
                    ).also { instance = it }
                }
            }
        }
    }
}
