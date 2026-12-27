package com.kiyori.platform.services.core

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.CharacterGroupCard
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.ai.assistance.operit.data.model.ChatTurnOptions
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryAutoSaveCandidateRepository
import com.kiyori.feature.chat.viewmodel.UiStateDelegate
import com.kiyori.platform.services.ChatServiceUiBridge
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.api.chat.enhance.MultiServiceManager
import com.kiyori.runtime.api.chat.llmprovider.AIService
import com.kiyori.runtime.chat.AIMessageManager
import com.kiyori.runtime.chat.ConversationCompactionCommitDecision
import com.kiyori.runtime.chat.ConversationCompactionContract
import com.kiyori.runtime.chat.ConversationCompactionPlan
import com.kiyori.runtime.chat.ConversationCompactionPlanResult
import com.kiyori.runtime.chat.ConversationCompactionRouteIdentity
import com.kiyori.runtime.chat.ConversationCompactionSnapshot
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.runtime.tools.ToolProgressBus
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** 仅允许同一对话、同一路由的下一次手动重试跳过一次失败的摘要生成。 */
internal class FailedCompactionRetry {
    private val failures = ConcurrentHashMap<String, ConversationCompactionSnapshot>()

    fun record(snapshot: ConversationCompactionSnapshot) {
        failures[snapshot.chatId] = snapshot
    }

    fun consume(
        snapshot: ConversationCompactionSnapshot,
        manualSend: Boolean,
        currentTokens: Long,
        maxTokens: Int,
    ): Boolean {
        // 取出即失效，避免旧标记在切换路由、编辑历史或并发发送后再次生效。
        val failed = failures.remove(snapshot.chatId) ?: return false
        return manualSend && failed == snapshot && maxTokens > 0 &&
            currentTokens > 0 && currentTokens * 100 < maxTokens * 92L
    }
}

/**
 * 消息协调委托类
 * 负责消息发送、自动总结、附件清理等核心协调逻辑
 */
/**
 * CHAT-02：手动发送或队列提交前冻结的不可变草稿快照，防止历史修复或压缩挂起前后
 * 重新读取共享输入框导致旧正文配新附件或跨对话错配。
 */
data class CodexComposerSelection(
    val funding: com.kiyori.capability.engines.FundingRef.ChatGptPlan,
    val modelId: String,
    val effortId: String?,
)

data class ExternalEngineComposerSelection(
    val engineId: com.kiyori.capability.engines.EngineId,
    val funding: com.kiyori.capability.engines.FundingRef,
    val modelId: String,
    val effortId: String? = null,
)

data class FrozenComposerSubmission(
    val chatId: String,
    val text: String,
    val attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo> = emptyList(),
    val replyToMessage: ChatMessage? = null,
    val consumeComposerDraftOnAccept: Boolean = true,
    val codex: CodexComposerSelection? = null,
    val execution: com.kiyori.platform.engines.DefaultEnginePreference? = null,
    val selectionStamp: com.kiyori.capability.engines.SelectionStamp? = null,
    val entryOrigin: com.kiyori.capability.engines.EntryOrigin =
        com.kiyori.capability.engines.EntryOrigin.LEGACY_UNSPECIFIED,
    val externalSelection: ExternalEngineComposerSelection? = null,
) {
    val resolvedExternalSelection: ExternalEngineComposerSelection?
        get() = externalSelection ?: codex?.let {
            ExternalEngineComposerSelection(
                engineId = com.kiyori.capability.engines.EngineId.CODEX,
                funding = it.funding,
                modelId = it.modelId,
                effortId = it.effortId,
            )
        }
}

/** 只有前台的隐式发送可以读取输入框。空正文也是确定的发送内容，不能用 null 让下层重读。 */
internal fun freezeSendInput(
    chatId: String,
    background: Boolean,
    autoContinuation: Boolean,
    frozen: FrozenComposerSubmission?,
    text: String?,
    attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo>?,
    reply: ChatMessage?,
    readDraft: () -> FrozenComposerSubmission,
): FrozenComposerSubmission {
    val input = when {
        frozen != null -> frozen
        !background && !autoContinuation && text == null && attachments == null -> {
            val draft = readDraft()
            if (reply == null) draft else draft.copy(replyToMessage = reply)
        }
        else -> FrozenComposerSubmission(chatId, text.orEmpty(), attachments.orEmpty(), reply, false)
    }
    return input.copy(
        chatId = chatId,
        text = if (autoContinuation) "" else input.text,
        attachments = input.attachments.toList(),
        consumeComposerDraftOnAccept = !autoContinuation && input.consumeComposerDraftOnAccept,
    )
}

internal sealed interface GroupPersonaAdmission {
    sealed interface Accepted : GroupPersonaAdmission
    data class Single(val activeCardId: String? = null) : Accepted
    data class ReadyGroup(val group: CharacterGroupCard) : Accepted
    enum class Rejected : GroupPersonaAdmission { Unavailable, Empty }
}

