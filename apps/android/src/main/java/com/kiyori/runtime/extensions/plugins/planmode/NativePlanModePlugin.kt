package com.kiyori.runtime.extensions.plugins.planmode

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.kiyori.runtime.chat.hooks.ToolPromptComposeHook
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import com.kiyori.runtime.tools.ArtifactStorageAccess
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
 * 原生只读计划模式（Plan Mode）插件：
 * - 统一替代旧 `extensions/plan_mode` 外部 ToolPkg 插件，不再强制要求绑定工作区；
 * - 唯一状态所有者为 Room `chats.planModeEnabled` 与 `ConversationWorkspaceRepository`；
 * - 开启时自动实施只读工具门禁，支持 `<planask>` 结构化单选澄清卡与 `<plantodo>` 实施计划卡；
 * - 点击「批准并开始实施」时原子性将计划写入本对话的 Goal + Tasks，关闭只读门禁，
 *   由顶部进度胶囊与工作台实时接管后续执行进度。
 */
object NativePlanModePlugin : OperitPlugin {
    override val id: String = "builtin.native.plan_mode"

    const val TOGGLE_ID = "plan_mode"
    const val PLANASK_TAG = "planask"
    const val PLANTODO_TAG = "plantodo"

    private const val TAG = "NativePlanMode"

    /** 只读计划模式期间拦截的写入与副作用工具集合（与系统提示、运行时校验共用唯一事实）。 */
    val BLOCKED_MUTATING_TOOLS: Set<String> = setOf(
        "apply_file",
        "create_file",
        "edit_file",
        "write_file",
        "write_file_binary",
        "delete_file",
        "move_file",
        "copy_file",
        "make_directory",
        "zip_files",
        "unzip_files",
        "run_terminal_command",
        "exec_terminal",
        "create_terminal_session",
        "modify_software_settings",
        "send_message_to_ai",
        "send_message_to_ai_streaming",
    )

    private val installed = AtomicBoolean(false)
    private val stateCache = ConcurrentHashMap<String, Boolean>()
    private val approvedPlans = ConcurrentHashMap<String, Boolean>()
    private val submittedAsks = ConcurrentHashMap<String, Boolean>()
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
        PromptHookRegistry.registerToolPromptComposeHook(planModeToolPromptHook)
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
                ConversationWorkspaceRepository(
                    AppDatabase.getDatabase(context.applicationContext)
                ).setPlanModeEnabled(chatId, next)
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

    fun isToolBlockedForCurrentChat(toolName: String, context: Context? = null): Boolean {
        val normalized = toolName.trim().lowercase(Locale.ROOT)
        if (normalized !in BLOCKED_MUTATING_TOOLS) return false
        val chatId = ArtifactStorageAccess.currentChatId()?.takeIf { it.isNotBlank() } ?: return false
        return isPlanModeEnabledSync(context ?: appContext, chatId)
    }

