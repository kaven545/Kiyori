package com.kiyori.runtime.tools

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.preferences.CharacterCardToolAccessResolver
import com.kiyori.data.preferences.ResolvedCharacterCardToolAccess
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.climode.CliToolModeSupport
import com.kiyori.runtime.tools.climode.ToolExposureMode

internal fun ToolRegistrationContext.registerProxyTools() {
    handler.registerTool(
            name = "use_package",
            descriptionGenerator = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
                s(R.string.toolreg_use_package_desc, packageName)
            },
            executor = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
                handler
                    .getOrCreatePackageManager()
                    .executeUsePackageTool(tool.name, packageName)
            }
    )

    handler.registerSuspendTool(
            name = CliToolModeSupport.SEARCH_TOOL_NAME,
            descriptionGenerator = { tool ->
                val query = tool.parameters.find { it.name == "query" }?.value ?: ""
                "Search hidden tool catalog: $query"
            },
            executor = { tool ->
                val useEnglish = isEnglishLanguage()
                val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
                if (runtimeContext?.toolExposureMode != ToolExposureMode.CLI) {
                    return@registerSuspendTool ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = CliToolModeSupport.buildCliModeUnavailableMessage(useEnglish)
                    )
                }

                val query = tool.parameters
                    .firstOrNull { it.name == "query" }
                    ?.value
                    ?.trim()
                    .orEmpty()
                if (query.isBlank()) {
                    return@registerSuspendTool buildToolErrorResult(tool, "Missing required parameter: query")
                }

                val limit = tool.parameters
                    .firstOrNull { it.name == "limit" }
                    ?.value
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.toIntOrNull()
                    ?: CliToolModeSupport.defaultSearchLimit()

                val roleCardToolAccess = resolveCurrentRoleCardToolAccess()
                val hiddenCatalog =
                    CliToolModeSupport.buildHiddenToolCatalog(
                        context = context,
                        packageManager = handler.getOrCreatePackageManager(),
                        roleCardToolAccess = roleCardToolAccess,
                        useEnglish = useEnglish
                    )
                val results = CliToolModeSupport.searchHiddenToolCatalog(
                    catalog = hiddenCatalog,
                    query = query,
                    limit = limit
                )
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(
                        CliToolModeSupport.formatSearchResults(query, results, useEnglish)
                    )
                )
            }
    )

    handler.registerTool(
        name = CliToolModeSupport.PROXY_TOOL_NAME,
        descriptionGenerator = { tool ->
            val targetToolName = tool.parameters.find { it.name == "tool_name" }?.value ?: ""
            "Proxy call to hidden tool: $targetToolName"
        },
        executor = ProxyToolExecutor(this, cliMode = true)
    )
    handler.registerTool(
        name = "package_proxy",
        descriptionGenerator = { tool ->
            val targetToolName = tool.parameters.find { it.name == "tool_name" }?.value ?: ""
            "Proxy call to package tool: $targetToolName"
        },
        executor = ProxyToolExecutor(this, cliMode = false)
    )
}

internal suspend fun ToolRegistrationContext.resolveCurrentRoleCardToolAccess(): ResolvedCharacterCardToolAccess {
    val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
    return CharacterCardToolAccessResolver.getInstance(context).resolve(
        roleCardId = runtimeContext?.callerCardId,
        packageManager = handler.getOrCreatePackageManager()
    )
}
