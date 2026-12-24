package com.kiyori.runtime.extensions.plugins.planmode

import com.kiyori.design.theme.KiyoriUiShapes
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.data.agent.ChatPlanSnapshot
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.GOAL_DETAILS_LIMIT
import com.kiyori.data.agent.GOAL_TITLE_LIMIT
import com.kiyori.data.agent.MAX_TASKS_PER_CHAT
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.data.agent.TASK_TITLE_LIMIT
import com.kiyori.data.agent.safeTakeChars
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.platform.util.stream.Stream
import com.kiyori.runtime.api.chat.ChatRuntimeHolder
import com.kiyori.runtime.api.chat.ChatRuntimeSlot
import com.kiyori.runtime.chat.hooks.PromptHookContext
import com.kiyori.runtime.chat.hooks.PromptHookMutation
import com.kiyori.runtime.chat.hooks.PromptHookRegistry
import com.kiyori.runtime.chat.hooks.SystemPromptComposeHook
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import com.kiyori.ui.common.markdown.LocalXmlRenderHostContext
import com.kiyori.ui.common.markdown.LocalXmlRenderInstanceKey
import com.kiyori.ui.common.markdown.XmlRenderHostContext
import com.kiyori.ui.common.markdown.XmlRenderPlugin
import com.kiyori.ui.common.markdown.XmlRenderPluginRegistry
import com.kiyori.ui.common.markdown.XmlRenderResult
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 原生计划模式（先规划再执行 / Plan First）插件：
 * - 唯一状态所有者为 Room `chats.planModeEnabled` 与 `ConversationWorkspaceRepository`；
 * - 工具执行安全始终由标准工具权限系统逐项把关（不再设置静默只读黑名单）；
 * - 卡片身份严格绑定 [XmlRenderHostContext]（runtimeSlot + chatId + messageId + messageRevision + cardKey），
 *   绝不二次查询全局“当前对话”，防止跨会话错投或内容同文串态；
 * - 计划落库（Saved）与回合受理（Accepted / Busy / Rejected / Unknown）严格分离，
 *   通过 `ChatServiceCore.submitUserMessage` 获取真实受理回执。
 */
object NativePlanModePlugin : OperitPlugin {
    override val id: String = "builtin.native.plan_mode"

    const val TOGGLE_ID = "plan_mode"
    const val PLANASK_TAG = "planask"
    const val PLANTODO_TAG = "plantodo"

    private const val TAG = "NativePlanMode"
    private const val MAX_TRACKED_CHATS = 64
    private const val MAX_CARDS_PER_CHAT = 48

