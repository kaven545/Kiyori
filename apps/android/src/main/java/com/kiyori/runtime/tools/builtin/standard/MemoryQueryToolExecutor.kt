package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.MemoryLinkQueryResultData
import com.ai.assistance.operit.core.tools.MemoryLinkResultData
import com.ai.assistance.operit.core.tools.MemoryQueryResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.ToolResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemoryLink
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.runtime.api.chat.library.MemoryResultProjection
import com.kiyori.data.repository.MemoryRetrievalScorer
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Executes queries against the AI's memory graph and the explicit user.md update tool.
 */
class MemoryQueryToolExecutor(private val context: Context) : ToolExecutor {

    companion object {
        private const val TAG = "MemoryQueryToolExecutor"
        private const val MAX_QUERY_SNAPSHOTS_PER_PROFILE = 32
        private const val DEFAULT_RELEVANCE_THRESHOLD = 0.0
        private data class QuerySnapshotState(
            val id: String,
            val seenMemoryIds: MutableSet<Long> = ConcurrentHashMap.newKeySet<Long>(),
            val lock: Mutex = Mutex(),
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
        val validated = try {
            MemoryToolArguments.validate(tool)
        } catch (e: IllegalArgumentException) {
            return ToolResult(tool.name, false, StringResultData(""), "INVALID_ARGUMENT: " + e.message)
        }
        return dispatchValidated(validated)
    }

    private suspend fun dispatchValidated(tool: AITool): ToolResult {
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
            val search = memoryRepository.runSearchMemoriesWithDebug(
                collectPreviews = true,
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
            snapshotState.lock.withLock {
                val results = search.memories
                val debug = search.debug
                val unseen = results.filterNot { it.id in snapshotState.seenMemoryIds }
                val page = unseen.take(validLimit)
                val base = MemoryResultProjection.summary(
                    debug, results.size, page.size,
                    entireCurrentSpace = folderPath == null && asOfMs == null,
                    excluded = results.size - unseen.size,
                ).copy(snapshotId = snapshotState.id, snapshotCreated = snapshotCreated)
                val scores = debug.candidates.associateBy { it.memoryId }
                val packed = ArrayList<MemoryQueryResultData.MemoryInfo>(page.size)
                var bodyLength = 0
                var minimum = 0
                for (memory in page) {
                    val info = MemoryResultProjection.entry(
                        memoryRepository, memory, fullContent = false, includeLinks = includeLinks,
                        halfLifeDays = settings.decayHalfLifeDays,
                        includeArchivedNeighbors = archiveVisibility != MemoryLibraryPolicy.ArchiveVisibility.ACTIVE_ONLY,
                        score = scores[memory.id],
                        matchedChunks = search.previewChunks[memory.id].orEmpty(),
                        asOfMs = asOfMs,
                    )
                    if (charBudget != null) {
                        // Charge the actual UTF-16 header, separators and formatted fields, including long custom IDs.
                        val remaining = page.size - packed.size - 1
                        val header = base.copy(omittedByBudgetCount = remaining).headerSummary()
                        val nextLength = bodyLength + 5 + MemoryQueryResultData.formatMemoryInfo(info).length
                        minimum = header.length + nextLength
                        if (minimum > charBudget) break
                        bodyLength = nextLength
                    }
                    packed += info
                }
                val result = base.copy(
                    memories = packed, omittedByBudgetCount = page.size - packed.size,
                    hasMore = unseen.size > packed.size,
                )
                if (charBudget != null && ((packed.isEmpty() && page.isNotEmpty()) || result.toString().length > charBudget)) {
                    val needed = if (page.isEmpty()) result.toString().length else minimum
                    return@withLock ToolResult(tool.name, false, StringResultData(""),
                        "BUDGET_TOO_SMALL: need at least $needed UTF-16 characters. Nothing was marked seen.")
                }
                // Selection and publication share a per-snapshot coroutine mutex, so parallel pages cannot overlap.
                page.take(packed.size).forEach { snapshotState.seenMemoryIds.add(it.id) }
                snapshotState.lastAccessAtMs = System.currentTimeMillis()
                ToolResult(tool.name, true, result)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Memory query failed", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Failed to execute memory query: ${e.message}")
        }
    }

    private suspend fun resolveMemory(tool: AITool, repository: MemoryRepository, title: String?): Memory? {
        val uuid = tool.parameters.find { it.name == "uuid" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        return resolveEndpointMemory(repository, uuid, title)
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
            if (specifiedChunkSelectors != 0) {
                require(memory.isDocumentNode || MemoryLibraryPolicy.kind(memory) == MemoryLibraryPolicy.KNOWLEDGE) {
                    "Chunk selectors are only supported for knowledge notes and imported documents."
                }
                val selected = handleDocumentChunkRetrieval(
                    toolName = tool.name,
                    memoryRepository = memoryRepository,
                    memory = memory,
                    chunkIndexParam = chunkIndexParam,
                    chunkRangeParam = chunkRangeParam,
                    queryParam = queryParam,
                    limitParam = chunkLimitParam
                )
                if (selected.success && shouldReinforce) memoryRepository.recordRecall(memory.id, aiOnly = true)
                return selected
            }

            // 仅在允许强化时记录回忆，并校验条目未被并发删除
            val refreshed = if (shouldReinforce) {
                memoryRepository.recordRecall(memory.id, aiOnly = true)
                memoryRepository.findMemoryById(memory.id) ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Memory was deleted before retrieval completed."
                )
            } else {
                memory
            }
            check(MemoryCognitivePolicy.isAiEnabled(refreshed)) { "POLICY_DENIED: AI access has been disabled." }
            val settings = getMemorySearchSettingsPreferences(profileId).load()
            // 默认行为：返回完整记忆并附带仅限活跃且允许 AI 使用的一跳邻接关系
            val info = MemoryResultProjection.entry(
                memoryRepository = memoryRepository,
                memory = refreshed,
                fullContent = true,
                includeLinks = true,
                halfLifeDays = settings.decayHalfLifeDays,
                includeArchivedNeighbors = false,
            )
            val formattedResult = MemoryQueryResultData(memories = listOf(info))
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
        // Inline knowledge has no DocumentChunk rows. Use the same Unicode boundaries as import.
        val inline = if (memory.isDocumentNode) null else MemoryLibraryPolicy.chunks(memory.content)
        val total = inline?.size ?: memoryRepository.getTotalChunkCount(memory.id)
        val chunks = if (queryParam != null) {
            val limit = limitParam?.toInt() ?: 20
            if (inline != null) {
                memoryRepository.searchInlineChunks(inline, queryParam, limit)
            } else {
                memoryRepository.searchChunksInDocument(memory.id, queryParam, limit)
                    .map { IndexedValue(it.chunkIndex, it.content) }
            }
        } else {
            val (start, end) = if (chunkRangeParam != null) {
                val parts = chunkRangeParam.split('-')
                require(parts.size == 2) { "Expected chunk_range=start-end, e.g. 3-7" }
                parts[0].trim().toIntOrNull() to parts[1].trim().toIntOrNull()
            } else {
                val index = chunkIndexParam?.toIntOrNull()
                index to index
            }
            require(start != null && end != null && start in 1..total && end in start..total && end - start < 100) {
                "Chunk range out of bounds. Valid range: 1-$total, up to 100 chunks."
            }
            if (inline != null) {
                (start - 1 until end).map { IndexedValue(it, inline[it]) }
            } else {
                memoryRepository.getChunksByRange(memory.id, start - 1, end - 1)
                    .map { IndexedValue(it.chunkIndex, it.content) }
            }
        }
        require(chunks.isNotEmpty()) { "No matching chunks found (total=$total)" }
        val content = "Document: ${memory.title}\nUUID: ${memory.uuid}; revision: ${MemoryCognitivePolicy.revision(memory)}\n" +
            chunks.joinToString("\n---\n") { "Chunk ${it.index + 1}/$total:\n${it.value}" }
        ToolResult(toolName, true, StringResultData(content))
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
                aiOnly = true,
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
                val conflicts = similar.mapNotNull { (peer, _) ->
                    peer.uuid.takeIf { MemoryRetrievalScorer.mayContradict(peer.content, content) }
                }
                val conflictHint = if (conflicts.isEmpty()) "" else
                    "\nPOSSIBLE_CONTRADICTION: ${conflicts.joinToString()}. Verify both facts before linking as contradicts."
                val supersededHint = if (supersedesUuid != null) " [superseded: $supersedesUuid]" else ""
                val rev = MemoryCognitivePolicy.revision(memory).coerceAtLeast(1)
                val message = "Successfully created memory: '${memory.title}' (UUID: ${memory.uuid}; status: committed; revision: $rev)$supersededHint$similarHint$conflictHint"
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
            val updated = requireNotNull(
                memoryRepository.appendDiaryEntry(memory, content, phase, aiOnly = true, reopen = tool.field("reopen") == "true")
            ) { "Append failed" }
            val diary = MemoryDiaryPolicy.parse(updated.content)
            val message = "Appended entry " + diary.entries.size + " (" + phase + ") to diary UUID: " +
                updated.uuid + "; status: " + diary.status + ". Read the full timeline with get_memory_by_title(uuid)."
            val receipt = if (phase == MemoryDiaryPolicy.CLOSED && content.isBlank()) {
                "$message Closed with a timestamp only. No text was added."
            } else message
            ToolResult(toolName = tool.name, success = true, result = StringResultData(receipt))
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

            val expectedRevision = tool.parameters.find { it.name == "expected_revision" }?.value?.toInt()
            val observedRevision = MemoryCognitivePolicy.revision(memory)
            check(expectedRevision == null || expectedRevision == observedRevision) {
                "版本冲突：当前修订为 $observedRevision，请重新读取后再更新。"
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
                val rev = memoryRepository.updateDocument(memory, tool.parameters.find { it.name == "new_title" }?.value ?: memory.title,
                    mapOf(chunk.id to content), expectedRevision = observedRevision, aiOnly = true)
                return ToolResult(toolName = tool.name, success = true, result = StringResultData("Updated UUID: ${memory.uuid}; chunk_index: $index; revision: $rev. Read using the same UUID and chunk_index."))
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
            val validFromParam = tool.parameters.find { it.name == "valid_from" }?.value
            val validUntilParam = tool.parameters.find { it.name == "valid_until" }?.value
            val clearValidFrom = validFromParam?.trim()?.let { it.isEmpty() || it.equals("none", ignoreCase = true) } == true
            val clearValidUntil = validUntilParam?.trim()?.let { it.isEmpty() || it.equals("none", ignoreCase = true) } == true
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
                expectedRevision = observedRevision,
                aiOnly = true,
            )
            
            if (updatedMemory != null) {
                val rev = MemoryCognitivePolicy.revision(updatedMemory)
                val status = if (rev == observedRevision) "unchanged" else "committed"
                val message = "Updated UUID: ${updatedMemory.uuid}; title: ${updatedMemory.title}; status: $status; revision: $rev. Read with get_memory_by_title(uuid)."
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

    private suspend fun executeDeleteMemory(tool: AITool) = memoryCommand(tool) {
        val batch = tool.field("uuids")
        val entries = if (batch != null) {
            require(tool.field("title") == null && tool.field("uuid") == null) { "Do not mix uuids and single locators." }
            val ids = batch.split(',').map { it.trim() }
            require(ids.size in 2..50 && ids.distinct().size == ids.size && ids.none { it.isBlank() }) {
                "Provide 2..50 distinct comma-separated UUIDs."
            }
            ids.map { id -> requireNotNull(resolveEndpointMemory(this, id, null)) { "MEMORY_NOT_FOUND: refresh the selection." } }
        } else {
            val entry = requireNotNull(resolveMemory(tool, this, tool.field("title"))) {
                "MEMORY_NOT_FOUND: provide a UUID or unique title."
            }
            listOf(entry)
        }
        val revisions = entries.associate { it.uuid to MemoryCognitivePolicy.revision(it) }
        require(revisions.size == entries.size) { "Duplicate UUID" }
        val preview = tool.field("preview") == "true"
        if (!preview) {
            check(deleteMemoriesByUuids(revisions.keys, aiOnly = true, expectedRevisions = revisions)) { "Delete failed." }
        }
        val status = if (preview) "Preview only. Nothing deleted" else "Deleted"
        StringResultData("$status (${entries.size})\n" + entries.joinToString("\n") { "uuid=${it.uuid} title=${it.title}" })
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
        val memory = if (!uuid.isNullOrBlank()) {
            repository.findMemoryByUuid(uuid.trim())
        } else {
            val exact = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val candidates = repository.findMemoriesByTitle(exact).filter {
                it.title == exact && !it.archived && MemoryCognitivePolicy.isAiEnabled(it)
            }
            require(candidates.size <= 1) { "AMBIGUOUS_TITLE: use uuid. Matches: " + candidates.joinToString { it.uuid } }
            candidates.singleOrNull()
        }
        if (memory != null && !MemoryCognitivePolicy.isAiEnabled(memory)) {
            throw SecurityException("POLICY_DENIED: This memory is disabled for AI use by the user.")
        }
        return memory
    }

    private fun AITool.field(key: String): String? = parameters.find { it.name == key }?.value

    private suspend fun memoryCommand(
        tool: AITool,
        action: suspend MemoryRepository.() -> ToolResultData,
    ): ToolResult = try {
        val data = getMemoryRepository(resolveActiveProfileId(tool)).action()
        ToolResult(tool.name, true, data)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "Memory command ${tool.name} failed (${e.javaClass.simpleName})")
        ToolResult(tool.name, false, StringResultData(""), e.message ?: e.javaClass.simpleName)
    }

    private suspend fun MemoryRepository.endpoint(tool: AITool, side: String, required: Boolean): Memory? {
        val uuid = tool.field("${side}_uuid")
        val title = tool.field("${side}_title")
        if (uuid == null && title == null && !required) return null
        return requireNotNull(resolveEndpointMemory(this, uuid, title)) { "Provide a valid ${side}_uuid or ${side}_title" }
    }

    private suspend fun MemoryRepository.locateLinks(tool: AITool, unique: Boolean): List<MemoryLink> {
        val id = tool.field("link_id")?.toLong()
        val source = endpoint(tool, "source", required = id == null && unique)
        val target = endpoint(tool, "target", required = id == null && unique)
        val matches = queryMemoryLinks(
            linkId = id,
            sourceMemoryId = source?.id,
            targetMemoryId = target?.id,
            linkType = tool.field("link_type"),
            limit = if (unique) 2 else tool.field("limit")?.toInt() ?: 20,
            aiOnly = true,
        )
        require(matches.isNotEmpty() || (!unique && id == null)) { "LINK_NOT_FOUND: No matching visible relationship." }
        require(!unique || matches.size == 1) { "AMBIGUOUS_LINK: provide link_id or a more specific link_type." }
        return matches
    }

    private fun MemoryLink.receipt() = MemoryLinkResultData(
        sourceTitle = source.target.title,
        targetTitle = target.target.title,
        sourceUuid = source.target.uuid,
        targetUuid = target.target.uuid,
        linkId = id,
        linkType = type,
        weight = weight,
        description = description,
    )

    private suspend fun executeLinkMemories(tool: AITool) = memoryCommand(tool) {
        linkMemories(
            source = requireNotNull(endpoint(tool, "source", true)),
            target = requireNotNull(endpoint(tool, "target", true)),
            type = tool.field("link_type") ?: "related",
            weight = tool.field("weight")?.toFloat() ?: 0.7f,
            description = tool.field("description").orEmpty(),
            aiOnly = true,
        ).receipt()
    }

    private suspend fun executeQueryMemoryLinks(tool: AITool) = memoryCommand(tool) {
        val links = locateLinks(tool, unique = false).map { link ->
            MemoryLinkQueryResultData.LinkInfo(
                linkId = link.id,
                sourceTitle = link.source.target.title,
                targetTitle = link.target.target.title,
                sourceUuid = link.source.target.uuid,
                targetUuid = link.target.target.uuid,
                linkType = link.type,
                weight = link.weight,
                description = link.description,
            )
        }
        MemoryLinkQueryResultData(totalCount = links.size, links = links)
    }

    private suspend fun executeUpdateMemoryLink(tool: AITool) = memoryCommand(tool) {
        val link = locateLinks(tool, unique = true).single()
        val updated = updateLink(
            link.id,
            tool.field("new_link_type") ?: link.type,
            tool.field("weight")?.toFloat() ?: link.weight,
            tool.field("description") ?: link.description,
            aiOnly = true,
            expected = link,
        )
        requireNotNull(updated) { "LINK_NOT_FOUND" }.receipt()
    }

    private suspend fun executeDeleteMemoryLink(tool: AITool) = memoryCommand(tool) {
        val link = locateLinks(tool, unique = true).single()
        check(deleteLink(link.id, aiOnly = true, expected = link)) { "LINK_NOT_FOUND" }
        StringResultData("Deleted link_id: ${link.id}; type: ${link.type}")
    }

    private suspend fun executeMoveMemory(tool: AITool) = memoryCommand(tool) {
        val destination = requireNotNull(tool.field("target_folder_path")) { "target_folder_path is required" }
        val source = tool.field("source_folder_path")
        val uuids = parseTitlesParam(tool.field("uuids"))
        val titles = parseTitlesParam(tool.field("titles"))
        require(uuids.isEmpty() || titles.isEmpty()) { "Select by uuids or titles, not both." }
        require(tool.field("uuids") == null || uuids.isNotEmpty()) { "Empty uuids selection." }
        require(tool.field("titles") == null || titles.isNotEmpty()) { "Empty titles selection." }
        val entries = when {
            uuids.isNotEmpty() -> uuids.map { requireNotNull(resolveEndpointMemory(this, it, null)) { "UUID not found." } }
            titles.isNotEmpty() -> titles.map { requireNotNull(resolveEndpointMemory(this, null, it)) { "Title not found." } }
            source != null -> getMemoriesByFolderPath(source).filter {
                it.source != MemoryRepository.FOLDER_PLACEHOLDER_SOURCE && MemoryCognitivePolicy.isAiEnabled(it)
            }
            else -> error("Provide uuids, titles or source_folder_path.")
        }
        require(entries.isNotEmpty()) { "No memories matched. Nothing was moved." }
        check(moveMemoriesToFolder(entries.map { it.id }, destination, aiOnly = true, expectedSource = source)) {
            "Move failed."
        }
        val path = destination.ifBlank { MemoryRepository.ROOT_FOLDER_TOKEN }
        StringResultData("Moved ${entries.size} memories to '$path'. UUIDs: ${entries.joinToString { it.uuid }}")
    }

    private suspend fun executeMemoryFolders(tool: AITool) = memoryCommand(tool) {
        val action = tool.field("action") ?: "list"
        val path = tool.field("path")
        // The argument validator runs even for writes, so a bad page cannot report a failed write after commit.
        val offset = tool.field("offset")?.toInt() ?: 0
        if (action !in setOf("list", "stats")) require(!path.isNullOrBlank()) { "path is required" }
        when (action) {
            "list", "stats" -> Unit
            "create" -> check(createFolder(requireNotNull(path))) { "Could not create folder" }
            "rename" -> {
                val target = requireNotNull(tool.field("target_path")) { "target_path is required" }
                check(renameFolder(requireNotNull(path), target, aiOnly = true)) { "Could not rename folder" }
            }
            "delete" -> deleteFolder(requireNotNull(path), aiOnly = true)
            else -> error("action must be list, stats, create, rename or delete")
        }
        val rows = if (action == "stats") aiLibraryStatistics(path) else getAllFolderPaths(aiOnly = true)
        val page = rows.drop(offset).take(100)
        val next = if (page.size < rows.size - offset) offset + page.size else -1
        val label = if (action == "stats") "AI-visible statistics" else "Folders"
        StringResultData("$label: ${rows.size}; offset: $offset; next_offset: $next\n" + page.joinToString("\n"))
    }

    private fun parseTitlesParam(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw
            .split(',', '\n', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    override fun validateParameters(tool: AITool): ToolValidationResult = try {
        MemoryToolArguments.validate(tool)
        ToolValidationResult(valid = true)
    } catch (e: IllegalArgumentException) {
        ToolValidationResult(valid = false, errorMessage = "INVALID_ARGUMENT: " + e.message)
    }
}
