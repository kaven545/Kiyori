package com.kiyori.feature.knowledge.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.ui.features.memory.screens.FolderNavigator
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.feature.knowledge.screens.dialogs.BatchDeleteConfirmDialog
import com.kiyori.feature.knowledge.screens.dialogs.DiaryViewDialog
import com.kiyori.feature.knowledge.screens.dialogs.DocumentViewDialog
import com.kiyori.feature.knowledge.screens.dialogs.EdgeInfoDialog
import com.kiyori.feature.knowledge.screens.dialogs.EditEdgeDialog
import com.kiyori.feature.knowledge.screens.dialogs.EditMemoryDialog
import com.kiyori.feature.knowledge.screens.dialogs.LinkMemoryDialog
import com.kiyori.feature.knowledge.screens.dialogs.MemoryImportStrategyDialog
import com.kiyori.feature.knowledge.screens.dialogs.MemoryInfoDialog
import com.kiyori.feature.knowledge.screens.dialogs.MemoryInsightsSheet
import com.kiyori.feature.knowledge.screens.dialogs.MemoryLibrarySettingsSheet
import com.kiyori.feature.knowledge.screens.dialogs.MemoryLinkPickerSheet
import com.kiyori.feature.knowledge.screens.dialogs.MemoryMergeSheet
import com.kiyori.feature.knowledge.screens.dialogs.MemoryMoveFolderSheet
import com.kiyori.feature.knowledge.screens.dialogs.MemoryReviewSheet
import com.kiyori.feature.knowledge.screens.dialogs.MemorySearchSimulationDialog
import androidx.compose.ui.platform.LocalConfiguration
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModel
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModelFactory
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MemoryScreen() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val profileList by preferencesManager.memorySpaceListFlow.collectAsState(initial = emptyList())
    val activeProfileId by
    preferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")

    // 获取所有配置文件的名称映射(id -> name)
    val profileNameMap = remember { mutableStateMapOf<String, String>() }

    val selectedProfileId = activeProfileId
    var showFolderNavigator by rememberSaveable { mutableStateOf(false) }

    val viewModel: MemoryViewModel =
        viewModel(
            key = selectedProfileId, // Recreate ViewModel when profile changes
            factory = MemoryViewModelFactory(context, selectedProfileId)
        )
    val uiState by viewModel.uiState.collectAsState()
    val isImporting = uiState.isImporting
    var importProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var importFolderPath by rememberSaveable { mutableStateOf("") }
    var jsonImportProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    // 系统文件选择器可能经历 Activity 重建，保存目标身份而不是仅保存对象引用。
    val pendingImportViewModel = importProfileId?.let { id ->
        viewModel<MemoryViewModel>(key = id, factory = MemoryViewModelFactory(context, id))
    }
    val pendingJsonImportViewModel = jsonImportProfileId?.let { id ->
        viewModel<MemoryViewModel>(key = id, factory = MemoryViewModelFactory(context, id))
    }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    val isExpandedMasterDetail = LocalConfiguration.current.screenWidthDp >= EXPANDED_MASTER_DETAIL_BREAKPOINT_DP && !uiState.showGraph

    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val isCurrentScreen = LocalIsCurrentScreen.current
    LaunchedEffect(isCurrentScreen) {
        if (!isCurrentScreen) showFolderNavigator = false
    }
    DisposableEffect(viewModel, isCurrentScreen) {
        viewModel.setScreenVisible(isCurrentScreen)
        onDispose { viewModel.setScreenVisible(false) }
    }
    var spaceBusy by remember { mutableStateOf(false) }
    var spaceError by remember { mutableStateOf<String?>(null) }
    fun manageSpace(action: suspend () -> Unit) {
        if (spaceBusy) return
        spaceBusy = true
        spaceError = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { spaceError = resources.getString(R.string.library_space_error, e.message ?: e.javaClass.simpleName) }
            finally { spaceBusy = false }
        }
    }

    // 加载所有配置文件名称
    LaunchedEffect(profileList) {
        try {
            profileList.forEach { profileId ->
                val profile = preferencesManager.getMemorySpaceFlow(profileId).first()
                profileNameMap[profileId] = profile.name
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { spaceError = resources.getString(R.string.library_space_error, e.message ?: e.javaClass.simpleName) }
    }

    val feedback = rememberKiyoriSnackbarFeedback()
    LaunchedEffect(isCurrentScreen, viewModel, uiState.message) {
        if (!isCurrentScreen) return@LaunchedEffect
        val message = uiState.message ?: return@LaunchedEffect
        feedback.show(message)
        viewModel.clearMessage()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            val target = pendingImportViewModel
            importProfileId = null
            if (uris.isNotEmpty()) {
                if (target == null) feedback.show(resources.getString(R.string.library_import_retry))
                else target.importDocuments(uris, importFolderPath)
            }
        }
    )

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = { uri ->
            val json = pendingExportJson
            pendingExportJson = null
            if (uri != null && json != null) {
                scope.launch {
                    val written = runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(json.toByteArray(Charsets.UTF_8))
                            } ?: error("无法打开输出文件")
                        }
                    }
                    if (written.isSuccess) {
                        feedback.show(resources.getString(R.string.library_export_success))
                    } else {
                        feedback.show(written.exceptionOrNull()?.message ?: "Export failed")
                    }
                }
            }
        }
    )

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            val targetVm = pendingJsonImportViewModel ?: viewModel
            jsonImportProfileId = null
            if (uri != null) {
                scope.launch {
                    val loaded = runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                ?: error("无法读取备份文件")
                        }
                    }
                    if (loaded.isSuccess) {
                        loaded.getOrNull()?.let(targetVm::prepareJsonImport)
                    } else {
                        feedback.show(loaded.exceptionOrNull()?.message ?: "Import failed")
                    }
                }
            }
        }
    )

    val mist = kiyoriMistBackdropColors()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .kiyoriMistBackdrop(mist),
    ) {
        MemoryLibraryContent(
            state = uiState,
            viewModel = viewModel,
            spaceName = profileNameMap[selectedProfileId] ?: selectedProfileId,
            onFolders = { keyboardController?.hide(); showFolderNavigator = true },
            isImporting = isImporting,
            onCopiedFeedback = { msg -> scope.launch { feedback.show(msg) } },
            onImport = {
                importProfileId = selectedProfileId
                importFolderPath = uiState.selectedFolderPath
                filePickerLauncher.launch(arrayOf("text/*", "application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            },
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 图谱框选模式下：移动目录 + 删除选中
            if (uiState.showGraph && !uiState.isLoading && uiState.isBoxSelectionMode && uiState.boxSelectedNodeIds.isNotEmpty()) {
                FloatingActionButton(
                    onClick = {
                        val ids = uiState.memories.filter { it.uuid in uiState.boxSelectedNodeIds }.map { it.id }
                        if (ids.isNotEmpty()) viewModel.openMoveDialog(ids)
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = stringResource(R.string.library_move_to_folder))
                }

                FloatingActionButton(
                    onClick = { viewModel.showBatchDeleteConfirm() },
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.library_delete_selected))
                }
            }

            if (uiState.showGraph && !uiState.isLoading && uiState.memories.isNotEmpty() && !showFolderNavigator) {
                FloatingActionButton(
                    onClick = { viewModel.toggleBoxSelectionMode(!uiState.isBoxSelectionMode) },
                    containerColor = if (uiState.isBoxSelectionMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.SelectAll, contentDescription = stringResource(R.string.library_select_nodes))
                }

                FloatingActionButton(
                    onClick = { viewModel.toggleLinkingMode(!uiState.isLinkingMode) },
                    containerColor = if (uiState.isLinkingMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Link, contentDescription = stringResource(R.string.library_link_nodes))
                }
            }
        }

        if (isCurrentScreen) {
            SnackbarHost(
                hostState = feedback.hostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }

        if (showFolderNavigator && isCurrentScreen) {
            KiyoriModalBottomDrawer(
                onDismissRequest = { showFolderNavigator = false },
            ) { dismissDrawer ->
                FolderNavigator(
                    folderPaths = uiState.folderPaths,
                    selectedFolderPath = uiState.selectedFolderPath,
                    onFolderSelected = { folderPath -> viewModel.selectFolder(folderPath); dismissDrawer() },
                    onFolderRename = { oldPath, newPath -> viewModel.renameFolder(oldPath, newPath) },
                    onFolderDelete = { folderPath -> viewModel.deleteFolder(folderPath) },
                    onFolderCreate = { folderPath -> viewModel.createFolder(folderPath) },
                    isBusy = spaceBusy || uiState.isSaving || isImporting,
                    isLoading = uiState.isLoading,
                    error = spaceError ?: uiState.error,
                    profileList = profileList,
                    profileNameMap = profileNameMap,
                    selectedProfileId = selectedProfileId,
                    onProfileSelected = { id ->
                        manageSpace { preferencesManager.setActiveMemorySpace(id) }
                    },
                    onMemorySpaceCreate = { name ->
                        manageSpace {
                            val id = preferencesManager.createMemorySpace(name)
                            preferencesManager.setActiveMemorySpace(id)
                        }
                    },
                    onMemorySpaceRename = { id, name ->
                        manageSpace {
                            val space = preferencesManager.getMemorySpaceFlow(id).first()
                            preferencesManager.updateMemorySpace(space.copy(name = name))
                            profileNameMap[id] = name
                        }
                    },
                    onMemorySpaceDelete = { id ->
                        manageSpace {
                            preferencesManager.deleteMemorySpace(id)
                            profileNameMap.remove(id)
                        }
                    },
                    onDismissRequest = dismissDrawer
                )
            }
        }

        // 对话框与工作台抽屉层
        if (isCurrentScreen) {
            if (uiState.isReviewSheetVisible) {
                MemoryReviewSheet(
                    pendingProposals = uiState.pendingProposals,
                    activities = uiState.activities,
                    initialTab = uiState.reviewSheetInitialTab,
                    isSaving = uiState.isSaving,
                    error = uiState.error,
                    onDismiss = { viewModel.openReviewSheet(false) },
                    onApproveProposal = { proposalId, title, content, category, folder, keepHistory ->
                        viewModel.approveProposal(proposalId, title, content, category, folder, keepHistory)
                    },
                    onRejectProposal = { proposalId -> viewModel.rejectProposal(proposalId) },
                    onBatchApproveNew = { viewModel.batchApproveNewProposals() },
                    onOpenMemoryByUuid = { uuid -> viewModel.selectMemoryByUuid(uuid) },
                    onUndoActivity = { eventId -> viewModel.undoActivity(eventId) },
                )
            }

            if (uiState.isInsightsSheetVisible) {
                MemoryInsightsSheet(
                    insights = uiState.insights,
                    isLoading = uiState.isInsightsLoading,
                    isSaving = uiState.isSaving,
                    onDismiss = { viewModel.openInsightsSheet(false) },
                    onOpenMemory = { memory -> viewModel.selectMemory(memory) },
                    onUnpinMemory = { memory -> viewModel.togglePinMemory(memory) },
                    onArchiveAllExpired = { viewModel.archiveAllExpiredMemories() },
                    onMergeGroup = { group -> viewModel.openMergeDialog(group) },
                    onExportJson = {
                        viewModel.exportMemoriesJson { json ->
                            pendingExportJson = json
                            val safeName = (profileNameMap[selectedProfileId] ?: selectedProfileId)
                                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                            exportJsonLauncher.launch("kiyori_memory_${safeName}.json")
                        }
                    },
                    onImportJson = {
                        jsonImportProfileId = selectedProfileId
                        importJsonLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                )
            }

            if (uiState.pendingJsonImportPayload != null) {
                MemoryImportStrategyDialog(
                    preview = uiState.pendingJsonImportPreview,
                    onDismiss = { viewModel.cancelJsonImport() },
                    onSelect = { strategy -> viewModel.confirmJsonImport(strategy) },
                )
            }

            if (uiState.isSearchSettingsDialogVisible) {
                MemoryLibrarySettingsSheet(
                    presetLabel = { it.labelResource() },
                    currentConfig = uiState.searchConfig,
                    autoSaveIntervalMinutes = uiState.autoSaveIntervalMinutes,
                    memoryExtractionCustomRules = uiState.memoryExtractionCustomRules,
                    autoExtractReviewMode = uiState.autoExtractReviewMode,
                    defaultStartupKind = uiState.defaultStartupKind,
                    cloudConfig = uiState.cloudEmbeddingConfig,
                    dimensionUsage = uiState.embeddingDimensionUsage,
                    rebuildProgress = uiState.embeddingRebuildProgress,
                    error = uiState.embeddingUsageError ?: uiState.error,
                    isUsageLoading = uiState.isEmbeddingUsageLoading,
                    isSaving = uiState.isSaving,
                    onRetryUsage = viewModel::refreshEmbeddingDimensionUsage,
                    isRebuilding = uiState.isEmbeddingRebuildRunning,
                    onDismiss = { viewModel.showSearchSettingsDialog(false) },
                    onSave = { config, cloudConfig, autoSaveIntervalMinutes, memoryExtractionCustomRules, reviewMode, startupKind ->
                        viewModel.saveSearchSettings(
                            config,
                            cloudConfig,
                            autoSaveIntervalMinutes,
                            memoryExtractionCustomRules,
                            reviewMode,
                            startupKind,
                        )
                    },
                    onRebuild = { viewModel.rebuildVectorIndex() },
                    onSimulateSearch = viewModel::openSearchSimulationDialog,
                    showSimulation = uiState.isSearchSimulationDialogVisible,
                    simulation = { draft ->
                        MemorySearchSimulationDialog(
                            query = uiState.searchSimulationQuery,
                            usesCloud = draft.vectorWeight > 0f,
                            isRunning = uiState.isSearchSimulationRunning,
                            result = uiState.searchSimulationResult,
                            payloadPreview = uiState.searchSimulationPayloadPreview,
                            error = uiState.searchSimulationError,
                            onQueryChange = viewModel::onSearchSimulationQueryChange,
                            onRun = { viewModel.runSearchSimulation(draft) },
                            onDismiss = { viewModel.showSearchSimulationDialog(false) },
                        )
                    },
                )
            }

            if (uiState.isDocumentViewOpen && uiState.selectedMemory != null) {
                var memoryTitle by remember(uiState.selectedMemory?.id) { mutableStateOf(uiState.selectedMemory!!.title) }
                val chunkStates = remember(uiState.selectedMemory?.id) {
                    mutableStateMapOf<Long, String>().apply {
                        uiState.selectedDocumentChunks.forEach { put(it.id, it.content) }
                    }
                }
                val originalChunks = remember(uiState.selectedMemory?.id) {
                    mutableStateMapOf<Long, String>().apply {
                        uiState.selectedDocumentChunks.forEach { put(it.id, it.content) }
                    }
                }
                LaunchedEffect(uiState.selectedDocumentChunks) {
                    uiState.selectedDocumentChunks.forEach { chunk ->
                        if (chunk.id !in chunkStates) chunkStates[chunk.id] = chunk.content
                        if (chunk.id !in originalChunks) originalChunks[chunk.id] = chunk.content
                    }
                }

                DocumentViewDialog(
                    memoryTitle = memoryTitle,
                    onTitleChange = { memoryTitle = it },
                    chunks = uiState.selectedDocumentChunks,
                    chunkStates = chunkStates,
                    onChunkChange = { id, content -> chunkStates[id] = content },
                    searchQuery = uiState.documentSearchQuery,
                    onSearchQueryChange = { viewModel.onDocumentSearchQueryChange(it) },
                    onPerformSearch = { viewModel.performSearchInDocument() },
                    onDismiss = { viewModel.closeDocumentView() },
                    isSaving = uiState.isSaving,
                    error = uiState.error,
                    onSave = { viewModel.saveDocument(memoryTitle, chunkStates.toMap()) },
                    onDelete = { viewModel.deleteMemory(uiState.selectedMemory!!.id) },
                    onArchive = { viewModel.archiveMemory(uiState.selectedMemory!!) },
                    archived = uiState.selectedMemory!!.archived,
                    isDirty = memoryTitle != uiState.selectedMemory!!.title || chunkStates.any { (id, content) -> originalChunks[id] != content },
                    folderPath = uiState.selectedMemory?.folderPath ?: ""
                )
            } else if (uiState.selectedMemory != null &&
                MemoryLibraryPolicy.kind(uiState.selectedMemory!!) == MemoryLibraryPolicy.DIARY
            ) {
                val diary = uiState.selectedMemory!!
                DiaryViewDialog(
                    memory = diary,
                    isSaving = uiState.isSaving,
                    error = uiState.error,
                    onDismiss = { viewModel.clearSelection() },
                    onEdit = { viewModel.startEditing(diary); viewModel.clearSelection() },
                    onDelete = { viewModel.deleteMemory(diary.id) },
                    onArchive = { viewModel.archiveMemory(diary) },
                    onAppend = { body, phase -> viewModel.appendDiaryEntry(diary, body, phase) },
                )
            } else if (uiState.selectedMemory != null && !isExpandedMasterDetail) {
                val selected = uiState.selectedMemory!!
                MemoryInfoDialog(
                    memory = selected,
                    onDismiss = { viewModel.clearSelection() },
                    onEdit = {
                        viewModel.startEditing(selected)
                        viewModel.clearSelection()
                    },
                    onDelete = { viewModel.deleteMemory(selected.id) },
                    onArchive = { viewModel.archiveMemory(selected) },
                    isSaving = uiState.isSaving,
                    error = uiState.error,
                    cloudConfig = uiState.cloudEmbeddingConfig,
                    neighbors = uiState.selectedMemoryNeighbors,
                    supersedesMemory = uiState.supersedesMemory,
                    supersededByMemory = uiState.supersededByMemory,
                    decayHalfLifeDays = uiState.searchConfig.decayHalfLifeDays,
                    onTogglePin = { viewModel.togglePinMemory(selected) },
                    onToggleAiEnabled = { viewModel.toggleAiEnabled(selected) },
                    onReinforce = { viewModel.reinforceMemory(selected) },
                    onAddLink = { viewModel.openLinkPicker(selected) },
                    onMoveFolder = { viewModel.openMoveDialog(listOf(selected.id)) },
                    onOpenNeighbor = { peer -> viewModel.selectMemory(peer) },
                    onDeleteLink = { linkId -> viewModel.deleteEdge(linkId) },
                    onCopiedFeedback = { msg -> scope.launch { feedback.show(msg) } },
                )
            }

            val linkingSource = uiState.linkingSourceMemory
            if (linkingSource != null) {
                MemoryLinkPickerSheet(
                    sourceMemory = linkingSource,
                    candidateMemories = uiState.memories,
                    isSaving = uiState.isSaving,
                    onDismiss = { viewModel.dismissLinkPicker() },
                    onConfirmLink = { targetUuid, type, weight, description ->
                        viewModel.linkMemories(linkingSource.uuid, targetUuid, type, weight, description)
                    },
                )
            }

            if (uiState.movingMemoryIds.isNotEmpty()) {
                MemoryMoveFolderSheet(
                    itemCount = uiState.movingMemoryIds.size,
                    folderPaths = uiState.folderPaths,
                    isSaving = uiState.isSaving,
                    onDismiss = { viewModel.dismissMoveDialog() },
                    onConfirmMove = { target -> viewModel.moveMemoriesToFolder(uiState.movingMemoryIds, target) },
                )
            }

            if (uiState.mergingMemories.size >= 2) {
                MemoryMergeSheet(
                    sources = uiState.mergingMemories,
                    isSaving = uiState.isSaving,
                    onDismiss = { viewModel.dismissMergeDialog() },
                    onConfirmMerge = { uuids, title, content, tags, folder ->
                        viewModel.mergeMemories(uuids, title, content, tags, folder)
                    },
                )
            }

            val selectedEdge = uiState.selectedEdge
            if (selectedEdge != null) {
                EdgeInfoDialog(
                    edge = selectedEdge,
                    graph = uiState.graph,
                    onDismiss = { viewModel.clearSelection() },
                    onEdit = {
                        viewModel.startEditingEdge(selectedEdge)
                        viewModel.clearSelection()
                    },
                    onDelete = { viewModel.deleteEdge(selectedEdge.id) }
                )
            }

            if (uiState.linkingNodeIds.size == 2) {
                val sourceNode = uiState.graph.nodes.find { it.id == uiState.linkingNodeIds[0] }
                val targetNode = uiState.graph.nodes.find { it.id == uiState.linkingNodeIds[1] }
                if (sourceNode != null && targetNode != null) {
                    LinkMemoryDialog(
                        sourceNodeLabel = sourceNode.label,
                        targetNodeLabel = targetNode.label,
                        onDismiss = { viewModel.toggleLinkingMode(false) },
                        onLink = { type, weight, description ->
                            viewModel.linkMemories(
                                sourceNode.id,
                                targetNode.id,
                                type,
                                weight,
                                description
                            )
                        }
                    )
                }
            }

            if (uiState.isEditing) {
                EditMemoryDialog(
                    memory = uiState.editingMemory,
                    initialFolderPath = uiState.selectedFolderPath,
                    libraryKind = uiState.creatingLibraryKind
                        ?: uiState.editingMemory?.let(MemoryLibraryPolicy::kind)
                        ?: uiState.libraryKind.takeIf { it in MemoryLibraryPolicy.kinds }
                        ?: MemoryLibraryPolicy.MEMORY,
                    allFolderPaths = uiState.folderPaths,
                    isSaving = uiState.isSaving,
                    error = uiState.error,
                    onDismiss = { viewModel.cancelEditing() },
                    onSave = { memory, title, content, contentType, source, credibility, importance, folderPath, tags, category, diaryPhase, pinned, validFromMs, validUntilMs, clearValidFrom, clearValidUntil ->
                        if (memory == null) {
                            viewModel.createMemory(
                                title = title,
                                content = content,
                                contentType = contentType,
                                source = source,
                                credibility = credibility,
                                importance = importance,
                                folderPath = folderPath,
                                tags = tags,
                                category = category,
                                diaryPhase = diaryPhase,
                                pinned = pinned,
                                validFromMs = validFromMs,
                                validUntilMs = validUntilMs,
                            )
                        } else {
                            viewModel.updateMemory(
                                memory = memory,
                                newTitle = title,
                                newContent = content,
                                newContentType = contentType,
                                newSource = source,
                                newCredibility = credibility,
                                newImportance = importance,
                                newFolderPath = folderPath,
                                newTags = tags,
                                newCategory = category,
                                newPinned = pinned,
                                newValidFromMs = validFromMs,
                                newValidUntilMs = validUntilMs,
                                clearValidFrom = clearValidFrom,
                                clearValidUntil = clearValidUntil,
                            )
                        }
                    }
                )
            }

            val editingEdge = uiState.editingEdge
            if (uiState.isEditingEdge && editingEdge != null) {
                EditEdgeDialog(
                    edge = editingEdge,
                    onDismiss = { viewModel.cancelEditingEdge() },
                    onSave = { type, weight, description ->
                        viewModel.updateEdge(editingEdge, type, weight, description)
                    }
                )
            }

            if (uiState.showBatchDeleteConfirm) {
                BatchDeleteConfirmDialog(
                    selectedCount = uiState.boxSelectedNodeIds.size,
                    onDismiss = { viewModel.dismissBatchDeleteConfirm() },
                    onConfirm = { viewModel.deleteSelectedNodes() }
                )
            }
        }
    }
    }
}
