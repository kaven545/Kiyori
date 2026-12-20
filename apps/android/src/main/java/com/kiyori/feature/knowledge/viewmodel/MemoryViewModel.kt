package com.kiyori.feature.knowledge.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.kiyori.runtime.api.chat.library.MemoryResultProjection
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.DocumentChunk
import com.ai.assistance.operit.data.model.EmbeddingDimensionUsage
import com.ai.assistance.operit.data.model.EmbeddingRebuildProgress
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchDebugInfo
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.ai.assistance.operit.data.model.ToolParameter
import com.google.gson.Gson
import com.kiyori.capability.ai.memory.MemoryGraphEdge
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.data.repository.MemorySpaceInsights
import com.kiyori.data.repository.memory.MemoryActivityEvent
import com.kiyori.data.repository.memory.MemoryProposal
import com.kiyori.data.repository.memory.MemoryProposalAction
import com.kiyori.data.repository.memory.MemoryProposalStatus
import com.kiyori.feature.knowledge.screens.graph.model.Graph
import com.kiyori.feature.knowledge.screens.graph.model.Node
import com.kiyori.feature.knowledge.screens.graph.model.toPresentationGraph
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.AIToolHandler
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Memory UI State Represents the current state of the Memory screen. */
data class MemoryUiState(
        val libraryKind: String = MemoryLibraryPolicy.ALL,
        val showArchived: Boolean = false,
        val showGraph: Boolean = false,
        val categoryFilter: String? = null,
        val tagFilter: String? = null,
        /** 只在日记范围生效：active = 进行中，closed = 已完结。 */
        val diaryStatusFilter: String? = null,
        val pinnedOnlyFilter: Boolean = false,
        val aiDisabledOnlyFilter: Boolean = false,
        val sortByTitle: Boolean = false,
        val sortMode: MemorySearchSort = MemorySearchSort.RELEVANCE,
        val availableTags: List<String> = emptyList(),
        val childFolderCounts: Map<String, Int> = emptyMap(),
        val cardCognition: Map<Long, MemoryCognitivePolicy.Snapshot> = emptyMap(),
        val diaryPreviews: Map<Long, MemoryDiaryPolicy.Preview> = emptyMap(),
        val linkCountByMemoryId: Map<Long, Int> = emptyMap(),
        val selectedMemoryNeighbors: List<MemoryRepository.MemoryNeighborLink> = emptyList(),
        val supersedesMemory: Memory? = null,
        val supersededByMemory: Memory? = null,
        val insights: MemorySpaceInsights = MemorySpaceInsights(),
        val isInsightsSheetVisible: Boolean = false,
        val isInsightsLoading: Boolean = false,
        // --- 提案审阅与活动回执 ---
        val pendingProposals: List<MemoryProposal> = emptyList(),
        val activities: List<MemoryActivityEvent> = emptyList(),
        val isReviewSheetVisible: Boolean = false,
        val reviewSheetInitialTab: Int = 0,
        // --- JSON 导入预演（持久化在 ViewModel，旋转不丢失） ---
        val pendingJsonImportPayload: String? = null,
        val pendingJsonImportPreview: MemoryRepository.MemoryImportPreview? = null,
        val isListSelectionMode: Boolean = false,
        val selectedMemoryIds: Set<Long> = emptySet(),
        val linkingSourceMemory: Memory? = null,
        val movingMemoryIds: List<Long> = emptyList(),
        val mergingMemories: List<Memory> = emptyList(),
        val isSaving: Boolean = false,
        val isImporting: Boolean = false,
        val canRetryImport: Boolean = false,
        val importProgress: String? = null,
        val importFailures: List<String> = emptyList(),
        val embeddingUsageError: String? = null,
        val isEmbeddingUsageLoading: Boolean = false,
        val memories: List<Memory> = emptyList(), // Keep for potential list view
        val graph: Graph = Graph(emptyList(), emptyList()),
        val selectedMemory: Memory? = null,
        val selectedNodeId: String? = null,
        val isLoading: Boolean = false,
        val searchQuery: String = "",
        val appliedSearchQuery: String = "",
        val error: String? = null,
        val editingMemory: Memory? = null, // 新增：用于编辑/新建
        val creatingLibraryKind: String? = null,
        val isEditing: Boolean = false, // 新增：是否处于编辑/新建状态
        val isLinkingMode: Boolean = false, // 是否处于连接模式
        val linkingNodeIds: List<String> = emptyList(), // 已选择的连接节点
        val selectedEdge: MemoryGraphEdge? = null,
        val editingEdge: MemoryGraphEdge? = null,
        val isEditingEdge: Boolean = false,
        val isBoxSelectionMode: Boolean = false, // 新增：是否处于框选模式
        val boxSelectedNodeIds: Set<String> = emptySet(), // 新增：框选中的节点ID
        val showBatchDeleteConfirm: Boolean = false, // 新增：是否显示批量删除确认对话框

        // --- 新增：文档相关状态 ---
        val selectedDocumentChunks: List<DocumentChunk> = emptyList(),
        val documentSearchQuery: String = "",
        val isDocumentViewOpen: Boolean = false,

        // --- 新增：工具测试相关状态 ---
        val isToolTestDialogVisible: Boolean = false,
        val toolTestResult: String = "",
        val isToolTestLoading: Boolean = false,

        // --- 新增：文件夹相关状态 ---
        val folderPaths: List<String> = emptyList(), // 所有文件夹路径
        val selectedFolderPath: String = "", // 当前选中的文件夹路径，空字符串表示显示全部

        // --- 新增：搜索设置 ---
        val isSearchSettingsDialogVisible: Boolean = false,
        val searchConfig: MemorySearchConfig = MemorySearchConfig(),
        val autoSaveIntervalMinutes: Int = MemorySearchSettingsPreferences.DEFAULT_AUTO_SAVE_INTERVAL_MINUTES,
        val memoryExtractionCustomRules: String =
            MemorySearchSettingsPreferences.DEFAULT_MEMORY_EXTRACTION_CUSTOM_RULES,
        val autoExtractReviewMode: String = MemorySearchSettingsPreferences.REVIEW_MODE_REVIEW_FIRST,
        val defaultStartupKind: String = MemoryLibraryPolicy.ALL,
        val cloudEmbeddingConfig: CloudEmbeddingConfig = CloudEmbeddingConfig(),
        val embeddingDimensionUsage: EmbeddingDimensionUsage = EmbeddingDimensionUsage(),
        val isEmbeddingRebuildRunning: Boolean = false,
        val embeddingRebuildProgress: EmbeddingRebuildProgress = EmbeddingRebuildProgress(),

        // --- 搜索模拟 ---
        val isSearchSimulationDialogVisible: Boolean = false,
        val searchSimulationQuery: String = "",
        val isSearchSimulationRunning: Boolean = false,
        val searchSimulationResult: MemorySearchDebugInfo? = null,
        val searchSimulationPayloadPreview: String = "",
        val searchSimulationError: String? = null,
        val message: String? = null
)

