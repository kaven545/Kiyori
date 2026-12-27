package com.kiyori.runtime.api.chat.library

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.MemoryAutoSaveCandidate
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryAutoSaveCandidateRepository
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.AIToolHandler
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 每轮只尝试一次。公共服务失败等下一轮，单个空间失败不影响其余空间。 */
internal class MemoryAutoSaveScan(
    private val onFailure: (profileId: String?, error: Exception) -> Unit,
) {
    private val running = AtomicBoolean(false)

    suspend fun runUnlessBusy(scan: suspend () -> Unit): Boolean {
        if (!running.compareAndSet(false, true)) return false
        try {
            guard(null, scan)
        } finally {
            running.set(false)
        }
        return true
    }

    suspend fun forEachProfile(profileIds: List<String>, process: suspend (String) -> Unit) {
        // 偏好按原始列表读取，重复 ID 不能让本轮失败的请求再次进入处理。
        for (profileId in profileIds.distinct()) {
            guard(profileId) { process(profileId) }
        }
    }

    private suspend fun guard(profileId: String?, block: suspend () -> Unit) {
        currentCoroutineContext().ensureActive()
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 阻塞式存储在取消后可能先报 I/O 错。此处不重放请求，也不猜测候选的提交状态。
            currentCoroutineContext().ensureActive()
            onFailure(profileId, error)
        }
    }
}

