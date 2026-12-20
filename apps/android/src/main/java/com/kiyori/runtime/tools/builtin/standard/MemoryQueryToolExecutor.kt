package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.MemoryLinkQueryResultData
import com.ai.assistance.operit.core.tools.MemoryLinkResultData
import com.ai.assistance.operit.core.tools.MemoryQueryResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.ToolExecutor
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Executes queries against the AI's memory graph and the explicit user.md update tool.
 */
class MemoryQueryToolExecutor(private val context: Context) : ToolExecutor {

    companion object {
        private const val TAG = "MemoryQueryToolExecutor"
        private const val MAX_QUERY_SNAPSHOTS_PER_PROFILE = 32
        private const val DEFAULT_RELEVANCE_THRESHOLD = 0.0
        /** 列表结果只带摘要；超出部分由模型按 UUID 再取，避免一次返回大量 token。 */
        private const val PREVIEW_CONTENT_CHARS = 600

        private data class QuerySnapshotState(
            val id: String,
            val seenMemoryIds: MutableSet<Long> = ConcurrentHashMap.newKeySet<Long>(),
            val lock: Any = Any(),
            @Volatile var lastAccessAtMs: Long = System.currentTimeMillis()
        )

        private val querySnapshotsByProfile =
            ConcurrentHashMap<String, ConcurrentHashMap<String, QuerySnapshotState>>()
    }

    private val memoryRepositories = ConcurrentHashMap<String, MemoryRepository>()
    private val settingsRepositories = ConcurrentHashMap<String, MemorySearchSettingsPreferences>()

    private suspend fun resolveGlobalActiveProfileId(): String =
        preferencesManager.activeMemorySpaceIdFlow.first()

    /**
     * 宿主运行时身份优先于工具参数传入的 `caller_card_id`：
     * 若当前处于受管运行时上下文且显式传入了不同的角色 ID，拒绝跨角色越权访问。
     */
    private fun resolveCallerCardId(tool: AITool): String? {
        val runtimeCallerCardId = ToolExecutionManager.currentToolRuntimeContext()
            ?.callerCardId
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val explicitCallerCardId =
            tool.parameters
                .find { it.name == "caller_card_id" }
                ?.value
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        if (runtimeCallerCardId != null) {
            if (explicitCallerCardId != null && explicitCallerCardId != runtimeCallerCardId) {
                throw SecurityException(
                    "POLICY_DENIED: caller_card_id does not match the active runtime role identity."
                )
            }
            return runtimeCallerCardId
        }
        return explicitCallerCardId
    }

    private suspend fun resolveRoleCardProfileId(callerCardId: String?): String? {
        val resolvedCardId = callerCardId?.takeIf { it.isNotBlank() } ?: return null
        val characterCard = CharacterCardManager.getInstance(context).getCharacterCard(resolvedCardId)
        val bindingMode =
            CharacterCardMemoryProfileBindingMode.normalize(characterCard.memoryProfileBindingMode)
        val boundProfileId = characterCard.memoryProfileId?.takeIf { it.isNotBlank() }
        return if (
            bindingMode == CharacterCardMemoryProfileBindingMode.FIXED_PROFILE &&
            boundProfileId != null
        ) {
            boundProfileId
        } else {
            null
        }
    }

    private suspend fun resolveActiveProfileId(tool: AITool): String {
        return resolveRoleCardProfileId(resolveCallerCardId(tool))
            ?: resolveGlobalActiveProfileId()
    }

    private fun getMemoryRepository(profileId: String): MemoryRepository =
        memoryRepositories.computeIfAbsent(profileId) { MemoryRepository(context, it) }

    private fun getMemorySearchSettingsPreferences(profileId: String): MemorySearchSettingsPreferences =
        settingsRepositories.computeIfAbsent(profileId) { MemorySearchSettingsPreferences(context, it) }

    private fun getQuerySnapshotStore(profileId: String): ConcurrentHashMap<String, QuerySnapshotState> {
        return querySnapshotsByProfile.computeIfAbsent(profileId) { ConcurrentHashMap() }
    }

    private fun getOrCreateQuerySnapshot(profileId: String, requestedSnapshotId: String?): Pair<QuerySnapshotState, Boolean> {
        val store = getQuerySnapshotStore(profileId)
        val now = System.currentTimeMillis()

        if (requestedSnapshotId == null) {
            while (true) {
                val generatedSnapshot = QuerySnapshotState(
                    id = UUID.randomUUID().toString(),
                    lastAccessAtMs = now
                )
                if (store.putIfAbsent(generatedSnapshot.id, generatedSnapshot) == null) {
                    trimOldSnapshots(store)
                    return generatedSnapshot to true
                }
            }
        }

        store[requestedSnapshotId]?.let { existingSnapshot ->
            existingSnapshot.lastAccessAtMs = now
            return existingSnapshot to false
        }

        val requestedSnapshot = QuerySnapshotState(
            id = requestedSnapshotId,
            lastAccessAtMs = now
        )
        val existingSnapshot = store.putIfAbsent(requestedSnapshotId, requestedSnapshot)
        val resolvedSnapshot = existingSnapshot ?: requestedSnapshot
        val snapshotCreated = existingSnapshot == null
        resolvedSnapshot.lastAccessAtMs = now
        if (snapshotCreated) {
            trimOldSnapshots(store)
        }
        return resolvedSnapshot to snapshotCreated
    }

    private fun trimOldSnapshots(store: ConcurrentHashMap<String, QuerySnapshotState>) {
        if (store.size <= MAX_QUERY_SNAPSHOTS_PER_PROFILE) {
            return
        }
        val overflow = store.size - MAX_QUERY_SNAPSHOTS_PER_PROFILE
        store.values
            .sortedBy { it.lastAccessAtMs }
            .take(overflow)
            .forEach { stale ->
                store.remove(stale.id, stale)
            }
    }

    private fun parseTimeBoundary(value: String?, isEnd: Boolean): Long? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val timezone = TimeZone.getDefault()

