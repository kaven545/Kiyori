package com.kiyori.runtime.extensions.plugins.planmode

import android.content.Context
import android.widget.Toast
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
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.MAX_TASKS_PER_CHAT
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.stream.Stream
import com.kiyori.runtime.api.chat.ChatRuntimeHolder
import com.kiyori.runtime.api.chat.ChatRuntimeSlot
import com.kiyori.runtime.chat.hooks.PromptHookContext
import com.kiyori.runtime.chat.hooks.PromptHookMutation
import com.kiyori.runtime.chat.hooks.PromptHookRegistry
import com.kiyori.runtime.chat.hooks.SystemPromptComposeHook
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import com.kiyori.ui.common.markdown.XmlRenderPlugin
import com.kiyori.ui.common.markdown.XmlRenderPluginRegistry
import com.kiyori.ui.common.markdown.XmlRenderResult
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * 原生计划模式（Plan Mode）插件（参考 Antigravity 规划执行流 × Codex Goal）：
 * - 统一替代旧 `extensions/plan_mode` 外部 ToolPkg 插件，不再强制要求绑定工作区；
 * - 唯一状态所有者为 Room `chats.planModeEnabled` 与 `ConversationWorkspaceRepository`；
 * - 与「目标（Goal）」「任务（Tasks）」形成清晰协作闭环：
 *   1. 需求清晰时，AI 直接通过 `manage_conversation_plan` 建立当前对话的唯一 Goal 与有序 Tasks，
 *      随即自主按步骤推进并实时更新任务状态，无需每次强迫用户点击确认卡片；
 *   2. 仅当存在 1~3 个实质性方向歧义时输出 `<planask>` 单选澄清卡片（用户也可一键跳过由 AI 自主决策）；
 *   3. 当用户要求先审阅方案或大改前需确认时输出 `<plantodo>` 计划卡片，点击「采纳并开始实施」原子性同步 Goal + Tasks。
 * - 不再通过硬性只读黑名单锁死写入工具，工具执行安全统一由用户配置的工具权限级别把关。
 */
object NativePlanModePlugin : OperitPlugin {
    override val id: String = "builtin.native.plan_mode"

    const val TOGGLE_ID = "plan_mode"
    const val PLANASK_TAG = "planask"
    const val PLANTODO_TAG = "plantodo"

    private const val TAG = "NativePlanMode"

