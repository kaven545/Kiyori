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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class QuestionBankUiState(
    val initialized: Boolean = false,
    val revision: Long = 0L,
    val bannerMessage: String? = null,
    // Stats & today summary
    val catalogStats: CatalogStats = CatalogStats(),
    val todaySummary: TodayStudySummary? = null,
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
    // Search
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
    // Personal study sub-pages
    val favorites: List<StudyItemRecord> = emptyList(),
    val wrongItems: List<StudyItemRecord> = emptyList(),
    val notes: List<QuestionNoteRecord> = emptyList(),
    val sessionHistory: List<PracticeSessionSummary> = emptyList(),
    val historyFilter: String = "all",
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

    private var aiStreamJob: Job? = null
    private var sheetAiStreamJob: Job? = null
    private var vectorBuildJob: Job? = null

    fun initializeAsync() {
        if (_state.value.initialized) {
            refreshOverviewAsync()
            return
        }
        scope.launch {
            runCatching {
                db.ensureInitialized()
                refreshAllSnapshot()
            }.onFailure { err ->
                emitBanner("题库初始化失败：${err.message}")
            }
        }
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = null) }
    }

    fun emitBanner(message: String) {
        _state.update { it.copy(bannerMessage = message) }
    }

    fun refreshOverviewAsync() {
        scope.launch {
            runCatching { refreshAllSnapshot() }
        }
    }

    internal fun refreshAllSnapshot() {
        db.ensureInitialized()
        val stats = db.getCatalogStats()
        val today = db.getTodaySummary()
        val currentPath = _state.value.currentFolderPath
        val entries = db.browseLibrary(currentPath)
        val roots = db.browseLibrary("")
        val vConfig = loadVectorConfig()
        val vStatus = vectorIndex.loadStatus(stats.totalQuestions)
        val convs = db.listAiConversations()
        val activeConvId = _state.value.activeAiConversationId?.takeIf { id -> convs.any { it.conversationId == id } }
            ?: convs.firstOrNull()?.conversationId
        val activeMsgs = activeConvId?.let { db.listAiMessages(it) }.orEmpty()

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

        _state.update {
            it.copy(
                initialized = true,
                revision = it.revision + 1,
                catalogStats = stats,
                todaySummary = today,
                libraryEntries = entries,
                categoryRoots = roots,
                selectedCategoryExam = selectedExam,
                selectedCategoryKind = selectedKind,
                categoryKinds = kinds,
                categorySubjects = subjects,
                aiConversations = convs,
                activeAiConversationId = activeConvId,
                activeAiMessages = activeMsgs,
                vectorConfig = vConfig,
                vectorStatus = if (it.vectorStatus.building) it.vectorStatus else vStatus,
            )
        }
    }

    // ==================== Library Navigation ====================

    fun setBrowseStyle(style: LibraryBrowseStyle) {
        _state.update { it.copy(browseStyle = style) }
    }

    fun openFolder(path: String) {
        scope.launch {
            val normalized = QuestionBankOrdering.normalizeLibraryParent(path)
            val entries = db.browseLibrary(normalized)
            _state.update { it.copy(currentFolderPath = normalized, libraryEntries = entries) }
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
            val subtree = db.browseLibraryTree(path, maxDepth = 3)
            _state.update { it.copy(expandedSubjectNodes = it.expandedSubjectNodes + (path to subtree)) }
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
        scope.launch {
            runCatching { db.updateSessionCursor(session.sessionId, position, durationMs) }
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
                    it.copy(
                        activeSession = refreshedSession ?: it.activeSession,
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

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setSearchMode(mode: SearchMode) {
        _state.update { st ->
            val fields = if (mode != SearchMode.KEYWORD && SearchField.STEM !in st.searchFields) {
                st.searchFields + SearchField.STEM
            } else st.searchFields
            st.copy(searchMode = mode, searchFields = fields)
        }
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
    }

    fun toggleSearchSettingsExpanded() {
        _state.update { it.copy(searchSettingsExpanded = !it.searchSettingsExpanded) }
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
    }

    fun executeSearch(explicitQuery: String? = null) {
        val st = _state.value
        val q = (explicitQuery ?: st.searchQuery).trim()
        if (q.isEmpty()) {
            _state.update { it.copy(searchResults = emptyList(), searchLastQuery = "") }
            return
        }
        scope.launch {
            _state.update { it.copy(searchLoading = true, searchQuery = q) }
            runCatching {
                val needSolution = st.displayFields.any { it != SearchField.STEM }
                val results: List<QuestionItem> = when (st.searchMode) {
                    SearchMode.KEYWORD -> db.searchKeyword(
                        query = q,
                        limit = 40,
                        searchFields = st.searchFields,
                        questionTypes = st.selectedQuestionTypes,
                        includeSolution = needSolution,
                    )
                    SearchMode.SEMANTIC -> {
                        val cfg = loadVectorConfig()
                        val apiKey = db.getSetting("vector_api_key")
                        require(st.vectorStatus.ready && cfg.baseUrl.isNotBlank()) {
                            "语义索引尚未就绪，请先在「管理 → 语义搜索」中配置并构建向量索引"
                        }
                        val hits = vectorIndex.searchSemantic(q, cfg.baseUrl, apiKey, cfg.model, limit = 50)
                        val loaded = db.getQuestionsByIds(
                            hits.map { it.first },
                            includeSolution = needSolution,
                            scores = hits.associate { it.first to (it.second to "semantic") },
                        )
                        filterByQuestionTypes(loaded, st.selectedQuestionTypes).take(40)
                    }
                    SearchMode.HYBRID -> {
                        val kw = db.searchKeyword(
                            query = q,
                            limit = 40,
                            searchFields = st.searchFields,
                            questionTypes = st.selectedQuestionTypes,
                            includeSolution = needSolution,
                        )
                        val cfg = loadVectorConfig()
                        val apiKey = db.getSetting("vector_api_key")
                        if (st.vectorStatus.ready && cfg.baseUrl.isNotBlank()) {
                            val semHits = vectorIndex.searchSemantic(q, cfg.baseUrl, apiKey, cfg.model, limit = 40)
                            val fused = vectorIndex.fuseRrf(kw.map { it.questionId }, semHits.map { it.first }, limit = 50)
                            val loaded = db.getQuestionsByIds(
                                fused.map { it.first },
                                includeSolution = needSolution,
                                scores = fused.associate { it.first to (it.second to "hybrid") },
                            )
                            filterByQuestionTypes(loaded, st.selectedQuestionTypes).take(40)
                        } else {
                            kw
                        }
                    }
                }
                _state.update {
                    it.copy(
                        searchLoading = false,
                        searchResults = results,
                        searchLastQuery = q,
                        searchUsedMode = st.searchMode,
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(searchLoading = false, bannerMessage = "搜题失败：${err.message}") }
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
            _state.update {
                it.copy(
                    favorites = favs,
                    wrongItems = wrongs,
                    notes = notes,
                    sessionHistory = history,
                    historyFilter = historyFilter,
                )
            }
        }
    }

    fun archiveSession(sessionId: String, archived: Boolean) {
        scope.launch {
            db.setSessionArchived(sessionId, archived)
            loadStudySubPageData()
            emitBanner(if (archived) "已归档练习记录" else "已恢复练习记录")
        }
    }

    fun deleteArchivedSession(sessionId: String) {
        scope.launch {
            val ok = db.deleteArchivedSession(sessionId)
            loadStudySubPageData()
            emitBanner(if (ok) "已永久删除归档记录" else "仅已归档记录可永久删除")
        }
    }

    fun clearAllArchivedSessions() {
        scope.launch {
            val count = db.clearAllArchivedSessions()
            loadStudySubPageData()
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

    // ==================== Import, Builder & Export ====================

    fun stageImportFromUri(uri: Uri) {
        val ctx = appContext ?: return
        scope.launch {
            _state.update { it.copy(importBusy = true, importProgressText = "正在读取并预检文件…") }
            runCatching {
                val displayName = resolveDisplayName(ctx, uri) ?: "import.xlsx"
                val stagingDir = File(cacheDirProvider(), "import-staging").apply { mkdirs() }
                stagingDir.listFiles()?.forEach { it.delete() }
                val ext = displayName.substringAfterLast('.', "").lowercase().let { if (it.isEmpty()) "" else ".$it" }
                val staged = File(stagingDir, "staged_${System.currentTimeMillis()}$ext")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(staged).use { output -> input.copyTo(output) }
                } ?: error("无法读取所选文件")

                val preview = QuestionBankParsers.previewFile(
                    file = staged,
                    displayName = displayName,
                    sqliteInspector = { db.inspectExternalCatalogSqlite(it) },
                )
                _state.update {
                    it.copy(
                        importBusy = false,
                        importProgressText = "",
                        importPreview = preview,
                        stagedImportFile = staged,
                    )
                }
            }.onFailure { err ->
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

    fun reanalyzeStagedImport(customMapping: Map<String, String>) {
        val file = _state.value.stagedImportFile ?: return
        val name = _state.value.importPreview?.fileName ?: file.name
        scope.launch {
            runCatching {
                val preview = QuestionBankParsers.previewFile(
                    file = file,
                    displayName = name,
                    customMapping = customMapping,
                    sqliteInspector = { db.inspectExternalCatalogSqlite(it) },
                )
                _state.update { it.copy(importPreview = preview) }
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
        scope.launch {
            _state.update { it.copy(importBusy = true, importProgressText = "正在导入题库…") }
            runCatching {
                val result = importLocalFileSync(
                    file = file,
                    displayName = preview.fileName,
                    exam = exam,
                    collectionKind = collectionKind,
                    subject = subject,
                    title = title,
                    customMapping = customMapping ?: preview.suggestedMapping,
                    replaceExistingSqlite = replaceExistingSqlite,
                    onProgress = { msg -> _state.update { it.copy(importProgressText = msg) } },
                )
                file.delete()
                refreshAllSnapshot()
                _state.update {
                    it.copy(
                        importBusy = false,
                        importProgressText = "",
                        importPreview = null,
                        stagedImportFile = null,
                        bannerMessage = result.summary,
                    )
                }
            }.onFailure { err ->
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
    ): ImportCommitResult {
        val ext = "." + displayName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            ".sqlite3", ".sqlite", ".db" -> db.importExternalMedicalCatalogSqlite(
                sourceFile = file,
                replaceExisting = replaceExistingSqlite,
                onProgress = onProgress,
            )
            ".zip" -> {
                onProgress("正在解压并解析 ZIP 题库目录…")
                val tempDir = File(cacheDirProvider(), "zip-import-${System.currentTimeMillis()}")
                try {
                    val batch = QuestionBankParsers.parseZipArchive(file, tempDir)
                    require(batch.items.isNotEmpty()) {
                        batch.errors.firstOrNull() ?: "ZIP 归档中未找到有效题目"
                    }
                    var totalCols = 0
                    var totalQs = 0
                    var totalOccs = 0
                    var totalImgs = 0
                    var totalConflicts = 0
                    var imagesUploaded = false
                    batch.items.forEachIndexed { idx, item ->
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
                    }
                    ImportCommitResult(
                        collectionsAdded = totalCols,
                        questionsAdded = totalQs,
                        occurrencesAdded = totalOccs,
                        imagesAdded = totalImgs,
                        conflictsRecorded = totalConflicts,
                        skippedRows = batch.errors.size,
                        summary = "ZIP 批量导入完成：$totalCols 个题集、$totalOccs 条原题（新增规范题 $totalQs 道）",
                    )
                } finally {
                    tempDir.deleteRecursively()
                }
            }
            else -> {
                onProgress("正在解析 $displayName…")
                val parsed = QuestionBankParsers.parseSingleFileRecords(file, ext, customMapping)
                require(parsed.questions.isNotEmpty()) {
                    parsed.errors.firstOrNull() ?: "文件中未解析出有效题目"
                }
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
                r.copy(collectionsAdded = 1, summary = "已导入「$resolvedTitle」：${r.occurrencesAdded} 条原题（新增规范题 ${r.questionsAdded} 道）")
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
            if (db.deleteCollection(collectionId)) {
                if (_state.value.activeOutline?.collection?.collectionId == collectionId) {
                    closeCollectionOutline()
                }
                refreshAllSnapshot()
                emitBanner("已删除题集")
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

    fun saveVectorConfig(baseUrl: String, apiKey: String?, model: String) {
        scope.launch {
            runCatching {
                if (baseUrl.isNotBlank()) QuestionBankVectorIndex.deriveEmbeddingsUrl(baseUrl)
                db.putSetting("vector_base_url", baseUrl.trim())
                if (!apiKey.isNullOrBlank()) {
                    db.putSetting("vector_api_key", apiKey.trim())
                }
                db.putSetting("vector_model", model.trim().ifBlank { "Qwen/Qwen3-Embedding-0.6B" })
                _state.update { it.copy(vectorConfig = loadVectorConfig(), bannerMessage = "已保存语义嵌入服务配置") }
            }.onFailure { err -> emitBanner("保存配置失败：${err.message}") }
        }
    }

    fun startBuildVectorIndex() {
        if (_state.value.vectorStatus.building) return
        vectorBuildJob?.cancel()
        vectorBuildJob = scope.launch {
            val cfg = loadVectorConfig()
            val apiKey = db.getSetting("vector_api_key")
            _state.update {
                it.copy(vectorStatus = it.vectorStatus.copy(building = true, progressMessage = "准备构建向量索引…", lastError = null))
            }
            try {
                val status = vectorIndex.buildIndex(db, cfg.baseUrl, apiKey, cfg.model) { done, total, msg ->
                    _state.update {
                        it.copy(
                            vectorStatus = it.vectorStatus.copy(
                                building = true,
                                progressCount = done,
                                totalQuestions = total,
                                progressMessage = msg,
                            ),
                        )
                    }
                }
                _state.update { it.copy(vectorStatus = status, bannerMessage = "语义索引构建完成（共 ${status.indexedCount} 道题）") }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        vectorStatus = vectorIndex.loadStatus(it.catalogStats.totalQuestions),
                        bannerMessage = "已取消语义索引构建",
                    )
                }
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        vectorStatus = vectorIndex.loadStatus(it.catalogStats.totalQuestions).copy(lastError = err.message),
                        bannerMessage = "构建向量索引失败：${err.message}",
                    )
                }
            }
        }
    }

    fun cancelBuildVectorIndex() {
        vectorBuildJob?.cancel()
    }

    fun deleteVectorIndex() {
        scope.launch {
            vectorIndex.deleteIndex()
            _state.update {
                it.copy(
                    vectorStatus = vectorIndex.loadStatus(it.catalogStats.totalQuestions),
                    bannerMessage = "已删除本地语义向量索引",
                )
            }
        }
    }

    // ==================== Helpers ====================

    private fun loadVectorConfig(): VectorIndexConfig {
        val baseUrl = db.getSetting("vector_base_url")
        val key = db.getSetting("vector_api_key")
        val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
        val masked = if (key.length > 8) "${key.take(4)}••••${key.takeLast(4)}" else if (key.isNotEmpty()) "••••" else ""
        return VectorIndexConfig(
            baseUrl = baseUrl,
            apiKeyMasked = masked,
            hasApiKey = key.isNotEmpty(),
            model = model,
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
