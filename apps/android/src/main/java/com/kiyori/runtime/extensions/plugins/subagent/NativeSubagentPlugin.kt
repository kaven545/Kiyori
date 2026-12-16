package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.chat.hooks.PromptHookContext
import com.kiyori.runtime.chat.hooks.PromptHookMutation
import com.kiyori.runtime.chat.hooks.PromptHookRegistry
import com.kiyori.runtime.chat.hooks.SystemPromptComposeHook
import com.kiyori.runtime.chat.hooks.ToolPromptComposeHook
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 原生子智能体模式（Subagent Mode）插件：
 * - 唯一开关持久化在 Room `chats.subagentModeEnabled`，新对话继承 `ApiPreferences.LAST_SUBAGENT_MODE_ENABLED`；
 * - 仅在开启时通过 `SystemPromptComposeHook` 注入字节级稳定的编排指南（保护 Prompt Cache）
 *   并通过 `ToolPromptComposeHook` 向 XML / Native Tool Call 按深度和模型策略按需暴露子智能体工具；
 * - 若当前会话属于 `read_only=true` 的只读子智能体，同步过滤非只读工具，确保协议与运行时双保险。
 */
object NativeSubagentPlugin : OperitPlugin {
    override val id: String = "builtin.native.subagent"

    const val TOGGLE_ID = "subagent_mode"

    private const val TAG = "NativeSubagentPlugin"

    private val installed = AtomicBoolean(false)
    private val stateCache = ConcurrentHashMap<String, Boolean>()
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var stateChangedListener: (() -> Unit)? = null

    fun currentAppContext(): Context? = appContext

    fun attachContext(context: Context) {
        val ctx = context.applicationContext
        val firstAttach = appContext == null
        appContext = ctx
        if (firstAttach) {
            pluginScope.launch {
                val coordinator = SubagentRuntimeCoordinator.getInstance(ctx)
                coordinator.reconcileStaleOnStartup()
                coordinator.startExternalTurnMonitor()
            }
        }
    }

    fun setOnStateChangedListener(listener: (() -> Unit)?) {
        stateChangedListener = listener
    }

    private fun notifyStateChanged() {
        stateChangedListener?.invoke()
    }

    override fun register() {
        if (!installed.compareAndSet(false, true)) return
        PromptHookRegistry.registerSystemPromptComposeHook(subagentSystemPromptHook)
        PromptHookRegistry.registerToolPromptComposeHook(subagentToolPromptHook)
        ChatHistoryManager.onBeforeCascadeDeleteSubagents = { parentChatId, _ ->
            appContext?.let { ctx ->
                SubagentRuntimeCoordinator.getInstance(ctx).cancelSubtree(parentChatId)
            }
        }
        SubagentPermissionBridge.backgroundApprovalHandler = { tool, desc ->
            val ctx = appContext
            val callerChatId = com.kiyori.runtime.tools.ArtifactStorageAccess.currentChatId()
            if (ctx != null && !callerChatId.isNullOrBlank()) {
                val coordinator = SubagentRuntimeCoordinator.getInstance(ctx)
                if (coordinator.isManagedBackgroundSubagent(callerChatId)) {
                    coordinator.requestBackgroundApproval(callerChatId, tool, desc)
                } else {
                    null
                }
            } else {
                null
            }
        }
    }

    fun updateCachedState(chatId: String, enabled: Boolean) {
        if (chatId.isBlank()) return
        stateCache[chatId] = enabled
        notifyStateChanged()
    }

    fun isSubagentModeEnabledSync(context: Context?, chatId: String?): Boolean {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return false
        stateCache[cid]?.let { return it }
        val resolvedContext = context?.applicationContext ?: appContext ?: return false
        return runCatching {
            val enabled = runBlocking(Dispatchers.IO) {
                SubagentRepository(AppDatabase.getDatabase(resolvedContext))
                    .isSubagentModeEnabled(cid)
            }
            stateCache[cid] = enabled
            enabled
        }.getOrDefault(false)
    }

    suspend fun setSubagentModeEnabled(context: Context, chatId: String, enabled: Boolean): Boolean {
        attachContext(context)
        val appCtx = context.applicationContext
        val repo = SubagentRepository(AppDatabase.getDatabase(appCtx))
        repo.setSubagentModeEnabled(chatId, enabled)
        runCatching {
            ApiPreferences.getInstance(appCtx).saveLastSubagentModeEnabled(enabled)
        }
        stateCache[chatId] = enabled
        notifyStateChanged()
        return true
    }

