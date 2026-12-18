package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.data.model.AITool
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.platform.storage.WorkspaceEnvironment
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * 工具能力分类元数据（单一事实源，杜绝手写字符串白名单漂移）。
 */
enum class ToolAccessClass {
    READ_ONLY_LOCAL,
    READ_ONLY_NETWORK,
    WORKSPACE_MUTATION,
    SUBAGENT_ORCHESTRATION,
    SYSTEM_PRIVILEGED,
    EXTERNAL_PACKAGE,
}

/**
 * 全量注册工具能力目录：严格对齐 `FileSystemToolRegistrations`、`BrowserAndWebToolRegistrations`、
 * `SettingsAndAiToolRegistrations`、`MediaAndToolboxToolRegistrations`、`SystemAndUiToolRegistrations`、
 * `SubagentToolNames` 与 `MemoryLibraryPlugin`。
 */
object SubagentToolCatalog {

    val READ_ONLY_LOCAL_TOOLS: Set<String> = setOf(
        // 文件与目录只读检索
        "get_artifact_paths",
        "list_files",
        "read_file",
        "read_file_part",
        "read_file_full",
        "read_file_binary",
        "file_exists",
        "find_files",
        "file_info",
        "grep_code",
        "grep_context",
        // 计算与媒体探测
        "calculate",
        "ffmpeg_info",
        "ffmpeg_probe",
        // 记忆只读检索
        "query_memory",
        "get_memory_by_title",
    )

    val READ_ONLY_NETWORK_TOOLS = setOf("visit_web")

    val PATH_SCOPED_FILE_TOOLS = setOf(
        "create_file",
        "edit_file",
        "write_file",
        "write_file_binary",
        "apply_file",
        "make_directory",
        "move_file",
        "copy_file",
        "delete_file",
        "zip_files",
        "unzip_files",
        "download_file",
    )

    val WORKSPACE_MUTATION_TOOLS = PATH_SCOPED_FILE_TOOLS + "manage_conversation_plan"

    val ORCHESTRATION_TOOLS: Set<String> = SubagentToolNames.ALL

    val SYSTEM_PRIVILEGED_TOOLS: Set<String> = setOf(
        "execute_shell",
        "create_terminal_session",
        "execute_in_terminal_session",
        "execute_in_terminal_session_streaming",
        "execute_hidden_terminal_command",
        "close_terminal_session",
        "input_in_terminal_session",
        "get_terminal_session_screen",
        "open_file",
        "share_file",
    )

    /** 在 read_only 档位默认暴露的只读工具（不含编排工具，编排由 allowDelegation 独立控制） */
    val READ_ONLY_BASE_TOOLS: Set<String> =
        READ_ONLY_LOCAL_TOOLS + READ_ONLY_NETWORK_TOOLS

    /** 在 workspace_write 档位默认暴露的协作工具（含 create_file，严格剔除 execute_shell） */
    val WORKSPACE_WRITE_BASE_TOOLS: Set<String> =
        READ_ONLY_BASE_TOOLS + WORKSPACE_MUTATION_TOOLS


    fun classify(toolName: String): ToolAccessClass {
        val name = toolName.trim()
        return when {
            name in ORCHESTRATION_TOOLS -> ToolAccessClass.SUBAGENT_ORCHESTRATION
            name in READ_ONLY_LOCAL_TOOLS -> ToolAccessClass.READ_ONLY_LOCAL
            name in READ_ONLY_NETWORK_TOOLS -> ToolAccessClass.READ_ONLY_NETWORK
            name in WORKSPACE_MUTATION_TOOLS -> ToolAccessClass.WORKSPACE_MUTATION
            name in SYSTEM_PRIVILEGED_TOOLS -> ToolAccessClass.SYSTEM_PRIVILEGED
            name == "use_package" || name == "package_proxy" || name.contains(':') ->
                ToolAccessClass.EXTERNAL_PACKAGE
            else -> ToolAccessClass.SYSTEM_PRIVILEGED
        }
    }

