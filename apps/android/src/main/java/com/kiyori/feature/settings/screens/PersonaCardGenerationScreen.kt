package com.kiyori.feature.settings.screens

import android.annotation.SuppressLint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.toPromptTurns
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.PromptTag
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardBilingualData
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.PersonaCardChatHistoryManager
import com.kiyori.data.preferences.PromptTagManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.AssistantHeading
import com.kiyori.feature.settings.components.AssistantInlineBanner
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.stream.Stream
import com.kiyori.runtime.api.chat.llmprovider.AIService
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

// --- 本地最小工具执行器：仅处理 save_character_info ---
private object LocalCharacterToolExecutor {
    const val TOOL_NAME = "save_character_info"

    fun extractInvocations(raw: String): List<Pair<String, Map<String, String>>> {
        val list = mutableListOf<Pair<String, Map<String, String>>>()
        // 简单 XML 提取：<tool name="..."> <param name="field">..</param><param name="content">..</param></tool>
        ChatMarkupRegex.toolCallPattern.findAll(raw).forEach { m ->
            val name = m.groupValues.getOrNull(2)?.trim().orEmpty()
            val body = m.groupValues.getOrNull(3) ?: ""
            val params = mutableMapOf<String, String>()
            ChatMarkupRegex.toolParamPattern.findAll(body).forEach { pm ->
                val pName = pm.groupValues.getOrNull(1)?.trim().orEmpty()
                val pVal = pm.groupValues.getOrNull(2)?.trim().orEmpty()
                params[pName] = pVal
            }
            list.add(name to params)
        }
        return list
    }

    suspend fun executeSaveCharacterInfo(
        context: android.content.Context,
        characterCardId: String,
        field: String,
        content: String
    ): ToolResult {
        return try {
            val manager = CharacterCardManager.getInstance(context)
            
            // 获取当前角色卡
            val currentCard = manager.getCharacterCard(characterCardId)
            
            // 根据字段更新对应内容
            val updatedCard = when (field) {
                "name" -> currentCard.copy(name = content)
                "description" -> currentCard.copy(description = content)
                "characterSetting" -> currentCard.copy(characterSetting = content)
                "openingStatement" -> currentCard.copy(openingStatement = content)
                "otherContentChat" -> currentCard.copy(otherContentChat = content)
                "otherContentVoice" -> currentCard.copy(otherContentVoice = content)
                "otherContent" -> currentCard.copy(otherContentChat = content)
                "advancedCustomPrompt" -> currentCard.copy(advancedCustomPrompt = content)
                "marks" -> currentCard.copy(marks = content)
                else -> {
                    return ToolResult(
                        toolName = TOOL_NAME,
                        success = false,
                        result = StringResultData(""),
                        error = context.getString(R.string.error_unsupported_field, field)
                    )
                }
            }
            
            withContext(Dispatchers.IO) { 
                manager.updateCharacterCard(updatedCard)
            }
            
            ToolResult(
                toolName = TOOL_NAME,
                success = true,
                result = StringResultData("ok"),
                error = null
            )
        } catch (e: Exception) {
            ToolResult(
                toolName = TOOL_NAME,
                success = false,
                result = StringResultData(""),
                error = e.message
            )
        }
    }
}

private data class CharacterChatMessage(
    val role: String, // "user" | "assistant"
    var content: String,
    val timestamp: Long = System.currentTimeMillis()
)

