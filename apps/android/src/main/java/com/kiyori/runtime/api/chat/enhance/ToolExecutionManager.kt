package com.kiyori.runtime.api.chat.enhance

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import com.ai.assistance.operit.data.model.ToolInvocationStatus
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditHasher
import com.kiyori.data.audit.ConversationAuditPayloadInput
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.audit.ConversationAuditSavedOutput
import com.kiyori.data.preferences.CharacterCardToolAccessResolver
import com.kiyori.data.repository.ProviderExecutionRepository
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Action
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Decision
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.util.stream.StreamCollector
import com.kiyori.platform.util.stream.plugins.StreamXmlPlugin
import com.kiyori.platform.util.stream.splitBy
import com.kiyori.platform.util.stream.stream
import com.kiyori.runtime.api.chat.llmprovider.ProviderToolCallIdentityContract
import com.kiyori.runtime.api.chat.llmprovider.ProviderToolCallKey
import com.kiyori.runtime.api.chat.llmprovider.ProviderToolCallSignature
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.platform.util.ChatTrace
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.AIToolHookDecision
import com.kiyori.runtime.tools.PackageProxyParams
import com.kiyori.runtime.tools.ToolExecutor
import com.kiyori.runtime.tools.climode.CliToolModeSupport
import com.kiyori.runtime.tools.climode.ToolExposureMode
import com.kiyori.ui.common.displays.MessageContentParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asContextElement
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.onEach
import org.json.JSONException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 连续只读工具组成一个并行波次（parallel 非空）；有副作用的调用是独立屏障（serial 非空），
 * 必须等待前一波次完成。
 */
internal data class ToolExecutionWave<T>(
    val parallel: List<T> = emptyList(),
    val serial: T? = null,
)

// 只并行互不写入的本地查询。下载会落盘，网页访问共享会话，必须与后续操作保持顺序。
internal val parallelReadTools = setOf(
    "list_files", "read_file", "read_file_part", "read_file_full", "file_exists",
    "find_files", "file_info", "grep_code", "calculate", "ffmpeg_info",
)

/** 移动端限制同时驻留的读缓冲区和协程数量。完成一个即领取下一项，结果顺序归 publication。 */
internal suspend fun <T> runReadWave(items: List<T>, execute: suspend (T) -> Unit) = coroutineScope {
    val next = AtomicInteger()
    List(minOf(items.size, 4)) {
        async {
            while (true) {
                ensureActive()
                val index = next.getAndIncrement()
                if (index >= items.size) break
                execute(items[index])
            }
        }
    }.awaitAll()
    Unit
}

internal fun <T> planToolExecutionWaves(
    items: List<T>,
    isParallelizable: (T) -> Boolean,
): List<ToolExecutionWave<T>> {
    val waves = mutableListOf<ToolExecutionWave<T>>()
    val parallelBuffer = mutableListOf<T>()
    fun flushParallel() {
        if (parallelBuffer.isNotEmpty()) {
            waves += ToolExecutionWave(parallel = parallelBuffer.toList())
            parallelBuffer.clear()
        }
    }
    for (item in items) {
        if (isParallelizable(item)) {
            parallelBuffer += item
        } else {
            flushParallel()
            waves += ToolExecutionWave(serial = item)
        }
    }
    flushParallel()
    return waves
}

/** Utility class for managing tool executions */
object ToolExecutionManager {
    private const val TAG = "ToolExecutionManager"
    private const val PACKAGE_PROXY_TOOL_NAME = "package_proxy"
    private const val PACKAGE_CALLER_NAME_PARAM = "__operit_package_caller_name"
    private const val PACKAGE_CHAT_ID_PARAM = "__operit_package_chat_id"
    private const val PACKAGE_CALLER_CARD_ID_PARAM = "__operit_package_caller_card_id"
    private const val TOOL_SESSION_ID_PARAM = "__operit_tool_session_id"
    private val toolRuntimeContextThreadLocal = ThreadLocal<ToolRuntimeContext?>()

    data class ToolRuntimeContext(
        val callerCardId: String? = null,
        val toolExposureMode: ToolExposureMode = ToolExposureMode.FULL,
        val callerChatId: String? = null,
        val mediaInputs: com.kiyori.runtime.api.chat.llmprovider.ModelMediaInputCapabilities? = null,
        val toolSessionScopeId: String? = null,
        val subtaskExecution: SubtaskExecutionState? = null,
        val screenControlTurn: com.kiyori.runtime.tools.agent.ScreenControlTurn? = null,
    )

    private data class ResolvedToolTarget(
        val tool: AITool,
        val displayName: String,
        val resolutionError: String? = null,
    )

    internal fun ensureOwnLine(content: String): String {
        // XML 块必须从行首开始；模型正文不保证换行，直接拼接会把工具结果误识别为正文。
        val separated = if (content.startsWith("\n")) content else "\n$content"
        return if (separated.endsWith("\n")) separated else "$separated\n"
    }

    internal fun providerResultForInvocation(
        result: ToolResult,
        invocation: ToolInvocation,
    ): ToolResult = result.copy(toolName = invocation.tool.name)

    internal fun projectMediaResult(
        result: ToolResult,
        mediaInputs: com.kiyori.runtime.api.chat.llmprovider.ModelMediaInputCapabilities?,
    ): ToolResult {
        if (mediaInputs == null) return result
        val raw = result.result.toString()
        val projected = com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser.describeUnavailableAttachments(raw, mediaInputs)
        return if (projected == raw) result else result.copy(result = StringResultData(projected))
    }

    internal fun aggregateTerminalToolResult(
        displayToolName: String,
        collectedResults: List<ToolResult>,
    ): ToolResult {
        check(collectedResults.isNotEmpty()) { "Cannot aggregate an empty tool result stream" }
        val lastResult = collectedResults.last()
        val combinedResultString =
            collectedResults
                .joinToString("\n") { result ->
                    (
                        if (result.success) {
                            result.result.toString()
                        } else {
                            "Step error: ${result.error ?: "Unknown error"}" +
                                result.result.toString().takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                        }
                    ).trim()
                }
                .trim()
        return ToolResult(
            toolName = displayToolName,
            success = lastResult.success,
            result = StringResultData(combinedResultString),
            error = lastResult.error,
        )
    }

    private fun resolveToolTarget(tool: AITool): ResolvedToolTarget {
        if (tool.name != PACKAGE_PROXY_TOOL_NAME &&
            tool.name != CliToolModeSupport.PROXY_TOOL_NAME
        ) {
            return ResolvedToolTarget(tool = tool, displayName = tool.name)
        }

        val targetToolName = tool.parameters
            .firstOrNull { it.name == "tool_name" }
            ?.value
            ?.trim()
            .orEmpty()
        if (targetToolName.isBlank()) {
            return ResolvedToolTarget(tool = tool, displayName = tool.name)
        }

        val (forwardedParameters, resolutionError) = resolveProxyParameters(tool)
        return ResolvedToolTarget(
            tool = AITool(name = targetToolName, parameters = forwardedParameters),
            displayName = targetToolName,
            resolutionError = resolutionError,
        )
    }

    private fun resolveDisplayToolName(tool: AITool): String {
        return resolveToolTarget(tool).displayName
    }

    private fun isJsPackageTool(toolName: String, jsPackageNames: Set<String>): Boolean {
        val toolNameParts = toolName.split(':', limit = 2)
        val packageName = toolNameParts.getOrNull(0)
        return toolNameParts.size == 2 &&
            packageName != null &&
            jsPackageNames.contains(packageName)
    }

    internal fun currentToolRuntimeContext(): ToolRuntimeContext? =
        toolRuntimeContextThreadLocal.get()

    /** 脚本异步桥跨线程时显式携带调用上下文，不读取当前界面选中的对话。 */
    internal suspend fun <T> withToolRuntimeContext(context: ToolRuntimeContext?, block: suspend () -> T): T =
        withContext(toolRuntimeContextThreadLocal.asContextElement(context)) { block() }

    private fun addPackageContextParamIfMissing(
        params: MutableList<ToolParameter>,
        name: String,
        value: String?
    ) {
        if (value.isNullOrBlank()) {
            return
        }
        if (params.any { it.name == name }) {
            return
        }
        params.add(ToolParameter(name, value))
    }

    internal sealed class PackageContextInjection {
        data class Ready(val invocation: ToolInvocation) : PackageContextInjection()
        data class Rejected(val result: ToolResult) : PackageContextInjection()
    }

