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
    val observedHeaderBinding by remember(currentChatId, context) {
        if (currentChatId.isNullOrBlank()) flowOf(null)
        else com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context).engineDao().observeBindingByChatId(currentChatId!!)
    }.collectAsState(initial = null)
    val observedHeaderChoice by produceState<com.kiyori.platform.engines.DefaultEnginePreference?>(null, currentChatId, observedHeaderBinding?.revision) {
        value = if (currentChatId.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { engineAssembly.localLinkStore.choice(currentChatId!!) }.getOrNull()
        }
    }
    val isCodexSession = execution?.external == true ||
        observedHeaderBinding?.engineId == "codex" ||
        observedHeaderChoice?.engineId == "codex"
    val isCodexBound = execution?.bound == true || observedHeaderBinding?.engineId == "codex"
    val activeCodexCount = remember(codexActivities) { codexActivities.values.count { !it.phase.isTerminal } }
    val combinedRunningCount = (activeStreamingChatIds.size + activeCodexCount).coerceAtLeast(activeStreamingChatIds.size)
    val codexStoredUsage by produceState<com.kiyori.capability.engines.EngineUsageReport?>(null, currentChatId, isCodexSession, observedHeaderBinding?.revision) {
        value = if (isCodexSession && !currentChatId.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                engineAssembly.bindingRepository.getResolvedBinding(currentChatId!!)?.localLink?.usage
            }
        } else null
    }
    val effectiveCodexUsage = currentChatId?.let { codexActivities[it]?.usage } ?: codexStoredUsage
    val openCodexSettings = com.kiyori.app.ai.navigation.LocalOpenCodexSettings.current
    val effectiveHeaderChoice = execution?.choice ?: observedHeaderChoice
    val codexCapsuleName = remember(effectiveHeaderChoice) {
        val presetTag = when (com.kiyori.capability.engines.CodexPermissionPreset.parse(effectiveHeaderChoice?.permissionPreset)) {
            com.kiyori.capability.engines.CodexPermissionPreset.ASK -> "请求批准"
            com.kiyori.capability.engines.CodexPermissionPreset.AUTO_REVIEW -> "帮我批准"
            com.kiyori.capability.engines.CodexPermissionPreset.FULL_ACCESS -> "完全访问"
            com.kiyori.capability.engines.CodexPermissionPreset.READ_ONLY -> "仅只读"
        }
        "Codex · $presetTag"
    }

    Row(
            modifier =
                    modifier
                            .fillMaxWidth()
                            .background(
                                    if (chatHeaderTransparent) Color.Transparent
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                            )
                            // 整行按钮统一对齐 KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP（32dp），紧凑排布不挤占消息区。
                            .padding(horizontal = 16.dp, vertical = KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ChatHeader(
                showChatHistorySelector = showChatHistorySelector,
                onToggleChatHistorySelector = { actualViewModel.toggleChatHistorySelector() },
                modifier = Modifier.weight(1f),
                isFloatingMode = isFloatingMode,
                onLaunchFloatingWindow = {
                    if (isCodexSession) {
                        actualViewModel.showToast("Codex 对话请在主界面使用")
                    } else {
                        launchFloatingWindow()
                    }
                },
                historyIconColor = chatHeaderHistoryIconColor,
                pipIconColor = chatHeaderPipIconColor,
                runningTaskCount = combinedRunningCount,
                activeCharacterName = if (isCodexSession) codexCapsuleName else (activeCharacterGroup?.name ?: activeCharacterCard?.name ?: ""),
                activeCharacterAvatarUri = if (isCodexSession) null else activeCharacterAvatarUri,
                onCharacterClick = {
                    if (isCodexSession) {
                        openCodexSettings?.invoke()
                    } else {
                        onCharacterSwitcherClick()
                    }
                }
        )

        VirtualDisplayHeaderCapsule()

        SubagentHeaderCapsule(
            chatId = currentChatId,
            onSelectChat = actualViewModel::switchChat,
        )

        val effectiveCurrentTokens: Long = if (isCodexSession) {
            effectiveCodexUsage?.lastInputTokens?.toLong()
                ?: effectiveCodexUsage?.totalInputTokens?.toLong()
                ?: currentWindowSize
        } else {
            currentWindowSize
        }
        ChatStatisticsButton(
            chatId = currentChatId,
            currentTokens = effectiveCurrentTokens,
            maxTokens = maxWindowSizeInK.toLong().coerceAtLeast(0L) * 1024L,
            usage = providerUsageAggregate,
            speedFlow = actualViewModel.generationSpeed,
            enableSummary = enableSummary,
            summaryTokenThreshold = summaryTokenThreshold,
            canCompress = if (isCodexSession) !isGenerating && isCodexBound else !isGenerating && lastCompressibleMessage != null,
            onToggleSummary = actualViewModel::toggleEnableSummary,
            onUpdateSummaryThreshold = actualViewModel::updateSummaryTokenThreshold,
            onCompressConversation = {
                if (isCodexSession && !currentChatId.isNullOrBlank()) {
                    headerScope.launch {
                        val ok = withContext(Dispatchers.IO) { engineAssembly.compactCodexChat(currentChatId!!) }
                        actualViewModel.showToast(if (ok) "已发起 Codex 会话上下文压缩" else "当前无法压缩，请稍后重试")
                    }
                } else {
                    lastCompressibleMessage?.let(actualViewModel::insertSummary)
                }
            },
        )
    }
}
