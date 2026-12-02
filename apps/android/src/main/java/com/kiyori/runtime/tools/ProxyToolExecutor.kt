package com.kiyori.runtime.tools

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.preferences.ResolvedCharacterCardToolAccess
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.climode.CliToolModeSupport
import com.kiyori.runtime.tools.climode.ToolExposureMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking

/** 两种入口共享校验，但同步入口不能收集流来代替 executeTool，否则会改变目标执行语义。 */
internal class ProxyToolExecutor(
    private val registration: ToolRegistrationContext,
    private val cliMode: Boolean,
) : ToolExecutor {
    private val handler get() = registration.handler

    private fun parseInvocation(tool: AITool): Pair<ParsedProxyInvocation?, ToolResult?> = with(registration) {
        if (cliMode && ToolExecutionManager.currentToolRuntimeContext()?.toolExposureMode != ToolExposureMode.CLI) {
            return null to buildToolErrorResult(tool, CliToolModeSupport.buildCliModeUnavailableMessage(isEnglishLanguage()))
        }
        val (parsedInvocation, parseError) = parseProxyInvocation(tool, requireQualifiedTarget = !cliMode)
        if (parseError != null) return null to parseError
        val resolvedInvocation = parsedInvocation ?: return null to buildToolErrorResult(tool, "Missing required parameter: tool_name")
        if (cliMode && CliToolModeSupport.isReservedProxyTarget(resolvedInvocation.targetToolName)) {
            return null to buildToolErrorResult(tool, CliToolModeSupport.buildReservedProxyTargetMessage(
                resolvedInvocation.targetToolName, isEnglishLanguage()
            ))
        }
        if (!cliMode && resolvedInvocation.targetToolName == CliToolModeSupport.PACKAGE_PROXY_TOOL_NAME) {
            return null to buildToolErrorResult(tool, "tool_name cannot be package_proxy")
        }
        resolvedInvocation to null
    }

    private suspend fun roleAccessError(invocation: ParsedProxyInvocation): ToolResult? = with(registration) {
        val access = resolveCurrentRoleCardToolAccess()
        if (isProxyTargetAllowedForRoleCard(invocation.targetToolName, invocation.forwardedParameters, access)) {
            null
        } else {
            buildToolErrorResult(AITool(invocation.targetToolName), CliToolModeSupport.buildRoleAccessDeniedMessage(isEnglishLanguage()))
        }
    }

    private suspend fun permissionError(proxiedTool: AITool): ToolResult? = with(registration) {
        if (handler.getToolExecutorOrActivate(proxiedTool.name) == null) {
            return buildToolErrorResult(proxiedTool, CliToolModeSupport.buildProxyTargetUnavailableMessage(proxiedTool.name, isEnglishLanguage()))
        }
        val granted = handler.getToolPermissionSystem().checkToolPermission(proxiedTool)
        if (!granted) {
            val errorMessage = "User cancelled the tool execution."
            handler.notifyToolPermissionChecked(proxiedTool, granted = false, reason = errorMessage)
            return buildToolErrorResult(proxiedTool, errorMessage)
        }
        handler.notifyToolPermissionChecked(proxiedTool, granted = true)
        null
    }

    override fun invoke(tool: AITool): ToolResult {
        val (invocation, error) = parseInvocation(tool)
        if (error != null) return error
        val resolvedInvocation = requireNotNull(invocation)
        val proxiedTool = AITool(resolvedInvocation.targetToolName, resolvedInvocation.forwardedParameters)
        if (cliMode) {
            // 只在同步 API 桥接挂起权限操作；保留当前调用身份，不重复派发目标 hooks。
            val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
            val accessError = runBlocking {
                ToolExecutionManager.withToolRuntimeContext(runtimeContext) {
                    roleAccessError(resolvedInvocation) ?: permissionError(proxiedTool)
                }
            }
            if (accessError != null) return accessError
        }
        val result = handler.executeTool(proxiedTool)
        return ToolResult(resolvedInvocation.targetToolName, result.success, result.result, result.error)
    }

    override fun invokeAndStream(tool: AITool): Flow<ToolResult> = flow {
        val (invocation, error) = parseInvocation(tool)
        if (error != null) {
            emit(error)
            return@flow
        }
        val resolvedInvocation = requireNotNull(invocation)
        val proxiedTool = AITool(resolvedInvocation.targetToolName, resolvedInvocation.forwardedParameters)
        if (cliMode) {
            // 与同步入口保持一致：仅 CLI 模式 proxy 在执行器内做角色卡与权限门禁，
            // package_proxy 的权限与角色卡校验已由 ToolExecutionManager 持有，避免重复弹窗。
            val accessError = roleAccessError(resolvedInvocation) ?: permissionError(proxiedTool)
            if (accessError != null) {
                emit(accessError)
                return@flow
            }
        }
        // 收集目标原始流以保留中间结果，并让取消直达权限等待和目标的挂起操作。
        handler.executeToolAndStream(proxiedTool).collect {
            emit(ToolResult(resolvedInvocation.targetToolName, it.success, it.result, it.error))
        }
    }
}

