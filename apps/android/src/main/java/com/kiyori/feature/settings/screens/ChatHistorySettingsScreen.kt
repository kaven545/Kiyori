package com.kiyori.feature.settings.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterCardChatStats
import com.ai.assistance.operit.data.model.CharacterGroupCard
import com.ai.assistance.operit.data.model.CharacterGroupChatStats
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.MemorySpace
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.data.repository.UnboundWorkspaceDeletionResult
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.settings.components.AssistantInlineBanner
import com.kiyori.feature.settings.components.AssistantNoMatches
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.feature.settings.components.CharacterCardAssignDialog
import com.kiyori.feature.settings.components.CharacterGroupAssignDialog
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.storage.ManagedWorkspaceRoots
import com.kiyori.runtime.api.chat.library.ChatMemoryRebuildManager
import com.kiyori.runtime.api.chat.library.ChatMemoryWindowPlanner
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.io.File
import java.util.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 无绑定工作区信息
 */
data class UnboundWorkspaceInfo(
    val name: String,
    val fullPath: String,
    val location: String // "内部存储" 或 "外部存储"
)

private enum class ChatHistorySettingsTab(
    val titleRes: Int,
    val icon: ImageVector,
) {
    OVERVIEW(R.string.chathistory_tab_overview, Icons.Outlined.Dashboard),
    BATCH(R.string.chathistory_tab_batch, Icons.AutoMirrored.Filled.PlaylistAddCheck),
    WORKSPACES(R.string.chathistory_tab_workspaces, Icons.Outlined.FolderOff),
}