    fun isAllowedByProfile(
        toolName: String,
        profile: SubagentPermissionProfile,
        allowDelegation: Boolean,
    ): Boolean {
        val name = toolName.trim()
        if (name.isEmpty()) return false
        if (name in ORCHESTRATION_TOOLS) {
            if (!allowDelegation || profile == SubagentPermissionProfile.NO_TOOLS) return false
            return profile != SubagentPermissionProfile.READ_ONLY ||
                (name != SubagentToolNames.MESSAGE && name != SubagentToolNames.INTERRUPT)
        }
        return when (profile) {
            SubagentPermissionProfile.NO_TOOLS -> false
            SubagentPermissionProfile.READ_ONLY -> name in READ_ONLY_BASE_TOOLS
            SubagentPermissionProfile.WORKSPACE_WRITE -> name in WORKSPACE_WRITE_BASE_TOOLS
            SubagentPermissionProfile.FULL -> true
        }
    }

}

/**
 * 可重放、纯函数的子智能体派发权限与工作区前置决策结果。
 * 统一服务于派发前校验、同步/异步返回 JSON、审计日志与 UI 展示。
 */
data class SubagentDispatchDecision(
    val requestedProfile: SubagentPermissionProfile,
    val requestedProfileSource: String,
    val effectiveProfile: SubagentPermissionProfile,
    val restrictionReasons: List<String>,
    val workspaceCheck: String,
    val mergedAllowedTools: List<String>,
    val mergedDeniedTools: List<String>,
    val effectiveTools: List<String> = emptyList(),
    val unknownTools: List<String> = emptyList(),
    val rejection: SubagentGuardrailTrip? = null,
)

object SubagentDispatchPolicyResolver {
    const val SOURCE_EXPLICIT = "explicit"
    const val SOURCE_DEFAULT = "default_preference"

    const val REASON_LEGACY_READ_ONLY = "legacy_read_only"
    const val REASON_PARENT_PLAN_MODE = "parent_plan_mode"
    const val REASON_PARENT_SESSION_CEILING = "parent_session_ceiling"
    const val REASON_GLOBAL_TOOLS_DISABLED = "global_tools_disabled"
    const val REASON_EMPTY_ALLOWED_INTERSECTION = "empty_allowed_intersection"

    const val WORKSPACE_NOT_REQUIRED = "not_required"
    const val WORKSPACE_SKIPPED_AFTER_RESTRICTION = "skipped_after_restriction"
    const val WORKSPACE_MISSING = "missing"
    const val WORKSPACE_BOUND = "bound"

    const val STOP_MISSING_WORKSPACE = "missing_workspace"
    const val STOP_REQUIRED_CAPABILITY_UNAVAILABLE = "required_capability_unavailable"