/**
 * ViewModel for the Memory/Memory Library screen. It handles the business logic for interacting
 * with the MemoryRepository.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
class MemoryViewModel(
    private val repository: MemoryRepository,
    private val context: Context,
    private val profileId: String
) : ViewModel() {

    companion object {
        private const val TAG = "MemoryViewModel"
    }

    private val searchSettingsPreferences = MemorySearchSettingsPreferences(context, profileId)
    private val _uiState = MutableStateFlow(
        MemoryUiState(
            libraryKind = searchSettingsPreferences.loadDefaultStartupKind(),
            showGraph = searchSettingsPreferences.loadGraphVisible(),
            searchConfig = searchSettingsPreferences.load(),
            autoExtractReviewMode = searchSettingsPreferences.loadAutoExtractReviewMode(),
            defaultStartupKind = searchSettingsPreferences.loadDefaultStartupKind(),
        )
    )
    val uiState: StateFlow<MemoryUiState> = _uiState.asStateFlow()
    /** 搜索、文件夹切换和刷新可能重叠；旧图谱不能覆盖最新查询结果。 */
    private val searchGeneration = AtomicLong(0)
    private var searchJob: Job? = null
    private var insightsJob: Job? = null
    private var embeddingUsageJob: Job? = null
    private var settingsLoadJob: Job? = null
    private var folderJob: Job? = null
    private val simulationGeneration = AtomicLong(0)
    private var simulationJob: Job? = null
    private val documentSearchGeneration = AtomicLong(0)

    /** 记忆库按空间 key 驻留于外围 ViewModelStore；不可见或切走空间时仅标记脏位，回到可见再合并刷新。 */
    @Volatile
    private var screenVisible: Boolean = true
    @Volatile
    private var pendingExternalRefresh: Boolean = false

    fun setScreenVisible(visible: Boolean) {
        val wasVisible = screenVisible
        screenVisible = visible
        if (!visible) insightsJob?.cancel()
        if (visible && !wasVisible) scheduleLazyInsightsRefresh()
        if (visible && !wasVisible && pendingExternalRefresh) {
            pendingExternalRefresh = false
            refreshCurrentSearch()
            loadFolderPaths()
        }
    }

    init {
        loadSettings(openAfterLoad = false)
        // 索引统计仅在设置打开时扫描，普通列表首屏不读取整库向量，也不阻塞于全库健康分析。
        loadMemoryGraph()
        loadFolderPaths()
        scheduleLazyInsightsRefresh()
        viewModelScope.launch {
            repository.governanceStore.proposals.collect { proposals ->
                _uiState.update { state ->
                    state.copy(pendingProposals = proposals.filter { it.status == MemoryProposalStatus.PENDING })
                }
            }
        }
        viewModelScope.launch {
            repository.governanceStore.activities.collect { activities ->
                _uiState.update { it.copy(activities = activities) }
            }
        }
        viewModelScope.launch {
            repository.observeChanges().debounce(150).collect {
                if (!screenVisible) {
                    pendingExternalRefresh = true
                    return@collect
                }
                // 外部写入刷新已应用查询，不提交用户尚未搜索的输入草稿。
                refreshCurrentSearch()
                loadFolderPaths()
                scheduleLazyInsightsRefresh()
            }
        }
    }

    private fun scheduleLazyInsightsRefresh() {
        insightsJob?.cancel()
        if (!screenVisible) return
        insightsJob = viewModelScope.launch {
            // 等待连续工具写入结束，避免每次追加日记都触发整库统计。
            delay(800)
            try {
                val insights = repository.getSpaceInsights(_uiState.value.searchConfig.decayHalfLifeDays)
                _uiState.update { it.copy(insights = insights, isInsightsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 后台轻量遥测失败不阻塞列表首屏
            }
        }
    }

    private suspend fun refreshGraph(): Graph {
        val generation = searchGeneration.get()
        val snapshot = _uiState.value
        val config = snapshot.searchConfig
        val effectiveSort = if (snapshot.sortByTitle) MemorySearchSort.TITLE else snapshot.sortMode
        val queryKind = snapshot.libraryKind.takeUnless { it == MemoryLibraryPolicy.ALL }
        val scopeMemories = repository.searchMemories(
            query = snapshot.appliedSearchQuery,
            folderPath = snapshot.selectedFolderPath.takeIf { it.isNotBlank() },
            scoreMode = config.scoreMode,
            keywordWeight = config.keywordWeight,
            tagWeight = config.tagWeight,
            semanticWeight = config.vectorWeight,
            edgeWeight = config.edgeWeight,
            libraryKind = queryKind,
            archived = snapshot.showArchived,
            pinnedOnly = snapshot.pinnedOnlyFilter,
            aiDisabledOnly = snapshot.aiDisabledOnlyFilter,
            cognitiveWeight = config.cognitiveWeight,
            decayHalfLifeDays = config.decayHalfLifeDays,
            prioritizePinned = config.prioritizePinned,
            sortBy = effectiveSort,
        )
        val linkCounts = repository.getAllLinkCounts()
        val tags = sortedSetOf<String>()
        val cognition = mutableMapOf<Long, MemoryCognitivePolicy.Snapshot>()
        val diaries = mutableMapOf<Long, MemoryDiaryPolicy.Preview>()
        val (memories, childCounts) = withContext(Dispatchers.IO) {
            val matches = scopeMemories.filter { memory ->
                ensureActive()
                val names = memory.tags.map { it.name }
                tags.addAll(names)
                if (snapshot.categoryFilter != null && MemoryLibraryPolicy.category(memory) != snapshot.categoryFilter) return@filter false
                if (snapshot.tagFilter != null && snapshot.tagFilter !in names) return@filter false
                val diary = if (MemoryLibraryPolicy.kind(memory) == MemoryLibraryPolicy.DIARY) {
                    MemoryDiaryPolicy.preview(memory.content, memory.createdAt)
                } else null
                if (snapshot.diaryStatusFilter != null && diary?.status != snapshot.diaryStatusFilter) return@filter false
                if (diary != null) diaries[memory.id] = diary
                cognition[memory.id] = MemoryCognitivePolicy.read(memory)
                true
            }
            matches to MemoryFolderBrowsePolicy.childCounts(matches, snapshot.selectedFolderPath)
        }
        if (searchGeneration.get() == generation && _uiState.value.appliedSearchQuery == snapshot.appliedSearchQuery &&
            _uiState.value.selectedFolderPath == snapshot.selectedFolderPath &&
            _uiState.value.libraryKind == snapshot.libraryKind &&
            _uiState.value.showArchived == snapshot.showArchived &&
            _uiState.value.pinnedOnlyFilter == snapshot.pinnedOnlyFilter &&
            _uiState.value.aiDisabledOnlyFilter == snapshot.aiDisabledOnlyFilter) {
            _uiState.update {
                it.copy(
                    memories = memories,
                    availableTags = tags.toList(),
                    childFolderCounts = childCounts,
                    cardCognition = cognition,
                    diaryPreviews = diaries,
                    linkCountByMemoryId = linkCounts,
                )
            }
        }
        // 图谱仅在用户选择时构建，限制物理布局规模，普通列表不运行力导向计算。
        if (!snapshot.showGraph) return Graph(emptyList(), emptyList())
        val graph = repository.getGraphForMemories(memories.take(200))
        return withContext(Dispatchers.Default) { graph.toPresentationGraph() }
    }

    /** 首屏加载：此时草稿与已应用查询都为空，提交草稿没有副作用。 */
    fun loadMemoryGraph() = searchMemories()

    /**
     * 顶栏刷新：重跑「已经应用」的查询和目录，不把用户尚未提交的输入草稿当成搜索条件。
     * 走 searchMemories 会静默应用草稿，让结果和搜索框下方的待搜索提示对不上。
     */
    fun refresh() {
        refreshCurrentSearch()
        loadFolderPaths()
    }

    fun searchMemories() {
        _uiState.update { it.copy(appliedSearchQuery = it.searchQuery.trim()) }
        refreshCurrentSearch()
    }

    private fun refreshCurrentSearch(reuseResults: Boolean = false) {
        searchJob?.cancel()
        val generation = searchGeneration.incrementAndGet()
        _uiState.update(MemoryUiPolicy::beginSearch)
        searchJob = viewModelScope.launch {
            try {
                val graph = if (reuseResults) {
                    if (_uiState.value.showGraph) repository.getGraphForMemories(_uiState.value.memories.take(200)).let {
                        withContext(Dispatchers.Default) { it.toPresentationGraph() }
                    } else Graph(emptyList(), emptyList())
                } else refreshGraph()
                if (searchGeneration.get() == generation) {
                    _uiState.update { it.copy(graph = graph, isLoading = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (searchGeneration.get() == generation) _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_search, e.message ?: "Unknown error"))
                }
            }
        }
    }

    fun setLibraryKind(kind: String) {
        if (_uiState.value.libraryKind == kind) return
        clearSelection()
        _uiState.update { it.copy(libraryKind = kind, categoryFilter = null, tagFilter = null,
            diaryStatusFilter = null, pinnedOnlyFilter = false, aiDisabledOnlyFilter = false, selectedMemory = null,
            isListSelectionMode = false, selectedMemoryIds = emptySet()) }
        refreshCurrentSearch()
    }

    fun setArchivedFilter(archived: Boolean) {
        clearSelection()
        _uiState.update { it.copy(showArchived = archived) }
        refreshCurrentSearch()
    }

    fun setPinnedOnlyFilter(pinnedOnly: Boolean) {
        clearSelection()
        _uiState.update { it.copy(pinnedOnlyFilter = pinnedOnly) }
        refreshCurrentSearch()
    }

    fun setAiDisabledOnlyFilter(disabledOnly: Boolean) {
        clearSelection()
        _uiState.update { it.copy(aiDisabledOnlyFilter = disabledOnly) }
        refreshCurrentSearch()
    }

    fun setGraphVisible(visible: Boolean) {
        if (_uiState.value.showGraph == visible) return
        val reuseResults = !_uiState.value.isLoading && _uiState.value.error == null
        searchSettingsPreferences.saveGraphVisible(visible)
        _uiState.update { it.copy(showGraph = visible, isLinkingMode = false, isBoxSelectionMode = false,
            boxSelectedNodeIds = emptySet(), linkingNodeIds = emptyList(),
            isListSelectionMode = false, selectedMemoryIds = emptySet()) }
        refreshCurrentSearch(reuseResults)
    }

    fun setCategoryFilter(category: String?) {
        _uiState.update { it.copy(categoryFilter = category) }
        refreshCurrentSearch()
    }

    fun setTagFilter(tag: String?) {
        _uiState.update { it.copy(tagFilter = tag) }
        refreshCurrentSearch()
    }

    fun setDiaryStatusFilter(status: String?) {
        _uiState.update { it.copy(diaryStatusFilter = status) }
        refreshCurrentSearch()
    }

    fun resetFilters() {
        clearSelection()
        _uiState.update { it.copy(searchQuery = "", appliedSearchQuery = "", selectedFolderPath = "", categoryFilter = null,
            tagFilter = null, diaryStatusFilter = null, pinnedOnlyFilter = false, aiDisabledOnlyFilter = false,
            showArchived = false, sortByTitle = false, sortMode = MemorySearchSort.RELEVANCE) }
        refreshCurrentSearch()
    }

    fun resetOrganizationFilters() {
        clearSelection()
        _uiState.update(MemoryUiPolicy::resetOrganizationFilters)
        refreshCurrentSearch()
    }

    fun setSortByTitle(value: Boolean) {
        _uiState.update { it.copy(sortByTitle = value, sortMode = if (value) MemorySearchSort.TITLE else MemorySearchSort.RELEVANCE) }
        refreshCurrentSearch()
    }

    fun setSortMode(mode: MemorySearchSort) {
        _uiState.update { it.copy(sortMode = mode, sortByTitle = mode == MemorySearchSort.TITLE) }
        refreshCurrentSearch()
    }

    fun toggleAiEnabled(memory: Memory) {
        if (_uiState.value.isSaving) return
        val nextEnabled = !MemoryCognitivePolicy.isAiEnabled(memory)
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val updated = repository.setAiEnabled(memory.id, nextEnabled)
                _uiState.update { state ->
                    val nextSelected = if (state.selectedMemory?.id == memory.id) updated else state.selectedMemory
                    state.copy(
                        selectedMemory = nextSelected,
                        message = context.getString(
                            if (nextEnabled) R.string.library_ai_enabled_feedback else R.string.library_ai_disabled_feedback,
                            updated.title,
                        ),
                    )
                }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun batchSetAiEnabledSelected(enabled: Boolean) {
        if (_uiState.value.isSaving) return
        val ids = _uiState.value.selectedMemoryIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.batchSetAiEnabled(ids, enabled)
                _uiState.update { it.copy(isListSelectionMode = false, selectedMemoryIds = emptySet()) }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun openReviewSheet(visible: Boolean, initialTab: Int = 0) {
        _uiState.update {
            it.copy(
                isReviewSheetVisible = visible,
                reviewSheetInitialTab = if (visible) initialTab.coerceIn(0, 1) else it.reviewSheetInitialTab,
            )
        }
    }

    fun approveProposal(
        proposalId: String,
        overrideTitle: String? = null,
        overrideContent: String? = null,
        overrideCategory: String? = null,
        overrideFolderPath: String? = null,
        keepHistory: Boolean = true,
    ) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val committed = repository.approveProposal(
                    proposalId = proposalId,
                    overrideTitle = overrideTitle,
                    overrideContent = overrideContent,
                    overrideCategory = overrideCategory,
                    overrideFolderPath = overrideFolderPath,
                    keepHistory = keepHistory,
                )
                _uiState.update {
                    it.copy(message = context.getString(R.string.library_proposal_approved_feedback, committed.title))
                }
                loadFolderPaths()
                refreshCurrentSearch()
                scheduleLazyInsightsRefresh()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun rejectProposal(proposalId: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.rejectProposal(proposalId)
                _uiState.update { it.copy(message = context.getString(R.string.library_proposal_rejected_feedback)) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun batchApproveNewProposals() {
        if (_uiState.value.isSaving) return
        val targets = _uiState.value.pendingProposals.filter { it.action == MemoryProposalAction.CREATE }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            var approvedCount = 0
            try {
                targets.forEach { proposal ->
                    runCatching { repository.approveProposal(proposal.proposalId) }.onSuccess { approvedCount++ }
                }
                _uiState.update {
                    it.copy(message = context.getString(R.string.library_proposal_batch_approved, approvedCount))
                }
                loadFolderPaths()
                refreshCurrentSearch()
                scheduleLazyInsightsRefresh()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun undoActivity(eventId: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val feedback = repository.undoActivity(eventId)
                _uiState.update { it.copy(message = feedback) }
                refreshCurrentSearch()
                scheduleLazyInsightsRefresh()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun prepareJsonImport(json: String) {
        viewModelScope.launch {
            try {
                val preview = repository.previewImportJson(json)
                _uiState.update {
                    it.copy(
                        pendingJsonImportPayload = json,
                        pendingJsonImportPreview = preview,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(
                        pendingJsonImportPayload = null,
                        pendingJsonImportPreview = null,
                        error = e.message ?: "无效的备份文件",
                    )
                }
            }
        }
    }

    fun cancelJsonImport() {
        _uiState.update { it.copy(pendingJsonImportPayload = null, pendingJsonImportPreview = null) }
    }

    fun confirmJsonImport(strategy: ImportStrategy) {
        val payload = _uiState.value.pendingJsonImportPayload ?: return
        _uiState.update { it.copy(pendingJsonImportPayload = null, pendingJsonImportPreview = null) }
        importMemoriesJson(payload, strategy)
    }

    fun togglePinMemory(memory: Memory) {
        if (_uiState.value.isSaving) return
        val nextPinned = !MemoryCognitivePolicy.isPinned(memory)
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val updated = repository.setPinned(memory.id, nextPinned)
                _uiState.update { state ->
                    val nextSelected = if (state.selectedMemory?.id == memory.id) updated else state.selectedMemory
                    state.copy(selectedMemory = nextSelected)
                }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun reinforceMemory(memory: Memory) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val recalls = repository.recordRecall(memory.id)
                val refreshed = repository.findMemoryById(memory.id)
                _uiState.update { state ->
                    state.copy(
                        selectedMemory = if (state.selectedMemory?.id == memory.id) (refreshed ?: state.selectedMemory) else state.selectedMemory,
                        message = context.getString(R.string.library_reinforced_message, recalls),
                    )
                }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun openInsightsSheet(visible: Boolean) {
        _uiState.update { it.copy(isInsightsSheetVisible = visible) }
        if (visible) refreshInsights()
    }

    fun refreshInsights() {
        viewModelScope.launch {
            _uiState.update { it.copy(isInsightsLoading = true) }
            try {
                val insights = repository.getSpaceInsights(_uiState.value.searchConfig.decayHalfLifeDays)
                _uiState.update { it.copy(insights = insights, isInsightsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isInsightsLoading = false, error = e.message) }
            }
        }
    }

    fun archiveAllExpiredMemories() {
        if (_uiState.value.isSaving) return
        val ids = (_uiState.value.insights.expiredMemories + _uiState.value.insights.supersededMemories).map { it.id }.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.batchSetArchived(ids, true)
                refreshCurrentSearch()
                refreshInsights()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun toggleListSelectionMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isListSelectionMode = enabled,
                selectedMemoryIds = if (enabled) it.selectedMemoryIds else emptySet(),
            )
        }
    }

    fun toggleSelectMemoryId(memoryId: Long) {
        _uiState.update { state ->
            val next = if (memoryId in state.selectedMemoryIds) state.selectedMemoryIds - memoryId
            else state.selectedMemoryIds + memoryId
            state.copy(isListSelectionMode = next.isNotEmpty(), selectedMemoryIds = next)
        }
    }

    fun selectAllVisibleMemories(ids: List<Long>) {
        _uiState.update { it.copy(isListSelectionMode = ids.isNotEmpty(), selectedMemoryIds = ids.toSet()) }
    }

    fun batchArchiveSelected(archived: Boolean) {
        if (_uiState.value.isSaving) return
        val ids = _uiState.value.selectedMemoryIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.batchSetArchived(ids, archived)
                _uiState.update { it.copy(isListSelectionMode = false, selectedMemoryIds = emptySet()) }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun batchPinSelected(pinned: Boolean) {
        if (_uiState.value.isSaving) return
        val ids = _uiState.value.selectedMemoryIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.batchSetPinned(ids, pinned)
                _uiState.update { it.copy(isListSelectionMode = false, selectedMemoryIds = emptySet()) }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun batchDeleteSelectedMemories() {
        if (_uiState.value.isSaving) return
        val selectedIds = _uiState.value.selectedMemoryIds
        if (selectedIds.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val uuids = _uiState.value.memories.filter { it.id in selectedIds }.map { it.uuid }.toSet()
                if (uuids.isNotEmpty()) {
                    check(repository.deleteMemoriesByUuids(uuids)) { "批量删除未完成，请刷新后重试" }
                }
                _uiState.update { it.copy(isListSelectionMode = false, selectedMemoryIds = emptySet()) }
                loadFolderPaths()
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun openMoveDialog(memoryIds: List<Long>) {
        if (memoryIds.isEmpty()) return
        _uiState.update { it.copy(movingMemoryIds = memoryIds.distinct()) }
    }

    fun dismissMoveDialog() {
        _uiState.update { it.copy(movingMemoryIds = emptyList()) }
    }

    fun moveMemoriesToFolder(memoryIds: List<Long>, targetFolderPath: String) {
        if (_uiState.value.isSaving || memoryIds.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.moveMemoriesToFolder(memoryIds, targetFolderPath)
                _uiState.update {
                    it.copy(
                        movingMemoryIds = emptyList(),
                        isListSelectionMode = false,
                        selectedMemoryIds = emptySet(),
                        isBoxSelectionMode = false,
                        boxSelectedNodeIds = emptySet(),
                    )
                }
                loadFolderPaths()
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun openLinkPicker(source: Memory) {
        _uiState.update { it.copy(linkingSourceMemory = source) }
    }

    fun dismissLinkPicker() {
        _uiState.update { it.copy(linkingSourceMemory = null) }
    }

    fun openMergeDialog(memories: List<Memory>) {
        if (memories.size < 2) return
        _uiState.update { it.copy(mergingMemories = memories) }
    }

    fun dismissMergeDialog() {
        _uiState.update { it.copy(mergingMemories = emptyList()) }
    }

    fun mergeMemories(
        sourceUuids: List<String>,
        newTitle: String,
        newContent: String,
        newTags: List<String>,
        folderPath: String,
    ) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val merged = requireNotNull(
                    repository.mergeMemoriesByUuids(sourceUuids, newTitle, newContent, newTags, folderPath)
                ) { "至少需要两条活跃记忆才能合并" }
                _uiState.update {
                    it.copy(
                        mergingMemories = emptyList(),
                        isListSelectionMode = false,
                        selectedMemoryIds = emptySet(),
                        message = context.getString(R.string.library_merge_success, merged.title),
                    )
                }
                loadFolderPaths()
                refreshCurrentSearch()
                refreshInsights()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun exportMemoriesJson(onReady: (String) -> Unit) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val json = repository.exportMemoriesToJson()
                onReady(json)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun importMemoriesJson(json: String, strategy: ImportStrategy) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val result = repository.importMemoriesFromJson(json, strategy)
                _uiState.update {
                    it.copy(
                        message = context.getString(
                            R.string.library_import_json_success,
                            result.newMemories,
                            result.updatedMemories,
                            result.skippedMemories,
                            result.newLinks,
                        )
                    )
                }
                loadFolderPaths()
                refreshCurrentSearch()
                refreshInsights()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun archiveMemory(memory: Memory) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.setArchived(memory.id, !memory.archived)
                clearSelection()
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** Updates the search query in the state. */
    fun onSearchQueryChange(newQuery: String) {
        _uiState.update { it.copy(searchQuery = newQuery) }
    }

    fun showSearchSettingsDialog(visible: Boolean) {
        if (visible) {
            // Do not expose a transient default cloud config that could overwrite an existing key.
            loadSettings(openAfterLoad = true)
        } else {
            settingsLoadJob?.cancel()
            embeddingUsageJob?.cancel()
            showSearchSimulationDialog(false)
            _uiState.update { it.copy(isSearchSettingsDialogVisible = false, isEmbeddingUsageLoading = false) }
        }
    }

    fun openSearchSimulationDialog() {
        _uiState.update {
            it.copy(
                isSearchSimulationDialogVisible = true,
                searchSimulationQuery = it.searchQuery,
                searchSimulationResult = null,
                searchSimulationPayloadPreview = "",
                searchSimulationError = null
            )
        }
    }

    fun showSearchSimulationDialog(visible: Boolean) {
        if (!visible) {
            simulationGeneration.incrementAndGet()
            simulationJob?.cancel()
        }
        _uiState.update {
            it.copy(
                isSearchSimulationDialogVisible = visible,
                searchSimulationResult = if (visible) it.searchSimulationResult else null,
                searchSimulationPayloadPreview = if (visible) it.searchSimulationPayloadPreview else "",
                searchSimulationError = if (visible) it.searchSimulationError else null,
                isSearchSimulationRunning = if (visible) it.isSearchSimulationRunning else false
            )
        }
    }

    fun onSearchSimulationQueryChange(newQuery: String) {
        if (_uiState.value.searchSimulationQuery == newQuery) return
        simulationGeneration.incrementAndGet()
        simulationJob?.cancel()
        _uiState.update {
            it.copy(
                searchSimulationQuery = newQuery,
                isSearchSimulationRunning = false,
                searchSimulationResult = null,
                searchSimulationPayloadPreview = "",
                searchSimulationError = null,
            )
        }
    }

    fun runSearchSimulation(draft: MemorySearchConfig) {
        if (_uiState.value.isSearchSimulationRunning) return
        val generation = simulationGeneration.incrementAndGet()
        val querySnapshot = _uiState.value.searchSimulationQuery
        val configSnapshot = draft.normalized()
        val folderSnapshot = _uiState.value.selectedFolderPath.takeIf { it.isNotBlank() }
        val kindSnapshot = _uiState.value.libraryKind.takeUnless { it == MemoryLibraryPolicy.ALL }
        val archivedSnapshot = _uiState.value.showArchived
        if (querySnapshot.isBlank()) return
        _uiState.update {
            it.copy(
                isSearchSimulationRunning = true,
                searchSimulationResult = null,
                searchSimulationPayloadPreview = "",
                searchSimulationError = null,
            )
        }
        simulationJob = viewModelScope.launch(Dispatchers.IO) {

            try {
                val computation = repository.runSearchMemoriesWithDebug(
                    collectPreviews = true,
                    relevanceThreshold = 0.0,
                    query = querySnapshot,
                    folderPath = folderSnapshot,
                    scoreMode = configSnapshot.scoreMode,
                    keywordWeight = configSnapshot.keywordWeight,
                    tagWeight = configSnapshot.tagWeight,
                    semanticWeight = configSnapshot.vectorWeight,
                    edgeWeight = configSnapshot.edgeWeight,
                    libraryKind = kindSnapshot,
                    archived = archivedSnapshot,
                    cognitiveWeight = configSnapshot.cognitiveWeight,
                    decayHalfLifeDays = configSnapshot.decayHalfLifeDays,
                    prioritizePinned = configSnapshot.prioritizePinned,
                    aiUsableOnly = true,
                )
                val debugInfo = computation.debug
                val scores = debugInfo.candidates.associateBy { it.memoryId }
                val infos = computation.memories.take(5).map { memory ->
                    MemoryResultProjection.entry(
                        memoryRepository = repository,
                        memory = memory,
                        fullContent = false,
                        includeLinks = false,
                        halfLifeDays = configSnapshot.decayHalfLifeDays,
                        includeArchivedNeighbors = archivedSnapshot,
                        score = scores[memory.id],
                        matchedChunks = computation.previewChunks[memory.id].orEmpty(),
                    )
                }
                val payloadPreview = MemoryResultProjection.summary(
                    debugInfo, computation.memories.size, infos.size, entireCurrentSpace = folderSnapshot == null,
                ).copy(memories = infos).toString()
                if (simulationGeneration.get() == generation) _uiState.update {
                    it.copy(
                        isSearchSimulationRunning = false,
                        searchSimulationResult = debugInfo,
                        searchSimulationPayloadPreview = payloadPreview,
                        searchSimulationError = null
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (simulationGeneration.get() == generation) _uiState.update {
                    it.copy(
                        isSearchSimulationRunning = false,
                        searchSimulationError = context.getString(
                            R.string.memory_error_search,
                            e.message ?: "Unknown error"
                        )
                    )
                }
            }
        }
    }

    fun saveSearchSettings(
        newConfig: MemorySearchConfig,
        newCloudConfig: CloudEmbeddingConfig,
        autoSaveIntervalMinutes: Int,
        memoryExtractionCustomRules: String,
        autoExtractReviewMode: String = _uiState.value.autoExtractReviewMode,
        defaultStartupKind: String = _uiState.value.defaultStartupKind,
    ) {
        val normalizedSearchConfig = newConfig.normalized()
        val normalizedCloudConfig = newCloudConfig.normalized()
        val cloudChanged = normalizedCloudConfig != _uiState.value.cloudEmbeddingConfig.normalized()
        if (!normalizedSearchConfig.hasCandidateSource(normalizedCloudConfig.isReady())) {
            _uiState.update { it.copy(error = context.getString(R.string.memory_no_search_source)) }
            return
        }
        if ((normalizedCloudConfig.enabled || normalizedSearchConfig.vectorWeight > 0f) && !normalizedCloudConfig.isReady()) {
            _uiState.update { it.copy(error = context.getString(R.string.memory_cloud_missing)) }
            return
        }
        val normalizedInterval =
            autoSaveIntervalMinutes.coerceIn(
                MemorySearchSettingsPreferences.MIN_AUTO_SAVE_INTERVAL_MINUTES,
                MemorySearchSettingsPreferences.MAX_AUTO_SAVE_INTERVAL_MINUTES
            )
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                withContext(Dispatchers.IO) {
                    searchSettingsPreferences.save(normalizedSearchConfig)
                    searchSettingsPreferences.saveAutoSaveIntervalMinutes(normalizedInterval)
                    searchSettingsPreferences.saveMemoryExtractionCustomRules(memoryExtractionCustomRules)
                    searchSettingsPreferences.saveAutoExtractReviewMode(autoExtractReviewMode)
                    searchSettingsPreferences.saveDefaultStartupKind(defaultStartupKind)
                    if (cloudChanged) repository.saveCloudEmbeddingConfig(normalizedCloudConfig)
                }
                _uiState.update { it.copy(searchConfig = normalizedSearchConfig,
                    cloudEmbeddingConfig = normalizedCloudConfig, autoSaveIntervalMinutes = normalizedInterval,
                    memoryExtractionCustomRules = memoryExtractionCustomRules,
                    autoExtractReviewMode = autoExtractReviewMode,
                    defaultStartupKind = defaultStartupKind,
                    isSaving = false,
                    message = context.getString(R.string.settings_saved)) }
                if (cloudChanged) refreshEmbeddingDimensionUsage()
                refreshCurrentSearch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun resetSearchSettings() {
        val defaults = MemorySearchConfig()
        _uiState.update { it.copy(searchConfig = defaults) }
    }

    private fun loadSettings(openAfterLoad: Boolean) {
        settingsLoadJob?.cancel()
        settingsLoadJob = viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val config = searchSettingsPreferences.load()
                    val interval = searchSettingsPreferences.loadAutoSaveIntervalMinutes()
                    val rules = searchSettingsPreferences.loadMemoryExtractionCustomRules()
                    val mode = searchSettingsPreferences.loadAutoExtractReviewMode()
                    val startup = searchSettingsPreferences.loadDefaultStartupKind()
                    val cloud = repository.loadCloudEmbeddingConfig()
                    val apply: (MemoryUiState) -> MemoryUiState = { state ->
                        state.copy(
                            searchConfig = config,
                            autoSaveIntervalMinutes = interval,
                            memoryExtractionCustomRules = rules,
                            autoExtractReviewMode = mode,
                            defaultStartupKind = startup,
                            cloudEmbeddingConfig = cloud,
                            isSearchSettingsDialogVisible = openAfterLoad,
                        )
                    }
                    apply
                }
                _uiState.update(loaded)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun refreshEmbeddingDimensionUsage() {
        embeddingUsageJob?.cancel()
        embeddingUsageJob = viewModelScope.launch {
            _uiState.update { it.copy(isEmbeddingUsageLoading = true, embeddingUsageError = null) }
            try {
                val usage = repository.getEmbeddingDimensionUsage()
                _uiState.update { it.copy(embeddingDimensionUsage = usage, isEmbeddingUsageLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isEmbeddingUsageLoading = false,
                    embeddingUsageError = context.getString(R.string.library_index_usage_failed, e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    fun rebuildVectorIndex() {
        if (_uiState.value.isEmbeddingRebuildRunning) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isEmbeddingRebuildRunning = true,
                    error = null,
                    message = null,
                    embeddingRebuildProgress = EmbeddingRebuildProgress(
                        total = 0,
                        processed = 0,
                        failed = 0,
                        currentStage = "preparing"
                    )
                )
            }

            try {
                val finalProgress = repository.rebuildVectorIndices { progress ->
                    _uiState.update { state ->
                        state.copy(embeddingRebuildProgress = progress)
                    }
                }
                val usage = repository.getEmbeddingDimensionUsage()
                _uiState.update {
                    it.copy(
                        isEmbeddingRebuildRunning = false,
                        embeddingDimensionUsage = usage,
                        embeddingRebuildProgress = finalProgress,
                        error = if (finalProgress.failed > 0) "${finalProgress.failed} 项在构建期间发生变化或未生成向量，请重试" else null,
                        message = if (finalProgress.failed > 0) null else if (finalProgress.total > 0) {
                            context.getString(
                                R.string.memory_embedding_rebuild_completed,
                                finalProgress.processed
                            )
                        } else {
                            context.getString(R.string.memory_embedding_rebuild_empty)
                        }
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(
                        isEmbeddingRebuildRunning = false,
                        error = context.getString(
                            R.string.memory_embedding_rebuild_failed,
                            e.message ?: "Unknown error"
                        )
                    )
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    // --- 文件夹相关方法 ---

    /** 加载所有文件夹路径列表 */
    fun loadFolderPaths() {
        folderJob?.cancel()
        folderJob = viewModelScope.launch {
            try {
                val folders = repository.getAllFolderPaths()
                _uiState.update { it.copy(folderPaths = folders) }
                // 保持空字符串选中态表示“全部”，避免刷新目录后自动跳转到具体文件夹。
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = context.getString(R.string.memory_error_load_folders, e.message ?: "Unknown error")) }
            }
        }
    }

    /** 手动刷新文件夹列表 */
    fun refreshFolderList() = loadFolderPaths()

    /** 选择文件夹并加载该文件夹的图谱 */
    fun selectFolder(folderPath: String) {
        clearSelection()
        _uiState.update { it.copy(selectedFolderPath = folderPath) }
        refreshCurrentSearch()
    }

    /** 移动选中的记忆到目标文件夹 */
    fun moveSelectedMemoriesToFolder(targetFolderPath: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            val selectedIds = _uiState.value.boxSelectedNodeIds
            if (selectedIds.isEmpty()) return@launch
            
            _uiState.update { it.copy(isSaving = true) }
            try {
                // 将UUID转换为Memory ID
                val memoryIds = selectedIds.mapNotNull { uuid ->
                    repository.findMemoryByUuid(uuid)?.id
                }
                
                val success = repository.moveMemoriesToFolder(memoryIds, targetFolderPath)
                if (success) {
                    loadFolderPaths()
                    refreshCurrentSearch()
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            boxSelectedNodeIds = emptySet(),
                            isBoxSelectionMode = false
                        )
                    }
                } else {
                    _uiState.update { it.copy(isSaving = false, error = context.getString(R.string.memory_error_move_memories)) }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(isSaving = false, error = context.getString(R.string.memory_error_move_memories_detail, e.message ?: "Unknown error")) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** Selects a memory to view its details, including 1-hop graph neighbors and supersession chain. */
    fun selectMemory(memory: Memory) {
        val generation = documentSearchGeneration.incrementAndGet()
        viewModelScope.launch {
            try {
                val fresh = repository.findMemoryById(memory.id) ?: memory
                val chunks = if (fresh.isDocumentNode) repository.getChunksForMemory(fresh.id) else emptyList()
                val neighbors = repository.getMemoryNeighbors(fresh.id)
                val cog = MemoryCognitivePolicy.read(fresh)
                val previousVersion = cog.supersedesUuid?.let { repository.findMemoryByUuid(it) }
                val replacement = cog.supersededByUuid?.let { repository.findMemoryByUuid(it) }
                if (documentSearchGeneration.get() == generation) _uiState.update {
                    it.copy(
                        selectedMemory = fresh,
                        selectedMemoryNeighbors = neighbors,
                        supersedesMemory = previousVersion,
                        supersededByMemory = replacement,
                        isDocumentViewOpen = fresh.isDocumentNode,
                        selectedDocumentChunks = chunks,
                        documentSearchQuery = ""
                    )
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                if (documentSearchGeneration.get() == generation) _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /** 按稳定 UUID 跳转查看任意记忆（用于关系网络和替代链导航）。 */
    fun selectMemoryByUuid(uuid: String) {
        viewModelScope.launch {
            val target = repository.findMemoryByUuid(uuid) ?: return@launch
            selectMemory(target)
        }
    }

    /** Selects a node in the graph. Fetches the full memory details for the selected node. */
    fun selectNode(node: Node) {
        val selectionGeneration = documentSearchGeneration.incrementAndGet()
        viewModelScope.launch {
            try {
            if (_uiState.value.isLinkingMode) {
                // 连接模式
                val currentLinkingIds = _uiState.value.linkingNodeIds.toMutableList()
                if (node.id !in currentLinkingIds) {
                    currentLinkingIds.add(node.id)
                }
                _uiState.update { it.copy(linkingNodeIds = currentLinkingIds) }
            } else if (_uiState.value.isBoxSelectionMode) {
                // 框选模式
                val currentSelectedIds = _uiState.value.boxSelectedNodeIds.toMutableSet()
                if (node.id in currentSelectedIds) {
                    currentSelectedIds.remove(node.id)
                } else {
                    currentSelectedIds.add(node.id)
                }
                _uiState.update { it.copy(boxSelectedNodeIds = currentSelectedIds) }
            } else {
                // 普通模式
                val memory = repository.getMemoryByUuid(node.id)
                val neighbors = memory?.let { repository.getMemoryNeighbors(it.id) }.orEmpty()
                val cog = memory?.let(MemoryCognitivePolicy::read)
                val previousVersion = cog?.supersedesUuid?.let { repository.findMemoryByUuid(it) }
                val replacement = cog?.supersededByUuid?.let { repository.findMemoryByUuid(it) }
                if (memory?.isDocumentNode == true) {
                    // 如果是文档节点，检查是否有全局搜索词
                    val globalQuery = _uiState.value.searchQuery

                    val chunks = if (globalQuery.isNotBlank()) {
                        com.kiyori.platform.util.AppLogger.d("MemoryVM", "Node click on doc, searching with global query")
                        repository.searchChunksInDocument(memory.id, globalQuery)
                    } else {
                        repository.getChunksForMemory(memory.id)
                    }

                    if (documentSearchGeneration.get() == selectionGeneration) _uiState.update {
                        it.copy(
                            selectedNodeId = node.id,
                            selectedMemory = memory,
                            selectedMemoryNeighbors = neighbors,
                            supersedesMemory = previousVersion,
                            supersededByMemory = replacement,
                            selectedEdge = null,
                            isDocumentViewOpen = true,
                            selectedDocumentChunks = chunks,
                            documentSearchQuery = globalQuery // 预填内部搜索框
                        )
                    }
                } else {
                    if (documentSearchGeneration.get() == selectionGeneration) _uiState.update {
                        it.copy(
                            selectedNodeId = node.id,
                            selectedMemory = memory,
                            selectedMemoryNeighbors = neighbors,
                            supersedesMemory = previousVersion,
                            supersededByMemory = replacement,
                            selectedEdge = null,
                            isDocumentViewOpen = false
                        )
                    }
                }
            }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (documentSearchGeneration.get() == selectionGeneration) _uiState.update {
                    it.copy(error = e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    /** Selects an edge in the graph. */
    fun selectEdge(edge: MemoryGraphEdge) {
        _uiState.update { it.copy(selectedEdge = edge, selectedNodeId = null, selectedMemory = null, selectedMemoryNeighbors = emptyList(), supersedesMemory = null, supersededByMemory = null) }
    }

    /** Clears any selection (node or edge). */
    fun clearSelection() {
        documentSearchGeneration.incrementAndGet()
        _uiState.update { it.copy(selectedMemory = null, selectedMemoryNeighbors = emptyList(), supersedesMemory = null, supersededByMemory = null, selectedNodeId = null, selectedEdge = null, isDocumentViewOpen = false, selectedDocumentChunks = emptyList()) }
    }

    /** 关闭文档视图 */
    fun closeDocumentView() {
        documentSearchGeneration.incrementAndGet()
        _uiState.update { it.copy(isDocumentViewOpen = false, documentSearchQuery = "", selectedDocumentChunks = emptyList(), selectedMemory = null, selectedNodeId = null) }
    }

    /** 更新文档内搜索的查询词 */
    fun onDocumentSearchQueryChange(query: String) {
        _uiState.update { it.copy(documentSearchQuery = query) }
    }

    /** 在选定文档中执行搜索 */
    fun performSearchInDocument() {
        val query = _uiState.value.documentSearchQuery
        val generation = documentSearchGeneration.incrementAndGet()
        val memoryId = _uiState.value.selectedMemory?.id ?: return
        viewModelScope.launch {
            try {
                val chunks = if (query.isBlank()) repository.getChunksForMemory(memoryId)
                    else repository.searchChunksInDocument(memoryId, query)
                if (documentSearchGeneration.get() == generation) _uiState.update { it.copy(selectedDocumentChunks = chunks, error = null) }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                if (documentSearchGeneration.get() == generation) _uiState.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /**
     * 显示或隐藏工具测试对话框
     */
    fun showToolTestDialog(visible: Boolean) {
        _uiState.update { it.copy(isToolTestDialogVisible = visible, toolTestResult = "") } // 打开时清空上次结果
    }

    /**
     * 执行记忆查询工具的测试
     */
    fun testQueryTool(query: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isToolTestLoading = true, toolTestResult = "") }
            try {
                val aiToolHandler = AIToolHandler.getInstance(context)
                // 确保工具已注册
                if (aiToolHandler.getToolExecutor("query_memory") == null) {
                    aiToolHandler.registerDefaultTools()
                }

                val tool = AITool(
                    name = "query_memory",
                    parameters = listOf(ToolParameter("query", query))
                )

                val result = aiToolHandler.executeTool(tool)

                val resultString = if (result.success) {
                    // 使用Gson进行格式化输出，更美观
                    Gson().newBuilder().setPrettyPrinting().create().toJson(result.result)
                } else {
                    "Error: ${result.error}"
                }
                _uiState.update { it.copy(isToolTestLoading = false, toolTestResult = resultString) }

            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(isToolTestLoading = false, toolTestResult = "An unexpected error occurred: ${e.message}") }
            }
        }
    }

    /**
     * 更新文档区块的内容。
     * @param chunkId 要更新的区块ID。
     * @param newContent 新内容。
     */
    fun saveDocument(title: String, edits: Map<Long, String>) {
        if (_uiState.value.isSaving) return
        val memory = _uiState.value.selectedMemory ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.updateDocument(memory, title, edits)
                _uiState.update { it.copy(isSaving = false) }
                closeDocumentView()
                clearSelection()
                refreshCurrentSearch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = e.message) }
            }
        }
    }

    fun updateChunkContent(chunkId: Long, newContent: String) {
        viewModelScope.launch {
            repository.updateChunk(chunkId, newContent)
            // 可选：更新后刷新当前文档的区块列表
            val memoryId = _uiState.value.selectedMemory?.id ?: return@launch
            val chunks = repository.getChunksForMemory(memoryId)
            _uiState.update { it.copy(selectedDocumentChunks = chunks) }
        }
    }

    private var importJob: Job? = null
    private var failedImportUris: List<android.net.Uri> = emptyList()
    private var importTargetFolder: String = ""

    fun cancelImport() { importJob?.cancel() }
    fun retryImport() = importDocuments(failedImportUris, importTargetFolder)

    fun importDocuments(uris: List<android.net.Uri>, folderPath: String) {
        if (_uiState.value.isSaving || uris.isEmpty()) return
        val inputs = uris.distinct()
        importTargetFolder = folderPath
        _uiState.update { it.copy(isSaving = true, isImporting = true, canRetryImport = false, importFailures = emptyList(), error = null) }
        importJob = viewModelScope.launch {
            val failed = mutableListOf<android.net.Uri>()
            var completed = 0
            var processed = 0
            try {
                val reader = com.kiyori.data.repository.MemoryDocumentReader(context)
                inputs.forEachIndexed { index, uri ->
                    _uiState.update { it.copy(importProgress = context.getString(R.string.library_import_reading, index + 1, inputs.size)) }
                    try {
                        val (title, content) = reader.read(uri)
                        _uiState.update { it.copy(importProgress = context.getString(R.string.library_import_saving, index + 1, inputs.size, title)) }
                        repository.createMemoryFromDocument(title, uri.toString(), content, folderPath)
                        completed++
                    } catch (cancelled: CancellationException) { throw cancelled
                    } catch (failure: Exception) {
                        failed.add(uri)
                        _uiState.update { it.copy(importFailures = it.importFailures + context.getString(R.string.library_import_failure_item, index + 1, failure.message ?: failure.javaClass.simpleName)) }
                    }
                    processed = index + 1
                }
            } finally {
                // 取消后保留未处理 URI 供显式重试；已保存条目不回滚、不重复导入。
                failedImportUris = (failed + inputs.drop(processed)).distinct()
                _uiState.update { it.copy(isSaving = false, isImporting = false, canRetryImport = failedImportUris.isNotEmpty(),
                    importProgress = context.getString(R.string.library_import_summary, completed, failedImportUris.size),
                    message = context.getString(R.string.library_import_result, completed, failedImportUris.size)) }
                refreshCurrentSearch()
                loadFolderPaths()
            }
        }
    }

    /** 新建记忆 */
    fun createMemory(
        title: String,
        content: String,
        contentType: String = "text/plain",
        source: String = "user_input",
        credibility: Float = 0.8f,
        importance: Float = 0.5f,
        folderPath: String = _uiState.value.selectedFolderPath,
        tags: List<String> = emptyList(),
        category: String = "other",
        diaryPhase: String = MemoryDiaryPolicy.NOTE,
        pinned: Boolean = false,
        validFromMs: Long? = null,
        validUntilMs: Long? = null,
    ) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.createMemory(
                    title = title.trim(),
                    content = content.trim(),
                    contentType = contentType,
                    source = source,
                    folderPath = folderPath,
                    tags = tags,
                    credibility = credibility,
                    importance = importance,
                    libraryKind = _uiState.value.creatingLibraryKind
                        ?: _uiState.value.libraryKind.takeIf { it in MemoryLibraryPolicy.kinds }
                        ?: MemoryLibraryPolicy.MEMORY,
                    category = category,
                    diaryPhase = diaryPhase,
                    pinned = pinned,
                    validFromMs = validFromMs,
                    validUntilMs = validUntilMs,
                )
                _uiState.update { it.copy(isEditing = false, editingMemory = null, creatingLibraryKind = null) }
                refreshCurrentSearch()
                loadFolderPaths()
                _uiState.update {
                    it.copy(isSaving = false, isEditing = false, editingMemory = null, creatingLibraryKind = null)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(isSaving = false, error = context.getString(R.string.memory_error_create_memory, e.message ?: "Unknown error"))
                }
            }
        }
    }
    /**
     * 续写日记：追加一条记录后重新读取当前条目，详情页立刻显示新写入的内容。
     * 不重读会让时间线停在旧正文，用户看不出这次追加到底有没有生效。
     */
    fun appendDiaryEntry(memory: Memory, body: String, phase: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val updated = repository.appendDiaryEntry(memory, body, phase)
                _uiState.update { state ->
                    if (updated != null && state.selectedMemory?.id == memory.id) state.copy(selectedMemory = updated) else state
                }
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(error = context.getString(R.string.memory_error_append_diary, e.message ?: "Unknown error")) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** 编辑记忆 */
    fun updateMemory(
        memory: Memory,
        newTitle: String,
        newContent: String,
        newContentType: String,
        newSource: String,
        newCredibility: Float,
        newImportance: Float,
        newFolderPath: String,
        newTags: List<String>,
        newCategory: String = MemoryLibraryPolicy.category(memory),
        newPinned: Boolean? = null,
        newValidFromMs: Long? = null,
        newValidUntilMs: Long? = null,
        clearValidFrom: Boolean = false,
        clearValidUntil: Boolean = false,
    ) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                // 文档节点的内容不允许自由编辑，保持固定格式
                val contentToUpdate = if (memory.isDocumentNode) memory.content else newContent
                repository.updateMemory(
                    memory = memory,
                    newTitle = newTitle,
                    newContent = contentToUpdate,
                    newContentType = newContentType,
                    newSource = newSource,
                    newCredibility = newCredibility,
                    newImportance = newImportance,
                    newFolderPath = newFolderPath.ifBlank { null }, // 空字符串视为未分类
                    newTags = newTags,
                    newCategory = newCategory,
                    newPinned = newPinned,
                    newValidFromMs = newValidFromMs,
                    newValidUntilMs = newValidUntilMs,
                    clearValidFrom = clearValidFrom,
                    clearValidUntil = clearValidUntil,
                )
                _uiState.update { it.copy(isEditing = false, editingMemory = null) }
                refreshCurrentSearch()
                // 刷新文件夹列表（如果记忆移动到新文件夹或从文件夹移出）
                loadFolderPaths()
                _uiState.update {
                    it.copy(isSaving = false, isEditing = false, editingMemory = null, isDocumentViewOpen = false)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(isSaving = false, error = context.getString(R.string.memory_error_update_memory, e.message ?: "Unknown error"))
                }
            }
        }
    }
    /** 删除记忆 */
    fun deleteMemory(memoryId: Long) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.deleteMemory(memoryId)
                clearSelection()
                loadFolderPaths()
                refreshCurrentSearch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(error = context.getString(R.string.memory_error_delete_memory, e.message ?: "Unknown error"))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** 显示批量删除确认对话框 */
    fun showBatchDeleteConfirm() {
        val selectedIds = _uiState.value.boxSelectedNodeIds
        if (selectedIds.isEmpty()) {
            com.kiyori.platform.util.AppLogger.d("MemoryViewModel", "No nodes selected, aborting delete.")
            return
        }
        _uiState.update { it.copy(showBatchDeleteConfirm = true) }
    }

    /** 隐藏批量删除确认对话框 */
    fun dismissBatchDeleteConfirm() {
        _uiState.update { it.copy(showBatchDeleteConfirm = false) }
    }

    /** 批量删除框选中的记忆（确认后执行） */
    fun deleteSelectedNodes() {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            val selectedIds = _uiState.value.boxSelectedNodeIds
            com.kiyori.platform.util.AppLogger.d("MemoryViewModel", "deleteSelectedNodes called with ${selectedIds.size} nodes.")
            if (selectedIds.isEmpty()) {
                com.kiyori.platform.util.AppLogger.d("MemoryViewModel", "No nodes selected, aborting delete.")
                return@launch
            }

            _uiState.update { it.copy(isSaving = true, showBatchDeleteConfirm = false) }
            try {
                com.kiyori.platform.util.AppLogger.d("MemoryViewModel", "Calling repository.deleteMemoriesByUuids with IDs: $selectedIds")
                check(repository.deleteMemoriesByUuids(selectedIds)) { "批量删除未完成，请刷新后重试" }
                refreshCurrentSearch()
                com.kiyori.platform.util.AppLogger.d("MemoryViewModel", "Graph refreshed after deletion.")
                // 刷新文件夹列表（批量删除可能导致文件夹变空）
                loadFolderPaths()
                _uiState.update {
                    it.copy(
                            isSaving = false,
                            isBoxSelectionMode = false,
                            boxSelectedNodeIds = emptySet()
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                com.kiyori.platform.util.AppLogger.e("MemoryViewModel", "Failed to delete selected memories", e)
                _uiState.update {
                    it.copy(isSaving = false, error = context.getString(R.string.memory_error_delete_selected, e.message ?: "Unknown error"))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** 将框选的节点添加到已选择集合中 */
    fun addNodesToSelection(nodeIds: Set<String>) {
        _uiState.update {
            it.copy(boxSelectedNodeIds = it.boxSelectedNodeIds + nodeIds)
        }
    }

    /** 进入新建/编辑状态 */
    fun startEditing(memory: Memory? = null, targetKind: String? = null) {
        val resolvedKind = targetKind?.takeIf { it in MemoryLibraryPolicy.kinds }
            ?: memory?.let(MemoryLibraryPolicy::kind)
            ?: _uiState.value.libraryKind.takeIf { it in MemoryLibraryPolicy.kinds }
            ?: MemoryLibraryPolicy.MEMORY
        _uiState.update {
            it.copy(
                isEditing = true,
                editingMemory = memory,
                creatingLibraryKind = if (memory == null) resolvedKind else null,
                error = null,
            )
        }
    }
    /** 取消编辑 */
    fun cancelEditing() {
        _uiState.update { it.copy(isEditing = false, editingMemory = null, creatingLibraryKind = null) }
    }

    /** 进入/退出边的编辑状态 */
    fun startEditingEdge(edge: MemoryGraphEdge) {
        _uiState.update { it.copy(isEditingEdge = true, editingEdge = edge) }
    }
    fun cancelEditingEdge() {
        _uiState.update { it.copy(isEditingEdge = false, editingEdge = null) }
    }

    /** 更新边的信息 */
    fun updateEdge(edge: MemoryGraphEdge, type: String, weight: Float, description: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, isEditingEdge = false, editingEdge = null) }
            try {
                repository.updateLink(edge.id, type, weight, description)
                refreshCurrentSearch()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        selectedEdge = null, // 彻底清空选中状态
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(isSaving = false, error = context.getString(R.string.memory_error_update_link, e.message ?: "Unknown error")) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** 删除边 */
    fun deleteEdge(edgeId: Long) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                repository.deleteLink(edgeId)
                val selectedId = _uiState.value.selectedMemory?.id
                val neighbors = selectedId?.let { repository.getMemoryNeighbors(it) }
                refreshCurrentSearch()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        selectedEdge = null,
                        selectedMemoryNeighbors = neighbors ?: it.selectedMemoryNeighbors,
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update { it.copy(isSaving = false, error = context.getString(R.string.memory_error_delete_link, e.message ?: "Unknown error")) }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /** 切换连接模式 */
    fun toggleLinkingMode(enabled: Boolean) {
        if (enabled) {
            // 进入连接模式，确保退出其他模式，并清理状态
            _uiState.update {
                it.copy(
                    isLinkingMode = true,
                    linkingNodeIds = emptyList(),
                    isBoxSelectionMode = false,
                    boxSelectedNodeIds = emptySet()
                )
            }
        } else {
            // 退出连接模式
            _uiState.update {
                it.copy(isLinkingMode = false, linkingNodeIds = emptyList())
            }
        }
    }

    /** 切换框选模式 */
    fun toggleBoxSelectionMode(enabled: Boolean) {
        if (enabled) {
            // 进入框选模式，确保退出其他模式，并清理状态
            _uiState.update {
                it.copy(
                    isBoxSelectionMode = true,
                    boxSelectedNodeIds = emptySet(),
                    isLinkingMode = false,
                    linkingNodeIds = emptyList()
                )
            }
        } else {
            // 退出框选模式
            _uiState.update {
                it.copy(isBoxSelectionMode = false, boxSelectedNodeIds = emptySet())
            }
        }
    }

    /** 创建两个记忆之间的连接 */
    fun linkMemories(
            sourceUuid: String,
            targetUuid: String,
            type: String = "related",
            weight: Float = 1.0f,
            description: String = ""
    ) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                val source = repository.findMemoryByUuid(sourceUuid)
                val target = repository.findMemoryByUuid(targetUuid)
                if (source != null && target != null) {
                    repository.linkMemories(source, target, type, weight, description)
                    val selectedId = _uiState.value.selectedMemory?.id
                    val neighbors = selectedId?.let { repository.getMemoryNeighbors(it) }
                    refreshCurrentSearch()
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            isLinkingMode = false,
                            linkingNodeIds = emptyList(),
                            linkingSourceMemory = null,
                            selectedMemoryNeighbors = neighbors ?: it.selectedMemoryNeighbors,
                        )
                    }
                } else {
                    _uiState.update { it.copy(isSaving = false) }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(isSaving = false, error = context.getString(R.string.memory_error_link_memories, e.message ?: "Unknown error"))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /**
     * 创建新文件夹
     */
    fun createFolder(folderPath: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                // 创建一个空的占位记忆，确保文件夹路径存在；失败时仓库抛出具体原因，不在这里重写成一句通用文案。
                repository.createFolder(folderPath)
                // 重新加载文件夹列表
                loadFolderPaths()
                // 自动选择新创建的文件夹
                selectFolder(folderPath)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(error = context.getString(R.string.memory_error_create_folder, e.message ?: "Unknown error"))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /**
     * 重命名文件夹
     */
    fun renameFolder(oldPath: String, newPath: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                check(repository.renameFolder(oldPath, newPath)) { context.getString(R.string.library_folder_rename_failed) }
                // 重新加载文件夹列表
                loadFolderPaths()
                // 父目录重命名时，子目录选择必须随之移动，且卡片路径需要刷新。
                val selected = _uiState.value.selectedFolderPath
                val renamed = MemoryUiPolicy.renamedSelection(selected, oldPath, newPath)
                selectFolder(renamed)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(isSaving = false, error = context.getString(R.string.memory_error_rename_folder, e.message ?: "Unknown error"))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    /**
     * 删除文件夹
     */
    fun deleteFolder(folderPath: String) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            AppLogger.d(TAG, "deleteFolder() 开始删除文件夹: $folderPath")
            _uiState.update { it.copy(isSaving = true) }
            try {
                repository.deleteFolder(folderPath)
                AppLogger.d(TAG, "deleteFolder() 文件夹删除成功: $folderPath")
                // 重新加载文件夹列表
                loadFolderPaths()
                val selected = _uiState.value.selectedFolderPath
                selectFolder(if (MemoryUiPolicy.isWithinFolder(selected, folderPath)) "" else selected)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "deleteFolder() 删除文件夹失败: $folderPath", e)
                _uiState.update {
                    it.copy(isSaving = false, error = context.getString(R.string.memory_error_delete_folder, e.message ?: "Unknown error"))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }
}

/** Factory for creating MemoryViewModel instances with dependencies. */
class MemoryViewModelFactory(private val context: Context, private val profileId: String) :
        ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MemoryViewModel::class.java)) {
            val repository = MemoryRepository(context, profileId)
            return requireNotNull(
                modelClass.cast(MemoryViewModel(repository, context.applicationContext, profileId))
            )
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