    private val installed = AtomicBoolean(false)
    private val stateCache = ConcurrentHashMap<String, Boolean>()
    private val toggleGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val chatToggleMutexes = ConcurrentHashMap<String, Mutex>()
    private val prefetchInFlight = ConcurrentHashMap.newKeySet<String>()
    private val cardBucketsLock = Any()
    private val chatCardBuckets = object : LinkedHashMap<String, ChatPlanCardBucket>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatPlanCardBucket>?): Boolean {
            return size > MAX_TRACKED_CHATS
        }
    }
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var stateChangedListener: (() -> Unit)? = null

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun setOnStateChangedListener(listener: (() -> Unit)?) {
        stateChangedListener = listener
    }

    private fun notifyStateChanged() {
        stateChangedListener?.invoke()
    }

    override fun register() {
        if (!installed.compareAndSet(false, true)) return
        PromptHookRegistry.registerSystemPromptComposeHook(planModeSystemPromptHook)
        XmlRenderPluginRegistry.register(planModeXmlRenderPlugin)
    }

    fun updateCachedState(chatId: String, enabled: Boolean) {
        if (chatId.isBlank()) return
        stateCache[chatId] = enabled
        notifyStateChanged()
    }

    fun clearCachedState(chatId: String) {
        if (chatId.isBlank()) return
        stateCache.remove(chatId)
        toggleGenerations.remove(chatId)
        chatToggleMutexes.remove(chatId)
        synchronized(cardBucketsLock) {
            chatCardBuckets.remove(chatId)
        }
        notifyStateChanged()
    }

    internal fun clearAllCardStateForTest() {
        synchronized(cardBucketsLock) {
            chatCardBuckets.clear()
        }
    }

    internal fun trackedChatBucketCount(): Int = synchronized(cardBucketsLock) { chatCardBuckets.size }

    fun getCachedPlanModeEnabled(chatId: String?): Boolean? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        return stateCache[cid]
    }

    fun prefetchPlanModeEnabledAsync(context: Context?, chatId: String?) {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return
        if (stateCache.containsKey(cid)) return
        val resolvedContext = context?.applicationContext ?: appContext ?: return
        if (!prefetchInFlight.add(cid)) return
        pluginScope.launch {
            try {
                val enabled = ConversationWorkspaceRepository(AppDatabase.getDatabase(resolvedContext))
                    .isPlanModeEnabled(cid)
                stateCache.putIfAbsent(cid, enabled)
                notifyStateChanged()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.w(TAG, "Failed to prefetch plan mode for $cid: ${error.message}")
            } finally {
                prefetchInFlight.remove(cid)
            }
        }
    }

    fun togglePlanModeAsync(context: Context, chatId: String) {
        attachContext(context)
        val current = stateCache[chatId] ?: return
        val next = !current
        val generation = toggleGenerations.computeIfAbsent(chatId) { AtomicLong(0L) }.incrementAndGet()
        stateCache[chatId] = next
        notifyStateChanged()
        val appCtx = context.applicationContext
        pluginScope.launch {
            val mutex = chatToggleMutexes.computeIfAbsent(chatId) { Mutex() }
            mutex.withLock {
                val repo = ConversationWorkspaceRepository(AppDatabase.getDatabase(appCtx))
                val ok = try {
                    repo.setPlanModeEnabled(chatId, next)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    KiyoriLogger.e(TAG, "Failed to persist plan mode toggle", error)
                    false
                }
                val isLatest = toggleGenerations[chatId]?.get() == generation
                if (ok) {
                    // 默认新对话偏好与当前对话落库解耦，偏好失败不回滚已提交的 Room 状态。
                    runCatching {
                        com.ai.assistance.operit.data.preferences.ApiPreferences
                            .getInstance(appCtx)
                            .saveLastPlanModeEnabled(next)
                    }.onFailure { prefError ->
                        KiyoriLogger.w(TAG, "Saved plan mode to Room but failed to update default preference: ${prefError.message}")
                    }
                    if (isLatest && stateCache[chatId] != next) {
                        stateCache[chatId] = next
                        notifyStateChanged()
                    }
                } else if (isLatest) {
                    val persisted = runCatching { repo.isPlanModeEnabled(chatId) }.getOrNull()
                    if (persisted != null) stateCache[chatId] = persisted else stateCache[chatId] = current
                    notifyStateChanged()
                }
            }
        }
    }

    fun isPlanModeEnabledSync(context: Context?, chatId: String?): Boolean {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return false
        stateCache[cid]?.let { return it }
        val resolvedContext = context?.applicationContext ?: appContext ?: return false
        return try {
            val enabled = runBlocking(Dispatchers.IO) {
                ConversationWorkspaceRepository(AppDatabase.getDatabase(resolvedContext))
                    .isPlanModeEnabled(cid)
            }
            stateCache[cid] = enabled
            enabled
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            KiyoriLogger.e(TAG, "Failed to read plan mode for $cid", error)
            false
        }
    }

    suspend fun setPlanModeEnabled(context: Context, chatId: String, enabled: Boolean): Boolean {
        attachContext(context)
        val appCtx = context.applicationContext
        val generation = toggleGenerations.computeIfAbsent(chatId) { AtomicLong(0L) }.incrementAndGet()
        val mutex = chatToggleMutexes.computeIfAbsent(chatId) { Mutex() }
        return mutex.withLock {
            val repo = ConversationWorkspaceRepository(AppDatabase.getDatabase(appCtx))
            val ok = repo.setPlanModeEnabled(chatId, enabled)
            val isLatest = toggleGenerations[chatId]?.get() == generation
            if (ok) {
                if (isLatest) {
                    stateCache[chatId] = enabled
                    notifyStateChanged()
                }
                runCatching {
                    com.ai.assistance.operit.data.preferences.ApiPreferences
                        .getInstance(appCtx)
                        .saveLastPlanModeEnabled(enabled)
                }.onFailure { prefError ->
                    KiyoriLogger.w(TAG, "Saved plan mode to Room but failed to update default preference: ${prefError.message}")
                }
            } else if (isLatest) {
                val persisted = runCatching { repo.isPlanModeEnabled(chatId) }.getOrNull()
                if (persisted != null) stateCache[chatId] = persisted else stateCache.remove(chatId)
                notifyStateChanged()
            }
            ok
        }
    }

    private fun isEnglishUi(context: Context?): Boolean {
        val locale = context?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        return locale.language.lowercase(Locale.ROOT).startsWith("en")
    }

    private fun usesChatPrompt(context: PromptHookContext): Boolean {
        val promptFn = context.promptFunctionType
        if (!promptFn.isNullOrBlank()) return promptFn == "CHAT"
        val fn = context.functionType
        return fn.isNullOrBlank() || fn == "CHAT"
    }

    private val planModeSystemPromptHook = object : SystemPromptComposeHook {
        override val id: String = "native.plan_mode.system_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            if (context.stage != "after_compose_system_prompt" || !usesChatPrompt(context)) return null
            val chatId = context.chatId?.takeIf { it.isNotBlank() } ?: return null
            if (!isPlanModeEnabledSync(appContext, chatId)) return null
            val useEnglish = context.useEnglish ?: isEnglishUi(appContext)
            val base = context.systemPrompt.orEmpty().trim()
            val extra = buildPlanningModePrompt(useEnglish)
            val merged = if (base.isEmpty()) extra else "$base\n\n$extra"
            return PromptHookMutation(systemPrompt = merged)
        }
    }

    private val planModeXmlRenderPlugin = object : XmlRenderPlugin {
        override val id: String = "native.plan_mode.xml_render"

        override fun supports(tagName: String): Boolean {
            val normalized = tagName.trim().lowercase(Locale.ROOT)
            return normalized == PLANASK_TAG || normalized == PLANTODO_TAG
        }

        override suspend fun resolve(
            context: Context,
            xmlContent: String,
            tagName: String,
            textColor: Color,
            xmlStream: Stream<String>?,
        ): XmlRenderResult? {
            attachContext(context)
            val normalized = tagName.trim().lowercase(Locale.ROOT)
            return when (normalized) {
                PLANASK_TAG -> {
                    val parsed = parsePlanAskXml(xmlContent)
                    if (!parsed.hasWrapper) null
                    else XmlRenderResult.ComposableRender { modifier, _, _ ->
                        NativePlanAskCard(parsed = parsed, modifier = modifier)
                    }
                }
                PLANTODO_TAG -> {
                    val parsed = parsePlanTodoXml(xmlContent)
                    if (!parsed.hasWrapper) null
                    else XmlRenderResult.ComposableRender { modifier, _, _ ->
                        NativePlanTodoCard(parsed = parsed, modifier = modifier)
                    }
                }
                else -> null
            }
        }
    }

    internal fun buildPlanningModePrompt(useEnglish: Boolean): String = if (useEnglish) {
        """
        PLAN MODE IS ACTIVE (Structured Plan-First Execution):
        - Follow a clean Plan → Execute → Verify workflow using the conversation's Goal and Tasks:
          1. Goal: the single clear outcome for this conversation (1 per conversation).
          2. Tasks: an ordered checklist of concrete steps (`pending`, `in_progress`, `done`, `blocked`, `skipped`) owned by this conversation and shown live in the top progress capsule & Workbench.
        - Standard tool permissions still govern every action (Plan Mode does not silently lock write tools; if the user asks for read-only analysis or plan review first, honor that constraint).
        - When the user's intent is clear (the common case):
          - Inspect any needed context first, then call `manage_conversation_plan` to set the Goal and ordered Tasks, and IMMEDIATELY proceed step by step without waiting for an approval card.
          - Update each step with `manage_conversation_plan` (`mode="update_status"`) as you move (`in_progress` → `done`) and mark the Goal `completed` when finished.
        - ONLY when 1 to 3 critical branching decisions would materially change architecture, data, or behavior, ask concisely using a single `<planask>...</planask>` block (no duplicate plain-text copy):
          `<planask><title>Title</title><description>Context</description><question id="q1"><title>Question</title><option id="a">Option A</option><option id="b">Option B</option></question></planask>`
          (at most 3 `<question>` items, each single-choice with at least 2 `<option>` items and unique IDs).
        - ONLY when the user explicitly asks to review a plan before execution (or a high-impact destructive change requires sign-off), output a single `<plantodo>...</plantodo>` block containing clean Markdown (`# Goal title` + numbered or bulleted execution steps; no nested XML tags and no duplicate plain-text copy). Once accepted, proceed directly through the synced Tasks.
        """.trimIndent()
    } else {
        """
        当前处于「先规划再执行」模式：
        - 请围绕本对话的「目标（Goal）」与「任务清单（Tasks）」按「调研 → 规划 → 执行 → 验证」节奏推进：
          1. 目标（Goal）：本对话要达成的唯一核心成果（每对话至多 1 个）；
          2. 任务（Tasks）：围绕目标拆解的有序可执行步骤（`pending` / `in_progress` / `done` / `blocked` / `skipped`），会实时呈现在聊天顶部的进度胶囊与工作台。
        - 工具执行仍由标准权限体系逐项把关；若用户明确要求「先出方案给我看」或「只读分析不改动」，必须优先遵守用户要求。
        - 需求清晰且未要求先审阅时，先调研必要上下文，直接调用 `manage_conversation_plan` 写入目标与有序任务并按步推进，同步更新每一步状态，全部完成后将目标标为 `completed`。
        - 仅在存在 1 至 3 个会实质改变方案方向、数据结构或用户行为的关键歧义时，才输出一个 `<planask>...</planask>` 单选澄清卡片（不要再用普通文本重复提问）：
          `<planask><title>标题</title><description>说明</description><question id="q1"><title>问题一</title><option id="a">选项A</option><option id="b">选项B</option></question></planask>`
          （最多 3 题，每题至少 2 个 `<option>` 且各题、各选项 `id` 唯一）。
        - 仅当用户明确要求「先出方案给我看/确认后再改」或涉及高风险大范围变更需要预先审阅时，再输出 `<plantodo>...</plantodo>` 计划卡片（首行 `# 目标标题` + 清晰编号或列表步骤；内部不嵌套其他 XML，外部不重复贴正文）；用户采纳后会自动同步到工作台目标与任务清单。
        """.trimIndent()
    }

    /**
     * 严格按来源槽位与目标 chatId 提交消息并等待真实受理回执（PLAN-01 / PLAN-02）。
     * 绝不回退查询“当前活跃对话”，避免切页或双窗口导致跨会话错投。
     */
    internal suspend fun submitMessageToBoundChat(
        context: Context,
        hostContext: XmlRenderHostContext,
        messageText: String,
    ): PlanDispatchOutcome {
        val chatId = hostContext.chatId.takeIf { it.isNotBlank() }
            ?: return PlanDispatchOutcome.Rejected("Missing target conversation.")
        if (hostContext.readOnly) {
            return PlanDispatchOutcome.Rejected("Read-only preview cannot dispatch messages.")
        }
        val slot = parseRuntimeSlot(hostContext.runtimeSlot)
            ?: return PlanDispatchOutcome.Rejected("Unknown runtime slot: ${hostContext.runtimeSlot}")
        val runtimeHolder = ChatRuntimeHolder.getInstance(context.applicationContext)
        val core = runtimeHolder.getCore(slot)
        return try {
            val result = core.submitUserMessage(
                messageTextOverride = messageText,
                chatIdOverride = chatId,
            ).await()
            when (result) {
                is ChatTurnSubmissionResult.Accepted -> PlanDispatchOutcome.Accepted(
                    chatId = result.receipt.chatId,
                    turnId = result.receipt.turnId,
                    submissionId = result.receipt.submissionId,
                )
                is ChatTurnSubmissionResult.Busy -> PlanDispatchOutcome.Busy(
                    chatId = result.chatId,
                    activeTurnId = result.activeTurnId,
                )
                is ChatTurnSubmissionResult.Rejected -> PlanDispatchOutcome.Rejected(
                    reason = result.reason,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            KiyoriLogger.e(TAG, "Plan card message submission outcome uncertain for chat=$chatId", error)
            PlanDispatchOutcome.Unknown(error.message ?: error.javaClass.simpleName)
        }
    }

    internal fun parseRuntimeSlot(rawSlot: String): ChatRuntimeSlot? = when (rawSlot.trim().uppercase(Locale.ROOT)) {
        "MAIN" -> ChatRuntimeSlot.MAIN
        "FLOATING" -> ChatRuntimeSlot.FLOATING
        else -> null
    }

    private fun bucketFor(chatId: String): ChatPlanCardBucket = synchronized(cardBucketsLock) {
        chatCardBuckets.getOrPut(chatId) { ChatPlanCardBucket(MAX_CARDS_PER_CHAT) }
    }

    internal fun getPlanCardState(cardId: PlanCardIdentity, contentVersion: String): PlanTodoCardState {
        val bucket = bucketFor(cardId.chatId)
        val entry = bucket.getPlanState(cardId.storageKey) ?: return PlanTodoCardState.Idle
        return if (entry.contentVersion == contentVersion) entry.value else PlanTodoCardState.Idle
    }

    internal fun putPlanCardState(cardId: PlanCardIdentity, contentVersion: String, state: PlanTodoCardState) {
        bucketFor(cardId.chatId).putPlanState(cardId.storageKey, VersionedCardState(contentVersion, state))
    }

    internal fun getAskCardState(cardId: PlanCardIdentity, contentVersion: String): PlanAskCardState {
        val bucket = bucketFor(cardId.chatId)
        val entry = bucket.getAskState(cardId.storageKey) ?: return PlanAskCardState.Idle
        return if (entry.contentVersion == contentVersion) entry.value else PlanAskCardState.Idle
    }

    internal fun putAskCardState(cardId: PlanCardIdentity, contentVersion: String, state: PlanAskCardState) {
        bucketFor(cardId.chatId).putAskState(cardId.storageKey, VersionedCardState(contentVersion, state))
    }

    internal fun getAskDraft(cardId: PlanCardIdentity, contentVersion: String): PlanAskDraft {
        val bucket = bucketFor(cardId.chatId)
        val entry = bucket.getAskDraft(cardId.storageKey) ?: return PlanAskDraft()
        return if (entry.contentVersion == contentVersion) entry.value else PlanAskDraft()
    }

    internal fun putAskDraftSelection(
        cardId: PlanCardIdentity,
        contentVersion: String,
        questionId: String,
        optionId: String,
    ) {
        val bucket = bucketFor(cardId.chatId)
        val current = getAskDraft(cardId, contentVersion)
        val nextSelections = LinkedHashMap(current.selections).apply { put(questionId, optionId) }
        bucket.putAskDraft(
            cardId.storageKey,
            VersionedCardState(contentVersion, current.copy(selections = nextSelections)),
        )
    }

    internal fun putAskDraftCustomAnswer(
        cardId: PlanCardIdentity,
        contentVersion: String,
        customAnswer: String,
    ) {
        val bucket = bucketFor(cardId.chatId)
        val current = getAskDraft(cardId, contentVersion)
        bucket.putAskDraft(
            cardId.storageKey,
            VersionedCardState(contentVersion, current.copy(customAnswer = customAnswer)),
        )
    }
}

internal data class PlanCardIdentity(
    val runtimeSlot: String,
    val chatId: String,
    val messageId: Long,
    val messageRevision: Int,
    val cardKey: String,
) {
    val storageKey: String = "$runtimeSlot|$chatId|$messageId|$messageRevision|$cardKey"
}

internal data class VersionedCardState<T>(
    val contentVersion: String,
    val value: T,
)

internal data class PlanAskDraft(
    val selections: Map<String, String> = emptyMap(),
    val customAnswer: String = "",
)

private class ChatPlanCardBucket(private val maxEntries: Int) {
    private fun <V> boundedMap(): MutableMap<String, V> = Collections.synchronizedMap(
        object : LinkedHashMap<String, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?): Boolean =
                size > maxEntries
        }
    )

    private val planStates = boundedMap<VersionedCardState<PlanTodoCardState>>()
    private val askStates = boundedMap<VersionedCardState<PlanAskCardState>>()
    private val askDrafts = boundedMap<VersionedCardState<PlanAskDraft>>()

    fun getPlanState(key: String): VersionedCardState<PlanTodoCardState>? = planStates[key]
    fun putPlanState(key: String, value: VersionedCardState<PlanTodoCardState>) { planStates[key] = value }
    fun getAskState(key: String): VersionedCardState<PlanAskCardState>? = askStates[key]
    fun putAskState(key: String, value: VersionedCardState<PlanAskCardState>) { askStates[key] = value }
    fun getAskDraft(key: String): VersionedCardState<PlanAskDraft>? = askDrafts[key]
    fun putAskDraft(key: String, value: VersionedCardState<PlanAskDraft>) { askDrafts[key] = value }
}

