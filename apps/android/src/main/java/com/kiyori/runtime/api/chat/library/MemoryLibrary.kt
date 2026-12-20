package com.kiyori.runtime.api.chat.library

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.hooks.toPromptTurns
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.audit.ConversationAuditRedactor
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.data.repository.memory.MemoryActivityEvent
import com.kiyori.data.repository.memory.MemoryActivityType
import com.kiyori.data.repository.memory.MemoryProposal
import com.kiyori.data.repository.memory.MemoryProposalAction
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.api.chat.llmprovider.AIService
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.runtime.tools.AIToolHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 记忆库管理类 - 提供分析对话内容并存储为结构化记忆图谱的功能。
 */
object MemoryLibrary {
    private const val TAG = "MemoryLibrary"
    private const val DEFAULT_ANALYSIS_HISTORY_MESSAGE_COUNT = 10
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var apiPreferences: ApiPreferences? = null
    private val mutex = Mutex()

    @Volatile private var isInitialized = false

    internal data class ParsedLink(
        val sourceTitle: String,
        val targetTitle: String,
        val type: String,
        val description: String,
        val weight: Float,
    )
    internal data class ParsedEntity(
        val title: String,
        val content: String,
        val tags: List<String>,
        val aliasFor: String?,
        val folderPath: String,
    )
    internal data class ParsedUpdate(
        val titleToUpdate: String,
        val newContent: String,
        val reason: String,
        val newCredibility: Float?,
        val newImportance: Float?,
    )
    internal data class ParsedMerge(
        val sourceTitles: List<String>,
        val newTitle: String,
        val newContent: String,
        val newTags: List<String>,
        val folderPath: String,
        val reason: String,
    )
    internal data class ParsedAnalysis(
        val mainProblem: ParsedEntity?,
        val extractedEntities: List<ParsedEntity> = emptyList(),
        val links: List<ParsedLink> = emptyList(),
        val updatedEntities: List<ParsedUpdate> = emptyList(),
        val mergedEntities: List<ParsedMerge> = emptyList()
    )

    internal fun hasNoMemoryOperations(analysis: ParsedAnalysis): Boolean =
        analysis.mainProblem == null &&
            analysis.extractedEntities.isEmpty() &&
            analysis.updatedEntities.isEmpty() &&
            analysis.mergedEntities.isEmpty() &&
            analysis.links.isEmpty()


    fun initialize(context: Context) {
        synchronized(MemoryLibrary::class.java) {
            if (isInitialized) return
            AppLogger.d(TAG, "正在初始化 MemoryLibrary")
            apiPreferences = ApiPreferences.getInstance(context.applicationContext)
            isInitialized = true
            AppLogger.d(TAG, "MemoryLibrary 初始化完成")
        }
    }

    /**
     * 自动为未分类的记忆分配文件夹路径
     * 在后台异步执行，不阻塞主线程
     */
    fun autoCategorizeMemoriesAsync(context: Context, aiService: AIService) {
        ensureInitialized(context)
        
        coroutineScope.launch {
            try {
                autoCategorizeMemories(context, aiService)
            } catch (e: Exception) {
                AppLogger.e(TAG, "自动分类记忆失败", e)
            }
        }
    }