@SuppressLint("LocalContextGetResourceValueCall")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonaCardGenerationScreen(
    onBackPressed: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onNavigateToUserPreferences: () -> Unit = {},
    onNavigateToModelConfig: () -> Unit = {},
    onNavigateToModelPrompts: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val TAG = "CharacterCardGeneration"


    val listState = rememberLazyListState()
    val chatMessages = remember { mutableStateListOf<CharacterChatMessage>() }
    var userInput by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var clearingHistory by remember { mutableStateOf(false) }
    var loadedCardId by remember { mutableStateOf<String?>(null) }

    // 角色卡数据
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val activePromptManager = remember { ActivePromptManager.getInstance(context) }
    val tagManager = remember { PromptTagManager.getInstance(context) }
    val chatHistoryManager = remember { PersonaCardChatHistoryManager.getInstance(context) }
    var allCharacterCards by remember { mutableStateOf(listOf<CharacterCard>()) }
    var allTags by remember { mutableStateOf(listOf<PromptTag>()) }
    var activeCardId by remember { mutableStateOf("") }
    var activeCard by remember { mutableStateOf<CharacterCard?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showMessageLimitWarning by remember { mutableStateOf(false) }
    var newCardName by remember { mutableStateOf("") }
    var cardOperationBusy by remember { mutableStateOf(false) }
    var cardOperationFailed by remember { mutableStateOf(false) }
    
    val cardFieldSaver = remember(characterCardManager) {
        CharacterCardFieldSaveCoordinator(
            load = { id -> withContext(Dispatchers.IO) { characterCardManager.getCharacterCard(id) } },
            save = { card -> withContext(Dispatchers.IO) { characterCardManager.updateCharacterCard(card) } },
        )
    }

    fun saveCardField(update: (CharacterCard) -> CharacterCard) {
        val cardId = activeCard?.id ?: return
        scope.launch {
            try {
                // 每个字段写入都基于 owner 的最新卡片；旧 activeCard.copy 会覆盖其他字段刚保存的值。
                // 在主线程按输入事件顺序取得/排队锁，避免先切到 IO 后调度重排同一字段的写入。
                val saved = cardFieldSaver.update(cardId, update)
                if (activeCardId == cardId) activeCard = saved
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e(TAG, "Character field save failed", error)
                snackbarHostState.showSnackbar(context.getString(R.string.kiyori_settings_operation_failed))
            }
        }
    }

    // 对话数量限制
    val MESSAGE_LIMIT = 40

    // 编辑器值
    var editName by remember { mutableStateOf("") }
    var editDescription by remember { mutableStateOf("") }
    var editCharacterSetting by remember { mutableStateOf("") }
    var editOpeningStatement by remember { mutableStateOf("") }
    var editOtherContentChat by remember { mutableStateOf("") }
    var editOtherContentVoice by remember { mutableStateOf("") }
    var editAdvancedCustomPrompt by remember { mutableStateOf("") }
    var editMarks by remember { mutableStateOf("") }

    // 1. 一次性初始化：加载所有卡片和标签，并确定初始活跃卡片ID
    LaunchedEffect(Unit) {
        val initResult = withContext(Dispatchers.IO) {
            characterCardManager.initializeIfNeeded()
            val cards = characterCardManager.getAllCharacterCards()
            val tags = tagManager.getAllTags()

            val currentPrompt = activePromptManager.getActivePrompt()
            var currentId = when (currentPrompt) {
                is ActivePrompt.CharacterCard -> currentPrompt.id
                // 角色群组模式下只为本页选择一个可编辑角色，不静默改写全局激活提示词。
                is ActivePrompt.CharacterGroup -> cards.firstOrNull()?.id.orEmpty()
            }

            // 仅修复失效的“活跃角色卡”绑定；群组模式下保持全局选择不变。
            if (currentPrompt is ActivePrompt.CharacterCard && currentId !in cards.map { it.id }) {
                val fallbackId = cards.firstOrNull()?.id.orEmpty()
                if (fallbackId.isNotEmpty()) {
                    activePromptManager.setActivePrompt(ActivePrompt.CharacterCard(fallbackId))
                }
                currentId = fallbackId
            }

            Triple(cards, tags, currentId)
        }

        withContext(Dispatchers.Main) {
            allCharacterCards = initResult.first
            allTags = initResult.second
            activeCardId = initResult.third
        }
    }

    // 2. 响应式效果：当 activeCardId 变化时（初始化或切换），加载卡片详情并重置对话
    LaunchedEffect(activeCardId) {
        loadedCardId = null
        if (activeCardId.isBlank()) {
            // 没有活跃卡片的情况
            activeCard = null
            editName = ""; editDescription = ""; editCharacterSetting = ""; editOpeningStatement = ""
            editOtherContentChat = ""; editOtherContentVoice = ""; editAdvancedCustomPrompt = ""; editMarks = ""
            chatMessages.clear()
            chatMessages.add(CharacterChatMessage("assistant", context.getString(R.string.please_select_or_create_card)))
            return@LaunchedEffect
        }

        val loadResult = withContext(Dispatchers.IO) {
            val card = characterCardManager.getCharacterCard(activeCardId)
            val savedHistory = chatHistoryManager.loadChatHistory(activeCardId)
            Pair(card, savedHistory)
        }
        val cardResult = loadResult.first
        val savedHistory = loadResult.second

        withContext(Dispatchers.Main) {
            activeCard = cardResult
            loadedCardId = activeCardId

            // 更新编辑器内容
            cardResult.let {
                editName = it.name
                editDescription = it.description
                editCharacterSetting = it.characterSetting
                editOpeningStatement = it.openingStatement
                editOtherContentChat = it.otherContentChat
                editOtherContentVoice = it.otherContentVoice
                editAdvancedCustomPrompt = it.advancedCustomPrompt
                editMarks = it.marks
            }

            // 加载该角色卡的聊天历史
            chatMessages.clear()
            if (savedHistory.isNotEmpty()) {
                // 转换为界面使用的消息格式
                savedHistory.forEach { msg ->
                    chatMessages.add(CharacterChatMessage(msg.role, msg.content, msg.timestamp))
                }
            } else {
                // 如果没有历史记录，添加欢迎消息
                chatMessages.add(CharacterChatMessage("assistant",
                    context.getString(R.string.persona_generation_welcome, 
                    cardResult.name)
                ))
            }
        }
    }

    fun refreshData() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                characterCardManager.initializeIfNeeded()
                val cards = characterCardManager.getAllCharacterCards()
                val currentPrompt = activePromptManager.getActivePrompt()
                var id = when (currentPrompt) {
                    is ActivePrompt.CharacterCard -> currentPrompt.id
                    is ActivePrompt.CharacterGroup -> activeCardId
                }

                if (id.isBlank() || cards.none { it.id == id }) {
                    val fallbackId = cards.firstOrNull()?.id.orEmpty()
                    // 删除当前卡时修复指向已删除卡的全局绑定；群组模式仍只回退本页编辑对象。
                    if (fallbackId.isNotEmpty() && currentPrompt is ActivePrompt.CharacterCard) {
                        activePromptManager.setActivePrompt(ActivePrompt.CharacterCard(fallbackId))
                    }
                    id = fallbackId
                }

                Triple(cards, id, if (id.isBlank()) null else characterCardManager.getCharacterCard(id))
            }

            withContext(Dispatchers.Main) {
                allCharacterCards = result.first
                activeCardId = result.second
                activeCard = result.third

                activeCard?.let { card ->
                    editName = card.name
                    editDescription = card.description
                    editCharacterSetting = card.characterSetting
                    editOpeningStatement = card.openingStatement
                    editOtherContentChat = card.otherContentChat
                    editOtherContentVoice = card.otherContentVoice
                    editAdvancedCustomPrompt = card.advancedCustomPrompt
                    editMarks = card.marks
                }
            }
        }
    }

    // 构建稳定的系统提示词
    fun buildSystemPrompt(): String {
        val useEnglish = !Locale.getDefault().language.lowercase().startsWith("zh")
        return FunctionalPrompts.personaCardGenerationSystemPrompt(useEnglish)
    }
    
    // 检查是否所有字段都已完成
    fun cardFields(): List<String> = activeCard?.let { card ->
            listOf(
                card.name,
                card.description, 
                card.characterSetting,
                card.openingStatement,
                card.otherContentChat,
                card.advancedCustomPrompt,
                card.marks
            )
        }.orEmpty()

    val ready = loadedCardId == activeCardId && activeCard?.id == activeCardId &&
        !cardOperationBusy && !clearingHistory
    val fields = cardFields()
    val canSend = ready && !isGenerating && chatMessages.size + 2 <= MESSAGE_LIMIT

    // 通过默认底层 AIService 发送消息
    suspend fun requestFromDefaultService(
        prompt: String,
        historyPairs: List<Pair<String, String>>,
        systemPrompt: String? = null
    ): Pair<Stream<String>, AIService> = withContext(Dispatchers.IO) {
        val aiService = EnhancedAIService
            .getInstance(context)
            .getAIServiceForFunction(FunctionType.CHAT)
        val functionalConfigManager = FunctionalConfigManager(context)
        functionalConfigManager.initializeIfNeeded()

        val fullHistory = mutableListOf<Pair<String, String>>()
        if (systemPrompt != null) {
            fullHistory.add("system" to systemPrompt)
        }
        fullHistory.addAll(historyPairs)

        val stream = aiService.sendMessage(
            context = context,
            chatHistory = (fullHistory + ("user" to prompt)).toPromptTurns()
        )
        Pair(stream, aiService)
    }

    // 解析并执行工具调用
    suspend fun processToolInvocations(rawContent: String, cardId: String) {
        try {
            val invList = LocalCharacterToolExecutor.extractInvocations(rawContent)
            if (invList.isEmpty()) return

            AppLogger.d(TAG, "Found ${invList.size} tool invocation(s).")
            invList.forEach { (name, params) ->

                if (name != LocalCharacterToolExecutor.TOOL_NAME) {
                    AppLogger.w(TAG, "Skipping unknown tool: '$name'")
                    return@forEach
                }
                val field = params["field"].orEmpty().trim()
                val content = params["content"].orEmpty().trim()

                if (field.isBlank() || content.isBlank()) {
                    AppLogger.w(TAG, "Skipping tool call with blank field or content.")
                    return@forEach
                }

                val result = LocalCharacterToolExecutor.executeSaveCharacterInfo(context, cardId, field, content)
                if (result.success) {
                    AppLogger.d(TAG, "Tool '$name' executed successfully for field '$field'.")
                } else {
                    AppLogger.e(TAG, "Tool '$name' execution failed for field '$field': ${result.error}")
                }

                // 刷新数据
                withContext(Dispatchers.Main) {
                    refreshData()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "Local tool processing failed: ${e.message}", e)
        }
    }

    // Await each snapshot in order so an earlier user-only snapshot cannot win the race.
    suspend fun saveChatHistory(cardId: String) {
        val messages = chatMessages.map { msg ->
            PersonaCardChatHistoryManager.ChatMessage(msg.role, msg.content, msg.timestamp)
        }
        withContext(Dispatchers.IO) { chatHistoryManager.saveChatHistory(cardId, messages) }
    }

    fun sendMessage() {
        if (userInput.isBlank() || isGenerating || !ready) return
        if (chatMessages.size + 2 > MESSAGE_LIMIT) {
            showMessageLimitWarning = true
            return
        }
        val cardId = activeCardId
        val input = userInput
        // requestFromDefaultService appends the new turn once.
        val historyPairs = chatMessages.map { it.role to it.content }
        isGenerating = true
        userInput = ""
        scope.launch {
            val generatingText = context.getString(R.string.generating)
            var pendingIndex = -1
            try {
                chatMessages.add(CharacterChatMessage("user", input))
                saveChatHistory(cardId)
                if (fields.isNotEmpty() && fields.all { it.isNotBlank() }) {
                    chatMessages.add(CharacterChatMessage("assistant", context.getString(R.string.character_card_complete)))
                    saveChatHistory(cardId)
                    return@launch
                }
                val (stream, aiService) = requestFromDefaultService(input, historyPairs, buildSystemPrompt())
                chatMessages.add(CharacterChatMessage("assistant", generatingText))
                val assistantIndex = chatMessages.lastIndex
                pendingIndex = assistantIndex

                val toolTagRegex = Regex(
                    """\s*(?:${ChatMarkupRegex.toolTag.pattern})\s*""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                )
                val toolResultRegex = Regex(
                    """\s*(?:${ChatMarkupRegex.toolResultTag.pattern})\s*""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                )
                val statusRegex = Regex("(?s)\\s*<status\\b[^>]*>[\\s\\S]*?</status>\\s*")

                // 原始缓冲，用于工具解析
                val rawBuffer = StringBuilder()
                withContext(Dispatchers.IO) {
                    stream.collect { chunk ->
                        rawBuffer.append(chunk)
                        val visible = rawBuffer.toString()
                            .replace(toolTagRegex, "")
                            .replace(toolResultRegex, "")
                            .replace(statusRegex, "")
                        withContext(Dispatchers.Main) {
                            if (activeCardId != cardId) throw CancellationException("Character changed")
                            val follow = !listState.canScrollForward && !listState.isScrollInProgress
                            chatMessages[assistantIndex] = chatMessages[assistantIndex].copy(content = visible)
                            if (follow) listState.requestScrollToItem(chatMessages.size)
                        }
                    }
                }
                if (chatMessages[assistantIndex].content.isBlank() || chatMessages[assistantIndex].content == generatingText) {
                    chatMessages[assistantIndex] = chatMessages[assistantIndex].copy(
                        content = context.getString(R.string.assistant_ws_empty_response),
                    )
                }

                // Update token and request count statistics
                withContext(Dispatchers.IO) {
                    val apiPreferences = ApiPreferences.getInstance(context)
                    apiPreferences.updateTokensForProviderModel(
                        aiService.providerModel,
                        aiService.inputTokenCount,
                        aiService.outputTokenCount,
                        aiService.cachedInputTokenCount
                    )
                    apiPreferences.incrementRequestCountForProviderModel(aiService.providerModel)
                }

                // 流结束后解析并执行工具
                withContext(Dispatchers.IO) {
                    processToolInvocations(rawBuffer.toString(), cardId)
                }
                
                saveChatHistory(cardId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = context.getString(R.string.kiyori_settings_operation_failed)
                AppLogger.e(TAG, "Persona generation failed: ${failure.javaClass.simpleName}")
                if (activeCardId == cardId && pendingIndex in chatMessages.indices &&
                    chatMessages[pendingIndex].content.let { it.isBlank() || it == generatingText }
                ) {
                    chatMessages.removeAt(pendingIndex)
                }
                scope.launch { snackbarHostState.showSnackbar(message) }
            } finally {
                isGenerating = false
            }
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_persona_card_generation),
        onBack = onBackPressed,
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        ModalNavigationDrawer(
            modifier = Modifier.padding(paddingValues),
            drawerState = drawerState,
            gesturesEnabled = !isGenerating && !clearingHistory,
            drawerContent = {
            ModalDrawerSheet(windowInsets = WindowInsets(0, 0, 0, 0)) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    // 关闭按钮
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = { scope.launch { drawerState.close() } }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = context.getString(R.string.close)
                            )
                        }
                    }

                    Text(context.getString(R.string.character_card_config), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))

                    // 人设生成依赖模型、用户资料与角色卡绑定，提供同一设置会话内的直达入口。
                    Text(
                        text = stringResource(R.string.assistant_ws_persona_links),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AssistChip(
                            onClick = onNavigateToModelConfig,
                            label = { Text(stringResource(R.string.screen_title_model_config)) },
                        )
                        AssistChip(
                            onClick = onNavigateToModelPrompts,
                            label = { Text(stringResource(R.string.screen_title_model_prompts_settings)) },
                        )
                        AssistChip(
                            onClick = onNavigateToUserPreferences,
                            label = { Text(stringResource(R.string.screen_title_user_preferences_settings)) },
                        )
                        AssistChip(
                            onClick = onNavigateToSettings,
                            label = { Text(stringResource(R.string.settings_title)) },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    // 选择不同角色卡
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                        KiyoriOutlinedTextField(
                            value = activeCard?.name ?: context.getString(R.string.no_character_card),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(context.getString(R.string.current_character_card)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            allCharacterCards.forEach { card ->
                                DropdownMenuItem(
                                    text = { Text(card.name) },
                                    onClick = {
                                        expanded = false
                                        scope.launch {
                                            activePromptManager.setActivePrompt(ActivePrompt.CharacterCard(card.id))
                                            activeCardId = card.id // 更新ID以触发Effect
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(context.getString(R.string.create_new_character_card)) },
                                onClick = {
                                    expanded = false
                                    cardOperationFailed = false
                                    showCreateDialog = true
                                }
                            )
                        }
                    }

                    // 删除当前角色卡（默认卡不可删）
                    if (activeCard?.isDefault == false) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(enabled = !cardOperationBusy, onClick = { cardOperationFailed = false; showDeleteConfirm = true }) {
                                Icon(Icons.Outlined.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(context.getString(R.string.delete_current_character_card))
                            }
                        }
                    }

                    // 新建角色卡弹窗
                    if (showCreateDialog) {
                        KiyoriAlertDialog(
                            onDismissRequest = { if (!cardOperationBusy) showCreateDialog = false },
                            title = { Text(context.getString(R.string.new_character_card)) },
                            text = {
                                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                                    if (cardOperationFailed) Text(context.getString(R.string.kiyori_settings_operation_failed), color = MaterialTheme.colorScheme.error)
                                    KiyoriOutlinedTextField(
                                        value = newCardName,
                                        onValueChange = { newCardName = it; cardOperationFailed = false },
                                        enabled = !cardOperationBusy,
                                        singleLine = true,
                                        label = { Text(context.getString(R.string.character_card_name)) },
                                        placeholder = { Text(context.getString(R.string.character_card_name_example)) },
                                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(enabled = !cardOperationBusy, onClick = {
                                    val name = newCardName.trim().ifBlank { context.getString(R.string.new_character) }
                                    cardOperationBusy = true
                                    cardOperationFailed = false
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                val newCard = CharacterCard(
                                                    id = "",
                                                    name = name,
                                                    description = "",
                                                    characterSetting = CharacterCardBilingualData.getDefaultCharacterSetting(context),
                                                    otherContentChat = CharacterCardBilingualData.getDefaultOtherContentChat(context),
                                                    otherContentVoice = "",
                                                    attachedTagIds = emptyList(),
                                                    advancedCustomPrompt = "",
                                                    isDefault = false
                                                )
                                                val newId = characterCardManager.createCharacterCard(newCard)
                                                activePromptManager.setActivePrompt(ActivePrompt.CharacterCard(newId))
                                            }
                                            refreshData()
                                            showCreateDialog = false
                                            newCardName = ""
                                        } catch (cancelled: CancellationException) { throw cancelled
                                        } catch (error: Exception) {
                                            AppLogger.e(TAG, "Character creation failed", error)
                                            cardOperationFailed = true
                                        } finally { cardOperationBusy = false }
                                    }
                                }) { Text(context.getString(R.string.create)) }
                            },
                            dismissButton = {
                                TextButton(enabled = !cardOperationBusy, onClick = { showCreateDialog = false }) { Text(context.getString(R.string.cancel)) }
                            }
                        )
                    }

                    // 删除角色卡确认对话框
                    if (showDeleteConfirm) {
                        KiyoriAlertDialog(
                            onDismissRequest = { if (!cardOperationBusy) showDeleteConfirm = false },
                            title = { Text(context.getString(R.string.delete_character_card)) },
                            text = { Column {
                                Text(context.getString(R.string.confirm_delete_character_card))
                                if (cardOperationFailed) Text(context.getString(R.string.kiyori_settings_operation_failed), color = MaterialTheme.colorScheme.error)
                            } },
                            confirmButton = {
                                TextButton(enabled = !cardOperationBusy && activeCard != null, onClick = {
                                    val card = requireNotNull(activeCard)
                                    cardOperationBusy = true
                                    cardOperationFailed = false
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                characterCardManager.deleteCharacterCard(card.id)
                                                // 删除后，如果没有活跃角色卡，则会回退到列表中的第一项
                                            }
                                            refreshData()
                                            showDeleteConfirm = false
                                        } catch (cancelled: CancellationException) { throw cancelled
                                        } catch (error: Exception) {
                                            AppLogger.e(TAG, "Character deletion failed", error)
                                            cardOperationFailed = true
                                        } finally { cardOperationBusy = false }
                                    }
                                }) { Text(context.getString(R.string.delete)) }
                            },
                            dismissButton = {
                                TextButton(enabled = !cardOperationBusy, onClick = { showDeleteConfirm = false }) { Text(context.getString(R.string.cancel)) }
                            }
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(context.getString(R.string.current_character_card_content), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    
                    // 角色名称
                    KiyoriOutlinedTextField(
                        value = editName,
                        onValueChange = { newValue ->
                            editName = newValue
                            saveCardField { it.copy(name = newValue) }
                        },
                        label = { Text(context.getString(R.string.character_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 1,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // 角色描述
                    KiyoriOutlinedTextField(
                        value = editDescription,
                        onValueChange = { newValue ->
                            editDescription = newValue
                            saveCardField { it.copy(description = newValue) }
                        },
                        label = { Text(context.getString(R.string.character_description)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // 角色设定
                    KiyoriOutlinedTextField(
                        value = editCharacterSetting,
                        onValueChange = { newValue ->
                            editCharacterSetting = newValue
                            saveCardField { it.copy(characterSetting = newValue) }
                        },
                        label = { Text(context.getString(R.string.character_setting)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // 开场白
                    KiyoriOutlinedTextField(
                        value = editOpeningStatement,
                        onValueChange = { newValue ->
                            editOpeningStatement = newValue
                            saveCardField { it.copy(openingStatement = newValue) }
                        },
                        label = { Text(context.getString(R.string.opening_statement)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // 其他内容（聊天）
                    KiyoriOutlinedTextField(
                        value = editOtherContentChat,
                        onValueChange = { newValue ->
                            editOtherContentChat = newValue
                            saveCardField { it.copy(otherContentChat = newValue) }
                        },
                        label = { Text(context.getString(R.string.other_content_chat)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )

                    Spacer(Modifier.height(8.dp))

                    // 其他内容（语音）
                    KiyoriOutlinedTextField(
                        value = editOtherContentVoice,
                        onValueChange = { newValue ->
                            editOtherContentVoice = newValue
                            saveCardField { it.copy(otherContentVoice = newValue) }
                        },
                        label = { Text(context.getString(R.string.other_content_voice)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // 高级自定义提示词
                    KiyoriOutlinedTextField(
                        value = editAdvancedCustomPrompt,
                        onValueChange = { newValue ->
                            editAdvancedCustomPrompt = newValue
                            saveCardField { it.copy(advancedCustomPrompt = newValue) }
                        },
                        label = { Text(context.getString(R.string.advanced_custom_prompt)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // 备注信息
                    KiyoriOutlinedTextField(
                        value = editMarks,
                        onValueChange = { newValue ->
                            editMarks = newValue
                            saveCardField { it.copy(marks = newValue) }
                        },
                        label = { Text(context.getString(R.string.character_marks)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                }
            }
        }
    ) {
        val settingsColors = LocalKiyoriSettingsColors.current
        val filledFieldsCount = fields.count { it.isNotBlank() }
        val fieldProgress = if (fields.isNotEmpty()) filledFieldsCount.toFloat() / fields.size else 0f
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = KiyoriUiShapes.card,
                color = settingsColors.cardBackground,
                border = BorderStroke(0.6.dp, settingsColors.divider),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = !isGenerating && !clearingHistory) {
                                    scope.launch { drawerState.open() }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.AutoAwesome,
                                tone = KiyoriSemanticTone.PURPLE,
                                contentDescription = null,
                                containerSize = 36.dp,
                                iconSize = 19.dp,
                                toneIsAuthoritative = true,
                            )
                            AssistantHeading(
                                title = activeCard?.name ?: stringResource(R.string.no_character_card),
                                detail = stringResource(
                                    R.string.assistant_ws_card_status,
                                    filledFieldsCount,
                                    fields.size,
                                    chatMessages.size,
                                    MESSAGE_LIMIT,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.character_card_config),
                                tint = settingsColors.secondaryText,
                            )
                        }
                        IconButton(enabled = ready && !isGenerating, onClick = { showClearHistoryConfirm = true }) {
                            Icon(Icons.Outlined.DeleteSweep, stringResource(R.string.clear_chat_history))
                        }
                    }
                    LinearProgressIndicator(
                        progress = { fieldProgress },
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                            .height(4.dp),
                    )
                }
            }
            if (isGenerating) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!isGenerating && chatMessages.size + 2 > MESSAGE_LIMIT) {
                AssistantInlineBanner(
                    message = stringResource(R.string.message_limit_reached_message, MESSAGE_LIMIT),
                    isError = true,
                    actionLabel = stringResource(R.string.clear_chat_history),
                    onAction = { showMessageLimitWarning = true },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            // 聊天列表
            val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
            LaunchedEffect(chatMessages.size) {
                if (chatMessages.isNotEmpty()) {
                    listState.animateScrollToItem(chatMessages.lastIndex)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
        ) {
                items(chatMessages) { msg ->
                    val isUser = msg.role == "user"
                    val bubbleContainer = if (isUser) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                    val bubbleTextColor = if (isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = bubbleContainer,
                            modifier = Modifier.widthIn(max = 560.dp),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                SelectionContainer { Text(msg.content, color = bubbleTextColor) }
                                Text(
                                    timeFormatter.format(Date(msg.timestamp)),
                                    color = bubbleTextColor.copy(alpha = 0.75f),
                                    modifier = Modifier.align(Alignment.End).padding(top = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }

            // 底部输入栏
            Surface(color = Color.Transparent) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        KiyoriOutlinedTextField(
                            value = userInput,
                            onValueChange = { userInput = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            placeholder = { Text(if (isGenerating) context.getString(R.string.currently_generating) else context.getString(R.string.describe_character_hint)) },
                            enabled = canSend,
                            maxLines = 4,
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = { if (!isGenerating) sendMessage() },
                        enabled = canSend && userInput.isNotBlank()
                    ) {
                        Icon(
                            imageVector = if (isGenerating) Icons.Filled.HourglassBottom else Icons.AutoMirrored.Filled.Send,
                            contentDescription = if (isGenerating) context.getString(R.string.generating) else context.getString(R.string.send)
                        )
                    }
                }
            }
        }
        }
    }
    
    // 对话数量限制警告对话框
    if (showMessageLimitWarning) {
        KiyoriAlertDialog(
            onDismissRequest = { showMessageLimitWarning = false },
            title = { Text(context.getString(R.string.message_limit_reached_title)) },
            text = { 
                Text(context.getString(R.string.message_limit_reached_message, MESSAGE_LIMIT))
            },
            confirmButton = {
                TextButton(onClick = {
                    showMessageLimitWarning = false
                    showClearHistoryConfirm = true
                }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text(context.getString(R.string.go_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showMessageLimitWarning = false }) { Text(context.getString(R.string.cancel)) }
            }
        )
    }
    
    // 清空对话记录确认对话框
    if (showClearHistoryConfirm) {
        KiyoriAlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            title = { Text(context.getString(R.string.clear_chat_history)) },
            text = { Text(context.getString(R.string.confirm_clear_chat_history)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearHistoryConfirm = false
                    val id = activeCardId
                    clearingHistory = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { chatHistoryManager.clearChatHistory(id) }
                            if (id != activeCardId) return@launch
                            chatMessages.clear()
                            chatMessages.add(
                                CharacterChatMessage(
                                    "assistant",
                                    context.getString(R.string.persona_generation_welcome, activeCard?.name.orEmpty()),
                                )
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            snackbarHostState.showSnackbar(context.getString(R.string.kiyori_settings_operation_failed))
                        } finally {
                            clearingHistory = false
                        }
                    }
                }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text(context.getString(R.string.clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirm = false }) { Text(context.getString(R.string.cancel)) }
            }
        )
    }
}