    fun resolve(
        requestedPermissionProfile: SubagentPermissionProfile?,
        defaultPermissionProfile: SubagentPermissionProfile,
        legacyReadOnly: Boolean,
        parentPlanModeEnabled: Boolean,
        parentSessionProfile: SubagentPermissionProfile?,
        toolsGloballyEnabled: Boolean,
        parentWorkspace: String?,
        requestedAllowedTools: List<String>? = null,
        parentAllowedTools: Set<String> = emptySet(),
        requestedDeniedTools: List<String>? = null,
        parentDeniedTools: Set<String> = emptySet(),
        allowDelegation: Boolean = false,
        requireRequestedProfile: Boolean = false,
        requiredTools: List<String> = emptyList(),
        availableTools: Set<String> = emptySet(),
    ): SubagentDispatchDecision {
        val requested = requestedPermissionProfile ?: defaultPermissionProfile
        val source = if (requestedPermissionProfile != null) SOURCE_EXPLICIT else SOURCE_DEFAULT
        var effective = requested
        val reasons = mutableListOf<String>()

        if (legacyReadOnly) {
            val next = effective.intersect(SubagentPermissionProfile.READ_ONLY)
            if (next != effective || requested.rank > SubagentPermissionProfile.READ_ONLY.rank) {
                reasons += REASON_LEGACY_READ_ONLY
            }
            effective = next
        }
        // NativePlanModePlugin 已取消硬性只读工具锁，工具安全统一由用户工具权限与 permission_profile / 工作区沙箱把关；
        // 因此父对话开启计划模式不再单边强降子智能体权限，保持父子能力模型一致。
        @Suppress("UNUSED_EXPRESSION")
        parentPlanModeEnabled
        if (parentSessionProfile != null) {
            val next = effective.intersect(parentSessionProfile)
            if (next != effective || requested.rank > parentSessionProfile.rank) {
                reasons += REASON_PARENT_SESSION_CEILING
            }
            effective = next
        }
        if (!toolsGloballyEnabled) {
            if (effective != SubagentPermissionProfile.NO_TOOLS || requested != SubagentPermissionProfile.NO_TOOLS) {
                reasons += REASON_GLOBAL_TOOLS_DISABLED
            }
            effective = SubagentPermissionProfile.NO_TOOLS
        }

        val reqAllowed = requestedAllowedTools?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val mergedAllowed = buildList {
            when {
                parentAllowedTools.isNotEmpty() && reqAllowed.isNotEmpty() -> {
                    addAll(reqAllowed.filter { it in parentAllowedTools }.distinct())
                    if (isEmpty()) {
                        effective = SubagentPermissionProfile.NO_TOOLS
                        reasons += REASON_EMPTY_ALLOWED_INTERSECTION
                    }
                }
                parentAllowedTools.isNotEmpty() -> addAll(parentAllowedTools)
                reqAllowed.isNotEmpty() -> addAll(reqAllowed.distinct())
            }
        }
        val mergedDenied = (parentDeniedTools + requestedDeniedTools.orEmpty().map { it.trim() })
            .filter { it.isNotEmpty() }
            .distinct()

        val distinctReasons = reasons.distinct()
        val workspaceBound = !parentWorkspace.isNullOrBlank()
        val workspaceCheck = when {
            effective == SubagentPermissionProfile.WORKSPACE_WRITE ->
                if (workspaceBound) WORKSPACE_BOUND else WORKSPACE_MISSING
            requested == SubagentPermissionProfile.WORKSPACE_WRITE && effective != requested ->
                WORKSPACE_SKIPPED_AFTER_RESTRICTION
            else -> WORKSPACE_NOT_REQUIRED
        }

        val unknownTools = reqAllowed.filterNot { it in availableTools }.distinct()
        val effectiveTools = if (availableTools.isEmpty() || effective == SubagentPermissionProfile.NO_TOOLS) {
            emptyList()
        } else {
            availableTools.filter { toolName ->
                toolName !in mergedDenied &&
                    (mergedAllowed.isEmpty() || toolName in mergedAllowed) &&
                    SubagentToolCatalog.isAllowedByProfile(toolName, effective, allowDelegation)
            }.sorted()
        }

        val cleanRequiredTools = requiredTools.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val missingRequiredTools = cleanRequiredTools.filterNot { it in effectiveTools }

        val rejection = when {
            unknownTools.isNotEmpty() -> SubagentGuardrailTrip(
                stopReason = STOP_REQUIRED_CAPABILITY_UNAVAILABLE,
                message = "required_capability_unavailable: Unknown tool(s) in allowed_tools: ${unknownTools.joinToString(", ")}.",
                missingCapability = unknownTools,
            )
            reqAllowed.isNotEmpty() && effectiveTools.isEmpty() -> SubagentGuardrailTrip(
                stopReason = STOP_REQUIRED_CAPABILITY_UNAVAILABLE,
                message = "required_capability_unavailable: None of the requested allowed_tools (${reqAllowed.joinToString(", ")}) are permitted under effective profile '${effective.wire}'.",
                missingCapability = reqAllowed.distinct(),
            )
            requireRequestedProfile && effective.rank < requested.rank -> {
                val reasonSuffix = if (distinctReasons.isNotEmpty()) {
                    " (restricted by: ${distinctReasons.joinToString(", ")})"
                } else ""
                SubagentGuardrailTrip(
                    stopReason = STOP_REQUIRED_CAPABILITY_UNAVAILABLE,
                    message = "required_capability_unavailable: Requested profile '${requested.wire}' was restricted to '${effective.wire}'$reasonSuffix.",
                    missingCapability = listOf("profile:${requested.wire}") + missingRequiredTools,
                )
            }
            missingRequiredTools.isNotEmpty() -> {
                val reasonSuffix = if (distinctReasons.isNotEmpty()) {
                    " under policy restrictions (${distinctReasons.joinToString(", ")})"
                } else ""
                SubagentGuardrailTrip(
                    stopReason = STOP_REQUIRED_CAPABILITY_UNAVAILABLE,
                    message = "required_capability_unavailable: Unable to provide required tool(s) ${missingRequiredTools.joinToString(", ")}$reasonSuffix.",
                    missingCapability = missingRequiredTools,
                )
            }
            workspaceCheck == WORKSPACE_MISSING -> SubagentGuardrailTrip(
                stopReason = STOP_MISSING_WORKSPACE,
                message = "missing_workspace: workspace_write requires a bound workspace directory on the parent conversation. Bind a workspace first or use read_only / no_tools.",
                missingCapability = listOf("bound_workspace"),
            )
            else -> null
        }

        return SubagentDispatchDecision(
            requestedProfile = requested,
            requestedProfileSource = source,
            effectiveProfile = effective,
            restrictionReasons = distinctReasons,
            workspaceCheck = workspaceCheck,
            mergedAllowedTools = mergedAllowed,
            mergedDeniedTools = mergedDenied,
            effectiveTools = effectiveTools,
            unknownTools = unknownTools,
            rejection = rejection,
        )
    }
}

