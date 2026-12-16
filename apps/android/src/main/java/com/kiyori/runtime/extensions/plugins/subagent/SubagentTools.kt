package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentOnBusyPolicy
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
        val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
        val task = tool.param("task").orEmpty()
        val prompt = tool.param("prompt").orEmpty()
        if (task.isBlank() || prompt.isBlank()) {
            return errorResult(tool, "Both 'task' and 'prompt' parameters are required.")
        }
        val mode = SubagentMode.parse(tool.param("mode"))
        val wait = tool.boolParam("wait", default = true)
        val agentName = tool.param("name")
        val modelId = tool.param("model_id")
        val readOnly = tool.boolParam("read_only", default = false)
        val contextBrief = if (spawnType == SubagentSpawnType.FORK) tool.param("context_brief") else null

        return runSafe(tool) {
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
                contextBrief = contextBrief,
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
        val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
        val subagentId = tool.param("subagent_id").orEmpty()
        val prompt = tool.param("prompt").orEmpty()
        if (subagentId.isBlank() || prompt.isBlank()) {
            return errorResult(tool, "Both 'subagent_id' and 'prompt' parameters are required.")
        }
        val wait = tool.boolParam("wait", default = true)
        return runSafe(tool) {
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            val resultJson = coordinator.messageSubagent(
                callerChatId = callerChatId,
                subagentId = subagentId,
                prompt = prompt,
                wait = wait,
                onBusy = SubagentOnBusyPolicy.parse(tool.param("on_busy")),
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
        val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
        val subagentId = tool.param("subagent_id")?.takeIf { it.isNotBlank() }
        val waitTimeoutSec = tool.param("wait_timeout_sec")?.toIntOrNull() ?: 0
        return runSafe(tool) {
            val coordinator = SubagentRuntimeCoordinator.getInstance(context)
            val resultJson = coordinator.checkSubagent(
                callerChatId = callerChatId,
                subagentId = subagentId,
                waitTimeoutSec = waitTimeoutSec,
            )
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(resultJson.toString()),
            )
        }
    }

    suspend fun executeInterrupt(context: Context, tool: AITool): ToolResult {
        val callerChatId = requireCallerChatId(tool) ?: return missingChatError(tool)
        val subagentId = tool.param("subagent_id").orEmpty()
        if (subagentId.isBlank()) {
            return errorResult(tool, "'subagent_id' parameter is required.")
        }
        return runSafe(tool) {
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
        } catch (error: IllegalArgumentException) {
            errorResult(tool, error.message ?: "Invalid parameters")
        } catch (error: IllegalStateException) {
            errorResult(tool, error.message ?: "Invalid subagent state")
        } catch (error: Exception) {
            errorResult(tool, "Subagent tool failed: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun AITool.param(name: String): String? =
        parameters.firstOrNull { it.name == name }?.value?.trim()

    private fun AITool.boolParam(name: String, default: Boolean): Boolean {
        val raw = param(name)?.lowercase() ?: return default
        return when (raw) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> default
        }
    }
}