    internal fun injectPackageCallContext(
        invocation: ToolInvocation,
        jsPackageNames: Set<String>,
        callerName: String?,
        callerChatId: String?,
        callerCardId: String?,
        toolSessionScopeId: String?,
        enforceCallerIdentity: Boolean,
    ): ToolInvocation {
        val resolvedTargetTool = if (enforceCallerIdentity) {
            resolveSubtaskTarget(invocation.tool)
        } else {
            resolveToolTarget(invocation.tool).tool
        }
        if (!isJsPackageTool(resolvedTargetTool.name, jsPackageNames)) {
            return invocation
        }

        val updatedParams = invocation.tool.parameters.toMutableList()
        // Session identity is host-owned. Remove both outer and proxy-JSON overrides from the model.
        val authoritativeNames = mutableSetOf(TOOL_SESSION_ID_PARAM)
        if (enforceCallerIdentity) {
            authoritativeNames.add(PACKAGE_CHAT_ID_PARAM)
            authoritativeNames.add(PACKAGE_CALLER_CARD_ID_PARAM)
        }
        updatedParams.removeAll { it.name in authoritativeNames }
        if (invocation.tool.name == PACKAGE_PROXY_TOOL_NAME ||
            invocation.tool.name == CliToolModeSupport.PROXY_TOOL_NAME
        ) {
            val names = updatedParams.filter { it.name == "tool_name" }
            val payloads = updatedParams.filter { it.name == "params" }
            require(names.size == 1) { "Exactly one tool_name parameter is required" }
            require(payloads.size == 1) { "Exactly one params parameter is required" }
            val rawParams = payloads.single()
            run {
                fun injectPayload(paramsObject: JSONObject, targetName: String, depth: Int): JSONObject {
                    require(depth <= 8) { "Subtask proxy nesting exceeds 8 levels" }
                    authoritativeNames.forEach { paramsObject.remove(it) }
                    toolSessionScopeId?.let { paramsObject.put(TOOL_SESSION_ID_PARAM, it) }
                    if (enforceCallerIdentity) {
                        callerChatId?.let { paramsObject.put(PACKAGE_CHAT_ID_PARAM, it) }
                        callerCardId?.let { paramsObject.put(PACKAGE_CALLER_CARD_ID_PARAM, it) }
                        if (targetName == PACKAGE_PROXY_TOOL_NAME || targetName == CliToolModeSupport.PROXY_TOOL_NAME) {
                            val nestedTarget = paramsObject.getString("tool_name")
                            val nestedParams = JSONObject(paramsObject.get("params").toString())
                            paramsObject.put("params", injectPayload(nestedParams, nestedTarget, depth + 1))
                        }
                    }
                    return paramsObject
                }
                val directTarget = names.single().value.trim()
                val paramsObject = injectPayload(JSONObject(rawParams.value), directTarget, 1)
                updatedParams.removeAll { it.name == "params" }
                updatedParams.add(ToolParameter("params", paramsObject.toString()))
            }
        }
        addPackageContextParamIfMissing(updatedParams, PACKAGE_CALLER_NAME_PARAM, callerName)
        addPackageContextParamIfMissing(updatedParams, PACKAGE_CHAT_ID_PARAM, callerChatId)
        addPackageContextParamIfMissing(updatedParams, PACKAGE_CALLER_CARD_ID_PARAM, callerCardId)
        addPackageContextParamIfMissing(updatedParams, TOOL_SESSION_ID_PARAM, toolSessionScopeId)

        return invocation.copy(
            tool = invocation.tool.copy(parameters = updatedParams)
        )
    }

    /** Input errors belong to this tool's result slot, not to the enclosing conversation. */
    internal fun preparePackageCallContext(
        invocation: ToolInvocation,
        jsPackageNames: Set<String>,
        callerName: String?,
        runtimeContext: ToolRuntimeContext,
    ): PackageContextInjection {
        fun rejected(message: String) = PackageContextInjection.Rejected(ToolResult(
            toolName = resolveDisplayToolName(invocation.tool),
            success = false,
            result = StringResultData(""),
            error = message,
        ))
        return try {
            PackageContextInjection.Ready(injectPackageCallContext(
                invocation = invocation,
                jsPackageNames = jsPackageNames,
                callerName = callerName,
                callerChatId = runtimeContext.callerChatId,
                callerCardId = runtimeContext.callerCardId,
                toolSessionScopeId = runtimeContext.toolSessionScopeId,
                enforceCallerIdentity = runtimeContext.subtaskExecution != null,
            ))
        } catch (_: JSONException) {
            rejected("params must be a valid JSON object")
        } catch (error: IllegalArgumentException) {
            rejected(requireNotNull(error.message))
        }
    }

    internal fun isSubtaskDelegationTarget(tool: AITool, containerPackageName: String?): Boolean {
        val resolved = resolveSubtaskTarget(tool)
        val packageName = resolved.name.substringBefore(':')
        val functionName = resolved.name.substringAfter(':', "")
        return functionName == "subagent_run" &&
            (packageName.equals("subagent", ignoreCase = true) ||
                packageName.equals("com.kiyori.subagent_bundle", ignoreCase = true) ||
                containerPackageName.equals("com.kiyori.subagent_bundle", ignoreCase = true))
    }