    private val installed = AtomicBoolean(false)
    private val stateCache = ConcurrentHashMap<String, Boolean>()
    private val approvedPlans = ConcurrentHashMap<String, Boolean>()
    private val submittedAsks = ConcurrentHashMap<String, Boolean>()
    // 持久化每张 <planask> 卡片的草稿选中项，避免流式切换静态、滚动回收或重组时丢失用户点击状态。
    private val askDraftSelections = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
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
        notifyStateChanged()
    }

    fun togglePlanModeAsync(context: Context, chatId: String) {
        attachContext(context)
        val current = isPlanModeEnabledSync(context, chatId)
        val next = !current
        stateCache[chatId] = next
        notifyStateChanged()
        pluginScope.launch {
            runCatching {
                val appCtx = context.applicationContext
                val ok = ConversationWorkspaceRepository(
                    AppDatabase.getDatabase(appCtx)
                ).setPlanModeEnabled(chatId, next)
                if (ok) {
                    com.ai.assistance.operit.data.preferences.ApiPreferences
                        .getInstance(appCtx)
                        .saveLastPlanModeEnabled(next)
                }
            }.onFailure { error ->
                KiyoriLogger.e(TAG, "Failed to persist plan mode toggle", error)
                stateCache[chatId] = current
                notifyStateChanged()
            }
        }
    }

    fun isPlanModeEnabledSync(context: Context?, chatId: String?): Boolean {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return false
        stateCache[cid]?.let { return it }
        val resolvedContext = context?.applicationContext ?: appContext ?: return false
        return runCatching {
            val enabled = runBlocking(Dispatchers.IO) {
                ConversationWorkspaceRepository(AppDatabase.getDatabase(resolvedContext))
                    .isPlanModeEnabled(cid)
            }
            stateCache[cid] = enabled
            enabled
        }.getOrDefault(false)
    }

    suspend fun setPlanModeEnabled(context: Context, chatId: String, enabled: Boolean): Boolean {
        attachContext(context)
        val appCtx = context.applicationContext
        val repo = ConversationWorkspaceRepository(AppDatabase.getDatabase(appCtx))
        val ok = repo.setPlanModeEnabled(chatId, enabled)
        if (ok) {
            runCatching {
                com.ai.assistance.operit.data.preferences.ApiPreferences
                    .getInstance(appCtx)
                    .saveLastPlanModeEnabled(enabled)
            }
            stateCache[chatId] = enabled
            notifyStateChanged()
        }
        return ok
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
            // 前置阶段返回 systemPrompt 会阻止基础模板、角色卡与工作区规则生成。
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
        当前处于计划模式（先规划、后按步自主推进）：
        - 请围绕本对话的「目标（Goal）」与「任务清单（Tasks）」按「调研 → 规划 → 执行 → 验证」节奏推进：
          1. 目标（Goal）：本对话要达成的唯一核心成果（每对话至多 1 个）；
          2. 任务（Tasks）：围绕目标拆解的有序可执行步骤（`pending` / `in_progress` / `done` / `blocked` / `skipped`），会实时呈现在聊天顶部的进度胶囊与工作台。
        - 默认自主推进（需求清晰时无需打断用户）：
          - 先快速读取或调研必要上下文，然后直接调用 `manage_conversation_plan` 工具写入本对话的目标与有序任务步骤，**并立即按步骤自主开始实施**，不要为了形式而强迫用户先点击确认卡片。
          - 每推进或完成一个步骤，及时调用 `manage_conversation_plan`（`mode="update_status"`）把当前任务标为 `in_progress` / `done`，全部完成后将目标状态更新为 `completed`。
        - 仅在存在 1 至 3 个会实质改变方案方向、数据结构或用户行为的关键歧义时，才输出一个 `<planask>...</planask>` 单选澄清卡片（不要再用普通文本重复提问）：
          `<planask><title>标题</title><description>说明</description><question id="q1"><title>问题一</title><option id="a">选项A</option><option id="b">选项B</option></question></planask>`
          （最多 3 题，每题至少 2 个 `<option>` 且各题、各选项 `id` 唯一）。
        - 仅当用户明确要求「先出方案给我看/确认后再改」或涉及高风险大范围变更需要预先审阅时，再输出 `<plantodo>...</plantodo>` 计划卡片（首行 `# 目标标题` + 清晰编号或列表步骤；内部不嵌套其他 XML，外部不重复贴正文）；用户采纳后会自动同步到工作台目标与任务清单，随后立即按步执行。
        """.trimIndent()
    }

    internal fun dispatchMessageToActiveChat(context: Context, messageText: String): String? {
        val runtimeHolder = ChatRuntimeHolder.getInstance(context.applicationContext)
        val mainCore = runtimeHolder.getCore(ChatRuntimeSlot.MAIN)
        val chatId = mainCore.currentChatId.value?.takeIf { it.isNotBlank() }
        if (chatId != null) {
            mainCore.sendUserMessage(
                messageTextOverride = messageText,
                chatIdOverride = chatId,
            )
            return chatId
        }
        val floatingCore = runtimeHolder.getCore(ChatRuntimeSlot.FLOATING)
        val floatingChatId = floatingCore.currentChatId.value?.takeIf { it.isNotBlank() }
        if (floatingChatId != null) {
            floatingCore.sendUserMessage(
                messageTextOverride = messageText,
                chatIdOverride = floatingChatId,
            )
            return floatingChatId
        }
        return null
    }

    internal fun resolveActiveChatId(context: Context): String? {
        val runtimeHolder = ChatRuntimeHolder.getInstance(context.applicationContext)
        return runtimeHolder.getCore(ChatRuntimeSlot.MAIN).currentChatId.value?.takeIf { it.isNotBlank() }
            ?: runtimeHolder.getCore(ChatRuntimeSlot.FLOATING).currentChatId.value?.takeIf { it.isNotBlank() }
    }

    internal fun markPlanApproved(fingerprint: String) {
        approvedPlans[fingerprint] = true
    }

    internal fun isPlanApproved(fingerprint: String): Boolean = approvedPlans[fingerprint] == true

    internal fun markAskSubmitted(fingerprint: String) {
        submittedAsks[fingerprint] = true
    }

    internal fun isAskSubmitted(fingerprint: String): Boolean = submittedAsks[fingerprint] == true

    internal fun getAskDraftSelections(fingerprint: String): Map<String, String> =
        askDraftSelections[fingerprint]?.toMap().orEmpty()

    internal fun putAskDraftSelection(fingerprint: String, questionId: String, optionId: String) {
        askDraftSelections.computeIfAbsent(fingerprint) { ConcurrentHashMap() }[questionId] = optionId
    }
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

data class ExtractedPlanDocument(
    val goalTitle: String,
    val goalDetails: String,
    val tasks: List<ChatTaskDraft>,
)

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
 * 从 `<plantodo>` 的 Markdown 计划正文中提取唯一目标（Goal）与有序任务列表（Tasks）。
 * 优先识别 `# / ##` 标题为目标，识别编号列表（`1. `）、无序列表（`- / * `）与复选框（`- [ ] `）为任务步骤。
 */
fun extractPlanGoalAndTasks(markdown: String, fallbackGoal: String = "实施已批准计划"): ExtractedPlanDocument {
    val lines = markdown.replace("\r\n", "\n").lines()
    var goalTitle: String? = null
    val tasks = mutableListOf<ChatTaskDraft>()

    val headingRegex = Regex("""^#{1,3}\s+(.+)$""")
    val checkboxRegex = Regex("""^[-*+]\s+\[([ xX])]\s+(.+)$""")
    val numberedRegex = Regex("""^\d+[.)、]\s+(.+)$""")
    val bulletRegex = Regex("""^[-*+]\s+(.+)$""")

    for (rawLine in lines) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("```")) continue

        val heading = headingRegex.matchEntire(trimmed)
        if (heading != null) {
            val clean = stripInlineMarkdown(heading.groupValues[1])
            if (goalTitle == null && clean.isNotEmpty()) {
                goalTitle = clean
            }
            continue
        }

        val checkbox = checkboxRegex.matchEntire(trimmed)
        if (checkbox != null) {
            val done = checkbox.groupValues[1].equals("x", ignoreCase = true)
            val title = stripInlineMarkdown(checkbox.groupValues[2])
            if (title.isNotEmpty() && tasks.size < MAX_TASKS_PER_CHAT) {
                tasks += ChatTaskDraft(
                    title = title,
                    status = if (done) ChatTaskStatus.DONE else ChatTaskStatus.PENDING,
                )
            }
            continue
        }

        val numbered = numberedRegex.matchEntire(trimmed)
        if (numbered != null) {
            val title = stripInlineMarkdown(numbered.groupValues[1])
            if (title.isNotEmpty() && tasks.size < MAX_TASKS_PER_CHAT) {
                tasks += ChatTaskDraft(title = title, status = ChatTaskStatus.PENDING)
            }
            continue
        }

        val bullet = bulletRegex.matchEntire(trimmed)
        if (bullet != null && rawLine.takeWhile { it == ' ' || it == '\t' }.length < 4) {
            val title = stripInlineMarkdown(bullet.groupValues[1])
            if (title.isNotEmpty() && tasks.size < MAX_TASKS_PER_CHAT) {
                tasks += ChatTaskDraft(title = title, status = ChatTaskStatus.PENDING)
            }
            continue
        }

        if (goalTitle == null) {
            val clean = stripInlineMarkdown(trimmed)
            if (clean.isNotEmpty()) {
                goalTitle = clean
            }
        }
    }

    val resolvedGoal = goalTitle?.takeIf { it.isNotBlank() }
        ?: tasks.firstOrNull()?.title
        ?: fallbackGoal

    return ExtractedPlanDocument(
        goalTitle = resolvedGoal,
        goalDetails = markdown.trim(),
        tasks = tasks,
    )
}

