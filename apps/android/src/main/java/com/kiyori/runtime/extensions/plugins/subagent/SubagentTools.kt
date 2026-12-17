package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentOnBusyPolicy
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.runtime.tools.ArtifactStorageAccess
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * 原生内置子智能体编排工具执行器（严格绑定当前执行回合的 callerChatId）。
 */
internal object SubagentTools {

    suspend fun executeSpawn(context: Context, tool: AITool, spawnType: SubagentSpawnType): ToolResult {
        return runSafe(tool) {
            val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
            val task = tool.requiredText("task")
            val prompt = tool.requiredText("prompt")
            val mode = tool.param("mode")?.let {
                SubagentMode.parseStrictOrNull(it) ?: invalid("mode", "Expected continuable or one_shot.")
            } ?: SubagentMode.CONTINUABLE
            val wait = tool.boolParam("wait", default = true)
            val agentName = tool.param("name")
            val modelId = tool.param("model_id")
            val readOnly = tool.boolParam("read_only", default = false)
            val requestedProfile = tool.param("permission_profile")?.let {
                SubagentPermissionProfile.parseStrictOrNull(it)
                    ?: invalid("permission_profile", "Expected no_tools, read_only, workspace_write or full.")
            }
            val requestedApproval = tool.param("approval_mode")?.let {
                SubagentApprovalMode.parseStrictOrNull(it)
                    ?: invalid("approval_mode", "Expected inherit, ask_writes_only or auto_allow.")
            }
            val allowedTools = tool.stringListParam("allowed_tools")
            val deniedTools = tool.stringListParam("denied_tools")
            val allowDelegation = tool.boolParam("allow_delegation", default = false)
            val maxModelTurns = tool.positive("max_model_turns", Int.MAX_VALUE.toLong())?.toInt()
            val legacyMaxSteps = tool.positive("max_steps", Int.MAX_VALUE.toLong())?.toInt()
            if (maxModelTurns != null && legacyMaxSteps != null && maxModelTurns != legacyMaxSteps) {
                invalid("max_model_turns", "Conflicts with max_steps ($legacyMaxSteps); pass only max_model_turns or matching values.")
            }
            val maxSteps = maxModelTurns ?: legacyMaxSteps
            val maxToolCalls = tool.positive("max_tool_calls", Int.MAX_VALUE.toLong())?.toInt()
            val maxTokens = tool.positive("max_tokens")
            val requireRequestedProfile = tool.boolParam("require_requested_profile", default = false)
            val requiredTools = tool.stringListParam("required_tools").orEmpty()
            val contextBrief = if (spawnType == SubagentSpawnType.FORK) tool.param("context_brief") else null
            val historyMode = if (spawnType == SubagentSpawnType.FORK) {
                tool.choice("history_mode", "full", "summary", "none")
            } else null
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            val resultJson = coordinator.spawnOrFork(
                parentChatId = callerChatId,
                taskLabel = task,
                prompt = prompt,
                mode = mode,
                spawnType = spawnType,
                wait = wait,
                agentName = agentName,
                requestedModelId = modelId,
                readOnlyTools = readOnly,
                requestedPermissionProfile = requestedProfile,
                requestedApprovalMode = requestedApproval,
                allowedTools = allowedTools,
                deniedTools = deniedTools,
                allowDelegation = allowDelegation,
                requestedMaxSteps = maxSteps,
                requestedMaxToolCalls = maxToolCalls,
                requestedMaxTokens = maxTokens,
                requireRequestedProfile = requireRequestedProfile,
                requiredTools = requiredTools,
                contextBrief = contextBrief,
                historyMode = historyMode,
            )
            ToolResult(
                toolName = tool.name,
                success = resultJson.optString("status") != "failed",
                result = StringResultData(resultJson.toString()),
                error = resultJson.optString("error").takeIf { it.isNotBlank() && resultJson.optString("status") == "failed" },
            )
        }
    }

    suspend fun executeMessage(context: Context, tool: AITool): ToolResult {
        return runSafe(tool) {
            val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
            val subagentId = tool.requiredText("subagent_id")
            val prompt = tool.requiredText("prompt")
            val onBusy = SubagentOnBusyPolicy.parse(tool.choice("on_busy", "reject", "wait", "interrupt_and_send"))
            val wait = tool.boolParam("wait", default = true)
            val maxModelTurns = tool.positive("max_model_turns", Int.MAX_VALUE.toLong())?.toInt()
            val legacyMaxSteps = tool.positive("max_steps", Int.MAX_VALUE.toLong())?.toInt()
            if (maxModelTurns != null && legacyMaxSteps != null && maxModelTurns != legacyMaxSteps) {
                invalid("max_model_turns", "Conflicts with max_steps ($legacyMaxSteps); pass only max_model_turns or matching values.")
            }
            val maxSteps = maxModelTurns ?: legacyMaxSteps
            val maxToolCalls = tool.positive("max_tool_calls", Int.MAX_VALUE.toLong())?.toInt()
            val maxTokens = tool.positive("max_tokens")
            val inheritBudget = tool.boolParam("inherit_budget", default = false)
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            val resultJson = coordinator.messageSubagent(
                callerChatId = callerChatId,
                subagentId = subagentId,
                prompt = prompt,
                wait = wait,
                onBusy = onBusy,
                requestedMaxSteps = maxSteps,
                requestedMaxToolCalls = maxToolCalls,
                requestedMaxTokens = maxTokens,
                inheritBudget = inheritBudget,
            )
            ToolResult(
                toolName = tool.name,
                success = resultJson.optString("status") != "failed",
                result = StringResultData(resultJson.toString()),
                error = resultJson.optString("error").takeIf { it.isNotBlank() && resultJson.optString("status") == "failed" },
            )
        }
    }