    suspend fun setPlanModeEnabled(context: Context, chatId: String, enabled: Boolean): Boolean {
        attachContext(context)
        val repo = ConversationWorkspaceRepository(AppDatabase.getDatabase(context.applicationContext))
        val ok = repo.setPlanModeEnabled(chatId, enabled)
        if (ok) {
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

    private val planModeToolPromptHook = object : ToolPromptComposeHook {
        override val id: String = "native.plan_mode.tool_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            if (!usesChatPrompt(context)) return null
            val chatId = context.chatId?.takeIf { it.isNotBlank() } ?: return null
            if (!isPlanModeEnabledSync(appContext, chatId)) return null
            val filtered = context.availableTools.filterNot { tool ->
                val name = (tool["name"] as? String)?.trim()?.lowercase(Locale.ROOT).orEmpty()
                name in BLOCKED_MUTATING_TOOLS
            }
            return PromptHookMutation(availableTools = filtered)
        }
    }

    private val planModeSystemPromptHook = object : SystemPromptComposeHook {
        override val id: String = "native.plan_mode.system_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            if (!usesChatPrompt(context)) return null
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
        PLAN MODE IS ACTIVE (READ-ONLY):
        - Your job right now is to analyze the request, clarify key decisions, and produce an actionable implementation plan for approval. Do NOT start implementing yet.
        - You may read, search, list files, inspect architecture, and reason freely.
        - All mutating/side-effect tools (file edits/writes/deletes, shell execution, settings changes) are blocked until the user approves the plan.
        - If 1 to 3 critical branching decisions remain unresolved, ask the user first using a single `<planask>...</planask>` block (no duplicate plain-text copy):
          `<planask><title>Title</title><description>Context</description><question id="q1"><title>Question</title><option id="a">Option A</option><option id="b">Option B</option></question></planask>`
        - Each `<question>` must be single-choice with at least 2 `<option>` items (at most 3 questions total).
        - Once everything is clear, output the final plan inside a single `<plantodo>...</plantodo>` block containing clean Markdown (start with a `# Goal title` heading and concise numbered or bulleted execution steps; no extra XML tags inside `<plantodo>` and no duplicate plain-text copy outside it).
        - When the user clicks Approve & Start Implementation, Kiyori will automatically populate the conversation Goal & Tasks and disable Plan Mode so you can execute immediately.
        """.trimIndent()
    } else {
        """
        当前处于原生只读计划模式（Plan Mode）：
        - 你现在的职责是充分调研、澄清关键决策，并产出一份清晰可落地的实施计划等待用户批准，暂时不要开始实施。
        - 你可以自由调用只读、搜索、目录浏览等分析类工具理解现状和约束。
        - 在用户批准计划前，所有写入、修改、删除文件、终端执行与修改设置等副作用工具均已被系统拦截，切勿尝试调用。
        - 如果仍有 1 至 3 个会影响方案方向的关键分支待确认，请直接输出一个 `<planask>...</planask>` 卡片（不要先用普通文本重复提问）：
          `<planask><title>标题</title><description>说明</description><question id="q1"><title>问题一</title><option id="a">选项A</option><option id="b">选项B</option></question></planask>`
        - 最多 3 个 `<question>`，每题单选且至少 2 个 `<option>`。
        - 方案完全确定后，请直接输出一个 `<plantodo>...</plantodo>` 块，内部使用简洁的 Markdown（首行 `# 目标标题` + 清晰的编号或列表实施步骤；内部不要嵌套额外 XML 标签，外部也不要再重复一遍普通文本计划）。
        - 用户点击「批准并开始实施」后，系统会自动将计划写入本对话的目标与任务清单并退出只读计划模式，随后你即可按任务清单逐步推进实施。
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
    val regex = Regex("""([A-Za-z_][A-Za-z0-9_\-]*)\s*=\s*"([^"]*)"""")
    regex.findAll(fragment).forEach { match ->
        result[match.groupValues[1]] = decodeXmlEntities(match.groupValues[2])
    }
    return result
}

private fun extractFirstTag(xml: String, tag: String): String {
    val regex = Regex("""<$tag\b[^>]*>([\s\S]*?)</$tag>""", RegexOption.IGNORE_CASE)
    return regex.find(xml)?.groupValues?.get(1)?.let(::decodeXmlEntities)?.trim().orEmpty()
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
    val questionRegex = Regex("""<question\b([^>]*)>([\s\S]*?)</question>""", RegexOption.IGNORE_CASE)
    val optionRegex = Regex("""<option\b([^>]*)>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
    questionRegex.findAll(body).forEachIndexed { qIdx, qMatch ->
        if (questions.size >= 3) return@forEachIndexed
        val qAttrs = parseAttributes(qMatch.groupValues[1])
        val qBody = qMatch.groupValues[2]
        val qTitle = extractFirstTag(qBody, "title")
        val options = mutableListOf<PlanAskOption>()
        optionRegex.findAll(qBody).forEachIndexed { oIdx, oMatch ->
            val oAttrs = parseAttributes(oMatch.groupValues[1])
            val label = decodeXmlEntities(oMatch.groupValues[2]).trim()
            if (label.isNotEmpty()) {
                val oid = oAttrs["id"]?.trim().takeUnless { it.isNullOrEmpty() } ?: "opt_${oIdx + 1}"
                options += PlanAskOption(id = oid, label = label)
            }
        }
        if (qTitle.isNotEmpty() && options.size >= 2) {
            val qid = qAttrs["id"]?.trim().takeUnless { it.isNullOrEmpty() } ?: "q${qIdx + 1}"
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
private fun NativePlanAskCard(
    parsed: ParsedPlanAsk,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = remember(context) {
        context.resources.configuration.locales[0].language.lowercase(Locale.ROOT).startsWith("en")
    }
    val fingerprint = remember(parsed.raw) { parsed.raw.hashCode().toString() }
    val selections = remember(fingerprint) { mutableStateMapOf<String, String>() }
    var customAnswer by remember(fingerprint) { mutableStateOf("") }
    var submitting by remember(fingerprint) { mutableStateOf(false) }
    var submitted by remember(fingerprint) { mutableStateOf(NativePlanModePlugin.isAskSubmitted(fingerprint)) }

    val allAnswered = parsed.questions.isNotEmpty() &&
        parsed.questions.all { q -> !selections[q.id].isNullOrBlank() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Quiz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(6.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = parsed.title.ifBlank { if (english) "Plan Clarification" else "计划确认" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when {
                            !parsed.closed -> if (english) "Generating questions…" else "正在生成确认问题…"
                            submitted -> if (english) "Answers submitted" else "已提交确认结果"
                            else -> parsed.description.ifBlank {
                                if (english) "Choose your preferences so the plan can be finalized."
                                else "请确认以下关键选项，便于生成最终实施计划。"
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
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.2.dp else 0.6.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !submitted && !submitting) {
                                        selections[question.id] = option.id
                                    },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                        style = MaterialTheme.typography.bodySmall,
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
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            enabled = !submitting && (allAnswered || customAnswer.isNotBlank()),
                            onClick = {
                                if (submitting || submitted) return@Button
                                submitting = true
                                scope.launch {
                                    try {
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
                                        val sentChatId = NativePlanModePlugin.dispatchMessageToActiveChat(context, reply)
                                        if (sentChatId != null) {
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
                            },
                        ) {
                            if (submitting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(if (english) "Submit Answers" else "提交确认")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativePlanTodoCard(
    parsed: ParsedPlanTodo,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = remember(context) {
        context.resources.configuration.locales[0].language.lowercase(Locale.ROOT).startsWith("en")
    }
    val fingerprint = remember(parsed.body) { parsed.body.hashCode().toString() }
    val extracted = remember(parsed.body, english) {
        extractPlanGoalAndTasks(
            markdown = parsed.body,
            fallbackGoal = if (english) "Execute approved plan" else "实施已批准计划",
        )
    }
    var expanded by remember(fingerprint) { mutableStateOf(true) }
    var busy by remember(fingerprint) { mutableStateOf(false) }
    var approved by remember(fingerprint) { mutableStateOf(NativePlanModePlugin.isPlanApproved(fingerprint)) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (approved) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            },
        ),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (approved) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (approved) Icons.Outlined.CheckCircle else Icons.Outlined.FactCheck,
                        contentDescription = null,
                        tint = if (approved) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(7.dp),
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
                        !parsed.closed -> if (english) "Drafting implementation plan…" else "正在起草实施计划…"
                        approved -> if (english) "Approved · synced to Goal & Tasks" else "已批准 · 已同步到目标与任务清单"
                        extracted.tasks.isNotEmpty() ->
                            if (english) "${extracted.tasks.size} steps ready · approve to start"
                            else "共 ${extracted.tasks.size} 个步骤 · 批准后自动写入工作台并开始实施"
                        else -> if (english) "Ready to approve & implement" else "计划已就绪 · 批准后开始实施"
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
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = parsed.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp),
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
                                    NativePlanModePlugin.updateCachedState(chatId, false)
                                    NativePlanModePlugin.markPlanApproved(fingerprint)
                                    approved = true

                                    val kickoff = if (english) {
                                        "Plan approved. Start implementation following the synced Goal & Tasks."
                                    } else {
                                        "已批准该计划，目标与任务清单已同步到工作台，请开始实施。"
                                    }
                                    NativePlanModePlugin.dispatchMessageToActiveChat(context, kickoff)
                                    Toast.makeText(
                                        context,
                                        if (english) "Plan synced to Workbench. Starting implementation." else "已同步到目标与任务清单，开始实施。",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    KiyoriLogger.e("NativePlanMode", "Failed to approve plan", e)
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
                                approved -> if (english) "Approved" else "已开始实施"
                                busy -> if (english) "Applying…" else "正在同步…"
                                else -> if (english) "Approve & Start" else "批准并开始实施"
                            }
                        )
                    }
                }
            }
        }
    }
}