sealed class PlanDispatchOutcome {
    data class Accepted(
        val chatId: String,
        val turnId: Long,
        val submissionId: String,
    ) : PlanDispatchOutcome()

    data class Busy(
        val chatId: String,
        val activeTurnId: Long,
    ) : PlanDispatchOutcome()

    data class Rejected(val reason: String) : PlanDispatchOutcome()

    data class Unknown(val reason: String) : PlanDispatchOutcome()
}

sealed class PlanTodoCardState {
    data object Idle : PlanTodoCardState()
    data object Saving : PlanTodoCardState()
    data class SaveFailed(val reason: String) : PlanTodoCardState()
    data class Saved(
        val chatId: String,
        val goalTitle: String,
        val savedTaskCount: Int,
        val dispatch: PlanDispatchPhase = PlanDispatchPhase.NotDispatched,
    ) : PlanTodoCardState()
}

sealed class PlanDispatchPhase {
    data object NotDispatched : PlanDispatchPhase()
    data object Dispatching : PlanDispatchPhase()
    data class Accepted(val chatId: String, val turnId: Long, val submissionId: String) : PlanDispatchPhase()
    data class Busy(val activeTurnId: Long) : PlanDispatchPhase()
    data class Rejected(val reason: String) : PlanDispatchPhase()
    data class Unknown(val reason: String) : PlanDispatchPhase()
}

sealed class PlanAskCardState {
    data object Idle : PlanAskCardState()
    data object Dispatching : PlanAskCardState()
    data class Accepted(val chatId: String, val turnId: Long, val submissionId: String) : PlanAskCardState()
    data class Busy(val activeTurnId: Long) : PlanAskCardState()
    data class Rejected(val reason: String) : PlanAskCardState()
    data class Unknown(val reason: String) : PlanAskCardState()
}