private val packageContextParamNames = setOf(
    "__operit_package_caller_name",
    "__operit_package_chat_id",
    "__operit_package_caller_card_id",
    "__operit_tool_session_id",
)

private class ParsedProxyInvocation(
    val targetToolName: String,
    val forwardedParameters: MutableList<ToolParameter>
)

private fun ToolRegistrationContext.parseProxyInvocation(
    tool: AITool,
    requireQualifiedTarget: Boolean
): Pair<ParsedProxyInvocation?, ToolResult?> {
    val allowedParamNames = setOf("tool_name", "params") + packageContextParamNames
    val unknownParamNames = tool.parameters.map { it.name }.filter { it !in allowedParamNames }
    if (unknownParamNames.isNotEmpty()) {
        return null to buildToolErrorResult(
            tool,
            "Unexpected parameters: ${unknownParamNames.joinToString(", ")}. Only tool_name, params, and supported system context parameters are allowed"
        )
    }

    val toolNameParams = tool.parameters.filter { it.name == "tool_name" }
    if (toolNameParams.size != 1) {
        return null to buildToolErrorResult(
            tool,
            "Exactly one tool_name parameter is required"
        )
    }
    val targetToolName = toolNameParams.first().value.trim()
    if (targetToolName.isBlank()) {
        return null to buildToolErrorResult(
            tool,
            "Missing required parameter: tool_name"
        )
    }

    if (requireQualifiedTarget && !targetToolName.contains(':')) {
        return null to buildToolErrorResult(
            tool,
            "tool_name must use packageName:toolName format"
        )
    }

    val paramsParams = tool.parameters.filter { it.name == "params" }
    if (paramsParams.size != 1) {
        return null to buildToolErrorResult(
            tool,
            "Exactly one params parameter is required"
        )
    }
    val paramsRaw = paramsParams.first().value.trim()
    if (paramsRaw.isBlank()) {
        return null to buildToolErrorResult(tool, "params must be a valid JSON object")
    }

    val paramsObject = try {
        PackageProxyParams.parse(paramsRaw)
    } catch (error: IllegalArgumentException) {
        return null to buildToolErrorResult(tool, error.message ?: "params must be a valid JSON object")
    }

    val forwardedParameters = PackageProxyParams.toToolParameters(paramsObject)

    packageContextParamNames.forEach { paramName ->
        val value = tool.parameters
            .firstOrNull { it.name == paramName }
            ?.value
            ?.trim()
        if (!value.isNullOrBlank() && forwardedParameters.none { it.name == paramName }) {
            forwardedParameters.add(ToolParameter(name = paramName, value = value))
        }
    }

    return ParsedProxyInvocation(
        targetToolName = targetToolName,
        forwardedParameters = forwardedParameters
    ) to null
}

private fun isProxyTargetAllowedForRoleCard(
    targetToolName: String,
    forwardedParameters: List<ToolParameter>,
    roleCardToolAccess: ResolvedCharacterCardToolAccess
): Boolean {
    val usePackageSourceName =
        if (targetToolName == "use_package") {
            forwardedParameters
                .firstOrNull { it.name == "package_name" }
                ?.value
                ?.trim()
                .orEmpty()
                .ifBlank { null }
        } else {
            null
        }

    return CliToolModeSupport.isToolNameAllowedForRoleCard(
        toolName = targetToolName,
        usePackageSourceName = usePackageSourceName,
        roleCardToolAccess = roleCardToolAccess
    )
}