private fun stripInlineMarkdown(text: String): String =
    text.replace(Regex("""\*\*(.+?)\*\*"""), "$1")
        .replace(Regex("""__(.+?)__"""), "$1")
        .replace(Regex("""`([^`]+)`"""), "$1")
        .trim()

@Composable
internal fun NativePlanAskCard(
    parsed: ParsedPlanAsk,
    modifier: Modifier = Modifier,
    onDispatchMessage: ((String) -> Boolean)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = remember(context) {
        context.resources.configuration.locales[0].language.lowercase(Locale.ROOT).startsWith("en")
    }
    val fingerprint = remember(parsed.raw) { parsed.raw.trim().hashCode().toString() }
    val selections = remember(fingerprint) {
        mutableStateMapOf<String, String>().apply {
            putAll(NativePlanModePlugin.getAskDraftSelections(fingerprint))
        }
    }
    var customAnswer by remember(fingerprint) { mutableStateOf("") }
    var submitting by remember(fingerprint) { mutableStateOf(false) }
    var submitted by remember(fingerprint) { mutableStateOf(NativePlanModePlugin.isAskSubmitted(fingerprint)) }

    val allAnswered = parsed.questions.isNotEmpty() &&
        parsed.questions.all { q -> !selections[q.id].isNullOrBlank() }

    fun submitMessage(replyText: String) {
        if (submitting || submitted) return
        submitting = true
        scope.launch {
            try {
                val sent = onDispatchMessage?.invoke(replyText)
                    ?: (NativePlanModePlugin.dispatchMessageToActiveChat(context, replyText) != null)
                if (sent) {
                    NativePlanModePlugin.markAskSubmitted(fingerprint)
                    submitted = true
                } else {
                    Toast.makeText(
                        context,
                        if (english) "No active chat to submit answers." else "当前没有可用对话，无法提交。",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } finally {
                submitting = false
            }
        }
    }

    // 卡片外层避免使用非点击重载的 Surface（其在 Material 3 中会附加 pointerInput(Unit) {}），
    // 并对每个选项改用可交互 Surface(selected, onClick)，确保在聊天消息容器内点击 100% 响应。
    val cardShape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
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
                Text(
                    text = when {
                        !parsed.closed -> if (english) "Generating questions…" else "正在生成确认问题…"
                        submitted -> if (english) "Answers submitted" else "已提交确认结果"
                        else -> parsed.description.ifBlank {
                            if (english) "Pick your preferred options, or let AI decide and proceed."
                            else "请选择你的偏好，也可跳过由 AI 直接决策并按计划推进。"
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!parsed.closed) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            parsed.questions.forEachIndexed { qIdx, question ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${qIdx + 1}. ${question.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    question.options.forEach { option ->
                        val selected = selections[question.id] == option.id
                        Surface(
                            selected = selected,
                            onClick = {
                                if (!submitted && !submitting) {
                                    selections[question.id] = option.id
                                    NativePlanModePlugin.putAskDraftSelection(fingerprint, question.id, option.id)
                                }
                            },
                            enabled = !submitted && !submitting,
                            shape = RoundedCornerShape(12.dp),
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

            if (!submitted) {
                OutlinedTextField(
                    value = customAnswer,
                    onValueChange = { customAnswer = it },
                    enabled = !submitting,
                    label = { Text(if (english) "Additional notes (optional)" else "补充说明（可选）") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !submitting,
                        onClick = {
                            val skipMsg = if (english) {
                                "Use your recommended defaults, create the Goal & Tasks plan, and proceed directly."
                            } else {
                                "按你推荐的最佳方案直接决策，生成目标与任务清单并立刻按步骤执行。"
                            }
                            submitMessage(skipMsg)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (english) "Let AI decide" else "由 AI 决策继续",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Button(
                        enabled = !submitting && (allAnswered || customAnswer.isNotBlank()),
                        onClick = {
                            val reply = buildString {
                                appendLine(if (english) "Plan clarification answers:" else "计划确认回复：")
                                parsed.questions.forEachIndexed { idx, q ->
                                    val picked = q.options.firstOrNull { it.id == selections[q.id] }
                                    if (picked != null) {
                                        appendLine("${idx + 1}. ${q.title} -> ${picked.label}")
                                    }
                                }
                                if (customAnswer.isNotBlank()) {
                                    appendLine(
                                        if (english) "Additional notes: ${customAnswer.trim()}"
                                        else "补充说明：${customAnswer.trim()}"
                                    )
                                }
                            }.trim()
                            submitMessage(reply)
                        },
                    ) {
                        if (submitting) {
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

@Composable
internal fun NativePlanTodoCard(
    parsed: ParsedPlanTodo,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = remember(context) {
        context.resources.configuration.locales[0].language.lowercase(Locale.ROOT).startsWith("en")
    }
    val fingerprint = remember(parsed.body) { parsed.body.trim().hashCode().toString() }
    val extracted = remember(parsed.body, english) {
        extractPlanGoalAndTasks(
            markdown = parsed.body,
            fallbackGoal = if (english) "Execute plan" else "执行当前计划",
        )
    }
    var expanded by remember(fingerprint) { mutableStateOf(true) }
    var busy by remember(fingerprint) { mutableStateOf(false) }
    var approved by remember(fingerprint) { mutableStateOf(NativePlanModePlugin.isPlanApproved(fingerprint)) }

    val cardShape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = if (approved) {
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
                },
                shape = cardShape,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            onClick = { expanded = !expanded },
            shape = RoundedCornerShape(12.dp),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (approved) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                ) {
                    Icon(
                        imageVector = if (approved) Icons.Outlined.CheckCircle else Icons.Outlined.FactCheck,
                        contentDescription = null,
                        tint = if (approved) {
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
                        approved -> if (english) "Synced to Goal & Tasks" else "已同步到目标与任务清单"
                        extracted.tasks.isNotEmpty() ->
                            if (english) "${extracted.tasks.size} steps · tap to sync & execute"
                            else "共 ${extracted.tasks.size} 个步骤 · 采纳后写入工作台并按步实施"
                        else -> if (english) "Plan ready" else "计划已就绪"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!parsed.closed) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        AnimatedVisibility(
            visible = expanded && parsed.body.isNotBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(12.dp),
                ) {
                    Text(
                        text = parsed.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (parsed.closed) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(
                        if (expanded) {
                            if (english) "Collapse" else "收起正文"
                        } else {
                            if (english) "Expand Plan" else "展开计划"
                        }
                    )
                }
                Button(
                    enabled = !busy && !approved && parsed.body.isNotBlank(),
                    onClick = {
                        if (busy || approved) return@Button
                        busy = true
                        scope.launch {
                            try {
                                val chatId = NativePlanModePlugin.resolveActiveChatId(context)
                                if (chatId == null) {
                                    Toast.makeText(
                                        context,
                                        if (english) "No active conversation found." else "未找到当前对话，无法开始实施。",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    return@launch
                                }
                                withContext(Dispatchers.IO) {
                                    ConversationWorkspaceRepository(
                                        AppDatabase.getDatabase(context.applicationContext)
                                    ).approvePlanToConversation(
                                        chatId = chatId,
                                        goalTitle = extracted.goalTitle,
                                        goalDetails = extracted.goalDetails,
                                        taskDrafts = extracted.tasks,
                                    )
                                }
                                NativePlanModePlugin.markPlanApproved(fingerprint)
                                approved = true

                                val kickoff = if (english) {
                                    "Plan accepted and synced to Goal & Tasks. Start executing step by step."
                                } else {
                                    "已采纳该计划并同步至目标与任务清单，请按步骤开始实施。"
                                }
                                NativePlanModePlugin.dispatchMessageToActiveChat(context, kickoff)
                                Toast.makeText(
                                    context,
                                    if (english) "Synced to Workbench. Starting execution." else "已同步到目标与任务清单，开始实施。",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                KiyoriLogger.e("NativePlanMode", "Failed to apply plan", e)
                                Toast.makeText(
                                    context,
                                    if (english) "Failed to apply plan." else "应用计划失败，请重试。",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = if (approved) Icons.Outlined.CheckCircle else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        when {
                            approved -> if (english) "Synced" else "已开始实施"
                            busy -> if (english) "Applying…" else "正在同步…"
                            else -> if (english) "Adopt & Start" else "采纳并开始实施"
                        }
                    )
                }
            }
        }
    }
}
