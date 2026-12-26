package com.kiyori.feature.chat.components

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterGroupCard
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.model.DEFAULT_AI_HISTORY_GROUP
import com.kiyori.data.model.chatHistoryDisplayGroup
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatGroupScope
import com.kiyori.data.repository.ChatGroupTarget
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.repository.ChatOrderMove
import com.kiyori.data.repository.ChatPositionSnapshot
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.feature.chat.viewmodel.ChatHistoryDisplayMode
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.common.rememberLocal
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private fun resolveBindingForCreate(
    historyDisplayMode: ChatHistoryDisplayMode,
    activePrompt: ActivePrompt,
    activeCharacterCardName: String?
): Pair<String?, String?> {
    if (historyDisplayMode == ChatHistoryDisplayMode.BY_FOLDER) {
        return Pair(null, null)
    }
    return when (val prompt = activePrompt) {
        is ActivePrompt.CharacterGroup -> Pair(null, prompt.id)
        is ActivePrompt.CharacterCard -> Pair(activeCharacterCardName, null)
    }
}

// 辅助组件（HistoryQuickScroller / HistoryBranchRail / HistoryInlineBanner / HistoryStatusPlaceholder /
// CompactHistorySortStrip / HistoryActionRow / HistorySearchField / HistorySettingsToggle /
// HistoryRuntimeFilterStrip）已拆分至同包 ChatHistorySelectorComponents.kt。

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class
)
@Composable
internal fun ChatHistorySelector(
        modifier: Modifier = Modifier,
        onNewChat: (characterCardName: String?, characterGroupId: String?) -> Unit,
        onSelectChat: suspend (String) -> Boolean,
        onDeleteChat: suspend (String) -> Boolean,
        onOpenChatDetails: suspend (String) -> Boolean,
        onEditChatMetadata: suspend (original: ChatHistory, newTitle: String, characterCardName: String?, characterGroupId: String?) -> Unit,
        onCreateGroup: suspend (groupName: String, characterCardName: String?, characterGroupId: String?) -> com.kiyori.data.repository.ChatGroupCreationResult,
        onMoveChat: suspend (ChatOrderMove) -> Unit,
        onUpdateGroupName: suspend (target: ChatGroupTarget, newName: String) -> Unit,
        onDeleteGroup: suspend (target: ChatGroupTarget, deleteChats: Boolean) -> Unit,
        chatHistories: List<ChatHistory>,
        currentId: String?,
        activeStreamingChatIds: Set<String> = emptySet(),
        lazyListState: LazyListState? = null,
        onBack: (() -> Unit)? = null,
        searchQuery: String,
        onSearchQueryChange: (String) -> Unit,
        historyDisplayMode: ChatHistoryDisplayMode,
        onDisplayModeChange: (ChatHistoryDisplayMode) -> Unit,
        autoSwitchCharacterCard: Boolean,
        onAutoSwitchCharacterCardChange: (Boolean) -> Unit,
        autoSwitchChatOnCharacterSelect: Boolean,
        onAutoSwitchChatOnCharacterSelectChange: (Boolean) -> Unit,
        onQuickScrollInteractionChange: (Boolean) -> Unit = {},
        activePrompt: ActivePrompt,
        onShowToast: ((String) -> Unit)? = null,
        workspaceRepository: com.kiyori.data.agent.ConversationWorkspaceRepository? = null,
        onCreateProjectChat: (suspend (projectId: String) -> String)? = null,
        onDeleteProject: (suspend (projectId: String, deleteChats: Boolean) -> Boolean)? = null,
        onArchiveChat: (suspend (chatId: String, archived: Boolean) -> Boolean)? = null,
        onClearArchivedChats: (suspend () -> Pair<Int, Int>)? = null,
        onReferenceChat: ((chatId: String, title: String) -> Unit)? = null,
) {
    var drawerMode by rememberLocal("chat_history_drawer_mode", HistoryDrawerMode.RECENT.name)
    val parsedDrawerMode = HistoryDrawerMode.parse(drawerMode)
    val activeDrawerMode =
        if (workspaceRepository == null && parsedDrawerMode == HistoryDrawerMode.PROJECTS) {
            HistoryDrawerMode.RECENT
        } else {
            parsedDrawerMode
        }
    var chatToAssignProject by remember { mutableStateOf<ChatHistory?>(null) }
    var chatToMoveGroup by remember { mutableStateOf<ChatHistory?>(null) }

    val projectLinksByChatId by
        remember(workspaceRepository) {
            workspaceRepository?.projects?.observeChatProjectLinks() ?: flowOf(emptyMap())
        }.collectAsState(initial = emptyMap())

    val planBadgesByChatId by
        remember(workspaceRepository) {
            workspaceRepository?.observePlanBadges() ?: flowOf(emptyMap())
        }.collectAsState(initial = emptyMap())

    val activeProjectCards by
        remember(workspaceRepository) {
            workspaceRepository?.projects?.observeProjectSummaries("") ?: flowOf(emptyList())
        }.collectAsState(initial = emptyList())
    var chatToEdit by remember { mutableStateOf<ChatHistory?>(null) }
    var chatToDelete by remember { mutableStateOf<ChatHistory?>(null) }
    var chatItemActionTarget by remember { mutableStateOf<ChatHistory?>(null) }
    var chatItemActionOrigin by remember { mutableStateOf(HistoryDrawerMode.RECENT) }
    var projectActionSiblings by remember { mutableStateOf<List<ChatHistory>>(emptyList()) }
    var showNewGroupDialog by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var newGroupBinding by remember { mutableStateOf<Pair<String?, String?>>(null to null) }
    var collapsedGroups by rememberLocal("chat_history_collapsed_groups", emptySet<String>())
    var collapsedCharacters by rememberLocal("chat_history_collapsed_characters", emptySet<String>())

    var groupActionTarget by remember { mutableStateOf<ChatGroupTarget?>(null) }
    var groupToRename by remember { mutableStateOf<ChatGroupTarget?>(null) }
    var groupToDelete by remember { mutableStateOf<ChatGroupTarget?>(null) }

    // 搜索常驻，不再有折叠状态；折叠后保留查询词会让列表被一个不可见条件继续过滤。
    var matchedChatIdsByContent by remember(searchQuery) { mutableStateOf<Set<String>>(emptySet()) }
    var isSearching by remember(searchQuery) { mutableStateOf(searchQuery.trim().length >= 2) }
    var searchFailed by remember(searchQuery) { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    // 相对时间必须随真实时间推进刷新，否则抽屉长时间停留会一直停在“刚刚”。
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMillis = System.currentTimeMillis()
        }
    }

    val context = LocalContext.current
    val observableResources = LocalResources.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val notifyMessage: (String) -> Unit = { messageText ->
        if (onShowToast != null) {
            onShowToast(messageText)
        } else {
            snackbarFeedback.show(messageText)
        }
    }
    val chatHistoryManager = remember { ChatHistoryManager.getInstance(context) }
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val chatHistoryGroupOrder by remember(apiPreferences) {
        apiPreferences.chatHistoryGroupOrderFlow
    }.collectAsState(initial = emptyList())
    val projectOrder by remember(apiPreferences) {
        apiPreferences.projectOrderFlow
    }.collectAsState(initial = emptyList())
    val pinnedProjectIds by remember(apiPreferences) {
        apiPreferences.pinnedProjectIdsFlow
    }.collectAsState(initial = emptySet())
    var optimisticGroupOrder by remember { mutableStateOf<List<String>?>(null) }
    val effectiveGroupOrder = optimisticGroupOrder ?: chatHistoryGroupOrder
    LaunchedEffect(chatHistoryGroupOrder) {
        if (optimisticGroupOrder != null && chatHistoryGroupOrder == optimisticGroupOrder) {
            optimisticGroupOrder = null
        }
    }
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember { CharacterGroupCardManager.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()
    var selectingChat by remember { mutableStateOf(false) }
    var selectionError by remember { mutableStateOf(false) }
    var detailsError by remember { mutableStateOf(false) }
    val historiesById = remember(chatHistories) { chatHistories.associateBy { it.id } }
    val latestHistoriesById by rememberUpdatedState(historiesById)
    fun openDetails(id: String) {
        if (selectingChat) return
        selectingChat = true
        detailsError = false
        coroutineScope.launch {
            try {
                detailsError = !onOpenChatDetails(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.e("ChatHistorySelector", "History details failed: ${failure.javaClass.simpleName}")
                detailsError = true
            } finally {
                selectingChat = false
            }
        }
    }
    fun selectChat(id: String) {
        if (selectingChat) return
        selectingChat = true
        selectionError = false
        coroutineScope.launch {
            try {
                selectionError = !onSelectChat(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.e("ChatHistorySelector", "Chat selection failed: ${failure.javaClass.simpleName}")
                selectionError = true
            } finally {
                selectingChat = false
            }
        }
    }
    var moveSaving by remember { mutableStateOf(false) }
    var moveError by remember { mutableStateOf<String?>(null) }

    suspend fun persistMove(move: ChatOrderMove): Boolean {
        if (moveSaving) return false
        moveSaving = true
        moveError = null
        return try {
            onMoveChat(move)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            AppLogger.e("ChatHistorySelector", "Chat move failed: ${failure.javaClass.simpleName}")
            moveError = observableResources.getString(R.string.chat_order_move_failed)
            false
        } finally {
            moveSaving = false
        }
    }

    suspend fun submitMove(original: ChatHistory, target: ChatHistory, ordered: List<ChatHistory>): Boolean {
        if (moveSaving) return false
        val index = ordered.indexOfFirst { it.id == original.id }
        if (index < 0) return false
        // 置顶是独立排序桶；锚点只取同桶可见项，隐藏项由仓储完整列表保留。
        fun sameBucket(chat: ChatHistory) = chat.pinned == original.pinned &&
            sameHistorySortSection(chat, target, historyDisplayMode)
        val next = ordered.drop(index + 1).firstOrNull(::sameBucket)
        val previous = ordered.take(index).lastOrNull(::sameBucket)
        val anchor = (next ?: previous)?.let { item -> chatHistories.firstOrNull { it.id == item.id } }
        val move = ChatOrderMove(
            original = ChatPositionSnapshot.from(original),
            anchor = anchor?.let(ChatPositionSnapshot::from),
            beforeAnchor = next != null,
            targetGroup = target.group,
            targetCardName = target.characterCardName,
            targetCharacterGroupId = target.characterGroupId,
        )
        return persistMove(move)
    }

    var deletingChatIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var chatDeleteError by remember { mutableStateOf<String?>(null) }
    var chatDeletedWithCleanupError by remember { mutableStateOf(false) }
    var availableCharacterCards by remember { mutableStateOf<List<CharacterCard>>(emptyList()) }
    var availableCharacterGroups by remember { mutableStateOf<List<CharacterGroupCard>>(emptyList()) }
    var resolvedGroupNameById by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    fun promptDeleteChat(history: ChatHistory) {
        if (history.locked) {
            notifyMessage(observableResources.getString(R.string.chat_locked_cannot_delete))
            return
        }
        if (deletingChatIds.contains(history.id)) {
            return
        }
        chatDeleteError = null
        chatDeletedWithCleanupError = false
        chatToDelete = history
    }

    fun requestDeleteChat(snapshot: ChatHistory) {
        val history = latestHistoriesById[snapshot.id]
        if (history == null) {
            chatDeleteError = observableResources.getString(R.string.chat_delete_not_permitted)
            return
        }
        if (history.locked) {
            chatDeleteError = observableResources.getString(R.string.chat_locked_cannot_delete)
            return
        }
        if (deletingChatIds.contains(history.id)) {
            return
        }
        deletingChatIds = deletingChatIds + history.id
        chatDeleteError = null
        coroutineScope.launch {
            try {
                val deleted = onDeleteChat(history.id)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (deleted) chatToDelete = null
                else chatDeleteError = observableResources.getString(R.string.chat_delete_not_permitted)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (partial: com.kiyori.data.repository.ChatDeletionCleanupException) {
                chatDeletedWithCleanupError = true
                chatDeleteError = observableResources.getString(R.string.chat_delete_cleanup_failed)
            } catch (failure: Exception) {
                AppLogger.e("ChatHistorySelector", "Chat deletion failed: ${failure.javaClass.simpleName}")
                chatDeleteError = observableResources.getString(R.string.chat_delete_failed)
            } finally {
                deletingChatIds = deletingChatIds - history.id
            }
        }
    }

    if (chatToDelete != null) {
        val deletingChat = chatToDelete!!
        val deleting = deletingChat.id in deletingChatIds
        KiyoriAlertDialog(
            onDismissRequest = { if (!deleting) chatToDelete = null },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.confirm_delete_chat)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = stringResource(R.string.delete_chat_confirmation, deletingChat.title))
                    chatDeleteError?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    // 删除进度不再插在正文中间挤动文案，固定在底部占一行高度。
                    if (deleting) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (chatDeletedWithCleanupError) chatToDelete = null
                        else requestDeleteChat(deletingChat)
                    },
                    enabled = !deleting,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(if (chatDeletedWithCleanupError) R.string.close else R.string.confirm_delete_action))
                }
            },
            dismissButton = {
                if (!chatDeletedWithCleanupError) {
                    TextButton(onClick = { chatToDelete = null }, enabled = !deleting) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        )
    }

    LaunchedEffect(Unit) {
        characterCardManager.characterCardListFlow.collectLatest { ids ->
            val cards = ids.mapNotNull { id ->
                runCatching { characterCardManager.getCharacterCard(id) }.getOrNull()
            }
            availableCharacterCards = cards
        }
    }
    LaunchedEffect(Unit) {
        characterGroupCardManager.allCharacterGroupCardsFlow.collectLatest { groups ->
            availableCharacterGroups = groups
        }
    }
    val groupNameById = remember(availableCharacterGroups, resolvedGroupNameById) {
        val fromList = availableCharacterGroups.associate { it.id to it.name }
        resolvedGroupNameById + fromList
    }
    val activeCharacterCardName = remember(activePrompt, availableCharacterCards) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterCard ->
                availableCharacterCards.firstOrNull { it.id == prompt.id }?.name
            is ActivePrompt.CharacterGroup -> null
        }
    }
    val actualLazyListState = lazyListState ?: rememberLazyListState()

    // 当搜索查询改变时，执行内容搜索（带防抖延迟）
    LaunchedEffect(searchQuery, chatHistories) {
        val trimmedQuery = searchQuery.trim()
        if (trimmedQuery.isBlank()) {
            matchedChatIdsByContent = emptySet()
            isSearching = false
            return@LaunchedEffect
        }

        // 标题与正文结果取并集；标题命中不能阻止其他对话的正文匹配。
        if (trimmedQuery.length < 2) {
            matchedChatIdsByContent = emptySet()
            isSearching = false
            return@LaunchedEffect
        }
        matchedChatIdsByContent = emptySet()
        searchFailed = false
        isSearching = true

        // 延迟400ms，如果用户继续输入则取消本次搜索（LaunchedEffect会自动取消）
        delay(400)
        try {
            matchedChatIdsByContent = chatHistoryManager.searchChatIdsByContent(trimmedQuery)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ChatHistorySelector", "History content search failed: ${e.javaClass.simpleName}")
            searchFailed = true
            matchedChatIdsByContent = emptySet()
        } finally {
            // 旧搜索取消后不能清掉新搜索的加载标记。
            if (kotlinx.coroutines.currentCoroutineContext().isActive) isSearching = false
        }
    }

    val allEngineBindings by remember(context) {
        com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context)
            .engineDao()
            .observeAllChatEngineBindings()
    }.collectAsState(initial = emptyList())
    val externalActivitiesMap by remember(context) {
        com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context).externalTurnRunner.activityByChat
    }.collectAsState()
    val chatEngineByChatId = remember(allEngineBindings, externalActivitiesMap) {
        buildMap<String, String> {
            allEngineBindings.forEach { binding ->
                val normalized = binding.engineId.trim().lowercase()
                if (binding.chatId.isNotBlank() && normalized.isNotBlank()) {
                    put(binding.chatId, normalized)
                }
            }
            externalActivitiesMap.forEach { (chatId, activity) ->
                val normalized = activity.engineId.trim().lowercase()
                if (chatId.isNotBlank() && normalized.isNotBlank() && normalized != com.kiyori.capability.engines.EngineId.KIYORI.value) {
                    putIfAbsent(chatId, normalized)
                }
            }
        }
    }
    val externalRunningChatIds = remember(externalActivitiesMap) {
        externalActivitiesMap.filterValues { !it.phase.isTerminal }.keys
    }
    var engineFilter by remember { mutableStateOf("all") }

    // 托管子智能体不在左抽屉「最近 / 项目 / 归档」常规列表展示，由顶栏谱系抽屉与工作台统一承载。
    val activeHistories = remember(chatHistories) { chatHistories.filter { !it.isSubagent && !it.archived } }
    val archivedHistories = remember(chatHistories) { chatHistories.filter { !it.isSubagent && it.archived } }

    val runtimeCountsByEngine = remember(activeHistories, chatEngineByChatId) {
        val counts = mutableMapOf<String, Int>()
        activeHistories.forEach { history ->
            val engineKey = com.kiyori.capability.engines.RuntimeProfiles.forEngineId(chatEngineByChatId[history.id]).engineId.value
            counts[engineKey] = (counts[engineKey] ?: 0) + 1
        }
        counts
    }

    val filteredHistories = remember(activeHistories, searchQuery, matchedChatIdsByContent, engineFilter, chatEngineByChatId) {
        val trimmedQuery = searchQuery.trim()
        val searchMatched = if (trimmedQuery.isNotBlank()) {
            activeHistories.filter { history ->
                val matchesTitleOrGroup = history.title.contains(trimmedQuery, ignoreCase = true) ||
                        chatHistoryDisplayGroup(history.group).contains(trimmedQuery, ignoreCase = true)
                val matchesContent = matchedChatIdsByContent.contains(history.id)
                matchesTitleOrGroup || matchesContent
            }
        } else {
            activeHistories
        }
        if (engineFilter == "all") {
            searchMatched
        } else {
            searchMatched.filter { history ->
                com.kiyori.capability.engines.RuntimeProfiles.forEngineId(chatEngineByChatId[history.id]).engineId.value == engineFilter
            }
        }
    }
    val groupIdsInFilteredHistories = remember(filteredHistories) {
        filteredHistories
            .mapNotNull { it.characterGroupId?.trim()?.takeIf { id -> id.isNotBlank() } }
            .toSet()
    }
    LaunchedEffect(groupIdsInFilteredHistories, groupNameById) {
        val missingIds = groupIdsInFilteredHistories.filter { groupNameById[it].isNullOrBlank() }
        if (missingIds.isEmpty()) {
            return@LaunchedEffect
        }
        val fetched = mutableMapOf<String, String>()
        missingIds.forEach { groupId ->
            val groupName = runCatching {
                characterGroupCardManager.getCharacterGroupCard(groupId)?.name
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (!groupName.isNullOrBlank()) {
                fetched[groupId] = groupName
            }
        }
        if (fetched.isNotEmpty()) {
            resolvedGroupNameById = resolvedGroupNameById + fetched
        }
    }

    val unboundCharacterText = stringResource(R.string.unbound_character_card)
    val groupPrefix = stringResource(R.string.character_group_binding_prefix)
    val bindingResources = LocalResources.current
    val flatItems =
            remember(
                    filteredHistories,
                    searchQuery,
                    collapsedGroups,
                    collapsedCharacters,
                    effectiveGroupOrder,
                    unboundCharacterText,
                    availableCharacterGroups,
                    groupNameById,
                    groupPrefix,
                    bindingResources,
                    historyDisplayMode,
                    activePrompt,
                    availableCharacterCards,
                    activeCharacterCardName
            ) {
                fun characterKey(name: String) = "character::$name"

                when (historyDisplayMode) {
                    ChatHistoryDisplayMode.BY_CHARACTER_CARD -> {
                        data class BindingBucket(
                            val key: String,
                            val displayName: String,
                            val characterCardName: String?,
                            val characterGroupId: String?
                        )
                        fun resolveBindingBucket(history: ChatHistory): BindingBucket {
                            val groupId = history.characterGroupId?.trim()?.takeIf { it.isNotBlank() }
                            if (!groupId.isNullOrBlank()) {
                                val groupName = groupNameById[groupId]?.takeIf { it.isNotBlank() }
                                val displayName =
                                    if (!groupName.isNullOrBlank()) {
                                        "$groupPrefix: $groupName"
                                    } else {
                                        bindingResources.getString(R.string.missing_character_group_id, groupId)
                                    }
                                return BindingBucket(
                                    key = "binding::group::$groupId",
                                    displayName = displayName,
                                    characterCardName = null,
                                    characterGroupId = groupId
                                )
                            }

                            val cardName = history.characterCardName?.takeIf { it.isNotBlank() }
                            if (!cardName.isNullOrBlank()) {
                                return BindingBucket(
                                    key = "binding::card::$cardName",
                                    displayName = cardName,
                                    characterCardName = cardName,
                                    characterGroupId = null
                                )
                            }

                            return BindingBucket(
                                key = "binding::unbound",
                                displayName = unboundCharacterText,
                                characterCardName = null,
                                characterGroupId = null
                            )
                        }

                        if (filteredHistories.isEmpty()) historyFolderItems(
                            emptyList(), null, ChatGroupScope.All, collapsedGroups, searchQuery, effectiveGroupOrder,
                        ) else filteredHistories
                            .groupBy { resolveBindingBucket(it) }
                            .flatMap { (bindingBucket, histories) ->
                                val cKey = characterKey(bindingBucket.key)
                                val children =
                                        if (!isHistorySectionExpanded(cKey, collapsedCharacters, searchQuery)) {
                                            emptyList()
                                        } else {
                                            historyFolderItems(
                                                histories, bindingBucket.key,
                                                when {
                                                    bindingBucket.characterGroupId != null -> ChatGroupScope.Group(bindingBucket.characterGroupId)
                                                    bindingBucket.characterCardName != null -> ChatGroupScope.Card(bindingBucket.characterCardName)
                                                    else -> ChatGroupScope.Unbound
                                                }, collapsedGroups, searchQuery, effectiveGroupOrder,
                                            )
                                        }
                                listOf(
                                    HistoryListItem.CharacterHeader(
                                        key = cKey,
                                        name = bindingBucket.displayName,
                                        characterCardName = bindingBucket.characterCardName,
                                        characterGroupId = bindingBucket.characterGroupId
                                    )
                                ) + children
                            }
                    }
                    else -> {
                        val scope = if (historyDisplayMode == ChatHistoryDisplayMode.CURRENT_CHARACTER_ONLY) {
                            when (val prompt = activePrompt) {
                                is ActivePrompt.CharacterGroup -> ChatGroupScope.Group(prompt.id)
                                is ActivePrompt.CharacterCard -> {
                                    val card = availableCharacterCards.firstOrNull { it.id == prompt.id }
                                    card?.let { ChatGroupScope.Card(it.name, it.isDefault) }
                                }
                            }
                        } else ChatGroupScope.All
                        historyFolderItems(filteredHistories, null, scope, collapsedGroups, searchQuery, effectiveGroupOrder)
                    }
                }
            }

    // 拖拽期间只在本地重排，松手后一次性提交。
    // 每一拍 onMove 都写库有两个后果：仓储会把全表 displayOrder 重排一遍，同一次拖拽的下一拍
    // 仍拿着旧列表，于是被判成冲突并弹出“移动未保存”；而 onMove 是挂起回调，库要等它返回才
    // 继续跟手，磁盘写入直接表现为拖拽卡顿。本地顺序只是待提交草稿，真实顺序仍由Room Flow投影。
    var dragOrigin by remember { mutableStateOf<ChatHistory?>(null) }
    var draggingItems by remember { mutableStateOf<List<HistoryListItem>?>(null) }
    var dragActive by remember { mutableStateOf(false) }

    // 分组文件夹长按拖拽排序状态：起拖自动收起子对话，落手提交文件夹顺序并恢复原展开态。
    var draggingGroupKey by remember { mutableStateOf<String?>(null) }
    var collapsedBeforeGroupDrag by remember { mutableStateOf<Set<String>?>(null) }
    val displayedItems = draggingItems ?: flatItems
    val hapticFeedback = LocalHapticFeedback.current

    fun ownerCharacterKeyAt(items: List<HistoryListItem>, index: Int): String? {
        for (i in index downTo 0) {
            val candidate = items[i]
            if (candidate is HistoryListItem.CharacterHeader) return candidate.key
        }
        return null
    }

    fun visibleGroupNamesInScope(scope: ChatGroupScope?): List<String> =
        flatItems
            .filterIsInstance<HistoryListItem.Header>()
            .filter { scope == null || it.scope == scope }
            .map { it.name }
            .distinct()

    fun commitGroupDrag() {
        val draggedKey = draggingGroupKey
        val draft = draggingItems
        val previousCollapsed = collapsedBeforeGroupDrag
        draggingGroupKey = null
        collapsedBeforeGroupDrag = null
        draggingItems = null
        if (previousCollapsed != null) {
            collapsedGroups = previousCollapsed
        }
        if (draggedKey == null || draft == null) return
        val draggedIndex = draft.indexOfFirst { (it as? HistoryListItem.Header)?.key == draggedKey }
        if (draggedIndex < 0) return
        val ownerCharKey = ownerCharacterKeyAt(draft, draggedIndex)
        val reorderedHeaders = draft.mapIndexedNotNull { idx, item ->
            val header = item as? HistoryListItem.Header ?: return@mapIndexedNotNull null
            if (ownerCharacterKeyAt(draft, idx) == ownerCharKey) header.name else null
        }.distinct()
        if (reorderedHeaders.size <= 1) return
        val mergedOrder = mergeVisibleOrderWithSaved(reorderedHeaders, effectiveGroupOrder)
        if (mergedOrder == effectiveGroupOrder) return
        optimisticGroupOrder = mergedOrder
        coroutineScope.launch {
            try {
                apiPreferences.saveChatHistoryGroupOrder(mergedOrder)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.e("ChatHistorySelector", "Failed to save history group order: ${failure.javaClass.simpleName}")
                optimisticGroupOrder = null
            }
        }
    }

    /** 把拖拽后的扁平列表还原成完整顺序：条目的分组与角色绑定由它上方最近的分组头/角色头决定。 */
    fun resolveOrderedHistories(items: List<HistoryListItem>): List<ChatHistory> {
        var newGroup: String? = null
        var newCharacterCardName: String? = null
        var newCharacterGroupId: String? = null
        return items
            .mapNotNull {
                when (it) {
                    is HistoryListItem.CharacterHeader -> {
                        // 在绑定分类模式下，更新当前绑定（角色卡/群组）
                        newCharacterCardName = it.characterCardName
                        newCharacterGroupId = it.characterGroupId
                        newGroup = null
                        null
                    }
                    is HistoryListItem.Header -> {
                        newGroup = it.groupValue
                        null
                    }
                    is HistoryListItem.Item -> {
                        // 根据当前显示模式决定是否更新 characterCardName
                        if (historyDisplayMode == ChatHistoryDisplayMode.BY_CHARACTER_CARD) {
                            it.history.copy(
                                group = historyGroupAfterMove(it.history.group, newGroup),
                                characterCardName = newCharacterCardName,
                                characterGroupId = newCharacterGroupId
                            )
                        } else {
                            it.history.copy(group = historyGroupAfterMove(it.history.group, newGroup))
                        }
                    }
                }
            }
            .mapIndexed { index, history -> history.copy(displayOrder = index.toLong()) }
    }

    fun commitDrag() {
        val origin = dragOrigin
        val items = draggingItems
        dragOrigin = null
        if (origin == null || items == null) {
            draggingItems = null
            return
        }
        val ordered = resolveOrderedHistories(items)
        val finalMovedItem = ordered.firstOrNull { it.id == origin.id }
        if (finalMovedItem == null) {
            draggingItems = null
            return
        }
        coroutineScope.launch {
            // 失败时立刻退回仓储真实顺序，让错误提示与列表所见一致。
            if (!submitMove(origin, finalMovedItem, ordered)) draggingItems = null
        }
    }

    // 提交成功后等仓储回流再撤掉本地草稿；否则从写入完成到 Flow 到达之间列表会闪回旧顺序。
    // 回流始终未达成时以仓储为准，本地草稿不能永久压住真实数据。
    LaunchedEffect(flatItems, moveSaving, dragActive, draggingGroupKey) {
        if (draggingItems == null || moveSaving || dragActive || draggingGroupKey != null) return@LaunchedEffect
        fun List<HistoryListItem>.itemIds() = mapNotNull { (it as? HistoryListItem.Item)?.history?.id }
        if (flatItems.itemIds() == draggingItems?.itemIds()) {
            draggingItems = null
            return@LaunchedEffect
        }
        delay(1500)
        draggingItems = null
    }

    val reorderableState = rememberReorderableLazyListState(actualLazyListState) { from, to ->
        val source = draggingItems ?: flatItems
        if (from.index !in source.indices || to.index !in source.indices) {
            return@rememberReorderableLazyListState
        }
        if (draggingGroupKey != null) {
            if (source[from.index] !is HistoryListItem.Header || source[to.index] !is HistoryListItem.Header) {
                return@rememberReorderableLazyListState
            }
            if (ownerCharacterKeyAt(source, from.index) != ownerCharacterKeyAt(source, to.index)) {
                return@rememberReorderableLazyListState
            }
            val proposed = source.toMutableList().apply { add(to.index, removeAt(from.index)) }
            draggingItems = proposed
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            return@rememberReorderableLazyListState
        }
        if (source[from.index] !is HistoryListItem.Item) return@rememberReorderableLazyListState
        val proposed = source.toMutableList().apply { add(to.index, removeAt(from.index)) }
        val movedId = (source[from.index] as HistoryListItem.Item).history.id
        // 首个分组头之前没有有效归属，且置顶项不能拖到同组普通项之后。
        if (proposed.firstOrNull() is HistoryListItem.Item ||
            !isHistoryDragPositionValid(resolveOrderedHistories(proposed), movedId, historyDisplayMode)
        ) return@rememberReorderableLazyListState
        draggingItems = proposed
        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    if (chatItemActionTarget != null) {
        val actionTargetChat = chatItemActionTarget!!
        val liveTarget = historiesById[actionTargetChat.id]
        // 仅保留标题快照解释目标；消失的实体不再获得任何操作权限。
        val resolvedTargetChat = liveTarget ?: actionTargetChat
        var actionSaving by remember(actionTargetChat.id) { mutableStateOf(false) }
        var actionClosing by remember(actionTargetChat.id) { mutableStateOf(false) }
        var actionError by remember(actionTargetChat.id) { mutableStateOf(false) }
        var pendingChatAction by remember(actionTargetChat.id) { mutableStateOf<(() -> Unit)?>(null) }
        val enabled = liveTarget != null && !moveSaving && !actionSaving && !actionClosing &&
            !selectingChat && pendingChatAction == null
        KiyoriModalBottomDrawer(
            onDismissRequest = {
                val action = pendingChatAction
                pendingChatAction = null
                chatItemActionTarget = null
                action?.invoke()
            },
            confirmDismiss = { !moveSaving && !actionSaving },
        ) { dismissDrawer ->
            fun runAndClose(action: () -> Unit) {
                if (!enabled || actionSaving || actionClosing || pendingChatAction != null) return
                actionClosing = true
                pendingChatAction = action
                dismissDrawer()
            }
            fun updateFlag(update: suspend (ChatHistory) -> Unit) {
                if (!enabled || actionSaving || actionClosing || pendingChatAction != null) return
                actionSaving = true
                actionError = false
                coroutineScope.launch {
                    try {
                        val target = latestHistoriesById[actionTargetChat.id]
                            ?: error("History target no longer exists")
                        update(target)
                        actionSaving = false
                        actionClosing = true
                        dismissDrawer()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        AppLogger.e("ChatHistorySelector", "History action failed: ${failure.javaClass.simpleName}")
                        actionError = true
                    } finally {
                        actionSaving = false
                    }
                }
            }
            KiyoriDrawerScaffold(
                title = stringResource(R.string.chat_history_manage_chat),
                onClose = dismissDrawer,
                scrollableContent = false
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(bottom = 4.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(resolvedTargetChat.title, style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${historyRelativeTimeLabel(resolvedTargetChat.updatedAt, nowMillis)} · " +
                                chatHistoryDisplayGroup(resolvedTargetChat.group),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        if (liveTarget == null || actionError) {
                            Text(stringResource(R.string.chat_history_action_failed),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        moveError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        if (moveSaving || actionSaving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    val isArchivedSheet = chatItemActionOrigin == HistoryDrawerMode.ARCHIVED || resolvedTargetChat.archived
                    val isProjectSheet = chatItemActionOrigin == HistoryDrawerMode.PROJECTS && !isArchivedSheet
                    val linkedProject = projectLinksByChatId[resolvedTargetChat.id]
                    val existingGroups = remember(activeHistories) {
                        activeHistories.mapNotNull { it.group?.trim()?.takeIf(String::isNotEmpty) }.distinct().sorted()
                    }
                    fun computeProjectMove(direction: HistoryMenuMove): ChatOrderMove? {
                        val current = liveTarget ?: return null
                        val bucket = projectActionSiblings
                            .mapNotNull { latestHistoriesById[it.id] }
                            .filter { !it.archived && it.pinned == current.pinned }
                        val idx = bucket.indexOfFirst { it.id == current.id }
                        if (idx < 0 || bucket.size <= 1) return null
                        val (anchor, beforeAnchor) = when (direction) {
                            HistoryMenuMove.UP -> if (idx > 0) bucket[idx - 1] to true else return null
                            HistoryMenuMove.DOWN -> if (idx < bucket.lastIndex) bucket[idx + 1] to false else return null
                            HistoryMenuMove.BOTTOM -> if (idx < bucket.lastIndex) bucket.last() to false else return null
                        }
                        return ChatOrderMove(
                            original = ChatPositionSnapshot.from(current),
                            anchor = ChatPositionSnapshot.from(anchor),
                            beforeAnchor = beforeAnchor,
                            targetGroup = current.group,
                            targetCardName = current.characterCardName,
                            targetCharacterGroupId = current.characterGroupId,
                        )
                    }

                    fun computeArchivedMove(direction: HistoryMenuMove): ChatOrderMove? {
                        val current = liveTarget ?: return null
                        val bucket = archivedHistories
                            .sortedWith(
                                compareByDescending<ChatHistory> { it.pinned }
                                    .thenBy { it.displayOrder }
                                    .thenByDescending {
                                        it.archivedAt ?: it.updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                                    }
                            )
                            .filter { it.pinned == current.pinned }
                        val idx = bucket.indexOfFirst { it.id == current.id }
                        if (idx < 0 || bucket.size <= 1) return null
                        val (anchor, beforeAnchor) = when (direction) {
                            HistoryMenuMove.UP -> if (idx > 0) bucket[idx - 1] to true else return null
                            HistoryMenuMove.DOWN -> if (idx < bucket.lastIndex) bucket[idx + 1] to false else return null
                            HistoryMenuMove.BOTTOM -> if (idx < bucket.lastIndex) bucket.last() to false else return null
                        }
                        return ChatOrderMove(
                            original = ChatPositionSnapshot.from(current),
                            anchor = ChatPositionSnapshot.from(anchor),
                            beforeAnchor = beforeAnchor,
                            targetGroup = current.group,
                            targetCardName = current.characterCardName,
                            targetCharacterGroupId = current.characterGroupId,
                        )
                    }

                    // 归档对话首行提供主操作「还原对话」
                    if (isArchivedSheet) {
                        HistoryActionRow(
                            icon = Icons.Outlined.Unarchive,
                            label = stringResource(R.string.chat_unarchive_action),
                            tone = KiyoriSemanticTone.GREEN,
                            enabled = enabled,
                            onClick = {
                                updateFlag { target ->
                                    if (onArchiveChat != null) {
                                        onArchiveChat(target.id, false)
                                    } else {
                                        chatHistoryManager.updateChatArchived(target.id, false)
                                    }
                                    notifyMessage(observableResources.getString(R.string.chat_unarchived_toast))
                                }
                            },
                        )
                    }

                    // 三分类统一提供紧凑单行 3 键排序条（上移 / 下移 / 移至底部）
                    run {
                        val moveUp = liveTarget?.let {
                            when {
                                isArchivedSheet -> computeArchivedMove(HistoryMenuMove.UP)
                                isProjectSheet -> computeProjectMove(HistoryMenuMove.UP)
                                else -> historyMenuMove(it, filteredHistories, activeHistories, historyDisplayMode, HistoryMenuMove.UP)
                            }
                        }
                        val moveDown = liveTarget?.let {
                            when {
                                isArchivedSheet -> computeArchivedMove(HistoryMenuMove.DOWN)
                                isProjectSheet -> computeProjectMove(HistoryMenuMove.DOWN)
                                else -> historyMenuMove(it, filteredHistories, activeHistories, historyDisplayMode, HistoryMenuMove.DOWN)
                            }
                        }
                        val moveBottom = liveTarget?.let {
                            when {
                                isArchivedSheet -> computeArchivedMove(HistoryMenuMove.BOTTOM)
                                isProjectSheet -> computeProjectMove(HistoryMenuMove.BOTTOM)
                                else -> historyMenuMove(it, filteredHistories, activeHistories, historyDisplayMode, HistoryMenuMove.BOTTOM)
                            }
                        }
                        CompactHistorySortStrip(
                            enabled = enabled,
                            canMoveUp = moveUp != null,
                            canMoveDown = moveDown != null,
                            canMoveBottom = moveBottom != null,
                            onMoveUp = { if (moveUp != null) coroutineScope.launch { persistMove(moveUp) } },
                            onMoveDown = { if (moveDown != null) coroutineScope.launch { persistMove(moveDown) } },
                            onMoveBottom = { if (moveBottom != null) coroutineScope.launch { persistMove(moveBottom) } },
                        )
                    }

                    if (onReferenceChat != null) {
                        HistoryActionRow(
                            icon = Icons.Outlined.Forum,
                            label = stringResource(R.string.chat_reference_action),
                            tone = KiyoriSemanticTone.CYAN,
                            enabled = enabled,
                            onClick = {
                                runAndClose {
                                    onReferenceChat(resolvedTargetChat.id, resolvedTargetChat.title)
                                }
                            },
                        )
                    }
                    HistoryActionRow(
                        icon = Icons.Outlined.Edit, label = stringResource(R.string.edit_title),
                        tone = KiyoriSemanticTone.BLUE, enabled = enabled,
                        onClick = { runAndClose { chatToEdit = latestHistoriesById[actionTargetChat.id] } }
                    )
                    if (!isArchivedSheet) {
                        HistoryActionRow(
                            icon = if (resolvedTargetChat.pinned) Icons.Outlined.PushPin else Icons.Default.PushPin,
                            label = stringResource(if (resolvedTargetChat.pinned) R.string.unpin_chat else R.string.pin_chat),
                            tone = KiyoriSemanticTone.PURPLE, enabled = enabled,
                            onClick = { updateFlag { chatHistoryManager.updateChatPinned(it.id, !it.pinned) } }
                        )
                    }
                    HistoryActionRow(
                        icon = if (resolvedTargetChat.locked) Icons.Outlined.LockOpen else Icons.Default.Lock,
                        label = stringResource(if (resolvedTargetChat.locked) R.string.unlock_chat else R.string.lock_chat),
                        tone = KiyoriSemanticTone.ORANGE, enabled = enabled,
                        onClick = { updateFlag { chatHistoryManager.updateChatLocked(it.id, !it.locked) } }
                    )
                    HistoryActionRow(
                        icon = Icons.Outlined.Info, label = stringResource(R.string.conversation_details_title),
                        tone = KiyoriSemanticTone.PINK, enabled = enabled,
                        onClick = { runAndClose { openDetails(actionTargetChat.id) } }
                    )

                    // 归属管理区（项目 / 分组）
                    if (workspaceRepository != null && !isArchivedSheet) {
                        HorizontalDivider(
                            Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                        if (isProjectSheet) {
                            HistoryActionRow(
                                icon = Icons.Outlined.FolderCopy,
                                label = stringResource(R.string.chat_move_to_project),
                                tone = KiyoriSemanticTone.CYAN,
                                enabled = enabled,
                                onClick = {
                                    runAndClose {
                                        chatToAssignProject = latestHistoriesById[actionTargetChat.id]
                                    }
                                }
                            )
                            if (linkedProject != null) {
                                HistoryActionRow(
                                    icon = Icons.Outlined.LinkOff,
                                    label = stringResource(R.string.chat_unlink_project_action),
                                    tone = KiyoriSemanticTone.ORANGE,
                                    enabled = enabled,
                                    onClick = {
                                        updateFlag { target ->
                                            workspaceRepository.projects.unlinkChatFromProject(target.id)
                                            notifyMessage(observableResources.getString(R.string.project_chat_unlinked))
                                        }
                                    }
                                )
                            }
                        } else {
                            HistoryActionRow(
                                icon = if (linkedProject != null) Icons.Outlined.Folder else Icons.Outlined.CreateNewFolder,
                                label = if (linkedProject != null) {
                                    stringResource(R.string.history_change_project, linkedProject.projectTitle)
                                } else {
                                    stringResource(R.string.history_assign_to_project)
                                },
                                tone = if (linkedProject != null) projectToneForId(linkedProject.projectId) else KiyoriSemanticTone.CYAN,
                                enabled = enabled,
                                onClick = {
                                    runAndClose {
                                        chatToAssignProject = latestHistoriesById[actionTargetChat.id]
                                    }
                                }
                            )
                            if (linkedProject != null) {
                                HistoryActionRow(
                                    icon = Icons.Outlined.LinkOff,
                                    label = stringResource(R.string.chat_unlink_project_action),
                                    tone = KiyoriSemanticTone.ORANGE,
                                    enabled = enabled,
                                    onClick = {
                                        updateFlag { target ->
                                            workspaceRepository.projects.unlinkChatFromProject(target.id)
                                            notifyMessage(observableResources.getString(R.string.project_chat_unlinked))
                                        }
                                    }
                                )
                            }
                        }
                    }

                    if (!isArchivedSheet && (historyDisplayMode == ChatHistoryDisplayMode.BY_FOLDER || existingGroups.isNotEmpty())) {
                        HistoryActionRow(
                            icon = Icons.Outlined.DriveFileRenameOutline,
                            label = stringResource(R.string.chat_move_to_group_action),
                            tone = KiyoriSemanticTone.BLUE,
                            enabled = enabled,
                            onClick = {
                                runAndClose {
                                    chatToMoveGroup = latestHistoriesById[actionTargetChat.id]
                                }
                            }
                        )
                    }

                    // 收纳与危险区（归档 / 删除）
                    HorizontalDivider(
                        Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    if (!isArchivedSheet) {
                        HistoryActionRow(
                            icon = Icons.Outlined.Archive,
                            label = stringResource(R.string.chat_archive_action),
                            tone = KiyoriSemanticTone.ORANGE,
                            enabled = enabled,
                            onClick = {
                                updateFlag { target ->
                                    if (onArchiveChat != null) {
                                        onArchiveChat(target.id, true)
                                    } else {
                                        chatHistoryManager.updateChatArchived(target.id, true)
                                    }
                                    notifyMessage(observableResources.getString(R.string.chat_archived_toast))
                                }
                            },
                        )
                    }
                    HistoryActionRow(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(
                            if (isArchivedSheet) R.string.chat_permanent_delete_action else R.string.chat_history_delete_chat
                        ),
                        destructive = true,
                        enabled = enabled && !resolvedTargetChat.locked,
                        supportingText = if (resolvedTargetChat.locked) stringResource(R.string.chat_locked_cannot_delete) else null,
                        onClick = { runAndClose { latestHistoriesById[actionTargetChat.id]?.let(::promptDeleteChat) } }
                    )
                }
            }
        }
    }

    if (groupActionTarget != null) {
        val groupTarget = groupActionTarget!!
        var pendingGroupAction by remember(groupTarget) { mutableStateOf<(() -> Unit)?>(null) }
        val isDefaultGroup = groupTarget.groupName == DEFAULT_AI_HISTORY_GROUP
        val visibleNamesInScope = remember(flatItems, groupTarget.scope) {
            visibleGroupNamesInScope(groupTarget.scope)
        }
        val moveUpOrder = reorderNamesByMove(visibleNamesInScope, effectiveGroupOrder, groupTarget.groupName, HistoryMenuMove.UP)
        val moveDownOrder = reorderNamesByMove(visibleNamesInScope, effectiveGroupOrder, groupTarget.groupName, HistoryMenuMove.DOWN)
        val moveBottomOrder = reorderNamesByMove(visibleNamesInScope, effectiveGroupOrder, groupTarget.groupName, HistoryMenuMove.BOTTOM)
        fun applyGroupOrder(nextOrder: List<String>?) {
            if (nextOrder == null) return
            optimisticGroupOrder = nextOrder
            coroutineScope.launch {
                try {
                    apiPreferences.saveChatHistoryGroupOrder(nextOrder)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AppLogger.e("ChatHistorySelector", "Group sort failed: ${failure.javaClass.simpleName}")
                    optimisticGroupOrder = null
                }
            }
        }
        KiyoriModalBottomDrawer(
            onDismissRequest = {
                val action = pendingGroupAction
                pendingGroupAction = null
                groupActionTarget = null
                action?.invoke()
            }
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.manage_group),
                onClose = dismissDrawer,
                scrollableContent = false
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KiyoriFolderIcon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = groupTarget.groupName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (visibleNamesInScope.size > 1) {
                        CompactHistorySortStrip(
                            enabled = !moveSaving && searchQuery.isBlank(),
                            canMoveUp = moveUpOrder != null,
                            canMoveDown = moveDownOrder != null,
                            canMoveBottom = moveBottomOrder != null,
                            onMoveUp = { applyGroupOrder(moveUpOrder) },
                            onMoveDown = { applyGroupOrder(moveDownOrder) },
                            onMoveBottom = { applyGroupOrder(moveBottomOrder) },
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    if (!isDefaultGroup) {
                        HistoryActionRow(
                            icon = Icons.Outlined.DriveFileRenameOutline,
                            label = stringResource(R.string.rename_group),
                            onClick = {
                                pendingGroupAction = { groupToRename = groupTarget }
                                dismissDrawer()
                            }
                        )

                        HistoryActionRow(
                            icon = Icons.Outlined.Delete,
                            label = stringResource(R.string.delete_group),
                            destructive = true,
                            supportingText = stringResource(R.string.chat_history_delete_group_hint),
                            onClick = {
                                pendingGroupAction = { groupToDelete = groupTarget }
                                dismissDrawer()
                            }
                        )
                    } else {
                        Text(
                            text = "默认分组支持长按拖拽或按钮调整排序，不可重命名或删除。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (groupToRename != null) {
        val target = groupToRename!!
        var newGroupNameText by remember(target) { mutableStateOf(target.groupName) }
        var saving by remember(target) { mutableStateOf(false) }
        var error by remember(target) { mutableStateOf<String?>(null) }
        var discard by remember(target) { mutableStateOf(false) }
        fun closeRename() {
            if (saving) return
            if (newGroupNameText != target.groupName) discard = true else groupToRename = null
        }
        KiyoriAlertDialog(
            onDismissRequest = { closeRename() },
            title = { Text(stringResource(R.string.rename_group)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KiyoriOutlinedTextField(
                        value = newGroupNameText,
                        onValueChange = { newGroupNameText = it },
                        enabled = !saving,
                        singleLine = true,
                        label = { Text(stringResource(R.string.new_group_name)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    error?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (saving) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = newGroupNameText.isNotBlank() && !saving,
                    onClick = {
                        if (!saving) {
                            saving = true
                            error = null
                            val submitted = newGroupNameText.trim()
                            coroutineScope.launch {
                                try {
                                    if (submitted != target.groupName) {
                                        onUpdateGroupName(target, submitted)
                                        apiPreferences.renameChatHistoryGroupInOrder(target.groupName, submitted)
                                    }
                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                    if (groupToRename == target) groupToRename = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    AppLogger.e("ChatHistorySelector", "Group rename failed: ${failure.javaClass.simpleName}")
                                    error = observableResources.getString(if (failure is com.kiyori.data.repository.ChatGroupChangedException)
                                        R.string.chat_group_changed else R.string.chat_group_operation_failed)
                                } finally { saving = false }
                            }
                        }
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { closeRename() }, enabled = !saving) { Text(stringResource(R.string.cancel)) }
            }
        )
        if (discard) {
            KiyoriAlertDialog(
                onDismissRequest = { discard = false },
                title = { Text(stringResource(R.string.pkg_env_discard_title)) },
                text = { Text(stringResource(R.string.chat_group_discard)) },
                confirmButton = { TextButton(onClick = { groupToRename = null }) { Text(stringResource(R.string.pkg_env_discard)) } },
                dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    if (groupToDelete != null) {
        val target = groupToDelete!!
        var deleting by remember(target) { mutableStateOf(false) }
        var error by remember(target) { mutableStateOf<String?>(null) }
        var partial by remember(target) { mutableStateOf(false) }
        fun deleteSelectedGroup(deleteChats: Boolean) {
            if (deleting || partial) return
            deleting = true
            error = null
            coroutineScope.launch {
                try {
                    onDeleteGroup(target, deleteChats)
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (groupToDelete == target) groupToDelete = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: com.kiyori.data.repository.ChatGroupCleanupException) {
                    partial = true
                    error = observableResources.getString(R.string.chat_group_cleanup_failed)
                } catch (failure: Exception) {
                    AppLogger.e("ChatHistorySelector", "Group deletion failed: ${failure.javaClass.simpleName}")
                    error = observableResources.getString(if (failure is com.kiyori.data.repository.ChatGroupChangedException)
                        R.string.chat_group_changed else R.string.chat_group_operation_failed)
                } finally { deleting = false }
            }
        }
        // 两个删除口径都是破坏性的且各自有不同后果，用“确认/取消”两键对话框无法表达；
        // 共享抽屉把它们并列成两条可读的选项，取消仍然是默认退路。
        KiyoriModalBottomDrawer(
            onDismissRequest = { groupToDelete = null },
            confirmDismiss = { !deleting }
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.confirm_delete_group),
                onClose = dismissDrawer,
                scrollableContent = false,
                footer = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = dismissDrawer, enabled = !deleting) {
                            Text(stringResource(if (partial) R.string.close else R.string.cancel))
                        }
                    }
                }
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KiyoriFolderIcon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = target.groupName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(R.string.choose_delete_method),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )

                    if (deleting) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp)
                        )
                    }
                    error?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    HistoryActionRow(
                        icon = Icons.Outlined.Folder,
                        label = stringResource(R.string.delete_group_only),
                        supportingText = stringResource(R.string.chats_move_to_ungrouped),
                        enabled = !deleting && !partial,
                        onClick = { deleteSelectedGroup(false) }
                    )

                    HistoryActionRow(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(R.string.delete_group_and_chats),
                        supportingText = stringResource(R.string.delete_operation_irreversible),
                        destructive = true,
                        enabled = !deleting && !partial,
                        onClick = { deleteSelectedGroup(true) }
                    )
                }
            }
        }
    }

    if (chatToEdit != null) {
        val editingChat = chatToEdit!!
        var newTitle by remember(editingChat) { mutableStateOf(editingChat.title) }
        var selectedCharacterCardName by remember(editingChat) {
            mutableStateOf(editingChat.characterCardName)
        }
        var selectedCharacterGroupId by remember(editingChat) {
            mutableStateOf(editingChat.characterGroupId)
        }
        var bindingMenuExpanded by remember(editingChat) { mutableStateOf(false) }
        var savingMetadata by remember(editingChat) { mutableStateOf(false) }
        var metadataError by remember(editingChat) { mutableStateOf<String?>(null) }
        var confirmDiscardMetadata by remember(editingChat) { mutableStateOf(false) }
        fun requestCloseMetadata() {
            if (savingMetadata) return
            if (newTitle != editingChat.title ||
                selectedCharacterCardName != editingChat.characterCardName ||
                selectedCharacterGroupId != editingChat.characterGroupId
            ) confirmDiscardMetadata = true else chatToEdit = null
        }
        data class ChatBindingOption(
            val label: String,
            val characterCardName: String?,
            val characterGroupId: String?
        )
        val unboundLabel = stringResource(R.string.unbound_character_card)
        val bindingLabel = stringResource(R.string.bind_character_card)
        val bindingHint = stringResource(R.string.chat_binding_scope_hint)
        val groupPrefix = stringResource(R.string.character_group_binding_prefix)
        val bindingOptions = remember(availableCharacterCards, availableCharacterGroups, unboundLabel, groupPrefix) {
            buildList {
                add(ChatBindingOption(unboundLabel, null, null))
                availableCharacterCards.forEach { card ->
                    add(ChatBindingOption(card.name, card.name, null))
                }
                availableCharacterGroups.forEach { group ->
                    add(ChatBindingOption("$groupPrefix: ${group.name}", null, group.id))
                }
            }
        }
        val selectedBindingLabel = remember(
            selectedCharacterCardName,
            selectedCharacterGroupId,
            groupNameById,
            unboundLabel,
            groupPrefix
        ) {
            when {
                !selectedCharacterGroupId.isNullOrBlank() -> {
                    val normalizedGroupId = selectedCharacterGroupId?.trim()?.takeIf { it.isNotBlank() }
                    val groupName = normalizedGroupId?.let { groupNameById[it] }?.takeIf { it.isNotBlank() }
                    if (!groupName.isNullOrBlank()) {
                        "$groupPrefix: $groupName"
                    } else {
                        observableResources.getString(R.string.missing_character_group_id, normalizedGroupId ?: "")
                    }
                }
                !selectedCharacterCardName.isNullOrBlank() -> selectedCharacterCardName!!
                else -> unboundLabel
            }
        }
        val density = LocalDensity.current
        var bindingMenuWidth by remember { mutableStateOf(0.dp) }
        val dropdownClickSource = remember { MutableInteractionSource() }

        KiyoriAlertDialog(
                onDismissRequest = { requestCloseMetadata() },
                title = { Text(stringResource(R.string.edit_title)) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriOutlinedTextField(
                                value = newTitle,
                                onValueChange = { newTitle = it },
                                enabled = !savingMetadata,
                                singleLine = true,
                                label = { Text(stringResource(R.string.new_title)) },
                                modifier = Modifier.fillMaxWidth()
                        )
                        Box(modifier = Modifier.fillMaxWidth()) {
                            KiyoriOutlinedTextField(
                                    value = selectedBindingLabel,
                                    onValueChange = {},
                                    enabled = !savingMetadata,
                                    readOnly = true,
                                    label = { Text(bindingLabel) },
                                    trailingIcon = {
                                        Icon(
                                                imageVector = if (bindingMenuExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                                contentDescription = null
                                        )
                                    },
                                    modifier = Modifier
                                            .fillMaxWidth()
                                            .onGloballyPositioned { coordinates ->
                                                bindingMenuWidth = with(density) { coordinates.size.width.toDp() }
                                            }
                            )
                            Box(
                                    modifier = Modifier
                                            .matchParentSize()
                                            .clickable(
                                                    enabled = !savingMetadata,
                                                    interactionSource = dropdownClickSource,
                                                    indication = null
                                            ) { bindingMenuExpanded = !bindingMenuExpanded }
                            )
                            KiyoriPopupMenu(
                                    expanded = bindingMenuExpanded,
                                    onDismissRequest = { bindingMenuExpanded = false },
                                    modifier = if (bindingMenuWidth > 0.dp) Modifier.width(bindingMenuWidth) else Modifier
                            ) {
                                bindingOptions.forEach { option ->
                                    KiyoriMenuItem(
                                            text = { Text(option.label) },
                                            selected = selectedCharacterCardName == option.characterCardName &&
                                                selectedCharacterGroupId == option.characterGroupId,
                                            onClick = {
                                                selectedCharacterCardName = option.characterCardName
                                                selectedCharacterGroupId = option.characterGroupId
                                                bindingMenuExpanded = false
                                            }
                                    )
                                }
                            }
                        }
                        Text(
                                text = bindingHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        metadataError?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (savingMetadata) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {
                    Button(
                            enabled = !savingMetadata && newTitle.isNotBlank(),
                            onClick = {
                                if (!savingMetadata) {
                                    savingMetadata = true
                                    metadataError = null
                                    bindingMenuExpanded = false
                                    val titleSnapshot = newTitle
                                    val cardSnapshot = selectedCharacterCardName
                                    val groupSnapshot = selectedCharacterGroupId
                                    coroutineScope.launch {
                                        try {
                                            onEditChatMetadata(editingChat, titleSnapshot, cardSnapshot, groupSnapshot)
                                            // 不允许旧弹窗的完成回调关闭后来打开的目标。
                                            if (chatToEdit === editingChat) chatToEdit = null
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            AppLogger.e("ChatHistorySelector", "Metadata save failed: ${failure.javaClass.simpleName}")
                                            metadataError = observableResources.getString(
                                                if (failure is com.kiyori.data.repository.ChatMetadataConflictException)
                                                    R.string.chat_metadata_edit_conflict
                                                else R.string.chat_metadata_edit_failed
                                            )
                                        } finally {
                                            savingMetadata = false
                                        }
                                    }
                                }
                            }
                    ) {
                        Text(stringResource(if (savingMetadata) R.string.chat_metadata_saving else R.string.save))
                    }
                },
                dismissButton = {
                    TextButton(enabled = !savingMetadata, onClick = { requestCloseMetadata() }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
        )
        if (confirmDiscardMetadata) {
            KiyoriAlertDialog(
                onDismissRequest = { confirmDiscardMetadata = false },
                title = { Text(stringResource(R.string.pkg_env_discard_title)) },
                text = { Text(stringResource(R.string.chat_metadata_discard_message)) },
                confirmButton = {
                    TextButton(onClick = { chatToEdit = null }) {
                        Text(stringResource(R.string.pkg_env_discard))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDiscardMetadata = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }

    if (showSettingsDialog) {
        // 这里的每个选项都即时生效，原来的“取消”按钮与实际行为相反；改为“完成”并统一到
        // 共享底部抽屉，同时给显示模式补上单选语义，读屏不再把三项读成三个独立开关。
        KiyoriModalBottomDrawer(onDismissRequest = { showSettingsDialog = false }) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.chat_history_settings),
                onClose = dismissDrawer,
                scrollableContent = false,
                footer = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = dismissDrawer, shape = KiyoriUiShapes.control) {
                            Text(stringResource(R.string.done))
                        }
                    }
                }
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.chat_display_mode),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    listOf(
                        Triple(
                            ChatHistoryDisplayMode.BY_CHARACTER_CARD,
                            stringResource(R.string.history_filter_role_card),
                            stringResource(R.string.history_filter_role_card_desc)
                        ),
                        Triple(
                            ChatHistoryDisplayMode.BY_FOLDER,
                            stringResource(R.string.history_filter_folder),
                            stringResource(R.string.history_filter_folder_desc)
                        ),
                        Triple(
                            ChatHistoryDisplayMode.CURRENT_CHARACTER_ONLY,
                            stringResource(R.string.history_filter_current_card),
                            stringResource(R.string.history_filter_current_card_desc)
                        )
                    ).forEach { (mode, title, description) ->
                        val selected = historyDisplayMode == mode
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onDisplayModeChange(mode) }
                                ),
                            color = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = KiyoriUiShapes.control
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                    Text(
                                        text = description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )

                    Text(
                        text = stringResource(R.string.chat_history_switch_behavior),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HistorySettingsToggle(
                        title = stringResource(R.string.history_auto_switch_character),
                        description = stringResource(R.string.history_auto_switch_character_desc),
                        checked = autoSwitchCharacterCard,
                        onCheckedChange = onAutoSwitchCharacterCardChange
                    )

                    HistorySettingsToggle(
                        title = stringResource(R.string.history_auto_switch_chat),
                        description = stringResource(R.string.history_auto_switch_chat_desc),
                        checked = autoSwitchChatOnCharacterSelect,
                        onCheckedChange = onAutoSwitchChatOnCharacterSelectChange
                    )
                }
            }
        }
    }

    if (showNewGroupDialog) {
        var creating by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var createdButNotSelected by remember { mutableStateOf(false) }
        var discard by remember { mutableStateOf(false) }
        fun closeCreate() {
            if (creating) return
            if (!createdButNotSelected && newGroupName.isNotBlank()) discard = true
            else { newGroupName = ""; showNewGroupDialog = false }
        }
        KiyoriAlertDialog(
            onDismissRequest = { closeCreate() },
            title = { Text(stringResource(R.string.new_group)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KiyoriOutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        enabled = !creating && !createdButNotSelected,
                        singleLine = true,
                        label = { Text(stringResource(R.string.group_name)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    error?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (creating) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = !creating && (createdButNotSelected || newGroupName.isNotBlank()),
                    onClick = {
                        if (createdButNotSelected) closeCreate()
                        else if (!creating) {
                            creating = true
                            error = null
                            val submitted = newGroupName.trim()
                            val binding = newGroupBinding
                            coroutineScope.launch {
                                try {
                                    val result = onCreateGroup(submitted, binding.first, binding.second)
                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                    if (!result.selected) {
                                        notifyMessage(
                                            observableResources.getString(R.string.chat_group_created_selection_changed)
                                        )
                                    }
                                    newGroupName = ""
                                    showNewGroupDialog = false
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (partial: com.kiyori.data.repository.ChatCreationSelectionException) {
                                    createdButNotSelected = true
                                    error = observableResources.getString(R.string.chat_group_created_selection_failed)
                                } catch (failure: Exception) {
                                    AppLogger.e("ChatHistorySelector", "Group creation failed: ${failure.javaClass.simpleName}")
                                    error = observableResources.getString(R.string.chat_group_operation_failed)
                                } finally { creating = false }
                            }
                        }
                    }
                ) { Text(stringResource(if (createdButNotSelected) R.string.close else R.string.create)) }
            },
            dismissButton = {
                if (!createdButNotSelected) {
                    TextButton(onClick = { closeCreate() }, enabled = !creating) { Text(stringResource(R.string.cancel)) }
                }
            }
        )
        if (discard) {
            KiyoriAlertDialog(
                onDismissRequest = { discard = false },
                title = { Text(stringResource(R.string.pkg_env_discard_title)) },
                text = { Text(stringResource(R.string.chat_group_discard)) },
                confirmButton = { TextButton(onClick = { newGroupName = ""; showNewGroupDialog = false }) { Text(stringResource(R.string.pkg_env_discard)) } },
                dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    if (chatToAssignProject != null && workspaceRepository != null) {
        val target = chatToAssignProject!!
        val currentLink = projectLinksByChatId[target.id]
        AssignChatToProjectSheet(
            chatId = target.id,
            chatTitle = target.title,
            currentProjectId = currentLink?.projectId,
            currentChatWorkspace = target.workspace,
            repository = workspaceRepository,
            onDismiss = { chatToAssignProject = null },
            onAssigned = { projectTitle ->
                notifyMessage(observableResources.getString(R.string.history_assigned_to_project, projectTitle))
            },
            onUnlinked = {
                notifyMessage(observableResources.getString(R.string.project_chat_unlinked))
            },
        )
    }

    if (chatToMoveGroup != null) {
        val target = chatToMoveGroup!!
        val availableGroups = remember(activeHistories) {
            activeHistories.mapNotNull { it.group?.trim()?.takeIf(String::isNotEmpty) }.distinct().sorted()
        }
        var movingGroup by remember(target.id) { mutableStateOf(false) }
        KiyoriModalBottomDrawer(
            onDismissRequest = { if (!movingGroup) chatToMoveGroup = null },
            confirmDismiss = { !movingGroup },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.chat_move_to_group_action),
                onClose = dismissDrawer,
                scrollableContent = false,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp),
                ) {
                    val currentGroup = target.group?.trim()?.takeIf(String::isNotEmpty)
                    HistoryActionRow(
                        icon = Icons.Outlined.Forum,
                        label = stringResource(R.string.ungrouped),
                        tone = if (currentGroup == null) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.CYAN,
                        enabled = !movingGroup && currentGroup != null,
                        onClick = {
                            movingGroup = true
                            coroutineScope.launch {
                                try {
                                    chatHistoryManager.updateChatGroup(target.id, null)
                                    chatToMoveGroup = null
                                } finally {
                                    movingGroup = false
                                }
                            }
                        },
                    )
                    availableGroups.forEach { groupName ->
                        HistoryActionRow(
                            icon = Icons.Outlined.Folder,
                            label = groupName,
                            tone = if (currentGroup == groupName) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.PURPLE,
                            enabled = !movingGroup && currentGroup != groupName,
                            onClick = {
                                movingGroup = true
                                coroutineScope.launch {
                                    try {
                                        chatHistoryManager.updateChatGroup(target.id, groupName)
                                        chatToMoveGroup = null
                                    } finally {
                                        movingGroup = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    val totalChatCount = activeHistories.size
    val visibleChatCount = filteredHistories.size
    val isFilteringHistories = searchQuery.trim().isNotEmpty() || engineFilter != "all"
    val focusManager = LocalFocusManager.current
    var showGestureHint by rememberLocal(key = "show_swipe_hint", defaultValue = true)

    androidx.compose.runtime.CompositionLocalProvider(
        LocalChatEngineByChatId provides chatEngineByChatId,
        LocalExternalRunningChatIds provides externalRunningChatIds,
    ) {
    Column(modifier = modifier) {
        val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        val headerCircleButtonFill =
            MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDarkSurface) 0.10f else 0.06f)
        // 抽屉自身是左侧面板，右上角是“收起”，不是页面级返回；标题下给出当前可见口径，
        // 让搜索或显示模式造成的过滤结果始终可解释，而不是让用户面对一个来历不明的短列表。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text =
                        when (activeDrawerMode) {
                            HistoryDrawerMode.PROJECTS -> stringResource(R.string.history_mode_projects)
                            HistoryDrawerMode.ARCHIVED -> stringResource(R.string.history_mode_archived)
                            HistoryDrawerMode.RECENT -> stringResource(R.string.history_mode_recent)
                        },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text =
                        when {
                            activeDrawerMode == HistoryDrawerMode.PROJECTS ->
                                stringResource(R.string.history_projects_header_count, activeProjectCards.size)
                            activeDrawerMode == HistoryDrawerMode.ARCHIVED ->
                                stringResource(R.string.chat_history_total_count, archivedHistories.size)
                            isFilteringHistories ->
                                stringResource(
                                    R.string.chat_history_filtered_count,
                                    visibleChatCount,
                                    totalChatCount
                                )
                            else ->
                                stringResource(R.string.chat_history_total_count, totalChatCount)
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (activeDrawerMode == HistoryDrawerMode.RECENT) {
                val tuneInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { showSettingsDialog = true },
                    interactionSource = tuneInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .kiyoriPressScale(tuneInteraction)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(headerCircleButtonFill),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.chat_history_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (onBack != null) {
                val closeInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onBack,
                    interactionSource = closeInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .kiyoriPressScale(closeInteraction)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(headerCircleButtonFill),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.chat_history_collapse),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        HistoryDrawerModeSwitcher(
            mode = activeDrawerMode,
            projectCount = activeProjectCards.size,
            archivedCount = archivedHistories.size,
            showProjects = workspaceRepository != null,
            onModeChange = { drawerMode = it.name },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))

        // 搜索常驻。折叠式搜索会在收起时保留查询词，列表继续被一个看不见的条件过滤；
        // 常驻输入框让过滤条件始终可见，清空也只需要一次点击。
        // 高度与浏览器顶栏地址/搜索框取齐（HISTORY_SEARCH_FIELD_HEIGHT）：Material 默认输入框
        // 连同 label 槽位占 56 dp，在这条本就紧凑的抽屉头部会白白吃掉一行列表高度。
        HistorySearchField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            searching = isSearching && activeDrawerMode == HistoryDrawerMode.RECENT,
            failed = searchFailed && activeDrawerMode == HistoryDrawerMode.RECENT,
            onClear = {
                onSearchQueryChange("")
                focusManager.clearFocus()
            },
            onSearchAction = { focusManager.clearFocus() },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(6.dp))

        if (activeDrawerMode == HistoryDrawerMode.RECENT && activeHistories.isNotEmpty()) {
            val filterProfiles = remember(runtimeCountsByEngine) {
                val base = com.kiyori.capability.engines.RuntimeProfiles.primaryProfiles.toMutableList()
                val dshKey = com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS.value
                if ((runtimeCountsByEngine[dshKey] ?: 0) > 0) {
                    base += com.kiyori.capability.engines.RuntimeProfiles.DEEPSEEK_HARNESS
                }
                base
            }
            HistoryRuntimeFilterStrip(
                selectedEngineId = engineFilter,
                totalCount = totalChatCount,
                profiles = filterProfiles,
                countsByEngine = runtimeCountsByEngine,
                onSelect = { engineFilter = it },
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        if (activeDrawerMode == HistoryDrawerMode.PROJECTS && workspaceRepository != null) {
            val currentWorkspacePath = remember(chatHistories, currentId) {
                currentId?.let { id -> chatHistories.firstOrNull { it.id == id }?.workspace }
            }
            ChatHistoryProjectsPane(
                repository = workspaceRepository,
                historiesById = historiesById,
                currentChatId = currentId,
                currentChatWorkspace = currentWorkspacePath,
                currentChatBoundToProject = currentId != null && projectLinksByChatId.containsKey(currentId),
                activeStreamingChatIds = activeStreamingChatIds,
                planBadgesByChatId = planBadgesByChatId,
                nowMillis = nowMillis,
                searchQuery = searchQuery,
                moveSaving = moveSaving,
                projectOrder = projectOrder,
                pinnedProjectIds = pinnedProjectIds,
                onSaveProjectOrder = { nextOrder -> apiPreferences.saveProjectOrder(nextOrder) },
                onTogglePinProject = { projectId -> apiPreferences.toggleProjectPinned(projectId) },
                onSelectChat = onSelectChat,
                onCreateProjectChat = onCreateProjectChat ?: { throw IllegalStateException("Project chat creation unavailable") },
                onDeleteChat = onDeleteChat,
                onEditChat = { target -> chatToEdit = target },
                onPromptDeleteChat = { target -> promptDeleteChat(target) },
                onReorderChat = { move -> persistMove(move) },
                onDeleteProject = onDeleteProject ?: { id, deleteChats ->
                    workspaceRepository.projects.deleteProject(id, deleteChats)
                    true
                },
                onCloseDrawer = { onBack?.invoke() },
                onNotify = notifyMessage,
                onOpenChatActionSheet = { member, siblings ->
                    val targetHistory = latestHistoriesById[member.id]
                    if (targetHistory != null) {
                        chatItemActionOrigin = HistoryDrawerMode.PROJECTS
                        projectActionSiblings = siblings.mapNotNull { latestHistoriesById[it.id] }
                        chatItemActionTarget = targetHistory
                    }
                },
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        if (activeDrawerMode == HistoryDrawerMode.ARCHIVED) {
            ChatHistoryArchivedPane(
                archivedHistories = archivedHistories,
                currentChatId = currentId,
                activeStreamingChatIds = activeStreamingChatIds,
                projectLinksByChatId = projectLinksByChatId,
                planBadgesByChatId = planBadgesByChatId,
                nowMillis = nowMillis,
                searchQuery = searchQuery,
                moveSaving = moveSaving,
                onSelectChat = { id -> selectChat(id) },
                onRestoreChat = { target ->
                    coroutineScope.launch {
                        runCatching {
                            if (onArchiveChat != null) {
                                onArchiveChat(target.id, false)
                            } else {
                                chatHistoryManager.updateChatArchived(target.id, false)
                            }
                            notifyMessage(observableResources.getString(R.string.chat_unarchived_toast))
                        }
                    }
                },
                onEditChat = { target -> chatToEdit = target },
                onPromptDeleteChat = { target -> promptDeleteChat(target) },
                onReorderChat = { move -> persistMove(move) },
                onOpenChatActions = { target ->
                    chatItemActionOrigin = HistoryDrawerMode.ARCHIVED
                    projectActionSiblings = emptyList()
                    chatItemActionTarget = target
                },
                onClearArchived = onClearArchivedChats ?: {
                    val locked = archivedHistories.count { it.locked }
                    var deleted = 0
                    for (chat in archivedHistories) {
                        if (!chat.locked && onDeleteChat(chat.id)) {
                            deleted++
                        }
                    }
                    deleted to locked
                },
                onNotify = notifyMessage,
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    val (characterCardName, characterGroupId) = resolveBindingForCreate(
                        historyDisplayMode = historyDisplayMode,
                        activePrompt = activePrompt,
                        activeCharacterCardName = activeCharacterCardName
                    )
                    onNewChat(characterCardName, characterGroupId)
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.new_chat),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalIconButton(
                onClick = {
                    if (historyDisplayMode != ChatHistoryDisplayMode.BY_FOLDER &&
                        activePrompt is ActivePrompt.CharacterCard && activeCharacterCardName == null
                    ) {
                        notifyMessage(observableResources.getString(R.string.chat_group_binding_loading))
                    } else {
                        newGroupBinding = resolveBindingForCreate(
                            historyDisplayMode,
                            activePrompt,
                            activeCharacterCardName
                        )
                        showNewGroupDialog = true
                    }
                },
                modifier = Modifier.size(48.dp),
                shape = KiyoriUiShapes.control
            ) {
                KiyoriFolderIcon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = stringResource(R.string.new_group),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (moveSaving || selectingChat) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (detailsError) {
            HistoryInlineBanner(
                message = stringResource(R.string.chat_history_details_failed),
                onDismiss = { detailsError = false }
            )
        }

        if (selectionError) {
            HistoryInlineBanner(
                message = stringResource(R.string.chat_selection_failed),
                onDismiss = { selectionError = false }
            )
        }

        moveError?.let { error ->
            HistoryInlineBanner(
                message = error,
                onDismiss = { moveError = null }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (showGestureHint && chatHistories.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.chat_history_gesture_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { showGestureHint = false },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.chat_history_hint_dismiss),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // 列表左右留白一致；快滚控件自身约束在右边距内，不再挤压条目。
            LazyColumn(
                state = actualLazyListState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(
                    items = displayedItems,
                    key = {
                        when (it) {
                            is HistoryListItem.CharacterHeader -> it.key
                            is HistoryListItem.Header -> it.key
                            is HistoryListItem.Item -> it.history.id
                        }
                    },
                    contentType = {
                        when (it) {
                            is HistoryListItem.CharacterHeader -> "character_header"
                            is HistoryListItem.Header -> "group_header"
                            is HistoryListItem.Item -> "chat_row"
                        }
                    },
                ) { item ->
                    when (item) {
                        is HistoryListItem.CharacterHeader -> {
                        val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
                        val groupId = item.characterGroupId?.trim()?.takeIf { it.isNotBlank() }
                        val groupAvatarUri by remember(groupId) {
                            groupId?.let { userPreferencesManager.getAiAvatarForCharacterGroupFlow(it) }
                                ?: flowOf(null)
                        }.collectAsState(initial = null)
                        val groupFallbackMemberCardId = remember(groupId, availableCharacterGroups) {
                            val group = if (groupId.isNullOrBlank()) null else {
                                availableCharacterGroups.firstOrNull { it.id == groupId }
                            }
                            val sortedMembers = group?.members?.sortedBy { it.orderIndex }.orEmpty()
                            sortedMembers.firstOrNull()?.characterCardId
                        }
                        val groupFallbackMemberAvatarUri by remember(groupFallbackMemberCardId) {
                            groupFallbackMemberCardId?.let {
                                userPreferencesManager.getAiAvatarForCharacterCardFlow(it)
                            } ?: flowOf(null)
                        }.collectAsState(initial = null)
                        val characterCardId = remember(item.characterCardName, availableCharacterCards) {
                            val cardName = item.characterCardName?.takeIf { it.isNotBlank() } ?: return@remember null
                            availableCharacterCards.firstOrNull { it.name == cardName }?.id
                        }
                        val characterCardAvatarUri by remember(characterCardId) {
                            characterCardId?.let { userPreferencesManager.getAiAvatarForCharacterCardFlow(it) }
                                ?: flowOf(null)
                        }.collectAsState(initial = null)
                        val avatarUri =
                            if (!groupId.isNullOrBlank()) {
                                groupAvatarUri ?: groupFallbackMemberAvatarUri
                            } else {
                                characterCardAvatarUri
                            }

                        val isExpanded = isHistorySectionExpanded(item.key, collapsedCharacters, searchQuery)
                        val stateDescription = if (isExpanded) {
                            stringResource(R.string.expanded)
                        } else {
                            stringResource(R.string.collapsed)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 4.dp)
                                .clip(KiyoriUiShapes.control)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "${item.name}, $stateDescription"
                                    role = Role.Button
                                }
                                .clickable(enabled = searchQuery.isBlank()) {
                                    collapsedCharacters =
                                        if (collapsedCharacters.contains(item.key)) {
                                            collapsedCharacters - item.key
                                        } else {
                                            collapsedCharacters + item.key
                                        }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (avatarUri != null) Color.Transparent
                                        else MaterialTheme.colorScheme.primaryContainer
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (avatarUri != null) {
                                    Image(
                                        painter = rememberAsyncImagePainter(model = Uri.parse(avatarUri)),
                                        contentDescription = null,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clearAndSetSemantics {},
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (!groupId.isNullOrBlank()) Icons.Default.Groups else Icons.Default.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clearAndSetSemantics {}
                                    )
                                }
                            }
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .clearAndSetSemantics {}
                            )
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clearAndSetSemantics {}
                            )
                        }
                    }
                    is HistoryListItem.Header -> {
                        val isExpanded = draggingGroupKey == null && isHistorySectionExpanded(item.key, collapsedGroups, searchQuery)
                        val stateDescription = if (isExpanded) {
                            stringResource(R.string.expanded)
                        } else {
                            stringResource(R.string.collapsed)
                        }
                        val manageable = !item.empty && item.groupValue != null &&
                            item.groupValue != DEFAULT_AI_HISTORY_GROUP && item.scope != null
                        val visibleGroupsCount = remember(flatItems, item.scope) {
                            visibleGroupNamesInScope(item.scope).size
                        }
                        val canDragGroup = !moveSaving && !selectingChat && searchQuery.isBlank() && visibleGroupsCount > 1
                        val showGroupMenu = item.scope != null && (manageable || visibleGroupsCount > 1)

                        ReorderableItem(
                            reorderableState,
                            key = item.key,
                            animateItemModifier = Modifier.animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                            ),
                        ) { isGroupDragging ->
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (historyDisplayMode == ChatHistoryDisplayMode.BY_CHARACTER_CARD) {
                                        HistoryBranchRail(railHeight = 36.dp)
                                    }
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        color = if (isGroupDragging) {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        shape = KiyoriUiShapes.control,
                                        tonalElevation = 0.dp,
                                        shadowElevation = if (isGroupDragging) 6.dp else 0.dp,
                                        border = if (isGroupDragging) {
                                            BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            null
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .longPressDraggableHandle(
                                                    enabled = canDragGroup,
                                                    onDragStarted = {
                                                        val allHeaderKeys = flatItems
                                                            .filterIsInstance<HistoryListItem.Header>()
                                                            .map { it.key }
                                                            .toSet()
                                                        collapsedBeforeGroupDrag = collapsedGroups
                                                        collapsedGroups = collapsedGroups + allHeaderKeys
                                                        draggingGroupKey = item.key
                                                        draggingItems = flatItems.filterNot { it is HistoryListItem.Item }
                                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                    onDragStopped = {
                                                        commitGroupDrag()
                                                    },
                                                ),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .semantics(mergeDescendants = true) {
                                                        contentDescription = "${item.name}, $stateDescription"
                                                        role = Role.Button
                                                    }
                                                    .clickable(
                                                        enabled = searchQuery.isBlank() && draggingGroupKey == null,
                                                        onClick = {
                                                            collapsedGroups = if (collapsedGroups.contains(item.key)) {
                                                                collapsedGroups - item.key
                                                            } else {
                                                                collapsedGroups + item.key
                                                            }
                                                        },
                                                    )
                                                    .heightIn(min = 48.dp)
                                                    .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                KiyoriFolderIcon(
                                                    imageVector = Icons.Outlined.Folder,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .clearAndSetSemantics {}
                                                )
                                                Text(
                                                    text = item.name,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clearAndSetSemantics {}
                                                )
                                                Icon(
                                                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .clearAndSetSemantics {}
                                                )
                                            }
                                            if (showGroupMenu) {
                                                val menuScope = item.scope
                                                IconButton(
                                                    onClick = {
                                                        if (menuScope != null) {
                                                            groupActionTarget = ChatGroupTarget(
                                                                groupName = item.name,
                                                                scope = menuScope
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.MoreVert,
                                                        contentDescription = stringResource(R.string.manage_group),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            } else {
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                        }
                                    }
                                }
                                if (item.empty && isExpanded) Text(
                                    text = if (item.groupValue == DEFAULT_AI_HISTORY_GROUP) {
                                        stringResource(R.string.chat_history_empty_title)
                                    } else {
                                        "暂无搜题记录。使用搜题悬浮球截图并确认解题后，对话保存在此分组。"
                                    },
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    is HistoryListItem.Item -> {
                        ReorderableItem(
                            reorderableState,
                            key = item.history.id,
                            // 保留位置动画：拖拽时相邻项需要跟着让位才有连续感；
                            // 淡入淡出关闭，否则重排会被误读成条目增删。
                            animateItemModifier = Modifier.animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null
                            )
                        ) { isDragging ->
                            val isSelected = item.history.id == currentId
                            val isStreaming = activeStreamingChatIds.contains(item.history.id)
                            val parentChat = historiesById[item.history.parentChatId]
                            val relativeTime = historyRelativeTimeLabel(item.history.updatedAt, nowMillis)
                            val groupName = chatHistoryDisplayGroup(item.history.group)
                            val rowDescription = listOfNotNull(
                                item.history.title,
                                relativeTime,
                                groupName,
                                if (isSelected) stringResource(R.string.chat_history_current_chat) else null,
                                if (item.history.pinned) stringResource(R.string.chat_history_pinned_state) else null,
                                if (item.history.locked) stringResource(R.string.chat_history_locked_state) else null,
                                if (isStreaming) stringResource(R.string.chat_history_streaming_state) else null
                            ).joinToString(separator = ", ")
                            val dragEnabled = !moveSaving && !selectingChat && searchQuery.isBlank()

                            // Room 真实删除后由列表更新移除条目；不提前隐藏尚未删除的聊天。
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (historyDisplayMode == ChatHistoryDisplayMode.BY_CHARACTER_CARD) {
                                    HistoryBranchRail(railHeight = 52.dp)
                                }
                                UnifiedHistoryChatRow(
                                    chatId = item.history.id,
                                    title = item.history.title,
                                    subtitle = if (parentChat != null) "$relativeTime · ${parentChat.title}" else relativeTime,
                                    isSelected = isSelected,
                                    isDragging = isDragging,
                                    isStreaming = isStreaming,
                                    pinned = item.history.pinned,
                                    locked = item.history.locked,
                                    hasParentBranch = parentChat != null,
                                    workspace = item.history.workspace,
                                    workspaceEnv = item.history.workspaceEnv,
                                    linkedProject = projectLinksByChatId[item.history.id],
                                    planBadge = planBadgesByChatId[item.history.id],
                                    enabled = !moveSaving && !selectingChat,
                                    dragEnabled = dragEnabled,
                                    rowDescription = rowDescription,
                                    dragHandleModifier = Modifier.draggableHandle(
                                        enabled = dragEnabled,
                                        onDragStarted = {
                                            dragActive = true
                                            dragOrigin = item.history
                                            moveError = null
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragStopped = {
                                            dragActive = false
                                            commitDrag()
                                        }
                                    ),
                                    onClick = { selectChat(item.history.id) },
                                    onLongClick = {
                                        chatItemActionOrigin = HistoryDrawerMode.RECENT
                                        projectActionSiblings = emptyList()
                                        chatItemActionTarget = item.history
                                    },
                                    onEditSwipe = { chatToEdit = item.history },
                                    onDeleteSwipe = { promptDeleteChat(item.history) },
                                    onMoreClick = {
                                        chatItemActionOrigin = HistoryDrawerMode.RECENT
                                        projectActionSiblings = emptyList()
                                        chatItemActionTarget = item.history
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
                if (filteredHistories.isEmpty()) {
                    item(key = "history-placeholder-state") {
                        when {
                            isSearching ->
                                HistoryStatusPlaceholder(
                                    title = stringResource(R.string.chat_history_searching),
                                    description = stringResource(R.string.chat_history_searching_desc),
                                    showProgress = true
                                )
                            isFilteringHistories ->
                                HistoryStatusPlaceholder(
                                    icon = Icons.Outlined.SearchOff,
                                    title = stringResource(R.string.chat_history_no_result),
                                    description = stringResource(R.string.no_matching_chats_adjust_filter),
                                    actionLabel = stringResource(R.string.clear_search),
                                    onAction = {
                                        onSearchQueryChange("")
                                        engineFilter = "all"
                                        focusManager.clearFocus()
                                    }
                                )
                            else ->
                                HistoryStatusPlaceholder(
                                    icon = Icons.Outlined.Forum,
                                    title = stringResource(R.string.chat_history_empty_title),
                                    description = stringResource(R.string.chat_history_empty_hint),
                                    actionLabel = stringResource(R.string.new_chat),
                                    onAction = {
                                        val (cardName, groupId) = resolveBindingForCreate(
                                            historyDisplayMode = historyDisplayMode,
                                            activePrompt = activePrompt,
                                            activeCharacterCardName = activeCharacterCardName
                                        )
                                        onNewChat(cardName, groupId)
                                    }
                                )
                        }
                    }
                }
            }

            HistoryQuickScroller(
                listState = actualLazyListState,
                itemCount = displayedItems.size,
                onInteractionChange = onQuickScrollInteractionChange,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(vertical = 12.dp)
            )

            if (onShowToast == null) {
                SnackbarHost(
                    hostState = snackbarFeedback.hostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
    }
    }
}