    /** A delegated run must inspect the real leaf, including proxy calls nested inside proxy params. */
    internal fun resolveSubtaskTarget(tool: AITool): AITool {
        var target = tool
        repeat(9) { depth ->
            if (target.name != PACKAGE_PROXY_TOOL_NAME && target.name != CliToolModeSupport.PROXY_TOOL_NAME) {
                return target
            }
            require(depth < 8) { "Subtask proxy nesting exceeds 8 levels" }
            val names = target.parameters.filter { it.name == "tool_name" }
            val payloads = target.parameters.filter { it.name == "params" }
            require(names.size == 1 && names.single().value.isNotBlank() && payloads.size == 1) {
                "Subtask proxy requires exactly one non-empty tool_name and one params object"
            }
            val payload = JSONObject(payloads.single().value)
            val parameters = mutableListOf<ToolParameter>()
            val keys = payload.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val value = payload.get(name)
                parameters.add(ToolParameter(name, if (value === JSONObject.NULL) "null" else value.toString()))
            }
            target = AITool(names.single().value.trim(), parameters)
        }
        throw IllegalArgumentException("Subtask proxy nesting exceeds 8 levels")
    }

    internal fun withSubtaskEvidence(result: ToolResult, recordId: String): ToolResult = result.copy(
        result = StringResultData("Subtask evidence ID: $recordId\n${result.result}"),
    )

    /** Collect one admitted model call, including cancellation before its final flow emission. */
    internal suspend fun collectSubtaskToolResult(
        state: SubtaskExecutionState,
        tool: AITool,
        displayToolName: String,
        wasExecuted: () -> Boolean = { true },
        source: () -> Flow<ToolResult>,
    ): ToolResult {
        var lastRawResult: ToolResult? = null
        var recorded = false
        fun record(result: ToolResult): SubtaskExecutionState.RecordedResult {
            // recordToolResult stores before invoking the observer. An observer failure must not
            // create a second final record for a tool that already has evidence in the ledger.
            recorded = true
            return state.recordToolResult(tool, result, executed = wasExecuted())
        }
        try {
            val aggregated = aggregateTerminalToolResult(displayToolName, source().onEach { lastRawResult = it }.toList())
            val raw = lastRawResult
            val evidence = if (raw == null) {
                state.stop(SubtaskExecutionState.Reason.EXECUTION_ERROR, aggregated.error)
                record(aggregated)
            } else {
                record(raw)
            }
            return withSubtaskEvidence(aggregated, evidence.id)
        } catch (error: Exception) {
            val cancelled = error is CancellationException
            state.stop(
                if (cancelled) SubtaskExecutionState.Reason.CANCELLED else SubtaskExecutionState.Reason.EXECUTION_ERROR,
                error.message,
            )
            // 只观察到别的执行者的未决状态时，没有可存入子任务证据的工具结果。
            if (!recorded && error !is UnsettledInvocation) {
                val previous = lastRawResult
                val partial = if (previous == null) StringResultData("") else previous.result
                record(ToolResult(
                    toolName = displayToolName,
                    success = false,
                    result = partial,
                    error = if (cancelled) "Tool execution cancelled" else error.message,
                ))
            }
            throw error
        }
    }

    private fun getParameterValue(tool: AITool, name: String): String? {
        return tool.parameters.firstOrNull { it.name == name }?.value?.trim()
    }

    private fun isInvocationAllowedForRoleCard(
        invocation: ToolInvocation,
        roleCardToolAccess: com.kiyori.data.preferences.ResolvedCharacterCardToolAccess
    ): Boolean {
        val toolName = invocation.tool.name.trim()
        val resolvedTarget = resolveToolTarget(invocation.tool)
        val resolvedTargetTool = resolvedTarget.tool

        return when {
            toolName == CliToolModeSupport.SEARCH_TOOL_NAME -> true

            toolName == CliToolModeSupport.PROXY_TOOL_NAME -> {
                resolvedTarget.resolutionError != null ||
                    isResolvedTargetAllowedForRoleCard(resolvedTargetTool, roleCardToolAccess)
            }

            toolName == "use_package" -> {
                if (!roleCardToolAccess.isBuiltinToolAllowed("use_package")) {
                    false
                } else {
                    val sourceName = getParameterValue(invocation.tool, "package_name").orEmpty()
                    sourceName.isBlank() || roleCardToolAccess.isExternalSourceAllowed(sourceName)
                }
            }

            toolName == PACKAGE_PROXY_TOOL_NAME -> {
                if (!roleCardToolAccess.isBuiltinToolAllowed("package_proxy")) {
                    false
                } else {
                    val resolvedTargetName = resolvedTargetTool.name.trim()
                    if (resolvedTargetName.isBlank() || !resolvedTargetName.contains(':')) {
                        true
                    } else {
                        resolvedTarget.resolutionError != null ||
                            isResolvedTargetAllowedForRoleCard(resolvedTargetTool, roleCardToolAccess)
                    }
                }
            }

            toolName.contains(':') -> {
                val sourceName = toolName.substringBefore(':').trim()
                sourceName.isBlank() || roleCardToolAccess.isExternalSourceAllowed(sourceName)
            }

            // 子智能体编排工具随模式开关独立门禁，不在角色卡自定义工具清单中重复维护；
            // 子会话实际执行的其它工具仍完整经过角色卡、权限与只读约束。
            toolName in com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.ALL -> true

            else -> roleCardToolAccess.isBuiltinToolAllowed(toolName)
        }
    }

    private fun buildRoleCardDeniedResult(
        context: Context,
        invocation: ToolInvocation
    ): ToolResult {
        return ToolResult(
            toolName = resolveDisplayToolName(invocation.tool),
            success = false,
            result = StringResultData(""),
            error = context.getString(R.string.character_card_tool_access_denied_runtime)
        )
    }

    private fun isEnglishLanguage(context: Context): Boolean {
        return LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
    }

    private fun buildToolExposureDeniedResult(
        context: Context,
        invocation: ToolInvocation,
        toolExposureMode: ToolExposureMode
    ): ToolResult? {
        val toolName = invocation.tool.name.trim()
        val useEnglish = isEnglishLanguage(context)
        val errorMessage =
            when {
                toolExposureMode == ToolExposureMode.CLI &&
                    !CliToolModeSupport.isCliPublicTool(toolName) -> {
                    CliToolModeSupport.buildCliTopLevelRestrictionErrorMessage(
                        attemptedToolName = resolveDisplayToolName(invocation.tool),
                        useEnglish = useEnglish
                    )
                }

                toolExposureMode == ToolExposureMode.FULL &&
                    CliToolModeSupport.isCliPublicTool(toolName) -> {
                    CliToolModeSupport.buildCliModeUnavailableMessage(useEnglish)
                }

                else -> null
            } ?: return null

        val resultToolName =
            if (toolExposureMode == ToolExposureMode.CLI &&
                !CliToolModeSupport.isCliPublicTool(toolName)
            ) {
                resolveDisplayToolName(invocation.tool)
            } else {
                toolName
            }

        return ToolResult(
            toolName = resultToolName,
            success = false,
            result = StringResultData(""),
            error = errorMessage
        )
    }

    private fun isResolvedTargetAllowedForRoleCard(
        resolvedTarget: AITool,
        roleCardToolAccess: com.kiyori.data.preferences.ResolvedCharacterCardToolAccess
    ): Boolean {
        val resolvedTargetName = resolvedTarget.name.trim()
        if (resolvedTargetName.isBlank()) {
            return true
        }

        val usePackageSourceName =
            if (resolvedTargetName == "use_package") {
                getParameterValue(resolvedTarget, "package_name")
            } else {
                null
            }

        return CliToolModeSupport.isToolNameAllowedForRoleCard(
            toolName = resolvedTargetName,
            usePackageSourceName = usePackageSourceName,
            roleCardToolAccess = roleCardToolAccess
        )
    }

    private fun resolveProxyParameters(tool: AITool): Pair<List<ToolParameter>, String?> {
        val paramsRaw = tool.parameters
            .firstOrNull { it.name == "params" }
            ?.value
            ?.trim()
            .orEmpty()
        if (paramsRaw.isBlank()) {
            return emptyList<ToolParameter>() to "params must be a valid JSON object"
        }

        return try {
            val paramsObject = PackageProxyParams.parse(paramsRaw)
            PackageProxyParams.toToolParameters(paramsObject) to null
        } catch (error: IllegalArgumentException) {
            AppLogger.e(TAG, "package_proxy params parsing failed", error)
            emptyList<ToolParameter>() to (error.message ?: "params must be a valid JSON object")
        }
    }

    /**
     * 从 AI 响应中提取工具调用。
     * @param response AI 的响应字符串。
     * @return 检测到的工具调用列表。
     */
    suspend fun extractToolInvocations(response: String): List<ToolInvocation> {
        val invocations = mutableListOf<ToolInvocation>()
        // 引用的工具 XML 不能进入领取、权限或发布流程。仅解析外层为调用的流分组。
        val content = ChatMarkupRegex.toolProtocolView(response)

        val charStream = content.stream()
        val plugins = listOf(StreamXmlPlugin())
        var offset = 0

        charStream.splitBy(plugins).collect { group ->
            val chunkContent = StringBuilder()
            group.stream.collect { chunk -> chunkContent.append(chunk) }
            val chunkString = chunkContent.toString()
            val start = offset
            offset += chunkString.length

            if (chunkString.isEmpty()) return@collect

            if (group.tag is StreamXmlPlugin &&
                ChatMarkupRegex.isToolTagName(ChatMarkupRegex.extractOpeningTagName(chunkString))
            ) {
                ChatMarkupRegex.toolCallPattern.findAll(chunkString).forEach { toolMatch ->
                    val toolName = toolMatch.groupValues.getOrNull(2) ?: return@forEach
                    val toolBody = toolMatch.groupValues.getOrNull(3).orEmpty()
                    val openingTag = toolMatch.value.substringBefore('>', "")

                    val parameters = mutableListOf<ToolParameter>()
                    MessageContentParser.toolParamPattern.findAll(toolBody)
                        .forEach { paramMatch ->
                            val paramName = paramMatch.groupValues[1]
                            val paramValue = paramMatch.groupValues[2]
                            parameters.add(ToolParameter(paramName, unescapeXml(paramValue)))
                        }

                    val tool = AITool(name = toolName, parameters = parameters)
                    val location = (start + toolMatch.range.first)..(start + toolMatch.range.last)
                    invocations.add(
                        ToolInvocation(
                            tool = tool,
                            rawText = response.substring(location),
                            responseLocation = location,
                            providerName =
                                extractXmlAttribute(openingTag, "provider_name"),
                            providerCallId =
                                extractXmlAttribute(openingTag, "provider_call_id"),
                            providerResponseId =
                                extractXmlAttribute(openingTag, "provider_response_id"),
                        )
                    )
                }
            }
        }

        AppLogger.d(
            TAG,
            "Found ${invocations.size} tool invocations: ${invocations.map { resolveDisplayToolName(it.tool) }}, response=${ChatTrace.describe(response)}"
        )
        return invocations
    }

    /**
     * 在一次工具回合内按 Provider 原始 call_id 建立唯一执行列表。
     *
     * compatible Responses endpoint 没有可持久化的 remote response ID 时，数据库账本不能
     * 伪造远端身份；当前回合仍必须阻止同一 call_id 被重复执行。相同身份的同名同参调用只保留
     * 第一份，身份冲突则在任何权限检查或副作用前失败。
     */
    internal fun normalizeProviderInvocations(
        invocations: List<ToolInvocation>,
    ): List<ToolInvocation> {
        if (invocations.size < 2) {
            return invocations
        }

        val signatures = linkedMapOf<ProviderToolCallKey, ProviderToolCallSignature>()
        val normalized = ArrayList<ToolInvocation>(invocations.size)
        for (invocation in invocations) {
            val key =
                ProviderToolCallIdentityContract.key(
                    providerName = invocation.providerName,
                    callId = invocation.providerCallId,
                    responseId = invocation.providerResponseId,
                )
            if (key == null) {
                normalized.add(invocation)
                continue
            }

            val signature =
                ProviderToolCallIdentityContract.signature(
                    toolName = invocation.tool.name,
                    argumentsJson = canonicalToolArguments(invocation),
                )
            val existing = signatures[key]
            if (existing == null) {
                signatures[key] = signature
                normalized.add(invocation)
            } else {
                ProviderToolCallIdentityContract.requireSame(key, existing, signature)
            }
        }
        return normalized
    }

    private fun extractXmlAttribute(
        openingTag: String,
        attributeName: String,
    ): String? {
        if (openingTag.isEmpty()) {
            return null
        }
        val match =
            Regex("""\b${Regex.escape(attributeName)}="([^"]*)"""")
                .find(openingTag)
                ?: return null
        return unescapeXml(match.groupValues[1]).takeIf { it.isNotBlank() }
    }

    /**
     * Unescapes XML special characters
     * @param input The XML escaped string
     * @return Unescaped string
     */
    private fun unescapeXml(input: String): String {
        var result = input

        // 处理 CDATA 标记
        if (result.startsWith("<![CDATA[") && result.endsWith("]]>")) {
            result = result.substring(9, result.length - 3)
        }

        // 即使没有完整的 CDATA 标记，也尝试清理末尾的 ]]> 和开头的 <![CDATA[
        if (result.endsWith("]]>")) {
            result = result.substring(0, result.length - 3)
        }

        if (result.startsWith("<![CDATA[")) {
            result = result.substring(9)
        }

        return result.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
    }

    /**
     * Execute a tool safely, with parameter validation
     *
     * @param invocation The tool invocation to execute
     * @param executor The tool executor to use
     * @return The result of the tool execution
     */
    fun executeToolSafely(
        invocation: ToolInvocation,
        executor: ToolExecutor,
        toolHandler: AIToolHandler? = null,
        admitExecution: (() -> ToolResult?)? = null,
    ): Flow<ToolResult> =
        flow {
            // 将参数校验与 invokeAndStream 构建统一纳入 Flow 故障隔离边界，
            // 防止第三方脚本/插件在同步阶段抛出异常直接中断整个对话回合。
            val validationResult = executor.validateParameters(invocation.tool)
            if (!validationResult.valid) {
                emit(
                    ToolResult(
                        toolName = invocation.tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Invalid parameters: ${validationResult.errorMessage}"
                    )
                )
                return@flow
            }

            val rejection = admitExecution?.invoke()
            if (rejection != null) {
                emit(rejection)
                return@flow
            }

            executor.invokeAndStream(invocation.tool).collect { emit(it) }
        }.catch { e ->
            // 工具主动抛出取消时，Flow.catch 在调用 Job 仍活跃的情形也可能捕获它。
            // 取消必须回到统一账本收尾，不能伪造成正常结束的失败结果。
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Tool execution error: ${invocation.tool.name}", e)
            toolHandler?.notifyToolExecutionError(invocation.tool, e)
            val errorDetail =
                e.message?.trim()?.takeIf { it.isNotEmpty() }
                    ?: e::class.java.simpleName
            emit(
                ToolResult(
                    toolName = invocation.tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Tool execution error: $errorDetail"
                )
            )
        }

    /**
     * Check if a tool requires permission and verify if it has permission
     *
     * @param toolHandler The AIToolHandler instance to use for permission checks
     * @param invocation The tool invocation to check permissions for
     * @return A pair containing (has permission, error result if no permission)
     */
    suspend fun checkToolPermission(
        toolHandler: AIToolHandler,
        invocation: ToolInvocation,
        toolExposureMode: ToolExposureMode = ToolExposureMode.FULL,
        policyContext: Context? = com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin.currentAppContext(),
    ): Pair<Boolean, ToolResult?> = checkInvocationPermission(
        invocation,
        toolExposureMode,
        policyContext = policyContext,
        checker = { toolHandler.getToolPermissionSystem().checkToolPermission(it) },
        observed = { tool, granted, reason ->
            toolHandler.notifyToolPermissionChecked(tool, granted = granted, reason = reason)
        },
    )

    // 注入实际批准/事件函数，允许 JVM 直接验证生产分支而不创建 Android 全局 owner。
    internal suspend fun checkInvocationPermission(
        invocation: ToolInvocation,
        toolExposureMode: ToolExposureMode = ToolExposureMode.FULL,
        checker: suspend (AITool) -> Boolean,
        policyContext: Context? = com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin.currentAppContext(),
        observed: (AITool, Boolean, String?) -> Unit = { _, _, _ -> },
    ): Pair<Boolean, ToolResult?> {
        val resolvedTarget = resolveToolTarget(invocation.tool)
        resolvedTarget.resolutionError?.let { errorMessage ->
            val errorResult =
                ToolResult(
                    toolName = resolvedTarget.displayName,
                    success = false,
                    result = StringResultData(""),
                    error = errorMessage,
                )
            observed(
                resolvedTarget.tool,
                false,
                errorMessage,
            )
            return Pair(false, errorResult)
        }
        val permissionTool = resolvedTarget.tool

        val callerChatId = currentToolRuntimeContext()?.callerChatId
        if (!callerChatId.isNullOrBlank()) {
            val policyDenial = runCatching {
                val ctx = checkNotNull(policyContext) { "Subagent policy context unavailable" }
                val coordinator = com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator.getInstance(ctx)
                if (toolExposureMode == ToolExposureMode.CLI &&
                    invocation.tool.name == CliToolModeSupport.SEARCH_TOOL_NAME
                ) {
                    coordinator.evaluateToolAccess(callerChatId, invocation.tool)
                } else {
                    coordinator.evaluateToolAccess(callerChatId, permissionTool)
                }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                // 纯推理和显式拒绝也可能禁止读取，策略查询失败时不能豁免只读工具。
                "Unable to verify subagent permission policy for '${permissionTool.name}'."
            }
            if (!policyDenial.isNullOrBlank()) {
                observed(permissionTool, false, policyDenial)
                return Pair(
                    false,
                    ToolResult(
                        toolName = resolvedTarget.displayName,
                        success = false,
                        result = StringResultData(""),
                        error = policyDenial,
                    ),
                )
            }
        }

        if (toolExposureMode == ToolExposureMode.CLI &&
            (invocation.tool.name == CliToolModeSupport.SEARCH_TOOL_NAME ||
                invocation.tool.name == CliToolModeSupport.PROXY_TOOL_NAME)
        ) {
            observed(
                permissionTool,
                true,
                "CLI public tool"
            )
            return Pair(true, null)
        }

        // 模型正文/参数不是授权事实。deny_tool 或同名文件不能覆盖用户 ASK/FORBID。
        val hasPermission = checker(permissionTool)

        // 如果权限被拒绝，创建错误结果
        if (!hasPermission) {
            val errorResult =
                ToolResult(
                    toolName = resolvedTarget.displayName,
                    success = false,
                    result = StringResultData(""),
                    error = "User cancelled the tool execution."
                )
            observed(
                permissionTool,
                false,
                errorResult.error
            )
            return Pair(false, errorResult)
        }

        // SUB-07：在权限校验通过后、真正执行工具前原子预占子智能体 max_tool_calls 配额，防止单轮并发批次突破上限。
        if (!callerChatId.isNullOrBlank() && policyContext != null) {
            val budgetDenial = runCatching {
                com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator
                    .getInstance(policyContext)
                    .tryReserveSubagentToolCallBudget(callerChatId)
            }.getOrNull()
            if (!budgetDenial.isNullOrBlank()) {
                observed(permissionTool, false, budgetDenial)
                return Pair(
                    false,
                    ToolResult(
                        toolName = resolvedTarget.displayName,
                        success = false,
                        result = StringResultData(""),
                        error = budgetDenial,
                    ),
                )
            }
        }

        observed(permissionTool, true, null)
        return Pair(true, null)
    }

    /**
     *
     * 执行工具调用，包括权限检查、并行/串行执行和结果聚合。
     * @param invocations 要执行的工具调用列表。
     * @param toolHandler AIToolHandler 的实例。
     * @param packageManager PackageManager 的实例。
     * @param collector 用于实时输出结果的 StreamCollector。
     * @return 所有工具执行结果的列表。
     */
    suspend fun executeInvocations(
        invocations: List<ToolInvocation>,
        context: Context,
        toolHandler: AIToolHandler,
        packageManager: PackageManager,
        collector: StreamCollector<String>,
        toolExposureMode: ToolExposureMode = ToolExposureMode.FULL,
        callerName: String? = null,
        callerChatId: String? = null,
        callerCardId: String? = null,
        mediaInputs: com.kiyori.runtime.api.chat.llmprovider.ModelMediaInputCapabilities? = null,
        subtaskExecution: SubtaskExecutionState? = null,
        screenControlTurn: com.kiyori.runtime.tools.agent.ScreenControlTurn? = null,
        onPublished: ((AITool, ToolResult) -> Unit)? = null,
    ): List<ToolResult> = coroutineScope {
        // 只读审查连代理解析、包激活与扩展拦截都不能进入。
        if (subtaskExecution?.reviewOnly == true) {
            subtaskExecution.stop(SubtaskExecutionState.Reason.PERMISSION_DENIED, "Review cannot execute tools")
            throw IllegalStateException(subtaskExecution.stopMessage())
        }
        val normalizedInvocations = normalizeProviderInvocations(invocations)
        val auditedChatId = callerChatId?.takeIf { chatId -> chatId.isNotBlank() }
        val conversationAuditRepository =
            auditedChatId?.let { ConversationAuditRepository.from(context) }
        auditedChatId?.let { chatId ->
            val repository = requireNotNull(conversationAuditRepository)
            normalizedInvocations.forEach { invocation ->
                appendToolRequestAudit(
                    repository = repository,
                    chatId = chatId,
                    invocation = invocation,
                )
            }
        }
        if (normalizedInvocations.size != invocations.size) {
            AppLogger.w(
                TAG,
                "Provider-native duplicate tool calls removed before execution: " +
                    "${invocations.size} -> ${normalizedInvocations.size}"
            )
        }

        // 默认工具注册现在可能在启动阶段被延后；这里确保在真正执行工具前已完成注册
        // registerDefaultTools() 是幂等且线程安全的，可安全重复调用
        withContext(Dispatchers.Default) {
            toolHandler.registerDefaultTools()
        }

        val roleCardToolAccess = if (callerCardId.isNullOrBlank()) {
            null
        } else {
            runCatching {
                CharacterCardToolAccessResolver
                    .getInstance(context)
                    .resolve(callerCardId, packageManager)
            }.onFailure { error ->
                AppLogger.e(TAG, "角色卡工具权限解析失败: callerCardId=$callerCardId", error)
            }.getOrNull()
        }
        val toolRuntimeContext =
            ToolRuntimeContext(
                callerCardId = callerCardId,
                toolExposureMode = toolExposureMode,
                callerChatId = callerChatId,
                mediaInputs = mediaInputs,
                toolSessionScopeId = subtaskExecution?.toolSessionScopeId ?: callerChatId,
                subtaskExecution = subtaskExecution,
                screenControlTurn = screenControlTurn,
            )
        val providerExecutionRepository =
            if (
                normalizedInvocations.any { invocation ->
                    !invocation.providerResponseId.isNullOrBlank()
                }
            ) {
                ProviderExecutionRepository.from(context)
            } else {
                null
            }

        val subtaskRecordedIndices = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        val durationMsByIndex = java.util.concurrent.ConcurrentHashMap<Int, Long>()
        val publication = ToolResultPublication(
            count = normalizedInvocations.size,
            prepare = { result ->
                // 执行账本与原始审计已提交后再保存对话投影；结果落盘被取消不能让已执行副作用重跑。
                com.kiyori.runtime.tools.ToolResponseBudget.project(context, result, callerChatId)
            },
            publishIntermediate = { index, result ->
                // 中间结果也走同一发布互斥锁，不能与终态结果或其它并行调用交错写入共享流。
                emitToolResult(
                    result = result,
                    invocation = normalizedInvocations[index],
                    collector = collector,
                    providerResultTerminal = false,
                )
            },
        ) { index, result ->
            val invocation = normalizedInvocations[index]
            val published = if (subtaskExecution == null || index in subtaskRecordedIndices) result else {
                val target = runCatching { resolveSubtaskTarget(invocation.tool) }.getOrElse { invocation.tool }
                val evidence = subtaskExecution.recordToolResult(target, result, executed = false)
                withSubtaskEvidence(result, evidence.id)
            }
            emitToolResult(
                published.copy(toolName = resolveDisplayToolName(invocation.tool)),
                invocation,
                collector,
                durationMs = durationMsByIndex[index],
            )
            onPublished?.invoke(resolveToolTarget(invocation.tool).tool, published)
        }

        // 在权限弹窗前登记稳定身份。已完成结果仍经过原权限/暴露检查，避免权限撤销后泄露结果。
        val authorizationReceipts = mutableMapOf<Int, ToolInvocationLedgerEntity>()
        val settledFailures = linkedMapOf<Int, ToolResult>()
        for ((index, invocation) in normalizedInvocations.withIndex()) {
            val receipt = prepareToolLedgerRegistration(invocation, providerExecutionRepository) ?: continue
            val observed = requireNotNull(providerExecutionRepository).coordinateToolInvocation(receipt, Action.INSPECT)
            observed.requireUsableDecision(Action.INSPECT, subtaskExecution)
            if (observed.decision in confirmedFailures) {
                settledFailures[index] = providerResultForInvocation(observed.confirmedFailure(), invocation)
            } else {
                authorizationReceipts[index] = observed.invocation
            }
        }
        // 整批观察完成后才交付已定拒绝，避免后项尚未决时先发出前项的终态。
        for ((index, result) in settledFailures) publication.complete(index, result)

        suspend fun recordAuthorization(index: Int, granted: Boolean) {
            val receipt = authorizationReceipts[index] ?: return
            val action = if (granted) Action.APPROVE else Action.DENY
            val updated = requireNotNull(providerExecutionRepository).coordinateToolInvocation(receipt, action)
            // 等待权限期间原调用可能已进入取消流程。此时本地拒绝不能替它闭合历史。
            updated.requireUsableDecision(action, subtaskExecution)
            authorizationReceipts[index] = updated.invocation
        }

        // 1. 顶层工具暴露模式拦截
        val toolExposurePermittedInvocations = mutableListOf<IndexedValue<ToolInvocation>>()
        for ((index, invocation) in normalizedInvocations.withIndex()) {
            if (index in settledFailures) continue
            if (subtaskExecution != null) {
                val rejection = try {
                    val target = resolveSubtaskTarget(invocation.tool)
                    val container = packageManager.resolveToolPkgSubpackageRuntimeInternal(target.name.substringBefore(':'))?.containerPackageName
                    when {
                        subtaskExecution.isStopped() -> subtaskExecution.stopMessage()
                        isSubtaskDelegationTarget(invocation.tool, container) -> {
                            subtaskExecution.stop(SubtaskExecutionState.Reason.DELEGATION_DENIED, "A subtask cannot delegate another subagent task")
                            subtaskExecution.stopMessage()
                        }
                        else -> null
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    subtaskExecution.stop(SubtaskExecutionState.Reason.EXECUTION_ERROR, "Invalid subtask proxy")
                    "Invalid subtask proxy"
                }
                if (rejection != null) {
                    recordAuthorization(index, false)
                    val rejectedResult = ToolResult(invocation.tool.name, false, StringResultData(""), rejection)
                    appendToolResultAudit(conversationAuditRepository, callerChatId, invocation, rejectedResult,
                        "TOOL_CALL_FAILED", "子任务边界拒绝工具调用")
                    publication.complete(index, providerResultForInvocation(rejectedResult, invocation))
                    continue
                }
            }
            val deniedResult = buildToolExposureDeniedResult(context, invocation, toolExposureMode)
            if (deniedResult == null) {
                toolExposurePermittedInvocations.add(IndexedValue(index, invocation))
            } else {
                recordAuthorization(index, false)
                appendToolResultAudit(
                    repository = conversationAuditRepository,
                    chatId = callerChatId,
                    invocation = invocation,
                    result = deniedResult,
                    eventType = "TOOL_CALL_FAILED",
                    summary = "工具调用被工具暴露策略拒绝",
                )
                toolHandler.notifyToolExecutionResult(invocation.tool, deniedResult)
                subtaskExecution?.stop(SubtaskExecutionState.Reason.PERMISSION_DENIED, deniedResult.error)
                publication.complete(index, providerResultForInvocation(deniedResult, invocation))
            }
        }

        // 2. 角色卡工具权限拦截（优先于权限弹窗与包自动激活）
        val roleCardPermittedInvocations = mutableListOf<IndexedValue<ToolInvocation>>()
        for ((index, invocation) in toolExposurePermittedInvocations) {
            val deniedResult = if (roleCardToolAccess?.customEnabled == true &&
                !isInvocationAllowedForRoleCard(invocation, roleCardToolAccess)
            ) {
                buildRoleCardDeniedResult(context, invocation)
            } else {
                null
            }

            if (deniedResult == null) {
                roleCardPermittedInvocations.add(IndexedValue(index, invocation))
            } else {
                recordAuthorization(index, false)
                appendToolResultAudit(
                    repository = conversationAuditRepository,
                    chatId = callerChatId,
                    invocation = invocation,
                    result = deniedResult,
                    eventType = "TOOL_CALL_FAILED",
                    summary = "工具调用被角色卡权限策略拒绝",
                )
                toolHandler.notifyToolExecutionResult(invocation.tool, deniedResult)
                subtaskExecution?.stop(SubtaskExecutionState.Reason.PERMISSION_DENIED, deniedResult.error)
                publication.complete(index, providerResultForInvocation(deniedResult, invocation))
            }
        }

        // 3. Hook 拦截与权限检查
        val permittedInvocations = mutableListOf<IndexedValue<ToolInvocation>>()
        for ((index, invocation) in roleCardPermittedInvocations) {
            toolHandler.notifyToolCallRequested(invocation.tool)
            val interceptionTool = resolveToolTarget(invocation.tool).tool
            when (val interception = toolHandler.checkToolInterception(interceptionTool)) {
                AIToolHookDecision.Allow -> {
                    // 权限检查也属于该次工具调用：必须在 callerChatId 上下文中运行，
                    // 这样只读门禁与后台审批路由读取的是本回合真实对话，而不是空的 ThreadLocal。
                    val (hasPermission, errorResult) = withToolRuntimeContext(toolRuntimeContext) {
                        checkToolPermission(toolHandler, invocation, toolExposureMode, context)
                    }
                    recordAuthorization(index, hasPermission)
                    if (hasPermission) {
                        permittedInvocations.add(IndexedValue(index, invocation))
                    } else {
                        errorResult?.let {
                            appendToolResultAudit(
                                repository = conversationAuditRepository,
                                chatId = callerChatId,
                                invocation = invocation,
                                result = it,
                                eventType = "TOOL_CALL_FAILED",
                                summary = "工具调用未获得所需权限",
                            )
                            subtaskExecution?.stop(SubtaskExecutionState.Reason.PERMISSION_DENIED, it.error)
                publication.complete(index, providerResultForInvocation(it, invocation))
                        }
                    }
                }

                is AIToolHookDecision.Block -> {
                    recordAuthorization(index, false)
                    val interceptedResult =
                        toolHandler.buildToolInterceptionResult(
                            resolveDisplayToolName(invocation.tool),
                            interception
                        )
                    appendToolResultAudit(
                        repository = conversationAuditRepository,
                        chatId = callerChatId,
                        invocation = invocation,
                        result = interceptedResult,
                        eventType = "TOOL_CALL_FAILED",
                        summary = "工具调用被 Tool Hook 拦截",
                    )
                    toolHandler.notifyToolExecutionResult(invocation.tool, interceptedResult)
                    toolHandler.notifyToolExecutionFinished(invocation.tool)
                    subtaskExecution?.stop(SubtaskExecutionState.Reason.PERMISSION_DENIED, interceptedResult.error)
                publication.complete(index, providerResultForInvocation(interceptedResult, invocation))
                }
            }
        }

        val jsPackageNames = packageManager.getAvailablePackages().keys +
            packageManager.toolPkgSubpackageByPackageNameInternal.values.map { it.subpackageId }
        val injectedInvocations = mutableListOf<IndexedValue<ToolInvocation>>()
        for ((index, invocation) in permittedInvocations) {
            when (val prepared = preparePackageCallContext(invocation, jsPackageNames, callerName, toolRuntimeContext)) {
                is PackageContextInjection.Ready -> injectedInvocations.add(IndexedValue(index, prepared.invocation))
                is PackageContextInjection.Rejected -> {
                    // 已通过权限检查的调用在上下文校验失败时必须结算为 DENIED，否则账本停在 AUTHORIZED。
                    recordAuthorization(index, false)
                    subtaskExecution?.stop(SubtaskExecutionState.Reason.EXECUTION_ERROR, prepared.result.error)
                    appendToolResultAudit(conversationAuditRepository, callerChatId, invocation, prepared.result,
                        "TOOL_CALL_FAILED", "工具上下文校验失败")
                    publication.complete(index, providerResultForInvocation(prepared.result, invocation))
                }
            }
        }

        suspend fun executeAdmitted(index: Int, invocation: ToolInvocation): ToolResult {
            var executed = false
            // 证据槽与真实执行分开：账本复用、参数拒绝和预算拒绝均不消耗工具次数。
            subtaskRecordedIndices.add(index)
            suspend fun execute(): ToolResult {
                val startedAtNanos = System.nanoTime()
                return try {
                    executeTool(
                        invocation,
                        toolHandler,
                        packageManager,
                        collector,
                        toolRuntimeContext,
                        providerExecutionRepository,
                        authorizationReceipts[index],
                        conversationAuditRepository,
                        callerChatId,
                        admitExecution = {
                            if (subtaskExecution != null && !subtaskExecution.tryStartTool()) {
                                ToolResult(invocation.tool.name, false, StringResultData(""), subtaskExecution.stopMessage())
                            } else {
                                executed = true
                                null
                            }
                        },
                        emitIntermediate = { intermediate -> publication.intermediate(index, intermediate) },
                    )
                } finally {
                    val elapsedMs = ((System.nanoTime() - startedAtNanos) / 1_000_000L).coerceAtLeast(0L)
                    durationMsByIndex[index] = elapsedMs
                }
            }
            return if (subtaskExecution == null) execute() else collectSubtaskToolResult(
                subtaskExecution, resolveSubtaskTarget(invocation.tool), resolveDisplayToolName(invocation.tool),
                source = { flow { emit(execute()) } },
                wasExecuted = { executed },
            )
        }


        // 4. 按模型调用顺序分波次：连续只读工具或子智能体编排工具并行（子智能体并发度由协调器动态闸门限流），
        // 遇到有副作用的串行工具先等待前序波次完成，避免 read_file(A)+edit_file(A) 同批竞争，同时保持同一批串行工具顺序。
        val executionWaves = planToolExecutionWaves(injectedInvocations) { indexed ->
            val name = indexed.value.tool.name
            name in parallelReadTools || name in com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.PARALLEL_ORCHESTRATION
        }

        // 5. 逐波次执行；每波结束（含并行 awaitAll）后才会启动后续调用。
        for (wave in executionWaves) {
            val serial = wave.serial
            if (serial != null) {
                val (index, invocation) = serial
                val result = executeAdmitted(index, invocation)
                publication.complete(index, result)
            } else if (wave.parallel.isNotEmpty()) {
                val hasSubagentCalls = wave.parallel.any {
                    it.value.tool.name in com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.PARALLEL_ORCHESTRATION
                }
                if (hasSubagentCalls) {
                    coroutineScope {
                        val orchestrationCalls = wave.parallel.filter {
                            it.value.tool.name in com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.PARALLEL_ORCHESTRATION
                        }
                        val readCalls = wave.parallel.filter {
                            it.value.tool.name !in com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.PARALLEL_ORCHESTRATION
                        }
                        val orchestrationJobs = orchestrationCalls.map { (index, invocation) ->
                            async {
                                val result = executeAdmitted(index, invocation)
                                publication.complete(index, result)
                            }
                        }
                        // 混合波次中的本地只读工具仍受限最多 4 路，不被编排调用放开资源预算。
                        if (readCalls.isNotEmpty()) {
                            runReadWave(readCalls) { (index, invocation) ->
                                val result = executeAdmitted(index, invocation)
                                publication.complete(index, result)
                            }
                        }
                        orchestrationJobs.awaitAll()
                    }
                } else {
                    runReadWave(wave.parallel) { (index, invocation) ->
                        val result = executeAdmitted(index, invocation)
                        publication.complete(index, result)
                    }
                }
            }
        }

        publication.results()
    }

    /**
     * 执行与审计单个调用；最终协议由批次按调用位置发布
     */
    private suspend fun executeTool(
        invocation: ToolInvocation,
        toolHandler: AIToolHandler,
        packageManager: PackageManager,
        collector: StreamCollector<String>,
        runtimeContext: ToolRuntimeContext,
        providerExecutionRepository: ProviderExecutionRepository?,
        authorizationReceipt: ToolInvocationLedgerEntity?,
        conversationAuditRepository: ConversationAuditRepository?,
        callerChatId: String?,
        admitExecution: (() -> ToolResult?)? = null,
        emitIntermediate: suspend (ToolResult) -> Unit,
    ): ToolResult {
        val toolName = invocation.tool.name
        val displayToolName = resolveDisplayToolName(invocation.tool)

        return withContext(toolRuntimeContextThreadLocal.asContextElement(runtimeContext)) {
            var ledgerIdentity: ToolLedgerIdentity? = null
            var ledgerSettled = false
            var ownerResultReady = false
            try {
                val ledgerClaim =
                    ToolExecutionLifecycle.acquire(
                        claim = {
                            prepareToolLedgerClaim(
                                invocation = invocation,
                                repository = providerExecutionRepository,
                                authorizationReceipt = authorizationReceipt,
                                subtaskExecution = runtimeContext.subtaskExecution,
                            )
                        },
                        received = { claim ->
                            if (claim is ToolLedgerClaim.Execute) ledgerIdentity = claim.identity
                        },
                    )
                when (ledgerClaim) {
                    null -> Unit
                    is ToolLedgerClaim.Execute -> ledgerIdentity = ledgerClaim.identity
                    is ToolLedgerClaim.Reuse -> {
                        appendToolResultAudit(
                            repository = conversationAuditRepository,
                            chatId = callerChatId,
                            invocation = invocation,
                            result = ledgerClaim.result,
                            eventType = "TOOL_CALL_REUSED",
                            summary = "复用已持久化的工具执行结果",
                        )

                        toolHandler.notifyToolExecutionResult(invocation.tool, ledgerClaim.result)
                        return@withContext providerResultForInvocation(
                            ledgerClaim.result,
                            invocation,
                        )
                    }

                    is ToolLedgerClaim.DoNotExecute -> {
                        appendToolResultAudit(
                            repository = conversationAuditRepository,
                            chatId = callerChatId,
                            invocation = invocation,
                            result = ledgerClaim.result,
                            eventType = "TOOL_CALL_FAILED",
                            summary = "工具账本拒绝重复执行",
                        )

                        toolHandler.notifyToolExecutionResult(invocation.tool, ledgerClaim.result)
                        return@withContext providerResultForInvocation(
                            ledgerClaim.result,
                            invocation,
                        )
                    }
                }

                val executor = withContext(Dispatchers.IO) {
                    toolHandler.getToolExecutorOrActivate(toolName)
                }
                if (executor == null) {
                    val errorMessage =
                        buildToolNotAvailableErrorMessage(toolName, packageManager, toolHandler)
                    val notAvailableResult =
                        ToolResult(
                            toolName = displayToolName,
                            success = false,
                            result = StringResultData(""),
                            error = errorMessage
                        )
                    appendToolResultAudit(
                        repository = conversationAuditRepository,
                        chatId = callerChatId,
                        invocation = invocation,
                        result = notAvailableResult,
                        eventType = "TOOL_CALL_FAILED",
                        summary = "工具不可用",
                    )

                    ownerResultReady = true
                    completeToolLedger(
                        repository = providerExecutionRepository,
                        identity = ledgerIdentity,
                        result = notAvailableResult,
                    )
                    ledgerSettled = ledgerIdentity != null
                    toolHandler.notifyToolExecutionResult(invocation.tool, notAvailableResult)
                    return@withContext providerResultForInvocation(notAvailableResult, invocation)
                }

                toolHandler.notifyToolExecutionStarted(invocation.tool)
                appendToolStartedAudit(
                    repository = conversationAuditRepository,
                    chatId = callerChatId,
                    invocation = invocation,
                )

                val collectedResults = mutableListOf<ToolResult>()
                var bufferedResult: ToolResult? = null
                executeToolSafely(invocation, executor, toolHandler, admitExecution).collect { rawResult ->
                    // 扩展也可能产出媒体链接。交付前标明不可用内容，不能污染后续请求和持久历史。
                    val result = projectMediaResult(rawResult, runtimeContext.mediaInputs)
                    collectedResults.add(result)
                    appendToolResultAudit(
                        repository = conversationAuditRepository,
                        chatId = callerChatId,
                        invocation = invocation,
                        result = rawResult,
                        eventType = "TOOL_RESULT_EMITTED",
                        summary = "工具返回了一个语义结果",
                    )
                    // 保留一个元素即可在不猜测 Flow 未来状态的前提下标出中间结果；下一元素到达
                    // 时前一项必然不是 Provider 最终结果，Flow 正常结束后缓冲项才是最终结果。
                    bufferedResult?.let { intermediateResult ->
                        emitIntermediate(intermediateResult)
                    }
                    bufferedResult = result
                }

                // 为此调用聚合最终结果
                if (collectedResults.isEmpty()) {
                    val emptyResult =
                        ToolResult(
                            toolName = displayToolName,
                            success = false,
                            result = StringResultData(""),
                            error = "The tool execution returned no results."
                        )
                    appendToolResultAudit(
                        repository = conversationAuditRepository,
                        chatId = callerChatId,
                        invocation = invocation,
                        result = emptyResult,
                        eventType = "TOOL_CALL_FAILED",
                        summary = "工具执行未返回结果",
                    )

                    ownerResultReady = true
                    completeToolLedger(
                        repository = providerExecutionRepository,
                        identity = ledgerIdentity,
                        result = emptyResult,
                    )
                    ledgerSettled = ledgerIdentity != null
                    toolHandler.notifyToolExecutionResult(invocation.tool, emptyResult)
                    return@withContext providerResultForInvocation(emptyResult, invocation)
                }

                val finalResult =
                    aggregateTerminalToolResult(
                        displayToolName = displayToolName,
                        collectedResults = collectedResults,
                    )
                ownerResultReady = true
                completeToolLedger(
                    repository = providerExecutionRepository,
                    identity = ledgerIdentity,
                    result = finalResult,
                )
                ledgerSettled = ledgerIdentity != null
                appendToolResultAudit(
                    repository = conversationAuditRepository,
                    chatId = callerChatId,
                    invocation = invocation,
                    result = finalResult,
                    eventType =
                        if (finalResult.success) {
                            "TOOL_CALL_COMPLETED"
                        } else {
                            "TOOL_CALL_FAILED"
                        },
                    summary =
                        if (finalResult.success) {
                            "工具调用已完成"
                        } else {
                            "工具调用以失败结果完成"
                        },
                )
                toolHandler.notifyToolExecutionResult(invocation.tool, finalResult)
                return@withContext providerResultForInvocation(finalResult, invocation)
            } catch (unsettled: UnsettledInvocation) {
                // 未取得执行权，不替真正的 owner 写 FAIL 或发布失败审计。
                throw unsettled
            } catch (error: Exception) {
                ToolExecutionLifecycle.settleFailure(
                    original = error,
                    ledger = {
                        if (!ledgerSettled) {
                            failToolLedger(
                                repository = providerExecutionRepository,
                                identity = ledgerIdentity,
                                error = error,
                                resultCommitUnknown = ownerResultReady,
                            )
                        }
                    },
                    audit = {
                        if (conversationAuditRepository != null && !callerChatId.isNullOrBlank()) {
                            conversationAuditRepository.appendEvent(
                                ConversationAuditEventRequest(
                                    chatId = callerChatId,
                                    category = "TOOL",
                                    eventType = if (ownerResultReady || error is CancellationException) "TOOL_CALL_UNKNOWN" else "TOOL_CALL_FAILED",
                                    actor = "KIYORI",
                                    summary = if (ownerResultReady || error is CancellationException) "工具执行结果待确认：$displayToolName" else "工具执行抛出异常：$displayToolName",
                                    providerCallId = invocation.providerCallId,
                                    terminalState = if (ownerResultReady || error is CancellationException) "UNKNOWN" else "FAILED",
                                    completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                                    payloads = listOf(
                                        ConversationAuditPayloadInput.text(
                                            label = "tool_error",
                                            role = "error",
                                            value = error.stackTraceToString(),
                                            mediaType = "text/x-java-stacktrace",
                                        ),
                                    ),
                                ),
                            )
                        }
                    },
                    failed = { stage, cleanup ->
                        AppLogger.e(TAG, "工具异常收尾失败: $stage", cleanup)
                    },
                )
                throw error
            } finally {
                toolHandler.notifyToolExecutionFinished(invocation.tool)
            }
        }
    }

    private data class ToolLedgerIdentity(val receipt: ToolInvocationLedgerEntity)

    private sealed interface ToolLedgerClaim {
        data class Execute(val identity: ToolLedgerIdentity) : ToolLedgerClaim
        data class Reuse(val result: ToolResult) : ToolLedgerClaim
        data class DoNotExecute(val result: ToolResult) : ToolLedgerClaim
    }

    private suspend fun prepareToolLedgerRegistration(
        invocation: ToolInvocation,
        repository: ProviderExecutionRepository?,
    ): ToolInvocationLedgerEntity? {
        val remoteResponseId = invocation.providerResponseId?.takeIf { it.isNotBlank() } ?: return null
        requireNotNull(repository) { "Provider execution repository is required for provider-native tool calls" }
        val provider = requireNotNull(invocation.providerName?.takeIf { it.isNotBlank() })
        val callId = requireNotNull(invocation.providerCallId?.takeIf { it.isNotBlank() })
        val execution = requireNotNull(repository.getExecutionByRemoteResponse(provider, remoteResponseId))
        val arguments = canonicalToolArguments(invocation)
        val now = System.currentTimeMillis()
        return repository.registerToolInvocation(ToolInvocationLedgerEntity(
            provider = provider, remoteResponseId = remoteResponseId, callId = callId,
            localExecutionId = execution.localExecutionId, toolName = invocation.tool.name,
            argumentsJson = arguments, argumentsSha256 = ConversationAuditHasher.sha256(arguments),
            status = ToolInvocationStatus.PENDING.name, createdAt = now, updatedAt = now,
        )).invocation
    }

    internal class UnsettledInvocation(val action: Action, val decision: Decision) :
        IllegalStateException("TOOL_INVOCATION_UNSETTLED (${action.wire}, ${decision.wire})")

    private val confirmedFailures = setOf(Decision.FAILED, Decision.DENIED, Decision.CANCELLED)

    /** 非空结果会成为下一轮的终态反馈。未决回执只记录阶段和状态，终止整批，保留原行与 attempt。 */
    private fun KiyoriToolInvocationCoordinator.Receipt.requireUsableDecision(
        action: Action,
        subtaskExecution: SubtaskExecutionState?,
    ) {
        val usable = when (decision) {
            Decision.ALREADY_RUNNING, Decision.CANCELLING, Decision.UNKNOWN -> false
            Decision.AWAIT_AUTHORIZATION -> action == Action.INSPECT
            Decision.AUTHORIZED -> action == Action.INSPECT || action == Action.APPROVE
            Decision.EXECUTE -> action == Action.CLAIM
            Decision.REUSE, Decision.FAILED, Decision.DENIED, Decision.CANCELLED -> true
        }
        if (usable) return
        val interruption = UnsettledInvocation(action, decision)
        subtaskExecution?.stop(SubtaskExecutionState.Reason.EXECUTION_ERROR, interruption.message)
        AppLogger.w(TAG, interruption.message.orEmpty())
        throw interruption
    }

    private fun KiyoriToolInvocationCoordinator.Receipt.confirmedFailure(): ToolResult {
        check(decision in confirmedFailures)
        return ToolResult(
            toolName = invocation.toolName, success = false, result = StringResultData(""),
            error = invocation.errorMessage ?: "TOOL_INVOCATION_${decision.wire.uppercase(java.util.Locale.ROOT)}",
        )
    }

    private suspend fun prepareToolLedgerClaim(
        invocation: ToolInvocation,
        repository: ProviderExecutionRepository?,
        authorizationReceipt: ToolInvocationLedgerEntity?,
        subtaskExecution: SubtaskExecutionState?,
    ): ToolLedgerClaim? {
        // Chat Completions/人工入口无持久 response 身份，继续由原权限/执行 owner 服务。
        if (invocation.providerResponseId.isNullOrBlank()) return null
        val receipt = requireNotNull(repository).coordinateToolInvocation(requireNotNull(authorizationReceipt), Action.CLAIM)
        receipt.requireUsableDecision(Action.CLAIM, subtaskExecution)
        return when (receipt.decision) {
            Decision.EXECUTE -> ToolLedgerClaim.Execute(ToolLedgerIdentity(receipt.invocation))
            Decision.REUSE -> ToolLedgerClaim.Reuse(decodeToolResult(requireNotNull(receipt.invocation.resultJson)))
            else -> ToolLedgerClaim.DoNotExecute(receipt.confirmedFailure())
        }
    }

    private suspend fun completeToolLedger(
        repository: ProviderExecutionRepository?, identity: ToolLedgerIdentity?, result: ToolResult,
    ) {
        if (repository == null || identity == null) return
        repository.coordinateToolInvocation(identity.receipt, Action.COMPLETE, encodeToolResult(result))
    }

    private suspend fun failToolLedger(
        repository: ProviderExecutionRepository?, identity: ToolLedgerIdentity?, error: Exception,
        resultCommitUnknown: Boolean,
    ) {
        if (repository == null || identity == null) return
        // 协程取消/超时只证明消费者退出，不能证明平台副作用已停止。保留 operationId 等待 owner 查询。
        repository.coordinateToolInvocation(identity.receipt,
            if (error is CancellationException || resultCommitUnknown) Action.UNKNOWN else Action.FAIL,
            when {
                resultCommitUnknown -> "TOOL_RESULT_COMMIT_UNKNOWN"
                error is CancellationException -> "TOOL_CANCEL_UNCONFIRMED"
                else -> error.message ?: error::class.java.simpleName
            })
    }

    private suspend fun emitToolResult(
        result: ToolResult,
        invocation: ToolInvocation,
        collector: StreamCollector<String>,
        providerResultTerminal: Boolean = true,
        durationMs: Long? = null,
    ) {
        val content = formatToolResultForMessage(result, invocation, providerResultTerminal, durationMs)
        collector.emit(ensureOwnLine(content))
    }

    internal fun formatToolResultForMessage(
        result: ToolResult,
        invocation: ToolInvocation,
        providerResultTerminal: Boolean = true,
        durationMs: Long? = null,
    ): String =
        ConversationMarkupManager.formatToolResultForMessage(
            result = result,
            providerToolName = ChatMarkupRegex.protocolToolName(invocation.tool.name, invocation.providerName),
            providerCallId = invocation.providerCallId,
            providerResultTerminal = providerResultTerminal,
            durationMs = durationMs,
        )

    private suspend fun appendToolRequestAudit(
        repository: ConversationAuditRepository,
        chatId: String,
        invocation: ToolInvocation,
    ) {
        repository.appendEvent(
            ConversationAuditEventRequest(
                chatId = chatId,
                category = "TOOL",
                eventType = "TOOL_CALL_REQUESTED",
                actor = "PROVIDER",
                summary = "Provider 请求调用工具：${resolveDisplayToolName(invocation.tool)}",
                providerCallId = invocation.providerCallId,
                completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                payloads =
                    listOf(
                        ConversationAuditPayloadInput.text(
                            label = "tool_arguments",
                            role = "tool",
                            value = canonicalToolArguments(invocation),
                            mediaType = "application/json",
                        )
                    ),
            )
        )
    }

    private suspend fun appendToolStartedAudit(
        repository: ConversationAuditRepository?,
        chatId: String?,
        invocation: ToolInvocation,
    ) {
        if (repository == null || chatId.isNullOrBlank()) {
            return
        }
        repository.appendEvent(
            ConversationAuditEventRequest(
                chatId = chatId,
                category = "TOOL",
                eventType = "TOOL_CALL_STARTED",
                actor = "KIYORI",
                summary = "开始执行工具：${resolveDisplayToolName(invocation.tool)}",
                providerCallId = invocation.providerCallId,
                completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
            )
        )
    }

    private suspend fun appendToolResultAudit(
        repository: ConversationAuditRepository?,
        chatId: String?,
        invocation: ToolInvocation,
        result: ToolResult,
        eventType: String,
        summary: String,
    ) {
        if (repository == null || chatId.isNullOrBlank()) {
            return
        }
        val toolName = resolveDisplayToolName(invocation.tool)
        val savedOutput = withContext(Dispatchers.IO) {
            if (ConversationAuditSavedOutput.supports(toolName)) {
                ConversationAuditSavedOutput.capture(toolName, result.result.toString(), KiyoriPaths.cleanOnExitDir())
            } else ConversationAuditSavedOutput()
        }
        repository.appendEvent(
            ConversationAuditEventRequest(
                chatId = chatId,
                category = "TOOL",
                eventType = eventType,
                actor = "KIYORI",
                summary = "$summary：$toolName" + if (savedOutput.complete) "" else "（输出附件未完整保留）",
                providerCallId = invocation.providerCallId,
                terminalState =
                    when (eventType) {
                        "TOOL_CALL_COMPLETED", "TOOL_CALL_REUSED" -> "COMPLETED"
                        "TOOL_CALL_FAILED" -> "FAILED"
                        else -> null
                    },
                completeness = if (savedOutput.complete) ConversationAuditCompletenessStatus.IN_PROGRESS else ConversationAuditCompletenessStatus.PARTIAL,
                failureCode = if (savedOutput.complete) null else "TOOL_OUTPUT_ATTACHMENT_UNAVAILABLE",
                payloads =
                    listOf(
                        ConversationAuditPayloadInput.text(
                            label = "tool_result",
                            role = "tool",
                            value = encodeToolResult(result),
                            mediaType = "application/json",
                        )
                    ) + savedOutput.payloads,
            )
        )
    }

    private fun canonicalToolArguments(invocation: ToolInvocation): String {
        val arguments = JSONObject()
        invocation.tool.parameters.sortedBy { parameter -> parameter.name }.forEach { parameter ->
            arguments.put(parameter.name, parameter.value)
        }
        return arguments.toString()
    }

    private fun encodeToolResult(result: ToolResult): String =
        JSONObject()
            .apply {
                put("toolName", result.toolName)
                put("success", result.success)
                put("result", result.result.toString())
                if (result.error == null) {
                    put("error", JSONObject.NULL)
                } else {
                    put("error", result.error)
                }
            }
            .toString()

    private fun decodeToolResult(json: String): ToolResult {
        val value = JSONObject(json)
        return ToolResult(
            toolName = value.getString("toolName"),
            success = value.getBoolean("success"),
            result = StringResultData(value.optString("result", "")),
            error =
                if (value.isNull("error")) {
                    null
                } else {
                    value.getString("error")
                },
        )
    }

    /**
     * 构建工具不可用的错误信息，统一逻辑避免重复
     */
    private suspend fun buildToolNotAvailableErrorMessage(
        toolName: String,
        packageManager: PackageManager,
        toolHandler: AIToolHandler
    ): String {
        return when {
            toolName.contains('.') && !toolName.contains(':') -> {
                val parts = toolName.split('.', limit = 2)
                "Tool invocation syntax error: for tools inside a package, use the 'packName:toolName' format instead of '${toolName}'. You may want to call '${parts.getOrNull(0)}:${parts.getOrNull(1)}'."
            }

            toolName.contains(':') -> {
                val parts = toolName.split(':', limit = 2)
                val packName = parts[0]
                val toolNamePart = parts.getOrNull(1) ?: ""
                val isJsPackageAvailable = packageManager.getAvailablePackages().containsKey(packName)
                val isMcpServerAvailable = packageManager.getAvailableServerPackages().containsKey(packName)
                val isAvailable = isJsPackageAvailable || isMcpServerAvailable

                if (!isAvailable) {
                    "The tool package or MCP server '$packName' does not exist."
                } else {
                    // 包存在，检查是否已激活（通过检查该包的任何工具是否已注册）
                    val packageTools =
                        packageManager.getPackageTools(packName)?.tools ?: emptyList()
                    val isAdviceTool = packageTools.any { it.advice && it.name == toolNamePart }
                    val isPackageActivated = packageTools
                        .filter { !it.advice }
                        .any { toolHandler.getToolExecutor("$packName:${it.name}") != null }

                    if (isAdviceTool) {
                        "Tool '$toolNamePart' is an advice-only entry in package '$packName' and is not executable."
                    } else if (isPackageActivated) {
                        // 包已激活但工具不存在
                        "Tool '$toolNamePart' does not exist in tool package '$packName'. Please use the 'use_package' tool and specify package name '$packName' to list all available tools in this package."
                    } else {
                        // 包未激活
                        "Tool package '$packName' is not activated. Auto-activation was attempted but failed, or tool '$toolNamePart' does not exist. Please use 'use_package' with package name '$packName' to check available tools."
                    }
                }
            }

            else -> {
                // 检查是否直接把包名当作工具名调用了
                val isPackageName = packageManager.getAvailablePackages().containsKey(toolName)
                if (isPackageName) {
                    "Error: '$toolName' is a tool package, not a tool. Please use the 'use_package' tool with package name '$toolName' to activate this package before using its tools."
                } else {
                    "Tool '${toolName}' is unavailable or does not exist. If this is a tool inside a package, call it using the 'packName:toolName' format."
                }
            }
        }
    }

}