@Composable
private fun ChatHistorySettingsTabBar(
    selectedTab: ChatHistorySettingsTab,
    unboundWorkspaceCount: Int,
    onSelectTab: (ChatHistorySettingsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = ChatHistorySettingsTab.entries.map { tab ->
        val baseLabel = stringResource(tab.titleRes)
        if (tab == ChatHistorySettingsTab.WORKSPACES && unboundWorkspaceCount > 0) {
            "$baseLabel ($unboundWorkspaceCount)"
        } else {
            baseLabel
        }
    }
    AssistantSections(
        titles = labels,
        selected = selectedTab.ordinal,
        onSelect = { onSelectTab(ChatHistorySettingsTab.entries[it]) },
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
fun ChatHistorySettingsScreen(onBackPressed: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()

    val chatHistoryManager = remember { ChatHistoryManager.getInstance(context) }
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember { CharacterGroupCardManager.getInstance(context) }
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val memoryRebuildManager = remember { ChatMemoryRebuildManager.getInstance(context) }
    val memoryRebuildProgress by memoryRebuildManager.progress.collectAsState()
    val activeProfileId by userPreferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")

    val characterCardStatsState by chatHistoryManager.characterCardStatsFlow
        .collectAsState(initial = null as List<CharacterCardChatStats>?)
    val characterCardStats = characterCardStatsState ?: emptyList()
    val isCharacterCardStatsLoading = characterCardStatsState == null

    val characterGroupStatsState by chatHistoryManager.characterGroupStatsFlow
        .collectAsState(initial = null as List<CharacterGroupChatStats>?)
    val characterGroupStats = characterGroupStatsState ?: emptyList()
    val isCharacterGroupStatsLoading = characterGroupStatsState == null

    var availableCharacterCards by remember { mutableStateOf<List<CharacterCard>>(emptyList()) }
    var characterCardsLoading by remember { mutableStateOf(true) }
    var availableCharacterGroups by remember { mutableStateOf<List<CharacterGroupCard>>(emptyList()) }
    var characterGroupsLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        characterCardManager.characterCardListFlow.collectLatest { ids ->
            val cards = ids.mapNotNull { id ->
                runCatching { characterCardManager.getCharacterCard(id) }.getOrNull()
            }
            availableCharacterCards = cards
            if (characterCardsLoading) {
                characterCardsLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        characterGroupCardManager.allCharacterGroupCardsFlow.collectLatest { groups ->
            availableCharacterGroups = groups
            if (characterGroupsLoading) {
                characterGroupsLoading = false
            }
        }
    }

    var allHistories by remember { mutableStateOf<List<ChatHistory>>(emptyList()) }
    var primaryHistories by remember { mutableStateOf<List<ChatHistory>>(emptyList()) }
    var subagentChatCount by remember { mutableIntStateOf(0) }
    var totalChatCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        chatHistoryManager.chatHistoriesFlow.collect { histories ->
            allHistories = histories
            val partitioned = partitionPrimaryAndSubagentChats(histories)
            primaryHistories = partitioned.primaryChats
            subagentChatCount = partitioned.subagentCount
            totalChatCount = partitioned.primaryChats.size
        }
    }

    // 获取无绑定的工作区文件夹（覆盖含子会话在内的全部工作区绑定，防止误判受保护子会话目录）
    var unboundWorkspaces by remember { mutableStateOf<List<UnboundWorkspaceInfo>>(emptyList()) }
    LaunchedEffect(allHistories) {
        try {
            val internalStorageLabel = localizedResources.getString(R.string.chathistory_internal_storage)
            val externalStorageLabel = localizedResources.getString(R.string.chathistory_external_storage)
            val result = withContext(Dispatchers.IO) {
                val boundPaths = partitionPrimaryAndSubagentChats(allHistories).allBoundWorkspaceCanonicalPaths
                val internalRoot = runCatching { File(context.filesDir, "workspace").canonicalFile }
                    .getOrNull()
                ManagedWorkspaceRoots.resolve(context).flatMap { root ->
                    if (!root.isDirectory) return@flatMap emptyList()
                    val label = if (root == internalRoot) internalStorageLabel else externalStorageLabel
                    root.listFiles { file -> file.isDirectory }.orEmpty().mapNotNull { dir ->
                        val canonical = runCatching { dir.canonicalFile }.getOrNull()
                        if (canonical == null || canonical.path in boundPaths) return@mapNotNull null
                        UnboundWorkspaceInfo(
                            name = canonical.name,
                            fullPath = canonical.absolutePath,
                            location = label,
                        )
                    }
                }.distinctBy { it.fullPath }
            }

            unboundWorkspaces = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e("ChatHistorySettings", "获取无绑定工作区失败", e)
            unboundWorkspaces = emptyList()
        }
    }

    val profileIds by userPreferencesManager.memorySpaceListFlow.collectAsState(initial = listOf("default"))
    var allProfiles by remember { mutableStateOf<List<MemorySpace>>(emptyList()) }
    
    LaunchedEffect(profileIds) {
        val profiles = profileIds.mapNotNull { profileId ->
            try {
                userPreferencesManager.getMemorySpaceFlow(profileId).first()
            } catch (_: Exception) {
                null
            }
        }
        allProfiles = profiles
    }
    
    val activeProfileName =
        allProfiles.find { it.id == activeProfileId }?.name ?: localizedResources.getString(R.string.default_profile_name)

    var showAssignCharacterDialog by remember { mutableStateOf(false) }
    var pendingAssignStat by remember { mutableStateOf<CharacterCardChatStats?>(null) }
    var selectedCharacterCardId by remember { mutableStateOf<String?>(null) }
    var assignInProgress by remember { mutableStateOf(false) }
    var assignError by remember { mutableStateOf<String?>(null) }
    var pendingMissingStat by remember { mutableStateOf<CharacterCardChatStats?>(null) }
    var showMissingActionDialog by remember { mutableStateOf(false) }
    var showDeleteMissingDialog by remember { mutableStateOf(false) }
    var deleteMissingInProgress by remember { mutableStateOf(false) }
    var deleteMissingError by remember { mutableStateOf<String?>(null) }

    var showAssignGroupDialog by remember { mutableStateOf(false) }
    var pendingAssignGroupStat by remember { mutableStateOf<CharacterGroupChatStats?>(null) }
    var pendingMissingGroupStat by remember { mutableStateOf<CharacterGroupChatStats?>(null) }
    var showMissingGroupActionDialog by remember { mutableStateOf(false) }
    var clearGroupInProgress by remember { mutableStateOf(false) }
    var clearGroupError by remember { mutableStateOf<String?>(null) }

    val isScreenLoading =
        isCharacterCardStatsLoading ||
            characterCardsLoading ||
            isCharacterGroupStatsLoading ||
            characterGroupsLoading
    var selectedTab by rememberSaveable { mutableStateOf(ChatHistorySettingsTab.OVERVIEW) }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_chat_history_settings),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            Column(modifier = Modifier.fillMaxSize()) {
                ChatHistorySettingsTabBar(
                    selectedTab = selectedTab,
                    unboundWorkspaceCount = unboundWorkspaces.size,
                    onSelectTab = { selectedTab = it },
                )

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (selectedTab) {
                        ChatHistorySettingsTab.OVERVIEW -> {
                            item {
                                val knownNames = remember(availableCharacterCards) {
                                    availableCharacterCards.mapTo(hashSetOf()) { it.name }
                                }
                                val knownGroupIds = remember(availableCharacterGroups) {
                                    availableCharacterGroups.mapTo(hashSetOf()) { it.id }
                                }
                                val attentionCount = remember(primaryHistories, knownNames, knownGroupIds) {
                                    primaryHistories.count {
                                        isChatUnboundCharacter(it) ||
                                            isChatMissingCharacterBinding(it, knownNames, knownGroupIds)
                                    }
                                }
                                ChatManagementOverviewCard(
                                    totalChatCount = totalChatCount,
                                    attentionCount = attentionCount,
                                    unboundWorkspaceCount = unboundWorkspaces.size,
                                    subagentChatCount = subagentChatCount,
                                    activeProfileName = activeProfileName,
                                )
                            }
                            item {
                                CharacterCardStatsCard(
                                    stats = characterCardStats,
                                    characterCards = availableCharacterCards,
                                    isLoading = isCharacterCardStatsLoading || characterCardsLoading,
                                    onAssignMissing = { stat ->
                                        pendingMissingStat = stat
                                        showMissingActionDialog = true
                                    },
                                )
                            }
                            item {
                                CharacterGroupStatsCard(
                                    stats = characterGroupStats,
                                    characterGroups = availableCharacterGroups,
                                    isLoading = isCharacterGroupStatsLoading || characterGroupsLoading,
                                    onAssignMissing = { stat ->
                                        pendingMissingGroupStat = stat
                                        clearGroupError = null
                                        showMissingGroupActionDialog = true
                                    },
                                )
                            }
                        }

                        ChatHistorySettingsTab.BATCH -> {
                            item {
                                ChatHistoryBatchSelectorCard(
                                    chatHistories = primaryHistories,
                                    subagentChatCount = subagentChatCount,
                                    characterCards = availableCharacterCards,
                                    characterGroups = availableCharacterGroups,
                                    memoryRebuildManager = memoryRebuildManager,
                                    memoryRebuildProgress = memoryRebuildProgress,
                                    onFeedback = feedback::show,
                                    onApply = { selectedIds, targetCharacterName, targetCharacterGroupId, targetGroupName, shouldUnbindCharacterCard, shouldUnbindCharacterGroup ->
                                        if (selectedIds.isEmpty()) {
                                            feedback.show(localizedResources.getString(R.string.please_select_chats_first))
                                            return@ChatHistoryBatchSelectorCard false
                                        }
                                        try {
                                            val messageParts = mutableListOf<String>()
                                            val shouldUpdateCharacterGroup =
                                                shouldUnbindCharacterGroup || targetCharacterGroupId != null
                                            val shouldUpdateCharacterCard =
                                                !shouldUpdateCharacterGroup &&
                                                    (shouldUnbindCharacterCard || targetCharacterName != null)

                                            if (shouldUpdateCharacterCard) {
                                                chatHistoryManager.assignCharacterCardToChats(
                                                    chatIds = selectedIds,
                                                    targetCharacterCardName = targetCharacterName,
                                                )
                                                messageParts.add(
                                                    if (targetCharacterName.isNullOrBlank()) {
                                                        localizedResources.getString(
                                                            R.string.removed_character_card_binding,
                                                            selectedIds.size,
                                                        )
                                                    } else {
                                                        localizedResources.getString(
                                                            R.string.assigned_chats_to_character_card,
                                                            selectedIds.size,
                                                            targetCharacterName,
                                                        )
                                                    },
                                                )
                                            }

                                            if (shouldUpdateCharacterGroup) {
                                                if (shouldUnbindCharacterGroup) {
                                                    chatHistoryManager.clearCharacterGroupBindingForChats(selectedIds)
                                                    messageParts.add(
                                                        localizedResources.getString(
                                                            R.string.removed_character_group_binding,
                                                            selectedIds.size,
                                                        ),
                                                    )
                                                } else if (!targetCharacterGroupId.isNullOrBlank()) {
                                                    chatHistoryManager.assignCharacterGroupToChats(
                                                        chatIds = selectedIds,
                                                        targetCharacterGroupId = targetCharacterGroupId,
                                                    )
                                                    val targetCharacterGroupName =
                                                        availableCharacterGroups.firstOrNull { it.id == targetCharacterGroupId }?.name
                                                    messageParts.add(
                                                        localizedResources.getString(
                                                            R.string.assigned_chats_to_character_group,
                                                            selectedIds.size,
                                                            targetCharacterGroupName ?: targetCharacterGroupId,
                                                        ),
                                                    )
                                                }
                                            }

                                            if (targetGroupName != null) {
                                                chatHistoryManager.assignGroupToChats(
                                                    chatIds = selectedIds,
                                                    groupName = targetGroupName,
                                                )
                                                messageParts.add(
                                                    localizedResources.getString(
                                                        R.string.assigned_chats_to_group,
                                                        selectedIds.size,
                                                        targetGroupName,
                                                    ),
                                                )
                                            }

                                            val message = messageParts.joinToString("；")
                                            feedback.show(message)
                                            true
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (e: Exception) {
                                            feedback.show(
                                                localizedResources.getString(
                                                    R.string.batch_update_failed,
                                                    e.localizedMessage ?: e.toString(),
                                                ),
                                            )
                                            false
                                        }
                                    },
                                )
                            }
                        }

                        ChatHistorySettingsTab.WORKSPACES -> {
                            item {
                                UnboundWorkspaceCard(
                                    unboundWorkspaces = unboundWorkspaces,
                                    onDelete = { selectedWorkspacePaths ->
                                        val result = chatHistoryManager.deleteUnboundWorkspaces(selectedWorkspacePaths)
                                        unboundWorkspaces =
                                            unboundWorkspaces.filter { it.fullPath !in result.deletedPaths }
                                        if (result.deletedPaths.isNotEmpty()) {
                                            feedback.show(
                                                localizedResources.getString(
                                                    R.string.deleted_unbound_workspaces,
                                                    result.deletedPaths.size,
                                                ),
                                            )
                                        }
                                        result
                                    },
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            }

        AnimatedVisibility(
            visible = isScreenLoading,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
        modifier = Modifier
            .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = localizedResources.getString(R.string.loading_data_please_wait),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
    }

    if (showMissingActionDialog && pendingMissingStat != null) {
        val stat = pendingMissingStat!!
        val displayName = stat.characterCardName ?: localizedResources.getString(R.string.unbound_character_card)
        KiyoriAlertDialog(
            onDismissRequest = {
                showMissingActionDialog = false
                pendingMissingStat = null
            },
            title = {
                Text(text = localizedResources.getString(R.string.missing_card_entry_action_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = localizedResources.getString(
                            R.string.missing_card_entry_action_message,
                            displayName,
                            stat.chatCount
                        )
                    )
                    if (availableCharacterCards.isEmpty()) {
                        Text(
                            text = localizedResources.getString(R.string.no_available_character_cards_toast),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingAssignStat = stat
                        assignError = null
                        selectedCharacterCardId = availableCharacterCards.firstOrNull()?.id
                        showMissingActionDialog = false
                        pendingMissingStat = null
                        showAssignCharacterDialog = true
                    },
                    enabled = availableCharacterCards.isNotEmpty()
                ) {
                    Text(localizedResources.getString(R.string.action_assign_to_card))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showMissingActionDialog = false
                        deleteMissingError = null
                        showDeleteMissingDialog = true
                    }
                ) {
                    Text(
                        text = localizedResources.getString(R.string.action_delete_residual_chats),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }

    if (showMissingGroupActionDialog && pendingMissingGroupStat != null) {
        val stat = pendingMissingGroupStat!!
        val missingGroupId = stat.characterGroupId
        val displayName = missingGroupId?.let { groupId ->
            availableCharacterGroups.firstOrNull { it.id == groupId }?.name
        } ?: if (missingGroupId.isNullOrBlank()) {
            localizedResources.getString(R.string.unbound_character_group)
        } else {
            localizedResources.getString(R.string.missing_character_group_id, missingGroupId)
        }
        KiyoriAlertDialog(
            onDismissRequest = {
                if (!clearGroupInProgress) {
                    showMissingGroupActionDialog = false
                    pendingMissingGroupStat = null
                }
            },
            title = {
                Text(text = localizedResources.getString(R.string.missing_group_entry_action_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = localizedResources.getString(
                            R.string.missing_group_entry_action_message,
                            displayName,
                            stat.chatCount
                        )
                    )
                    clearGroupError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (availableCharacterGroups.isEmpty()) {
                        Text(
                            text = localizedResources.getString(R.string.no_available_character_groups_toast),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingAssignGroupStat = stat
                        showMissingGroupActionDialog = false
                        pendingMissingGroupStat = null
                        showAssignGroupDialog = true
                    },
                    enabled = !clearGroupInProgress && availableCharacterGroups.isNotEmpty() && !missingGroupId.isNullOrBlank()
                ) {
                    Text(localizedResources.getString(R.string.action_assign_to_group))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!clearGroupInProgress && !missingGroupId.isNullOrBlank()) {
                            clearGroupInProgress = true
                            clearGroupError = null
                            scope.launch {
                                try {
                                    val count = chatHistoryManager.clearCharacterGroupBinding(missingGroupId)
                                    feedback.show(localizedResources.getString(R.string.removed_character_group_binding, count))
                                    showMissingGroupActionDialog = false
                                    pendingMissingGroupStat = null
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (e: Exception) {
                                    clearGroupError = localizedResources.getString(R.string.delete_failed, e.localizedMessage ?: e.toString())
                                } finally { clearGroupInProgress = false }
                            }
                        }
                    },
                    enabled = !clearGroupInProgress,
                ) {
                    Text(
                        text = localizedResources.getString(R.string.remove_character_group_binding),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }

    if (showDeleteMissingDialog && pendingMissingStat != null) {
        val stat = pendingMissingStat!!
        val displayName = stat.characterCardName ?: localizedResources.getString(R.string.unbound_character_card)
        KiyoriAlertDialog(
            onDismissRequest = {
                if (!deleteMissingInProgress) {
                    showDeleteMissingDialog = false
                    pendingMissingStat = null
                }
            },
            title = {
                Text(text = localizedResources.getString(R.string.confirm_delete))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(localizedResources.getString(R.string.delete_residual_chats_confirmation, displayName, stat.chatCount))
                    deleteMissingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (deleteMissingInProgress) {
                            return@TextButton
                        }
                        deleteMissingInProgress = true
                        deleteMissingError = null
                        scope.launch {
                            try {
                                val deletedCount = chatHistoryManager.deleteChatsByCharacterCardBinding(stat.characterCardName)
                                val skippedCount = (stat.chatCount - deletedCount).coerceAtLeast(0)
                                val toastText = if (skippedCount > 0) {
                                    localizedResources.getString(
                                        R.string.deleted_residual_chats_with_skipped_locked,
                                        deletedCount,
                                        skippedCount
                                    )
                                } else {
                                    localizedResources.getString(R.string.deleted_residual_chats_count, deletedCount)
                                }
                                feedback.show(toastText)
                                showDeleteMissingDialog = false
                                pendingMissingStat = null
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (e: Exception) {
                                deleteMissingError = localizedResources.getString(R.string.delete_failed, e.localizedMessage ?: e.toString())
                            } finally {
                                deleteMissingInProgress = false
                            }
                        }
                    },
                    enabled = !deleteMissingInProgress, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) {
                    if (deleteMissingInProgress) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(localizedResources.getString(R.string.delete_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!deleteMissingInProgress) {
                            showDeleteMissingDialog = false
                            pendingMissingStat = null
                        }
                    },
                    enabled = !deleteMissingInProgress
                ) {
                    Text(localizedResources.getString(R.string.cancel))
                }
            }
        )
    }

    if (showAssignCharacterDialog && pendingAssignStat != null) {
        CharacterCardAssignDialog(
            missingChatCount = pendingAssignStat?.chatCount ?: 0,
            characterCards = availableCharacterCards,
            selectedCardId = selectedCharacterCardId,
            onCardSelected = { selectedCharacterCardId = it; assignError = null },
            onDismiss = {
                if (!assignInProgress) {
                    showAssignCharacterDialog = false
                    pendingAssignStat = null
                    selectedCharacterCardId = null
                }
            },
            onConfirm = {
                val stat = pendingAssignStat
                val targetCard = availableCharacterCards.firstOrNull { it.id == selectedCharacterCardId }

                if (assignInProgress) {
                    return@CharacterCardAssignDialog
                }

                if (stat == null) {
                    feedback.show(localizedResources.getString(R.string.no_chat_stats_to_assign))
                    showAssignCharacterDialog = false
                    return@CharacterCardAssignDialog
                }

                if (targetCard == null) {
                    assignError = localizedResources.getString(R.string.please_select_a_character_card)
                    return@CharacterCardAssignDialog
                }

                assignInProgress = true
                assignError = null
                scope.launch {
                    try {
                        chatHistoryManager.reassignChatsToCharacterCard(
                            sourceCharacterCardName = stat.characterCardName,
                            targetCharacterCardName = targetCard.name
                        )
                        feedback.show(localizedResources.getString(R.string.assigned_to_character_card, targetCard.name))
                        showAssignCharacterDialog = false
                        pendingAssignStat = null
                        selectedCharacterCardId = null
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Exception) {
                        assignError = localizedResources.getString(R.string.assign_failed_error, e.localizedMessage ?: e.toString())
                    } finally {
                        assignInProgress = false
                    }
                }
            },
            inProgress = assignInProgress,
            errorMessage = assignError,
        )
    }

    if (showAssignGroupDialog && pendingAssignGroupStat != null) {
        ChatHistoryGroupAssignDialog(
            stat = pendingAssignGroupStat!!,
            groups = availableCharacterGroups,
            onDismiss = { showAssignGroupDialog = false; pendingAssignGroupStat = null },
            onReassign = { source, target -> chatHistoryManager.reassignChatsToCharacterGroup(source, target) },
            onAssigned = { count, name ->
                showAssignGroupDialog = false
                pendingAssignGroupStat = null
                feedback.show(localizedResources.getString(R.string.assigned_chats_to_character_group, count, name))
            },
        )
    }
}

/** 复用原仓库操作；失败保留目标和弹窗，只有成功后由页面关闭并刷新反馈。 */
@Composable
internal fun ChatHistoryGroupAssignDialog(
    stat: CharacterGroupChatStats,
    groups: List<CharacterGroupCard>,
    onDismiss: () -> Unit,
    onReassign: suspend (String?, String) -> Int,
    onAssigned: (Int, String) -> Unit,
) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var selected by remember(stat) { mutableStateOf(groups.firstOrNull()?.id) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    CharacterGroupAssignDialog(
        missingChatCount = stat.chatCount,
        characterGroups = groups,
        selectedGroupId = selected,
        onGroupSelected = { selected = it; error = null },
        onDismiss = onDismiss,
        inProgress = busy,
        errorMessage = error,
        onConfirm = {
            val target = groups.firstOrNull { it.id == selected }
            if (!busy && target != null) {
                busy = true
                error = null
                scope.launch {
                    try {
                        val count = onReassign(stat.characterGroupId, target.id)
                        onAssigned(count, target.name)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) {
                        error = resources.getString(R.string.assign_failed_error, failure.localizedMessage ?: failure.toString())
                    } finally { busy = false }
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatManagementOverviewCard(
    totalChatCount: Int,
    attentionCount: Int,
    unboundWorkspaceCount: Int,
    subagentChatCount: Int,
    activeProfileName: String,
) {
    val localizedResources = LocalResources.current
    KiyoriSettingsSectionCard(
        title = localizedResources.getString(R.string.chat_history_overview),
        subtitle = localizedResources.getString(R.string.current_config_label, activeProfileName),
        icon = Icons.Default.History,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = 2,
            ) {
                StatChip(
                    icon = Icons.Default.History,
                    title = "$totalChatCount",
                    subtitle = localizedResources.getString(R.string.chat_records_label),
                    modifier = Modifier.weight(1f),
                )
                StatChip(
                    icon = Icons.Default.PriorityHigh,
                    title = "$attentionCount",
                    subtitle = stringResource(R.string.ki_history_stat_missing),
                    modifier = Modifier.weight(1f),
                )
                StatChip(
                    icon = Icons.Outlined.FolderOff,
                    title = "$unboundWorkspaceCount",
                    subtitle = stringResource(R.string.ki_history_stat_workspaces),
                    modifier = Modifier.weight(1f),
                )
                StatChip(
                    icon = Icons.Default.Groups,
                    title = "$subagentChatCount",
                    subtitle = stringResource(R.string.ki_history_stat_subagents),
                    modifier = Modifier.weight(1f),
                )
            }
            if (subagentChatCount > 0) {
                AssistantInlineBanner(
                    message = stringResource(R.string.ki_history_subagent_protected, subagentChatCount),
                    tone = KiyoriSemanticTone.BLUE,
                )
            }
        }
    }
}

@Composable
private fun StatChip(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = colors.pageBackground,
        border = BorderStroke(0.8.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriFolderIcon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CharacterCardStatsCard(
    stats: List<CharacterCardChatStats>,
    characterCards: List<CharacterCard>,
    isLoading: Boolean,
    onAssignMissing: (CharacterCardChatStats) -> Unit,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }

    KiyoriSettingsSectionCard(
        title = localizedResources.getString(R.string.character_card_statistics),
        subtitle = localizedResources.getString(R.string.character_card_statistics_subtitle),
        icon = Icons.Default.AssignmentInd,
        iconTone = KiyoriSemanticTone.PURPLE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {

            if (isLoading) {
                Column(
        modifier = Modifier
            .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = localizedResources.getString(R.string.counting_chat_data),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (stats.isEmpty()) {
            Text(
                    text = localizedResources.getString(R.string.no_chat_data_available),
                style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val sortedStats = remember(stats) {
                    stats.sortedWith(
                        compareByDescending<CharacterCardChatStats> { it.characterCardName.isNullOrBlank() }
                            .thenBy { it.characterCardName ?: "" }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sortedStats.forEach { stat ->
                        key(stat.characterCardName ?: "missing-${stat.hashCode()}") {
                            val matchedCard = characterCards.firstOrNull { card ->
                                card.name == stat.characterCardName
                            }
                            CharacterCardStatRow(
                                stat = stat,
                                characterCard = matchedCard,
                                userPreferencesManager = userPreferencesManager,
                                onAssignMissing = if (matchedCard == null) {
                                    { onAssignMissing(stat) }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CharacterGroupStatsCard(
    stats: List<CharacterGroupChatStats>,
    characterGroups: List<CharacterGroupCard>,
    isLoading: Boolean,
    onAssignMissing: (CharacterGroupChatStats) -> Unit
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val groupById = remember(characterGroups) {
        characterGroups.associateBy { it.id }
    }

    KiyoriSettingsSectionCard(
        title = localizedResources.getString(R.string.character_group_statistics),
        subtitle = localizedResources.getString(R.string.character_group_statistics_subtitle),
        icon = Icons.Default.Groups,
        iconTone = KiyoriSemanticTone.CYAN,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {

            if (isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = localizedResources.getString(R.string.counting_chat_data),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (stats.isEmpty()) {
                Text(
                    text = localizedResources.getString(R.string.no_chat_data_available),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val sortedStats = remember(stats, groupById) {
                    stats.sortedWith(
                        compareByDescending<CharacterGroupChatStats> { stat ->
                            val groupId = stat.characterGroupId
                            !groupId.isNullOrBlank() && groupById[groupId] == null
                        }.thenBy { stat ->
                            stat.characterGroupId.isNullOrBlank()
                        }.thenBy { stat ->
                            val groupId = stat.characterGroupId
                            groupById[groupId]?.name ?: ""
                        }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sortedStats.forEach { stat ->
                        key(stat.characterGroupId ?: "unbound-${stat.hashCode()}") {
                            val group = stat.characterGroupId?.let { groupById[it] }
                            val isMissingGroup = !stat.characterGroupId.isNullOrBlank() && group == null
                            CharacterGroupStatRow(
                                stat = stat,
                                characterGroup = group,
                                userPreferencesManager = userPreferencesManager,
                                onAssignMissing = if (isMissingGroup) {
                                    { onAssignMissing(stat) }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CharacterGroupStatRow(
    stat: CharacterGroupChatStats,
    characterGroup: CharacterGroupCard?,
    userPreferencesManager: UserPreferencesManager,
    onAssignMissing: (() -> Unit)?
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val isMissingGroup = !stat.characterGroupId.isNullOrBlank() && characterGroup == null
    val iconBackground = if (isMissingGroup) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val iconTint = if (isMissingGroup) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(KiyoriUiShapes.card)
        .let {
            if (isMissingGroup && onAssignMissing != null) {
                it.clickable { onAssignMissing() }
            } else {
                it
            }
        }
        .padding(12.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (characterGroup != null) {
            val avatarUri by userPreferencesManager
                .getAiAvatarForCharacterGroupFlow(characterGroup.id)
                .collectAsState(initial = null)

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(KiyoriUiShapes.control)
                    .background(
                        if (!avatarUri.isNullOrBlank()) Color.Transparent
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!avatarUri.isNullOrBlank()) {
                    Image(
                        painter = rememberAsyncImagePainter(model = Uri.parse(avatarUri)),
                        contentDescription = localizedResources.getString(R.string.character_group_avatar),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(
                        text = characterGroup.name.firstOrNull()?.toString()
                            ?: localizedResources.getString(R.string.character_group_single_char),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        } else {
            Surface(
                shape = KiyoriUiShapes.control,
                color = iconBackground.copy(alpha = 0.6f)
            ) {
                Icon(
                    imageVector = Icons.Default.PriorityHigh,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val displayName = when {
                characterGroup != null -> characterGroup.name
                stat.characterGroupId.isNullOrBlank() ->
                    localizedResources.getString(R.string.unbound_character_group)
                else ->
                    localizedResources.getString(R.string.missing_character_group_id, stat.characterGroupId)
            }
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = localizedResources.getString(R.string.chats_and_messages_count, stat.chatCount, stat.messageCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (isMissingGroup && onAssignMissing != null) {
                Text(
                    text = localizedResources.getString(R.string.click_to_manage_missing_group),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        if (isMissingGroup && onAssignMissing != null) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CharacterCardStatRow(
    stat: CharacterCardChatStats,
    characterCard: CharacterCard?,
    userPreferencesManager: UserPreferencesManager,
    onAssignMissing: (() -> Unit)?
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val isMissing = stat.characterCardName.isNullOrBlank()
    val needsAttention = characterCard == null
    val iconBackground = if (needsAttention) {
        MaterialTheme.colorScheme.errorContainer
                        } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val iconTint = if (needsAttention) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(KiyoriUiShapes.card)
        .let {
            if (needsAttention && onAssignMissing != null) {
                it.clickable { onAssignMissing() }
                } else {
                it
            }
        }
        .padding(12.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (characterCard != null) {
            val avatarUri by userPreferencesManager
                .getAiAvatarForCharacterCardFlow(characterCard.id)
                .collectAsState(initial = null)

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(KiyoriUiShapes.control)
                    .background(
                        if (!avatarUri.isNullOrBlank()) Color.Transparent
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!avatarUri.isNullOrBlank()) {
                    Image(
                        painter = rememberAsyncImagePainter(model = Uri.parse(avatarUri)),
                        contentDescription = localizedResources.getString(R.string.character_card_avatar),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
            Text(
                        text = characterCard.name.firstOrNull()?.toString() ?: localizedResources.getString(R.string.character_fallback),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        } else {
            Surface(
                shape = KiyoriUiShapes.control,
                color = iconBackground.copy(alpha = 0.6f)
            ) {
                Icon(
                    imageVector = Icons.Default.PriorityHigh,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
                    Text(
                text = stat.characterCardName ?: localizedResources.getString(R.string.unbound_character_card),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
                    )
                    Text(
                text = localizedResources.getString(R.string.chats_and_messages_count, stat.chatCount, stat.messageCount),
                style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (needsAttention && onAssignMissing != null) {
                Text(
                    text = localizedResources.getString(R.string.click_to_manage_missing_card),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        if (needsAttention && onAssignMissing != null) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatHistoryBatchSelectorCard(
    chatHistories: List<ChatHistory>,
    subagentChatCount: Int,
    characterCards: List<CharacterCard>,
    characterGroups: List<CharacterGroupCard>,
    memoryRebuildManager: ChatMemoryRebuildManager,
    memoryRebuildProgress: ChatMemoryRebuildManager.Progress,
    onFeedback: (String) -> Unit,
    onApply: suspend (
        selectedChatIds: List<String>,
        targetCharacterCardName: String?,
        targetCharacterGroupId: String?,
        targetGroupName: String?,
        shouldUnbindCharacterCard: Boolean,
        shouldUnbindCharacterGroup: Boolean
    ) -> Boolean
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by rememberSaveable { mutableStateOf(ChatHistoryFilterMode.ALL) }
    var selectedChatIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var selectedTargetName by remember { mutableStateOf<String?>(null) }
    var targetIsUnbind by remember { mutableStateOf(false) }
    var groupDropdownExpanded by remember { mutableStateOf(false) }
    var selectedTargetGroupId by remember { mutableStateOf<String?>(null) }
    var targetGroupIsUnbind by remember { mutableStateOf(false) }
    var targetGroupName by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var deleteInProgress by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var selectedMemoryWindowSize by remember {
        mutableIntStateOf(ChatMemoryWindowPlanner.DEFAULT_WINDOW_MESSAGE_COUNT)
    }
    var showMemoryRebuildConfirmDialog by remember { mutableStateOf(false) }

    val knownCharacterNames = remember(characterCards) { characterCards.mapTo(hashSetOf()) { it.name } }
    val characterGroupNameById = remember(characterGroups) {
        characterGroups.associate { it.id to it.name }
    }
    val knownGroupIds = characterGroupNameById.keys
    val unboundCount = remember(chatHistories) { chatHistories.count(::isChatUnboundCharacter) }
    val missingCount = remember(chatHistories, knownCharacterNames, knownGroupIds) {
        chatHistories.count { isChatMissingCharacterBinding(it, knownCharacterNames, knownGroupIds) }
    }
    val workspaceCount = remember(chatHistories) { chatHistories.count { !it.workspace.isNullOrBlank() } }
    val filteredHistories = remember(chatHistories, filterMode, searchQuery, knownCharacterNames, characterGroupNameById) {
        filterAndSortPrimaryChats(
            primaryChats = chatHistories,
            filterMode = filterMode,
            query = searchQuery,
            knownCharacterNames = knownCharacterNames,
            characterGroupNameById = characterGroupNameById,
        )
    }
    val validPrimaryIds = remember(chatHistories) { chatHistories.mapTo(hashSetOf()) { it.id } }
    val visibleFilteredIds = remember(filteredHistories) { filteredHistories.mapTo(hashSetOf()) { it.id } }
    val selectionSummary = remember(selectedChatIds, validPrimaryIds, visibleFilteredIds) {
        reconcileChatSelection(selectedChatIds, validPrimaryIds, visibleFilteredIds)
    }
    val effectiveSelectedIds = selectionSummary.visibleSelectedIds

    LaunchedEffect(validPrimaryIds) {
        val pruned = selectedChatIds.intersect(validPrimaryIds)
        if (pruned.size != selectedChatIds.size) {
            selectedChatIds = pruned
        }
    }

    LaunchedEffect(characterCards) {
        if (selectedTargetName != null && characterCards.none { it.name == selectedTargetName }) {
            selectedTargetName = null
        }
    }
    LaunchedEffect(characterGroups) {
        if (selectedTargetGroupId != null && characterGroups.none { it.id == selectedTargetGroupId }) {
            selectedTargetGroupId = null
        }
    }

    val hasSelection = effectiveSelectedIds.isNotEmpty()
    val memoryRebuildRunning = memoryRebuildProgress.status == ChatMemoryRebuildManager.Status.PREPARING ||
        memoryRebuildProgress.status == ChatMemoryRebuildManager.Status.RUNNING
    val hasTargetSelection = targetIsUnbind || !selectedTargetName.isNullOrBlank()
    val hasTargetGroupSelection = targetGroupIsUnbind || !selectedTargetGroupId.isNullOrBlank()
    val hasTargetGroup = targetGroupName.isNotBlank()
    val canSubmit =
        hasSelection &&
            (hasTargetSelection || hasTargetGroupSelection || hasTargetGroup) &&
            !submitting &&
            !deleteInProgress

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.batch_assign_title),
        subtitle = stringResource(R.string.batch_assign_subtitle),
        icon = Icons.AutoMirrored.Filled.PlaylistAddCheck,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (subagentChatCount > 0) {
                AssistantInlineBanner(
                    message = stringResource(R.string.ki_history_subagent_protected, subagentChatCount),
                    tone = KiyoriSemanticTone.BLUE,
                )
            }

            KiyoriSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = localizedResources.getString(R.string.search_by_title_group_card),
                label = localizedResources.getString(R.string.filter_chat_history),
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = filterMode == ChatHistoryFilterMode.ALL,
                    onClick = { filterMode = ChatHistoryFilterMode.ALL },
                    label = { Text(stringResource(R.string.ki_history_filter_all, chatHistories.size)) },
                )
                FilterChip(
                    selected = filterMode == ChatHistoryFilterMode.UNBOUND_CHARACTER,
                    onClick = { filterMode = ChatHistoryFilterMode.UNBOUND_CHARACTER },
                    label = { Text(stringResource(R.string.ki_history_filter_unbound, unboundCount)) },
                )
                FilterChip(
                    selected = filterMode == ChatHistoryFilterMode.MISSING_CHARACTER,
                    onClick = { filterMode = ChatHistoryFilterMode.MISSING_CHARACTER },
                    label = { Text(stringResource(R.string.ki_history_filter_missing, missingCount)) },
                )
                FilterChip(
                    selected = filterMode == ChatHistoryFilterMode.HAS_WORKSPACE,
                    onClick = { filterMode = ChatHistoryFilterMode.HAS_WORKSPACE },
                    label = { Text(stringResource(R.string.ki_history_filter_workspace, workspaceCount)) },
                )
            }

            if (selectionSummary.hiddenSelectedCount > 0) {
                AssistantInlineBanner(
                    message = stringResource(
                        R.string.ki_history_hidden_selected_warning,
                        selectionSummary.hiddenSelectedCount,
                        effectiveSelectedIds.size,
                    ),
                    tone = KiyoriSemanticTone.ORANGE,
                    actionLabel = stringResource(R.string.ki_history_prune_hidden),
                    onAction = { selectedChatIds = effectiveSelectedIds },
                )
            }

            if (chatHistories.isEmpty()) {
                Text(
                    text = localizedResources.getString(R.string.no_chat_records_for_batch),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@KiyoriSettingsSectionCard
            }

            if (filteredHistories.isEmpty()) {
                AssistantNoMatches(
                    title = localizedResources.getString(R.string.no_matching_chats_adjust_filter),
                ) {
                    searchQuery = ""
                    filterMode = ChatHistoryFilterMode.ALL
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizedResources.getString(R.string.selected_chats_count, effectiveSelectedIds.size, filteredHistories.size),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.wrapContentWidth()
                    ) {
                        TextButton(
                            onClick = {
                                val ids = filteredHistories.map { it.id }
                                selectedChatIds = selectedChatIds.toMutableSet().apply { addAll(ids) }
                            },
                            enabled = filteredHistories.isNotEmpty() && !submitting && !deleteInProgress
                        ) {
                            Text(localizedResources.getString(R.string.select_all_current_list))
                        }
                        TextButton(
                            onClick = { selectedChatIds = emptySet() },
                            enabled = selectedChatIds.isNotEmpty() && !submitting && !deleteInProgress
                        ) {
                            Text(localizedResources.getString(R.string.clear_selection))
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                ) {
                    itemsIndexed(filteredHistories, key = { _, history -> history.id }) { index, history ->
                        val groupName = history.characterGroupId?.let { characterGroupNameById[it] }
                        ChatHistorySelectableRow(
                            history = history,
                            characterGroupName = groupName,
                            selected = selectedChatIds.contains(history.id),
                            onSelectionChange = { selected ->
                                if (submitting || deleteInProgress || memoryRebuildRunning) {
                                    return@ChatHistorySelectableRow
                                }
                                selectedChatIds = if (selected) {
                                    selectedChatIds + history.id
                                } else {
                                    selectedChatIds - history.id
                                }
                            }
                        )
                        if (index < filteredHistories.lastIndex) {
                            KiyoriSettingsRowDivider(hasLeadingIcon = false)
                        }
                    }
                }
            }

            if (memoryRebuildProgress.status != ChatMemoryRebuildManager.Status.IDLE) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.groupCard,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, kiyoriMistBackdropColors().cardHairline),
                    elevation = CardDefaults.cardElevation(defaultElevation = KiyoriSurfaceTokens.flatElevation),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (memoryRebuildProgress.status) {
                            ChatMemoryRebuildManager.Status.PREPARING ->
                                Text(stringResource(R.string.chat_memory_rebuild_preparing))
                            ChatMemoryRebuildManager.Status.RUNNING -> {
                                LinearProgressIndicator(
                                    progress = { memoryRebuildProgress.fraction.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    localizedResources.getString(
                                        R.string.chat_memory_rebuild_progress,
                                        memoryRebuildProgress.currentChatTitle,
                                        memoryRebuildProgress.completedWindows + 1,
                                        memoryRebuildProgress.totalWindows,
                                        memoryRebuildProgress.processedSourceMessages,
                                        memoryRebuildProgress.totalSourceMessages,
                                        memoryRebuildProgress.failedWindows,
                                    )
                                )
                            }
                            ChatMemoryRebuildManager.Status.COMPLETED ->
                                Text(
                                    localizedResources.getString(
                                        R.string.chat_memory_rebuild_completed,
                                        memoryRebuildProgress.completedChats,
                                        memoryRebuildProgress.completedWindows,
                                        memoryRebuildProgress.failedWindows,
                                    )
                                )
                            ChatMemoryRebuildManager.Status.CANCELLED ->
                                Text(
                                    localizedResources.getString(
                                        R.string.chat_memory_rebuild_cancelled,
                                        memoryRebuildProgress.completedWindows,
                                        memoryRebuildProgress.totalWindows,
                                    )
                                )
                            ChatMemoryRebuildManager.Status.FAILED ->
                                Text(
                                    localizedResources.getString(
                                        R.string.chat_memory_rebuild_failed,
                                        memoryRebuildProgress.errorMessage,
                                    )
                                )
                            ChatMemoryRebuildManager.Status.IDLE -> Unit
                        }
                        if (memoryRebuildRunning) {
                            TextButton(onClick = memoryRebuildManager::cancel) {
                                Text(stringResource(R.string.chat_memory_rebuild_cancel))
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { showMemoryRebuildConfirmDialog = true },
                enabled = hasSelection && !submitting && !deleteInProgress && !memoryRebuildRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(localizedResources.getString(R.string.chat_memory_rebuild_action, effectiveSelectedIds.size))
            }

            Button(
                onClick = { deleteError = null; showDeleteConfirmDialog = true },
                enabled = hasSelection && !submitting && !deleteInProgress && !memoryRebuildRunning,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                if (deleteInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onError
                    )
                } else {
                    Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(localizedResources.getString(R.string.delete_selected_chats, effectiveSelectedIds.size))
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ExposedDropdownMenuBox(
                    expanded = dropdownExpanded,
                    onExpandedChange = { if (!submitting && !deleteInProgress) dropdownExpanded = it }
                ) {
                    val targetLabel = when {
                        targetIsUnbind -> localizedResources.getString(R.string.remove_character_card_binding)
                        !selectedTargetName.isNullOrBlank() -> selectedTargetName!!
                        else -> ""
                    }
                    KiyoriOutlinedTextField(
                        value = targetLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(localizedResources.getString(R.string.target_character_card_optional)) },
                        placeholder = { Text(localizedResources.getString(R.string.select_card_or_unbind)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(localizedResources.getString(R.string.remove_character_card_binding)) },
                            onClick = {
                                targetIsUnbind = true
                                selectedTargetName = null
                                selectedTargetGroupId = null
                                targetGroupIsUnbind = false
                                dropdownExpanded = false
                            }
                        )
                        if (characterCards.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text(localizedResources.getString(R.string.no_available_character_cards_dropdown), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                enabled = false,
                                onClick = {}
                            )
                        } else {
                            characterCards.forEach { card ->
                                DropdownMenuItem(
                                    text = { Text(card.name) },
                                    onClick = {
                                        selectedTargetName = card.name
                                        targetIsUnbind = false
                                        selectedTargetGroupId = null
                                        targetGroupIsUnbind = false
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                ExposedDropdownMenuBox(
                    expanded = groupDropdownExpanded,
                    onExpandedChange = { if (!submitting && !deleteInProgress) groupDropdownExpanded = it }
                ) {
                    val targetGroupLabel = when {
                        targetGroupIsUnbind -> localizedResources.getString(R.string.remove_character_group_binding)
                        !selectedTargetGroupId.isNullOrBlank() ->
                            characterGroupNameById[selectedTargetGroupId] ?: selectedTargetGroupId!!
                        else -> ""
                    }
                    KiyoriOutlinedTextField(
                        value = targetGroupLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(localizedResources.getString(R.string.target_character_group_optional)) },
                        placeholder = { Text(localizedResources.getString(R.string.select_group_or_unbind)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = groupDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = groupDropdownExpanded,
                        onDismissRequest = { groupDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(localizedResources.getString(R.string.remove_character_group_binding)) },
                            onClick = {
                                targetGroupIsUnbind = true
                                selectedTargetGroupId = null
                                targetIsUnbind = false
                                selectedTargetName = null
                                groupDropdownExpanded = false
                            }
                        )
                        if (characterGroups.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text(localizedResources.getString(R.string.no_available_character_groups_dropdown), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                enabled = false,
                                onClick = {}
                            )
                        } else {
                            characterGroups.forEach { group ->
                                DropdownMenuItem(
                                    text = { Text(group.name) },
                                    onClick = {
                                        selectedTargetGroupId = group.id
                                        targetGroupIsUnbind = false
                                        targetIsUnbind = false
                                        selectedTargetName = null
                                        groupDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                KiyoriOutlinedTextField(
                    value = targetGroupName,
                    onValueChange = { targetGroupName = it },
                    enabled = !submitting && !deleteInProgress,
                    singleLine = true,
                    maxLines = 1,
                    label = { Text(stringResource(R.string.target_group_optional)) },
                    placeholder = { Text(stringResource(R.string.enter_group_name_hint)) },
                    leadingIcon = { KiyoriFolderIcon(Icons.Default.Folder, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.batch_assign_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            if (!canSubmit) return@Button
                            submitting = true
                            scope.launch {
                                try {
                                    val groupName = targetGroupName.takeIf { it.isNotBlank() }
                                    val targets = effectiveSelectedIds.toList()
                                    val success = onApply(
                                        targets,
                                        if (targetIsUnbind) null else selectedTargetName,
                                        if (targetGroupIsUnbind) null else selectedTargetGroupId,
                                        groupName,
                                        targetIsUnbind,
                                        targetGroupIsUnbind
                                    )
                                    if (success) {
                                        selectedChatIds = selectedChatIds - targets.toSet()
                                        targetGroupName = ""
                                        selectedTargetName = null
                                        targetIsUnbind = false
                                        selectedTargetGroupId = null
                                        targetGroupIsUnbind = false
                                    }
                                } finally { submitting = false }
                            }
                        },
                        enabled = canSubmit,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (submitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        val buttonText = when {
                            targetGroupIsUnbind && targetGroupName.isNotBlank() -> localizedResources.getString(R.string.apply_changes)
                            targetGroupIsUnbind -> localizedResources.getString(R.string.remove_character_group_binding)
                            targetIsUnbind && targetGroupName.isNotBlank() -> localizedResources.getString(R.string.apply_changes)
                            targetIsUnbind -> localizedResources.getString(R.string.remove_character_card_binding)
                            !selectedTargetGroupId.isNullOrBlank() -> localizedResources.getString(R.string.apply_character_group)
                            targetGroupName.isNotBlank() && selectedTargetName.isNullOrBlank() -> localizedResources.getString(R.string.apply_group)
                            else -> localizedResources.getString(R.string.apply_character_card)
                        }
                        Text(buttonText)
                    }
                    TextButton(
                        onClick = {
                            selectedChatIds = emptySet()
                        },
                        enabled = selectedChatIds.isNotEmpty() && !submitting && !deleteInProgress,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(localizedResources.getString(R.string.cancel_selection))
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog) {
        KiyoriAlertDialog(
            onDismissRequest = {
                if (!deleteInProgress) {
                    showDeleteConfirmDialog = false
                }
            },
            title = { Text(localizedResources.getString(R.string.confirm_delete)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(localizedResources.getString(R.string.delete_selected_chats_confirmation, effectiveSelectedIds.size))
                    deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (deleteInProgress) return@TextButton
                        val targets = effectiveSelectedIds.toList()
                        deleteInProgress = true
                        deleteError = null
                        scope.launch {
                            try {
                                val result = deleteSelectedChatHistories(context, targets)
                                val message =
                                    if (result.skippedLockedCount > 0) {
                                        localizedResources.getString(
                                            R.string.deleted_selected_chats_with_skipped_locked,
                                            result.deletedCount,
                                            result.skippedLockedCount
                                        )
                                    } else {
                                        localizedResources.getString(
                                            R.string.deleted_selected_chats_count,
                                            result.deletedCount
                                        )
                                    }
                                onFeedback(message)
                                selectedChatIds = selectedChatIds - targets.toSet()
                                showDeleteConfirmDialog = false
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (e: Exception) {
                                deleteError = localizedResources.getString(R.string.delete_failed, e.localizedMessage ?: e.toString())
                            } finally {
                                deleteInProgress = false
                            }
                        }
                    },
                    enabled = !deleteInProgress,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (deleteInProgress) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Text(localizedResources.getString(R.string.delete))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirmDialog = false },
                    enabled = !deleteInProgress
                ) {
                    Text(localizedResources.getString(R.string.cancel))
                }
            }
        )
    }

    if (showMemoryRebuildConfirmDialog) {
        var selectedDateRange by remember { mutableStateOf<com.kiyori.runtime.api.chat.library.ChatMemoryDateRange?>(null) }
        KiyoriAlertDialog(
            onDismissRequest = { if (!memoryRebuildRunning) showMemoryRebuildConfirmDialog = false },
            title = { Text(stringResource(R.string.chat_memory_rebuild_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        localizedResources.getString(
                            R.string.chat_memory_rebuild_confirm_message,
                            effectiveSelectedIds.size,
                        )
                    )
                    MemoryRebuildDateSelector { selectedDateRange = it }
                    var expanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = it },
                    ) {
                        KiyoriOutlinedTextField(
                            value = localizedResources.getString(
                                R.string.chat_memory_rebuild_window_size_value,
                                selectedMemoryWindowSize,
                            ),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.chat_memory_rebuild_window_size)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                        ) {
                            listOf(16, 24, 32, 48).forEach { size ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            localizedResources.getString(
                                                R.string.chat_memory_rebuild_window_size_value,
                                                size,
                                            )
                                        )
                                    },
                                    onClick = {
                                        selectedMemoryWindowSize = size
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val targets = effectiveSelectedIds.toList()
                        memoryRebuildManager.start(targets, selectedMemoryWindowSize, selectedDateRange)
                        showMemoryRebuildConfirmDialog = false
                        selectedChatIds = selectedChatIds - targets.toSet()
                    },
                    enabled = !memoryRebuildRunning && effectiveSelectedIds.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.chat_memory_rebuild_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMemoryRebuildConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ChatHistorySelectableRow(
    history: ChatHistory,
    characterGroupName: String?,
    selected: Boolean,
    onSelectionChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectionChange(!selected) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = { onSelectionChange(it) }
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = history.title.ifBlank { localizedResources.getString(R.string.unnamed_conversation) },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = buildString {
                history.group?.let { group ->
                    append(localizedResources.getString(R.string.group_label, group))
                    append(" · ")
                }
                val groupId = history.characterGroupId?.trim()
                if (!groupId.isNullOrBlank()) {
                    val resolvedGroupName =
                        characterGroupName
                            ?: localizedResources.getString(R.string.missing_character_group_id, groupId)
                    append(localizedResources.getString(R.string.character_group_label, resolvedGroupName))
                    return@buildString
                }

                val cardInfo =
                    if (history.characterCardName.isNullOrBlank()) {
                        localizedResources.getString(R.string.unbound_character_card)
                    } else {
                        localizedResources.getString(R.string.character_card_label, history.characterCardName)
                    }
                append(cardInfo)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String,
    icon: ImageVector
    ) {
        Row(
                modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    ) {
        KiyoriFolderIcon(
            imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(10.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                style = MaterialTheme.typography.titleMedium
                )
                Text(
                text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

/**
 * 无绑定工作区管理卡片
 */
@Composable
internal fun UnboundWorkspaceCard(
    unboundWorkspaces: List<UnboundWorkspaceInfo>,
    onDelete: suspend (Set<String>) -> UnboundWorkspaceDeletionResult
) {
    val scope = rememberCoroutineScope()
    var selectedWorkspaces by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var deleteInProgress by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    LaunchedEffect(unboundWorkspaces) {
        val validPaths = unboundWorkspaces.mapTo(hashSetOf()) { it.fullPath }
        val pruned = selectedWorkspaces.intersect(validPaths)
        if (pruned.size != selectedWorkspaces.size) {
            selectedWorkspaces = pruned
        }
    }

    KiyoriSettingsTheme {
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.unbound_workspaces_title),
        subtitle = stringResource(R.string.unbound_workspaces_subtitle),
        icon = Icons.Default.FolderOff,
        iconTone = KiyoriSemanticTone.ORANGE,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            
            if (unboundWorkspaces.isEmpty()) {
                KiyoriStateMessage(
                    title = stringResource(R.string.ki_history_empty_workspaces_title),
                    description = stringResource(R.string.no_unbound_workspaces),
                    icon = Icons.Outlined.FolderOff,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
            } else {
                // 选择控制栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.selected_workspaces_count, selectedWorkspaces.size, unboundWorkspaces.size),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { selectedWorkspaces = unboundWorkspaces.map { it.fullPath }.toSet() },
                            enabled = unboundWorkspaces.isNotEmpty() && !deleteInProgress
                        ) {
                            Text(stringResource(R.string.select_all_current_list))
                        }
                        TextButton(
                            onClick = { selectedWorkspaces = emptySet() },
                            enabled = selectedWorkspaces.isNotEmpty() && !deleteInProgress
                        ) {
                            Text(stringResource(R.string.clear_all))
                        }
                    }
                }
                
                // 工作区列表
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                ) {
                    itemsIndexed(unboundWorkspaces, key = { _, workspace -> workspace.fullPath }) { index, workspace ->
                        UnboundWorkspaceRow(
                            workspaceInfo = workspace,
                            selected = selectedWorkspaces.contains(workspace.fullPath),
                            onSelectionChange = { selected ->
                                if (!deleteInProgress) {
                                    selectedWorkspaces = if (selected) {
                                        selectedWorkspaces + workspace.fullPath
                                    } else {
                                        selectedWorkspaces - workspace.fullPath
                                    }
                                }
                            }
                        )
                        if (index < unboundWorkspaces.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.surface, thickness = 1.dp)
                        }
                    }
                }
                
                // 删除按钮
                Button(
                    onClick = { deleteError = null; showDeleteConfirmDialog = true },
                    enabled = selectedWorkspaces.isNotEmpty() && !deleteInProgress,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    if (deleteInProgress) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.delete_selected_workspaces, selectedWorkspaces.size))
                }
            }
        }
    }
    }
    
    if (showDeleteConfirmDialog) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.confirm_delete),
            message = stringResource(R.string.delete_workspaces_confirmation, selectedWorkspaces.size),
            confirmText = stringResource(R.string.delete),
            destructive = true,
            busy = deleteInProgress,
            onDismiss = { showDeleteConfirmDialog = false },
            extraContent = { deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) } },
            onConfirm = {
                if (!deleteInProgress) {
                    val targets = selectedWorkspaces
                    deleteInProgress = true
                    deleteError = null
                    scope.launch {
                        try {
                            val result = onDelete(targets)
                            selectedWorkspaces = result.failedPaths
                            if (result.failedPaths.isEmpty()) {
                                showDeleteConfirmDialog = false
                            } else {
                                deleteError = resources.getString(
                                    R.string.delete_failed,
                                    result.failedPaths.joinToString("、") { File(it).name },
                                )
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            deleteError = resources.getString(R.string.delete_failed, failure.localizedMessage ?: failure.toString())
                        } finally { deleteInProgress = false }
                    }
                }
            },
        )
    }
}

/**
 * 无绑定工作区行项目
 */
@Composable
private fun UnboundWorkspaceRow(
    workspaceInfo: UnboundWorkspaceInfo,
    selected: Boolean,
    onSelectionChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectionChange(!selected) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = { onSelectionChange(it) }
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = workspaceInfo.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = workspaceInfo.location,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "•",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.not_used_by_any_chat),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        KiyoriFolderIcon(
            imageVector = if (workspaceInfo.location == stringResource(R.string.chathistory_internal_storage)) Icons.Default.Folder else Icons.Default.FolderOpen,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
    }
}

private data class DeleteSelectedChatsResult(
    val deletedCount: Int,
    val skippedLockedCount: Int
)

private suspend fun deleteSelectedChatHistories(
    context: Context,
    selectedChatIds: List<String>
): DeleteSelectedChatsResult =
    withContext(Dispatchers.IO) {
        val chatHistoryManager = ChatHistoryManager.getInstance(context)
        var deletedCount = 0
        var skippedLockedCount = 0

        selectedChatIds.forEach { chatId ->
            val deleted = chatHistoryManager.deleteChatHistory(chatId)
            if (deleted) {
                deletedCount++
            } else {
                skippedLockedCount++
            }
        }

        DeleteSelectedChatsResult(
            deletedCount = deletedCount,
            skippedLockedCount = skippedLockedCount
        )
    }