        fun parseExact(pattern: String): Date? {
            val formatter = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = timezone
            }
            val position = ParsePosition(0)
            val parsed = formatter.parse(trimmed, position)
            return if (parsed != null && position.index == trimmed.length) parsed else null
        }

        parseExact("yyyy-MM-dd HH:mm")?.let { parsed ->
            return Calendar.getInstance(timezone).apply {
                time = parsed
                set(Calendar.SECOND, if (isEnd) 59 else 0)
                set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            }.timeInMillis
        }

        parseExact("yyyy-MM-dd")?.let { parsed ->
            return Calendar.getInstance(timezone).apply {
                time = parsed
                set(Calendar.HOUR_OF_DAY, if (isEnd) 23 else 0)
                set(Calendar.MINUTE, if (isEnd) 59 else 0)
                set(Calendar.SECOND, if (isEnd) 59 else 0)
                set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            }.timeInMillis
        }

        return null
    }

    override fun invoke(tool: AITool): ToolResult {
        val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
        return runBlocking(Dispatchers.IO) {
            ToolExecutionManager.withToolRuntimeContext(runtimeContext) { invokeSuspend(tool) }
        }
    }

    override fun invokeAndStream(tool: AITool): Flow<ToolResult> = flow {
        emit(withContext(Dispatchers.IO) { invokeSuspend(tool) })
    }

    suspend fun invokeSuspend(tool: AITool): ToolResult {
        return try {
            when (tool.name) {
                "query_memory" -> executeQueryMemory(tool)
                "get_memory_by_title" -> executeGetMemoryByTitle(tool)
                "create_memory" -> executeCreateMemory(tool)
                "update_memory" -> executeUpdateMemory(tool)
                "delete_memory" -> executeDeleteMemory(tool)
                "move_memory" -> executeMoveMemory(tool)
                "memory_folders" -> executeMemoryFolders(tool)
                "append_diary" -> executeAppendDiary(tool)
                "update_user_profile" -> executeUpdateUserProfile(tool)
                "update_user_preferences" -> executeLegacyUserPreferencesUpdate(tool)
                "link_memories" -> executeLinkMemories(tool)
                "query_memory_links" -> executeQueryMemoryLinks(tool)
                "update_memory_link" -> executeUpdateMemoryLink(tool)
                "delete_memory_link" -> executeDeleteMemoryLink(tool)
                else -> ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Unknown tool: ${tool.name}"
                )
            }
        } catch (e: SecurityException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = e.message ?: "POLICY_DENIED"
            )
        }
    }

    private suspend fun executeQueryMemory(tool: AITool): ToolResult {
        val profileId = resolveActiveProfileId(tool)
        val memoryRepository = getMemoryRepository(profileId)
        val query = tool.parameters.find { it.name == "query" }?.value ?: ""
        val folderPath = tool.parameters.find { it.name == "folder_path" }?.value
        val settings = getMemorySearchSettingsPreferences(profileId).load()
        val limitParam = tool.parameters.find { it.name == "limit" }?.value
        val limit = limitParam?.toIntOrNull()
        val startTimeParam = tool.parameters.find { it.name == "start_time" }?.value
        val endTimeParam = tool.parameters.find { it.name == "end_time" }?.value
        val snapshotIdParam = tool.parameters.find { it.name == "snapshot_id" }?.value
        val thresholdParam = tool.parameters.find { it.name == "threshold" }?.value
        val normalizedSnapshotId = snapshotIdParam?.trim()?.takeIf { it.isNotEmpty() }
        val threshold = thresholdParam?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

        if (!thresholdParam.isNullOrBlank() && threshold == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid threshold. Expected a non-negative number."
            )
        }

        if (threshold != null && (!threshold.isFinite() || threshold < 0.0)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid threshold. Expected a non-negative number."
            )
        }

        val startTimeMs = parseTimeBoundary(startTimeParam, isEnd = false)
        if (!startTimeParam.isNullOrBlank() && startTimeMs == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid start_time. Expected format YYYY-MM-DD or YYYY-MM-DD HH:mm."
            )
        }

        val endTimeMs = parseTimeBoundary(endTimeParam, isEnd = true)
        if (!endTimeParam.isNullOrBlank() && endTimeMs == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid end_time. Expected format YYYY-MM-DD or YYYY-MM-DD HH:mm."
            )
        }

        if (startTimeMs != null && endTimeMs != null && startTimeMs > endTimeMs) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid time range: start_time must be <= end_time."
            )
        }
        
        if (query.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Query parameter cannot be empty.")
        }
        val validLimit = (limit ?: 20).coerceIn(1, 100)
        val kind = tool.parameters.find { it.name == "library_kind" }?.value?.takeIf { it != "all" }
        if (kind != null && kind !in MemoryLibraryPolicy.kinds) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                error = "library_kind must be one of " + MemoryLibraryPolicy.kinds.joinToString(", ") + ", or all")
        }
        val categoryParam = tool.parameters.find { it.name == "category" }?.value?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        if (categoryParam != null && categoryParam !in MemoryLibraryPolicy.categories) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                error = "category must be one of " + MemoryLibraryPolicy.categories.joinToString(", "))
        }
        val tagsParam = tool.parameters.find { it.name == "tags" }?.value
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.takeIf { it.isNotEmpty() }
        val pinnedOnly = tool.parameters.find { it.name == "pinned_only" }?.value.equals("true", ignoreCase = true)
        val validOnly = tool.parameters.find { it.name == "valid_only" }?.value.equals("true", ignoreCase = true)
        val includeArchivedRaw = tool.parameters.find { it.name == "include_archived" }?.value?.trim()?.lowercase(Locale.US)
        val visibilityRaw = tool.parameters.find { it.name == "visibility" }?.value?.trim()?.lowercase(Locale.US)
        val archiveVisibility = when {
            !visibilityRaw.isNullOrEmpty() -> {
                if (!includeArchivedRaw.isNullOrEmpty()) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Do not combine visibility with include_archived; use visibility=active|archived|all."
                    )
                }
                MemoryLibraryPolicy.ArchiveVisibility.parse(visibilityRaw) ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "visibility must be one of active, archived, all"
                )
            }
            includeArchivedRaw == "true" -> MemoryLibraryPolicy.ArchiveVisibility.ALL
            includeArchivedRaw == "false" || includeArchivedRaw.isNullOrEmpty() -> MemoryLibraryPolicy.ArchiveVisibility.ACTIVE_ONLY
            else -> return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "include_archived must be true or false"
            )
        }
        val includeLinks = tool.parameters.find { it.name == "include_links" }?.value.equals("true", ignoreCase = true)
        val asOfParam = tool.parameters.find { it.name == "as_of" }?.value
        val asOfMs = MemoryCognitivePolicy.parseTemporalBound(asOfParam, isEnd = true)
        if (!asOfParam.isNullOrBlank() && asOfMs == null) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                error = "Invalid as_of. Expected format YYYY-MM-DD or YYYY-MM-DD HH:mm.")
        }
        val minImportance = tool.parameters.find { it.name == "min_importance" }?.value?.toFloatOrNull()?.coerceIn(0f, 1f)
        val minCredibility = tool.parameters.find { it.name == "min_credibility" }?.value?.toFloatOrNull()?.coerceIn(0f, 1f)
        val charBudgetParam = tool.parameters.find { it.name == "char_budget" }?.value
        val charBudget = charBudgetParam?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()
        if (!charBudgetParam.isNullOrBlank() && (charBudget == null || charBudget <= 0)) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                error = "Invalid char_budget. Expected a positive integer.")
        }
        val sortByParam = tool.parameters.find { it.name == "sort_by" }?.value?.trim()?.lowercase(Locale.US)
        val sortBy = when (sortByParam) {
            null, "", "relevance" -> MemorySearchSort.RELEVANCE
            "recent" -> MemorySearchSort.RECENT
            "importance" -> MemorySearchSort.IMPORTANCE
            "activation" -> MemorySearchSort.ACTIVATION
            "title" -> MemorySearchSort.TITLE
            else -> return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                error = "sort_by must be one of relevance, recent, importance, activation, title")
        }
        val callerScopeKey = "$profileId::${resolveCallerCardId(tool) ?: "global"}"
        val (snapshotState, snapshotCreated) = getOrCreateQuerySnapshot(callerScopeKey, normalizedSnapshotId)

        AppLogger.d(
            TAG,
            "Executing memory query: queryLen=${query.length}, hasFolder=${!folderPath.isNullOrBlank()}, snapshot_created=$snapshotCreated, limit=$validLimit, visibility=$archiveVisibility, mode=${settings.scoreMode}"
        )

        return try {
            val results = memoryRepository.searchMemories(
                query = query,
                folderPath = folderPath,
                scoreMode = settings.scoreMode,
                keywordWeight = settings.keywordWeight,
                tagWeight = settings.tagWeight,
                semanticWeight = settings.vectorWeight,
                edgeWeight = settings.edgeWeight,
                relevanceThreshold = threshold ?: DEFAULT_RELEVANCE_THRESHOLD,
                createdAtStartMs = startTimeMs,
                createdAtEndMs = endTimeMs,
                libraryKind = kind,
                category = categoryParam,
                tags = tagsParam,
                pinnedOnly = pinnedOnly,
                validAtMs = asOfMs,
                excludeExpired = validOnly,
                minImportance = minImportance,
                minCredibility = minCredibility,
                cognitiveWeight = settings.cognitiveWeight,
                decayHalfLifeDays = settings.decayHalfLifeDays,
                prioritizePinned = settings.prioritizePinned,
                sortBy = sortBy,
                archiveVisibility = archiveVisibility,
                aiUsableOnly = true,
            )

            // 先快照未读候选，再实际序列化每条记忆并按真实 UTF-16 长度执行 char_budget 裁剪；
            // 只有在最终结果构建完成后才写入 seenMemoryIds，防止构造失败或首条超预算吞掉记录。
            val (excludedBySnapshotCount, limitCandidates) = synchronized(snapshotState.lock) {
                val excludedCount = results.count { it.id in snapshotState.seenMemoryIds }
                val unseenResults = results.filterNot { it.id in snapshotState.seenMemoryIds }
                excludedCount to unseenResults.take(validLimit)
            }

            val allFormattedInfos = limitCandidates.map { memory ->
                memory.id to buildMemoryInfo(
                    memoryRepository = memoryRepository,
                    memory = memory,
                    query = query,
                    fullContent = false,
                    includeLinks = includeLinks,
                    halfLifeDays = settings.decayHalfLifeDays,
                    includeArchivedNeighbors = archiveVisibility != MemoryLibraryPolicy.ArchiveVisibility.ACTIVE_ONLY,
                )
            }

            var omittedByBudgetCount = 0
            val packedPairs = if (charBudget == null) {
                allFormattedInfos
            } else {
                val headerOverhead = 140
                val availableBudget = (charBudget - headerOverhead).coerceAtLeast(0)
                val packed = mutableListOf<Pair<Long, MemoryQueryResultData.MemoryInfo>>()
                var usedChars = 0
                for (pair in allFormattedInfos) {
                    val serializedLength = MemoryQueryResultData.formatMemoryInfo(pair.second).length +
                        if (packed.isEmpty()) 0 else 5
                    if (usedChars + serializedLength > availableBudget) {
                        break
                    }
                    packed += pair
                    usedChars += serializedLength
                }
                omittedByBudgetCount = (allFormattedInfos.size - packed.size).coerceAtLeast(0)
                packed
            }

            if (charBudget != null && allFormattedInfos.isNotEmpty() && packedPairs.isEmpty()) {
                val minNeeded = MemoryQueryResultData.formatMemoryInfo(allFormattedInfos.first().second).length + 140
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "BUDGET_TOO_SMALL: char_budget=$charBudget cannot fit the top matched entry (minimum recommended: $minNeeded chars). Nothing was marked seen."
                )
            }

            val returnedIds = packedPairs.map { it.first }
            val returnedInfos = packedPairs.map { it.second }
            synchronized(snapshotState.lock) {
                if (returnedIds.isNotEmpty()) {
                    snapshotState.seenMemoryIds.addAll(returnedIds)
                }
                snapshotState.lastAccessAtMs = System.currentTimeMillis()
            }

            val formattedResult = MemoryQueryResultData(
                memories = returnedInfos,
                snapshotId = snapshotState.id,
                snapshotCreated = snapshotCreated,
                excludedBySnapshotCount = excludedBySnapshotCount,
                omittedByBudgetCount = omittedByBudgetCount,
            )
            ToolResult(toolName = tool.name, success = true, result = formattedResult)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Memory query failed", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Failed to execute memory query: ${e.message}")
        }
    }

    private suspend fun resolveMemory(tool: AITool, repository: MemoryRepository, title: String?): Memory? {
        val uuid = tool.parameters.find { it.name == "uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        return if (uuid != null) repository.findMemoryByUuid(uuid) else title?.let { repository.findMemoryByTitle(it) }
    }

    /** 报错必须说明实际用的定位方式，否则按 uuid 调用时会看到一句"title: null"。 */
    private fun describeLocator(tool: AITool, title: String?): String {
        val uuid = tool.parameters.find { it.name == "uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        return if (uuid != null) "uuid: $uuid" else "title: ${title.orEmpty()}"
    }

    private suspend fun executeGetMemoryByTitle(tool: AITool): ToolResult {
        val profileId = resolveActiveProfileId(tool)
        val memoryRepository = getMemoryRepository(profileId)
        val title = tool.parameters.find { it.name == "title" }?.value
        if (title.isNullOrBlank() && tool.parameters.none { it.name == "uuid" && it.value.isNotBlank() }) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "uuid or title is required"
            )
        }

        // 提取可选的分块相关参数（三者互斥，避免静默忽略）
        val chunkIndexParam = tool.parameters.find { it.name == "chunk_index" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val chunkRangeParam = tool.parameters.find { it.name == "chunk_range" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val queryParam = tool.parameters.find { it.name == "query" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val chunkLimitParam = tool.parameters.find { it.name == "limit" }?.value
        val reinforceParam = tool.parameters.find { it.name == "reinforce" }?.value?.trim()?.lowercase(Locale.US)
        val shouldReinforce = reinforceParam != "false"
        val specifiedChunkSelectors = listOfNotNull(chunkIndexParam, chunkRangeParam, queryParam).size
        if (specifiedChunkSelectors > 1) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Specify only one of chunk_index, chunk_range, or query."
            )
        }

        AppLogger.d(TAG, "Getting memory by locator (hasUuid=${tool.parameters.any { it.name == "uuid" && it.value.isNotBlank() }}, hasChunkSelector=${specifiedChunkSelectors > 0})")

        return try {
            val memory = resolveMemory(tool, memoryRepository, title)
            if (memory == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Memory not found (${describeLocator(tool, title)})"
                )
            }
            if (!MemoryCognitivePolicy.isAiEnabled(memory)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "POLICY_DENIED: This memory is disabled for AI use by the user."
                )
            }

            // 如果是文档节点且提供了分块参数，则进行特殊处理
            if (memory.isDocumentNode && (chunkIndexParam != null || chunkRangeParam != null || queryParam != null)) {
                return handleDocumentChunkRetrieval(
                    toolName = tool.name,
                    memoryRepository = memoryRepository,
                    memory = memory,
                    chunkIndexParam = chunkIndexParam,
                    chunkRangeParam = chunkRangeParam,
                    queryParam = queryParam,
                    limitParam = chunkLimitParam
                )
            }

            // 仅在允许强化时记录回忆，并校验条目未被并发删除
            val refreshed = if (shouldReinforce) {
                memoryRepository.recordRecall(memory.id)
                memoryRepository.findMemoryById(memory.id) ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Memory was deleted before retrieval completed."
                )
            } else {
                memory
            }
            val settings = getMemorySearchSettingsPreferences(profileId).load()
            // 默认行为：返回完整记忆并附带仅限活跃且允许 AI 使用的一跳邻接关系
            val formattedResult = buildResultData(
                memoryRepository = memoryRepository,
                memories = listOf(refreshed),
                query = title.orEmpty(),
                limit = 1,
                fullContent = true,
                includeLinks = true,
                halfLifeDays = settings.decayHalfLifeDays,
                includeArchivedNeighbors = false,
            )
            ToolResult(
                toolName = tool.name,
                success = true,
                result = formattedResult
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to get memory by title", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to get memory by title: ${e.message}"
            )
        }
    }

    private suspend fun handleDocumentChunkRetrieval(
        toolName: String,
        memoryRepository: MemoryRepository,
        memory: Memory,
        chunkIndexParam: String?,
        chunkRangeParam: String?,
        queryParam: String?,
        limitParam: String?
    ): ToolResult = withContext(Dispatchers.IO) {
        val totalChunks = memoryRepository.getTotalChunkCount(memory.id)
        val validLimit = (limitParam?.toIntOrNull() ?: 20).coerceIn(1, 100)
        
        try {
            // 优先级：query > chunk_range > chunk_index
            val chunks = when {
                // 模糊搜索分块
                !queryParam.isNullOrBlank() -> {
                    AppLogger.d(TAG, "Searching chunks in document '${memory.title}' with query: '$queryParam', limit: $validLimit")
                    memoryRepository.searchChunksInDocument(memory.id, queryParam, validLimit)
                }
                // 范围查询
                !chunkRangeParam.isNullOrBlank() -> {
                    val rangeParts = chunkRangeParam.split("-")
                    if (rangeParts.size != 2) {
                        return@withContext ToolResult(
                            toolName = toolName,
                            success = false,
                            result = StringResultData(""),
                            error = "Invalid chunk_range format. Expected 'start-end' (e.g., '3-7')"
                        )
                    }
                    // 解析为1-based索引，转换为0-based
                    val startIndex = rangeParts[0].trim().toInt() - 1
                    val endIndex = rangeParts[1].trim().toInt() - 1
                    
                    if (startIndex < 0 || endIndex >= totalChunks || startIndex > endIndex || endIndex - startIndex >= 100) {
                        return@withContext ToolResult(
                            toolName = toolName,
                            success = false,
                            result = StringResultData(""),
                            error = "Chunk range out of bounds. Document has $totalChunks chunks. Valid range: 1-$totalChunks"
                        )
                    }
                    AppLogger.d(TAG, "Retrieving chunk range ${startIndex + 1}-${endIndex + 1} from document '${memory.title}'")
                    memoryRepository.getChunksByRange(memory.id, startIndex, endIndex)
                }
                // 单个分块
                !chunkIndexParam.isNullOrBlank() -> {
                    // 解析为1-based索引，转换为0-based
                    val chunkIndex = chunkIndexParam.toInt() - 1
                    if (chunkIndex < 0 || chunkIndex >= totalChunks) {
                        return@withContext ToolResult(
                            toolName = toolName,
                            success = false,
                            result = StringResultData(""),
                            error = "Chunk index out of bounds. Document has $totalChunks chunks. Valid range: 1-$totalChunks"
                        )
                    }
                    AppLogger.d(TAG, "Retrieving chunk ${chunkIndex + 1} from document '${memory.title}'")
                    val chunk = memoryRepository.getChunkByIndex(memory.id, chunkIndex)
                    listOfNotNull(chunk)
                }
                else -> emptyList()
            }

            if (chunks.isEmpty()) {
                return@withContext ToolResult(
                    toolName = toolName,
                    success = false,
                    result = StringResultData(""),
                    error = "No matching chunks found"
                )
            }

            // 格式化返回结果
            val content = "Document: ${memory.title}\n" +
                chunks.joinToString("\n---\n") { chunk ->
                    "Chunk ${chunk.chunkIndex + 1}/$totalChunks:\n${chunk.content}"
                }

            val chunkIndices = chunks.map { it.chunkIndex }
            val chunkInfo = if (chunks.size == 1) {
                "Chunk ${chunks[0].chunkIndex + 1}/$totalChunks"
            } else {
                "Chunks ${chunks.map { it.chunkIndex + 1 }.joinToString(", ")}/$totalChunks"
            }

            AppLogger.d(TAG, "Retrieved ${chunks.size} chunks from document '${memory.title}': $chunkInfo")
            
            ToolResult(
                toolName = toolName,
                success = true,
                result = StringResultData(content)
            )
        } catch (e: NumberFormatException) {
            ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Invalid number format in chunk parameters: ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to retrieve document chunks", e)
            ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Failed to retrieve document chunks: ${e.message}"
            )
        }
    }

    private suspend fun executeCreateMemory(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val title = tool.parameters.find { it.name == "title" }?.value ?: ""
        val content = tool.parameters.find { it.name == "content" }?.value ?: ""
        
        if (title.isBlank() || content.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Both title and content parameters are required"
            )
        }

        AppLogger.d(TAG, "Creating memory (titleLen=${title.length}, contentLen=${content.length})")

        return try {
            val contentType = tool.parameters.find { it.name == "content_type" }?.value ?: "text/plain"
            val source = tool.parameters.find { it.name == "source" }?.value ?: "ai_created"
            val folderPath = tool.parameters.find { it.name == "folder_path" }?.value ?: ""
            val tagsParam = tool.parameters.find { it.name == "tags" }?.value
            val tags = tagsParam
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
             
            val pinned = tool.parameters.find { it.name == "pinned" }?.value.equals("true", ignoreCase = true)
            val aiEnabledRaw = tool.parameters.find { it.name == "ai_enabled" }?.value?.trim()?.lowercase(Locale.US)
            val aiEnabled = when (aiEnabledRaw) {
                null, "", "true" -> true
                "false" -> false
                else -> return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "ai_enabled must be true or false")
            }
            val validFromRaw = tool.parameters.find { it.name == "valid_from" }?.value
            val validUntilRaw = tool.parameters.find { it.name == "valid_until" }?.value
            val validFromMs = MemoryCognitivePolicy.parseTemporalBound(validFromRaw, isEnd = false)
            if (!validFromRaw.isNullOrBlank() && validFromMs == null) {
                return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Invalid valid_from. Expected YYYY-MM-DD or YYYY-MM-DD HH:mm.")
            }
            val validUntilMs = MemoryCognitivePolicy.parseTemporalBound(validUntilRaw, isEnd = true)
            if (!validUntilRaw.isNullOrBlank() && validUntilMs == null) {
                return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Invalid valid_until. Expected YYYY-MM-DD or YYYY-MM-DD HH:mm.")
            }
            val supersedesUuid = tool.parameters.find { it.name == "supersedes_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
            val archiveSuperseded = !tool.parameters.find { it.name == "archive_superseded" }?.value.equals("false", ignoreCase = true)

            val memory = memoryRepository.createMemory(
                title = title,
                content = content,
                contentType = contentType,
                source = source,
                folderPath = folderPath,
                tags = tags,
                credibility = tool.parameters.find { it.name == "credibility" }?.value?.toFloatOrNull() ?: 0.8f,
                importance = tool.parameters.find { it.name == "importance" }?.value?.toFloatOrNull() ?: 0.5f,
                libraryKind = tool.parameters.find { it.name == "library_kind" }?.value ?: MemoryLibraryPolicy.MEMORY,
                category = tool.parameters.find { it.name == "category" }?.value ?: "other",
                diaryPhase = tool.parameters.find { it.name == "phase" }?.value ?: MemoryDiaryPolicy.NOTE,
                pinned = pinned,
                validFromMs = validFromMs,
                validUntilMs = validUntilMs,
                supersedesUuid = supersedesUuid,
                archiveSuperseded = archiveSuperseded,
                aiEnabled = aiEnabled,
            )
            
            if (memory != null) {
                // 辅助相似提示失败绝不能把已提交的写操作伪装成失败并诱发重复创建。
                val similar = runCatching {
                    memoryRepository.findSimilarMemories(title, content, excludeId = memory.id, limit = 3, aiUsableOnly = true)
                }.getOrDefault(emptyList())
                val similarHint = if (similar.isNotEmpty()) {
                    "\nRelated existing memories (consider linking with link_memories): " +
                        similar.joinToString("; ") { (m, sim) ->
                            "'${m.title}' (uuid: ${m.uuid}, sim: ${String.format(Locale.US, "%.2f", sim)})"
                        }
                } else ""
                val supersededHint = if (supersedesUuid != null) " [superseded: $supersedesUuid]" else ""
                val rev = MemoryCognitivePolicy.revision(memory).coerceAtLeast(1)
                val message = "Successfully created memory: '${memory.title}' (UUID: ${memory.uuid}; status: committed; revision: $rev)$supersededHint$similarHint"
                AppLogger.d(TAG, "Created memory uuid=${memory.uuid} rev=$rev")
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(message)
                )
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to create memory"
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to create memory", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to create memory: ${e.message}"
            )
        }
    }

    /**
     * 续写日记：只追加，不改写。既有记录保持原样，因此模型不能用它掩盖之前写错的结论，
     * 需要更正时应当再追加一条说明，或显式走 update_memory 改写全文。
     */
    private suspend fun executeAppendDiary(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val title = tool.parameters.find { it.name == "title" }?.value
        if (title.isNullOrBlank() && tool.parameters.none { it.name == "uuid" && it.value.isNotBlank() }) {
            return ToolResult(
                toolName = tool.name, success = false, result = StringResultData(""),
                error = "uuid or title is required to identify the diary"
            )
        }
        val content = tool.parameters.find { it.name == "content" }?.value.orEmpty()
        val rawPhase = tool.parameters.find { it.name == "phase" }?.value?.trim()?.lowercase(Locale.US)
        if (!rawPhase.isNullOrEmpty() && rawPhase !in MemoryDiaryPolicy.phases) {
            return ToolResult(
                toolName = tool.name, success = false, result = StringResultData(""),
                error = "phase must be one of " + MemoryDiaryPolicy.phases.joinToString(", ")
            )
        }
        val phase = rawPhase?.takeIf { it.isNotEmpty() } ?: MemoryDiaryPolicy.NOTE

        return try {
            val memory = resolveMemory(tool, memoryRepository, title)
            if (memory == null) {
                return ToolResult(
                    toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Diary not found (" + describeLocator(tool, title) + ")"
                )
            }
            if (MemoryLibraryPolicy.kind(memory) != MemoryLibraryPolicy.DIARY) {
                return ToolResult(
                    toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Entry " + memory.uuid + " is not a diary. Create one with create_memory(library_kind=diary)."
                )
            }
            val updated = requireNotNull(memoryRepository.appendDiaryEntry(memory, content, phase)) { "Append failed" }
            val diary = MemoryDiaryPolicy.parse(updated.content)
            val message = "Appended entry " + diary.entries.size + " (" + phase + ") to diary UUID: " +
                updated.uuid + "; status: " + diary.status + ". Read the full timeline with get_memory_by_title(uuid)."
            AppLogger.d(TAG, message)
            ToolResult(toolName = tool.name, success = true, result = StringResultData(message))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to append diary entry", e)
            ToolResult(
                toolName = tool.name, success = false, result = StringResultData(""),
                error = "Failed to append diary entry: " + (e.message ?: e.javaClass.simpleName)
            )
        }
    }

    private suspend fun executeUpdateMemory(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val oldTitle = tool.parameters.find { it.name == "old_title" }?.value
        
        if (oldTitle.isNullOrBlank() && tool.parameters.none { it.name == "uuid" && it.value.isNotBlank() }) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "uuid or old_title is required to identify the memory"
            )
        }

        AppLogger.d(TAG, "Updating memory (hasUuid=${tool.parameters.any { it.name == "uuid" && it.value.isNotBlank() }})")

        return try {
            val memory = resolveMemory(tool, memoryRepository, oldTitle)
            if (memory == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Memory not found (${describeLocator(tool, oldTitle)})"
                )
            }

            val chunkIndex = tool.parameters.find { it.name == "chunk_index" }?.value
            if (memory.isDocumentNode && chunkIndex != null) {
                val index = requireNotNull(chunkIndex.toIntOrNull()) { "chunk_index must be an integer starting at 1" }
                require(index > 0) { "chunk_index must start at 1" }
                val chunk = requireNotNull(memoryRepository.getChunkByIndex(memory.id, index - 1)) { "Chunk not found" }
                val content = requireNotNull(tool.parameters.find { it.name == "content" }?.value) { "content is required with chunk_index" }
                val forbiddenWithChunk = setOf(
                    "folder_path", "tags", "category", "content_type", "source",
                    "credibility", "importance", "pinned", "archived",
                    "valid_from", "valid_until", "reinforce", "ai_enabled"
                )
                require(tool.parameters.none { it.name in forbiddenWithChunk }) { "Update chunk content and metadata in separate calls" }
                memoryRepository.updateDocument(memory, tool.parameters.find { it.name == "new_title" }?.value ?: memory.title, mapOf(chunk.id to content))
                return ToolResult(toolName = tool.name, success = true, result = StringResultData("Updated UUID: ${memory.uuid}; chunk_index: $index. Read using the same UUID and chunk_index."))
            }
            require(chunkIndex == null) { "chunk_index applies only to imported documents" }

            val reinforceOnly = tool.parameters.find { it.name == "reinforce" }?.value.equals("true", ignoreCase = true)
            val archivedParam = tool.parameters.find { it.name == "archived" }?.value?.trim()?.lowercase(Locale.US)
            val newArchived = when (archivedParam) {
                "true" -> true
                "false" -> false
                null, "" -> null
                else -> return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "archived must be true or false")
            }
            val pinnedParam = tool.parameters.find { it.name == "pinned" }?.value?.trim()?.lowercase(Locale.US)
            val newPinned = when (pinnedParam) {
                "true" -> true
                "false" -> false
                null, "" -> null
                else -> return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "pinned must be true or false")
            }
            val aiEnabledParam = tool.parameters.find { it.name == "ai_enabled" }?.value?.trim()?.lowercase(Locale.US)
            val newAiEnabled = when (aiEnabledParam) {
                "true" -> true
                "false" -> false
                null, "" -> null
                else -> return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "ai_enabled must be true or false")
            }
            val expectedRevisionParam = tool.parameters.find { it.name == "expected_revision" }?.value?.trim()?.takeIf { it.isNotEmpty() }
            val expectedRevision = expectedRevisionParam?.toIntOrNull()
            if (expectedRevisionParam != null && (expectedRevision == null || expectedRevision < 0)) {
                return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Invalid expected_revision. Expected a non-negative integer.")
            }
            val validFromParam = tool.parameters.find { it.name == "valid_from" }?.value
            val validUntilParam = tool.parameters.find { it.name == "valid_until" }?.value
            val clearValidFrom = validFromParam?.trim()?.equals("none", ignoreCase = true) == true
            val clearValidUntil = validUntilParam?.trim()?.equals("none", ignoreCase = true) == true
            val newValidFromMs = if (clearValidFrom) null else MemoryCognitivePolicy.parseTemporalBound(validFromParam, isEnd = false)
            if (!validFromParam.isNullOrBlank() && !clearValidFrom && newValidFromMs == null) {
                return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Invalid valid_from. Expected YYYY-MM-DD, YYYY-MM-DD HH:mm, or none.")
            }
            val newValidUntilMs = if (clearValidUntil) null else MemoryCognitivePolicy.parseTemporalBound(validUntilParam, isEnd = true)
            if (!validUntilParam.isNullOrBlank() && !clearValidUntil && newValidUntilMs == null) {
                return ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Invalid valid_until. Expected YYYY-MM-DD, YYYY-MM-DD HH:mm, or none.")
            }

            if (reinforceOnly &&
                tool.parameters.none { it.name in setOf("new_title", "content", "folder_path", "tags", "category", "credibility", "importance", "pinned", "valid_from", "valid_until", "archived", "ai_enabled") }
            ) {
                val recalls = memoryRepository.recordRecall(memory.id)
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData("Reinforced UUID: ${memory.uuid}; title: ${memory.title}; recalls: $recalls.")
                )
            }

            // 获取要更新的字段，如果没有提供则使用原值（显式空字符串 folder_path 表示移回根目录）
            val newTitle = tool.parameters.find { it.name == "new_title" }?.value ?: memory.title
            val newContent = tool.parameters.find { it.name == "content" }?.value ?: memory.content
            val newContentType = tool.parameters.find { it.name == "content_type" }?.value ?: memory.contentType
            val newSource = tool.parameters.find { it.name == "source" }?.value ?: memory.source
            val newCredibility = tool.parameters.find { it.name == "credibility" }?.value?.toFloatOrNull() ?: memory.credibility
            val newImportance = tool.parameters.find { it.name == "importance" }?.value?.toFloatOrNull() ?: memory.importance
            val newFolderPath = tool.parameters.find { it.name == "folder_path" }?.value ?: memory.folderPath
            val tagsParam = tool.parameters.find { it.name == "tags" }?.value
            val newTags = tagsParam?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            
            val updatedMemory = memoryRepository.updateMemory(
                memory = memory,
                newTitle = newTitle,
                newContent = newContent,
                newContentType = newContentType,
                newSource = newSource,
                newCredibility = newCredibility,
                newImportance = newImportance,
                newFolderPath = newFolderPath,
                newTags = newTags,
                newCategory = tool.parameters.find { it.name == "category" }?.value ?: MemoryLibraryPolicy.category(memory),
                newPinned = newPinned,
                newValidFromMs = newValidFromMs,
                newValidUntilMs = newValidUntilMs,
                clearValidFrom = clearValidFrom,
                clearValidUntil = clearValidUntil,
                newArchived = newArchived,
                reinforce = reinforceOnly,
                newAiEnabled = newAiEnabled,
                expectedRevision = expectedRevision,
            )
            
            if (updatedMemory != null) {
                val rev = MemoryCognitivePolicy.revision(updatedMemory)
                val message = "Updated UUID: ${updatedMemory.uuid}; title: ${updatedMemory.title}; status: committed; revision: $rev. Read with get_memory_by_title(uuid)."
                AppLogger.d(TAG, "Updated memory uuid=${updatedMemory.uuid} rev=$rev")
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(message)
                )
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to update memory"
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to update memory", e)
            val prefix = if (e is IllegalStateException && e.message.orEmpty().contains("版本冲突")) {
                "REVISION_CONFLICT: "
            } else {
                "Failed to update memory: "
            }
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "$prefix${e.message}"
            )
        }
    }

    private suspend fun executeDeleteMemory(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val title = tool.parameters.find { it.name == "title" }?.value
        
        if (title.isNullOrBlank() && tool.parameters.none { it.name == "uuid" && it.value.isNotBlank() }) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "uuid or title is required to identify the memory"
            )
        }

        AppLogger.d(TAG, "Deleting memory with title: $title")

        return try {
            val memory = resolveMemory(tool, memoryRepository, title)
            if (memory == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Memory not found (${describeLocator(tool, title)})"
                )
            }

            val deleted = memoryRepository.deleteMemory(memory.id)
            
            if (deleted) {
                val message = "Successfully deleted memory: '$title'"
                AppLogger.d(TAG, message)
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(message)
                )
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to delete memory"
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to delete memory", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to delete memory: ${e.message}"
            )
        }
    }

    private suspend fun executeUpdateUserProfile(tool: AITool): ToolResult {
        AppLogger.d(TAG, "Executing user.md update")

        return try {
            val markdown = tool.parameters.find { it.name == "markdown" }?.value
            if (markdown == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "markdown parameter is required"
                )
            }

            withContext(Dispatchers.IO) {
                UserProfileDocumentRepository.getInstance(context).save(markdown)
            }

            val message = "Successfully updated user.md"
            AppLogger.d(TAG, message)
            
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(message)
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to update user.md", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update user.md: ${e.message}"
            )
        }
    }

    /**
     * Compatibility adapter for released tool packages and persisted tool calls. The replacement
     * prompt exposes only update_user_profile; this path preserves an old call's information in
     * user.md without restoring the structured-profile runtime.
     */
    private suspend fun executeLegacyUserPreferencesUpdate(tool: AITool): ToolResult {
        val fieldLabels =
            mapOf(
                "birth_date" to "Birth date (Unix milliseconds)",
                "gender" to "Gender",
                "personality" to "Personality",
                "identity" to "Identity",
                "occupation" to "Occupation",
                "ai_style" to "Preferred assistant style"
            )
        val updates =
            tool.parameters.mapNotNull { parameter ->
                fieldLabels[parameter.name]?.let { label -> label to parameter.value }
            }
        if (updates.isEmpty()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "At least one preference parameter must be provided"
            )
        }

        return try {
            val repository = UserProfileDocumentRepository.getInstance(context)
            withContext(Dispatchers.IO) {
                val current = repository.load().trimEnd()
                val importedSection =
                    buildString {
                        appendLine("## Imported profile update")
                        appendLine()
                        updates.forEach { (label, value) -> appendLine("- $label: $value") }
                    }.trimEnd()
                repository.save("$current\n\n$importedSection\n")
            }
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData("Successfully preserved the preference update in user.md")
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            AppLogger.e(TAG, "Failed to preserve legacy preference update in user.md", error)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update user.md: ${error.message}"
            )
        }
    }

    private suspend fun resolveEndpointMemory(
        repository: MemoryRepository,
        uuid: String?,
        title: String?
    ): Memory? {
        val cleanUuid = uuid?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanUuid != null) return repository.findMemoryByUuid(cleanUuid)
        val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return repository.findMemoryByTitle(cleanTitle)
    }

    private suspend fun executeLinkMemories(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val sourceUuid = tool.parameters.find { it.name == "source_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val targetUuid = tool.parameters.find { it.name == "target_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value
        val targetTitle = tool.parameters.find { it.name == "target_title" }?.value
        
        if ((sourceUuid == null && sourceTitle.isNullOrBlank()) || (targetUuid == null && targetTitle.isNullOrBlank())) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Both source (source_uuid or source_title) and target (target_uuid or target_title) are required"
            )
        }

        AppLogger.d(TAG, "Linking memories: '${sourceUuid ?: sourceTitle}' -> '${targetUuid ?: targetTitle}'")

        return try {
            // 提取可选参数
            val linkType = tool.parameters.find { it.name == "link_type" }?.value ?: "related"
            val weight = tool.parameters.find { it.name == "weight" }?.value?.toFloatOrNull() ?: 0.7f
            val description = tool.parameters.find { it.name == "description" }?.value ?: ""
            
            // 限制 weight 在有效范围内
            val validWeight = weight.coerceIn(0.0f, 1.0f)
            
            // 查找源记忆和目标记忆（优先 UUID 消歧）
            val sourceMemory = resolveEndpointMemory(memoryRepository, sourceUuid, sourceTitle)
            if (sourceMemory == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Source memory not found (${if (sourceUuid != null) "uuid: $sourceUuid" else "title: $sourceTitle"})"
                )
            }
            
            val targetMemory = resolveEndpointMemory(memoryRepository, targetUuid, targetTitle)
            if (targetMemory == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Target memory not found (${if (targetUuid != null) "uuid: $targetUuid" else "title: $targetTitle"})"
                )
            }
            
            // 创建链接
            memoryRepository.linkMemories(
                source = sourceMemory,
                target = targetMemory,
                type = linkType,
                weight = validWeight,
                description = description
            )
            
            val resultData = MemoryLinkResultData(
                sourceTitle = sourceMemory.title,
                targetTitle = targetMemory.title,
                linkType = linkType,
                weight = validWeight,
                description = description
            )
            
            AppLogger.d(TAG, "Successfully linked memories: '${sourceMemory.title}' -> '${targetMemory.title}' (type: $linkType, weight: $validWeight)")
            
            ToolResult(
                toolName = tool.name,
                success = true,
                result = resultData
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to link memories", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to link memories: ${e.message}"
            )
        }
    }

    private suspend fun executeQueryMemoryLinks(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val linkIdRaw = tool.parameters.find { it.name == "link_id" }?.value
        val linkId = linkIdRaw?.toLongOrNull()
        if (!linkIdRaw.isNullOrBlank() && linkId == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid link_id. Expected integer."
            )
        }

        val sourceUuid = tool.parameters.find { it.name == "source_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val targetUuid = tool.parameters.find { it.name == "target_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value?.trim()
        val targetTitle = tool.parameters.find { it.name == "target_title" }?.value?.trim()
        val linkType = tool.parameters.find { it.name == "link_type" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val limitRaw = tool.parameters.find { it.name == "limit" }?.value
        val parsedLimit = limitRaw?.toIntOrNull()
        if (!limitRaw.isNullOrBlank() && parsedLimit == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid limit. Expected integer."
            )
        }
        val limit = (parsedLimit ?: 20).coerceIn(1, 200)

        return try {
            val sourceMemoryId = if (sourceUuid != null || !sourceTitle.isNullOrBlank()) {
                resolveEndpointMemory(memoryRepository, sourceUuid, sourceTitle)?.id ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Source memory not found (${if (sourceUuid != null) "uuid: $sourceUuid" else "title: $sourceTitle"})"
                )
            } else {
                null
            }

            val targetMemoryId = if (targetUuid != null || !targetTitle.isNullOrBlank()) {
                resolveEndpointMemory(memoryRepository, targetUuid, targetTitle)?.id ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Target memory not found (${if (targetUuid != null) "uuid: $targetUuid" else "title: $targetTitle"})"
                )
            } else {
                null
            }

            val links = memoryRepository.queryMemoryLinks(
                linkId = linkId,
                sourceMemoryId = sourceMemoryId,
                targetMemoryId = targetMemoryId,
                linkType = linkType,
                limit = limit
            )

            val linkInfos = links.mapNotNull { link ->
                val source = link.source.target
                val target = link.target.target
                if (
                    source == null ||
                    target == null ||
                    source.archived ||
                    target.archived ||
                    !MemoryCognitivePolicy.isAiEnabled(source) ||
                    !MemoryCognitivePolicy.isAiEnabled(target)
                ) {
                    null
                } else {
                    MemoryLinkQueryResultData.LinkInfo(
                        linkId = link.id,
                        sourceTitle = source.title,
                        targetTitle = target.title,
                        linkType = link.type,
                        weight = link.weight,
                        description = link.description
                    )
                }
            }

            ToolResult(
                toolName = tool.name,
                success = true,
                result = MemoryLinkQueryResultData(
                    totalCount = linkInfos.size,
                    links = linkInfos
                )
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to query memory links", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to query memory links: ${e.message}"
            )
        }
    }

    private suspend fun executeMoveMemory(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val targetFolderPath = tool.parameters.find { it.name == "target_folder_path" }?.value
        val sourceFolderPath = tool.parameters.find { it.name == "source_folder_path" }?.value
        val hasSourceFolderParam = tool.parameters.any { it.name == "source_folder_path" }
        val titlesRaw = tool.parameters.find { it.name == "titles" }?.value
        val titles = parseTitlesParam(titlesRaw)
        val uuids = parseTitlesParam(tool.parameters.find { it.name == "uuids" }?.value)

        if (targetFolderPath == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "target_folder_path parameter is required"
            )
        }

        if (uuids.isEmpty() && titles.isEmpty() && !hasSourceFolderParam) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Provide uuids, titles or source_folder_path to select memories to move"
            )
        }

        AppLogger.d(
            TAG,
            "Moving memories. target_folder_path='$targetFolderPath', source_folder_path='${sourceFolderPath ?: ""}', has_source_folder_param=$hasSourceFolderParam, titles_count=${titles.size}"
        )

        return try {
            val selectedByTitle = if (titles.isNotEmpty()) {
                titles.map { title -> requireNotNull(memoryRepository.findMemoryByTitle(title)) { "Title not found: $title; use UUID for exact selection" } }
            } else {
                emptyList()
            }
            val selectedByFolder = if (hasSourceFolderParam) {
                memoryRepository.getMemoriesByFolderPath(sourceFolderPath ?: "")
            } else {
                emptyList()
            }

            val selected = when {
                uuids.isNotEmpty() -> uuids.map { uuid -> requireNotNull(memoryRepository.findMemoryByUuid(uuid)) { "UUID not found: $uuid" } }
                titles.isNotEmpty() && hasSourceFolderParam -> {
                    val folderIds = selectedByFolder.map { it.id }.toHashSet()
                    selectedByTitle.filter { folderIds.contains(it.id) }
                }
                titles.isNotEmpty() -> selectedByTitle
                else -> selectedByFolder
            }

            val uniqueMemories = LinkedHashMap<Long, Memory>()
            selected.forEach { uniqueMemories[it.id] = it }
            val memoryIds = uniqueMemories.keys.toList()

            if (memoryIds.isEmpty()) {
                // 无命中不是一次成功的空移动；说明实际筛选条件，调用方才能改参数重试。
                val scope = buildList {
                    if (uuids.isNotEmpty()) add("uuids=${uuids.joinToString()}")
                    if (titles.isNotEmpty()) add("titles=${titles.joinToString()}")
                    if (hasSourceFolderParam) add("source_folder_path='${sourceFolderPath.orEmpty()}'")
                }.joinToString("; ")
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "No memories matched ($scope); nothing was moved. " +
                        "Use query_memory(query=*, folder_path=...) to confirm the source scope first."
                )
            }

            val moved = memoryRepository.moveMemoriesToFolder(memoryIds, targetFolderPath)
            if (!moved) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to move selected memories"
                )
            }

            val destination = if (targetFolderPath.isBlank()) MemoryRepository.ROOT_FOLDER_TOKEN else targetFolderPath
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData("Moved ${memoryIds.size} memories to '$destination'. UUIDs: ${uniqueMemories.values.joinToString { it.uuid }}")
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to move memories", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to move memories: ${e.message}"
            )
        }
    }

    private suspend fun executeMemoryFolders(tool: AITool): ToolResult {
        return try {
            val repository = getMemoryRepository(resolveActiveProfileId(tool))
            val action = tool.parameters.find { it.name == "action" }?.value ?: "list"
            val path = tool.parameters.find { it.name == "path" }?.value.orEmpty()
            // 先校验全部只读分页参数再执行目录写操作，避免目录已修改却因 offset 非法返回失败。
            val offsetRaw = tool.parameters.find { it.name == "offset" }?.value
            val offset = if (offsetRaw.isNullOrBlank()) 0 else requireNotNull(offsetRaw.toIntOrNull()) { "offset must be a non-negative integer" }
            require(offset >= 0) { "offset must be non-negative" }
            if (action != "list") require(path.isNotBlank()) { "path is required" }
            when (action) {
                "list" -> Unit
                "create" -> check(repository.createFolder(path)) { "Could not create folder" }
                "rename" -> {
                    val target = requireNotNull(tool.parameters.find { it.name == "target_path" }?.value) { "target_path is required" }
                    check(repository.renameFolder(path, target)) { "Could not rename folder" }
                }
                "delete" -> repository.deleteFolder(path)
                else -> error("action must be list, create, rename or delete")
            }
            val folders = repository.getAllFolderPaths()
            val page = folders.drop(offset).take(100)
            ToolResult(toolName = tool.name, success = true, result = StringResultData(
                "Folders: ${folders.size}; offset: $offset; next_offset: ${if (offset + page.size < folders.size) offset + page.size else -1}\n" +
                    page.joinToString("\n") + "\nFolder deletion preserves content and moves it to the root. Use query_memory(query=*, folder_path=...) to list entries."))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun parseTitlesParam(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw
            .split(',', '\n', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private suspend fun executeUpdateMemoryLink(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val linkId = tool.parameters.find { it.name == "link_id" }?.value?.toLongOrNull()
        val sourceUuid = tool.parameters.find { it.name == "source_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val targetUuid = tool.parameters.find { it.name == "target_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value
        val targetTitle = tool.parameters.find { it.name == "target_title" }?.value
        val locatorLinkType = tool.parameters.find { it.name == "link_type" }?.value

        val newLinkType = tool.parameters.find { it.name == "new_link_type" }?.value
        val newWeightParam = tool.parameters.find { it.name == "weight" }?.value
        val newWeight = newWeightParam?.toFloatOrNull()
        val newDescription = tool.parameters.find { it.name == "description" }?.value

        if (newLinkType.isNullOrBlank() && newWeight == null && newDescription == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "At least one of new_link_type, weight, description must be provided"
            )
        }

        return try {
            val link = if (linkId != null) {
                memoryRepository.findLinkById(linkId)
            } else {
                if ((sourceUuid == null && sourceTitle.isNullOrBlank()) || (targetUuid == null && targetTitle.isNullOrBlank())) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Provide link_id, or provide source (source_uuid/source_title) and target (target_uuid/target_title)"
                    )
                }

                val sourceMemory = resolveEndpointMemory(memoryRepository, sourceUuid, sourceTitle)
                    ?: return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Source memory not found (${if (sourceUuid != null) "uuid: $sourceUuid" else "title: $sourceTitle"})"
                    )
                val targetMemory = resolveEndpointMemory(memoryRepository, targetUuid, targetTitle)
                    ?: return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Target memory not found (${if (targetUuid != null) "uuid: $targetUuid" else "title: $targetTitle"})"
                    )

                val candidates = sourceMemory.links.filter {
                    it.target.target?.id == targetMemory.id &&
                        (locatorLinkType.isNullOrBlank() || it.type == locatorLinkType)
                }
                when {
                    candidates.isEmpty() -> null
                    candidates.size > 1 -> {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Multiple links matched. Provide link_id or a more specific link_type."
                        )
                    }
                    else -> candidates.first()
                }
            }

            if (link == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = if (linkId != null) "Link not found with id: $linkId" else "No matching link found"
                )
            }

            val updated = memoryRepository.updateLink(
                linkId = link.id,
                type = newLinkType ?: link.type,
                weight = (newWeight ?: link.weight).coerceIn(0.0f, 1.0f),
                description = newDescription ?: link.description
            )

            if (updated == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to update memory link"
                )
            }

            val source = updated.source.target?.title ?: sourceTitle ?: ""
            val target = updated.target.target?.title ?: targetTitle ?: ""

            ToolResult(
                toolName = tool.name,
                success = true,
                result = MemoryLinkResultData(
                    sourceTitle = source,
                    targetTitle = target,
                    linkType = updated.type,
                    weight = updated.weight,
                    description = updated.description
                )
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to update memory link", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update memory link: ${e.message}"
            )
        }
    }

    private suspend fun executeDeleteMemoryLink(tool: AITool): ToolResult {
        val memoryRepository = getMemoryRepository(resolveActiveProfileId(tool))
        val linkId = tool.parameters.find { it.name == "link_id" }?.value?.toLongOrNull()
        val sourceUuid = tool.parameters.find { it.name == "source_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val targetUuid = tool.parameters.find { it.name == "target_uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value
        val targetTitle = tool.parameters.find { it.name == "target_title" }?.value
        val locatorLinkType = tool.parameters.find { it.name == "link_type" }?.value

        return try {
            val resolvedLinkId = if (linkId != null) {
                linkId
            } else {
                if ((sourceUuid == null && sourceTitle.isNullOrBlank()) || (targetUuid == null && targetTitle.isNullOrBlank())) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Provide link_id, or provide source (source_uuid/source_title) and target (target_uuid/target_title)"
                    )
                }

                val sourceMemory = resolveEndpointMemory(memoryRepository, sourceUuid, sourceTitle)
                    ?: return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Source memory not found (${if (sourceUuid != null) "uuid: $sourceUuid" else "title: $sourceTitle"})"
                    )
                val targetMemory = resolveEndpointMemory(memoryRepository, targetUuid, targetTitle)
                    ?: return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Target memory not found (${if (targetUuid != null) "uuid: $targetUuid" else "title: $targetTitle"})"
                    )

                val candidates = sourceMemory.links.filter {
                    it.target.target?.id == targetMemory.id &&
                        (locatorLinkType.isNullOrBlank() || it.type == locatorLinkType)
                }

                when {
                    candidates.isEmpty() -> {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "No matching link found"
                        )
                    }
                    candidates.size > 1 -> {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Multiple links matched. Provide link_id or a more specific link_type."
                        )
                    }
                    else -> candidates.first().id
                }
            }

            val deleted = memoryRepository.deleteLink(resolvedLinkId)
            if (!deleted) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to delete memory link with id: $resolvedLinkId"
                )
            }

            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData("Successfully deleted memory link: $resolvedLinkId")
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to delete memory link", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to delete memory link: ${e.message}"
            )
        }
    }

    private suspend fun buildMemoryInfo(
        memoryRepository: MemoryRepository,
        memory: Memory,
        query: String,
        fullContent: Boolean,
        includeLinks: Boolean,
        halfLifeDays: Int,
        includeArchivedNeighbors: Boolean,
    ): MemoryQueryResultData.MemoryInfo = withContext(Dispatchers.IO) {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val nowMs = System.currentTimeMillis()
        val content: String
        val chunkInfo: String?
        val chunkIndices: List<Int>?

        // 结果必须自带下一步：命中文档块时直接展示首个命中段号与上下文片段，模型再按需精读。
        if (memory.isDocumentNode) {
            val totalChunks = memoryRepository.getTotalChunkCount(memory.id)
            val matchedChunks = if (query.isNotBlank() && query.trim() != "*") {
                runCatching { memoryRepository.searchChunksInDocument(memory.id, query, limit = 3) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            if (matchedChunks.isNotEmpty()) {
                val topChunk = matchedChunks.first()
                chunkIndices = matchedChunks.map { it.chunkIndex + 1 }
                chunkInfo = "Imported document ($totalChunks chunks); matched chunk(s): ${chunkIndices.joinToString(", ")}. " +
                    "Read full chunks with get_memory_by_title(uuid=${memory.uuid}, chunk_index=${topChunk.chunkIndex + 1})."
                content = "[Chunk ${topChunk.chunkIndex + 1}/$totalChunks] ${topChunk.content.take(PREVIEW_CONTENT_CHARS)}"
            } else {
                chunkIndices = null
                chunkInfo = "Imported document with $totalChunks chunks. The content below is a summary, not the document. " +
                    "Read the text with get_memory_by_title(uuid=${memory.uuid}) plus chunk_index, chunk_range or query."
                content = memory.content.take(PREVIEW_CONTENT_CHARS)
            }
        } else {
            chunkIndices = null
            val full = fullContent || memory.content.length <= PREVIEW_CONTENT_CHARS
            content = if (full) memory.content else memory.content.take(PREVIEW_CONTENT_CHARS)
            chunkInfo = if (full) null else
                "Content truncated to $PREVIEW_CONTENT_CHARS of ${memory.content.length} characters. " +
                    "Read it in full with get_memory_by_title(uuid=${memory.uuid})."
        }

        val cog = MemoryCognitivePolicy.read(memory)
        val activation = MemoryCognitivePolicy.computeActivation(memory, nowMs, halfLifeDays, cog).toFloat()
        val formattedLinks = if (includeLinks) {
            memoryRepository.getMemoryNeighbors(
                memoryId = memory.id,
                includeArchived = includeArchivedNeighbors,
                includeAiDisabled = false,
            ).take(12).map { neighbor ->
                val arrow = if (neighbor.outgoing) "--[${neighbor.type} ${String.format(Locale.US, "%.2f", neighbor.weight)}]-->"
                    else "<--[${neighbor.type} ${String.format(Locale.US, "%.2f", neighbor.weight)}]--"
                val note = neighbor.description.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                "$arrow '${neighbor.peer.title}' (uuid: ${neighbor.peer.uuid})$note"
            }
        } else {
            emptyList()
        }

        MemoryQueryResultData.MemoryInfo(
            title = memory.title,
            content = content,
            source = memory.source,
            tags = memory.tags.map { it.name },
            createdAt = sdf.format(memory.createdAt),
            chunkInfo = chunkInfo,
            chunkIndices = chunkIndices,
            uuid = memory.uuid,
            libraryKind = MemoryLibraryPolicy.kind(memory),
            category = MemoryLibraryPolicy.category(memory),
            updatedAt = sdf.format(memory.updatedAt),
            archived = memory.archived,
            folderPath = memory.folderPath.orEmpty(),
            credibility = memory.credibility,
            importance = memory.importance,
            pinned = cog.pinned,
            temporalStatus = cog.temporalStatus(nowMs),
            validFrom = cog.validFromMs?.let(MemoryCognitivePolicy::formatDate),
            validUntil = cog.validUntilMs?.let(MemoryCognitivePolicy::formatDate),
            supersededBy = cog.supersededByUuid,
            recallCount = cog.recallCount,
            activation = activation,
            links = formattedLinks,
            revision = cog.revision,
            aiEnabled = cog.aiEnabled,
            origin = MemoryCognitivePolicy.inferOrigin(memory, cog),
        )
    }

    private suspend fun buildResultData(
        memoryRepository: MemoryRepository,
        memories: List<Memory>,
        query: String,
        limit: Int,
        snapshotId: String? = null,
        snapshotCreated: Boolean = false,
        excludedBySnapshotCount: Int = 0,
        omittedByBudgetCount: Int = 0,
        fullContent: Boolean = false,
        includeLinks: Boolean = false,
        halfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
        includeArchivedNeighbors: Boolean = false,
    ): MemoryQueryResultData = withContext(Dispatchers.IO) {
        val memoryInfos = memories.map { memory ->
            buildMemoryInfo(
                memoryRepository = memoryRepository,
                memory = memory,
                query = query,
                fullContent = fullContent,
                includeLinks = includeLinks,
                halfLifeDays = halfLifeDays,
                includeArchivedNeighbors = includeArchivedNeighbors,
            )
        }
        MemoryQueryResultData(
            memories = memoryInfos,
            snapshotId = snapshotId,
            snapshotCreated = snapshotCreated,
            excludedBySnapshotCount = excludedBySnapshotCount,
            omittedByBudgetCount = omittedByBudgetCount,
        )
    }


    override fun validateParameters(tool: AITool): ToolValidationResult {
        if (tool.name == "query_memory") {
            val query = tool.parameters.find { it.name == "query" }?.value
            if (query.isNullOrBlank()) {
                return ToolValidationResult(valid = false, errorMessage = "Missing or empty required parameter: query")
            }
        }
        return ToolValidationResult(valid = true)
    }
}