/** 只在与实际文件工具一致的路径和环境上做判断，禁止用宿主机的当前目录解释相对路径。 */
object WorkspacePathSandboxGuard {
    private val environmentKeys = setOf("environment", "source_environment", "dest_environment")
    private val pathKeys = setOf("path", "source", "destination", "target_path", "file_path")

    fun validateToolPaths(
        profile: SubagentPermissionProfile,
        workspacePath: String?,
        tool: AITool,
        workspaceEnv: String? = null,
        resolveLinux: ((String) -> String)? = null,
    ): String? {
        if (profile != SubagentPermissionProfile.WORKSPACE_WRITE ||
            tool.name.trim() !in SubagentToolCatalog.PATH_SCOPED_FILE_TOOLS
        ) return null
        if (workspacePath.isNullOrBlank()) return "missing_workspace: A bound workspace is required."
        val denied = "sandbox_violation: Use absolute paths within the bound workspace and its environment."
        val linux = WorkspaceEnvironment.isLinux(workspaceEnv)
        val env = if (linux) "linux" else "android"
        if (!linux && !WorkspaceEnvironment.isAndroidLocal(workspaceEnv)) return denied
        // 普通文件工具未传 environment 时默认写 Android。多源/跨环境操作不能只检查目标。
        if (linux && tool.parameters.none { it.name == "environment" }) return denied
        if (tool.parameters.any { it.name in environmentKeys &&
                (if (linux) it.value != env else !WorkspaceEnvironment.isAndroidLocal(it.value)) }) return denied
        if (tool.parameters.any { it.name == "move_mode" && it.value == "restore_recycled" }) return denied
        return try {
            val paths = tool.parameters.flatMap {
                when (it.name) {
                    "sources" -> Json.decodeFromString<List<String>>(it.value)
                    in pathKeys -> listOf(it.value)
                    else -> emptyList()
                }
            }
            fun resolve(raw: String): File {
                require(raw.startsWith('/') && raw.none { it.isISOControl() } && ".." !in raw.split('/'))
                val path = when {
                    linux -> requireNotNull(resolveLinux)(raw)
                    raw == "/sdcard" || raw.startsWith("/sdcard/") ->
                        "/storage/emulated/0" + raw.removePrefix("/sdcard")
                    else -> raw
                }
                return File(path).absoluteFile
            }
            val root = resolve(workspacePath).canonicalFile.toPath()
            if (paths.isEmpty()) return denied
            val keys = tool.parameters.map { it.name }.toSet()
            val complete = when (tool.name.trim()) {
                "download_file" -> "destination" in keys
                "move_file", "copy_file", "zip_files", "unzip_files" ->
                    "destination" in keys && ("source" in keys || "sources" in keys)
                else -> "path" in keys
            }
            if (!complete) return denied
            for (path in paths) {
                val target = resolve(path)
                // canonicalFile 不一定能解析悬空链接。逐级检查缺失的尾部，解析失败时拒绝。
                var ancestor: File? = target
                while (ancestor != null && !ancestor.exists()) {
                    if (Files.isSymbolicLink(ancestor.toPath())) return denied
                    ancestor = ancestor.parentFile
                }
                val canonical = target.canonicalFile.toPath()
                if (!canonical.startsWith(root) || canonical == root) return denied
            }
            null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            denied
        }
    }
}