/** 群意图只读取一次。已选群不可用时必须拒绝，不能交给单卡入口解析成默认角色。 */
internal suspend fun resolveGroupPersonaAdmission(
    eligible: Boolean,
    promptFunctionType: PromptFunctionType,
    roleCardIdOverride: String?,
    activePrompt: suspend () -> ActivePrompt,
    groupById: suspend (String) -> CharacterGroupCard?,
): GroupPersonaAdmission {
    if (!eligible || promptFunctionType != PromptFunctionType.CHAT || !roleCardIdOverride.isNullOrBlank()) {
        return GroupPersonaAdmission.Single()
    }
    return try {
        when (val prompt = activePrompt()) {
            is ActivePrompt.CharacterCard -> GroupPersonaAdmission.Single(prompt.id)
            is ActivePrompt.CharacterGroup -> {
                val group = prompt.id.takeIf { it.isNotBlank() }?.let { groupById(it) }
                when {
                    group == null || group.id != prompt.id -> GroupPersonaAdmission.Rejected.Unavailable
                    group.members.isEmpty() -> GroupPersonaAdmission.Rejected.Empty
                    group.members.any { it.characterCardId.isBlank() } -> GroupPersonaAdmission.Rejected.Unavailable
                    else -> GroupPersonaAdmission.ReadyGroup(
                        group.copy(members = group.members.sortedBy { it.orderIndex })
                    )
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        GroupPersonaAdmission.Rejected.Unavailable
    }
}

/** 当作用域在调度前已取消，launch 块和它的 catch 都不会运行。正常返回可能已移交给群聊或压缩。 */
internal fun Job.observeSubmissionFailure(result: CompletableDeferred<ChatTurnSubmissionResult>?, chatId: String) {
    if (result == null) return
    invokeOnCompletion { cause ->
        if (cause != null) {
            val reason = if (cause is CancellationException) "Cancelled" else "Message preparation failed"
            result.complete(ChatTurnSubmissionResult.Rejected(chatId, reason))
        }
    }
}

/** 同一个聊天只允许一个编排所有者。取消后的清理仍占槽，其他聊天互不阻塞。 */
internal class GroupOrchestrationJobs {
    private val owners = ConcurrentHashMap<String, Job>()

    fun contains(chatId: String): Boolean = owners.containsKey(chatId)
    fun isCurrent(chatId: String, owner: Job): Boolean = owners[chatId] === owner && owner.isActive
    fun release(chatId: String, owner: Job) { owners.remove(chatId, owner) }
    fun cancel(chatId: String) { owners[chatId]?.cancel() }
    suspend fun cancelAndWait(chatId: String) { owners[chatId]?.cancelAndJoin() }

    fun tryLaunch(
        scope: CoroutineScope,
        chatId: String,
        result: CompletableDeferred<ChatTurnSubmissionResult>?,
        block: suspend (Job) -> Unit,
    ): Boolean {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            block(checkNotNull(currentCoroutineContext()[Job]))
        }
        if (owners.putIfAbsent(chatId, job) != null) {
            job.cancel()
            return false
        }
        // 先登记再启动，覆盖 Main.immediate 同步结束和未进入协程体就取消两种情形。
        job.invokeOnCompletion { owners.remove(chatId, job) }
        job.observeSubmissionFailure(result, chatId)
        job.start()
        return true
    }
}

class MessageCoordinationDelegate(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val chatHistoryDelegate: ChatHistoryDelegate,
    private val messageProcessingDelegate: MessageProcessingDelegate,
    private val tokenStatsDelegate: TokenStatisticsDelegate,
    private val apiConfigDelegate: ApiConfigDelegate,
    private val attachmentDelegate: AttachmentDelegate,
    private val uiStateDelegate: UiStateDelegate,
    private val getEnhancedAiService: () -> EnhancedAIService?,
    private var uiBridge: ChatServiceUiBridge
) {
    internal sealed class GroupPlanParseResult {
        data class Valid(val rounds: List<List<PlannedMember>>) : GroupPlanParseResult()
        data object Silent : GroupPlanParseResult()
        data class ExceededMaxRounds(val actualRounds: Int, val maxRounds: Int) : GroupPlanParseResult()
        data class Invalid(val reason: String) : GroupPlanParseResult()
    }

    internal data class PlannedMember(
        val id: String,
        val speak: Boolean
    )

    internal companion object {
        private const val TAG = "MessageCoordinationDelegate"
        private const val GROUP_MEMBER_TURN_TIMEOUT_MS = 180_000L

        /** GROUP-06 / GROUP-07：纯函数群聊规划解析器，显式区分有效、有意静默、超轮次上限、非法格式，仅在名称唯一时兼容名称映射。 */
        internal fun parseGroupPlannedRounds(
            rawContent: String,
            memberIds: Set<String>,
            memberNamesById: Map<String, String>,
            maxRounds: Int = FunctionalPrompts.MAX_GROUP_ORCHESTRATION_ROUNDS,
        ): GroupPlanParseResult {
            if (rawContent.isBlank()) return GroupPlanParseResult.Invalid("Empty planner response")
            val trimmed = rawContent.trim()
            val jsonText = when {
                trimmed.startsWith("{") && trimmed.endsWith("}") -> trimmed
                trimmed.contains("{") && trimmed.contains("}") -> {
                    val start = trimmed.indexOf("{")
                    val end = trimmed.lastIndexOf("}")
                    if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
                }
                else -> trimmed
            }

            // GROUP-07：仅对群内唯一名称建立兼容映射，同名角色禁止覆盖，必须使用显式 ID。
            val nameCounts = HashMap<String, Int>()
            memberNamesById.values.forEach { rawName ->
                val normalized = rawName.trim()
                if (normalized.isNotEmpty()) {
                    nameCounts[normalized] = (nameCounts[normalized] ?: 0) + 1
                }
            }
            val uniqueNameToId = memberNamesById.entries
                .mapNotNull { (id, rawName) ->
                    val normalized = rawName.trim()
                    if (normalized.isNotEmpty() && nameCounts[normalized] == 1) normalized to id else null
                }
                .toMap()

            fun resolveId(value: String?): String? {
                val trimmedValue = value?.trim().orEmpty()
                if (trimmedValue.isBlank()) return null
                if (memberIds.contains(trimmedValue)) return trimmedValue
                return uniqueNameToId[trimmedValue]
            }

            var sawAnyUnknownOrMalformedEntry = false
            var sawAnyValidEntry = false

            fun parseMemberFromJson(item: Any?): PlannedMember? {
                return when (item) {
                    is String -> {
                        val id = resolveId(item)
                        if (id == null) {
                            sawAnyUnknownOrMalformedEntry = true
                            null
                        } else {
                            sawAnyValidEntry = true
                            PlannedMember(id, true)
                        }
                    }
                    is JSONObject -> {
                        val id = resolveId(
                            item.optString("id")
                                .ifBlank { item.optString("memberId") }
                                .ifBlank { item.optString("roleId") }
                                .ifBlank { item.optString("name") }
                        )
                        if (id == null) {
                            sawAnyUnknownOrMalformedEntry = true
                            null
                        } else {
                            sawAnyValidEntry = true
                            val skip = item.optBoolean("skip", false)
                            val speak = item.optBoolean("speak", !skip)
                            PlannedMember(id, speak)
                        }
                    }
                    else -> {
                        sawAnyUnknownOrMalformedEntry = true
                        null
                    }
                }
            }

            val obj = try {
                JSONObject(jsonText)
            } catch (e: Exception) {
                return GroupPlanParseResult.Invalid("Malformed planner JSON")
            }

            val roundsArray = obj.optJSONArray("rounds")
            if (roundsArray != null) {
                if (roundsArray.length() > maxRounds) {
                    return GroupPlanParseResult.ExceededMaxRounds(roundsArray.length(), maxRounds)
                }
                val validRounds = mutableListOf<List<PlannedMember>>()
                var hadDeclaredMemberSlot = false
                for (i in 0 until roundsArray.length()) {
                    val roundArray = roundsArray.optJSONArray(i)
                        ?: return GroupPlanParseResult.Invalid("Round ${i + 1} is not a JSON array")
                    val roundMembers = mutableListOf<PlannedMember>()
                    val seen = mutableSetOf<String>()
                    for (j in 0 until roundArray.length()) {
                        hadDeclaredMemberSlot = true
                        val member = parseMemberFromJson(roundArray.opt(j)) ?: continue
                        if (seen.add(member.id)) {
                            roundMembers.add(member)
                        }
                    }
                    val speakers = roundMembers.filter { it.speak }
                    if (speakers.isNotEmpty()) {
                        validRounds.add(speakers)
                    }
                }
                if (validRounds.isNotEmpty()) {
                    return GroupPlanParseResult.Valid(validRounds)
                }
                // {"rounds":[]} / {"rounds":[[]]} 或所有合法成员均 speak=false -> 有意静默
                if (!hadDeclaredMemberSlot || (sawAnyValidEntry && !sawAnyUnknownOrMalformedEntry)) {
                    return GroupPlanParseResult.Silent
                }
                return GroupPlanParseResult.Invalid("No valid group member IDs in planner response")
            }

            // 兼容旧格式：{"order":[...]} / {"plan":[...]} / {"members":[...]}
            val orderArray = obj.optJSONArray("order")
                ?: obj.optJSONArray("plan")
                ?: obj.optJSONArray("members")
            if (orderArray != null) {
                val members = mutableListOf<PlannedMember>()
                val seen = mutableSetOf<String>()
                for (i in 0 until orderArray.length()) {
                    val member = parseMemberFromJson(orderArray.opt(i)) ?: continue
                    if (seen.add(member.id)) {
                        members.add(member)
                    }
                }
                val speakers = members.filter { it.speak }
                if (speakers.isNotEmpty()) {
                    return GroupPlanParseResult.Valid(listOf(speakers))
                }
                if (orderArray.length() == 0 || (sawAnyValidEntry && !sawAnyUnknownOrMalformedEntry)) {
                    return GroupPlanParseResult.Silent
                }
                return GroupPlanParseResult.Invalid("No valid member IDs in legacy planner response")
            }

            return GroupPlanParseResult.Invalid("Planner JSON missing rounds/order field")
        }

        /** GROUP-08：为群聊规划器构造仅含元数据的结构化线索，不泄露本地路径或完整正文。 */
        internal fun buildGroupPlannerUserSummary(
            userText: String,
            attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo>,
            replyToMessage: ChatMessage?,
            useEnglish: Boolean,
        ): String {
            val cues = mutableListOf<String>()
            if (attachments.isNotEmpty()) {
                val imageCount = attachments.count { it.mimeType.startsWith("image/", ignoreCase = true) }
                val audioCount = attachments.count { it.mimeType.startsWith("audio/", ignoreCase = true) }
                val videoCount = attachments.count { it.mimeType.startsWith("video/", ignoreCase = true) }
                val refCount = attachments.count { it.filePath.startsWith("conversation_ref:") }
                val otherCount = (attachments.size - imageCount - audioCount - videoCount - refCount).coerceAtLeast(0)
                val parts = mutableListOf<String>()
                if (imageCount > 0) parts += if (useEnglish) "$imageCount image(s)" else "图片 $imageCount 项"
                if (audioCount > 0) parts += if (useEnglish) "$audioCount audio" else "音频 $audioCount 项"
                if (videoCount > 0) parts += if (useEnglish) "$videoCount video" else "视频 $videoCount 项"
                if (refCount > 0) parts += if (useEnglish) "$refCount referenced chat(s)" else "历史对话引用 $refCount 项"
                if (otherCount > 0) parts += if (useEnglish) "$otherCount file(s)" else "文件 $otherCount 项"
                cues += if (useEnglish) {
                    "[Attachments: ${parts.joinToString(", ")}]"
                } else {
                    "[附件：${parts.joinToString("，")}]"
                }
            }
            if (replyToMessage != null) {
                val senderLabel = replyToMessage.roleName.takeIf { it.isNotBlank() }
                    ?: if (replyToMessage.sender == "user") {
                        if (useEnglish) "user" else "用户"
                    } else {
                        if (useEnglish) "assistant" else "角色"
                    }
                cues += if (useEnglish) {
                    "[Replying to $senderLabel]"
                } else {
                    "[回复了 $senderLabel 的消息]"
                }
            }
            val cleanText = userText.trim()
            return when {
                cues.isEmpty() -> cleanText
                cleanText.isEmpty() -> cues.joinToString(" ")
                else -> "${cues.joinToString(" ")}\n$cleanText"
            }
        }

        /**
         * 发送前待处理输入的 token 估算：必须纳入可估算的附件正文与元数据，
         * 否则含大附件的新消息会在压缩阈值判断中被当成纯文本。这里不读文件、不做 I/O。
         */
        internal fun estimatePendingInputTokens(
            messageText: String,
            attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo>,
        ): Int {
            var total = ChatUtils.estimateTokenCount(messageText).toLong()
            attachments.forEach { attachment ->
                total += ChatUtils.estimateTokenCount(attachment.content)
                total += ChatUtils.estimateTokenCount(attachment.fileName)
                total += ChatUtils.estimateTokenCount(attachment.mimeType)
            }
            return total.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        }
    }

    // 总结状态（使用 summarizeHistory 时）
    private val _isSummarizing = MutableStateFlow(false)
    val isSummarizing: StateFlow<Boolean> = _isSummarizing.asStateFlow()

    private val _isUpdatingMemory = MutableStateFlow(false)

    private val _summarizingChatId = MutableStateFlow<String?>(null)
    val summarizingChatId: StateFlow<String?> = _summarizingChatId.asStateFlow()

    // 发送消息触发的异步总结状态（使用 launchAsyncSummaryForSend 时）
    private val _isSendTriggeredSummarizing = MutableStateFlow(false)
    val isSendTriggeredSummarizing: StateFlow<Boolean> = _isSendTriggeredSummarizing.asStateFlow()

    private val _sendTriggeredSummarizingChatId = MutableStateFlow<String?>(null)
    val sendTriggeredSummarizingChatId: StateFlow<String?> = _sendTriggeredSummarizingChatId.asStateFlow()

    // 保存总结任务的 Job 引用，用于取消
    private var summaryJob: Job? = null
    private var sendTriggeredSummaryJob: Job? = null
    private val failedCompactionRetry = FailedCompactionRetry()
    // 所有历史压缩（手动、发送触发、切片、限额触发）共享的统一互斥锁，
    // 避免并发压缩基于同一旧快照提交互相覆盖，或与新一轮发送交错。
    private val compactionMutex = Mutex()

    // 保存当前的 promptFunctionType，用于自动继续时保持提示词一致性
    private var currentPromptFunctionType: PromptFunctionType = PromptFunctionType.CHAT
    private var currentChatModelConfigIdOverride: String? = null
    private var currentChatModelIndexOverride: Int? = null
    private var currentMemorySpaceIdOverride: String? = null

    private var nonFatalErrorCollectorJob: Job? = null
    private val characterCardManager = CharacterCardManager.getInstance(context)
    private val characterGroupCardManager = CharacterGroupCardManager.getInstance(context)
    private val activePromptManager = ActivePromptManager.getInstance(context)
    private val displayPreferencesManager = DisplayPreferencesManager.getInstance(context)
    private val plannerServiceManager = MultiServiceManager(context)
    private data class PendingAutoContinuationRequest(
        val chatId: String,
        val promptFunctionType: PromptFunctionType,
        val chatModelConfigIdOverride: String?,
        val chatModelIndexOverride: Int?,
        val memorySpaceIdOverride: String?,
        val roleCardIdOverride: String?,
        val isGroupOrchestrationTurn: Boolean,
        val groupParticipantNamesText: String?,
        var waitJob: Job? = null
    )

    // GROUP-05：整轮群聊编排的唯一可取消所有者（覆盖规划、成员切换与收尾）
    private val groupJobs = GroupOrchestrationJobs()

    fun isGroupOrchestrationActive(chatId: String): Boolean = groupJobs.contains(chatId)

    fun cancelGroupOrchestration(chatId: String) = groupJobs.cancel(chatId)

    suspend fun cancelGroupOrchestrationForDestructiveMutation(chatId: String) = groupJobs.cancelAndWait(chatId)

    private val pendingAutoContinuationByChatId =
        ConcurrentHashMap<String, PendingAutoContinuationRequest>()

    init {
        ensureNonFatalErrorCollectorStarted()
    }

    private fun ensureNonFatalErrorCollectorStarted() {
        if (nonFatalErrorCollectorJob?.isActive == true) return
        nonFatalErrorCollectorJob = coroutineScope.launch {
            messageProcessingDelegate.nonFatalErrorEvent.collect { errorMessage ->
                uiStateDelegate.showToast(errorMessage)
            }
        }
    }



    private fun fallbackConversationTitle(userText: String, attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo>): String {
        return attachments.firstOrNull()?.fileName?.trim()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.new_conversation)
    }

    private fun launchConversationTitleGeneration(
        chatId: String,
        userText: String,
        attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo>,
        fallbackTitle: String
    ) {
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val generatedTitle = EnhancedAIService.getChatInstance(context, chatId)
                    .generateConversationTitle(
                        userText = userText,
                        attachmentFileNames = attachments.map { it.fileName }
                    )
                    .trim()
                val currentTitle = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId }?.title
                if (generatedTitle.isNotBlank() && currentTitle == fallbackTitle) {
                    chatHistoryDelegate.updateChatTitle(chatId, generatedTitle)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "生成群组对话标题失败", e)
            }
        }
    }

    private suspend fun recalculateStableWindowSize(
        service: EnhancedAIService,
        chatId: String?,
        roleCardId: String?,
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        groupOrchestrationMode: Boolean = false,
        groupParticipantNamesText: String? = null,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        memorySpaceIdOverride: String? = null
    ): Int {
        val currentChat = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId }
        val currentRoleName =
            roleCardId?.let {
                runCatching { characterCardManager.getCharacterCardFlow(it).first().name }
                    .getOrNull()
            }
        return AIMessageManager.calculateStableContextWindow(
            enhancedAiService = service,
            chatId = chatId,
            chatHistory = chatId?.let { chatHistoryDelegate.getRuntimeChatHistory(it) }.orEmpty(),
            workspacePath = currentChat?.workspace,
            workspaceEnv = currentChat?.workspaceEnv,
            promptFunctionType = promptFunctionType,
            roleCardId = roleCardId,
            currentRoleName = currentRoleName,
            splitHistoryByRole = true,
            groupOrchestrationMode = groupOrchestrationMode,
            groupParticipantNamesText = groupParticipantNamesText,
            chatModelConfigIdOverride = chatModelConfigIdOverride,
            chatModelIndexOverride = chatModelIndexOverride,
            memorySpaceIdOverride = memorySpaceIdOverride,
            publishEstimate = false
        )
    }

    /** 图片等输入端的能力预检必须使用发送时同一角色绑定，不能只检查全局 CHAT 映射。 */
    suspend fun resolveInputModelConfig(chatId: String?, roleCardIdOverride: String? = null): com.ai.assistance.operit.data.model.ModelConfigData {
        val roleCardId = resolveRoleCardId(chatId, roleCardIdOverride)
        val role = resolveRoleCardChatModelOverrides(roleCardId)
        val local = chatId?.let { withContext(Dispatchers.IO) {
            com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context).localLinkStore.choice(it)
        } }
        val (configId, modelIndex) = if (role.first == null && local?.configId != null)
            local.configId to local.modelIndex else role
        val service = if (chatId != null) EnhancedAIService.getChatInstance(context, chatId) else EnhancedAIService.getInstance(context)
        return service.getModelConfigForFunction(FunctionType.CHAT, configId, modelIndex)
    }

    private suspend fun resolveBoundRoleCardId(chatId: String?): String? {
        if (chatId.isNullOrBlank()) {
            return null
        }
        val chatMeta = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId } ?: return null
        if (!chatMeta.characterGroupId.isNullOrBlank()) {
            return null
        }
        val characterCardName = chatMeta.characterCardName?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { characterCardManager.findCharacterCardByName(characterCardName)?.id }.getOrNull()
    }

    /** 只在本次前台会话内比较，不把角色内容、模型配置或密钥写入任务检查点。 */
    internal class TaskBinding(
        val card: CharacterCard,
        val model: com.ai.assistance.operit.data.model.ModelConfigData,
        val index: Int,
    ) {
        fun matches(other: TaskBinding) = card == other.card && model == other.model && index == other.index
    }

    internal suspend fun resolveTaskBinding(chatId: String): TaskBinding {
        val id = resolveRoleCardId(chatId, null)
        val card = characterCardManager.getCharacterCardFlow(id).first()
        val bindings = bindingsFromCard(card)
        val index =
            if (bindings.chatModelConfigId != null) {
                checkNotNull(bindings.chatModelIndex)
            } else {
                FunctionalConfigManager(context).getConfigMappingForFunction(FunctionType.CHAT).modelIndex
            }
        val service = EnhancedAIService.getChatInstance(context, chatId)
        val model =
            service.getModelConfigForFunction(
                FunctionType.CHAT,
                bindings.chatModelConfigId,
                bindings.chatModelIndex,
            )
        return TaskBinding(card, model, index)
    }

    private suspend fun resolveRoleCardId(
        chatId: String?,
        roleCardId: String?,
        preferActiveRoleCard: Boolean = false,
        activeCardId: String? = null,
    ): String {
        if (roleCardId != null) {
            return roleCardId
        }
        if (preferActiveRoleCard) {
            return activeCardId ?: activePromptManager.resolveActiveCardIdForSend()
        }
        return resolveBoundRoleCardId(chatId)
            ?: activeCardId
            ?: activePromptManager.resolveActiveCardIdForSend()
    }

    private suspend fun resolveWindowEstimateRoleCardId(
        chatId: String?,
        roleCardId: String?
    ): String? {
        return roleCardId
            ?: resolveBoundRoleCardId(chatId)
            ?: runCatching { activePromptManager.resolveActiveCardIdForSend() }.getOrNull()
    }

    private suspend fun resolveRegenerationRoleCardId(
        chatId: String,
        message: ChatMessage,
    ): String {
        val roleName = message.roleName.trim()
        if (roleName.isNotEmpty()) {
            val card = characterCardManager.findCharacterCardByName(roleName)
            if (card != null) {
                return card.id
            }
        }
        return resolveWindowEstimateRoleCardId(chatId, null)
            ?: CharacterCardManager.DEFAULT_CHARACTER_CARD_ID
    }

    private fun isGroupChatSession(chatId: String?): Boolean {
        if (chatId.isNullOrBlank()) return false
        return chatHistoryDelegate.chatHistories.value
            .firstOrNull { it.id == chatId }
            ?.characterGroupId
            ?.isNotBlank() == true
    }

    private fun resolveWindowEstimateService(chatId: String?): EnhancedAIService? {
        return if (chatId.isNullOrBlank()) {
            getEnhancedAiService()
        } else {
            EnhancedAIService.getChatInstance(context, chatId)
        }
    }

    suspend fun refreshStableContextWindow(
        chatId: String? = null,
        roleCardId: String? = null,
        promptFunctionType: PromptFunctionType? = null,
        groupOrchestrationMode: Boolean = false,
        groupParticipantNamesText: String? = null,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        memorySpaceIdOverride: String? = null
    ): Int? {
        val targetChatId = chatId ?: chatHistoryDelegate.currentChatId.value ?: return null
        val service = resolveWindowEstimateService(targetChatId) ?: return null
        val effectiveRoleCardId = resolveWindowEstimateRoleCardId(targetChatId, roleCardId)
        val effectivePromptFunctionType = promptFunctionType ?: currentPromptFunctionType
        val effectiveChatModelConfigIdOverride =
            chatModelConfigIdOverride ?: currentChatModelConfigIdOverride
        val effectiveChatModelIndexOverride =
            chatModelIndexOverride ?: currentChatModelIndexOverride
        val effectiveMemorySpaceIdOverride =
            memorySpaceIdOverride
                ?: currentMemorySpaceIdOverride
                ?: effectiveRoleCardId?.let { resolveRoleCardMemoryProfileOverride(it) }

        val newWindowSize =
            recalculateStableWindowSize(
                service = service,
                chatId = targetChatId,
                roleCardId = effectiveRoleCardId,
                promptFunctionType = effectivePromptFunctionType,
                groupOrchestrationMode = groupOrchestrationMode,
                groupParticipantNamesText = groupParticipantNamesText,
                chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                chatModelIndexOverride = effectiveChatModelIndexOverride,
                memorySpaceIdOverride = effectiveMemorySpaceIdOverride
            )
        val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts(targetChatId)
        val providerUsage = tokenStatsDelegate.getCumulativeProviderUsage(targetChatId)
        chatHistoryDelegate.saveCurrentChat(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            actualContextWindowSize = newWindowSize.toLong(),
            providerUsage = providerUsage,
            chatIdOverride = targetChatId
        )
        withContext(Dispatchers.Main) {
            tokenStatsDelegate.setTokenCounts(
                targetChatId,
                inputTokens,
                outputTokens,
                newWindowSize.toLong()
            )
        }
        AppLogger.d(
            TAG,
            "上下文窗口已刷新: chatId=$targetChatId, window=$newWindowSize, " +
                "input=$inputTokens, output=$outputTokens, service=${service.javaClass.simpleName}, " +
                "promptType=$effectivePromptFunctionType"
        )
        return newWindowSize
    }

    fun submitUserMessage(
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        roleCardIdOverride: String? = null,
        preferActiveRoleCard: Boolean = false,
        chatIdOverride: String? = null,
        messageTextOverride: String? = null,
        attachmentsOverride: List<com.ai.assistance.operit.data.model.AttachmentInfo>? = null,
        replyToMessageOverride: ChatMessage? = null,
        persistedUserMessage: ChatMessage? = null,
        suppressUserMessageInHistory: Boolean = false,
        frozenComposerSubmission: FrozenComposerSubmission? = null,
        proxySenderNameOverride: String? = null,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        turnOptions: ChatTurnOptions = ChatTurnOptions(),
        allowBackgroundSummary: Boolean = false,
    ): kotlinx.coroutines.CompletableDeferred<ChatTurnSubmissionResult> {
        val deferred = kotlinx.coroutines.CompletableDeferred<ChatTurnSubmissionResult>()
        val effectiveChatIdOverride = frozenComposerSubmission?.chatId?.takeIf { it.isNotBlank() } ?: chatIdOverride
        val requestedChatId = effectiveChatIdOverride?.takeIf { it.isNotBlank() } ?: chatHistoryDelegate.currentChatId.value
        if (requestedChatId == null) {
            launchSendMessageInternal(deferred, null) {
                val createdChatId = chatHistoryDelegate.createNewChatAndReturnId()
                if (createdChatId.isNullOrBlank()) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_cannot_create_new))
                    deferred.complete(ChatTurnSubmissionResult.Rejected("", "Failed to create conversation"))
                    return@launchSendMessageInternal
                }
                // 同步绑定新建对话草稿，避免异步 currentChatId 收集器尚未运行前读到空草稿。
                if (chatHistoryDelegate.currentChatId.value == createdChatId) {
                    messageProcessingDelegate.setActiveDraftChat(createdChatId)
                }
                sendMessageInternal(
                    promptFunctionType = promptFunctionType,
                    roleCardIdOverride = roleCardIdOverride,
                    preferActiveRoleCard = preferActiveRoleCard,
                    chatIdOverride = createdChatId,
                    messageTextOverride = messageTextOverride,
                    attachmentsOverride = attachmentsOverride,
                    replyToMessageOverride = replyToMessageOverride,
                    persistedGroupInput = persistedUserMessage,
                    suppressUserMessageInHistory = suppressUserMessageInHistory,
                    frozenComposerSubmission = frozenComposerSubmission?.copy(chatId = createdChatId),
                    proxySenderNameOverride = proxySenderNameOverride,
                    chatModelConfigIdOverride = chatModelConfigIdOverride,
                    chatModelIndexOverride = chatModelIndexOverride,
                    turnOptions = turnOptions,
                    allowBackgroundSummary = allowBackgroundSummary,
                    submissionDeferred = deferred
                )
            }
        } else {
            launchSendMessageInternal(deferred, requestedChatId) {
                sendMessageInternal(
                    promptFunctionType = promptFunctionType,
                    roleCardIdOverride = roleCardIdOverride,
                    preferActiveRoleCard = preferActiveRoleCard,
                    chatIdOverride = effectiveChatIdOverride?.takeIf { it.isNotBlank() },
                    requestedChatId = requestedChatId,
                    messageTextOverride = messageTextOverride,
                    attachmentsOverride = attachmentsOverride,
                    replyToMessageOverride = replyToMessageOverride,
                    persistedGroupInput = persistedUserMessage,
                    suppressUserMessageInHistory = suppressUserMessageInHistory,
                    frozenComposerSubmission = frozenComposerSubmission,
                    proxySenderNameOverride = proxySenderNameOverride,
                    chatModelConfigIdOverride = chatModelConfigIdOverride,
                    chatModelIndexOverride = chatModelIndexOverride,
                    turnOptions = turnOptions,
                    allowBackgroundSummary = allowBackgroundSummary,
                    submissionDeferred = deferred
                )
            }
        }
        return deferred
    }

    /** 所有非 suspend 入口统一在协程内执行可挂起的发送准备，避免主线程 runBlocking。 */
    private fun launchSendMessageInternal(
        submissionDeferred: kotlinx.coroutines.CompletableDeferred<ChatTurnSubmissionResult>?,
        fallbackChatId: String?,
        block: suspend () -> Unit,
    ) {
        coroutineScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                submissionDeferred?.complete(
                    ChatTurnSubmissionResult.Rejected(fallbackChatId.orEmpty(), e.message ?: "Cancelled")
                )
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "发送消息失败: ${e.message}", e)
                submissionDeferred?.complete(
                    ChatTurnSubmissionResult.Rejected(
                        fallbackChatId.orEmpty(),
                        e.message ?: e::class.java.simpleName
                    )
                )
                uiStateDelegate.showErrorMessage(
                    context.getString(
                        R.string.message_send_failed,
                        e.message ?: e::class.java.simpleName,
                    )
                )
            }
        }.observeSubmissionFailure(submissionDeferred, fallbackChatId.orEmpty())
    }

    /**
     * 发送用户消息
     * 检查是否有当前对话，如果没有则自动创建新对话
     */
    fun sendUserMessage(
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        roleCardIdOverride: String? = null,
        preferActiveRoleCard: Boolean = false,
        chatIdOverride: String? = null,
        messageTextOverride: String? = null,
        attachmentsOverride: List<com.ai.assistance.operit.data.model.AttachmentInfo>? = null,
        proxySenderNameOverride: String? = null,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        turnOptions: ChatTurnOptions = ChatTurnOptions()
    ) {
        submitUserMessage(
            promptFunctionType = promptFunctionType,
            roleCardIdOverride = roleCardIdOverride,
            preferActiveRoleCard = preferActiveRoleCard,
            chatIdOverride = chatIdOverride,
            messageTextOverride = messageTextOverride,
            attachmentsOverride = attachmentsOverride,
            proxySenderNameOverride = proxySenderNameOverride,
            chatModelConfigIdOverride = chatModelConfigIdOverride,
            chatModelIndexOverride = chatModelIndexOverride,
            turnOptions = turnOptions,
        )
    }

    suspend fun regenerateSingleAiMessage(
        index: Int,
        expectedChatId: String? = null,
        expectedTimestamp: Long? = null,
    ) {
        val chatId =
            expectedChatId
                ?: chatHistoryDelegate.currentChatId.value
                ?: throw IllegalStateException(context.getString(R.string.chat_no_active_conversation))
        if (messageProcessingDelegate.isChatLoading(chatId) ||
            compactionMutex.isLocked ||
            _isSendTriggeredSummarizing.value
        ) {
            throw IllegalStateException(context.getString(R.string.chat_regenerate_busy))
        }
        // 在任何挂起修复之前先冻结目标消息的时间戳，防止修复或翻页后索引错位指向错误消息。
        val preRepairTargetTimestamp =
            expectedTimestamp
                ?: if (chatHistoryDelegate.currentChatId.value == chatId) {
                    chatHistoryDelegate.chatHistory.value.getOrNull(index)?.timestamp
                } else {
                    null
                }
        repairAssistantReplayHistoryBeforeBoundary(
            chatId = chatId,
            boundary = "regeneration",
        )

        if (chatHistoryDelegate.currentChatId.value != chatId && preRepairTargetTimestamp == null) {
            throw IllegalStateException(context.getString(R.string.chat_draft_changed_before_send))
        }
        val currentHistory =
            if (chatHistoryDelegate.currentChatId.value == chatId) {
                chatHistoryDelegate.chatHistory.value
            } else {
                emptyList()
            }
        val targetMessage =
            if (preRepairTargetTimestamp != null) {
                currentHistory.firstOrNull { it.timestamp == preRepairTargetTimestamp }
                    ?: chatHistoryDelegate.getRuntimeChatHistoryUpTo(
                        chatId = chatId,
                        upToTimestampInclusive = preRepairTargetTimestamp,
                    ).lastOrNull { it.timestamp == preRepairTargetTimestamp }
            } else {
                currentHistory.getOrNull(index)
            }
                ?: throw IndexOutOfBoundsException(context.getString(R.string.chat_invalid_message_index))
        if (targetMessage.sender != "ai") {
            throw IllegalArgumentException(context.getString(R.string.chat_only_ai_message_allowed))
        }
        val runtimeHistory =
            chatHistoryDelegate.getRuntimeChatHistoryUpTo(
                chatId = chatId,
                upToTimestampInclusive = targetMessage.timestamp
            )
        val targetRuntimeIndex = runtimeHistory.indexOfFirst { it.timestamp == targetMessage.timestamp }
        if (targetRuntimeIndex < 0) {
            throw IndexOutOfBoundsException(context.getString(R.string.chat_invalid_message_index))
        }
        val requestHistory = runtimeHistory.take(targetRuntimeIndex)
        val requestMessageContent =
            requestHistory.lastOrNull()
                ?.takeIf { it.sender == "user" }
                ?.content
                .orEmpty()

        val currentChat = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId }
        val groupParticipantNamesText = buildBoundGroupParticipantNamesText(chatId)
        val groupOrchestrationMode = groupParticipantNamesText != null
        val workspacePath = currentChat?.workspace
        val roleCardId = resolveRegenerationRoleCardId(chatId, targetMessage)
        val roleCard =
            try {
                characterCardManager.getCharacterCardFlow(roleCardId).first()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                null
            }
        val currentRoleName =
            roleCard?.name
                ?.takeIf { it.isNotBlank() }
                ?: targetMessage.roleName
                .ifBlank { targetMessage.roleName }

        val roleCardBindings =
            roleCard?.let { bindingsFromCard(it) } ?: RoleCardBindings(null, null, null)
        val (resolvedChatModelConfigIdOverride, resolvedChatModelIndexOverride) =
            Pair(roleCardBindings.chatModelConfigId, roleCardBindings.chatModelIndex)
        val resolvedMemorySpaceIdOverride =
            roleCardBindings.memoryProfileId
        val chatContextSettings =
            resolveChatContextSettingsForRequest(resolvedChatModelConfigIdOverride)

        try {
            messageProcessingDelegate.regenerateAiMessageVariant(
                chatId = chatId,
                targetMessageTimestamp = targetMessage.timestamp,
                targetVariantIndex = targetMessage.variantCount,
                requestMessageContent = requestMessageContent,
                requestHistory = requestHistory,
                workspacePath = workspacePath,
                promptFunctionType = currentPromptFunctionType,
                roleCardId = roleCardId,
                currentRoleName = currentRoleName,
                enableThinking = apiConfigDelegate.enableThinkingMode.value,
                enableMemoryAutoUpdate = apiConfigDelegate.enableMemoryAutoUpdate.value,
                maxTokens =
                    (chatContextSettings.effectiveContextLength * 1024)
                        .toLong()
                        .coerceIn(0L, Int.MAX_VALUE.toLong())
                        .toInt(),
                tokenUsageThreshold = chatContextSettings.summaryTokenThreshold,
                chatModelConfigIdOverride = resolvedChatModelConfigIdOverride,
                chatModelIndexOverride = resolvedChatModelIndexOverride,
                memorySpaceIdOverride = resolvedMemorySpaceIdOverride,
                groupOrchestrationMode = groupOrchestrationMode,
                groupParticipantNamesText = groupParticipantNamesText,
                onVariantPreviewStarted = { previewMessage ->
                    chatHistoryDelegate.addMessageToChat(
                        previewMessage.copy(
                            content = "",
                            selectedVariantIndex = targetMessage.variantCount,
                            variantCount = targetMessage.variantCount + 1,
                            isVariantPreview = true,
                        ),
                        chatIdOverride = chatId,
                    )
                },
                onVariantReady = { variantMessage ->
                    chatHistoryDelegate.addMessageVariant(
                        timestamp = targetMessage.timestamp,
                        message = variantMessage,
                        chatIdOverride = chatId,
                        notifyDestructiveHooks = false,
                    )
                    runCatching {
                        refreshStableContextWindow(
                            chatId = chatId,
                            roleCardId = roleCardId,
                            groupOrchestrationMode = groupOrchestrationMode,
                            groupParticipantNamesText = groupParticipantNamesText,
                            chatModelConfigIdOverride = resolvedChatModelConfigIdOverride,
                            chatModelIndexOverride = resolvedChatModelIndexOverride,
                            memorySpaceIdOverride = resolvedMemorySpaceIdOverride
                        )
                    }.onFailure {
                        AppLogger.w(TAG, "单条重新生成后刷新上下文窗口失败", it)
                    }
                },
            )
        } catch (e: Exception) {
            if (chatHistoryDelegate.currentChatId.value == chatId) {
                runCatching {
                    chatHistoryDelegate.addMessageToChat(
                        targetMessage.copy(
                            contentStream = null,
                            isVariantPreview = true,
                        ),
                        chatIdOverride = chatId,
                    )
                }.onFailure {
                    AppLogger.w(TAG, "单条重新生成失败后恢复聊天显示失败", it)
                }
            }
            throw e
        }
    }

    /**
     * 内部发送消息的逻辑
     */
    private suspend fun sendMessageInternal(
        promptFunctionType: PromptFunctionType,
        isContinuation: Boolean = false,
        skipSummaryCheck: Boolean = false,
        isAutoContinuation: Boolean = false,
        roleCardIdOverride: String? = null,
        preferActiveRoleCard: Boolean = false,
        chatIdOverride: String? = null,
        messageTextOverride: String? = null,
        attachmentsOverride: List<com.ai.assistance.operit.data.model.AttachmentInfo>? = null,
        replyToMessageOverride: ChatMessage? = null,
        persistedGroupInput: ChatMessage? = null,
        frozenComposerSubmission: FrozenComposerSubmission? = null,
        proxySenderNameOverride: String? = null,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        memorySpaceIdOverride: String? = null,
        suppressUserMessageInHistory: Boolean = false,
        forceDisableSummary: Boolean = false,
        allowBackgroundSummary: Boolean = false,
        enableGroupOrchestration: Boolean = true,
        isGroupOrchestrationTurn: Boolean = false,
        groupParticipantNamesText: String? = null,
        turnOptions: ChatTurnOptions = ChatTurnOptions(),
        submissionDeferred: kotlinx.coroutines.CompletableDeferred<ChatTurnSubmissionResult>? = null,
        requestedChatId: String? = null,
    ) {
        // 如果不是自动续写，更新当前的 promptFunctionType
        if (!isAutoContinuation) {
            currentPromptFunctionType = promptFunctionType
        }
        val foregroundChatId = chatHistoryDelegate.currentChatId.value
        val effectiveChatIdOverride = frozenComposerSubmission?.chatId?.takeIf { it.isNotBlank() } ?: chatIdOverride
        val chatId = effectiveChatIdOverride ?: requestedChatId ?: foregroundChatId
        if (chatId == null) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_no_active_conversation))
            submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected("", "No active conversation"))
            return
        }
        val isBackgroundSend = chatId != foregroundChatId
        if (isBackgroundSend && effectiveChatIdOverride == null && requestedChatId != null) {
            // 隐式发送排队后窗口已切换，不能改投新窗口或读取其回复目标。
            submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, "Conversation changed before send"))
            uiStateDelegate.showToast(context.getString(R.string.chat_draft_changed_before_send))
            return
        }
        // CHAT-02：历史修复、群聊规划与压缩都可能挂起，在它们之前只读取一次。
        val input = freezeSendInput(
            chatId, isBackgroundSend, isAutoContinuation, frozenComposerSubmission,
            messageTextOverride, attachmentsOverride, replyToMessageOverride,
        ) {
            FrozenComposerSubmission(
                chatId = chatId,
                text = messageProcessingDelegate.draftTextForChat(chatId),
                attachments = attachmentDelegate.getAttachmentsForChat(chatId),
                replyToMessage = uiBridge.getReplyToMessage(),
            )
        }
        val shouldConsumeComposerDraftOnAccept = input.consumeComposerDraftOnAccept
        val effectiveMessageTextOverride = input.text
        val replyForSend = input.replyToMessage
        val frozenAttachmentsSnapshot = input.attachments
        if (messageProcessingDelegate.isChatLoading(chatId) ||
            (!isGroupOrchestrationTurn && isGroupOrchestrationActive(chatId)) ||
            compactionMutex.isLocked ||
            _isSendTriggeredSummarizing.value ||
            _isSummarizing.value
        ) {
            AppLogger.w(TAG, "发送消息已忽略：chat 正在处理上一回合, chatId=$chatId")
            submissionDeferred?.complete(
                ChatTurnSubmissionResult.Busy(chatId, messageProcessingDelegate.getActiveTurnId(chatId))
            )
            return
        }
        // 群组意图必须在引擎路由、修复历史及消费草稿之前确认。旧的定向入口仍按原规则发送。
        val admission = resolveGroupPersonaAdmission(
            eligible = turnOptions.persistTurn && enableGroupOrchestration &&
                !isContinuation && !isAutoContinuation && !skipSummaryCheck &&
                proxySenderNameOverride.isNullOrBlank() &&
                (frozenComposerSubmission != null ||
                    (messageTextOverride.isNullOrBlank() && effectiveChatIdOverride.isNullOrBlank())),
            promptFunctionType = promptFunctionType,
            roleCardIdOverride = roleCardIdOverride,
            activePrompt = activePromptManager::getActivePrompt,
            groupById = characterGroupCardManager::getCharacterGroupCard,
        )
        currentCoroutineContext().ensureActive()
        val persona: GroupPersonaAdmission.Accepted = when (admission) {
            is GroupPersonaAdmission.Accepted -> admission
            is GroupPersonaAdmission.Rejected -> {
                val reason = context.getString(
                    when (admission) {
                        GroupPersonaAdmission.Rejected.Empty -> R.string.group_member_empty_hint
                        GroupPersonaAdmission.Rejected.Unavailable -> R.string.no_available_character_groups_dropdown
                    }
                )
                submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, reason))
                uiStateDelegate.showErrorMessage(reason)
                return
            }
        }
        val localChoice = try {
            withContext(Dispatchers.IO) {
                com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context).localLinkStore.choice(chatId)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            val reason = context.getString(R.string.ex_bad_binding)
            uiStateDelegate.showToast(reason)
            submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, reason))
            return
        }
        val localIsExternal = localChoice?.engineId == com.kiyori.capability.engines.EngineId.CODEX.value ||
            localChoice?.engineId == com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS.value
        val localIsBuiltInPlan = localChoice?.engineId == com.kiyori.capability.engines.EngineId.KIYORI.value &&
            localChoice.fundingKind == "chatgpt_plan"
        if (((input.execution != null || input.entryOrigin == com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER) && localChoice != input.execution) ||
            ((localIsExternal || localIsBuiltInPlan) && input.resolvedExternalSelection == null && input.selectionStamp == null && localChoice?.registrationId == null)) {
            val reason = context.getString(R.string.chat_draft_changed_before_send)
            uiStateDelegate.showToast(reason)
            submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, reason))
            return
        }
        if (localChoice?.configId != null && localChoice.engineId == "kiyori" && !localIsBuiltInPlan && !isAutoContinuation &&
            chatModelConfigIdOverride.isNullOrBlank() && promptFunctionType == PromptFunctionType.CHAT) {
            val config = withContext(Dispatchers.IO) {
                ModelConfigManager(context).getModelConfig(localChoice.configId)
            }
            val models = config?.let { com.ai.assistance.operit.data.model.getModelList(it.modelName) }
            if (models == null || models.getOrNull(localChoice.modelIndex) != localChoice.modelId) {
                val reason = context.getString(R.string.ex_model_missing)
                uiStateDelegate.showToast(reason)
                submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, reason))
                return
            }
        }
        // An existing binding also guards background, queue and legacy callers. Never charge a
        // different provider when the local registration, runtime or foreground selection is missing.
        val binding = com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context).engineDao()
            .getBindingByChatId(chatId)
        var resolvedBuiltInPlanRoute: com.kiyori.capability.engines.ExecutionRoute.BuiltInPlan? = null
        val requiresRouteResolution = binding != null || input.resolvedExternalSelection != null ||
            input.selectionStamp != null || localIsBuiltInPlan
        if (requiresRouteResolution) {
            val routeOutcome = try {
                val originAllowed = input.entryOrigin == com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER ||
                    input.entryOrigin == com.kiyori.capability.engines.EntryOrigin.QUEUED_USER_CONFIRMED
                check(input.replyToMessage == null) { "ENGINE_REPLY_UNSUPPORTED" }
                check(!isBackgroundSend && persona !is GroupPersonaAdmission.ReadyGroup &&
                    !isGroupChatSession(chatId) && !isGroupOrchestrationTurn &&
                    !isAutoContinuation && !isContinuation && turnOptions.persistTurn &&
                    originAllowed &&
                    (input.text.isNotBlank() || input.attachments.isNotEmpty()))
                if (binding == null) {
                    check(input.selectionStamp == null && (input.resolvedExternalSelection != null || localIsBuiltInPlan) &&
                        chatHistoryDelegate.getRuntimeChatHistoryStrict(chatId).isEmpty())
                } else {
                    check(input.selectionStamp?.bindingId?.value == binding.bindingId &&
                        input.selectionStamp.revision == binding.revision)
                }
                val assembly = com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context)
                val route = withContext(Dispatchers.IO) { assembly.resolveConversationRoute(input) }
                check(chatHistoryDelegate.currentChatId.value == chatId)
                when (route) {
                    is com.kiyori.capability.engines.ExecutionRoute.BuiltInPlan -> {
                        // Native Kiyori + ChatGPT Plan stays on EnhancedAIService (never enters ExternalEngineTurnRunner).
                        resolvedBuiltInPlanRoute = route
                        null
                    }
                    is com.kiyori.capability.engines.ExecutionRoute.Hosted -> {
                        val plan = route.plan
                        plan.hostGrantId?.let { grantId ->
                            val workspace = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId }?.workspace
                            withContext(Dispatchers.IO) {
                                val grant = assembly.workspaceGrantStore.getValidGrant(grantId)
                                check(!workspace.isNullOrBlank() && java.io.File(workspace).canonicalFile == grant?.rootDirectory) {
                                    "WORKSPACE_EXPIRED"
                                }
                            }
                        }
                        messageProcessingDelegate.submitExternalEngineTurn(
                            chatId, plan, input.text.ifBlank { context.getString(R.string.ex_describe) },
                            assembly.externalTurnRunner, input.consumeComposerDraftOnAccept,
                        ).also { receipt ->
                            if (receipt is ChatTurnSubmissionResult.Accepted && input.consumeComposerDraftOnAccept &&
                                input.attachments.isNotEmpty() && attachmentDelegate.clearAttachmentsForChat(chatId, input.attachments) &&
                                chatHistoryDelegate.currentChatId.value == chatId) uiBridge.resetAttachmentPanelState()
                        }
                    }
                    is com.kiyori.capability.engines.ExecutionRoute.Existing -> null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val hint = when (failure.message) {
                    "ACCOUNT_MISSING", "GRANT_REQUIRED", "GRANT_REVOKED" -> R.string.ex_account
                    "HOST_NOT_INSTALLED", "HOST_INCOMPATIBLE", "HOST_UNTRUSTED", "HOST_SESSION_UNSUPPORTED" -> R.string.ex_engine_hint
                    "BINDING_STALE", "BINDING_CORRUPTED" -> R.string.ex_bad_binding
                    "CODEX_MANAGED_SIGN_IN_REQUIRED" -> R.string.codex_managed_login_required
                    "MODEL_UNAVAILABLE", "CODEX_MODEL_CHANGED" -> R.string.ex_model_missing
                    "USAGE_LIMIT" -> R.string.ex_limit
                    "WORKSPACE_EXPIRED" -> R.string.ex_expired
                    "TOOLS_UNSUPPORTED", "TOOL_DECLARATION_CHANGED" -> R.string.ex_tools_unsupported
                    "CONTEXT_UNSUPPORTED" -> if (input.attachments.isNotEmpty()) R.string.engine_attachment_unsupported else R.string.engine_blocked
                    "ENGINE_REPLY_UNSUPPORTED" -> R.string.engine_reply_unsupported
                    "IMAGE_UNSUPPORTED" -> R.string.ex_invalid_image
                    "IMAGE_LIMIT", "PROMPT_LIMIT" -> R.string.ex_size
                    "SEARCH_UNAVAILABLE" -> R.string.ex_no_search
                    "SUBMISSION_UNCERTAIN", "DSH_CANCEL_PENDING" -> R.string.ex_uncertain
                    else -> R.string.engine_blocked
                }
                val message = context.getString(hint)
                uiStateDelegate.showToast(message)
                ChatTurnSubmissionResult.Rejected(chatId, message)
            }
            if (routeOutcome != null) {
                submissionDeferred?.complete(routeOutcome)
                return
            }
        }
        try {
            repairAssistantReplayHistoryBeforeBoundary(
                chatId = chatId,
                boundary = "send",
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.e(TAG, "发送前修复中断工具历史失败", error)
            uiStateDelegate.showErrorMessage(
                context.getString(
                    R.string.message_send_failed,
                    error.message ?: error::class.java.simpleName,
                )
            )
            submissionDeferred?.complete(
                ChatTurnSubmissionResult.Rejected(chatId, error.message ?: error::class.java.simpleName)
            )
            return
        }
        if (!isAutoContinuation) {
            cancelPendingAutoContinuation(chatId, restoreIdleIfPendingState = false)
        }
        val activeCardId = when (persona) {
            is GroupPersonaAdmission.Single -> persona.activeCardId
            is GroupPersonaAdmission.ReadyGroup -> {
                val targetGroup = persona.group
                val orderedMembers = targetGroup.members
                val frozenGroupText = effectiveMessageTextOverride.trim()
                val frozenGroupAttachments = frozenAttachmentsSnapshot
                val frozenGroupReply = replyForSend
                if (frozenGroupText.isBlank() && frozenGroupAttachments.isEmpty()) {
                    AppLogger.d(TAG, "群组编排拒绝：输入为空且无附件, chatId=$chatId")
                    submissionDeferred?.complete(
                        ChatTurnSubmissionResult.Rejected(chatId, "Message and attachments are both empty")
                    )
                    return
                }
                val admitted = groupJobs.tryLaunch(coroutineScope, chatId, submissionDeferred) { owner ->
                    val frozenInput = FrozenGroupOrchestrationInput(
                        chatId = chatId,
                        owner = owner,
                        group = targetGroup,
                        orderedMembers = orderedMembers,
                        originalUserText = frozenGroupText,
                        submittedDraftText = effectiveMessageTextOverride,
                        attachments = frozenGroupAttachments,
                        replyToMessage = frozenGroupReply,
                        consumeComposerDraft = shouldConsumeComposerDraftOnAccept,
                        promptFunctionType = promptFunctionType,
                        turnOptions = turnOptions,
                    )
                    try {
                        orchestrateGroupConversation(
                            frozen = frozenInput,
                            submissionDeferred = submissionDeferred,
                        )
                    } catch (cancelled: CancellationException) {
                        groupJobs.release(chatId, owner)
                        messageProcessingDelegate.setInputProcessingStateForChat(
                            chatId,
                            InputProcessingState.Idle,
                        )
                        submissionDeferred?.complete(
                            ChatTurnSubmissionResult.Rejected(chatId, cancelled.message ?: "Cancelled")
                        )
                        throw cancelled
                    } catch (throwable: Exception) {
                        // GROUP-03：已由群聊编排接管，异常只终止当前编排并报告错误，严禁退回普通发送造成重复或误发下一稿。
                        groupJobs.release(chatId, owner)
                        AppLogger.e(TAG, "群组编排执行失败: chatId=$chatId", throwable)
                        val errorText = context.getString(
                            R.string.message_send_failed,
                            throwable.message ?: throwable::class.java.simpleName,
                        )
                        uiStateDelegate.showErrorMessage(errorText)
                        messageProcessingDelegate.setInputProcessingStateForChat(
                            chatId,
                            InputProcessingState.Error(errorText),
                        )
                        submissionDeferred?.complete(
                            ChatTurnSubmissionResult.Rejected(
                                chatId,
                                throwable.message ?: throwable::class.java.simpleName,
                            )
                        )
                    }
                }
                if (!admitted) {
                    submissionDeferred?.complete(
                        ChatTurnSubmissionResult.Busy(chatId, messageProcessingDelegate.getActiveTurnId(chatId))
                    )
                }
                return
            }
        }
        // 子对话可能刚创建，或重启后尚未在前台打开。直接读取目标元数据，避免使用尚未刷新的抽屉快照。
        val currentChat = if (isBackgroundSend && turnOptions.persistTurn) {
            chatHistoryDelegate.getChatHistorySnapshot(chatId)?.also {
                tokenStatsDelegate.restoreBackgroundStatisticsIfAbsent(it)
            }
        } else {
            chatHistoryDelegate.chatHistories.value.find { it.id == chatId }
        }
        val workspacePath = currentChat?.workspace
        val workspaceEnv = currentChat?.workspaceEnv

        if (!isBackgroundSend) {
            // 更新本地Web服务器的聊天ID
            uiBridge.updateWebServerForCurrentChat(chatId)
        }

        // 使用挂起前已冻结的附件快照，不再二次读取共享 UI 附件列表（CHAT-02）
        val currentAttachments = frozenAttachmentsSnapshot
        // 角色卡和群组地位相等，都可以为 null，优先使用 override，否则使用当前活跃的角色卡（可能为 null）
        // 手动发送必须与选择器一致；后台和定向消息仍由窗口绑定决定角色卡。
        val roleCardId =
            resolveRoleCardId(
                chatId = chatId,
                roleCardId = roleCardIdOverride,
                preferActiveRoleCard = preferActiveRoleCard,
                activeCardId = activeCardId,
            )
        val resolvedOverrides = try {
            if (promptFunctionType == PromptFunctionType.CHAT) {
                val roleCardBindings =
                    if (!isAutoContinuation &&
                        (chatModelConfigIdOverride.isNullOrBlank() || memorySpaceIdOverride.isNullOrBlank())
                    ) {
                        resolveRoleCardBindings(roleCardId)
                    } else {
                        null
                    }
                val (resolvedChatModelConfigIdOverride, resolvedChatModelIndexOverride) =
                    when {
                        !chatModelConfigIdOverride.isNullOrBlank() -> {
                            Pair(chatModelConfigIdOverride, (chatModelIndexOverride ?: 0).coerceAtLeast(0))
                        }
                        isAutoContinuation -> {
                            Pair(currentChatModelConfigIdOverride, currentChatModelIndexOverride)
                        }
                        roleCardBindings?.chatModelConfigId == null && localChoice?.configId != null &&
                            localChoice.engineId == "kiyori" && !isGroupChatSession(chatId) -> {
                            Pair(localChoice.configId, localChoice.modelIndex)
                        }
                        else -> {
                            Pair(roleCardBindings?.chatModelConfigId, roleCardBindings?.chatModelIndex)
                        }
                    }
                val resolvedMemorySpaceIdOverride =
                    when {
                        !memorySpaceIdOverride.isNullOrBlank() -> memorySpaceIdOverride
                        isAutoContinuation -> currentMemorySpaceIdOverride
                        else -> roleCardBindings?.memoryProfileId
                    }
                Triple(
                    resolvedChatModelConfigIdOverride,
                    resolvedChatModelIndexOverride,
                    resolvedMemorySpaceIdOverride
                )
            } else {
                Triple(null, null, null)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "解析角色卡对话模型绑定失败", e)
            uiStateDelegate.showErrorMessage(
                e.message ?: context.getString(R.string.role_card_chat_model_binding_parse_failed)
            )
            submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, "Role binding failed"))
            return
        }
        val resolvedChatModelConfigIdOverride = resolvedOverrides.first
        val resolvedChatModelIndexOverride = resolvedOverrides.second
        val resolvedMemorySpaceIdOverride = resolvedOverrides.third
        val chatContextSettings =
            resolveChatContextSettingsForRequest(resolvedChatModelConfigIdOverride)

        if (!isAutoContinuation) {
            currentChatModelConfigIdOverride = resolvedChatModelConfigIdOverride
            currentChatModelIndexOverride = resolvedChatModelIndexOverride
            currentMemorySpaceIdOverride = resolvedMemorySpaceIdOverride
        }

        // 当前请求使用的Token使用率阈值，默认使用配置值
        val tokenUsageThresholdForSend = chatContextSettings.summaryTokenThreshold
        val pendingInputTokens =
            estimatePendingInputTokens(effectiveMessageTextOverride, currentAttachments)
        val maxTokensForSend =
            (chatContextSettings.effectiveContextLength * 1024)
                .toLong()
                .coerceIn(0L, Int.MAX_VALUE.toLong())
                .toInt()

        val proxySenderName = proxySenderNameOverride?.takeIf { it.isNotBlank() }

        // 如果是proxy sender，视为关闭记忆自动更新
        val shouldEnableMemoryAutoUpdate = if (proxySenderName.isNullOrBlank()) {
            apiConfigDelegate.enableMemoryAutoUpdate.value
        } else {
            false
        }

        val dispatchMessage: () -> Unit = dispatch@{
            // 调用messageProcessingDelegate原子受理并获取本次提交专属回执，杜绝猜测全局流身份。
            val result = messageProcessingDelegate.submitUserMessage(
                attachments = currentAttachments,
                chatId = chatId,
                messageTextOverride = effectiveMessageTextOverride,
                consumeComposerDraft = shouldConsumeComposerDraftOnAccept,
                persistedGroupInput = persistedGroupInput,
                proxySenderNameOverride = proxySenderName,
                workspacePath = workspacePath,
                workspaceEnv = workspaceEnv,
                promptFunctionType = promptFunctionType,
                roleCardId = roleCardId,
                enableThinking = apiConfigDelegate.enableThinkingMode.value,
                enableMemoryAutoUpdate = shouldEnableMemoryAutoUpdate,
                maxTokens = maxTokensForSend,
                tokenUsageThreshold = tokenUsageThresholdForSend,
                replyToMessage = replyForSend,
                isAutoContinuation = isAutoContinuation,
                enableSummary = resolvedBuiltInPlanRoute == null &&
                    !forceDisableSummary &&
                    (!isBackgroundSend || allowBackgroundSummary) && chatContextSettings.enableSummary,
                chatModelConfigIdOverride = if (resolvedBuiltInPlanRoute != null) null else resolvedChatModelConfigIdOverride,
                chatModelIndexOverride = if (resolvedBuiltInPlanRoute != null) null else resolvedChatModelIndexOverride,
                memorySpaceIdOverride = resolvedMemorySpaceIdOverride,
                suppressUserMessageInHistory = suppressUserMessageInHistory,
                isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                groupParticipantNamesText = groupParticipantNamesText,
                turnOptions = turnOptions,
                frozenBuiltInPlanRoute = resolvedBuiltInPlanRoute,
            )
            submissionDeferred?.complete(result)

            // 只有在用户界面主动发送（含冻结草稿快照）且受理成功时才按 chatId 消费匹配的附件和回复目标
            if (result is ChatTurnSubmissionResult.Accepted &&
                shouldConsumeComposerDraftOnAccept &&
                !isContinuation
            ) {
                // 压缩等待期间新编辑的附件和回复引用属于下一次发送，只消费等于冻结版本的附件与回复。
                if (currentAttachments.isNotEmpty()) {
                    if (attachmentDelegate.clearAttachmentsForChat(chatId, currentAttachments) &&
                        chatHistoryDelegate.currentChatId.value == chatId
                    ) {
                        uiBridge.resetAttachmentPanelState()
                    }
                } else if (chatHistoryDelegate.currentChatId.value == chatId &&
                    attachmentDelegate.getAttachmentsForChat(chatId).isEmpty()
                ) {
                    uiBridge.resetAttachmentPanelState()
                }
                if (replyForSend != null &&
                    chatHistoryDelegate.currentChatId.value == chatId &&
                    uiBridge.getReplyToMessage() == replyForSend
                ) {
                    uiBridge.clearReplyToMessage()
                }
            }
        }

        // 如果不是续写，检查是否需要总结（CHAT-03：严格按目标 chatId 读取，绝不重读当前窗口的 _currentChatId）
        if (turnOptions.persistTurn && !forceDisableSummary &&
            !isBackgroundSend && !isContinuation && !skipSummaryCheck) {
            val currentMessages = try {
                chatHistoryDelegate.getRuntimeChatHistoryForCompaction(chatId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e(TAG, "自动摘要前读取目标对话历史失败: chatId=$chatId", error)
                uiStateDelegate.showErrorMessage(
                    context.getString(
                        R.string.message_send_failed,
                        error.message ?: error::class.java.simpleName,
                    )
                )
                submissionDeferred?.complete(
                    ChatTurnSubmissionResult.Rejected(chatId, error.message ?: error::class.java.simpleName)
                )
                return
            }
            val windowTokens = tokenStatsDelegate.getLastCurrentWindowSize(chatId)
            val currentTokens = (windowTokens + pendingInputTokens)
                .coerceAtMost(Int.MAX_VALUE.toLong())

            val isShouldGenerateSummary = AIMessageManager.shouldGenerateSummary(
                messages = currentMessages,
                currentTokens = currentTokens.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                maxTokens = maxTokensForSend,
                tokenUsageThreshold = tokenUsageThresholdForSend,
                enableSummary = chatContextSettings.enableSummary,
                enableSummaryByMessageCount = chatContextSettings.enableSummaryByMessageCount,
                summaryMessageCountThreshold = chatContextSettings.summaryMessageCountThreshold
            )

            if (isShouldGenerateSummary) {
                val compactionPlan =
                    createConversationCompactionPlan(
                        chatId = chatId,
                        messages = currentMessages,
                        chatModelConfigIdOverride = resolvedChatModelConfigIdOverride,
                        chatModelIndexOverride = resolvedChatModelIndexOverride,
                        roleCardIdOverride = roleCardId,
                        preserveLatestTurn = true,
                    )
                if (compactionPlan != null) {
                    val manualSend = shouldConsumeComposerDraftOnAccept &&
                        !isGroupOrchestrationTurn && proxySenderName == null
                    val skipFailedSummary = failedCompactionRetry.consume(
                        snapshot = compactionPlan.snapshot,
                        manualSend = manualSend,
                        currentTokens = if (windowTokens > 0) currentTokens else 0L,
                        maxTokens = maxTokensForSend,
                    )
                    if (skipFailedSummary) {
                        AppLogger.w(
                            TAG,
                            "Bypassing repeated failed auto-compaction once for chatId=$chatId " +
                                "(tokens=$currentTokens/$maxTokensForSend)"
                        )
                        dispatchMessage()
                        return
                    }

                    // 压缩生成不阻塞 UI；成功提交并重算窗口后才发送冻结的用户输入。
                    val started = launchAsyncSummaryForSend(
                        compactionPlan = compactionPlan,
                        manualSend = manualSend,
                        roleCardId = roleCardId,
                        chatModelConfigIdOverride = resolvedChatModelConfigIdOverride,
                        chatModelIndexOverride = resolvedChatModelIndexOverride,
                        memorySpaceIdOverride = resolvedMemorySpaceIdOverride,
                        maxTokens = maxTokensForSend,
                        tokenUsageThreshold = tokenUsageThresholdForSend,
                        onCompacted = dispatchMessage,
                        pendingInputTokens = pendingInputTokens,
                        onAborted = { reason ->
                            submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, reason))
                        },
                    )
                    if (!started) {
                        val busyMessage = context.getString(R.string.chat_summarizing_please_wait)
                        uiStateDelegate.showToast(busyMessage)
                        submissionDeferred?.complete(
                            ChatTurnSubmissionResult.Rejected(chatId, busyMessage)
                        )
                    }

                    return
                }
                val noSummaryMsg = context.getString(R.string.chat_summarize_failed_no_valid_summary)
                uiStateDelegate.showErrorMessage(noSummaryMsg)
                submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, noSummaryMsg))
                return
            }
        }

        dispatchMessage()
    }

    private data class FrozenGroupOrchestrationInput(
        val chatId: String,
        val owner: Job,
        val group: com.ai.assistance.operit.data.model.CharacterGroupCard,
        val orderedMembers: List<com.ai.assistance.operit.data.model.GroupMemberConfig>,
        val originalUserText: String,
        val submittedDraftText: String,
        val attachments: List<com.ai.assistance.operit.data.model.AttachmentInfo>,
        val replyToMessage: ChatMessage?,
        val consumeComposerDraft: Boolean,
        val promptFunctionType: PromptFunctionType,
        val turnOptions: ChatTurnOptions,
    )

    private suspend fun orchestrateGroupConversation(
        frozen: FrozenGroupOrchestrationInput,
        submissionDeferred: kotlinx.coroutines.CompletableDeferred<ChatTurnSubmissionResult>? = null,
    ) {
        val chatId = frozen.chatId
        val group = frozen.group
        val orderedMembers = frozen.orderedMembers
        val originalUserText = frozen.originalUserText
        val attachments = frozen.attachments
        val replyToMessage = frozen.replyToMessage
        val promptFunctionType = frozen.promptFunctionType
        val turnOptions = frozen.turnOptions

        currentCoroutineContext().ensureActive()
        if (!groupJobs.isCurrent(chatId, frozen.owner)) {
            throw CancellationException("Group orchestration superseded")
        }

        val existingBinding = chatHistoryDelegate.chatHistories.value
            .firstOrNull { it.id == chatId }
            ?.characterGroupId
        if (existingBinding != group.id) {
            chatHistoryDelegate.updateChatCharacterBinding(chatId, null, group.id)
        }

        messageProcessingDelegate.setInputProcessingStateForChat(
            chatId,
            InputProcessingState.Processing(context.getString(R.string.role_response_planner_planning))
        )

        val currentChat = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId }
        val workspacePath = currentChat?.workspace
        val workspaceEnv = currentChat?.workspaceEnv

        val isFirstMessage = !chatHistoryDelegate.hasUserMessage(chatId)
        val titleFallback = if (isFirstMessage) {
            fallbackConversationTitle(originalUserText, attachments).also { fallbackTitle ->
                chatHistoryDelegate.updateChatTitle(chatId, fallbackTitle)
            }
        } else {
            null
        }

        val finalUserMessageContent =
            messageProcessingDelegate.buildUserMessageContentForGroupOrchestration(
                messageText = originalUserText,
                attachments = attachments,
                workspacePath = workspacePath,
                workspaceEnv = workspaceEnv,
                replyToMessage = replyToMessage,
                chatId = chatId
            )
        val userMessage = ChatMessage(
            sender = "user",
            content = finalUserMessageContent,
            roleName = context.getString(R.string.message_role_user),
            displayMode =
                if (turnOptions.hideUserMessage) {
                    ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
                } else {
                    ChatMessageDisplayMode.NORMAL
                }
        )
        currentCoroutineContext().ensureActive()
        if (!groupJobs.isCurrent(chatId, frozen.owner)) {
            throw CancellationException("Group orchestration cancelled before persist")
        }

        chatHistoryDelegate.addMessageToChat(userMessage, chatId)

        // GROUP-02：消费已落库草稿只收敛在此处且严格按冻结版本比对，后续规划失败/静默/收尾均不再误清编辑器下一稿。
        if (frozen.consumeComposerDraft) {
            messageProcessingDelegate.consumeSubmittedDraft(chatId, frozen.submittedDraftText)
            val clearedAttachments = if (attachments.isNotEmpty()) {
                attachmentDelegate.clearAttachmentsForChat(chatId, attachments)
            } else {
                true
            }
            if (clearedAttachments && chatHistoryDelegate.currentChatId.value == chatId) {
                uiBridge.resetAttachmentPanelState()
            }
            if (replyToMessage != null &&
                chatHistoryDelegate.currentChatId.value == chatId &&
                uiBridge.getReplyToMessage() == replyToMessage
            ) {
                uiBridge.clearReplyToMessage()
            }
        }

        titleFallback?.let { fallbackTitle ->
            launchConversationTitleGeneration(
                chatId = chatId,
                userText = originalUserText,
                attachments = attachments,
                fallbackTitle = fallbackTitle
            )
        }

        val memberCardsById = orderedMembers
            .associate { member ->
                member.characterCardId to runCatching { characterCardManager.getCharacterCard(member.characterCardId) }.getOrNull()
            }
            .filterValues { it != null }
            .mapValues { it.value!! }
        val groupParticipantNamesText = buildGroupParticipantNamesText(
            members = orderedMembers,
            memberCardsById = memberCardsById
        )

        val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
        val plannerUserSummary = buildGroupPlannerUserSummary(
            userText = originalUserText,
            attachments = attachments,
            replyToMessage = replyToMessage,
            useEnglish = useEnglish,
        )

        val planResult = planResponseOrder(
            userText = plannerUserSummary,
            members = orderedMembers,
            memberCardsById = memberCardsById,
            useEnglish = useEnglish,
        )
        currentCoroutineContext().ensureActive()
        if (!groupJobs.isCurrent(chatId, frozen.owner)) {
            throw CancellationException("Group orchestration cancelled after planning")
        }

        val rounds = when (planResult) {
            is GroupPlanParseResult.Valid -> planResult.rounds
            GroupPlanParseResult.Silent -> {
                AppLogger.d(TAG, "回答规划本轮有意静默: chatId=$chatId")
                messageProcessingDelegate.setInputProcessingStateForChat(
                    chatId,
                    InputProcessingState.Completed
                )
                uiStateDelegate.showToast(
                    if (useEnglish) "Message saved. No member spoke in this round."
                    else "消息已保存，本轮无人发言"
                )
                submissionDeferred?.complete(
                    ChatTurnSubmissionResult.Rejected(chatId, "Group round silent by planner")
                )
                return
            }
            is GroupPlanParseResult.ExceededMaxRounds -> {
                val msg = if (useEnglish) {
                    "Planner exceeded maximum ${planResult.maxRounds} rounds (requested ${planResult.actualRounds}). Stopped before starting."
                } else {
                    "发言规划超出上限（最多 ${planResult.maxRounds} 轮，实际规划 ${planResult.actualRounds} 轮），已中止本轮。"
                }
                AppLogger.w(TAG, msg)
                uiStateDelegate.showErrorMessage(msg)
                messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Error(msg))
                submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, msg))
                return
            }
            is GroupPlanParseResult.Invalid -> {
                AppLogger.w(TAG, "回答规划无效或失败，终止本轮群组编排: ${planResult.reason}")
                val message = context.getString(R.string.role_response_planner_failed)
                uiStateDelegate.showErrorMessage(message)
                messageProcessingDelegate.setInputProcessingStateForChat(
                    chatId,
                    InputProcessingState.Error(message)
                )
                submissionDeferred?.complete(ChatTurnSubmissionResult.Rejected(chatId, message))
                return
            }
        }

        AppLogger.d(TAG, "回答规划完成: 共 ${rounds.size} 轮对话")

        // GROUP-04：每名成员走独立受理回执，彻底淘汰全局 turnCompleteCounter 轮询。
        var groupInputPending = true
        var completedMembers = 0
        var abortedByFailure = false

        outer@ for ((roundIndex, roundMembers) in rounds.withIndex()) {
            AppLogger.d(TAG, "开始执行第 ${roundIndex + 1} 轮，成员数: ${roundMembers.size}")
            for (plannedMember in roundMembers) {
                currentCoroutineContext().ensureActive()
                if (!groupJobs.isCurrent(chatId, frozen.owner)) {
                    throw CancellationException("Group orchestration cancelled between members")
                }
                if (!plannedMember.speak) continue

                val member = orderedMembers.firstOrNull { it.characterCardId == plannedMember.id } ?: continue
                val memberCard = runCatching { characterCardManager.getCharacterCard(member.characterCardId) }.getOrNull()
                    ?: continue
                val memberName = memberCard.name

                messageProcessingDelegate.setInputProcessingStateForChat(
                    chatId,
                    InputProcessingState.Processing(
                        context.getString(R.string.role_response_planner_member_replying, memberName)
                    )
                )

                val memberMessage = if (groupInputPending) originalUserText else ""
                val memberDeferred = CompletableDeferred<ChatTurnSubmissionResult>()

                sendMessageInternal(
                    promptFunctionType = promptFunctionType,
                    isContinuation = !groupInputPending,
                    skipSummaryCheck = true,
                    isAutoContinuation = false,
                    roleCardIdOverride = member.characterCardId,
                    chatIdOverride = chatId,
                    messageTextOverride = memberMessage,
                    persistedGroupInput = if (groupInputPending) userMessage else null,
                    proxySenderNameOverride = null,
                    chatModelConfigIdOverride = null,
                    chatModelIndexOverride = null,
                    suppressUserMessageInHistory = true,
                    forceDisableSummary = true,
                    enableGroupOrchestration = false,
                    isGroupOrchestrationTurn = true,
                    groupParticipantNamesText = groupParticipantNamesText,
                    turnOptions = turnOptions,
                    submissionDeferred = memberDeferred,
                )

                val admission = memberDeferred.await()
                if (admission !is ChatTurnSubmissionResult.Accepted) {
                    val reason = when (admission) {
                        is ChatTurnSubmissionResult.Busy -> "Member $memberName busy (turnId=${admission.activeTurnId})"
                        is ChatTurnSubmissionResult.Rejected -> admission.reason
                        else -> ""
                    }
                    AppLogger.w(TAG, "群聊成员未获受理，终止剩余轮次: member=$memberName, reason=$reason")
                    if (groupInputPending) {
                        submissionDeferred?.complete(admission)
                    }
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        chatId,
                        InputProcessingState.Error(reason.ifBlank { context.getString(R.string.role_response_planner_failed) })
                    )
                    abortedByFailure = true
                    break@outer
                }

                val receipt = admission.receipt
                if (groupInputPending) {
                    groupInputPending = false
                    submissionDeferred?.complete(admission)
                }

                val terminalState = try {
                    withTimeoutOrNull(GROUP_MEMBER_TURN_TIMEOUT_MS) {
                        receipt.terminalStateDeferred.await()
                    }
                } catch (cancelled: CancellationException) {
                    messageProcessingDelegate.cancelMessage(chatId, receipt.turnId)
                    throw cancelled
                }

                if (terminalState == null) {
                    AppLogger.w(TAG, "群聊成员响应超时，取消本成员回执并终止剩余轮次: member=$memberName, turnId=${receipt.turnId}")
                    messageProcessingDelegate.cancelMessage(chatId, receipt.turnId)
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        chatId,
                        InputProcessingState.Error(
                            if (useEnglish) "$memberName timed out." else "$memberName 响应超时，已停止后续发言。"
                        )
                    )
                    abortedByFailure = true
                    break@outer
                }

                if (terminalState is InputProcessingState.Error ||
                    !groupJobs.isCurrent(chatId, frozen.owner)
                ) {
                    AppLogger.w(TAG, "群聊成员以失败或取消结束，终止后续成员: member=$memberName, state=$terminalState")
                    abortedByFailure = true
                    break@outer
                }
                if (terminalState is InputProcessingState.Idle) {
                    // 取消或非正常完成回到 Idle，不再继续触发剩余成员发言
                    AppLogger.i(TAG, "群聊成员被停止，结束剩余成员编排: member=$memberName")
                    abortedByFailure = true
                    break@outer
                }

                completedMembers += 1
            }
        }

        if (groupInputPending && !abortedByFailure) {
            // GROUP-07：所有计划成员角色卡在执行前全部不可用，明确离开忙碌态并完成等待方。
            val unavailableMsg = if (useEnglish) {
                "No planned group member was available to answer."
            } else {
                "本轮计划的角色均不可用，无法发言。"
            }
            messageProcessingDelegate.setInputProcessingStateForChat(
                chatId,
                InputProcessingState.Error(unavailableMsg)
            )
            submissionDeferred?.complete(
                ChatTurnSubmissionResult.Rejected(chatId, unavailableMsg)
            )
            return
        }

        AppLogger.d(TAG, "群组编排结束: chatId=$chatId, completedMembers=$completedMembers, aborted=$abortedByFailure")
        if (!abortedByFailure && groupJobs.isCurrent(chatId, frozen.owner)) {
            maybeSummarizeAfterGroupRound(chatId, promptFunctionType)
        }
    }

    private suspend fun planResponseOrder(
        userText: String,
        members: List<com.ai.assistance.operit.data.model.GroupMemberConfig>,
        memberCardsById: Map<String, CharacterCard>,
        useEnglish: Boolean,
    ): GroupPlanParseResult {
        val service = getEnhancedAiService()
            ?: return GroupPlanParseResult.Invalid("AI service unavailable")
        val plannerService = try {
            service.getAIServiceForFunction(FunctionType.ROLE_RESPONSE_PLANNER)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            return GroupPlanParseResult.Invalid(e.message ?: "Planner service unavailable")
        }

        val modelParameters = try {
            plannerServiceManager.getModelParametersForFunction(FunctionType.ROLE_RESPONSE_PLANNER)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList<ModelParameter<*>>()
        }

        val memberLines = members.mapNotNull { member ->
            val card = memberCardsById[member.characterCardId] ?: return@mapNotNull null
            "- id: ${member.characterCardId}, name: ${card.name}"
        }.joinToString("\n")

        val prompt = FunctionalPrompts.buildGroupRoleResponsePlannerPrompt(
            memberLines = memberLines,
            userText = userText,
            useEnglish = useEnglish,
        )

        val contentBuilder = StringBuilder()
        try {
            val stream = plannerService.sendMessage(
                context = context,
                chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                modelParameters = modelParameters,
                enableThinking = plannerService.requiresThinking,
                stream = true,
                preserveThinkInHistory = false
            )
            stream.collect { chunk -> contentBuilder.append(chunk) }
        } catch (cancelled: CancellationException) {
            // GROUP-05：规划流被用户取消时单独向上传播，不伪装为模型规划失败。
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "回答规划模型调用失败: ${e.message}", e)
            return GroupPlanParseResult.Invalid(e.message ?: "Planner call failed")
        }

        val rawContent = ChatUtils.removeThinkingContent(contentBuilder.toString()).trim()
        return parseGroupPlannedRounds(
            rawContent = rawContent,
            memberIds = members.map { it.characterCardId }.toSet(),
            memberNamesById = memberCardsById.mapValues { it.value.name },
        )
    }

    private suspend fun buildGroupParticipantNamesText(
        members: List<com.ai.assistance.operit.data.model.GroupMemberConfig>,
        memberCardsById: Map<String, CharacterCard>
    ): String {
        val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
        val userName = displayPreferencesManager.globalUserName.first()?.trim().orEmpty()
        val formattedUserName = if (userName.isNotBlank()) {
            "$userName（用户）"
        } else {
            "用户（用户）"
        }
        val participantNames = members
            .sortedBy { it.orderIndex }
            .mapNotNull { member -> memberCardsById[member.characterCardId]?.name?.trim()?.takeIf { it.isNotBlank() } }
            .distinct() + formattedUserName
        return if (useEnglish) participantNames.joinToString(", ") else participantNames.joinToString("、")
    }

    private suspend fun buildBoundGroupParticipantNamesText(chatId: String): String? {
        val groupId = chatHistoryDelegate.chatHistories.value
            .firstOrNull { it.id == chatId }
            ?.characterGroupId
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val group = characterGroupCardManager.getCharacterGroupCard(groupId) ?: return null
        val memberCardsById = group.members
            .associate { member ->
                member.characterCardId to characterCardManager.getCharacterCard(member.characterCardId)
            }
        return buildGroupParticipantNamesText(
            members = group.members,
            memberCardsById = memberCardsById
        )
    }

    private fun extractEffectiveSpeechContent(content: String): String {
        val withoutThinking = ChatUtils.removeThinkingContent(content)
        val withoutStatus = ChatMarkupRegex.statusTag.replace(withoutThinking, " ")
        return ChatMarkupRegex.statusSelfClosingTag.replace(withoutStatus, " ").trim()
    }

    private fun shrinkForMemberPrompt(content: String, maxLength: Int = 220): String {
        val normalized = content.replace("\n", " ").trim()
        return if (normalized.length <= maxLength) normalized else normalized.take(maxLength) + "..."
    }

    private suspend fun awaitTurnComplete(
        chatId: String,
        targetCounter: Long,
        timeoutMs: Long = 180_000L
    ): Boolean {
        val start = System.currentTimeMillis()
        AppLogger.d(TAG, "等待回合完成: chatId=$chatId, targetCounter=$targetCounter, timeoutMs=$timeoutMs")
        val completed = withTimeoutOrNull(timeoutMs) {
            messageProcessingDelegate.turnCompleteCounterByChatId.first { counters ->
                (counters[chatId] ?: 0L) >= targetCounter
            }
            true
        } ?: false
        val elapsed = System.currentTimeMillis() - start
        AppLogger.d(
            TAG,
            "等待回合完成结果: chatId=$chatId, targetCounter=$targetCounter, completed=$completed, elapsedMs=$elapsed"
        )
        return completed
    }

    private fun isSamePendingAutoContinuation(
        chatId: String,
        request: PendingAutoContinuationRequest
    ): Boolean {
        return pendingAutoContinuationByChatId[chatId] === request
    }

    private fun restoreIdleIfCurrentlySummarizing(chatId: String) {
        val currentState = messageProcessingDelegate.inputProcessingStateByChatId.value[chatId]
        if (currentState is InputProcessingState.Summarizing) {
            messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
        }
    }

    private fun removePendingAutoContinuation(chatId: String): PendingAutoContinuationRequest? {
        return pendingAutoContinuationByChatId.remove(chatId)
    }

    private fun cancelPendingAutoContinuation(
        chatId: String,
        restoreIdleIfPendingState: Boolean
    ) {
        val removed = removePendingAutoContinuation(chatId) ?: return
        removed.waitJob?.cancel()
        messageProcessingDelegate.setSuppressIdleCompletedStateForChat(chatId, false)
        if (restoreIdleIfPendingState) {
            restoreIdleIfCurrentlySummarizing(chatId)
        }
        AppLogger.d(TAG, "已取消待派发的自动续聊: chatId=$chatId")
    }

    private fun queuePendingAutoContinuation(
        chatId: String,
        promptFunctionType: PromptFunctionType,
        chatModelConfigIdOverride: String?,
        chatModelIndexOverride: Int?,
        memorySpaceIdOverride: String?,
        roleCardIdOverride: String? = null,
        isGroupOrchestrationTurn: Boolean = false,
        groupParticipantNamesText: String? = null
    ) {
        cancelPendingAutoContinuation(chatId, restoreIdleIfPendingState = false)
        messageProcessingDelegate.setSuppressIdleCompletedStateForChat(chatId, true)
        val request =
            PendingAutoContinuationRequest(
                chatId = chatId,
                promptFunctionType = promptFunctionType,
                chatModelConfigIdOverride = chatModelConfigIdOverride,
                chatModelIndexOverride = chatModelIndexOverride,
                memorySpaceIdOverride = memorySpaceIdOverride,
                roleCardIdOverride = roleCardIdOverride,
                isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                groupParticipantNamesText = groupParticipantNamesText
            )
        pendingAutoContinuationByChatId[chatId] = request
        request.waitJob =
            coroutineScope.launch {
                try {
                    while (isSamePendingAutoContinuation(chatId, request)) {
                        if (!messageProcessingDelegate.isChatLoading(chatId)) {
                            break
                        }
                        val targetCounter = messageProcessingDelegate.getTurnCompleteCounter(chatId) + 1L
                        val completed = awaitTurnComplete(chatId, targetCounter)
                        if (!completed) {
                            AppLogger.w(TAG, "等待上一轮完成超时，取消自动续聊: chatId=$chatId")
                            if (isSamePendingAutoContinuation(chatId, request)) {
                                removePendingAutoContinuation(chatId)
                                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(chatId, false)
                                restoreIdleIfCurrentlySummarizing(chatId)
                            }
                            return@launch
                        }
                    }
                    if (!isSamePendingAutoContinuation(chatId, request)) {
                        return@launch
                    }
                    AppLogger.d(TAG, "上一轮已完成，开始派发自动续聊: chatId=$chatId")
                    sendMessageInternal(
                        promptFunctionType = request.promptFunctionType,
                        isContinuation = true,
                        isAutoContinuation = true,
                        roleCardIdOverride = request.roleCardIdOverride,
                        chatIdOverride = chatId,
                        chatModelConfigIdOverride = request.chatModelConfigIdOverride,
                        chatModelIndexOverride = request.chatModelIndexOverride,
                        memorySpaceIdOverride = request.memorySpaceIdOverride,
                        isGroupOrchestrationTurn = request.isGroupOrchestrationTurn,
                        groupParticipantNamesText = request.groupParticipantNamesText
                    )
                    val started = messageProcessingDelegate.isChatLoading(chatId)
                    if (isSamePendingAutoContinuation(chatId, request)) {
                        removePendingAutoContinuation(chatId)
                        messageProcessingDelegate.setSuppressIdleCompletedStateForChat(chatId, false)
                    }
                    if (!started) {
                        AppLogger.w(TAG, "自动续聊派发后未启动发送，恢复Idle: chatId=$chatId")
                        restoreIdleIfCurrentlySummarizing(chatId)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e(TAG, "派发自动续聊时出错: ${e.message}", e)
                    if (isSamePendingAutoContinuation(chatId, request)) {
                        removePendingAutoContinuation(chatId)
                        messageProcessingDelegate.setSuppressIdleCompletedStateForChat(chatId, false)
                        restoreIdleIfCurrentlySummarizing(chatId)
                    }
                }
            }
        AppLogger.d(TAG, "已排队自动续聊，等待当前回合完全结束: chatId=$chatId")
    }

    private suspend fun maybeSummarizeAfterGroupRound(
        chatId: String,
        promptFunctionType: PromptFunctionType
    ) {
        val chatContextSettings =
            resolveChatContextSettingsForRequest(currentChatModelConfigIdOverride)
        if (!chatContextSettings.enableSummary) return

        val currentMessages = chatHistoryDelegate.getRuntimeChatHistory(chatId)
        val currentTokens = tokenStatsDelegate.getLastCurrentWindowSize(chatId)
        val maxTokens =
            (chatContextSettings.effectiveContextLength * 1024)
                .toLong()
                .coerceIn(0L, Int.MAX_VALUE.toLong())
                .toInt()
        val shouldSummarize = AIMessageManager.shouldGenerateSummary(
            messages = currentMessages,
            currentTokens = currentTokens.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            maxTokens = maxTokens,
            tokenUsageThreshold = chatContextSettings.summaryTokenThreshold,
            enableSummary = chatContextSettings.enableSummary,
            enableSummaryByMessageCount = chatContextSettings.enableSummaryByMessageCount,
            summaryMessageCountThreshold = chatContextSettings.summaryMessageCountThreshold
        )
        if (shouldSummarize) {
            // 群组编排后的总结，标记为群聊模式
            summarizeHistory(
                autoContinue = false,
                promptFunctionType = promptFunctionType,
                chatIdOverride = chatId,
                chatModelConfigIdOverride = currentChatModelConfigIdOverride,
                chatModelIndexOverride = currentChatModelIndexOverride,
                isGroupChat = true
            )
        }
    }

    private data class RoleCardBindings(
        val chatModelConfigId: String?,
        val chatModelIndex: Int?,
        val memoryProfileId: String?,
    )

    /** 同一角色卡一次读取同时解析对话模型与记忆空间绑定，避免两次 runBlocking/两次 Flow 首值。 */
    private suspend fun resolveRoleCardBindings(roleCardId: String): RoleCardBindings {
        val roleCard = characterCardManager.getCharacterCardFlow(roleCardId).first()
        return bindingsFromCard(roleCard)
    }

    private fun bindingsFromCard(roleCard: CharacterCard): RoleCardBindings {
        val bindingMode = CharacterCardChatModelBindingMode.normalize(roleCard.chatModelBindingMode)
        val chatModelConfigId = if (
            bindingMode == CharacterCardChatModelBindingMode.FIXED_CONFIG &&
            !roleCard.chatModelConfigId.isNullOrBlank()
        ) {
            roleCard.chatModelConfigId
        } else {
            null
        }
        val chatModelIndex =
            chatModelConfigId?.let { roleCard.chatModelIndex.coerceAtLeast(0) }
        val memoryBindingMode =
            CharacterCardMemoryProfileBindingMode.normalize(roleCard.memoryProfileBindingMode)
        val memoryProfileId = if (
            memoryBindingMode == CharacterCardMemoryProfileBindingMode.FIXED_PROFILE &&
            !roleCard.memoryProfileId.isNullOrBlank()
        ) {
            roleCard.memoryProfileId
        } else {
            null
        }
        return RoleCardBindings(chatModelConfigId, chatModelIndex, memoryProfileId)
    }

    private suspend fun resolveRoleCardChatModelOverrides(roleCardId: String): Pair<String?, Int?> {
        val bindings = resolveRoleCardBindings(roleCardId)
        return Pair(bindings.chatModelConfigId, bindings.chatModelIndex)
    }

    private suspend fun resolveRoleCardMemoryProfileOverride(roleCardId: String): String? {
        return resolveRoleCardBindings(roleCardId).memoryProfileId
    }

    private suspend fun resolveChatContextSettingsForRequest(
        chatModelConfigIdOverride: String?
    ): ChatContextSettings {
        return apiConfigDelegate.resolveChatContextSettings(chatModelConfigIdOverride)
    }

    /**
     * 手动更新记忆
     */
    data class ManualActionDispatchResult(
        val status: String,
        val chatId: String?,
        val message: String,
    )

    fun manuallyUpdateMemory() {
        val result = manuallyUpdateMemoryForChat(chatHistoryDelegate.currentChatId.value)
        if (result.status == "busy") {
            uiStateDelegate.showToast(context.getString(R.string.chat_summarizing_memory))
        }
    }

    /** BRIDGE-02：按调用方显式固定的 chatId 受理手动记忆更新，明确返回 accepted/busy/no_chat 状态。 */
    fun manuallyUpdateMemoryForChat(targetChatId: String?): ManualActionDispatchResult {
        val normalizedChatId = targetChatId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ManualActionDispatchResult(
                status = "no_chat",
                chatId = null,
                message = context.getString(R.string.chat_history_empty_no_update),
            )
        if (_isUpdatingMemory.value) {
            return ManualActionDispatchResult(
                status = "busy",
                chatId = normalizedChatId,
                message = context.getString(R.string.chat_summarizing_memory),
            )
        }
        coroutineScope.launch {
            val runtimeHistory = chatHistoryDelegate.getRuntimeChatHistory(normalizedChatId)
            saveMessagesToMemory(
                sourceMessages = runtimeHistory,
                currentChatId = normalizedChatId,
                emptyToastMessage = context.getString(R.string.chat_history_empty_no_update)
            )
        }
        return ManualActionDispatchResult(
            status = "accepted",
            chatId = normalizedChatId,
            message = "Memory update started",
        )
    }

    fun enqueueSelectedMessagesForMemoryAutoSave(
        selectedMessages: List<ChatMessage>,
        targetChatId: String? = null,
    ) {
        // 先在触发点冻结目标 chatId 与合规候选消息，防止协程调度期间切聊天跨空间误写。
        val frozenChatId = targetChatId ?: chatHistoryDelegate.currentChatId.value
        val userMessages =
            selectedMessages
                .asSequence()
                .filter { it.sender == "user" }
                .filter { it.content.isNotBlank() }
                .filter { it.contentStream == null }
                .filter {
                    it.displayMode !=
                        com.ai.assistance.operit.data.model.ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
                }
                .sortedBy { it.timestamp }
                .toList()

        coroutineScope.launch {
            if (frozenChatId.isNullOrBlank()) {
                uiStateDelegate.showToast(context.getString(R.string.chat_history_empty_no_update))
                return@launch
            }
            if (userMessages.isEmpty()) {
                uiStateDelegate.showToast(
                    context.getString(R.string.chat_selected_messages_no_user_for_memory)
                )
                return@launch
            }

            try {
                val roleCardId =
                    resolveWindowEstimateRoleCardId(
                        chatId = frozenChatId,
                        roleCardId = null
                    )
                val profileId =
                    roleCardId?.let { resolveRoleCardMemoryProfileOverride(it) }
                        ?: preferencesManager.activeMemorySpaceIdFlow.first()
                MemoryAutoSaveCandidateRepository(context, profileId)
                    .enqueueSelectedUserMessages(
                        chatId = frozenChatId,
                        triggerMessageTimestamps = userMessages.map { it.timestamp }
                    )
                uiStateDelegate.showToast(
                    context.getString(
                        R.string.chat_selected_messages_added_to_memory_queue,
                        userMessages.size
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "选中消息加入自动记忆队列失败", e)
                uiStateDelegate.showToast(
                    context.getString(
                        R.string.chat_selected_messages_add_to_memory_queue_failed,
                        e.message ?: ""
                    )
                )
            }
        }
    }

    private suspend fun saveMessagesToMemory(
        sourceMessages: List<ChatMessage>,
        currentChatId: String?,
        emptyToastMessage: String,
        lastContentOverride: String? = null
    ) {
        val enhancedAiService = getEnhancedAiService()
        if (enhancedAiService == null) {
            uiStateDelegate.showToast(context.getString(R.string.chat_ai_service_unavailable_memory))
            return
        }
        if (sourceMessages.isEmpty()) {
            uiStateDelegate.showToast(emptyToastMessage)
            return
        }

        _isUpdatingMemory.value = true
        uiStateDelegate.showToast(context.getString(R.string.chat_summarizing_memory))

        try {
            val history = sourceMessages.map { it.sender to it.content }
            val lastMessageContent =
                lastContentOverride?.takeIf { it.isNotBlank() }
                    ?: sourceMessages.lastOrNull()?.content
                    ?: ""
            val roleCardId =
                resolveWindowEstimateRoleCardId(
                    chatId = currentChatId,
                    roleCardId = null
                )
            val memorySpaceIdOverride =
                roleCardId?.let { resolveRoleCardMemoryProfileOverride(it) }

            enhancedAiService.saveConversationToMemoryAsync(
                conversationHistory = history,
                lastContent = lastMessageContent,
                memorySpaceIdOverride = memorySpaceIdOverride,
                onSuccess = {
                    uiStateDelegate.showToast(context.getString(R.string.chat_memory_manually_updated))
                    _isUpdatingMemory.value = false
                },
                onError = { e ->
                    AppLogger.e(TAG, "手动更新记忆失败", e)
                    uiStateDelegate.showToast(
                        context.getString(
                            R.string.chat_manual_update_memory_failed,
                            e.message ?: ""
                        )
                    )
                    _isUpdatingMemory.value = false
                }
            )
        } catch (e: CancellationException) {
            _isUpdatingMemory.value = false
            throw e
        } catch (e: Exception) {
            _isUpdatingMemory.value = false
            AppLogger.e(TAG, "手动更新记忆失败", e)
            uiStateDelegate.showToast(
                context.getString(
                    R.string.chat_manual_update_memory_failed,
                    e.message ?: ""
                )
            )
        }
    }

    /**
     * 手动触发对话总结
     */
    fun manuallySummarizeConversation() {
        val result = manuallySummarizeConversationForChat(chatHistoryDelegate.currentChatId.value)
        if (result.status == "busy") {
            uiStateDelegate.showToast(context.getString(R.string.chat_summarizing_please_wait))
        }
    }

    /** BRIDGE-02：按调用方显式固定的 chatId 受理手动对话总结，明确返回 accepted/busy/no_chat 状态。 */
    fun manuallySummarizeConversationForChat(targetChatId: String?): ManualActionDispatchResult {
        val normalizedChatId = targetChatId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ManualActionDispatchResult(
                status = "no_chat",
                chatId = null,
                message = context.getString(R.string.chat_history_empty_no_update),
            )
        if (_isSummarizing.value || compactionMutex.isLocked) {
            return ManualActionDispatchResult(
                status = "busy",
                chatId = normalizedChatId,
                message = context.getString(R.string.chat_summarizing_please_wait),
            )
        }
        coroutineScope.launch {
            val success =
                summarizeHistory(
                    autoContinue = false,
                    chatIdOverride = normalizedChatId,
                    isGroupChat = isGroupChatSession(normalizedChatId)
                )
            if (success) {
                uiStateDelegate.showToast(context.getString(R.string.chat_conversation_summary_generated))
            }
        }
        return ManualActionDispatchResult(
            status = "accepted",
            chatId = normalizedChatId,
            message = "Conversation summary started",
        )
    }

    private suspend fun repairAssistantReplayHistoryBeforeBoundary(
        chatId: String,
        boundary: String,
    ) =
        chatHistoryDelegate.repairAssistantReplayHistory(chatId).also { report ->
            if (report.repairedMessageCount > 0) {
                AppLogger.w(
                    TAG,
                    "进入 $boundary 边界前已修复或规范化工具历史: chatId=$chatId, " +
                        "messages=${report.repairedMessageCount}, " +
                        "removedChars=${report.removedCharacterCount}, " +
                        "reorderedTransactions=${report.reorderedTransactionCount}",
                )
            }
        }

    suspend fun summarizeConversationSlice(
        chatId: String,
        boundaryMessage: ChatMessage,
        isGroupChat: Boolean,
    ): Boolean {
        require(boundaryMessage.sender == "user" || boundaryMessage.sender == "ai") {
            "Summary insertion boundary must be a user or AI message"
        }
        messageProcessingDelegate.awaitChatTurnIdleForHistoryBoundary(chatId)
        if (!compactionMutex.tryLock()) {
            AppLogger.d(TAG, "已有压缩任务进行中，忽略切片总结请求: chatId=$chatId")
            return false
        }
        try {
            repairAssistantReplayHistoryBeforeBoundary(
                chatId = chatId,
                boundary = "slice_compaction",
            )
            val beforeTimestampExclusive =
                boundaryMessage.timestamp.takeIf { boundaryMessage.sender == "user" }
            val upToTimestampInclusive =
                boundaryMessage.timestamp.takeIf { boundaryMessage.sender == "ai" }
            val sourceMessages =
                chatHistoryDelegate.loadMessagesForCompactionInsertion(
                    chatId = chatId,
                    beforeTimestampExclusive = beforeTimestampExclusive,
                    upToTimestampInclusive = upToTimestampInclusive,
                )
            val routeRoleCardId = resolveWindowEstimateRoleCardId(chatId, null)
            val compactionPlan =
                createConversationCompactionPlan(
                    chatId = chatId,
                    messages = sourceMessages,
                    chatModelConfigIdOverride = currentChatModelConfigIdOverride,
                    chatModelIndexOverride = currentChatModelIndexOverride,
                    roleCardIdOverride = routeRoleCardId,
                    afterAnchorTimestampOverride = beforeTimestampExclusive,
                ) ?: return false
            val service = getEnhancedAiService() ?: return false
            chatHistoryDelegate.recordConversationCompactionRequested(compactionPlan.snapshot)
            val generatedSummary =
                AIMessageManager.summarizeMemoryWithUsage(
                    enhancedAiService = service,
                    messages = compactionPlan.sourceMessages,
                    autoContinue = false,
                    isGroupChat = isGroupChat,
                    summaryCustomRules = readSummaryCustomRules(compactionPlan.snapshot.routeIdentity.configId),
                ) ?: return false
            chatHistoryDelegate.recordConversationCompactionGenerated(
                snapshot = compactionPlan.snapshot,
                summaryMessage = generatedSummary.message,
                usage = generatedSummary.usage,
                pruningReport = generatedSummary.pruningReport,
            )
            val currentRouteIdentity =
                resolveConversationCompactionRouteIdentity(
                    chatId = chatId,
                    roleCardId = routeRoleCardId,
                    chatModelConfigIdOverride = currentChatModelConfigIdOverride,
                    chatModelIndexOverride = currentChatModelIndexOverride,
                )
            val commitResult =
                chatHistoryDelegate.commitConversationCompaction(
                    snapshot = compactionPlan.snapshot,
                    summaryMessage = generatedSummary.message,
                    usage = generatedSummary.usage,
                    pruningReport = generatedSummary.pruningReport,
                    currentRouteIdentity = currentRouteIdentity,
                )
            if (commitResult.decision !is ConversationCompactionCommitDecision.Allow) {
                AppLogger.w(
                    TAG,
                    "Manual compaction commit rejected: chatId=$chatId, " +
                        "decision=${commitResult.decision}",
                )
                return false
            }
            refreshStableContextWindow(chatId = chatId)
            return true
        } finally {
            compactionMutex.unlock()
        }
    }

    /**
     * 处理Token超限的情况，触发一次历史总结并继续。
     */
    fun handleTokenLimitExceeded(
        chatId: String?,
        roleCardId: String?,
        isGroupOrchestrationTurn: Boolean,
        groupParticipantNamesText: String?
    ) {
        AppLogger.d(TAG, "接收到Token超限信号，开始执行总结并继续...")
        summaryJob = coroutineScope.launch {
            summarizeHistory(
                autoContinue = true,
                chatIdOverride = chatId,
                roleCardIdOverride = roleCardId,
                isGroupChat = isGroupChatSession(chatId),
                isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                groupParticipantNamesText = groupParticipantNamesText
            )
            summaryJob = null
        }
    }

    private suspend fun cancelSummaryStreamingInternal() {
        runCatching {
            getEnhancedAiService()
                ?.getAIServiceForFunction(FunctionType.SUMMARY)
                ?.cancelStreaming()
        }.onFailure { throwable ->
            AppLogger.w(TAG, "取消 SUMMARY 流失败: ${throwable.message}")
        }
        ToolProgressBus.clear()
    }

    /**
     * 取消正在进行的总结操作
     */
    private suspend fun cancelSummaryInternal(targetChatId: String? = null) {
        val currentChatId = targetChatId ?: chatHistoryDelegate.currentChatId.value
        val shouldCancelSummary =
            _isSummarizing.value &&
                (targetChatId == null || _summarizingChatId.value == targetChatId)
        val shouldCancelAsyncSummary =
            _isSendTriggeredSummarizing.value &&
                (targetChatId == null || _sendTriggeredSummarizingChatId.value == targetChatId)
        val shouldCancelPendingAutoContinuation =
            if (targetChatId != null) {
                pendingAutoContinuationByChatId.containsKey(targetChatId)
            } else {
                currentChatId != null && pendingAutoContinuationByChatId.containsKey(currentChatId)
            }
        val shouldCancelCurrentSummarizingUi =
            currentChatId != null &&
                messageProcessingDelegate.inputProcessingStateByChatId.value[currentChatId] is InputProcessingState.Summarizing

        if (!shouldCancelSummary &&
            !shouldCancelAsyncSummary &&
            !shouldCancelPendingAutoContinuation &&
            !shouldCancelCurrentSummarizingUi
        ) {
            if (targetChatId == null) {
                // 兜住尚未被协调层标记，但底层 SUMMARY 请求仍在执行的场景。
                cancelSummaryStreamingInternal()
            }
            return
        }

        AppLogger.d(TAG, "取消正在进行的总结操作: chatId=$targetChatId")

        val affectedChatIds = linkedSetOf<String>()
        val jobsToCancel = linkedSetOf<Job>()

        if (shouldCancelSummary) {
            _summarizingChatId.value?.let { affectedChatIds.add(it) }
            summaryJob?.let { jobsToCancel.add(it) }
            summaryJob = null
            _isSummarizing.value = false
            _summarizingChatId.value = null
        }

        if (shouldCancelAsyncSummary) {
            _sendTriggeredSummarizingChatId.value?.let { affectedChatIds.add(it) }
            sendTriggeredSummaryJob?.let { jobsToCancel.add(it) }
            sendTriggeredSummaryJob = null
            _isSendTriggeredSummarizing.value = false
            _sendTriggeredSummarizingChatId.value = null
        }

        if (shouldCancelPendingAutoContinuation) {
            val pendingChatId = targetChatId ?: currentChatId
            if (!pendingChatId.isNullOrBlank()) {
                affectedChatIds.add(pendingChatId)
                pendingAutoContinuationByChatId[pendingChatId]?.waitJob?.let { jobsToCancel.add(it) }
                removePendingAutoContinuation(pendingChatId)
            }
        }

        if (shouldCancelCurrentSummarizingUi) {
            affectedChatIds.add(currentChatId)
        }

        // 先真正取消 SUMMARY 模型请求，再取消协程/清理 UI，避免进度继续推进。
        cancelSummaryStreamingInternal()

        jobsToCancel.forEach { job -> job.cancel() }
        jobsToCancel.forEach { job ->
            try {
                job.join()
            } catch (_: CancellationException) {
            }
        }

        messageProcessingDelegate.refreshGlobalLoadingState()
        affectedChatIds.forEach { chatId ->
            messageProcessingDelegate.setPendingAsyncSummaryUiForChat(chatId, false)
            messageProcessingDelegate.setSuppressIdleCompletedStateForChat(chatId, false)
            messageProcessingDelegate.setInputProcessingStateForChat(
                chatId,
                InputProcessingState.Idle
            )
        }
    }

    fun cancelSummary() {
        coroutineScope.launch {
            cancelSummaryInternal()
        }
    }

    fun cancelSummaryForChat(chatId: String) {
        coroutineScope.launch {
            cancelSummaryInternal(chatId)
        }
    }

    suspend fun cancelSummaryForDestructiveMutation(chatId: String) {
        cancelSummaryInternal(chatId)
    }

    private fun launchAsyncSummaryForSend(
        compactionPlan: ConversationCompactionPlan,
        manualSend: Boolean,
        roleCardId: String?,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        memorySpaceIdOverride: String? = null,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onCompacted: () -> Unit,
        pendingInputTokens: Int,
        onAborted: ((String) -> Unit)? = null,
    ): Boolean {
        if (!compactionMutex.tryLock()) {
            return false
        }
        val originalChatId = compactionPlan.snapshot.chatId

        // 延迟启动保证 Job 先归属再执行。启动前取消不会进入 finally，完成回调和协程体共用一次清理。
        val released = java.util.concurrent.atomic.AtomicBoolean(false)
        fun releaseSummary() {
            if (!released.compareAndSet(false, true)) return
            try {
                _isSendTriggeredSummarizing.value = false

                if (_sendTriggeredSummarizingChatId.value == originalChatId) {
                    _sendTriggeredSummarizingChatId.value = null
                }

                messageProcessingDelegate.setPendingAsyncSummaryUiForChat(originalChatId, false)
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(originalChatId, false)

                // 如果当前处于 Summarizing 状态（例如主界面在回复完成后锁定了总结状态），
                // 当异步总结结束时，主动恢复到 Idle
                val currentState =
                    messageProcessingDelegate.inputProcessingStateByChatId.value[originalChatId]
                if (currentState is InputProcessingState.Summarizing) {
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        originalChatId,
                        InputProcessingState.Idle
                    )
                }
            } finally {
                sendTriggeredSummaryJob = null
                compactionMutex.unlock()
            }
        }

        val asyncSummaryJob = try {
            coroutineScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val service = getEnhancedAiService() ?: error(context.getString(R.string.chat_ai_service_unavailable_summarize))
                    chatHistoryDelegate.recordConversationCompactionRequested(
                        compactionPlan.snapshot
                    )

                    // 检查是否是群聊
                    val currentChat = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == originalChatId }
                    val isGroupChat = currentChat?.characterGroupId != null

                    val summaryCustomRules = readSummaryCustomRules(compactionPlan.snapshot.routeIdentity.configId)
                    // 规则读取、审计、过期提交和窗口重算失败都不能授权下次跳过压缩。
                    val generatedSummary = try {
                        AIMessageManager.summarizeMemoryWithUsage(
                            enhancedAiService = service,
                            messages = compactionPlan.sourceMessages,
                            autoContinue = false,
                            isGroupChat = isGroupChat,
                            summaryCustomRules = summaryCustomRules,
                            providerRequestContext = com.kiyori.runtime.api.chat.llmprovider.ProviderRequestContext.create(
                                originalChatId, compactionPlan.snapshot.rangeEndTimestamp, 0,
                            ),
                        ) ?: error(context.getString(R.string.chat_summarize_failed_no_valid_summary))
                    } catch (failure: Exception) {
                        if (manualSend && failure !is CancellationException) {
                            failedCompactionRetry.record(compactionPlan.snapshot)
                        }
                        throw failure
                    }
                    chatHistoryDelegate.recordConversationCompactionGenerated(
                        snapshot = compactionPlan.snapshot,
                        summaryMessage = generatedSummary.message,
                        usage = generatedSummary.usage,
                        pruningReport = generatedSummary.pruningReport,
                    )
                    val currentRouteIdentity =
                        resolveConversationCompactionRouteIdentity(
                            chatId = originalChatId,
                            roleCardId = roleCardId,
                            chatModelConfigIdOverride = chatModelConfigIdOverride,
                            chatModelIndexOverride = chatModelIndexOverride,
                        )
                    val commitResult =
                        chatHistoryDelegate.commitConversationCompaction(
                            snapshot = compactionPlan.snapshot,
                            summaryMessage = generatedSummary.message,
                            usage = generatedSummary.usage,
                            pruningReport = generatedSummary.pruningReport,
                            currentRouteIdentity = currentRouteIdentity,
                        )
                    if (commitResult.decision !is ConversationCompactionCommitDecision.Allow) {
                        AppLogger.w(
                            TAG,
                            "Async compaction commit rejected: chatId=$originalChatId, " +
                                "decision=${commitResult.decision}",
                        )
                        error(context.getString(R.string.chat_summarize_failed_no_valid_summary))
                    }

                    val compactedWindow = refreshStableContextWindow(
                        chatId = originalChatId,
                        roleCardId = roleCardId,
                        chatModelConfigIdOverride = chatModelConfigIdOverride,
                        chatModelIndexOverride = chatModelIndexOverride,
                        memorySpaceIdOverride = memorySpaceIdOverride
                    ) ?: error("压缩后无法重新计算上下文窗口。")
                    require(compactedWindow.toDouble() + pendingInputTokens < maxTokens * tokenUsageThreshold) {
                        "压缩后的上下文仍达到自动压缩阈值，请提高预算或调整总结规则。"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Async summary during send failed: ${e.message}", e)
                    val failureMessage = context.getString(R.string.chat_summarize_generation_failed, e.message ?: "")
                    onAborted?.invoke(failureMessage)
                    // 失败属于启动总结的聊天；切换聊天后不能污染新页面，也不能在 finally 清成 Idle。
                    if (messageProcessingDelegate.inputProcessingStateByChatId.value[originalChatId] is InputProcessingState.Summarizing) {
                        messageProcessingDelegate.setInputProcessingStateForChat(originalChatId, InputProcessingState.Error(failureMessage))
                    }
                    if (chatHistoryDelegate.currentChatId.value == originalChatId) {
                        uiStateDelegate.showErrorMessage(failureMessage)
                    }
                    return@launch
                } finally {
                    releaseSummary()
                }
                // 压缩锁已释放，才能提交冻结的消息。取消或回调异常也要结束等待中的受理请求。
                try {
                    coroutineContext.ensureActive()
                    onCompacted()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AppLogger.e(TAG, "压缩后发送失败", failure)
                    val reason = context.getString(R.string.message_send_failed, failure.message.orEmpty())
                    onAborted?.invoke(reason)
                    if (chatHistoryDelegate.currentChatId.value == originalChatId) uiStateDelegate.showErrorMessage(reason)
                }
            }
        } catch (failure: Throwable) {
            releaseSummary()
            throw failure
        }

        sendTriggeredSummaryJob = asyncSummaryJob
        try {
            // 标记：有一次发送触发的异步总结正在进行
            _isSendTriggeredSummarizing.value = true
            _sendTriggeredSummarizingChatId.value = originalChatId
            messageProcessingDelegate.setPendingAsyncSummaryUiForChat(originalChatId, true)
            messageProcessingDelegate.setSuppressIdleCompletedStateForChat(originalChatId, true)
            messageProcessingDelegate.setInputProcessingStateForChat(
                originalChatId,
                InputProcessingState.Summarizing(context.getString(R.string.chat_compressing_history))
            )

        } catch (failure: Throwable) {
            asyncSummaryJob.cancel()
            releaseSummary()
            throw failure
        }
        asyncSummaryJob.invokeOnCompletion { cause ->
            releaseSummary()
            if (cause != null) onAborted?.invoke(
                if (cause is CancellationException) "Summary compaction cancelled" else "Summary submission failed"
            )
        }
        asyncSummaryJob.start()
        return true
    }

    private suspend fun createConversationCompactionPlan(
        chatId: String,
        messages: List<ChatMessage>,
        chatModelConfigIdOverride: String?,
        chatModelIndexOverride: Int?,
        roleCardIdOverride: String? = null,
        afterAnchorTimestampOverride: Long? = null,
        preserveLatestTurn: Boolean = false,
    ): ConversationCompactionPlan? {
        val routeIdentity =
            resolveConversationCompactionRouteIdentity(
                chatId = chatId,
                roleCardId = roleCardIdOverride,
                chatModelConfigIdOverride = chatModelConfigIdOverride,
                chatModelIndexOverride = chatModelIndexOverride,
            )
        return when (
            val result =
                ConversationCompactionContract.plan(
                    chatId = chatId,
                    messages = messages,
                    routeIdentity = routeIdentity,
                    afterAnchorTimestampOverride = afterAnchorTimestampOverride,
                    preserveLatestTurn = preserveLatestTurn,
                )
        ) {
            is ConversationCompactionPlanResult.Ready -> result.plan
            is ConversationCompactionPlanResult.Rejected -> {
                AppLogger.w(
                    TAG,
                    "Conversation compaction plan rejected: chatId=$chatId, " +
                        "reason=${result.reason}, detail=${result.detail}",
                )
                null
            }
        }
    }

    private suspend fun resolveConversationCompactionRouteIdentity(
        chatId: String?,
        roleCardId: String?,
        chatModelConfigIdOverride: String?,
        chatModelIndexOverride: Int?,
    ): ConversationCompactionRouteIdentity {
        val effectiveRoleCardId =
            roleCardId
                ?: resolveBoundRoleCardId(chatId)
        val roleCardOverrides =
            effectiveRoleCardId?.let { resolveRoleCardChatModelOverrides(it) }
                ?: (null to null)
        val effectiveConfigIdOverride =
            roleCardOverrides.first ?: chatModelConfigIdOverride
        val effectiveModelIndexOverride =
            roleCardOverrides.second ?: chatModelIndexOverride
        return apiConfigDelegate.resolveConversationCompactionRouteIdentity(
            configIdOverride = effectiveConfigIdOverride,
            modelIndexOverride = effectiveModelIndexOverride,
        )
    }

    /**
     * 执行历史总结并自动继续对话的核心逻辑
     */
    private suspend fun summarizeHistory(
        autoContinue: Boolean = true,
        promptFunctionType: PromptFunctionType? = null,
        chatIdOverride: String? = null,
        chatModelConfigIdOverride: String? = null,
        chatModelIndexOverride: Int? = null,
        memorySpaceIdOverride: String? = null,
        roleCardIdOverride: String? = null,
        isGroupChat: Boolean = false,
        isGroupOrchestrationTurn: Boolean = false,
        groupParticipantNamesText: String? = null
    ): Boolean {
        val currentChatId = chatIdOverride ?: chatHistoryDelegate.currentChatId.value
        if (!compactionMutex.tryLock()) {
            AppLogger.d(TAG, "已在压缩中，忽略本次总结请求")
            return false
        }
        var effectiveChatModelConfigIdOverride =
            chatModelConfigIdOverride ?: currentChatModelConfigIdOverride
        var effectiveChatModelIndexOverride =
            chatModelIndexOverride ?: currentChatModelIndexOverride
        var effectiveMemorySpaceIdOverride =
            memorySpaceIdOverride ?: currentMemorySpaceIdOverride
        var summarySuccess = false
        try {
            _isSummarizing.value = true
            _summarizingChatId.value = currentChatId
            if (currentChatId != null) {
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, true)
                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Summarizing(context.getString(R.string.chat_compressing_history))
                )
            }
            effectiveMemorySpaceIdOverride =
                effectiveMemorySpaceIdOverride
                    ?: roleCardIdOverride?.let { resolveRoleCardMemoryProfileOverride(it) }
            val effectiveIsGroupChat = isGroupChat || isGroupChatSession(currentChatId)
            val effectiveRouteRoleCardId =
                resolveWindowEstimateRoleCardId(currentChatId, roleCardIdOverride)
            val service = getEnhancedAiService()
            if (service == null) {
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_ai_service_unavailable_summarize))
                return false
            }

            if (currentChatId == null) {
                AppLogger.w(TAG, "没有活动聊天，无法生成总结")
                return false
            }
            // Token 超限总结可能与当前回合收尾并发。必须等安全终态落盘后再修复和取快照，
            // 否则仍在运行的正常工具事务会被误判成中断残留。
            messageProcessingDelegate.awaitChatTurnIdleForHistoryBoundary(currentChatId)
            repairAssistantReplayHistoryBeforeBoundary(
                chatId = currentChatId,
                boundary = "compaction",
            )
            val currentMessages =
                chatHistoryDelegate.getRuntimeChatHistoryForCompaction(currentChatId)
            if (currentMessages.isEmpty()) {
                AppLogger.d(TAG, "历史记录为空，无需总结")
                return false
            }

            val compactionPlan =
                createConversationCompactionPlan(
                    chatId = currentChatId,
                    messages = currentMessages,
                    chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                    chatModelIndexOverride = effectiveChatModelIndexOverride,
                    roleCardIdOverride = effectiveRouteRoleCardId,
                ) ?: run {
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_summarize_failed_no_valid_summary)
                    )
                    return false
                }
            chatHistoryDelegate.recordConversationCompactionRequested(
                compactionPlan.snapshot
            )
            val summaryCustomRules = readSummaryCustomRules(compactionPlan.snapshot.routeIdentity.configId)
            val generatedSummary =
                AIMessageManager.summarizeMemoryWithUsage(
                    enhancedAiService = service,
                    messages = compactionPlan.sourceMessages,
                    autoContinue = autoContinue,
                    isGroupChat = effectiveIsGroupChat,
                    summaryCustomRules = summaryCustomRules,
                    providerRequestContext = com.kiyori.runtime.api.chat.llmprovider.ProviderRequestContext.create(
                        currentChatId, compactionPlan.snapshot.rangeEndTimestamp, 0,
                    ),
                )
            if (generatedSummary != null) {
                chatHistoryDelegate.recordConversationCompactionGenerated(
                    snapshot = compactionPlan.snapshot,
                    summaryMessage = generatedSummary.message,
                    usage = generatedSummary.usage,
                    pruningReport = generatedSummary.pruningReport,
                )
                val currentRouteIdentity =
                    resolveConversationCompactionRouteIdentity(
                        chatId = currentChatId,
                        roleCardId = effectiveRouteRoleCardId,
                        chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                        chatModelIndexOverride = effectiveChatModelIndexOverride,
                    )
                val commitResult =
                    chatHistoryDelegate.commitConversationCompaction(
                        snapshot = compactionPlan.snapshot,
                        summaryMessage = generatedSummary.message,
                        usage = generatedSummary.usage,
                        pruningReport = generatedSummary.pruningReport,
                        currentRouteIdentity = currentRouteIdentity,
                    )
                if (commitResult.decision !is ConversationCompactionCommitDecision.Allow) {
                    AppLogger.w(
                        TAG,
                        "Conversation compaction commit rejected: chatId=$currentChatId, " +
                            "decision=${commitResult.decision}",
                    )
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_summarize_failed_no_valid_summary)
                    )
                    return false
                }

                refreshStableContextWindow(
                    chatId = currentChatId,
                    roleCardId = roleCardIdOverride,
                    groupOrchestrationMode = isGroupOrchestrationTurn,
                    groupParticipantNamesText = groupParticipantNamesText,
                    chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                    chatModelIndexOverride = effectiveChatModelIndexOverride,
                    memorySpaceIdOverride = effectiveMemorySpaceIdOverride
                )
                summarySuccess = true
            } else {
                AppLogger.w(TAG, "总结失败或无需总结")
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_summarize_failed_no_valid_summary))
            }
        } catch (e: CancellationException) {
            // 总结被取消，这是正常流程
            AppLogger.d(TAG, "总结操作被取消")
            throw e // 重新抛出取消异常，让协程正确取消
        } catch (e: Exception) {
            AppLogger.e(TAG, "生成总结时出错: ${e.message}", e)
            uiStateDelegate.showErrorMessage(
                context.getString(
                    R.string.chat_summarize_generation_failed,
                    e.message ?: ""
                )
            )
        } finally {
            _isSummarizing.value = false
            if (_summarizingChatId.value == currentChatId) {
                _summarizingChatId.value = null
            }
            // 先释放压缩互斥，再派发自动续聊；续聊是新一轮发送而不是压缩的一部分。
            compactionMutex.unlock()
            val wasSummarizing =
                currentChatId != null &&
                    messageProcessingDelegate.inputProcessingStateByChatId.value[currentChatId] is InputProcessingState.Summarizing

            // 刷新聚合加载状态；这里只更新派生值，不会直接解除当前 chat 的加载锁
            messageProcessingDelegate.refreshGlobalLoadingState()

            if (summarySuccess) {
                if (autoContinue) {
                    if (currentChatId != null) {
                        val continuationPromptType = promptFunctionType ?: currentPromptFunctionType
                        if (messageProcessingDelegate.isChatLoading(currentChatId)) {
                            AppLogger.d(TAG, "总结成功，但上一轮仍在处理中，转为排队自动续聊...")
                            queuePendingAutoContinuation(
                                chatId = currentChatId,
                                promptFunctionType = continuationPromptType,
                                chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                                chatModelIndexOverride = effectiveChatModelIndexOverride,
                                memorySpaceIdOverride = effectiveMemorySpaceIdOverride,
                                roleCardIdOverride = roleCardIdOverride,
                                isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                                groupParticipantNamesText = groupParticipantNamesText
                            )
                        } else {
                            messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, false)
                            AppLogger.d(TAG, "总结成功，自动继续对话...")
                            sendMessageInternal(
                                promptFunctionType = continuationPromptType,
                                isContinuation = true,
                                isAutoContinuation = true,
                                roleCardIdOverride = roleCardIdOverride,
                                chatIdOverride = currentChatId,
                                chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                                chatModelIndexOverride = effectiveChatModelIndexOverride,
                                memorySpaceIdOverride = effectiveMemorySpaceIdOverride,
                                isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                                groupParticipantNamesText = groupParticipantNamesText
                            )
                            if (!messageProcessingDelegate.isChatLoading(currentChatId)) {
                                AppLogger.w(TAG, "自动续聊未能启动，恢复Idle: chatId=$currentChatId")
                                restoreIdleIfCurrentlySummarizing(currentChatId)
                            }
                        }
                    }
                } else if (wasSummarizing) {
                    // 总结成功且不自动续写时，主动恢复到Idle
                    messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, false)
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            } else if (wasSummarizing) {
                // 总结未成功时也恢复到Idle，避免卡在Summarizing状态
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, false)
                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } else if (currentChatId != null) {
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, false)
            }
        }
        return summarySuccess
    }

    fun setUiBridge(uiBridge: ChatServiceUiBridge) {
        this.uiBridge = uiBridge
    }

    /** 从当前聊天绑定的模型配置中读取自定义总结规则 */
    suspend fun readSummaryCustomRules(configIdOverride: String? = null): String? {
        return try {
            val functionalConfigManager = FunctionalConfigManager(context)
            val modelConfigManager = ModelConfigManager(context)
            functionalConfigManager.initializeIfNeeded()
            modelConfigManager.initializeIfNeeded()
            val functionMappings = functionalConfigManager.functionConfigMappingWithIndexFlow.first()
            val chatMapping = functionMappings[FunctionType.CHAT] ?: FunctionConfigMapping()
            val configId = configIdOverride?.takeIf { it.isNotBlank() } ?: chatMapping.configId
            if (configId.isNotBlank()) {
                val config = modelConfigManager.getModelConfigFlow(configId).first()
                config.summaryCustomRules.takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "读取自定义总结规则失败", e)
            // 规则读取失败必须进入压缩失败链，不能静默丢掉用户约束。
            throw e
        }
    }
}