    fun saveMemoryAsync(
            context: Context,
            toolHandler: AIToolHandler,
            conversationHistory: List<Pair<String, String>>,
            content: String,
            aiService: AIService,
            profileIdOverride: String? = null,
            onSuccess: (suspend () -> Unit)? = null,
            onError: (suspend (Exception) -> Unit)? = null
    ) {
        ensureInitialized(context)

        coroutineScope.launch {
            try {
                saveMemoryNow(
                    context,
                    toolHandler,
                    conversationHistory,
                    content,
                    aiService,
                    profileIdOverride = profileIdOverride
                )
                onSuccess?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "保存记忆失败", e)
                onError?.invoke(e)
            }
        }
    }

    suspend fun saveMemoryNow(
        context: Context,
        toolHandler: AIToolHandler,
        conversationHistory: List<Pair<String, String>>,
        content: String,
        aiService: AIService,
        profileIdOverride: String? = null,
        analysisHistoryLimit: Int = DEFAULT_ANALYSIS_HISTORY_MESSAGE_COUNT,
        sourceReference: String = "memory_analysis",
    ) {
        require(analysisHistoryLimit > 0) { "Analysis history limit must be positive" }
        saveMemory(
            context = context,
            toolHandler = toolHandler,
            conversationHistory = conversationHistory,
            content = content,
            aiService = aiService,
            profileIdOverride = profileIdOverride,
            analysisHistoryLimit = analysisHistoryLimit,
            propagateAnalysisFailure = true,
            sourceReference = sourceReference,
        )
    }

    /** Rebuild entry point that reports a failed analysis to the caller. */
    suspend fun saveMemoryWindowNow(
        context: Context,
        toolHandler: AIToolHandler,
        conversationHistory: List<Pair<String, String>>,
        content: String,
        aiService: AIService,
        profileIdOverride: String?,
        analysisHistoryLimit: Int,
    ) {
        require(analysisHistoryLimit > 0) { "Analysis history limit must be positive" }
        ensureInitialized(context)
        saveMemory(
            context = context,
            toolHandler = toolHandler,
            conversationHistory = conversationHistory,
            content = content,
            aiService = aiService,
            profileIdOverride = profileIdOverride,
            analysisHistoryLimit = analysisHistoryLimit,
            propagateAnalysisFailure = true,
        )
    }

    private fun ensureInitialized(context: Context) {
        if (!isInitialized) {
            initialize(context)
        }
    }

    /**
     * 查询未分类记忆并批量调用 AI 进行分类
     */
    private suspend fun autoCategorizeMemories(context: Context, aiService: AIService) {
        mutex.withLock {
            val profileId = preferencesManager.activeMemorySpaceIdFlow.first()
            val memoryRepository = MemoryRepository(context, profileId)
            
            // 使用 searchMemories("") 获取所有记忆，然后过滤未分类的
            val allMemories = memoryRepository.searchMemories("")
            val uncategorizedMemories = allMemories.filter { memory ->
                memory.folderPath.isNullOrEmpty()
            }
            
            if (uncategorizedMemories.isEmpty()) {
                AppLogger.d(TAG, "没有未分类的记忆，跳过自动分类")
                return@withLock
            }
            
            AppLogger.d(TAG, "找到 ${uncategorizedMemories.size} 条未分类记忆，开始批量分类...")
            
            // 获取现有文件夹列表
            val existingFolders = memoryRepository.getAllFolderPaths()
            
            // 分批处理（每批10条）
            val batches = uncategorizedMemories.chunked(10)
            batches.forEachIndexed { batchIndex: Int, batch: List<Memory> ->
                try {
                    AppLogger.d(TAG, "处理第 ${batchIndex + 1} 批记忆（共 ${batch.size} 条）...")
                    categorizeBatch(context, batch, existingFolders, memoryRepository, aiService)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "处理第 ${batchIndex + 1} 批记忆失败", e)
                }
            }
            
            AppLogger.d(TAG, "自动分类完成")
        }
    }

    /**
     * 使用 AI 为一批记忆分类
     */
    private suspend fun categorizeBatch(
        context: Context,
        memories: List<Memory>,
        existingFolders: List<String>,
        repository: MemoryRepository,
        aiService: AIService
    ) {
        val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
        val memoriesDigest = memories.joinToString("\n") { "- title: ${it.title}, content: ${it.content.take(100)}..." }
        val systemPrompt = FunctionalPrompts.buildMemoryAutoCategorizePrompt(
            existingFolders = existingFolders,
            memoriesDigest = memoriesDigest,
            useEnglish = useEnglish
        )

        val userMessage = FunctionalPrompts.memoryAutoCategorizeUserMessage(useEnglish)
            val messages = listOf(Pair("system", systemPrompt), Pair("user", userMessage)).toPromptTurns()
        val result = StringBuilder()
        
        withContext(Dispatchers.IO) {
            val stream =
                aiService.sendMessage(
                    context = context,
                    chatHistory = messages
                )
            stream.collect { content -> result.append(content) }
        }
        
        // 更新 token 统计
        apiPreferences?.updateTokensForProviderModel(
            aiService.providerModel,
            aiService.inputTokenCount,
            aiService.outputTokenCount,
            aiService.cachedInputTokenCount
        )
        
        // Update request count
        apiPreferences?.incrementRequestCountForProviderModel(aiService.providerModel)
        
        // 解析 AI 返回的 JSON 并更新记忆
        parseAndApplyCategorization(result.toString(), memories, repository)
    }

    /**
     * 解析 AI 返回的分类结果并更新记忆
     */
    private suspend fun parseAndApplyCategorization(
        jsonString: String,
        memories: List<Memory>,
        repository: MemoryRepository
    ) {
        try {
            val cleanJson = ChatUtils.extractJsonArray(jsonString)
            if (cleanJson.isEmpty() || !cleanJson.startsWith("[")) return
            
            val jsonArray = JSONArray(cleanJson)
            val titleToFolderMap = mutableMapOf<String, String>()
            
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val title = obj.getString("title")
                val folder = obj.getString("folder")
                titleToFolderMap[title] = folder
            }
            
            // 为每个记忆更新分类和重新生成 embedding
            memories.forEach { memory ->
                val newFolder = titleToFolderMap[memory.title]
                if (newFolder != null) {
                    AppLogger.d(TAG, "更新记忆 '${memory.title}' 的分类为: $newFolder")
                    
                    // 直接调用 updateMemory，它会自动重新生成 embedding
                    repository.updateMemory(
                        memory = memory,
                        newTitle = memory.title,
                        newContent = memory.content,
                        newFolderPath = newFolder
                    )
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "解析分类结果失败: $jsonString", e)
        }
    }

    /**
     * Analyzes conversation and saves it as a structured Memory graph.
     */
    private suspend fun saveMemory(
            context: Context,
            toolHandler: AIToolHandler,
            conversationHistory: List<Pair<String, String>>,
            content: String,
            aiService: AIService,
            profileIdOverride: String? = null,
            analysisHistoryLimit: Int,
            propagateAnalysisFailure: Boolean = false,
            sourceReference: String = "memory_analysis",
    ) {
        mutex.withLock {
            val profileId = profileIdOverride ?: preferencesManager.activeMemorySpaceIdFlow.first()
            val memoryRepository = MemoryRepository(context, profileId)

            // Tool output and reasoning are execution traces, not durable memory facts.
            val prunedContent =
                ChatUtils.removeThinkingContent(
                    ChatUtils.stripGeminiThoughtSignatureMeta(
                        pruneToolResultContent(context, content)
                    )
                )

            // Process conversation history: remove system messages and clean user messages
            val processedHistory = conversationHistory
                .filter { it.first != "system" }
                .map { (role, msgContent) ->
                    val cleanedContent = if (role == "user") {
                        msgContent.replace(Regex("<memory>.*?</memory>", RegexOption.DOT_MATCHES_ALL), "").trim()
                    } else {
                        msgContent
                    }
                    role to ChatUtils.removeThinkingContent(
                        ChatUtils.stripGeminiThoughtSignatureMeta(
                            pruneToolResultContent(context, cleanedContent)
                        )
                    )
                }

            if (processedHistory.isEmpty()) {
                AppLogger.w(TAG, "处理后的会話历史为空，跳过保存记忆")
                return@withLock
            }

            val query = processedHistory.lastOrNull { it.first == "user" }?.second ?: ""
            if (query.isEmpty()) {
                AppLogger.w(TAG, "未找到用户查询消息，跳过保存")
                return@withLock
            }

            // Generate the graph analysis from the conversation
            val analysis = generateAnalysis(
                context = context,
                aiService = aiService,
                query = ConversationAuditRedactor.redactText(query).value,
                solution = ConversationAuditRedactor.redactText(prunedContent).value,
                conversationHistory = processedHistory.map { (role, text) -> role to ConversationAuditRedactor.redactText(text).value },
                memoryRepository = memoryRepository,
                profileId = profileId,
                analysisHistoryLimit = analysisHistoryLimit,
                propagateFailure = propagateAnalysisFailure,
            )

            // If analysis is empty (trivial conversation), abort early.
            if (hasNoMemoryOperations(analysis)) {
                AppLogger.d(TAG, "分析结果为空，判断为无需记忆的对话，跳过保存。")
                return@withLock
            }

            val reviewMode = MemorySearchSettingsPreferences(context, profileId).loadAutoExtractReviewMode()
            val reviewFirst = reviewMode == MemorySearchSettingsPreferences.REVIEW_MODE_REVIEW_FIRST
            val governance = memoryRepository.governanceStore

            /** 仅匹配活跃、非文档、普通 memory 类型，绝不允许后台提取按同名跨类型覆写日记或知识文档。 */
            suspend fun findUniqueActiveOrdinaryMemory(title: String): Memory? {
                val matches = memoryRepository.findMemoriesByTitle(title).filter {
                    !it.archived && !it.isDocumentNode && MemoryLibraryPolicy.kind(it) == MemoryLibraryPolicy.MEMORY
                }
                return matches.singleOrNull()
            }

            fun enqueueProposalSafely(proposal: MemoryProposal): Boolean {
                val enqueued = governance.enqueueProposal(proposal) ?: return false
                governance.recordActivity(
                    MemoryActivityEvent(
                        type = MemoryActivityType.PROPOSAL_CREATED,
                        targetUuid = enqueued.targetUuid,
                        targetTitle = enqueued.proposedTitle,
                        summary = enqueued.reason.ifBlank { enqueued.proposedContent.take(100) },
                        origin = MemoryCognitivePolicy.ORIGIN_CHAT_EXTRACTED,
                        sourceRef = enqueued.sourceRef,
                        proposalId = enqueued.proposalId,
                        reversible = false,
                    )
                )
                return true
            }

            // Create a map to track committed memories for linking
            val createdMemories = mutableMapOf<String, Memory>()
            var proposalsQueued = 0

            // 1. Merges ALWAYS route to user review proposals — never silently archive/merge existing memories in background.
            if (analysis.mergedEntities.isNotEmpty()) {
                AppLogger.d(TAG, "将 ${analysis.mergedEntities.size} 组自动合并建议提交至待确认队列")
                analysis.mergedEntities.forEach { merge ->
                    val resolvedSources = merge.sourceTitles.distinct().mapNotNull { findUniqueActiveOrdinaryMemory(it) }
                    if (resolvedSources.size >= 2) {
                        val safeTitle = ConversationAuditRedactor.redactText(merge.newTitle.trim()).value
                        val safeContent = ConversationAuditRedactor.redactText(merge.newContent.trim()).value
                        val fp = MemoryLibraryPolicy.digest("merge|$sourceReference|${resolvedSources.map { it.uuid }.sorted().joinToString(",")}|$safeTitle|$safeContent")
                        if (enqueueProposalSafely(
                                MemoryProposal(
                                    action = MemoryProposalAction.MERGE,
                                    proposedTitle = safeTitle,
                                    proposedContent = safeContent,
                                    proposedFolderPath = merge.folderPath,
                                    proposedTags = merge.newTags,
                                    mergeSourceUuids = resolvedSources.map { it.uuid },
                                    mergeSourceTitles = resolvedSources.map { it.title },
                                    reason = ConversationAuditRedactor.redactText(merge.reason).value,
                                    sourceRef = sourceReference,
                                    evidenceFingerprint = fp,
                                )
                            )
                        ) {
                            proposalsQueued++
                        }
                    }
                }
            }

            // 2. Updates ALWAYS route to user review proposals with target UUID + revision snapshot (no silent overwrite).
            if (analysis.updatedEntities.isNotEmpty()) {
                AppLogger.d(TAG, "将 ${analysis.updatedEntities.size} 项自动更新建议提交至待确认队列")
                analysis.updatedEntities.forEach { update ->
                    val memoryToUpdate = findUniqueActiveOrdinaryMemory(update.titleToUpdate)
                    if (memoryToUpdate != null) {
                        val safeContent = ConversationAuditRedactor.redactText(update.newContent.trim()).value
                        if (safeContent == memoryToUpdate.content.trim()) {
                            createdMemories[memoryToUpdate.title] = memoryToUpdate
                            return@forEach
                        }
                        val snap = MemoryCognitivePolicy.read(memoryToUpdate)
                        val fp = MemoryLibraryPolicy.digest("update|$sourceReference|${memoryToUpdate.uuid}|$safeContent")
                        if (enqueueProposalSafely(
                                MemoryProposal(
                                    action = MemoryProposalAction.SUPERSEDE,
                                    proposedTitle = memoryToUpdate.title,
                                    proposedContent = safeContent,
                                    proposedCategory = MemoryLibraryPolicy.category(memoryToUpdate),
                                    proposedFolderPath = memoryToUpdate.folderPath.orEmpty(),
                                    proposedCredibility = update.newCredibility ?: memoryToUpdate.credibility,
                                    proposedImportance = update.newImportance ?: memoryToUpdate.importance,
                                    targetUuid = memoryToUpdate.uuid,
                                    targetTitle = memoryToUpdate.title,
                                    targetContentSnapshot = memoryToUpdate.content,
                                    targetRevision = snap.revision,
                                    reason = ConversationAuditRedactor.redactText(update.reason).value,
                                    sourceRef = sourceReference,
                                    evidenceFingerprint = fp,
                                )
                            )
                        ) {
                            proposalsQueued++
                        }
                    }
                }
            }

            AppLogger.d(
                TAG,
                "AI分析结果 - 主要事件: ${analysis.mainProblem != null}, 实体: ${analysis.extractedEntities.size}, 链接: ${analysis.links.size}, reviewFirst=$reviewFirst"
            )

            try {
                // 3. Main problem memory: never silently overwrite existing memory across folders/kinds.
                val mainProblemMemory = analysis.mainProblem?.let { mainProblem ->
                    val safeTitle = ConversationAuditRedactor.redactText(mainProblem.title.trim()).value
                    val safeContent = ConversationAuditRedactor.redactText(mainProblem.content.trim()).value
                    val existingMemory = findUniqueActiveOrdinaryMemory(safeTitle)
                    when {
                        existingMemory != null && existingMemory.content.trim() == safeContent -> existingMemory
                        existingMemory != null -> {
                            val snap = MemoryCognitivePolicy.read(existingMemory)
                            val fp = MemoryLibraryPolicy.digest("main_update|$sourceReference|${existingMemory.uuid}|$safeContent")
                            if (enqueueProposalSafely(
                                    MemoryProposal(
                                        action = MemoryProposalAction.SUPERSEDE,
                                        proposedTitle = safeTitle,
                                        proposedContent = safeContent,
                                        proposedCategory = "event",
                                        proposedFolderPath = existingMemory.folderPath.orEmpty().ifBlank { mainProblem.folderPath },
                                        proposedTags = mainProblem.tags,
                                        proposedImportance = 0.8f,
                                        proposedCredibility = 0.9f,
                                        targetUuid = existingMemory.uuid,
                                        targetTitle = existingMemory.title,
                                        targetContentSnapshot = existingMemory.content,
                                        targetRevision = snap.revision,
                                        reason = "对话提取发现同名主题有更新结论",
                                        sourceRef = sourceReference,
                                        evidenceFingerprint = fp,
                                    )
                                )
                            ) {
                                proposalsQueued++
                            }
                            null
                        }
                        reviewFirst -> {
                            val fp = MemoryLibraryPolicy.digest("create|$sourceReference|$safeTitle|$safeContent")
                            if (enqueueProposalSafely(
                                    MemoryProposal(
                                        action = MemoryProposalAction.CREATE,
                                        proposedTitle = safeTitle,
                                        proposedContent = safeContent,
                                        proposedCategory = "event",
                                        proposedFolderPath = mainProblem.folderPath,
                                        proposedTags = mainProblem.tags,
                                        proposedImportance = 0.8f,
                                        proposedCredibility = 0.9f,
                                        reason = "对话核心事件提取",
                                        sourceRef = sourceReference,
                                        evidenceFingerprint = fp,
                                    )
                                )
                            ) {
                                proposalsQueued++
                            }
                            null
                        }
                        else -> {
                            memoryRepository.createMemory(
                                title = safeTitle,
                                content = safeContent,
                                source = sourceReference,
                                folderPath = mainProblem.folderPath,
                                tags = mainProblem.tags,
                                importance = 0.8f,
                                credibility = 0.9f,
                                category = "event",
                                origin = MemoryCognitivePolicy.ORIGIN_CHAT_EXTRACTED,
                                evidenceRef = sourceReference,
                            )
                        }
                    }
                }
                mainProblemMemory?.let {
                    createdMemories[it.title] = it
                }

                // 4. Process entities safely with UUID-bound dedup and review gating
                analysis.extractedEntities.forEach { entity ->
                    val safeTitle = ConversationAuditRedactor.redactText(entity.title.trim()).value
                    val safeContent = ConversationAuditRedactor.redactText(entity.content.trim()).value
                    var memory: Memory? = null

                    if (!entity.aliasFor.isNullOrBlank()) {
                        memory = createdMemories[entity.aliasFor] ?: findUniqueActiveOrdinaryMemory(entity.aliasFor)
                    }

                    // 失败重试或已有相同正文时直接复用，绝不重复插入或覆盖异构条目
                    if (memory == null) {
                        memory = memoryRepository.findMemoriesByTitle(safeTitle).firstOrNull {
                            !it.archived && !it.isDocumentNode &&
                                MemoryLibraryPolicy.kind(it) == MemoryLibraryPolicy.MEMORY &&
                                it.content.trim() == safeContent
                        }
                    }

                    if (memory == null) {
                        val sameTitleConflict = findUniqueActiveOrdinaryMemory(safeTitle)
                        if (sameTitleConflict != null) {
                            val snap = MemoryCognitivePolicy.read(sameTitleConflict)
                            val fp = MemoryLibraryPolicy.digest("entity_update|$sourceReference|${sameTitleConflict.uuid}|$safeContent")
                            if (enqueueProposalSafely(
                                    MemoryProposal(
                                        action = MemoryProposalAction.SUPERSEDE,
                                        proposedTitle = safeTitle,
                                        proposedContent = safeContent,
                                        proposedCategory = MemoryLibraryPolicy.category(sameTitleConflict),
                                        proposedFolderPath = sameTitleConflict.folderPath.orEmpty().ifBlank { entity.folderPath },
                                        proposedTags = entity.tags,
                                        targetUuid = sameTitleConflict.uuid,
                                        targetTitle = sameTitleConflict.title,
                                        targetContentSnapshot = sameTitleConflict.content,
                                        targetRevision = snap.revision,
                                        reason = "对话提取发现已有记忆的新补充",
                                        sourceRef = sourceReference,
                                        evidenceFingerprint = fp,
                                    )
                                )
                            ) {
                                proposalsQueued++
                            }
                        } else if (reviewFirst) {
                            val fp = MemoryLibraryPolicy.digest("create|$sourceReference|$safeTitle|$safeContent")
                            if (enqueueProposalSafely(
                                    MemoryProposal(
                                        action = MemoryProposalAction.CREATE,
                                        proposedTitle = safeTitle,
                                        proposedContent = safeContent,
                                        proposedFolderPath = entity.folderPath,
                                        proposedTags = entity.tags,
                                        reason = "对话提取的长期记忆候选",
                                        sourceRef = sourceReference,
                                        evidenceFingerprint = fp,
                                    )
                                )
                            ) {
                                proposalsQueued++
                            }
                        } else {
                            memory = runCatching {
                                memoryRepository.createMemory(
                                    title = safeTitle,
                                    content = safeContent,
                                    source = sourceReference,
                                    folderPath = entity.folderPath,
                                    tags = entity.tags,
                                    origin = MemoryCognitivePolicy.ORIGIN_CHAT_EXTRACTED,
                                    evidenceRef = sourceReference,
                                )
                            }.getOrNull()
                        }
                    }

                    if (memory != null) {
                        createdMemories[entity.title] = memory
                    }
                }

                // 5. Create links between committed memories only
                analysis.links.forEach { link ->
                    val source = createdMemories[link.sourceTitle]
                        ?: findUniqueActiveOrdinaryMemory(link.sourceTitle)
                    val target = createdMemories[link.targetTitle]
                        ?: findUniqueActiveOrdinaryMemory(link.targetTitle)
                    if (source != null && target != null && source.id != target.id) {
                        memoryRepository.linkMemories(source, target, link.type, weight = link.weight, description = link.description)
                    }
                }

                AppLogger.d(TAG, "对话记忆提取完成: committed=${createdMemories.size}, proposalsQueued=$proposalsQueued")

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "保存记忆图谱失败", e)
                if (propagateAnalysisFailure) {
                    throw e
                }
            }
        }
    }

    /**
     * Generates a structured analysis of the conversation for graph creation.
     */
    private suspend fun generateAnalysis(
        context: Context,
        aiService: AIService,
        query: String,
        solution: String,
        conversationHistory: List<Pair<String, String>>,
        memoryRepository: MemoryRepository,
        profileId: String,
        analysisHistoryLimit: Int,
        propagateFailure: Boolean,
    ): ParsedAnalysis {
        try {
            val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
            // --- Hybrid Strategy: Local rough search + LLM final decision ---
            // 1. Use a compact search query (question-focused) for rough candidate selection.
            val contextQuery = buildCandidateSearchQuery(query, solution, conversationHistory)
            val memorySearchSettings = MemorySearchSettingsPreferences(context, profileId)
            val searchConfig = memorySearchSettings.load()
            val memoryExtractionCustomRules =
                memorySearchSettings.loadMemoryExtractionCustomRules()
            val candidateMemories = memoryRepository.searchMemories(
                query = contextQuery,
                scoreMode = searchConfig.scoreMode,
                keywordWeight = searchConfig.keywordWeight,
                tagWeight = searchConfig.tagWeight,
                semanticWeight = searchConfig.vectorWeight,
                edgeWeight = searchConfig.edgeWeight,
                libraryKind = "memory"
            ).take(15)

            AppLogger.d(
                TAG,
                "候选记忆检索完成: count=${candidateMemories.size}, " +
                    "mode=${searchConfig.scoreMode}, " +
                    "keywordWeight=${searchConfig.keywordWeight}, tagWeight=${searchConfig.tagWeight}, vectorWeight=${searchConfig.vectorWeight}, edgeWeight=${searchConfig.edgeWeight}, " +
                    "searchQueryLen=${contextQuery.length}"
            )
            // 2. Proactively find duplicates among candidates and instruct LLM to merge them
            val duplicatesPromptPart = findAndDescribeDuplicates(candidateMemories, memoryRepository, useEnglish)

            val existingMemoriesPrompt = if (candidateMemories.isNotEmpty()) {
                FunctionalPrompts.knowledgeGraphExistingMemoriesPrefix(useEnglish) +
                    candidateMemories.joinToString("\n") { "- \"${it.title}\": ${it.content.take(150).replace("\n", " ")}..." }
            } else {
                FunctionalPrompts.knowledgeGraphNoExistingMemoriesMessage(useEnglish)
            }

            // 获取现有文件夹列表
            val existingFolders = memoryRepository.getAllFolderPaths()
            val existingFoldersPrompt = FunctionalPrompts.knowledgeGraphExistingFoldersPrompt(
                existingFolders = existingFolders,
                useEnglish = useEnglish
            )

            val systemPrompt = FunctionalPrompts.buildKnowledgeGraphExtractionPrompt(
                duplicatesPromptPart = duplicatesPromptPart,
                existingMemoriesPrompt = existingMemoriesPrompt,
                existingFoldersPrompt = existingFoldersPrompt,
                useEnglish = useEnglish,
                memoryExtractionCustomRules = memoryExtractionCustomRules
            )

            val analysisMessage = buildAnalysisMessage(
                context = context,
                query = ConversationAuditRedactor.redactText(query).value,
                solution = solution,
                conversationHistory = conversationHistory,
                useEnglish = useEnglish,
                historyLimit = analysisHistoryLimit,
            )
            val messages = listOf(Pair("system", systemPrompt), Pair("user", analysisMessage)).toPromptTurns()
            val result = StringBuilder()

            withContext(Dispatchers.IO) {
                val stream =
                    aiService.sendMessage(
                        context = context,
                        chatHistory = messages
                    )
                stream.collect { content -> result.append(content) }
            }

            apiPreferences?.updateTokensForProviderModel(
                    aiService.providerModel,
                    aiService.inputTokenCount,
                    aiService.outputTokenCount,
                    aiService.cachedInputTokenCount
            )
            
            // Update request count
            apiPreferences?.incrementRequestCountForProviderModel(aiService.providerModel)

            return parseAnalysisResult(ChatUtils.removeThinkingContent(result.toString()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "生成分析失败", e)
            if (propagateFailure) {
                throw e
            }
            return ParsedAnalysis(null)
        }
    }

    private fun buildCandidateSearchQuery(
        query: String,
        solution: String,
        conversationHistory: List<Pair<String, String>>,
    ): String {
        val coreQuestion = extractCoreQuestionText(query)
        val fallbackQuestion = normalizeCandidateSearchText(query, maxLen = 800)

        val selectedQuestion = if (coreQuestion.isNotBlank()) coreQuestion else fallbackQuestion
        val conciseSolution = normalizeCandidateSearchText(solution, maxLen = 180)
        val recentWindowContext = normalizeCandidateSearchText(
            raw = conversationHistory.takeLast(12).joinToString("\n") { (_, content) -> content },
            maxLen = 1200,
        )

        // Short final questions need bounded window context to retrieve the right memory domain.
        return listOf(selectedQuestion, conciseSolution, recentWindowContext)
            .filter(String::isNotBlank)
            .joinToString("\n")
    }

    private fun extractCoreQuestionText(rawQuery: String): String {
        val compact = rawQuery.replace("\r\n", "\n")

        val cn = Regex("(?s)问题\\s*[：:]\\s*(.+?)(?:\\n\\s*解决方案\\s*[：:]|\\z)")
            .find(compact)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()

        val en = Regex("(?s)Question\\s*:\\s*(.+?)(?:\\n\\s*Solution\\s*:|\\z)")
            .find(compact)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()

        val selected = when {
            !cn.isNullOrBlank() -> cn
            !en.isNullOrBlank() -> en
            else -> compact
        }

        val filtered = selected
            .lineSequence()
            .filterNot { it.trimStart().startsWith("历史记录:") }
            .filterNot { it.trimStart().startsWith("History:") }
            .joinToString("\n")

        return normalizeCandidateSearchText(filtered, maxLen = 500)
    }

    private fun normalizeCandidateSearchText(raw: String, maxLen: Int): String {
        return raw
            .replace(ChatMarkupRegex.toolTag, " ")
            .replace(ChatMarkupRegex.toolSelfClosingTag, " ")
            .replace(ChatMarkupRegex.toolResultTag, " ")
            .replace(ChatMarkupRegex.toolResultSelfClosingTag, " ")
            .replace(ChatMarkupRegex.statusTag, " ")
            .replace(ChatMarkupRegex.statusSelfClosingTag, " ")
            .replace(ChatMarkupRegex.thinkTag, " ")
            .replace(ChatMarkupRegex.thinkSelfClosingTag, " ")
            .replace(ChatMarkupRegex.searchTag, " ")
            .replace(ChatMarkupRegex.searchSelfClosingTag, " ")
            .replace(Regex("https?://\\S+"), " ")
            .replace(Regex("[`*_#>]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxLen)
    }

    /**
     * Finds duplicates within a list of candidate memories and creates a prompt instruction for the LLM.
     */
    private suspend fun findAndDescribeDuplicates(candidateMemories: List<Memory>, memoryRepository: MemoryRepository, useEnglish: Boolean): String {
        val titles = candidateMemories.map { it.title }.distinct()
        val duplicatesFound = mutableListOf<String>()

        for (title in titles) {
            val memoriesWithSameTitle = memoryRepository.findMemoriesByTitle(title)
            if (memoriesWithSameTitle.size > 1) {
                duplicatesFound.add(
                    FunctionalPrompts.knowledgeGraphDuplicateTitleInstruction(
                        title = title,
                        count = memoriesWithSameTitle.size,
                        useEnglish = useEnglish
                    )
                )
            }
        }

        return if (duplicatesFound.isNotEmpty()) {
            FunctionalPrompts.knowledgeGraphDuplicateHeader(useEnglish) + duplicatesFound.joinToString("\n") + "\n"
        } else {
            ""
        }
    }

    private fun buildAnalysisMessage(
            context: Context,
            query: String,
            solution: String,
            conversationHistory: List<Pair<String, String>>,
            useEnglish: Boolean,
            historyLimit: Int,
    ): String {
        val messageBuilder = StringBuilder()
        if (useEnglish) {
            messageBuilder.appendLine("Question:")
            messageBuilder.appendLine(query)
            messageBuilder.appendLine()
            messageBuilder.appendLine("Solution:")
            messageBuilder.appendLine(solution.take(3000))
            messageBuilder.appendLine()
        } else {
            messageBuilder.appendLine(context.getString(R.string.memory_analysis_question))
            messageBuilder.appendLine(query)
            messageBuilder.appendLine()
            messageBuilder.appendLine(context.getString(R.string.memory_analysis_solution))
            messageBuilder.appendLine(solution.take(3000))
            messageBuilder.appendLine()
        }
        val recentHistory = conversationHistory.takeLast(historyLimit)
        if (recentHistory.isNotEmpty()) {
            messageBuilder.appendLine(if (useEnglish) "History:" else context.getString(R.string.memory_analysis_history))
            recentHistory.forEachIndexed { index, (role, content) ->
                messageBuilder.appendLine("#${index + 1} $role: ${content.take(4000)}")
            }
        }
        return messageBuilder.toString()
    }

    /**
     * Parses the JSON response from the AI into a ParsedAnalysis object.
     */
    /** Parses the object-based memory graph protocol returned by the AI. */
    internal fun parseAnalysisResult(jsonString: String): ParsedAnalysis {
        val cleanJson = ChatUtils.extractJson(jsonString)
        require(cleanJson.isNotEmpty() && cleanJson.startsWith("{")) {
            "Memory analysis must return a JSON object"
        }
        if (cleanJson == "{}") return ParsedAnalysis(null)

        val json = JSONObject(cleanJson)

        return ParsedAnalysis(
            mainProblem = json.requiredNullableObject("main")?.toParsedEntity("main", aliasAllowed = false),
            extractedEntities = json.requiredObjectArray("new").mapIndexed { index, entity ->
                entity.toParsedEntity("new[$index]", aliasAllowed = true)
            },
            updatedEntities = json.requiredObjectArray("update").mapIndexed { index, update ->
                update.toParsedUpdate("update[$index]")
            },
            mergedEntities = json.requiredObjectArray("merge").mapIndexed { index, merge ->
                merge.toParsedMerge("merge[$index]")
            },
            links = json.requiredObjectArray("links").mapIndexed { index, link ->
                link.toParsedLink("links[$index]")
            },
        )
    }

    private fun JSONObject.requiredNullableObject(key: String): JSONObject? = when {
        !has(key) -> throw IllegalArgumentException("Missing required field: $key")
        isNull(key) -> null
        else -> getJSONObject(key)
    }

    private fun JSONObject.requiredObjectArray(key: String): List<JSONObject> {
        require(has(key)) { "Missing required field: $key" }
        val values = getJSONArray(key)
        return List(values.length()) { index -> values.getJSONObject(index) }
    }

    private fun JSONObject.optionalString(key: String): String? = when {
        !has(key) || isNull(key) -> null
        else -> getString(key).takeIf { it.isNotBlank() }
    }

    private fun JSONObject.requiredString(key: String, context: String): String =
        getString(key).takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("$context.$key must not be blank")

    private fun JSONObject.requiredStringArray(key: String, context: String): List<String> {
        val values = getJSONArray(key)
        return List(values.length()) { index ->
            values.getString(index).takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("$context.$key[$index] must not be blank")
        }
    }

    private fun JSONObject.optionalUnitFloat(key: String, context: String): Float? {
        if (!has(key) || isNull(key)) return null
        val value = getDouble(key).toFloat()
        require(value in 0f..1f) { "$context.$key must be between 0.0 and 1.0" }
        return value
    }

    private fun JSONObject.toParsedEntity(context: String, aliasAllowed: Boolean): ParsedEntity =
        ParsedEntity(
            title = requiredString("title", context),
            content = requiredString("content", context),
            tags = requiredStringArray("tags", context),
            aliasFor = if (aliasAllowed) optionalString("alias_for") else null,
            folderPath = requiredString("folder_path", context),
        )

    private fun JSONObject.toParsedUpdate(context: String): ParsedUpdate =
        ParsedUpdate(
            titleToUpdate = requiredString("title", context),
            newContent = requiredString("content", context),
            reason = requiredString("reason", context),
            newCredibility = optionalUnitFloat("credibility", context),
            newImportance = optionalUnitFloat("importance", context),
        )

    private fun JSONObject.toParsedMerge(context: String): ParsedMerge =
        ParsedMerge(
            sourceTitles = requiredStringArray("source_titles", context),
            newTitle = requiredString("title", context),
            newContent = requiredString("content", context),
            newTags = requiredStringArray("tags", context),
            folderPath = requiredString("folder_path", context),
            reason = requiredString("reason", context),
        )

    private fun JSONObject.toParsedLink(context: String): ParsedLink =
        ParsedLink(
            sourceTitle = requiredString("source", context),
            targetTitle = requiredString("target", context),
            type = requiredString("type", context),
            description = requiredString("description", context),
            weight = requireNotNull(optionalUnitFloat("weight", context)) {
                "$context.weight is required"
            },
        )

    /**
     * Replaces the content of <tool_result> tags with a placeholder to reduce token count.
     */
    private fun pruneToolResultContent(context: Context, message: String): String {
        return ChatMarkupRegex.pruneToolResultContentPattern.replace(message) { matchResult ->
            val attributes = matchResult.groupValues[1]
            context.getString(R.string.memory_tool_result_pruned, attributes)
        }
    }

}