data class SubagentBudgetPolicy(
    val maxStepsPerTurn: Int = DEFAULT_MAX_STEPS,
    val maxTotalTokensPerTurn: Long = DEFAULT_MAX_TOKENS,
    val maxWallClockMsPerTurn: Long = DEFAULT_TIMEOUT_SECONDS * 1000L,
    val loopBreakerEnabled: Boolean = true,
    /** 可选单回合工具调用总次数硬/软上限（0 表示不单独限制工具调用次数，仅受模型步数与 Token 预算约束）。 */
    val maxToolCallsPerTurn: Int = 0,
) {
    companion object {
        const val DEFAULT_MAX_STEPS = com.ai.assistance.operit.data.preferences.ApiPreferences.DEFAULT_SUBAGENT_MAX_STEPS

        const val DEFAULT_MAX_TOKENS = com.ai.assistance.operit.data.preferences.ApiPreferences.DEFAULT_SUBAGENT_MAX_TOKENS.toLong()
        const val DEFAULT_TIMEOUT_SECONDS = com.ai.assistance.operit.data.preferences.ApiPreferences.DEFAULT_SUBAGENT_TIMEOUT_SECONDS
    }
}

data class SubagentGuardrailTrip(
    val stopReason: String,
    val message: String,
    val missingCapability: List<String> = emptyList(),
)

/**
 * 子智能体运行时防空转熔断器与预算追踪器（按 childChatId 绑定当前活跃回合）。
 */