    suspend fun executeCheck(context: Context, tool: AITool): ToolResult {
        return runSafe(tool) {
            val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
            val subagentId = tool.param("subagent_id")?.takeIf { it.isNotBlank() }
            val waitTimeoutSec = tool.param("wait_timeout_sec")?.let {
                it.toIntOrNull()?.takeIf { value -> value in 0..120 }
                    ?: invalid("wait_timeout_sec", "Expected an integer from 0 to 120.")
            } ?: 0
            val statusFilter = tool.choice("status", "all", "active", "running", "completed", "failed", "cancelled")
            val verbose = tool.boolParam("verbose", default = subagentId != null)
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            val resultJson = coordinator.checkSubagent(
                callerChatId = callerChatId,
                subagentId = subagentId,
                waitTimeoutSec = waitTimeoutSec,
                statusFilter = statusFilter,
                verbose = verbose,
            )
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(resultJson.toString()),
            )
        }
    }

    suspend fun executeInterrupt(context: Context, tool: AITool): ToolResult {
        return runSafe(tool) {
            val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
            val subagentId = tool.requiredText("subagent_id")
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            val resultJson = coordinator.interruptSubagent(
                callerChatId = callerChatId,
                subagentId = subagentId,
            )
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(resultJson.toString()),
            )
        }
    }

    suspend fun executeListModels(context: Context, tool: AITool): ToolResult {
        val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
        return runSafe(tool) {
            val enabled = ApiPreferences.getInstance(context.applicationContext).isSubagentModelSelectionEnabled()
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            coordinator.requireModeEnabled(callerChatId)
            check(enabled) { "Subagent model selection is disabled." }
            val options = coordinator.listAllowedModelOptions().filter { it.available }
            val arr = JSONArray()
            options.forEach { opt ->
                arr.put(
                    JSONObject().apply {
                        put("model_id", opt.route.routeKey)
                        put("model", opt.modelName)
                        put("config_name", opt.configName)
                        put("provider", opt.providerName)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("enabled", enabled)
                put("models", arr)
            }
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(payload.toString()),
            )
        }
    }

    private fun requireCallerChatId(tool: AITool): String? =
        ArtifactStorageAccess.currentChatId()?.takeIf { it.isNotBlank() }

    private fun missingChatError(tool: AITool): ToolResult =
        errorResult(tool, "No active conversation context for ${tool.name}.")

    private fun errorResult(tool: AITool, message: String, structuredPayload: String = ""): ToolResult = ToolResult(
        toolName = tool.name,
        success = false,
        result = StringResultData(structuredPayload),
        error = message,
    )

    private suspend inline fun runSafe(tool: AITool, block: () -> ToolResult): ToolResult {
        return try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (busy: SubagentBusyException) {
            val payload = JSONObject().apply {
                put("subagent_id", busy.subagentId)
                put("status", busy.currentStatus)
                put("busy_reason", busy.busyReason.wire)
                put("error", busy.message ?: "Subagent is currently running")
            }.toString()
            errorResult(
                tool = tool,
                message = busy.message ?: "Subagent ${busy.subagentId} is currently running; wait or interrupt it before sending another message.",
                structuredPayload = payload,
            )
        } catch (error: InvalidParameter) {
            val message = "Invalid parameter '${error.name}': ${error.message}"
            val payload = JSONObject().put("status", "failed").put("stop_reason", "invalid_parameter")
                .put("parameter", error.name).put("error", message)
            errorResult(tool, message, payload.toString())
        } catch (error: IllegalArgumentException) {
            errorResult(tool, error.message ?: "Invalid parameters")
        } catch (error: IllegalStateException) {
            errorResult(tool, error.message ?: "Invalid subagent state")
        } catch (error: Exception) {
            errorResult(tool, "Subagent tool failed: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private class InvalidParameter(val name: String, reason: String) : IllegalArgumentException(reason)

    private fun invalid(name: String, reason: String): Nothing = throw InvalidParameter(name, reason)

    private fun AITool.requiredText(name: String): String {
        val value = param(name) ?: invalid(name, "Required parameter is missing.")
        return value.ifBlank { invalid(name, "Must not be blank.") }
    }

    private fun AITool.choice(name: String, vararg values: String): String? {
        val value = param(name)?.lowercase() ?: return null
        return value.takeIf { it in values } ?: invalid(name, "Expected one of: ${values.joinToString()}.")
    }

    private fun AITool.positive(name: String, max: Long = Long.MAX_VALUE): Long? {
        val raw = param(name) ?: return null
        return raw.toLongOrNull()?.takeIf { it in 1..max } ?: invalid(name, "Expected a positive integer (>= 1).")
    }

    private fun AITool.param(name: String): String? =
        parameters.firstOrNull { it.name == name }?.value?.trim()

    private fun AITool.boolParam(name: String, default: Boolean): Boolean {
        val raw = param(name)?.lowercase() ?: return default
        return when (raw) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> invalid(name, "Expected true or false.")
        }
    }

    private fun AITool.stringListParam(name: String): List<String>? {
        val raw = param(name)?.takeIf { it.isNotBlank() } ?: return null
        if (raw.startsWith("[")) {
            val arr = try {
                JSONArray(raw)
            } catch (_: org.json.JSONException) {
                invalid(name, "Expected a JSON array of tool names.")
            }
            return List(arr.length()) { i ->
                (arr.opt(i) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: invalid(name, "Expected non-empty tool names.")
            }.distinct()
        }
        return raw.split(",", ";", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeIf { it.isNotEmpty() }
    }
}
