package com.kiyori.feature.chat.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.engines.LocalConversationExecution
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalResources

@Composable
fun useFloatingWindowLauncher(
    actualViewModel: ChatViewModel,
    permissionLauncher: ActivityResultLauncher<String>
): () -> Unit {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    return {
        actualViewModel.onFloatingButtonClick(
            FloatingMode.WINDOW,
            permissionLauncher,
            colorScheme,
            typography,
            moveTaskToBackOnReady = true
        )
    }
}

@Composable
fun ChatScreenHeader(
        modifier: Modifier = Modifier,
        actualViewModel: ChatViewModel,
        showChatHistorySelector: Boolean,
        chatHeaderTransparent: Boolean,
        chatHeaderHistoryIconColor: Int?,
        chatHeaderPipIconColor: Int?,
        onCharacterSwitcherClick: () -> Unit
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    LaunchedEffect(actualViewModel, context) {
        actualViewModel.moveTaskToBackEvents.collect {
            (context as? android.app.Activity)?.moveTaskToBack(true)
        }
    }

    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember { CharacterGroupCardManager.getInstance(context) }
    val activePromptManager = remember { ActivePromptManager.getInstance(context) }
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val activePrompt by activePromptManager.activePromptFlow.collectAsState(
        initial = ActivePrompt.CharacterCard(CharacterCardManager.DEFAULT_CHARACTER_CARD_ID)
    )
    val activeCharacterCard by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCardFlow(prompt.id)
            is ActivePrompt.CharacterGroup -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activeCharacterGroup by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterGroup -> characterGroupCardManager.getCharacterGroupCardFlow(prompt.id)
            is ActivePrompt.CharacterCard -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activeCardAvatarUri by remember(activeCharacterCard?.id) {
        activeCharacterCard?.id?.let { userPreferencesManager.getAiAvatarForCharacterCardFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeGroupAvatarUri by remember(activeCharacterGroup?.id) {
        activeCharacterGroup?.id?.let { userPreferencesManager.getAiAvatarForCharacterGroupFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeGroupFallbackMemberCardId = remember(activeCharacterGroup?.members) {
        val sortedMembers = activeCharacterGroup?.members?.sortedBy { it.orderIndex }.orEmpty()
        sortedMembers.firstOrNull()?.characterCardId
    }
    val activeGroupFallbackMemberAvatarUri by remember(activeGroupFallbackMemberCardId) {
        activeGroupFallbackMemberCardId?.let { userPreferencesManager.getAiAvatarForCharacterCardFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeCharacterAvatarUri =
        when (activePrompt) {
            is ActivePrompt.CharacterGroup -> activeGroupAvatarUri ?: activeGroupFallbackMemberAvatarUri
            is ActivePrompt.CharacterCard -> activeCardAvatarUri
        }

    val activeStreamingChatIds by actualViewModel.activeStreamingChatIds.collectAsState()
    val isFloatingMode by actualViewModel.isFloatingMode.collectAsState()
    val currentWindowSize by actualViewModel.currentWindowSize.collectAsState()
    val maxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val providerUsageAggregate by actualViewModel.providerUsageAggregate.collectAsState()
    val currentChatId by actualViewModel.currentChatId.collectAsState()
    val enableSummary by actualViewModel.enableSummary.collectAsState()
    val summaryTokenThreshold by actualViewModel.summaryTokenThreshold.collectAsState()
    val chatHistory by actualViewModel.chatHistory.collectAsState()
    val isGenerating by actualViewModel.isLoading.collectAsState()
    val lastCompressibleMessage = remember(chatHistory) {
        chatHistory.lastOrNull { it.sender == "user" || it.sender == "ai" }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            if (isGranted) {
                actualViewModel.launchWindowFloatingModeAfterMicPermissionGranted(
                    colorScheme = colorScheme,
                    typography = typography,
                    moveTaskToBackOnReady = true
                )
            } else {
                actualViewModel.showToast(localizedResources.getString(R.string.microphone_permission_denied))
            }
        }


    val launchFloatingWindow = useFloatingWindowLauncher(actualViewModel, permissionLauncher)
    val execution = LocalConversationExecution.current
    val headerScope = rememberCoroutineScope()
    val engineAssembly = remember(context) { EngineAssembly.getInstance(context) }
    val codexActivities by engineAssembly.externalTurnRunner.activityByChat.collectAsState()
    val codexCompactions by engineAssembly.compactionCoordinator.stateByChat.collectAsState()
    val observedHeaderBinding by remember(currentChatId, context) {
        if (currentChatId.isNullOrBlank()) flowOf(null)
        else com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context).engineDao().observeBindingByChatId(currentChatId!!)
    }.collectAsState(initial = null)
    val observedHeaderChoice by remember(currentChatId, engineAssembly) {
        if (currentChatId.isNullOrBlank()) flowOf(null)
        else engineAssembly.bindingRepository.observeChoice(currentChatId!!)
    }.collectAsState(initial = null)
    val externalEngineId = when {
        execution?.usesHostedRunner == true -> execution.engineId.value
        observedHeaderBinding != null && observedHeaderBinding!!.engineId != "kiyori" -> observedHeaderBinding!!.engineId
        observedHeaderChoice != null && observedHeaderChoice!!.engineId != "kiyori" -> observedHeaderChoice!!.engineId
        else -> null
    }
    val isExternalSession = externalEngineId != null
    val isCodexSession = externalEngineId == com.kiyori.capability.engines.EngineId.CODEX.value
    val isCodexBound = execution?.bound == true || observedHeaderBinding?.engineId == com.kiyori.capability.engines.EngineId.CODEX.value
    val activeExternalChatIds = remember(codexActivities) {
        codexActivities.values.filter { !it.phase.isTerminal }.map { it.chatId }.toSet()
    }
    val combinedRunningCount = remember(activeStreamingChatIds, activeExternalChatIds) {
        (activeStreamingChatIds + activeExternalChatIds).size
    }
    val currentExternalActivity = currentChatId?.let { codexActivities[it] }
    val managedCodexOverview by engineAssembly.managedCodexOwner.overview.collectAsState()
    val codexPreset by engineAssembly.bindingRepository.codexPreset.collectAsState()
    val loadedBinding by produceState<com.kiyori.data.engines.ResolvedChatBinding?>(
        null,
        currentChatId,
        isExternalSession,
        observedHeaderBinding?.revision,
        currentExternalActivity?.phase,
    ) {
        value = if (isExternalSession && !currentChatId.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                engineAssembly.bindingRepository.getResolvedBinding(currentChatId!!)
            }
        } else null
    }
    val externalStoredBinding = loadedBinding?.takeIf { !it.corrupted && it.entity.chatId == currentChatId && it.entity.engineId == externalEngineId }
    val effectiveExternalUsage = currentExternalActivity?.usage ?: externalStoredBinding?.localLink?.usage
    val currentCompactionRecord = currentChatId?.let { codexCompactions[it] }
    // S09: Prefer link.actualModelId / execution.actualModelId over display modelLabel; never guess window from label.
    val activeCodexModelId = when {
        !externalStoredBinding?.localLink?.actualModelId.isNullOrBlank() -> externalStoredBinding?.localLink?.actualModelId
        !execution?.actualModelId.isNullOrBlank() -> execution?.actualModelId
        !observedHeaderChoice?.modelId.isNullOrBlank() -> observedHeaderChoice?.modelId
        else -> null
    }
    val activeCodexFundingKind = externalStoredBinding?.localLink?.fundingKind
        ?: execution?.choice?.fundingKind
        ?: observedHeaderChoice?.fundingKind
    // S09: Look up context window strictly in the SAME source's catalog (never cross-source!).
    val currentCatalog = managedCodexOverview.catalogFor(
        externalStoredBinding?.localLink?.managedLoginId ?: execution?.choice?.managedLoginId ?: observedHeaderChoice?.managedLoginId,
    )?.takeIf {
        it.grantEpoch == (externalStoredBinding?.localLink?.grantEpoch ?: execution?.choice?.grantEpoch ?: observedHeaderChoice?.grantEpoch)
    }
    val catalogContextWindow = remember(activeCodexModelId, activeCodexFundingKind, currentCatalog) {
        if (activeCodexModelId.isNullOrBlank()) null
        else when (activeCodexFundingKind) {
            "codex_managed" -> currentCatalog?.models?.firstOrNull {
                it.model == activeCodexModelId || it.id == activeCodexModelId
            }?.contextWindow
            else -> null
        }
    }
    val serverContextWindow = effectiveExternalUsage?.modelContextWindow?.takeIf { it > 0L }
    val resolvedExternalMaxTokens = if (isExternalSession) {
        serverContextWindow
            ?: if (isCodexSession) {
                ChatStatisticsFormatter.resolveSameSourceCatalogWindow(catalogContextWindow) ?: 0L
            } else {
                0L
            }
    } else {
        0L
    }
    val hasSentExternalMessages = chatHistory.isNotEmpty() || currentExternalActivity != null
    val quotaTarget by produceState<com.kiyori.integration.ai.engines.EngineAssembly.VerifiedQuotaTarget?>(
        null,
        currentChatId,
        isCodexSession,
        observedHeaderBinding?.revision,
        observedHeaderChoice?.revision,
        execution?.choice,
    ) {
        value = if (isCodexSession && !currentChatId.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                engineAssembly.resolveQuotaTargetForChat(currentChatId!!, execution?.choice ?: observedHeaderChoice)
            }
        } else null
    }
    val canCompactCodex = isCodexSession && !currentChatId.isNullOrBlank() &&
        engineAssembly.compactionCoordinator.canCompact(
            chatId = currentChatId!!,
            hasBoundThread = isCodexBound,
            hasValidGrantAndRuntime = true,
            isGeneratingOrQueued = isGenerating || (currentExternalActivity != null && !currentExternalActivity.phase.isTerminal),
            hasPendingApproval = currentExternalActivity?.pendingApproval != null,
        )

    Row(
            modifier =
                    modifier
                            .fillMaxWidth()
                            .background(Color.Transparent)
                            // 对齐 dsh-Go 悬浮玻璃顶栏：无整条实底色带，靠悬浮胶囊与滚动顶缘羽化表达层级。
                            .padding(horizontal = 16.dp, vertical = KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ChatHeader(
                showChatHistorySelector = showChatHistorySelector,
                onToggleChatHistorySelector = { actualViewModel.toggleChatHistorySelector() },
                modifier = Modifier.weight(1f),
                isFloatingMode = isFloatingMode,
                onLaunchFloatingWindow = {
                    if (isExternalSession) {
                        actualViewModel.showToast(EXTERNAL_ENGINE_FLOATING_UNSUPPORTED_MESSAGE)
                    } else {
                        launchFloatingWindow()
                    }
                },
                historyIconColor = chatHeaderHistoryIconColor,
                pipIconColor = chatHeaderPipIconColor,
                runningTaskCount = combinedRunningCount,
                // Always restore real character name, avatar, and selector in the center of row 2
                // instead of replacing it with Codex status or jumping to Codex Settings.
                activeCharacterName = activeCharacterGroup?.name ?: activeCharacterCard?.name ?: "",
                activeCharacterAvatarUri = activeCharacterAvatarUri,
                onCharacterClick = onCharacterSwitcherClick,
                onNewChat = {
                    when (val prompt = activePrompt) {
                        is ActivePrompt.CharacterGroup ->
                            actualViewModel.createNewChat(characterGroupId = prompt.id)
                        is ActivePrompt.CharacterCard ->
                            actualViewModel.createNewChat(characterCardName = activeCharacterCard?.name)
                    }
                },
        )

        VirtualDisplayHeaderCapsule()

        SubagentHeaderCapsule(
            chatId = currentChatId,
            onSelectChat = actualViewModel::switchChat,
        )

        // Strict engine-specific statistics: NEVER substitute cumulative input or Kiyori's maxWindowSizeInK for Codex!
        val effectiveCurrentTokens: Long = if (isExternalSession) {
            effectiveExternalUsage?.effectiveLastContextTokens ?: 0L
        } else {
            currentWindowSize
        }
        val effectiveMaxTokens: Long = if (isExternalSession) {
            resolvedExternalMaxTokens
        } else {
            maxWindowSizeInK.toLong().coerceAtLeast(0L) * 1024L
        }
        ChatStatisticsButton(
            chatId = currentChatId,
            currentTokens = effectiveCurrentTokens,
            maxTokens = effectiveMaxTokens,
            usage = providerUsageAggregate,
            speedFlow = actualViewModel.generationSpeed,
            enableSummary = enableSummary,
            summaryTokenThreshold = summaryTokenThreshold,
            canCompress = if (isCodexSession) canCompactCodex else if (isExternalSession) false else !isGenerating && lastCompressibleMessage != null,
            externalEngineId = externalEngineId,
            externalUsage = effectiveExternalUsage,
            externalModelId = activeCodexModelId,
            externalFallbackContextWindow = if (isCodexSession) resolvedExternalMaxTokens.takeIf { it > 0L && serverContextWindow == null } else null,
            externalHasSentMessages = hasSentExternalMessages,
            externalQuotaTarget = quotaTarget,
            compactionRecord = currentCompactionRecord,
            onToggleSummary = if (isExternalSession) null else actualViewModel::toggleEnableSummary,
            onUpdateSummaryThreshold = if (isExternalSession) null else actualViewModel::updateSummaryTokenThreshold,
            onCompressConversation = if (isExternalSession && !isCodexSession) null else {
                {
                    if (isCodexSession && !currentChatId.isNullOrBlank()) {
                        headerScope.launch {
                            val rec = withContext(Dispatchers.IO) { engineAssembly.compactCodexChatDetailed(currentChatId!!) }
                            actualViewModel.showToast(resolveCodexCompactionToastMessage(rec))
                        }
                    } else {
                        lastCompressibleMessage?.let(actualViewModel::insertSummary)
                    }
                }
            },
        )
    }
}

private const val EXTERNAL_ENGINE_FLOATING_UNSUPPORTED_MESSAGE = "外部引擎对话请在主界面使用"

private fun resolveCodexCompactionToastMessage(
    record: com.kiyori.runtime.engines.codex.CompactionRecord?,
): String = when (record?.phase) {
    com.kiyori.runtime.engines.codex.CompactionPhase.COMPLETED -> "Codex 上下文压缩已完成"
    com.kiyori.runtime.engines.codex.CompactionPhase.UNVERIFIED -> "压缩状态待核对"
    com.kiyori.runtime.engines.codex.CompactionPhase.REJECTED,
    com.kiyori.runtime.engines.codex.CompactionPhase.FAILED -> record.detail ?: "当前无法压缩"
    else -> "当前无法压缩，请稍后重试"
}
