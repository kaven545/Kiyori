package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.data.model.AITool
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.platform.storage.WorkspaceEnvironment
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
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
    val inputTokens = AtomicLong(0L)
    val outputTokens = AtomicLong(0L)

    @Volatile
    private var pausedAtMs: Long? = null
    private val pausedAccumulatedMs = AtomicLong(0L)

    @Volatile
    var trip: SubagentGuardrailTrip? = null
        private set

    private val lock = Any()
    private var approvalCount = 0
    private var consecutiveAnyFailure = 0
    private var lastCall: AITool? = null
    private var consecutiveSameSignature = 0
    private var sawPermissionOrMissingError: String? = null
    private var postDenialWorkaroundAttempts = 0

    fun onPauseForApproval(nowMs: Long = clock()) {
        synchronized(lock) {
            if (approvalCount++ == 0) pausedAtMs = nowMs
        }
    }

    fun onResumeFromApproval(nowMs: Long = clock()) {
        synchronized(lock) {
            val p = pausedAtMs ?: return
            if (--approvalCount > 0) return
            pausedAccumulatedMs.addAndGet((nowMs - p).coerceAtLeast(0L))
            pausedAtMs = null
        }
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

    fun recordModelStep(stepInputTokens: Long, stepOutputTokens: Long): SubagentGuardrailTrip? = synchronized(lock) {
        trip?.let { return it }
        val step = stepsExecuted.incrementAndGet()
        val totalTok = inputTokens.addAndGet(stepInputTokens.coerceAtLeast(0L)) +
            outputTokens.addAndGet(stepOutputTokens.coerceAtLeast(0L))
        checkTimeout()?.let { return it }
        if (policy.maxStepsPerTurn > 0 && step >= policy.maxStepsPerTurn) {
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

    fun recordToolOutcome(
        tool: AITool,
        success: Boolean,
        errorText: String?,
    ): SubagentGuardrailTrip? {
        val toolName = tool.name.trim()
        synchronized(lock) {
            trip?.let { return it }
            val err = errorText.orEmpty()
            val boundary = listOf("sandbox_violation", "missing_workspace").firstOrNull { err.startsWith("$it:") }
            if (!success && boundary != null) {
                return triggerTripLocked(SubagentGuardrailTrip(boundary, "$boundary: $toolName", listOf(toolName)))
            }
            if (!policy.loopBreakerEnabled) return null
            // 比较完整参数，避免同一文件的长文本仅前缀相同就触发熔断。
            if (tool == lastCall) {
                consecutiveSameSignature++
            } else {
                lastCall = tool
                consecutiveSameSignature = 1
            }

            if (success) {
                consecutiveAnyFailure = 0
                if (consecutiveSameSignature >= 3) {
                    return triggerTripLocked(
                        SubagentGuardrailTrip(
                            stopReason = "circuit_breaker_repeated_call",
                            message = "Detected repeated identical tool call '$toolName' ($consecutiveSameSignature times).",
                        )
                    )
                }
                return null
            }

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