class SubagentTurnGuardrailState(
    val policy: SubagentBudgetPolicy,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    val startedAtMs: Long = clock(),
) {
    val stepsExecuted = AtomicInteger(0)
    val toolCallsExecuted = AtomicInteger(0)
    val toolCallsReserved = AtomicInteger(0)
    val inputTokens = AtomicLong(0L)
    val outputTokens = AtomicLong(0L)
    val cacheReadTokens = AtomicLong(0L)
    val cacheWriteTokens = AtomicLong(0L)
    val uncachedInputTokens = AtomicLong(0L)

    @Volatile
    private var pausedAtMs: Long? = null
    private val pausedAccumulatedMs = AtomicLong(0L)
    private val _isPausedForApproval = MutableStateFlow(false)
    val isPausedForApproval: StateFlow<Boolean> = _isPausedForApproval.asStateFlow()

    @Volatile
    var trip: SubagentGuardrailTrip? = null
        private set

    /**
     * 软收尾原因（如达到 `max_tool_calls` 或临近 `max_model_turns` 末步）：
     * 允许本批已完成工具结果完整落盘后，再执行一次无工具的最终收尾回复，避免硬取消丢失上下文。
     */
    @Volatile
    var softFinalizationReason: String? = null
        private set

    private val lock = Any()
    private var approvalCount = 0
    private var consecutiveAnyFailure = 0
    private var lastSuccessCall: AITool? = null
    private var consecutiveSameSuccessSignature = 0
    private var sawPermissionOrMissingError: String? = null
    private var postDenialWorkaroundAttempts = 0

    fun onPauseForApproval(nowMs: Long = clock()) {
        synchronized(lock) {
            if (approvalCount++ == 0) {
                pausedAtMs = nowMs
                _isPausedForApproval.value = true
            }
        }
    }

    fun onResumeFromApproval(nowMs: Long = clock()) {
        synchronized(lock) {
            val p = pausedAtMs ?: return
            if (--approvalCount > 0) return
            pausedAccumulatedMs.addAndGet((nowMs - p).coerceAtLeast(0L))
            pausedAtMs = null
            _isPausedForApproval.value = false
        }
    }

    fun approvalWaitMs(nowMs: Long = clock()): Long = synchronized(lock) {
        val currentPause = pausedAtMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        (pausedAccumulatedMs.get() + currentPause).coerceAtLeast(0L)
    }

    fun activeElapsedMs(nowMs: Long = clock()): Long = synchronized(lock) {
        ((pausedAtMs ?: nowMs) - startedAtMs - pausedAccumulatedMs.get()).coerceAtLeast(0L)
    }

    fun checkTimeout(): SubagentGuardrailTrip? = synchronized(lock) {
        val limit = policy.maxWallClockMsPerTurn
        if (trip == null && limit > 0 && activeElapsedMs() >= limit) {
            triggerTripLocked(SubagentGuardrailTrip("timeout", "Subagent exceeded active time limit (${limit / 1000}s)."))
        } else trip
    }

    fun checkStepBudgetBeforeNextStep(): SubagentGuardrailTrip? = synchronized(lock) {
        trip?.let { return it }
        checkTimeout()?.let { return it }
        if (policy.maxStepsPerTurn > 0 && stepsExecuted.get() >= policy.maxStepsPerTurn) {
            return triggerTripLocked(
                SubagentGuardrailTrip(
                    stopReason = "max_steps",
                    message = "Subagent reached max steps per turn (${policy.maxStepsPerTurn}).",
                )
            )
        }
        return null
    }

    fun recordModelStep(
        stepInputTokens: Long,
        stepOutputTokens: Long,
        hasMoreToolSteps: Boolean = true,
        stepCacheReadTokens: Long = 0L,
        stepCacheWriteTokens: Long = 0L,
        stepUncachedInputTokens: Long = 0L,
    ): SubagentGuardrailTrip? = synchronized(lock) {
        trip?.let { return it }
        val step = stepsExecuted.incrementAndGet()
        val totalTok = inputTokens.addAndGet(stepInputTokens.coerceAtLeast(0L)) +
            outputTokens.addAndGet(stepOutputTokens.coerceAtLeast(0L))
        if (stepCacheReadTokens > 0L) cacheReadTokens.addAndGet(stepCacheReadTokens)
        if (stepCacheWriteTokens > 0L) cacheWriteTokens.addAndGet(stepCacheWriteTokens)
        if (stepUncachedInputTokens > 0L) uncachedInputTokens.addAndGet(stepUncachedInputTokens)
        checkTimeout()?.let { return it }
        if (policy.maxStepsPerTurn > 0 && (step > policy.maxStepsPerTurn || (hasMoreToolSteps && step >= policy.maxStepsPerTurn))) {
            return triggerTripLocked(
                SubagentGuardrailTrip(
                    stopReason = "max_steps",
                    message = "Subagent reached max steps per turn (${policy.maxStepsPerTurn}).",
                )
            )
        }
        if (policy.maxTotalTokensPerTurn > 0L && totalTok >= policy.maxTotalTokensPerTurn) {
            return triggerTripLocked(
                SubagentGuardrailTrip(
                    stopReason = "max_tokens",
                    message = "Subagent exceeded token budget (${policy.maxTotalTokensPerTurn} tokens).",
                )
            )
        }
        return null
    }

    /**
     * 检查当前工具结果落盘后，下一步是否应强制进入无工具的优雅收尾阶段（Graceful Finalization）。
     * 返回非空原因时，调用方应移除工具声明并要求模型直接总结当前全部发现，而不是硬 Cancel 丢弃工具结果。
     */
    fun shouldForceFinalAnswer(): String? = synchronized(lock) {
        if (trip != null) return null
        softFinalizationReason?.let { return it }
        if (policy.maxToolCallsPerTurn > 0 && toolCallsExecuted.get() >= policy.maxToolCallsPerTurn) {
            softFinalizationReason = "max_tool_calls"
            return softFinalizationReason
        }
        if (policy.maxStepsPerTurn >= 2 && stepsExecuted.get() >= policy.maxStepsPerTurn - 1) {
            softFinalizationReason = "max_model_turns"
            return softFinalizationReason
        }
        return null
    }

    /**
     * SUB-07：在真正执行工具前原子预占一次 `max_tool_calls` 配额，防止单轮并发多工具批次突破上限。
     * 返回 null 表示允许执行；返回非空文本时调用方直接返回结构化失败结果而不产生工具副作用。
     */
    fun tryReserveToolCallSlot(): String? = synchronized(lock) {
        trip?.let { return it.message }
        val limit = policy.maxToolCallsPerTurn
        if (limit <= 0) return null
        val current = maxOf(toolCallsReserved.get(), toolCallsExecuted.get())
        if (current >= limit) {
            if (softFinalizationReason == null) {
                softFinalizationReason = "max_tool_calls"
            }
            return "max_tool_calls: Subagent reached max_tool_calls limit ($limit) for this turn; synthesize your final answer from completed tool results."
        }
        val next = current + 1
        toolCallsReserved.set(next)
        if (next >= limit && softFinalizationReason == null) {
            softFinalizationReason = "max_tool_calls"
        }
        null
    }

    fun recordToolOutcome(
        tool: AITool,
        success: Boolean,
        errorText: String?,
    ): SubagentGuardrailTrip? {
        val toolName = tool.name.trim()
        synchronized(lock) {
            trip?.let { return it }
            val err = errorText.orEmpty()
            // 被 max_tool_calls 执行前预占拦下的调用未实际执行，不计入已执行次数，也不触发连续失败熔断。
            if (!success && err.startsWith("max_tool_calls:")) {
                if (softFinalizationReason == null) {
                    softFinalizationReason = "max_tool_calls"
                }
                return null
            }
            val calls = toolCallsExecuted.incrementAndGet()
            if (calls > toolCallsReserved.get()) {
                toolCallsReserved.set(calls)
            }
            if (policy.maxToolCallsPerTurn > 0 && calls >= policy.maxToolCallsPerTurn && softFinalizationReason == null) {
                // 标记本批工具闭合后强制进入无工具收尾回复，保留已执行工具结果。
                softFinalizationReason = "max_tool_calls"
            }
            val boundary = listOf("sandbox_violation", "missing_workspace").firstOrNull { err.startsWith("$it:") }
            if (!success && boundary != null) {
                return triggerTripLocked(SubagentGuardrailTrip(boundary, "$boundary: $toolName", listOf(toolName)))
            }
            if (!policy.loopBreakerEnabled) return null

            if (success) {
                consecutiveAnyFailure = 0
                sawPermissionOrMissingError = null
                postDenialWorkaroundAttempts = 0
                // 严格统计连续相同的“成功”调用，避免 成功→失败→成功 的混合序列误判为三次相同成功调用。
                if (tool == lastSuccessCall) {
                    consecutiveSameSuccessSignature++
                } else {
                    lastSuccessCall = tool
                    consecutiveSameSuccessSignature = 1
                }
                if (consecutiveSameSuccessSignature >= 3) {
                    return triggerTripLocked(
                        SubagentGuardrailTrip(
                            stopReason = "circuit_breaker_repeated_call",
                            message = "Detected repeated identical tool call '$toolName' ($consecutiveSameSuccessSignature times).",
                        )
                    )
                }
                return null
            }

            // 任何失败均重置连续相同成功调用计数，由连续失败/权限对抗规则独立接管。
            lastSuccessCall = null
            consecutiveSameSuccessSignature = 0
            consecutiveAnyFailure++
            val isPermissionOrMissing = err.contains("not permitted", ignoreCase = true) ||
                err.contains("sandbox_violation", ignoreCase = true) ||
                err.contains("missing_workspace", ignoreCase = true) ||
                err.contains("is restricted to", ignoreCase = true) ||
                err.contains("User cancelled", ignoreCase = true)

            if (isPermissionOrMissing) {
                if (sawPermissionOrMissingError == null) {
                    sawPermissionOrMissingError = toolName
                    postDenialWorkaroundAttempts = 1
                } else {
                    postDenialWorkaroundAttempts++
                }
                if (postDenialWorkaroundAttempts >= 2) {
                    return triggerTripLocked(
                        SubagentGuardrailTrip(
                            stopReason = "circuit_breaker_permission_denied",
                            message = "Subagent repeatedly hit permission/sandbox boundary after '$sawPermissionOrMissingError' was denied.",
                            missingCapability = listOfNotNull(sawPermissionOrMissingError, toolName).distinct(),
                        )
                    )
                }
            }

            if (consecutiveAnyFailure >= 2) {
                return triggerTripLocked(
                    SubagentGuardrailTrip(
                        stopReason = "circuit_breaker_repeated_error",
                        message = "Subagent stopped by loop breaker after $consecutiveAnyFailure consecutive failures, last tool '$toolName'.",
                        missingCapability = if (isPermissionOrMissing) listOf(toolName) else emptyList(),
                    )
                )
            }
            return null
        }
    }

    private fun triggerTripLocked(next: SubagentGuardrailTrip): SubagentGuardrailTrip {
        if (trip == null) trip = next
        return trip!!
    }
}