    fun toggleSubagentModeAsync(context: Context, chatId: String) {
        attachContext(context)
        val current = isSubagentModeEnabledSync(context, chatId)
        val next = !current
        stateCache[chatId] = next
        notifyStateChanged()
        pluginScope.launch {
            runCatching {
                setSubagentModeEnabled(context, chatId, next)
            }.onFailure { error ->
                KiyoriLogger.e(TAG, "Failed to persist subagent mode toggle", error)
                stateCache[chatId] = current
                notifyStateChanged()
            }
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

    private val subagentSystemPromptHook = object : SystemPromptComposeHook {
        override val id: String = "native.subagent.system_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            if (context.stage != "after_compose_system_prompt" || !usesChatPrompt(context)) return null
            val chatId = context.chatId?.takeIf { it.isNotBlank() } ?: return null
            val ctx = appContext ?: return null
            val selfRecord = runCatching {
                runBlocking(Dispatchers.IO) {
                    SubagentRepository(AppDatabase.getDatabase(ctx)).getSubagent(chatId)
                }
            }.getOrNull()
            val modeEnabled = isSubagentModeEnabledSync(ctx, chatId)
            if (!modeEnabled && selfRecord == null) return null

            val useEnglish = context.useEnglish ?: isEnglishUi(ctx)
            val maxDepth = runCatching {
                runBlocking(Dispatchers.IO) { ApiPreferences.getInstance(ctx).getSubagentMaxDepth() }
            }.getOrDefault(ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH)
            val currentDepth = selfRecord?.depth ?: 0
            val canSpawnMore = modeEnabled && currentDepth < maxDepth

            val sections = mutableListOf<String>()
            if (selfRecord != null) {
                sections += buildSubagentIdentityPrompt(
                    taskLabel = selfRecord.taskLabel,
                    readOnly = selfRecord.readOnlyTools,
                    canSpawnMore = canSpawnMore,
                    useEnglish = useEnglish,
                )
            }
            if (canSpawnMore) {
                sections += buildOrchestrationPrompt(useEnglish = useEnglish)
            }
            if (sections.isEmpty()) return null

            val base = context.systemPrompt.orEmpty().trim()
            val extra = sections.joinToString("\n\n")
            val merged = if (base.isEmpty()) extra else "$base\n\n$extra"
            return PromptHookMutation(systemPrompt = merged)
        }
    }

    private val subagentToolPromptHook = object : ToolPromptComposeHook {
        override val id: String = "native.subagent.tool_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            val isNativeStage = context.stage == "filter_tool_call_tools"
            val isXmlStage = context.stage == "before_compose_tool_prompt"
            if (!isNativeStage && !isXmlStage) return null
            if (!usesChatPrompt(context)) return null

            val chatId = context.chatId?.takeIf { it.isNotBlank() } ?: return null
            val ctx = appContext ?: return null

            val (selfRecord, modeEnabled, maxDepth, modelSelectionEnabled) = runCatching {
                runBlocking(Dispatchers.IO) {
                    val repo = SubagentRepository(AppDatabase.getDatabase(ctx))
                    val prefs = ApiPreferences.getInstance(ctx)
                    Quad(
                        repo.getSubagent(chatId),
                        repo.isSubagentModeEnabled(chatId),
                        prefs.getSubagentMaxDepth(),
                        prefs.isSubagentModelSelectionEnabled(),
                    )
                }
            }.getOrNull() ?: return null

            stateCache[chatId] = modeEnabled
            var tools = context.availableTools

            // 若当前是只读子智能体，协议层直接过滤非只读工具。
            if (selfRecord?.readOnlyTools == true) {
                tools = tools.filter { item ->
                    val name = item["name"]?.toString()?.trim().orEmpty()
                    name in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS
                }
            }

            if (modeEnabled) {
                val useEnglish = context.useEnglish ?: isEnglishUi(ctx)
                val currentDepth = selfRecord?.depth ?: 0
                val canSpawn = currentDepth < maxDepth
                val subagentPrompts = SubagentToolSchemas.buildToolPrompts(
                    useEnglish = useEnglish,
                    canSpawnChildren = canSpawn,
                    includeModelListing = modelSelectionEnabled,
                ).filter { prompt ->
                    selfRecord?.readOnlyTools != true ||
                        prompt.name in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS
                }
                val existingNames = tools.mapNotNull { it["name"]?.toString()?.trim() }.toSet()
                val toAppend = SubagentToolSchemas.toPromptHookItems(
                    tools = subagentPrompts.filter { it.name !in existingNames },
                    useEnglish = useEnglish,
                )
                if (toAppend.isNotEmpty()) {
                    tools = tools + toAppend
                }
            }

            return if (tools !== context.availableTools) {
                PromptHookMutation(availableTools = tools)
            } else {
                null
            }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun buildOrchestrationPrompt(useEnglish: Boolean): String {
        return if (useEnglish) {
            """
            [Subagent Mode Enabled]
            You can delegate independent, multi-part, or exploratory subtasks to isolated subagents:
            - Prefer issuing multiple `spawn_subagent` calls in the SAME turn when subtasks are independent — they execute in parallel automatically.
            - Use `fork_subagent` only when the subtask genuinely needs the existing conversation history as context (pass `context_brief` if summarizing findings from the current unclosed turn); otherwise use `spawn_subagent` for a clean, focused context.
            - Choose `mode="one_shot"` (default) for self-contained lookups/reviews, and `mode="continuable"` when you expect iterative follow-ups via `message_subagent` (supports `on_busy="reject" | "wait" | "interrupt_and_send"`).
            - Use `wait=true` (default) when you need the results before continuing; use `wait=false` for background work and collect later with `check_subagent`.
            - Do NOT spawn subagents for trivial single-step lookups or simple direct answers. Synthesize subagent outputs cleanly for the user.
            """.trimIndent()
        } else {
            """
            [子智能体模式已开启]
            你可以将可并行、上下文较重或相对独立的子任务委派给隔离的子智能体协同完成：
            - 当存在多个相互独立的调研、模块分析或对比任务时，优先在**同一回合内**并发发出多个 `spawn_subagent` 调用，运行时会自动并行调度并汇总结果。
            - 仅当子任务明确依赖当前对话既有背景时使用 `fork_subagent`（如需传递本轮刚获得的未闭合结论，可附带 `context_brief`）；否则优先使用 `spawn_subagent` 以保持清爽聚焦的独立上下文。
            - 一次性检索/审阅/验证默认使用 `mode="one_shot"`；需要多轮跟进或可能由用户继续追问的专项负责人使用 `mode="continuable"`（后续可通过 `message_subagent` 续发指令，支持 `on_busy="reject" | "wait" | "interrupt_and_send"`）。
            - 需要汇总后再继续主线时使用 `wait=true`（默认）；需要后台推进时传 `wait=false`，稍后用 `check_subagent` 查收或 `interrupt_subagent` 中止。
            - 简单直接的单步问答或单文件读取请直接完成，不要滥用子智能体。拿到子智能体结果后请为最终用户提炼清晰的综合结论。
            """.trimIndent()
        }
    }

    private fun buildSubagentIdentityPrompt(
        taskLabel: String,
        readOnly: Boolean,
        canSpawnMore: Boolean,
        useEnglish: Boolean,
    ): String {
        return if (useEnglish) {
            buildString {
                appendLine("[Subagent Execution Role]")
                appendLine("You are a dedicated subagent spawned for the scoped task: \"$taskLabel\".")
                appendLine("Stay focused on this task and return a clear, evidence-based, concise final result for the parent agent.")
                if (readOnly) {
                    appendLine("READ-ONLY CONSTRAINT: You are restricted to read-only inspection and analysis tools; do not attempt to modify files or execute destructive commands.")
                }
                if (!canSpawnMore) {
                    appendLine("Delegation depth limit reached: complete this task directly without spawning further subagents.")
                }
            }.trimEnd()
        } else {
            buildString {
                appendLine("[子智能体执行身份]")
                appendLine("你是从父对话派出的专属子智能体，负责聚焦完成任务：「$taskLabel」。")
                appendLine("请围绕本任务高效执行，并在最终回答中给出结构清晰、有事实依据的结论，方便父智能体与用户直接采用。")
                if (readOnly) {
                    appendLine("只读约束：你当前处于只读模式，仅可使用读取、检索与分析类工具，请勿尝试修改文件或执行副作用命令。")
                }
                if (!canSpawnMore) {
                    appendLine("已达最大委派深度：请直接完成本任务，不再向下派发新的子智能体。")
                }
            }.trimEnd()
        }
    }
}
