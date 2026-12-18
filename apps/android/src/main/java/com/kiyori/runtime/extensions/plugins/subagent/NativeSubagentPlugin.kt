package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.runtime.chat.hooks.PromptHookContext
import com.kiyori.runtime.chat.hooks.PromptHookMutation
import com.kiyori.runtime.chat.hooks.PromptHookRegistry
import com.kiyori.runtime.chat.hooks.SystemPromptComposeHook
import com.kiyori.runtime.chat.hooks.ToolPromptComposeHook
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private val toggleGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val chatToggleMutexes = ConcurrentHashMap<String, Mutex>()
    private val prefetchInFlight = ConcurrentHashMap.newKeySet<String>()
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
        ChatHistoryManager.onBeforeCascadeDeleteSubagents = { parentChatId, descendantIds ->
            appContext?.let { ctx ->
                SubagentRuntimeCoordinator.getInstance(ctx)
                    .stopSubtreeBeforeDeletion(parentChatId, descendantIds)
            }
        }
        ChatHistoryManager.onAfterCascadeDeleteSubagents = { deletedIds ->
            deletedIds.forEach { clearCachedState(it) }
            appContext?.let { ctx ->
                SubagentRuntimeCoordinator.getInstance(ctx)
                    .purgeRuntimeStateForDeletedChats(deletedIds)
            }
        }
        SubagentPermissionBridge.onChatTurnAdmitted = { chatId, receipt ->
            appContext?.let { ctx ->
                SubagentRuntimeCoordinator.getInstance(ctx)
                    .onExternalTurnAdmitted(chatId, receipt)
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
        SubagentPermissionBridge.foregroundApprovalPause = {
            val caller = com.kiyori.runtime.tools.ArtifactStorageAccess.currentChatId()
            appContext?.let { ctx ->
                caller?.let { SubagentRuntimeCoordinator.getInstance(ctx).pauseForForegroundApproval(it) }
            }
        }
        SubagentPermissionBridge.approvalOverrideHandler = { tool ->
            val ctx = appContext
            val callerChatId = com.kiyori.runtime.tools.ArtifactStorageAccess.currentChatId()
            if (ctx != null && !callerChatId.isNullOrBlank()) {
                SubagentRuntimeCoordinator.getInstance(ctx)
                    .evaluateApprovalOverride(callerChatId, tool)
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

    fun clearCachedState(chatId: String) {
        if (chatId.isBlank()) return
        stateCache.remove(chatId)
        toggleGenerations.remove(chatId)
        chatToggleMutexes.remove(chatId)
        notifyStateChanged()
    }

    fun getCachedSubagentModeEnabled(chatId: String?): Boolean? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        return stateCache[cid]
    }

    fun prefetchSubagentModeEnabledAsync(context: Context?, chatId: String?) {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return
        if (stateCache.containsKey(cid)) return
        val resolvedContext = context?.applicationContext ?: appContext ?: return
        if (!prefetchInFlight.add(cid)) return
        pluginScope.launch {
            try {
                val enabled = SubagentRepository(AppDatabase.getDatabase(resolvedContext))
                    .isSubagentModeEnabled(cid)
                stateCache.putIfAbsent(cid, enabled)
                notifyStateChanged()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.w(TAG, "Failed to prefetch subagent mode for $cid: ${error.message}")
            } finally {
                prefetchInFlight.remove(cid)
            }
        }
    }

    fun isSubagentModeEnabledSync(context: Context?, chatId: String?): Boolean {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return false
        stateCache[cid]?.let { return it }
        val resolvedContext = context?.applicationContext ?: appContext ?: return false
        return try {
            val enabled = runBlocking(Dispatchers.IO) {
                SubagentRepository(AppDatabase.getDatabase(resolvedContext))
                    .isSubagentModeEnabled(cid)
            }
            stateCache[cid] = enabled
            enabled
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            KiyoriLogger.e(TAG, "Failed to read subagent mode for $cid", error)
            false
        }
    }

    suspend fun setSubagentModeEnabled(context: Context, chatId: String, enabled: Boolean): Boolean {
        attachContext(context)
        val appCtx = context.applicationContext
        val generation = toggleGenerations.computeIfAbsent(chatId) { AtomicLong(0L) }.incrementAndGet()
        val mutex = chatToggleMutexes.computeIfAbsent(chatId) { Mutex() }
        return mutex.withLock {
            val repo = SubagentRepository(AppDatabase.getDatabase(appCtx))
            val ok = repo.setSubagentModeEnabled(chatId, enabled)
            val isLatest = toggleGenerations[chatId]?.get() == generation
            if (ok) {
                if (isLatest) {
                    stateCache[chatId] = enabled
                    notifyStateChanged()
                }
                // 新对话默认偏好与当前对话持久化分离，偏好写入失败不回滚已入库的对话开关。
                runCatching {
                    ApiPreferences.getInstance(appCtx).saveLastSubagentModeEnabled(enabled)
                }.onFailure { prefError ->
                    KiyoriLogger.w(TAG, "Saved subagent mode to Room but failed to update default preference: ${prefError.message}")
                }
            } else if (isLatest) {
                val persisted = runCatching { repo.isSubagentModeEnabled(chatId) }.getOrNull()
                if (persisted != null) stateCache[chatId] = persisted else stateCache.remove(chatId)
                notifyStateChanged()
            }
            ok
        }
    }

    fun toggleSubagentModeAsync(context: Context, chatId: String) {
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
                val repo = SubagentRepository(AppDatabase.getDatabase(appCtx))
                val ok = try {
                    repo.setSubagentModeEnabled(chatId, next)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    KiyoriLogger.e(TAG, "Failed to persist subagent mode toggle", error)
                    false
                }
                val isLatest = toggleGenerations[chatId]?.get() == generation
                if (ok) {
                    runCatching {
                        ApiPreferences.getInstance(appCtx).saveLastSubagentModeEnabled(next)
                    }.onFailure { prefError ->
                        KiyoriLogger.w(TAG, "Saved subagent mode to Room but failed to update default preference: ${prefError.message}")
                    }
                    if (isLatest && stateCache[chatId] != next) {
                        stateCache[chatId] = next
                        notifyStateChanged()
                    }
                } else if (isLatest) {
                    val persisted = runCatching { repo.isSubagentModeEnabled(chatId) }.getOrNull()
                    if (persisted != null) stateCache[chatId] = persisted else stateCache[chatId] = current
                    notifyStateChanged()
                }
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
            if (!usesChatPrompt(context)) return null
            val isBefore = context.stage == "before_compose_system_prompt"
            val isAfter = context.stage == "after_compose_system_prompt"
            if (!isBefore && !isAfter) return null
            val chatId = context.chatId?.takeIf { it.isNotBlank() } ?: return null
            val ctx = appContext ?: return null
            val (selfRecord, selfChat) = runCatching {
                runBlocking(Dispatchers.IO) {
                    val repo = SubagentRepository(AppDatabase.getDatabase(ctx))
                    val session = repo.getEffectiveSession(chatId)
                    session to session?.let { repo.getChat(chatId) }
                }
            }.getOrNull() ?: (null to null)

            if (isBefore) {
                val profile = selfRecord?.effectivePermissionProfile ?: return null
                return when (profile) {
                    SubagentPermissionProfile.NO_TOOLS ->
                        // 纯推理子智能体跳过全量工具、工作区与角色卡人设装配，将基线系统提示词体积压降 80%+。
                        PromptHookMutation(
                            systemPrompt = "",
                            metadata = mapOf("subagentLightweightWorker" to true),
                        )
                    SubagentPermissionProfile.READ_ONLY,
                    SubagentPermissionProfile.WORKSPACE_WRITE ->
                        // 只读与工作区协作子智能体跳过角色扮演人设与不可用包目录，仅保留必要工具与工作区规则。
                        PromptHookMutation(
                            metadata = mapOf("subagentLightweightWorker" to true),
                        )
                    SubagentPermissionProfile.FULL -> null
                }
            }

            val modeEnabled = isSubagentModeEnabledSync(ctx, chatId)
            if (!modeEnabled && selfRecord == null) return null

            val useEnglish = context.useEnglish ?: isEnglishUi(ctx)
            val maxDepth = runCatching {
                runBlocking(Dispatchers.IO) { ApiPreferences.getInstance(ctx).getSubagentMaxDepth() }
            }.getOrDefault(ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH)
            val allowNestedGlobal = runCatching {
                runBlocking(Dispatchers.IO) { ApiPreferences.getInstance(ctx).isSubagentAllowNestedDelegation() }
            }.getOrDefault(ApiPreferences.DEFAULT_SUBAGENT_ALLOW_NESTED_DELEGATION)
            val currentDepth = selfRecord?.depth ?: 0
            val canSpawnMore = modeEnabled && currentDepth < maxDepth &&
                (selfRecord == null || allowNestedGlobal)

            val sections = mutableListOf<String>()
            if (selfRecord != null) {
                val isLinuxWorkspace = WorkspaceEnvironment.isLinux(selfChat?.workspaceEnv) &&
                    !selfChat?.workspace.isNullOrBlank()
                sections += buildSubagentIdentityPrompt(
                    profile = selfRecord.effectivePermissionProfile,
                    canSpawnMore = canSpawnMore && selfRecord.effectivePermissionProfile != SubagentPermissionProfile.NO_TOOLS,
                    useEnglish = useEnglish,
                    isLinuxWorkspace = isLinuxWorkspace,
                )
            }
            if (canSpawnMore && selfRecord?.effectivePermissionProfile != SubagentPermissionProfile.NO_TOOLS) {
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

            val (selfRecord, modeEnabled, maxDepth, allowNestedGlobal, modelSelectionEnabled, toolsEnabled) = runCatching {
                runBlocking(Dispatchers.IO) {
                    val repo = SubagentRepository(AppDatabase.getDatabase(ctx))
                    val prefs = ApiPreferences.getInstance(ctx)
                    Sext(
                        repo.getEffectiveSession(chatId),
                        repo.isSubagentModeEnabled(chatId),
                        prefs.getSubagentMaxDepth(),
                        prefs.isSubagentAllowNestedDelegation(),
                        prefs.isSubagentModelSelectionEnabled(),
                        prefs.enableToolsFlow.first(),
                    )
                }
            }.getOrNull() ?: return null

            stateCache[chatId] = modeEnabled
            var tools = context.availableTools

            val effectiveProfile = when {
                selfRecord == null -> null
                !toolsEnabled -> SubagentPermissionProfile.NO_TOOLS
                else -> selfRecord.effectivePermissionProfile
            }
            val allowedTools = selfRecord?.parsedAllowedTools.orEmpty()
            val deniedTools = selfRecord?.parsedDeniedTools.orEmpty()
            val currentDepth = selfRecord?.depth ?: 0
            val allowDelegation = modeEnabled && currentDepth < maxDepth &&
                (selfRecord == null || allowNestedGlobal)

            fun isToolAllowedForSelf(name: String): Boolean {
                if (name in deniedTools) return false
                if (allowedTools.isNotEmpty() && name !in allowedTools) return false
                return when (effectiveProfile) {
                    null -> true
                    else -> SubagentToolCatalog.isAllowedByProfile(
                        toolName = name,
                        profile = effectiveProfile,
                        allowDelegation = allowDelegation,
                    )
                }
            }

            if (effectiveProfile != null) {
                tools = tools.filter { item ->
                    val name = item["name"]?.toString()?.trim().orEmpty()
                    isToolAllowedForSelf(name)
                }
            }

            if (modeEnabled && toolsEnabled && effectiveProfile != SubagentPermissionProfile.NO_TOOLS &&
                (selfRecord == null || allowDelegation)
            ) {
                val useEnglish = context.useEnglish ?: isEnglishUi(ctx)
                val subagentPrompts = SubagentToolSchemas.buildToolPrompts(
                    useEnglish = useEnglish,
                    canSpawnChildren = allowDelegation,
                    includeModelListing = modelSelectionEnabled,
                ).filter { prompt -> isToolAllowedForSelf(prompt.name) }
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

    private data class Sext<A, B, C, D, E, F>(val a: A, val b: B, val c: C, val d: D, val e: E, val f: F)

    private fun buildOrchestrationPrompt(useEnglish: Boolean): String {
        return if (useEnglish) {
            """
            [Subagent Mode Enabled]
            You can delegate independent, multi-part, or exploratory subtasks to isolated subagents:
            - Prefer issuing multiple `spawn_subagent` calls in the SAME turn when subtasks are independent — they execute in parallel automatically.
            - Use `fork_subagent` only when the subtask genuinely needs the existing conversation history as context (pass `context_brief` if summarizing findings from the current unclosed turn); otherwise use `spawn_subagent` for a clean, focused context.
            - Assign the least-privilege `permission_profile` per subtask: `no_tools` (pure reasoning/math/writing), `read_only` (code audit/research), `workspace_write` (bound workspace files only, no shell), or `full` (inherit all enabled tools). You can also narrow tools with `allowed_tools`/`denied_tools`.
            - All subagents are continuable by default (`message_subagent` supports `on_busy="reject" | "wait" | "interrupt_and_send"`).
            - Use `wait=true` (default) when you need the results before continuing; use `wait=false` for background work and collect later with `check_subagent`.
            - Do NOT spawn subagents for trivial single-step lookups or simple direct answers. Synthesize subagent outputs cleanly for the user.
            """.trimIndent()
        } else {
            """
            [子智能体模式已开启]
            你可以将可并行、上下文较重或相对独立的子任务委派给隔离的子智能体协同完成：
            - 当存在多个相互独立的调研、模块分析或对比任务时，优先在**同一回合内**并发发出多个 `spawn_subagent` 调用，运行时会自动并行调度并汇总结果。
            - 仅当子任务明确依赖当前对话既有背景时使用 `fork_subagent`（如需传递本轮刚获得的未闭合结论，可附带 `context_brief`）；否则优先使用 `spawn_subagent` 以保持清爽聚焦的独立上下文。
            - 按最小权限原则为子智能体按需配置 `permission_profile`：`no_tools`（纯推理/数学/文稿）、`read_only`（只读代码审计与检索）、`workspace_write`（绑定工作区内文件编辑，不含终端）、`full`（继承全部工具）；也可用 `allowed_tools` / `denied_tools` 精细收窄。
            - 所有子智能体默认可续聊（后续可通过 `message_subagent` 追问，支持 `on_busy="reject" | "wait" | "interrupt_and_send"`，用户也可直接进入子对话继续交流）。
            - 需要汇总后再继续主线时使用 `wait=true`（默认）；需要后台推进时传 `wait=false`，稍后用 `check_subagent` 查收或 `interrupt_subagent` 中止。
            - 简单直接的单步问答或单文件读取请直接完成，不要滥用子智能体。拿到子智能体结果后请为最终用户提炼清晰的综合结论。
            """.trimIndent()
        }
    }

    /**
     * 严格字节级静态的子智能体系统身份模板：
     * - 不包含任何 per-subagent 动态字段（subagent_id / parent_chat_id / taskLabel / workspacePath），
     *   保证并发派发的同档位子智能体 100% 共享远端 Prompt Cache 前缀；
     * - 动态任务元数据由 [buildSubagentContextHeader] 注入首条用户消息头部。
     */
    internal fun buildSubagentIdentityPrompt(
        taskLabel: String = "",
        profile: SubagentPermissionProfile,
        canSpawnMore: Boolean,
        useEnglish: Boolean,
        workspacePath: String? = null,
        workspaceEnv: String? = null,
        subagentId: String? = null,
        parentChatId: String? = null,
        depth: Int? = null,
        modeWire: String? = null,
        isLinuxWorkspace: Boolean = WorkspaceEnvironment.isLinux(workspaceEnv) && !workspacePath.isNullOrBlank(),
    ): String {
        @Suppress("UNUSED_EXPRESSION")
        taskLabel
        @Suppress("UNUSED_EXPRESSION")
        subagentId
        @Suppress("UNUSED_EXPRESSION")
        parentChatId
        @Suppress("UNUSED_EXPRESSION")
        depth
        @Suppress("UNUSED_EXPRESSION")
        modeWire
        return if (useEnglish) {
            buildString {
                appendLine("[Subagent Execution Role]")
                appendLine("You are a dedicated subagent spawned by the parent conversation to complete the scoped task described in [Subagent Context].")
                appendLine("Stay tightly focused on the assigned scope and return a clear, evidence-based, concise final result for the parent agent.")
                when (profile) {
                    SubagentPermissionProfile.NO_TOOLS -> {
                        appendLine("PERMISSION PROFILE (no_tools): Pure-reasoning mode — ALL tools are disabled. Solve and verify purely by reasoning.")
                        appendLine("STRICT NO-TOOL RULE: Do NOT emit any tool-call XML, <invoke>, <tool_...>, or simulated tool output tags, even if earlier system instructions mention tool formats.")
                    }
                    SubagentPermissionProfile.READ_ONLY -> {
                        appendLine("PERMISSION PROFILE (read_only): You are restricted to read-only inspection and analysis tools; do not attempt to modify files or execute destructive commands.")
                        appendLine("EFFICIENCY RULE: Batch independent read-only tool calls in the SAME turn (prefer parallel calls and targeted find_files / grep_code / grep_context over step-by-step directory listing). Stop exploring as soon as you have verified facts and deliver your final answer.")
                    }
                    SubagentPermissionProfile.WORKSPACE_WRITE -> {
                        appendLine("PERMISSION PROFILE (workspace_write): Use absolute paths to read and edit files strictly inside the bound workspace path specified in [Subagent Context]. Shell commands and device automation are unavailable.")
                        appendLine("EFFICIENCY RULE: Batch independent read-only lookups in parallel in the SAME turn (prefer find_files / grep_code / grep_context over sequential list_files) before applying focused edits.")
                        if (isLinuxWorkspace) {
                            appendLine("BOUND LINUX WORKSPACE: Pass environment=\"linux\" explicitly on every file tool call and keep all absolute paths inside the bound workspace directory.")
                        }
                    }
                    SubagentPermissionProfile.FULL -> {
                        appendLine("PERMISSION PROFILE (full): You inherit the parent conversation's enabled tools subject to user approval policy.")
                        appendLine("EFFICIENCY RULE: Batch independent read-only tool calls in the SAME turn and prefer targeted search tools (find_files / grep_code / grep_context) to minimize round-trips.")
                    }
                }
                if (!canSpawnMore) {
                    appendLine("Delegation disabled or depth limit reached: complete this task directly without spawning further subagents.")
                }
                appendLine("CAPABILITY GAP RULE: If a required tool is unavailable or rejected by permission/sandbox policy, NEVER attempt workarounds (such as creating directories instead of files) or spawn child agents—stop immediately and report the exact missing capability to the parent.")
            }.trimEnd()
        } else {
            buildString {
                appendLine("[子智能体执行身份]")
                appendLine("你是父对话派出的专属子智能体，负责聚焦完成 [Subagent Context] 中指定的任务。")
                appendLine("请围绕目标高效执行，并在最终回答中给出结构清晰、有事实依据的结论，方便父智能体与用户直接采用。")
                when (profile) {
                    SubagentPermissionProfile.NO_TOOLS -> {
                        appendLine("权限档位（纯推理 / no_tools）：当前任务已完全禁用所有工具，请直接基于推理完成分析与回答。")
                        appendLine("严格无工具规范：严禁输出任何工具调用 XML、`<invoke>`、`<tool_...>` 或伪造工具结果标签，即便前文系统提示词包含工具格式说明也一律忽略。")
                    }
                    SubagentPermissionProfile.READ_ONLY -> {
                        appendLine("权限档位（只读探索 / read_only）：你仅可使用读取、检索与分析类工具，请勿尝试修改文件或执行副作用命令。")
                        appendLine("高效批处理规范：同一回合内优先并发调用多个互不依赖的只读工具，优先使用 find_files / grep_code / grep_context 精准定位，避免逐层串行 list_files；证据足够时立即收敛输出最终结论。")
                    }
                    SubagentPermissionProfile.WORKSPACE_WRITE -> {
                        appendLine("权限档位（工作区协作 / workspace_write）：请使用绝对路径读取、编辑与创建 [Subagent Context] 中绑定工作区内的文件（如 create_file / edit_file），严禁越出工作区或执行系统提权操作。")
                        appendLine("高效批处理规范：先在同一回合内并发调用只读检索工具（优先 find_files / grep_code / grep_context）摸清上下文，再集中完成精准修改。")
                        if (isLinuxWorkspace) {
                            appendLine("Linux 工作区环境约束：调用文件工具时必须显式传入 environment=\"linux\"，且所有绝对路径均须位于绑定工作区目录内。")
                        }
                    }
                    SubagentPermissionProfile.FULL -> {
                        appendLine("权限档位（继承完全权限 / full）：继承主对话当前启用的工具能力，并受用户审批策略约束。")
                        appendLine("高效批处理规范：同一回合内优先并发调用多个互不依赖的只读工具，优先使用 find_files / grep_code / grep_context 减少无效轮次。")
                    }
                }
                if (!canSpawnMore) {
                    appendLine("当前未开启向下委派或已达深度上限：请直接独立完成本任务，不要尝试派生下级子智能体。")
                }
                appendLine("能力缺口即刻回报原则：若所需工具不在当前工具列表中，或遭遇权限/工作区沙箱拒绝，严禁尝试变通绕过（如用建目录替代建文件），请立即停止并如实向父对话回报缺失的能力。")
            }.trimEnd()
        }
    }

    /**
     * 构造注入子智能体首条 User 消息头部的轻量动态元数据块（保护 System Prompt 前缀缓存不被动态 ID 击穿）。
     */
    internal fun buildSubagentContextHeader(
        subagentId: String,
        parentChatId: String,
        depth: Int,
        modeWire: String,
        profile: SubagentPermissionProfile,
        taskLabel: String,
        workspacePath: String? = null,
        workspaceEnv: String? = null,
    ): String {
        val isLinux = WorkspaceEnvironment.isLinux(workspaceEnv) && !workspacePath.isNullOrBlank()
        val metaParts = buildList {
            add("subagent_id=$subagentId")
            add("parent_chat_id=$parentChatId")
            add("depth=$depth")
            add("mode=$modeWire")
            add("profile=${profile.wire}")
            if (profile == SubagentPermissionProfile.WORKSPACE_WRITE || profile == SubagentPermissionProfile.FULL) {
                workspacePath?.takeIf { it.isNotBlank() }?.let { path ->
                    add("workspace=$path")
                    add("environment=${if (isLinux) "linux" else "android"}")
                }
            }
        }
        return buildString {
            appendLine("[Subagent Context]")
            appendLine("Metadata: ${metaParts.joinToString(" | ")}")
            appendLine("Task: $taskLabel")
            if (profile == SubagentPermissionProfile.WORKSPACE_WRITE && isLinux && !workspacePath.isNullOrBlank()) {
                appendLine("Linux Workspace Rule: Always pass environment=\"linux\" on file tools and keep all absolute paths inside \"$workspacePath\".")
            }
        }.trimEnd()
    }
}