class MemoryAutoSaveScheduler(
    private val context: Context,
    private val scope: CoroutineScope
) {
    companion object {
        private const val TAG = "MemoryAutoSaveScheduler"
        private const val LOOP_TICK_MS = 60 * 1000L
        const val DEFAULT_POLL_INTERVAL_MS =
            MemorySearchSettingsPreferences.DEFAULT_AUTO_SAVE_INTERVAL_MINUTES * 60 * 1000L
        private const val MAX_MESSAGES_PER_BATCH = 48
        private const val MAX_CANDIDATES_PER_RUN_PER_CHAT = 20
        private const val MIN_TOTAL_CANDIDATES_TO_EXTRACT = 5

        @Volatile
        private var instance: MemoryAutoSaveScheduler? = null

        fun getInstance(): MemoryAutoSaveScheduler? = instance
    }

    private val scan = MemoryAutoSaveScan { profileId, error ->
        val stage = if (profileId == null) "公共服务初始化" else "空间扫描"
        AppLogger.e(TAG, "长期记忆自动保存${stage}失败：${error.javaClass.simpleName}")
    }
    @Volatile
    private var loopJob: Job? = null
    private val nextRunAtMsByProfileId = ConcurrentHashMap<String, Long>()

    fun start() {
        if (loopJob?.isActive == true) return
        instance = this
        loopJob =
            scope.launch(Dispatchers.IO) {
                AppLogger.d(TAG, "长期记忆自动保存轮询器已启动")
                while (isActive) {
                    delay(LOOP_TICK_MS)
                    runOnce()
                }
            }
    }

    fun getMinutesUntilNextRun(
        profileId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val target = getOrInitNextRunAtMs(profileId, nowMs)
        val remainingMs = (target - nowMs).coerceAtLeast(0L)
        return ((remainingMs + 60_000L - 1L) / 60_000L).coerceAtLeast(0L)
    }

    suspend fun runOnce() {
        if (!scan.runUnlessBusy(::scanAndProcessCandidates)) {
            AppLogger.d(TAG, "上一轮长期记忆自动保存仍在运行，跳过本轮")
        }
    }

    private suspend fun scanAndProcessCandidates() {
        val profileIds = preferencesManager.memorySpaceListFlow.first()
        if (profileIds.isEmpty()) return

        val toolHandler = AIToolHandler.getInstance(context)
        val memoryService =
            EnhancedAIService.getAIServiceForFunction(context, FunctionType.MEMORY)
        val chatContentDao = AppDatabase.getDatabase(context).chatContentDao()
        val nowMs = System.currentTimeMillis()

        scan.forEachProfile(profileIds) { profileId ->
            val intervalMs = intervalMsForProfile(profileId)
            val nextRunAtMs = getOrInitNextRunAtMs(profileId, nowMs)
            if (nowMs < nextRunAtMs) {
                return@forEachProfile
            }

            val repository = MemoryAutoSaveCandidateRepository(context, profileId)
            val recoveredCount = repository.recoverStaleProcessingCandidates(nowMs = nowMs)
            if (recoveredCount > 0) {
                AppLogger.w(TAG, "恢复了 $recoveredCount 条超时滞留的长期记忆候选: profileId=$profileId")
            }
            val automaticEnabled = ApiPreferences.getInstance(context).enableMemoryAutoUpdateFlow.first()
            val allCandidates = repository.getPendingAndFailedCandidates().filter {
                automaticEnabled || MemoryAutoSaveCandidate.isSelectedUserMessageSource(it.sourceType)
            }
            if (allCandidates.size < MIN_TOTAL_CANDIDATES_TO_EXTRACT && allCandidates.none { MemoryAutoSaveCandidate.isSelectedUserMessageSource(it.sourceType) }) {
                val nextRunAt = System.currentTimeMillis() + intervalMs
                AppLogger.d(
                    TAG,
                    "候选总条数不足，继续累计并重置下次执行时间: profileId=$profileId, totalCandidates=${allCandidates.size}, nextRunAt=$nextRunAt"
                )
                scheduleNextRun(profileId, nextRunAt)
                return@forEachProfile
            }
            val groupedCandidates =
                allCandidates
                    .groupBy { it.chatId }
                    .filterKeys { it.isNotBlank() }

            if (groupedCandidates.isEmpty()) {
                scheduleNextRun(profileId, System.currentTimeMillis() + intervalMs)
                return@forEachProfile
            }

            AppLogger.d(
                TAG,
                "开始处理长期记忆候选: profileId=$profileId, chats=${groupedCandidates.size}"
            )

            for ((chatId, candidates) in groupedCandidates) {
                val orderedCandidates =
                    candidates.sortedWith(
                        compareBy<MemoryAutoSaveCandidate> { it.triggerMessageTimestamp }
                            .thenBy { it.createdAt.time }
                    )
                val batchCandidates = orderedCandidates.take(MAX_CANDIDATES_PER_RUN_PER_CHAT)
                val selectedUserCandidates =
                    batchCandidates.filter {
                        MemoryAutoSaveCandidate.isSelectedUserMessageSource(it.sourceType)
                    }
                val automaticCandidates =
                    batchCandidates.filterNot {
                        MemoryAutoSaveCandidate.isSelectedUserMessageSource(it.sourceType)
                    }

                if (selectedUserCandidates.isNotEmpty()) {
                    processChatCandidateGroup(
                        profileId = profileId,
                        chatId = chatId,
                        candidates = selectedUserCandidates,
                        repository = repository,
                        chatContentDao = chatContentDao,
                        toolHandler = toolHandler,
                        memoryService = memoryService
                    )
                }
                if (automaticCandidates.isNotEmpty()) {
                    processChatCandidateGroup(
                        profileId = profileId,
                        chatId = chatId,
                        candidates = automaticCandidates,
                        repository = repository,
                        chatContentDao = chatContentDao,
                        toolHandler = toolHandler,
                        memoryService = memoryService
                    )
                }
            }
            scheduleNextRun(profileId, System.currentTimeMillis() + intervalMs)
        }
    }

    private fun intervalMsForProfile(profileId: String): Long {
        val minutes = MemorySearchSettingsPreferences(context, profileId).loadAutoSaveIntervalMinutes()
        return minutes * 60_000L
    }

    private fun getOrInitNextRunAtMs(
        profileId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        nextRunAtMsByProfileId[profileId]?.takeIf { it > 0L }?.let { return it }
        val preferences = MemorySearchSettingsPreferences(context, profileId)
        val persisted = preferences.loadNextAutoSaveRunAtMs().takeIf { it > 0L }
        val target = persisted ?: (nowMs + intervalMsForProfile(profileId))
        scheduleNextRun(profileId, target)
        return target
    }

    private fun scheduleNextRun(profileId: String, nextRunAtMs: Long) {
        val normalized = nextRunAtMs.coerceAtLeast(0L)
        nextRunAtMsByProfileId[profileId] = normalized
        MemorySearchSettingsPreferences(context, profileId).saveNextAutoSaveRunAtMs(normalized)
    }

    private suspend fun processChatCandidateGroup(
        profileId: String,
        chatId: String,
        candidates: List<MemoryAutoSaveCandidate>,
        repository: MemoryAutoSaveCandidateRepository,
        chatContentDao: com.ai.assistance.operit.data.dao.ChatContentDao,
        toolHandler: AIToolHandler,
        memoryService: com.kiyori.runtime.api.chat.llmprovider.AIService
    ) {
        if (candidates.isEmpty()) return

        val isSelectedUserBatch =
            candidates.all {
                MemoryAutoSaveCandidate.isSelectedUserMessageSource(it.sourceType)
            }
        val candidateIds = candidates.map { it.id }
        repository.markProcessing(candidateIds)

        try {
            // 仅删除实际被本轮消息窗口覆盖的候选；若两触发点间消息数超过 48 条，未覆盖的早期候选必须退回队列等待下一轮。
            val coveredCandidateIds: List<Long>
            val uncoveredCandidateIds: List<Long>
            val messages =
                if (isSelectedUserBatch) {
                    val foundByCandidateId = linkedMapOf<Long, com.ai.assistance.operit.data.model.ChatMessage>()
                    withContext(Dispatchers.IO) {
                        candidates.forEach { candidate ->
                            chatContentDao.getMessageByTimestamp(
                                chatId = chatId,
                                timestamp = candidate.triggerMessageTimestamp
                            )?.toChatMessage()?.let { msg ->
                                foundByCandidateId[candidate.id] = msg
                            }
                        }
                    }
                    coveredCandidateIds = candidateIds
                    uncoveredCandidateIds = emptyList()
                    foundByCandidateId.values
                        .filter { it.sender == "user" && it.content.isNotBlank() }
                        .sortedBy { it.timestamp }
                } else {
                    val latestTriggerTimestamp = candidates.maxOf { it.triggerMessageTimestamp }
                    val fetched = withContext(Dispatchers.IO) {
                        chatContentDao.getMessagesForChatBeforeTimestampDesc(
                            chatId = chatId,
                            maxTimestamp = latestTriggerTimestamp,
                            limit = MAX_MESSAGES_PER_BATCH
                        )
                    }.asReversed().map { it.toChatMessage() }
                    val earliestCoveredTs = fetched.minOfOrNull { it.timestamp }
                    if (earliestCoveredTs == null) {
                        coveredCandidateIds = candidateIds
                        uncoveredCandidateIds = emptyList()
                    } else {
                        coveredCandidateIds = candidates
                            .filter { it.triggerMessageTimestamp >= earliestCoveredTs }
                            .map { it.id }
                            .ifEmpty { listOf(candidates.maxBy { it.triggerMessageTimestamp }.id) }
                        val coveredSet = coveredCandidateIds.toHashSet()
                        uncoveredCandidateIds = candidateIds.filterNot { it in coveredSet }
                    }
                    fetched
                }

            if (messages.isEmpty()) {
                AppLogger.w(TAG, "未找到候选对应消息，直接清理候选: profileId=$profileId, chatId=$chatId")
                repository.deleteCandidates(coveredCandidateIds)
                if (uncoveredCandidateIds.isNotEmpty()) repository.markPending(uncoveredCandidateIds)
                return
            }

            val conversationHistory =
                messages
                    .filter { message -> message.sender == "user" || message.sender == "ai" }
                    .map { message ->
                        val role =
                            if (message.sender == "user") {
                                "user"
                            } else {
                            "assistant"
                            }
                        role to message.content
                    }

            if (conversationHistory.isEmpty() || conversationHistory.none { it.first == "user" }) {
                AppLogger.w(TAG, "候选消息缺少有效用户上下文，直接清理候选: profileId=$profileId, chatId=$chatId")
                repository.deleteCandidates(coveredCandidateIds)
                if (uncoveredCandidateIds.isNotEmpty()) repository.markPending(uncoveredCandidateIds)
                return
            }

            val memoryContent =
                if (isSelectedUserBatch) {
                    conversationHistory
                        .filter { it.first == "user" }
                        .joinToString("\n\n") { it.second }
                        .trim()
                } else {
                    conversationHistory.lastOrNull { (role, content) ->
                        role == "assistant" && content.isNotBlank()
                    }?.second.orEmpty()
                }

            if (memoryContent.isBlank()) {
                AppLogger.w(TAG, "候选消息缺少可写入的记忆内容，直接清理候选: profileId=$profileId, chatId=$chatId")
                repository.deleteCandidates(coveredCandidateIds)
                if (uncoveredCandidateIds.isNotEmpty()) repository.markPending(uncoveredCandidateIds)
                return
            }

            MemoryLibrary.saveMemoryNow(
                context = context,
                toolHandler = toolHandler,
                conversationHistory = conversationHistory,
                content = memoryContent,
                aiService = memoryService,
                profileIdOverride = profileId,
                sourceReference = "chat:$chatId"
            )
            repository.deleteCandidates(coveredCandidateIds)
            if (uncoveredCandidateIds.isNotEmpty()) {
                repository.markPending(uncoveredCandidateIds)
            }
            AppLogger.d(
                TAG,
                "长期记忆候选处理成功: profileId=$profileId, covered=${coveredCandidateIds.size}, deferred=${uncoveredCandidateIds.size}"
            )
        } catch (e: CancellationException) {
            try {
                repository.markPending(candidateIds)
            } catch (cleanup: Exception) {
                if (cleanup !== e) e.addSuppressed(cleanup)
            }
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "长期记忆候选处理失败: profileId=$profileId, chatId=$chatId", e)
            repository.markFailed(candidateIds, e.message ?: e.javaClass.simpleName)
        }
    }
}