data class PlanAskOption(val id: String, val label: String)

data class PlanAskQuestion(
    val id: String,
    val title: String,
    val options: List<PlanAskOption>,
)

data class ParsedPlanAsk(
    val raw: String,
    val title: String,
    val description: String,
    val questions: List<PlanAskQuestion>,
    val hasWrapper: Boolean,
    val closed: Boolean,
)

data class ParsedPlanTodo(
    val raw: String,
    val body: String,
    val hasWrapper: Boolean,
    val closed: Boolean,
)

data class PlanTruncationWarning(
    val field: String,
    val stepIndex: Int? = null,
    val originalLength: Int,
    val limit: Int,
)

data class ExtractedPlanDocument(
    val goalTitle: String,
    val goalDetails: String,
    val tasks: List<ChatTaskDraft>,
    val overflowTaskCount: Int = 0,
    val truncatedFields: List<PlanTruncationWarning> = emptyList(),
    val inCodeFenceSkippedCount: Int = 0,
) {
    val hasLimitWarnings: Boolean get() = overflowTaskCount > 0 || truncatedFields.isNotEmpty()
}

private fun decodeXmlEntities(raw: String): String =
    raw.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")

private fun parseAttributes(fragment: String): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    // 同时兼容双引号与单引号属性，防止模型输出 id='a' 时丢失标识。
    val regex = Regex("""([A-Za-z_][A-Za-z0-9_\-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    regex.findAll(fragment).forEach { match ->
        val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
        result[match.groupValues[1].lowercase(Locale.ROOT)] = decodeXmlEntities(value)
    }
    return result
}

private fun extractFirstTag(xml: String, tag: String): String {
    val regex = Regex("""<$tag\b[^>]*>([\s\S]*?)</$tag>""", RegexOption.IGNORE_CASE)
    return regex.find(xml)?.groupValues?.get(1)?.let(::decodeXmlEntities)?.trim().orEmpty()
}

private fun ensureUniqueId(base: String, used: MutableSet<String>): String {
    if (used.add(base)) return base
    var suffix = 2
    while (!used.add("${base}_$suffix")) {
        suffix++
    }
    return "${base}_$suffix"
}

fun parsePlanAskXml(rawValue: String): ParsedPlanAsk {
    val raw = rawValue.replace("\r\n", "\n")
    val openRegex = Regex("""<${NativePlanModePlugin.PLANASK_TAG}\b[^>]*>""", RegexOption.IGNORE_CASE)
    val closeRegex = Regex("""</${NativePlanModePlugin.PLANASK_TAG}>""", RegexOption.IGNORE_CASE)
    val openMatch = openRegex.find(raw)
        ?: return ParsedPlanAsk(raw, "", "", emptyList(), hasWrapper = false, closed = false)
    val bodyStart = openMatch.range.last + 1
    val closeMatch = closeRegex.find(raw, bodyStart)
    val closed = closeMatch != null
    val body = raw.substring(bodyStart, closeMatch?.range?.first ?: raw.length)
    val withoutQuestions = body.replace(Regex("""<question\b[^>]*>[\s\S]*?</question>""", RegexOption.IGNORE_CASE), "")
    val title = extractFirstTag(withoutQuestions, "title")
    val description = extractFirstTag(withoutQuestions, "description")

    val questions = mutableListOf<PlanAskQuestion>()
    val usedQuestionIds = HashSet<String>()
    val questionRegex = Regex("""<question\b([^>]*)>([\s\S]*?)</question>""", RegexOption.IGNORE_CASE)
    val optionRegex = Regex("""<option\b([^>]*)(?:>([\s\S]*?)</option>|/>)""", RegexOption.IGNORE_CASE)
    questionRegex.findAll(body).forEachIndexed { qIdx, qMatch ->
        if (questions.size >= 3) return@forEachIndexed
        val qAttrs = parseAttributes(qMatch.groupValues[1])
        val qBody = qMatch.groupValues[2]
        val qTitle = extractFirstTag(qBody, "title").ifBlank {
            qAttrs["title"]?.trim().orEmpty()
        }
        val options = mutableListOf<PlanAskOption>()
        val usedOptionIds = HashSet<String>()
        optionRegex.findAll(qBody).forEachIndexed { oIdx, oMatch ->
            val oAttrs = parseAttributes(oMatch.groupValues[1])
            val bodyLabel = decodeXmlEntities(oMatch.groupValues[2]).trim()
            val label = bodyLabel.ifBlank {
                oAttrs["label"]?.trim().orEmpty().ifBlank { oAttrs["title"]?.trim().orEmpty() }
            }
            if (label.isNotEmpty()) {
                val rawOid = oAttrs["id"]?.trim().takeUnless { it.isNullOrEmpty() } ?: "opt_${oIdx + 1}"
                val oid = ensureUniqueId(rawOid, usedOptionIds)
                options += PlanAskOption(id = oid, label = label)
            }
        }
        if (qTitle.isNotEmpty() && options.size >= 2) {
            val rawQid = qAttrs["id"]?.trim().takeUnless { it.isNullOrEmpty() } ?: "q${qIdx + 1}"
            val qid = ensureUniqueId(rawQid, usedQuestionIds)
            questions += PlanAskQuestion(id = qid, title = qTitle, options = options)
        }
    }
    return ParsedPlanAsk(
        raw = raw,
        title = title,
        description = description,
        questions = questions,
        hasWrapper = true,
        closed = closed,
    )
}

fun parsePlanTodoXml(rawValue: String): ParsedPlanTodo {
    val raw = rawValue.replace("\r\n", "\n")
    val openRegex = Regex("""<${NativePlanModePlugin.PLANTODO_TAG}\b[^>]*>""", RegexOption.IGNORE_CASE)
    val closeRegex = Regex("""</${NativePlanModePlugin.PLANTODO_TAG}>""", RegexOption.IGNORE_CASE)
    val openMatch = openRegex.find(raw)
        ?: return ParsedPlanTodo(raw, raw.trim(), hasWrapper = false, closed = false)
    val bodyStart = openMatch.range.last + 1
    val closeMatch = closeRegex.find(raw, bodyStart)
    val closed = closeMatch != null
    val body = raw.substring(bodyStart, closeMatch?.range?.first ?: raw.length).trim()
    return ParsedPlanTodo(raw = raw, body = body, hasWrapper = true, closed = closed)
}

/**
 * 统一澄清回复构造器（PLAN-04）：
 * 无论用户点击「提交并继续」还是「其余由 AI 建议 / 请 AI 给出建议」，均保留所有已选选项与补充说明，
 * 明确标注未回答项由 AI 推荐建议，且不额外追加越权执行措辞（是否实施沿用原请求与标准工具权限）。
 */
internal fun buildPlanAskReplyMessage(
    parsed: ParsedPlanAsk,
    selections: Map<String, String>,
    customAnswer: String,
    letAiSuggestRemaining: Boolean,
    english: Boolean,
): String {
    val cleanNotes = customAnswer.trim()
    return buildString {
        appendLine(
            if (english) "Plan clarification answers:" else "方案确认回复："
        )
        parsed.questions.forEachIndexed { idx, q ->
            val picked = q.options.firstOrNull { it.id == selections[q.id] }
            if (picked != null) {
                appendLine("${idx + 1}. ${q.title} -> ${picked.label}")
            } else if (letAiSuggestRemaining) {
                appendLine(
                    if (english) "${idx + 1}. ${q.title} -> Let AI suggest a recommended option"
                    else "${idx + 1}. ${q.title} -> 未指定，请由 AI 给出推荐建议"
                )
            } else {
                appendLine(
                    if (english) "${idx + 1}. ${q.title} -> (Unanswered)"
                    else "${idx + 1}. ${q.title} -> （未选择）"
                )
            }
        }
        if (cleanNotes.isNotEmpty()) {
            appendLine(
                if (english) "Additional notes: $cleanNotes"
                else "补充说明：$cleanNotes"
            )
        }
        if (letAiSuggestRemaining) {
            appendLine(
                if (english) {
                    "Please respect all selections and notes above, propose recommended defaults for any unspecified items, and continue following my original request and tool permissions."
                } else {
                    "请严格保留以上已选内容与补充说明，对其余未指定项给出推荐建议，并按我原有的请求范围与工具权限继续。"
                }
            )
        }
    }.trim()
}

/**
 * 从 `<plantodo>` 的 Markdown 计划正文中提取唯一目标（Goal）与有序任务列表（Tasks）（PLAN-05 / PLAN-06）。
 * - 完整追踪 Markdown 代码围栏（``` 与 ~~~），绝不把围栏内的示例代码解析成步骤或标题；
 * - 优先识别 `# / ## / ###` 标题为目标，仅在全文无标题时回退至首段普通正文；
 * - 显式记录超出 [MAX_TASKS_PER_CHAT] 的步骤数及超限字段截断告警，并在代理对安全边界截断。
 */
fun extractPlanGoalAndTasks(markdown: String, fallbackGoal: String = "实施已批准计划"): ExtractedPlanDocument {
    val lines = markdown.replace("\r\n", "\n").lines()
    var headingGoalTitle: String? = null
    var firstParagraphFallback: String? = null
    val tasks = mutableListOf<ChatTaskDraft>()
    var overflowTaskCount = 0
    var inCodeFenceSkippedCount = 0
    val warnings = mutableListOf<PlanTruncationWarning>()

    val fenceRegex = Regex("""^\s*(`{3,}|~{3,})(.*)$""")
    val headingRegex = Regex("""^#{1,3}\s+(.+)$""")
    val checkboxRegex = Regex("""^[-*+]\s+\[([ xX])]\s+(.+)$""")
    val numberedRegex = Regex("""^\d+[.)、]\s+(.+)$""")
    val bulletRegex = Regex("""^[-*+]\s+(.+)$""")

    var activeFenceChar: Char? = null
    var activeFenceLen = 0

    for (rawLine in lines) {
        val fenceMatch = fenceRegex.matchEntire(rawLine)
        if (fenceMatch != null) {
            val marker = fenceMatch.groupValues[1]
            val trailing = fenceMatch.groupValues[2].trim()
            if (activeFenceChar == null) {
                activeFenceChar = marker[0]
                activeFenceLen = marker.length
            } else if (marker[0] == activeFenceChar && marker.length >= activeFenceLen && trailing.isEmpty()) {
                activeFenceChar = null
                activeFenceLen = 0
            }
            continue
        }
        if (activeFenceChar != null) {
            if (rawLine.isNotBlank()) inCodeFenceSkippedCount++
            continue
        }

        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) continue

        val leadingIndent = rawLine.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4 else 1 }

        val heading = headingRegex.matchEntire(trimmed)
        if (heading != null) {
            val clean = stripInlineMarkdown(heading.groupValues[1])
            if (headingGoalTitle == null && clean.isNotEmpty()) {
                headingGoalTitle = clean
            }
            continue
        }

        fun recordTask(rawTitle: String, status: ChatTaskStatus) {
            val clean = stripInlineMarkdown(rawTitle)
            if (clean.isEmpty()) return
            if (tasks.size >= MAX_TASKS_PER_CHAT) {
                overflowTaskCount++
                return
            }
            val safeTitle = if (clean.length > TASK_TITLE_LIMIT) {
                warnings += PlanTruncationWarning(
                    field = "task_title",
                    stepIndex = tasks.size + 1,
                    originalLength = clean.length,
                    limit = TASK_TITLE_LIMIT,
                )
                safeTakeChars(clean, TASK_TITLE_LIMIT)
            } else {
                clean
            }
            tasks += ChatTaskDraft(title = safeTitle, status = status)
        }

        val checkbox = checkboxRegex.matchEntire(trimmed)
        if (checkbox != null && leadingIndent < 4) {
            val done = checkbox.groupValues[1].equals("x", ignoreCase = true)
            recordTask(checkbox.groupValues[2], if (done) ChatTaskStatus.DONE else ChatTaskStatus.PENDING)
            continue
        }

        val numbered = numberedRegex.matchEntire(trimmed)
        if (numbered != null && leadingIndent < 4) {
            recordTask(numbered.groupValues[1], ChatTaskStatus.PENDING)
            continue
        }

        val bullet = bulletRegex.matchEntire(trimmed)
        if (bullet != null && leadingIndent < 4) {
            recordTask(bullet.groupValues[1], ChatTaskStatus.PENDING)
            continue
        }

        if (firstParagraphFallback == null && leadingIndent < 4) {
            val clean = stripInlineMarkdown(trimmed)
            if (clean.isNotEmpty()) {
                firstParagraphFallback = clean
            }
        }
    }

    val rawGoal = headingGoalTitle?.takeIf { it.isNotBlank() }
        ?: firstParagraphFallback?.takeIf { it.isNotBlank() }
        ?: tasks.firstOrNull()?.title
        ?: fallbackGoal

    val safeGoalTitle = if (rawGoal.length > GOAL_TITLE_LIMIT) {
        warnings += PlanTruncationWarning(
            field = "goal_title",
            originalLength = rawGoal.length,
            limit = GOAL_TITLE_LIMIT,
        )
        safeTakeChars(rawGoal, GOAL_TITLE_LIMIT)
    } else {
        rawGoal
    }

    val rawDetails = markdown.trim()
    val safeGoalDetails = if (rawDetails.length > GOAL_DETAILS_LIMIT) {
        warnings += PlanTruncationWarning(
            field = "goal_details",
            originalLength = rawDetails.length,
            limit = GOAL_DETAILS_LIMIT,
        )
        safeTakeChars(rawDetails, GOAL_DETAILS_LIMIT)
    } else {
        rawDetails
    }

    return ExtractedPlanDocument(
        goalTitle = safeGoalTitle,
        goalDetails = safeGoalDetails,
        tasks = tasks,
        overflowTaskCount = overflowTaskCount,
        truncatedFields = warnings,
        inCodeFenceSkippedCount = inCodeFenceSkippedCount,
    )
}

private fun stripInlineMarkdown(text: String): String =
    text.replace(Regex("""\*\*(.+?)\*\*"""), "$1")
        .replace(Regex("""__(.+?)__"""), "$1")
        .replace(Regex("""`([^`]+)`"""), "$1")
        .trim()

private fun buildCardIdentity(
    hostContext: XmlRenderHostContext?,
    renderInstanceKey: Any?,
    tagPrefix: String,
): PlanCardIdentity? {
    val host = hostContext ?: return null
    if (host.chatId.isBlank()) return null
    val instanceSegment = renderInstanceKey?.toString()?.trim()?.ifBlank { null } ?: "0"
    return PlanCardIdentity(
        runtimeSlot = host.runtimeSlot,
        chatId = host.chatId,
        messageId = host.messageId,
        messageRevision = host.messageRevision,
        cardKey = "$tagPrefix:$instanceSegment",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativePlanAskCard(
    parsed: ParsedPlanAsk,
    modifier: Modifier = Modifier,
    hostContextOverride: XmlRenderHostContext? = null,
    onDispatchMessage: (suspend (String) -> PlanDispatchOutcome)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = LocalConfiguration.current.locales[0].language.startsWith("en", ignoreCase = true)
    val hostContext = hostContextOverride ?: LocalXmlRenderHostContext.current
    val renderInstanceKey = LocalXmlRenderInstanceKey.current
    val cardIdentity = remember(hostContext, renderInstanceKey) {
        buildCardIdentity(hostContext, renderInstanceKey, NativePlanModePlugin.PLANASK_TAG)
    }
    val contentVersion = remember(parsed.raw) { parsed.raw.trim().hashCode().toString() }
    val isInteractive = (onDispatchMessage != null) || (hostContext != null && !hostContext.readOnly && hostContext.chatId.isNotBlank())

    val initialDraft = remember(cardIdentity, contentVersion) {
        cardIdentity?.let { NativePlanModePlugin.getAskDraft(it, contentVersion) } ?: PlanAskDraft()
    }
    val selections = remember(cardIdentity, contentVersion) {
        mutableStateMapOf<String, String>().apply { putAll(initialDraft.selections) }
    }
    var customAnswer by remember(cardIdentity, contentVersion) {
        mutableStateOf(initialDraft.customAnswer)
    }
    var cardState by remember(cardIdentity, contentVersion) {
        mutableStateOf(
            cardIdentity?.let { NativePlanModePlugin.getAskCardState(it, contentVersion) } ?: PlanAskCardState.Idle
        )
    }

    val hasValidQuestions = parsed.questions.isNotEmpty()
    val answeredCount = parsed.questions.count { q -> !selections[q.id].isNullOrBlank() }
    val allAnswered = hasValidQuestions && answeredCount == parsed.questions.size
    val hasPartialInput = answeredCount > 0 || customAnswer.isNotBlank()
    val isLocked = !isInteractive || cardState is PlanAskCardState.Dispatching ||
        cardState is PlanAskCardState.Accepted || cardState is PlanAskCardState.Unknown

    fun updateCardState(next: PlanAskCardState) {
        cardState = next
        cardIdentity?.let { NativePlanModePlugin.putAskCardState(it, contentVersion, next) }
    }

    fun submitMessage(replyText: String) {
        if (isLocked) return
        updateCardState(PlanAskCardState.Dispatching)
        scope.launch {
            try {
                val outcome = when {
                    onDispatchMessage != null -> onDispatchMessage(replyText)
                    hostContext != null -> NativePlanModePlugin.submitMessageToBoundChat(context, hostContext, replyText)
                    else -> PlanDispatchOutcome.Rejected("Read-only preview")
                }
                when (outcome) {
                    is PlanDispatchOutcome.Accepted ->
                        updateCardState(PlanAskCardState.Accepted(outcome.chatId, outcome.turnId, outcome.submissionId))
                    is PlanDispatchOutcome.Busy ->
                        updateCardState(PlanAskCardState.Busy(outcome.activeTurnId))
                    is PlanDispatchOutcome.Rejected ->
                        updateCardState(PlanAskCardState.Rejected(outcome.reason))
                    is PlanDispatchOutcome.Unknown ->
                        updateCardState(PlanAskCardState.Unknown(outcome.reason))
                }
            } catch (e: CancellationException) {
                updateCardState(PlanAskCardState.Unknown("Cancelled"))
                throw e
            }
        }
    }

    val cardShape = KiyoriUiShapes.groupCard
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = when (cardState) {
                    is PlanAskCardState.Accepted -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)
                    is PlanAskCardState.Busy,
                    is PlanAskCardState.Rejected,
                    is PlanAskCardState.Unknown -> MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                },
                shape = cardShape,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Quiz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = parsed.title.ifBlank { if (english) "Plan Clarification" else "方案关键确认" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val subtitle = when {
                    !parsed.closed -> if (english) "Generating questions…" else "正在生成确认问题…"
                    !isInteractive -> if (english) "Read-only preview" else "只读预览"
                    !hasValidQuestions -> if (english) {
                        "Could not read any valid confirmation items. Please ask AI to list them again."
                    } else {
                        "没能读出确认项，请让 AI 重新列出问题。"
                    }
                    cardState is PlanAskCardState.Accepted -> if (english) "Submission accepted" else "确认回复已受理"
                    else -> {
                        val progress = if (english) {
                            "Answered $answeredCount/${parsed.questions.size}"
                        } else {
                            "已答 $answeredCount/${parsed.questions.size}"
                        }
                        if (parsed.description.isNotBlank()) "${parsed.description} · $progress" else progress
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!parsed.closed) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else if (!hasValidQuestions) {
            PlanCardStatusNotice(
                isError = true,
                text = if (english) {
                    "No valid single-choice questions (with at least 2 options) were found in this card."
                } else {
                    "没能读出确认项，请让 AI 重新列出问题。"
                },
            )
        } else {
            parsed.questions.forEachIndexed { qIdx, question ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${qIdx + 1}. ${question.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    question.options.forEach { option ->
                        val selected = selections[question.id] == option.id
                        Surface(
                            selected = selected,
                            onClick = {
                                if (!isLocked) {
                                    selections[question.id] = option.id
                                    cardIdentity?.let {
                                        NativePlanModePlugin.putAskDraftSelection(it, contentVersion, question.id, option.id)
                                    }
                                }
                            },
                            enabled = !isLocked,
                            shape = KiyoriUiShapes.control,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (selected) 1.25.dp else 0.65.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 46.dp)
                                .semantics { role = Role.RadioButton },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (selected) {
                                        Icons.Outlined.RadioButtonChecked
                                    } else {
                                        Icons.Outlined.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // 原地状态提示区
            when (val state = cardState) {
                is PlanAskCardState.Accepted -> PlanCardStatusNotice(
                    isError = false,
                    text = if (english) "Answers submitted and accepted (turn #${state.turnId})."
                    else "确认回复已提交并受理（第 ${state.turnId} 轮）。",
                )
                is PlanAskCardState.Busy -> PlanCardStatusNotice(
                    isError = true,
                    text = if (english) {
                        "Previous turn is still running; your answers were not sent yet. Wait and retry."
                    } else {
                        "上一轮仍在进行，尚未提交。请等待当前回合结束后重试，已填内容已保留。"
                    },
                )
                is PlanAskCardState.Rejected -> PlanCardStatusNotice(
                    isError = true,
                    text = if (english) "Not submitted: ${state.reason}" else "未能提交：${state.reason}",
                )
                is PlanAskCardState.Unknown -> PlanCardStatusNotice(
                    isError = true,
                    text = if (english) {
                        "Submission outcome could not be confirmed. Check chat history before sending again."
                    } else {
                        "尚未确认是否已发送，请先查看对话记录，避免重复提交。"
                    },
                )
                else -> Unit
            }

            if (isInteractive && cardState !is PlanAskCardState.Accepted && cardState !is PlanAskCardState.Unknown) {
                KiyoriOutlinedTextField(
                    value = customAnswer,
                    onValueChange = { next ->
                        customAnswer = next
                        cardIdentity?.let {
                            NativePlanModePlugin.putAskDraftCustomAnswer(it, contentVersion, next)
                        }
                    },
                    enabled = !isLocked,
                    label = { Text(if (english) "Additional notes (optional)" else "补充说明（可选）") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val suggestLabel = if (hasPartialInput) {
                        if (english) "Let AI suggest remaining" else "其余由 AI 建议"
                    } else {
                        if (english) "Ask AI for suggestions" else "请 AI 给出建议"
                    }
                    TextButton(
                        enabled = !isLocked && hasValidQuestions,
                        onClick = {
                            val reply = buildPlanAskReplyMessage(
                                parsed = parsed,
                                selections = selections,
                                customAnswer = customAnswer,
                                letAiSuggestRemaining = true,
                                english = english,
                            )
                            submitMessage(reply)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(text = suggestLabel, style = MaterialTheme.typography.labelLarge)
                    }
                    Button(
                        enabled = !isLocked && (allAnswered || customAnswer.isNotBlank()),
                        onClick = {
                            val reply = buildPlanAskReplyMessage(
                                parsed = parsed,
                                selections = selections,
                                customAnswer = customAnswer,
                                letAiSuggestRemaining = !allAnswered,
                                english = english,
                            )
                            submitMessage(reply)
                        },
                    ) {
                        if (cardState is PlanAskCardState.Dispatching) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (english) "Submit & Continue" else "提交并继续")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativePlanTodoCard(
    parsed: ParsedPlanTodo,
    modifier: Modifier = Modifier,
    hostContextOverride: XmlRenderHostContext? = null,
    onSavePlan: (suspend (chatId: String, doc: ExtractedPlanDocument, clearTasksWhenEmpty: Boolean) -> ChatPlanSnapshot)? = null,
    onDispatchMessage: (suspend (String) -> PlanDispatchOutcome)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = LocalConfiguration.current.locales[0].language.startsWith("en", ignoreCase = true)
    val hostContext = hostContextOverride ?: LocalXmlRenderHostContext.current
    val renderInstanceKey = LocalXmlRenderInstanceKey.current
    val cardIdentity = remember(hostContext, renderInstanceKey) {
        buildCardIdentity(hostContext, renderInstanceKey, NativePlanModePlugin.PLANTODO_TAG)
    }
    val contentVersion = remember(parsed.body) { parsed.body.trim().hashCode().toString() }
    val isInteractive = (onSavePlan != null || onDispatchMessage != null) ||
        (hostContext != null && !hostContext.readOnly && hostContext.chatId.isNotBlank())

    val extracted = remember(parsed.body, english) {
        extractPlanGoalAndTasks(
            markdown = parsed.body,
            fallbackGoal = if (english) "Execute plan" else "执行当前计划",
        )
    }
    var showRawMarkdown by remember(cardIdentity, contentVersion) { mutableStateOf(false) }
    var cardState by remember(cardIdentity, contentVersion) {
        mutableStateOf(
            cardIdentity?.let { NativePlanModePlugin.getPlanCardState(it, contentVersion) } ?: PlanTodoCardState.Idle
        )
    }
    var existingPlanSnapshot by remember(hostContext?.chatId) { mutableStateOf<ChatPlanSnapshot?>(null) }

    LaunchedEffect(hostContext?.chatId, parsed.closed) {
        val cid = hostContext?.chatId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (!parsed.closed) return@LaunchedEffect
        existingPlanSnapshot = withContext(Dispatchers.IO) {
            runCatching {
                ConversationWorkspaceRepository(AppDatabase.getDatabase(context.applicationContext)).getPlan(cid)
            }.getOrNull()
        }
    }

    fun updateCardState(next: PlanTodoCardState) {
        cardState = next
        cardIdentity?.let { NativePlanModePlugin.putPlanCardState(it, contentVersion, next) }
    }

    suspend fun dispatchKickoffForSaved(saved: PlanTodoCardState.Saved) {
        updateCardState(saved.copy(dispatch = PlanDispatchPhase.Dispatching))
        val kickoff = if (english) {
            "Plan saved to Goal & Tasks (\"${saved.goalTitle}\", ${saved.savedTaskCount} step(s)). Please start executing step by step."
        } else {
            "计划已保存至目标与任务清单（「${saved.goalTitle}」，共 ${saved.savedTaskCount} 个步骤），请按步骤开始实施。"
        }
        val outcome = when {
            onDispatchMessage != null -> onDispatchMessage(kickoff)
            hostContext != null -> NativePlanModePlugin.submitMessageToBoundChat(context, hostContext, kickoff)
            else -> PlanDispatchOutcome.Rejected("Read-only preview")
        }
        val nextPhase = when (outcome) {
            is PlanDispatchOutcome.Accepted ->
                PlanDispatchPhase.Accepted(outcome.chatId, outcome.turnId, outcome.submissionId)
            is PlanDispatchOutcome.Busy ->
                PlanDispatchPhase.Busy(outcome.activeTurnId)
            is PlanDispatchOutcome.Rejected ->
                PlanDispatchPhase.Rejected(outcome.reason)
            is PlanDispatchOutcome.Unknown ->
                PlanDispatchPhase.Unknown(outcome.reason)
        }
        updateCardState(saved.copy(dispatch = nextPhase))
    }

    fun executeSave(clearTasksWhenEmpty: Boolean, requestExecution: Boolean) {
        if (!isInteractive || cardState is PlanTodoCardState.Saving) return
        val targetChatId = hostContext?.chatId?.takeIf { it.isNotBlank() }
        if (targetChatId == null && onSavePlan == null) {
            updateCardState(
                PlanTodoCardState.SaveFailed(
                    if (english) "Read-only preview cannot save plan." else "只读预览不支持写入计划。"
                )
            )
            return
        }
        updateCardState(PlanTodoCardState.Saving)
        scope.launch {
            try {
                val snapshot = if (onSavePlan != null) {
                    onSavePlan(targetChatId.orEmpty(), extracted, clearTasksWhenEmpty)
                } else {
                    withContext(Dispatchers.IO) {
                        ConversationWorkspaceRepository(
                            AppDatabase.getDatabase(context.applicationContext)
                        ).approvePlanToConversation(
                            chatId = targetChatId!!,
                            goalTitle = extracted.goalTitle,
                            goalDetails = extracted.goalDetails,
                            taskDrafts = extracted.tasks,
                            clearTasksWhenEmpty = clearTasksWhenEmpty,
                            author = PlanAuthor.AI,
                        )
                    }
                }
                existingPlanSnapshot = snapshot
                val saved = PlanTodoCardState.Saved(
                    chatId = snapshot.chatId,
                    goalTitle = snapshot.goal?.title ?: extracted.goalTitle,
                    savedTaskCount = snapshot.totalTasks,
                    dispatch = PlanDispatchPhase.NotDispatched,
                )
                updateCardState(saved)
                if (requestExecution) {
                    dispatchKickoffForSaved(saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                KiyoriLogger.e("NativePlanMode", "Failed to save plan", e)
                updateCardState(
                    PlanTodoCardState.SaveFailed(
                        e.message?.takeIf { it.isNotBlank() }
                            ?: if (english) "Failed to save plan." else "保存计划失败，请重试。"
                    )
                )
            }
        }
    }

    val savedState = cardState as? PlanTodoCardState.Saved
    val isAccepted = savedState?.dispatch is PlanDispatchPhase.Accepted
    val isBusy = cardState is PlanTodoCardState.Saving || savedState?.dispatch is PlanDispatchPhase.Dispatching
    val existingTasksCount = existingPlanSnapshot?.totalTasks ?: 0
    val existingDoneCount = existingPlanSnapshot?.doneTasks ?: 0

    val cardShape = KiyoriUiShapes.groupCard
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = when {
                    isAccepted -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                    cardState is PlanTodoCardState.SaveFailed ||
                        savedState?.dispatch is PlanDispatchPhase.Busy ||
                        savedState?.dispatch is PlanDispatchPhase.Rejected ||
                        savedState?.dispatch is PlanDispatchPhase.Unknown -> MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
                },
                shape = cardShape,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (isAccepted || savedState != null) MaterialTheme.colorScheme.tertiaryContainer
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
            ) {
                Icon(
                    imageVector = if (isAccepted || savedState != null) Icons.Outlined.CheckCircle else Icons.Outlined.FactCheck,
                    contentDescription = null,
                    tint = if (isAccepted || savedState != null) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = extracted.goalTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = when {
                    !parsed.closed -> if (english) "Drafting plan…" else "正在起草实施计划…"
                    !isInteractive -> if (english) "Read-only preview · ${extracted.tasks.size} step(s)" else "只读预览 · ${extracted.tasks.size} 个步骤"
                    isAccepted -> if (english) "Plan saved · execution request accepted" else "计划已保存 · 实施请求已受理"
                    savedState != null -> if (english) "Plan saved (${savedState.savedTaskCount} steps)" else "计划已保存（${savedState.savedTaskCount} 个步骤）"
                    extracted.tasks.isNotEmpty() ->
                        if (english) "${extracted.tasks.size} step(s) ready to save"
                        else "共 ${extracted.tasks.size} 个可执行步骤"
                    else -> if (english) "Goal only · no executable steps detected" else "只读到目标，未找到执行步骤"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!parsed.closed) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // PLAN-06：默认展示真正将写入工作台的有序步骤清单，而非仅展示原始 Markdown
        if (extracted.tasks.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.card)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                extracted.tasks.forEachIndexed { idx, task ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (task.status == ChatTaskStatus.DONE) "✓ ${task.title}" else task.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 超限与截断预警（PLAN-06）
        if (parsed.closed && extracted.hasLimitWarnings) {
            val warningText = buildString {
                if (extracted.overflowTaskCount > 0) {
                    append(
                        if (english) "Exceeded limit of $MAX_TASKS_PER_CHAT steps: ${extracted.overflowTaskCount} trailing step(s) will not be saved. "
                        else "超出 $MAX_TASKS_PER_CHAT 步上限：末尾 ${extracted.overflowTaskCount} 个步骤不会被写入，建议先精简计划。"
                    )
                }
                extracted.truncatedFields.forEach { warn ->
                    val desc = when (warn.field) {
                        "task_title" -> if (english) "Step ${warn.stepIndex} exceeds ${warn.limit} chars. " else "第 ${warn.stepIndex} 步超过 ${warn.limit} 字符将被截断。"
                        "goal_title" -> if (english) "Goal title exceeds ${warn.limit} chars. " else "目标标题超过 ${warn.limit} 字符将被截断。"
                        else -> if (english) "Plan details exceed ${warn.limit} chars. " else "计划说明超过 ${warn.limit} 字符将被截断。"
                    }
                    append(desc)
                }
            }.trim()
            PlanCardStatusNotice(isError = true, text = warningText)
        }

        // 冲突预警（PLAN-05 / PLAN-07）：工作台已有步骤时明确告知差异
        if (parsed.closed && savedState == null && existingTasksCount > 0) {
            val conflictMsg = if (extracted.tasks.isEmpty()) {
                if (english) {
                    "Only a goal was found (0 steps). Workbench currently has $existingTasksCount step(s) ($existingDoneCount done). Choose whether to update only the goal or clear existing steps."
                } else {
                    "只读到目标，未找到执行步骤。工作台已有 $existingTasksCount 个步骤（$existingDoneCount 个已完成），请明确选择「仅更新目标」或「清空旧步骤」。"
                }
            } else {
                if (english) {
                    "Workbench already has $existingTasksCount step(s) ($existingDoneCount done). Saving will replace them with these ${extracted.tasks.size} step(s)."
                } else {
                    "工作台已有 $existingTasksCount 个步骤（$existingDoneCount 个已完成），保存将替换为当前 ${extracted.tasks.size} 个步骤。"
                }
            }
            PlanCardStatusNotice(isError = false, isWarning = true, text = conflictMsg)
        }

        // 原地状态反馈区（PLAN-02）
        when (val state = cardState) {
            is PlanTodoCardState.SaveFailed -> PlanCardStatusNotice(
                isError = true,
                text = if (english) "Save failed: ${state.reason}" else "计划保存失败：${state.reason}",
            )
            is PlanTodoCardState.Saved -> when (val dispatch = state.dispatch) {
                PlanDispatchPhase.NotDispatched -> PlanCardStatusNotice(
                    isError = false,
                    text = if (english) "Plan saved to Workbench (execution not started)."
                    else "计划已保存至工作台（尚未发起实施回合）。",
                )
                PlanDispatchPhase.Dispatching -> PlanCardStatusNotice(
                    isError = false,
                    text = if (english) "Plan saved. Submitting execution request…"
                    else "计划已保存，正在提交实施请求…",
                )
                is PlanDispatchPhase.Accepted -> PlanCardStatusNotice(
                    isError = false,
                    text = if (english) "Plan saved and execution request accepted (turn #${dispatch.turnId})."
                    else "计划已保存，实施请求已提交（第 ${dispatch.turnId} 轮）。",
                )
                is PlanDispatchPhase.Busy -> PlanCardStatusNotice(
                    isError = true,
                    text = if (english) "Plan saved, but previous turn is still running. Execution not started yet."
                    else "计划已保存，但上一轮仍在进行，尚未启动实施。可等待后仅发起实施请求（不会覆盖已编辑步骤）。",
                )
                is PlanDispatchPhase.Rejected -> PlanCardStatusNotice(
                    isError = true,
                    text = if (english) "Plan saved, but execution request was rejected: ${dispatch.reason}"
                    else "计划已保存，但实施请求未受理：${dispatch.reason}",
                )
                is PlanDispatchPhase.Unknown -> PlanCardStatusNotice(
                    isError = true,
                    text = if (english) "Plan saved, but execution start could not be confirmed. Check chat history before retrying."
                    else "计划已保存，但尚未确认是否已开始实施，请先查看对话记录避免重复执行。",
                )
            }
            else -> Unit
        }

        // 次操作：查看原文（单展开控件）
        AnimatedVisibility(
            visible = showRawMarkdown && parsed.body.isNotBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.card)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(12.dp),
                ) {
                    Text(
                        text = parsed.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (parsed.closed) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = { showRawMarkdown = !showRawMarkdown }) {
                    Icon(
                        imageVector = if (showRawMarkdown) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (showRawMarkdown) {
                            if (english) "Hide Raw" else "收起原文"
                        } else {
                            if (english) "View Raw" else "查看原文"
                        }
                    )
                }

                if (isInteractive && parsed.body.isNotBlank()) {
                    if (savedState != null) {
                        val canRetryDispatchOnly = savedState.dispatch is PlanDispatchPhase.NotDispatched ||
                            savedState.dispatch is PlanDispatchPhase.Busy ||
                            savedState.dispatch is PlanDispatchPhase.Rejected
                        if (canRetryDispatchOnly) {
                            Button(
                                enabled = !isBusy,
                                onClick = {
                                    scope.launch { dispatchKickoffForSaved(savedState) }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (english) "Start Execution" else "仅发起实施")
                            }
                        }
                    } else if (extracted.tasks.isEmpty() && existingTasksCount > 0) {
                        // PLAN-05：零步骤且存在旧计划时提供明确分支，禁止静默混合新目标与旧任务
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = { executeSave(clearTasksWhenEmpty = false, requestExecution = false) },
                        ) {
                            Text(if (english) "Update Goal Only" else "仅更新目标")
                        }
                        Button(
                            enabled = !isBusy,
                            onClick = { executeSave(clearTasksWhenEmpty = true, requestExecution = false) },
                        ) {
                            Text(if (english) "Update Goal & Clear Steps" else "更新目标并清空旧步骤")
                        }
                    } else {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = { executeSave(clearTasksWhenEmpty = false, requestExecution = false) },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Save,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (english) "Save Only" else "仅保存")
                        }
                        Button(
                            enabled = !isBusy && extracted.tasks.isNotEmpty(),
                            onClick = { executeSave(clearTasksWhenEmpty = false, requestExecution = true) },
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                if (isBusy) {
                                    if (english) "Saving…" else "正在保存…"
                                } else {
                                    if (english) "Save & Start" else "保存并请求实施"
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
private fun PlanCardStatusNotice(
    isError: Boolean,
    text: String,
    isWarning: Boolean = false,
) {
    val containerColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
        isWarning -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    }
    val contentColor = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isWarning -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val icon = when {
        isError -> Icons.Outlined.ErrorOutline
        isWarning -> Icons.Outlined.WarningAmber
        else -> Icons.Outlined.CheckCircle
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
            modifier = Modifier.weight(1f),
        )
    }
}
