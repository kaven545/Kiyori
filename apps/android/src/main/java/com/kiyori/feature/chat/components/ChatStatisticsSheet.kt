package com.kiyori.feature.chat.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.config.SystemPromptConfig
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.GenerationSpeed
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.ConversationTurnGroup
import com.kiyori.data.agent.ConversationTurnStepEntity
import com.kiyori.data.agent.ConversationTurnStepRepository
import com.kiyori.data.agent.ConversationTurnStepView
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.groupConversationTurnSteps
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.skill.SkillRepository
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.config.SystemToolPrompts
import com.kiyori.runtime.extensions.toolpkg.PackageManager as ToolPackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.workspace.WorkspaceRuleFileReader
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ContextBreakdownCategory(
    val id: String,
    val label: String,
    val color: Color,
) {
    MESSAGES("messages", "消息", Color(0xFF3B82F6)),
    TOOL_IO("tool_io", "工具调用与返回", Color(0xFFF97316)),
    SKILLS("skills", "技能", Color(0xFF8B5CF6)),
    RULES_INJECTION("rules", "注入与规则", Color(0xFF6366F1)),
    SYSTEM_TOOLS("system_tools", "系统工具", Color(0xFFEA580C)),
    MEMORY_FILES("memory", "记忆文件", Color(0xFF64748B)),
    MCP_TOOLS("mcp_tools", "MCP 工具", Color(0xFF10B981)),
    SYSTEM_PROMPT("system_prompt", "系统提示词", Color(0xFFEAB308)),
    MCP_INSTRUCTIONS("mcp_instructions", "扩展与 MCP 指令", Color(0xFF94A3B8)),
}

internal data class ContextBreakdownItem(
    val id: String,
    val label: String,
    val tokens: Long,
    val subtitle: String? = null,
    val callCount: Int = 0,
    val callTokens: Long = 0L,
    val resultTokens: Long = 0L,
    val monospace: Boolean = false,
)

internal data class ContextBreakdownGroup(
    val category: ContextBreakdownCategory,
    val tokens: Long,
    val items: List<ContextBreakdownItem>,
    val countLabel: Int = items.size,
)

internal data class ConversationTokenBreakdown(
    val groups: List<ContextBreakdownGroup>,
    val toolUsageItems: List<ContextBreakdownItem>,
    val deferredToolsTokens: Long,
    val deferredToolsCount: Int,
    val totalEstimatedTokens: Long,
    val activeMessageCount: Int,
    val totalMessageCount: Int,
    val totalToolCalls: Int,
    val hasActiveSummaryBoundary: Boolean,
)

private val THINK_TAG_REGEX = Regex("<think\\b[^>]*>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
private val STATUS_TAG_REGEX = Regex("<status\\b[^>]*>[\\s\\S]*?</status>", RegexOption.IGNORE_CASE)
private val META_TAG_REGEX = Regex("<meta\\b[^>]*>[\\s\\S]*?</meta>", RegexOption.IGNORE_CASE)

private fun extractToolNameFromMarkup(markup: String): String {
    ChatMarkupRegex.nameAttr.find(markup)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    ChatMarkupRegex.providerToolNameAttr.find(markup)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    ChatMarkupRegex.toolAttr.find(markup)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return "tool"
}

internal data class ContextStaticPromptSnapshot(
    val skillItems: List<ContextBreakdownItem> = emptyList(),
    val ruleItems: List<ContextBreakdownItem> = emptyList(),
    val systemToolItems: List<ContextBreakdownItem> = emptyList(),
    val memoryItems: List<ContextBreakdownItem> = emptyList(),
    val mcpToolItems: List<ContextBreakdownItem> = emptyList(),
    val systemPromptItems: List<ContextBreakdownItem> = emptyList(),
    val mcpInstructionItems: List<ContextBreakdownItem> = emptyList(),
    val deferredToolsTokens: Long = 0L,
    val deferredToolsCount: Int = 0,
)

/**
 * 精准计算当前对话的有效上下文 Token 拆解：
 * 1. 使用 [ChatMarkupRegex] 识别带防注入随机后缀与自闭合的 `<tool_xxx>` / `<tool_result_xxx>` 标签，
 *    彻底修复旧写死 `<tool>` 正则导致工具载荷漏统计的问题；
 * 2. 若对话存在摘要消息（`sender == "summary"`），仅将最新摘要及其后的消息计入当前上下文窗口，
 *    并将最新摘要本身归入「记忆文件」，与真实发给模型的上下文口径严格对齐。
 */
internal fun computeConversationTokenBreakdown(
    messages: List<ChatMessage>,
    staticSnapshot: ContextStaticPromptSnapshot = ContextStaticPromptSnapshot(),
): ConversationTokenBreakdown {
    val lastSummaryIdx = messages.indexOfLast { it.sender == "summary" }
    val activeSummary = if (lastSummaryIdx >= 0) messages[lastSummaryIdx] else null
    val activeMessages = if (lastSummaryIdx >= 0) messages.drop(lastSummaryIdx + 1) else messages

    var userTokens = 0L
    var userMsgCount = 0
    var aiReplyTokens = 0L
    var aiMsgCount = 0
    var thinkingTokens = 0L
    var thinkBlocks = 0
    var totalToolCalls = 0
    val perToolCallTokens = linkedMapOf<String, Long>()
    val perToolResultTokens = linkedMapOf<String, Long>()
    val perToolCalls = linkedMapOf<String, Int>()

    fun recordToolCall(markup: String) {
        val name = extractToolNameFromMarkup(markup)
        val tok = ChatUtils.estimateTokenCount(markup).toLong().coerceAtLeast(1L)
        totalToolCalls++
        perToolCallTokens[name] = (perToolCallTokens[name] ?: 0L) + tok
        perToolCalls[name] = (perToolCalls[name] ?: 0) + 1
    }

    fun recordToolResult(markup: String) {
        val name = extractToolNameFromMarkup(markup)
        val tok = ChatUtils.estimateTokenCount(markup).toLong().coerceAtLeast(1L)
        perToolResultTokens[name] = (perToolResultTokens[name] ?: 0L) + tok
    }

    activeMessages.forEach { msg ->
        val raw = msg.content
        if (raw.isBlank()) return@forEach
        when (msg.sender) {
            "user" -> {
                userMsgCount++
                var remaining = raw
                ChatMarkupRegex.toolResultTag.findAll(remaining).forEach { recordToolResult(it.value) }
                remaining = ChatMarkupRegex.toolResultTag.replace(remaining, "")
                ChatMarkupRegex.toolResultSelfClosingTag.findAll(remaining).forEach { recordToolResult(it.value) }
                remaining = ChatMarkupRegex.toolResultSelfClosingTag.replace(remaining, "")
                val clean = remaining.trim()
                if (clean.isNotEmpty()) {
                    userTokens += ChatUtils.estimateTokenCount(clean).toLong()
                }
            }
            "think" -> {
                thinkBlocks++
                thinkingTokens += ChatUtils.estimateTokenCount(raw).toLong()
            }
            "ai" -> {
                aiMsgCount++
                var remaining = raw
                THINK_TAG_REGEX.findAll(remaining).forEach { m ->
                    thinkBlocks++
                    thinkingTokens += ChatUtils.estimateTokenCount(m.value).toLong()
                }
                remaining = THINK_TAG_REGEX.replace(remaining, "")

                // 先匹配工具返回，再匹配工具调用（防止标签嵌套时顺序冲突）
                ChatMarkupRegex.toolResultTag.findAll(remaining).forEach { recordToolResult(it.value) }
                remaining = ChatMarkupRegex.toolResultTag.replace(remaining, "")
                ChatMarkupRegex.toolResultSelfClosingTag.findAll(remaining).forEach { recordToolResult(it.value) }
                remaining = ChatMarkupRegex.toolResultSelfClosingTag.replace(remaining, "")

                ChatMarkupRegex.toolTag.findAll(remaining).forEach { recordToolCall(it.value) }
                remaining = ChatMarkupRegex.toolTag.replace(remaining, "")
                ChatMarkupRegex.toolSelfClosingTag.findAll(remaining).forEach { recordToolCall(it.value) }
                remaining = ChatMarkupRegex.toolSelfClosingTag.replace(remaining, "")

                // 清理不发送给模型的界面状态/元数据标签
                remaining = STATUS_TAG_REGEX.replace(remaining, "")
                remaining = META_TAG_REGEX.replace(remaining, "")

                val cleanReply = remaining.trim()
                if (cleanReply.isNotEmpty()) {
                    aiReplyTokens += ChatUtils.estimateTokenCount(cleanReply).toLong()
                }
            }
            "summary" -> Unit
            else -> {
                var matched = false
                ChatMarkupRegex.toolResultTag.findAll(raw).forEach {
                    matched = true
                    recordToolResult(it.value)
                }
                ChatMarkupRegex.toolResultSelfClosingTag.findAll(raw).forEach {
                    matched = true
                    recordToolResult(it.value)
                }
                ChatMarkupRegex.toolTag.findAll(raw).forEach {
                    matched = true
                    recordToolCall(it.value)
                }
                if (!matched) {
                    aiReplyTokens += ChatUtils.estimateTokenCount(raw).toLong()
                }
            }
        }
    }

    val allToolNames = (perToolCallTokens.keys + perToolResultTokens.keys).distinct()
    val toolUsageItems = allToolNames
        .map { name ->
            val callTok = perToolCallTokens[name] ?: 0L
            val resTok = perToolResultTokens[name] ?: 0L
            val totalTok = callTok + resTok
            val calls = perToolCalls[name] ?: 1
            val detail = buildString {
                append("×$calls")
                if (callTok > 0L) append(" · 调 ${formatShortTokens(callTok)}")
                if (resTok > 0L) append(" · 返 ${formatShortTokens(resTok)}")
            }
            ContextBreakdownItem(
                id = "tool_io_$name",
                label = name,
                tokens = totalTok,
                subtitle = detail,
                callCount = calls,
                callTokens = callTok,
                resultTokens = resTok,
                monospace = true,
            )
        }
        .filter { it.tokens > 0L }
        .sortedByDescending { it.tokens }

    val messageSubItems = buildList {
        if (aiReplyTokens > 0L) {
            add(ContextBreakdownItem("msg_ai", "AI 文本回复", aiReplyTokens, subtitle = "$aiMsgCount 条"))
        }
        if (userTokens > 0L) {
            add(ContextBreakdownItem("msg_user", "用户消息输入", userTokens, subtitle = "$userMsgCount 条"))
        }
        if (thinkingTokens > 0L) {
            add(ContextBreakdownItem("msg_think", "深度思考推理", thinkingTokens, subtitle = "$thinkBlocks 段"))
        }
    }.sortedByDescending { it.tokens }

    val memoryItems = buildList {
        addAll(staticSnapshot.memoryItems)
        if (activeSummary != null && activeSummary.content.isNotBlank()) {
            val tok = ChatUtils.estimateTokenCount(activeSummary.content).toLong()
            if (tok > 0L) {
                add(ContextBreakdownItem("mem_summary", "当前上下文摘要", tok, subtitle = "已压缩早期历史"))
            }
        }
    }.filter { it.tokens > 0L }.sortedByDescending { it.tokens }

    val groups = buildList {
        val msgTokens = messageSubItems.sumOf { it.tokens }
        val activeConvCount = activeMessages.count { it.sender == "user" || it.sender == "ai" }
        if (msgTokens > 0L || activeConvCount > 0) {
            add(
                ContextBreakdownGroup(
                    category = ContextBreakdownCategory.MESSAGES,
                    tokens = msgTokens,
                    items = messageSubItems,
                    countLabel = activeConvCount,
                )
            )
        }
        val toolIoTokens = toolUsageItems.sumOf { it.tokens }
        if (toolIoTokens > 0L) {
            add(
                ContextBreakdownGroup(
                    category = ContextBreakdownCategory.TOOL_IO,
                    tokens = toolIoTokens,
                    items = toolUsageItems,
                    countLabel = totalToolCalls.coerceAtLeast(toolUsageItems.size),
                )
            )
        }
        fun addStaticGroup(category: ContextBreakdownCategory, items: List<ContextBreakdownItem>) {
            val valid = items.filter { it.tokens > 0L }.sortedByDescending { it.tokens }
            val sum = valid.sumOf { it.tokens }
            if (sum > 0L) {
                add(ContextBreakdownGroup(category = category, tokens = sum, items = valid))
            }
        }
        addStaticGroup(ContextBreakdownCategory.SKILLS, staticSnapshot.skillItems)
        addStaticGroup(ContextBreakdownCategory.RULES_INJECTION, staticSnapshot.ruleItems)
        addStaticGroup(ContextBreakdownCategory.SYSTEM_TOOLS, staticSnapshot.systemToolItems)
        addStaticGroup(ContextBreakdownCategory.MEMORY_FILES, memoryItems)
        addStaticGroup(ContextBreakdownCategory.MCP_TOOLS, staticSnapshot.mcpToolItems)
        addStaticGroup(ContextBreakdownCategory.SYSTEM_PROMPT, staticSnapshot.systemPromptItems)
        addStaticGroup(ContextBreakdownCategory.MCP_INSTRUCTIONS, staticSnapshot.mcpInstructionItems)
    }.sortedByDescending { it.tokens }

    val totalEstimated = groups.sumOf { it.tokens }
    val totalConvCount = messages.count { it.sender == "user" || it.sender == "ai" }
    val activeConvCount = activeMessages.count { it.sender == "user" || it.sender == "ai" }

    return ConversationTokenBreakdown(
        groups = groups,
        toolUsageItems = toolUsageItems,
        deferredToolsTokens = staticSnapshot.deferredToolsTokens,
        deferredToolsCount = staticSnapshot.deferredToolsCount,
        totalEstimatedTokens = totalEstimated,
        activeMessageCount = activeConvCount,
        totalMessageCount = totalConvCount,
        totalToolCalls = totalToolCalls,
        hasActiveSummaryBoundary = activeSummary != null,
    )
}

private suspend fun loadConversationBreakdown(context: Context, chatId: String?): ConversationTokenBreakdown? =
    withContext(Dispatchers.IO) {
        if (chatId.isNullOrBlank()) return@withContext null
        val appCtx = context.applicationContext
        val messages = runCatching {
            ChatHistoryManager.getInstance(appCtx).loadChatMessages(chatId)
        }.getOrDefault(emptyList())

        val apiPrefs = ApiPreferences.getInstance(appCtx)
        val useEnglish = runCatching {
            LocaleUtils.getCurrentLanguage(appCtx).lowercase(Locale.ROOT).startsWith("en")
        }.getOrDefault(false)
        val enableTools = runCatching { apiPrefs.enableToolsFlow.first() }.getOrDefault(true)
        val toolVisibility = runCatching { apiPrefs.toolPromptVisibilityFlow.first() }.getOrDefault(emptyMap())
        val toolOrder = runCatching { apiPrefs.toolPromptOrderFlow.first() }.getOrDefault(emptyList())

        val workspaceRepo = runCatching {
            ConversationWorkspaceRepository(AppDatabase.getDatabase(appCtx))
        }.getOrNull()
        val workspaceSnap = runCatching { workspaceRepo?.observeWorkspaceSnapshot(chatId)?.first() }.getOrNull()

        // 1. 技能（Skills）
        val skillItems = if (enableTools) {
            runCatching {
                SkillRepository.getInstance(appCtx).getAiVisibleSkillPackages().entries.map { (name, skill) ->
                    val text = "- $name : ${skill.description}"
                    ContextBreakdownItem(
                        id = "skill_$name",
                        label = name,
                        tokens = ChatUtils.estimateTokenCount(text).toLong(),
                        subtitle = skill.description.take(48).takeIf { it.isNotBlank() },
                    )
                }
            }.getOrDefault(emptyList())
        } else emptyList()

        // 2. 注入与规则（工作区 AGENTS.md + 产物路径规则 + 项目/目标/任务上下文）
        val ruleItems = buildList {
            val wsPath = workspaceSnap?.workspace?.takeIf { it.isNotBlank() }
            if (enableTools && wsPath != null) {
                val ruleFile = runCatching {
                    WorkspaceRuleFileReader.inspect(appCtx, wsPath, workspaceSnap.workspaceEnv).file
                }.getOrNull()
                if (ruleFile != null) {
                    val tok = ChatUtils.estimateTokenCount(ruleFile.content).toLong()
                    if (tok > 0L) {
                        add(ContextBreakdownItem("rule_ws_file", ruleFile.name, tok, subtitle = "工作区规则文件"))
                    }
                }
            }
            val planCtx = runCatching { workspaceRepo?.buildPromptContext(chatId, useEnglish).orEmpty() }.getOrDefault("")
            if (planCtx.isNotBlank()) {
                add(
                    ContextBreakdownItem(
                        id = "rule_plan_ctx",
                        label = "项目与目标计划上下文",
                        tokens = ChatUtils.estimateTokenCount(planCtx).toLong(),
                    )
                )
            }
            val artifactRule = runCatching { KiyoriArtifactStoragePolicy.prompt(appCtx, useEnglish) }.getOrDefault("")
            if (artifactRule.isNotBlank()) {
                add(
                    ContextBreakdownItem(
                        id = "rule_artifact",
                        label = "工作区与产物路径规则",
                        tokens = ChatUtils.estimateTokenCount(artifactRule).toLong(),
                    )
                )
            }
        }

        // 3. 系统工具（基于真实系统工具完整生成文本按比例分配至各可见内置工具，避免只算标题漏算参数）
        val systemToolItems = if (enableTools) {
            runCatching {
                val fullToolsPrompt = if (useEnglish) {
                    SystemToolPrompts.generateMemoryToolsPromptEn(toolVisibility) +
                        SystemToolPrompts.generateToolsPromptEn(
                            chatId = chatId,
                            hasBackendImageRecognition = false,
                            includeMemoryTools = false,
                            chatModelHasDirectImage = false,
                            hasBackendAudioRecognition = false,
                            hasBackendVideoRecognition = false,
                            chatModelHasDirectAudio = false,
                            chatModelHasDirectVideo = false,
                            safBookmarkNames = emptyList(),
                            toolVisibility = toolVisibility,
                            toolOrder = toolOrder,
                            // 仅做上下文统计估算，不触发 PromptHookRegistry 副作用与对话审计事件。
                            dispatchToolPromptComposeHooks = { it },
                        )
                } else {
                    SystemToolPrompts.generateMemoryToolsPromptCn(toolVisibility) +
                        SystemToolPrompts.generateToolsPromptCn(
                            chatId = chatId,
                            hasBackendImageRecognition = false,
                            includeMemoryTools = false,
                            chatModelHasDirectImage = false,
                            hasBackendAudioRecognition = false,
                            hasBackendVideoRecognition = false,
                            chatModelHasDirectAudio = false,
                            chatModelHasDirectVideo = false,
                            safBookmarkNames = emptyList(),
                            toolVisibility = toolVisibility,
                            toolOrder = toolOrder,
                            // 仅做上下文统计估算，不触发 PromptHookRegistry 副作用与对话审计事件。
                            dispatchToolPromptComposeHooks = { it },
                        )
                }
                val totalSystemToolsTokens = ChatUtils.estimateTokenCount(fullToolsPrompt).toLong()
                val visibleTools = SystemToolPrompts.getManageableToolPrompts(useEnglish, toolOrder)
                    .filter { toolVisibility[it.name] ?: true }
                if (visibleTools.isEmpty() || totalSystemToolsTokens <= 0L) {
                    emptyList()
                } else {
                    val rawWeights = visibleTools.map { t ->
                        ChatUtils.estimateTokenCount("${t.name}: ${t.description}").toLong().coerceAtLeast(8L)
                    }
                    val weightSum = rawWeights.sum().coerceAtLeast(1L)
                    visibleTools.mapIndexed { idx, t ->
                        val scaled = (totalSystemToolsTokens * rawWeights[idx] / weightSum).coerceAtLeast(1L)
                        ContextBreakdownItem(
                            id = "sys_tool_${t.name}",
                            label = t.name,
                            tokens = scaled,
                            subtitle = t.categoryName,
                            monospace = true,
                        )
                    }
                }
            }.getOrDefault(emptyList())
        } else emptyList()

        // 4. 记忆文件（user.md）
        val disableProfile = runCatching { apiPrefs.disableUserPreferenceDescriptionFlow.first() }.getOrDefault(false)
        val memoryItems = buildList {
            if (!disableProfile) {
                val md = runCatching { UserProfileDocumentRepository.getInstance(appCtx).load() }.getOrDefault("")
                if (md.isNotBlank()) {
                    add(
                        ContextBreakdownItem(
                            id = "mem_user_md",
                            label = "user.md（用户画像与偏好）",
                            tokens = ChatUtils.estimateTokenCount(md).toLong(),
                        )
                    )
                }
            }
        }

        // 5. MCP 工具、扩展包指令 & 延迟加载包估算
        val mcpToolItems = mutableListOf<ContextBreakdownItem>()
        val mcpInstructionItems = mutableListOf<ContextBreakdownItem>()
        var deferredTokens = 0L
        var deferredCount = 0
        if (enableTools) {
            runCatching {
                val toolHandler = AIToolHandler.getInstance(appCtx)
                val packageManager = ToolPackageManager.getInstance(appCtx, toolHandler)
                val servers = packageManager.getAvailableServerPackages()
                servers.forEach { (serverName, config) ->
                    val descLine = "- $serverName : ${config.description}"
                    val descTok = ChatUtils.estimateTokenCount(descLine).toLong()
                    if (descTok > 0L) {
                        mcpInstructionItems += ContextBreakdownItem(
                            id = "mcp_srv_$serverName",
                            label = serverName,
                            tokens = descTok,
                            subtitle = "MCP 服务器目录",
                            monospace = true,
                        )
                    }
                    val pkgTools = runCatching { packageManager.getPackageTools(serverName) }.getOrNull()
                    if (pkgTools != null && pkgTools.tools.isNotEmpty()) {
                        val toolText = pkgTools.tools.joinToString("\n") { t ->
                            "${t.name}: ${t.description.resolve(if (useEnglish) "en" else "zh")} " +
                                t.parameters.joinToString(",") { "${it.name}:${it.type}" }
                        }
                        val tok = ChatUtils.estimateTokenCount(toolText).toLong()
                        if (tok > 0L) {
                            mcpToolItems += ContextBreakdownItem(
                                id = "mcp_tools_$serverName",
                                label = serverName,
                                tokens = tok,
                                subtitle = "${pkgTools.tools.size} 个 MCP 工具",
                                monospace = true,
                            )
                        }
                    }
                }
                packageManager.getEnabledPackageNames().sorted().forEach { pkgName ->
                    if (packageManager.isToolPkgContainer(pkgName)) return@forEach
                    val pkgTools = packageManager.getPackageTools(pkgName) ?: return@forEach
                    val desc = pkgTools.description.resolve(if (useEnglish) "en" else "zh")
                    val catalogTok = ChatUtils.estimateTokenCount("- $pkgName : $desc").toLong()
                    if (catalogTok > 0L) {
                        mcpInstructionItems += ContextBreakdownItem(
                            id = "pkg_cat_$pkgName",
                            label = pkgName,
                            tokens = catalogTok,
                            subtitle = "扩展包发现条目",
                            monospace = true,
                        )
                    }
                    if (pkgTools.tools.isNotEmpty()) {
                        val fullSchema = pkgTools.tools.joinToString("\n") { t ->
                            "${t.name}: ${t.description.resolve(if (useEnglish) "en" else "zh")} " +
                                t.parameters.joinToString(",") { "${it.name}:${it.type}" }
                        }
                        deferredTokens += ChatUtils.estimateTokenCount(fullSchema).toLong()
                        deferredCount += pkgTools.tools.size
                    }
                }
            }
        }

        // 6. 系统提示词（角色卡设定 + 基础行为/工具协议）
        val systemPromptItems = buildList {
            val activePrompt = runCatching { ActivePromptManager.getInstance(appCtx).activePromptFlow.first() }.getOrNull()
            if (activePrompt is ActivePrompt.CharacterCard) {
                val card = runCatching {
                    CharacterCardManager.getInstance(appCtx).getCharacterCardFlow(activePrompt.id).first()
                }.getOrNull()
                if (card != null) {
                    val combined = runCatching {
                        CharacterCardManager.getInstance(appCtx).combinePrompts(card.id)
                    }.getOrDefault("")
                    if (combined.isNotBlank()) {
                        add(
                            ContextBreakdownItem(
                                id = "sys_card_${card.id}",
                                label = "角色设定 · ${card.name}",
                                tokens = ChatUtils.estimateTokenCount(combined).toLong(),
                            )
                        )
                    }
                }
            }
            val customTemplate = runCatching { apiPrefs.customSystemPromptTemplateFlow.first() }.getOrDefault("")
            val baseTemplate = customTemplate.ifBlank {
                if (useEnglish) SystemPromptConfig.SYSTEM_PROMPT_TEMPLATE else SystemPromptConfig.SYSTEM_PROMPT_TEMPLATE_CN
            }
            val baseTok = ChatUtils.estimateTokenCount(baseTemplate).toLong() + if (enableTools) 240L else 0L
            if (baseTok > 0L) {
                add(ContextBreakdownItem("sys_base_protocol", "基础系统与协议指令", baseTok))
            }
        }

        computeConversationTokenBreakdown(
            messages = messages,
            staticSnapshot = ContextStaticPromptSnapshot(
                skillItems = skillItems,
                ruleItems = ruleItems,
                systemToolItems = systemToolItems,
                memoryItems = memoryItems,
                mcpToolItems = mcpToolItems,
                systemPromptItems = systemPromptItems,
                mcpInstructionItems = mcpInstructionItems,
                deferredToolsTokens = deferredTokens,
                deferredToolsCount = deferredCount,
            ),
        )
    }

internal fun formatShortTokens(tokens: Long): String {
    val absVal = kotlin.math.abs(tokens)
    return when {
        absVal >= 10_000L -> String.format(Locale.US, "%.1f万", tokens / 10_000.0)
        else -> NumberFormat.getIntegerInstance(Locale.US).format(tokens)
    }
}

private fun formatContextCountZh(tokens: Long): String {
    val absVal = kotlin.math.abs(tokens)
    return if (absVal >= 10_000L) {
        String.format(Locale.US, "%.1f万", tokens / 10_000.0)
    } else {
        NumberFormat.getIntegerInstance(Locale.US).format(tokens)
    }
}

private fun formatPercent1Decimal(value: Double): String {
    val clamped = value.coerceIn(0.0, 100.0)
    return String.format(Locale.US, "%.1f%%", clamped)
}

@Composable
internal fun ChatStatisticsButton(
    chatId: String?,
    currentTokens: Long,
    maxTokens: Long,
    usage: ProviderUsageAggregate,
    speedFlow: StateFlow<GenerationSpeed?>,
    enableSummary: Boolean = false,
    summaryTokenThreshold: Float = 0.85f,
    canCompress: Boolean = false,
    externalEngineId: String? = null,
    externalUsage: com.kiyori.capability.engines.EngineUsageReport? = null,
    externalModelId: String? = null,
    externalFallbackContextWindow: Long? = null,
    externalHasSentMessages: Boolean = false,
    externalQuotaTarget: com.kiyori.integration.ai.engines.EngineAssembly.VerifiedQuotaTarget? = null,
    compactionRecord: com.kiyori.runtime.engines.codex.CompactionRecord? = null,
    onToggleSummary: (() -> Unit)? = null,
    onUpdateSummaryThreshold: ((Float) -> Unit)? = null,
    onCompressConversation: (() -> Unit)? = null,
) {
    // 会话变化时关闭旧面板，避免把前一个会话的可见状态带到新会话。
    var expanded by rememberSaveable(chatId) { mutableStateOf(false) }
    val hasReportedContext = externalUsage?.effectiveLastContextTokens != null
    val ringState = remember(
        currentTokens,
        maxTokens,
        externalEngineId,
        externalUsage?.isPreCompaction,
        externalHasSentMessages,
        externalFallbackContextWindow,
        hasReportedContext,
    ) {
        ChatStatisticsFormatter.resolveHeaderContextRing(
            currentTokens = currentTokens,
            maxTokens = maxTokens,
            externalEngineId = externalEngineId,
            isPreCompaction = externalUsage?.isPreCompaction == true,
            hasSentMessages = externalHasSentMessages,
            usingCatalogEstimatedWindow = externalFallbackContextWindow != null,
            hasReportedContextTokens = hasReportedContext,
        )
    }
    val description = stringResource(
        R.string.chat_stats_open,
        if (ringState.ratio != null && maxTokens > 0L) {
            ChatStatisticsFormatter.formatContextUsage(currentTokens, maxTokens)
                ?: ringState.percentageLabel
                ?: stringResource(R.string.chat_stats_unavailable)
        } else {
            ringState.percentageLabel ?: stringResource(R.string.chat_stats_unavailable)
        }
    )
    val reducedMotion = rememberKiyoriReducedMotion()
    val progress by animateFloatAsState(
        targetValue = ringState.progress,
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "ChatContextUsage",
    )
    val tone = contextUsageColor(ringState.ratio)
    IconButton(
        onClick = { expanded = true },
        // 统计入口与顶栏其他控件保持紧凑高度，避免默认 48dp 槽位撑高整行。
        modifier = Modifier.requiredSize(KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp).semantics {
            contentDescription = description
        },
    ) {
        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (ringState.showRing) {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxSize(),
                    color = tone,
                    strokeWidth = 2.5.dp,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            // On million-token windows one integer step hides about 10,000 tokens.
            val compactPercentage = if (externalEngineId == com.kiyori.capability.engines.EngineId.ANTIGRAVITY.value &&
                ringState.ratio != null && ringState.ratio > 0.0 && ringState.ratio < 0.1
            ) {
                if (ringState.ratio < 0.001) "<0.1%" else ChatStatisticsFormatter.formatContextUsage(currentTokens, maxTokens)
            } else ringState.percentageLabel
            if (compactPercentage != null) {
                val fittedFontSize = when {
                    compactPercentage.length >= 5 -> 7.sp
                    compactPercentage.length >= 4 -> 8.sp
                    compactPercentage.length == 3 -> 9.sp
                    else -> 10.sp
                }
                Text(
                    text = compactPercentage,
                    color = tone,
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = fittedFontSize,
                        lineHeight = fittedFontSize,
                        letterSpacing = (-0.3).sp,
                        fontWeight = FontWeight.SemiBold,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    textAlign = TextAlign.Center,
                )
            } else {
                Icon(
                    Icons.Outlined.BarChart,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = tone,
                )
            }
        }
    }
    if (expanded) {
        if (externalEngineId != null) {
            ExternalEngineStatisticsSheet(
                chatId = chatId.orEmpty(),
                engineId = externalEngineId,
                usage = externalUsage,
                modelId = externalModelId,
                fallbackContextWindow = externalFallbackContextWindow,
                quotaTarget = externalQuotaTarget,
                compactionRecord = compactionRecord,
                canCompress = canCompress,
                onCompressConversation = onCompressConversation,
                onDismiss = { expanded = false },
            )
        } else {
            // 速度每个流分片都可能更新；仅打开面板时订阅，避免持续重组整个聊天栏。
            val speed by speedFlow.collectAsState()
            ChatStatisticsSheet(
                chatId = chatId,
                currentTokens = currentTokens,
                maxTokens = maxTokens,
                cumulativeUsage = usage,
                speed = speed,
                enableSummary = enableSummary,
                summaryTokenThreshold = summaryTokenThreshold,
                canCompress = canCompress,
                onToggleSummary = onToggleSummary,
                onUpdateSummaryThreshold = onUpdateSummaryThreshold,
                onCompressConversation = {
                    expanded = false
                    onCompressConversation?.invoke()
                },
                onDismiss = { expanded = false },
            )
        }
    }
}

/**
 * Dedicated Context, Quota & Statistics bottom drawer for external engines (Codex / DeepSeek Harness):
 * 1. 最近一次上下文估算（last.totalTokens / modelContextWindow；支持已知模型窗口估算与压缩前标识）
 * 2. Codex 套餐与用量额度（5 小时额度、每周额度、重置倒计时、附加专项额度桶、额外余额与一键刷新）
 * 3. 最近一次请求（输入 / 缓存命中与命中率 / 输出 / 推理）
 * 4. 线程累计（服务端快照与累计缓存命中率）
 * 5. 压缩记录、官方用量入口与「立即压缩」按钮
 */
@Composable
private fun ExternalEngineStatisticsSheet(
    chatId: String,
    engineId: String,
    usage: com.kiyori.capability.engines.EngineUsageReport?,
    modelId: String?,
    fallbackContextWindow: Long?,
    quotaTarget: com.kiyori.integration.ai.engines.EngineAssembly.VerifiedQuotaTarget?,
    compactionRecord: com.kiyori.runtime.engines.codex.CompactionRecord?,
    canCompress: Boolean,
    onCompressConversation: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val numberFormat = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val openInAppBrowser = com.kiyori.app.ai.navigation.LocalOpenUrlInBrowser.current
    val isAntigravity = engineId == com.kiyori.capability.engines.EngineId.ANTIGRAVITY.value
    val isCodex = engineId == com.kiyori.capability.engines.EngineId.CODEX.value
    val engineTitle = when (engineId) {
        com.kiyori.capability.engines.EngineId.CODEX.value -> "Codex"
        com.kiyori.capability.engines.EngineId.ANTIGRAVITY.value -> "Antigravity"
        com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS.value -> "DeepSeek Harness"
        else -> engineId.ifBlank { "外部运行时" }
    }
    val sheetScope = rememberCoroutineScope()
    val assembly = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }

    val activities = if (isAntigravity) assembly.externalTurnRunner.activityByChat.collectAsState().value else emptyMap()
    val activeTurn = activities[chatId]?.takeIf { it.engineId == engineId && !it.phase.isTerminal }
    val showingPrevious = activeTurn != null && !activeTurn.usageObservedThisTurn

    // S01/S02: Bind observation strictly to this conversation's VerifiedQuotaTarget via `key(target)`.
    // Verify `state.key == target.key` on every emission so StateFlow replay NEVER shows a cross-account frame!
    val targetKey = quotaTarget?.key
    val rawQuotaState: com.kiyori.data.engines.QuotaUiState? = if (isCodex && targetKey != null) {
        key(chatId, targetKey) {
            val collected by remember(assembly, targetKey) {
                assembly.quotaRepository.observe(targetKey)
            }.collectAsState(initial = com.kiyori.data.engines.QuotaUiState.Loading(targetKey))
            collected.takeIf { it.key == targetKey } ?: com.kiyori.data.engines.QuotaUiState.Loading(targetKey)
        }
    } else null

    // Trigger automatic same-source refresh on open / target switch (NEVER reads another source or default!).
    LaunchedEffect(isCodex, quotaTarget) {
        if (isCodex && quotaTarget != null) {
            assembly.quotaRepository.refresh(
                source = quotaTarget.source,
                key = quotaTarget.key,
                reason = com.kiyori.data.engines.QuotaRefreshReason.AUTO_ON_OPEN,
            )
        }
    }

    // Foreground clock aligned to minute boundaries & nearest reset time; stops in background (§3.4 #6).
    var nowMillis by remember(chatId, targetKey) { mutableLongStateOf(System.currentTimeMillis()) }
    var triggeredResetBoundary by remember(chatId, targetKey) { mutableLongStateOf(0L) }
    val availableQuotaView = (rawQuotaState as? com.kiyori.data.engines.QuotaUiState.Available)?.data
    LaunchedEffect(isCodex, quotaTarget, availableQuotaView?.earliestResetsAtEpochSeconds()) {
        if (!isCodex || quotaTarget == null) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            val resetSec = availableQuotaView?.earliestResetsAtEpochSeconds()
            if (resetSec != null && nowMillis >= resetSec * 1000L && triggeredResetBoundary != resetSec) {
                triggeredResetBoundary = resetSec
                assembly.quotaRepository.refresh(
                    source = quotaTarget.source,
                    key = quotaTarget.key,
                    reason = com.kiyori.data.engines.QuotaRefreshReason.RESET_BOUNDARY,
                )
            }
            val nextMinuteDelay = (60_000L - (nowMillis % 60_000L)).coerceIn(1_000L, 60_000L)
            val resetDelay = resetSec?.let { (it * 1000L - nowMillis).takeIf { d -> d > 0L } }
            delay(minOf(nextMinuteDelay, resetDelay ?: nextMinuteDelay).coerceAtLeast(1_000L))
        }
    }

    fun fmt(v: Long?): String = v?.let(numberFormat::format) ?: "暂无数据"
    fun formatHitRate(cached: Long?, input: Long?): String? {
        if (cached == null || input == null || input <= 0L) return null
        return ChatStatisticsFormatter.formatCacheHitRate(cached.toDouble() / input.toDouble())
    }

    val lastTotal = usage?.effectiveLastContextTokens
    val serverContextWindow = usage?.modelContextWindow?.takeIf { it > 0L }
    val effectiveContextWindow = serverContextWindow ?: fallbackContextWindow?.takeIf { it > 0L }
    val usingEstimatedWindow = serverContextWindow == null && effectiveContextWindow != null
    val hasContextValue = lastTotal != null && effectiveContextWindow != null && effectiveContextWindow > 0L
    val estimateRatio = if (hasContextValue) {
        lastTotal!!.toDouble() / effectiveContextWindow!!.toDouble()
    } else null
    val lastHitRate = formatHitRate(usage?.lastCachedInputTokens, usage?.lastInputTokens)
    val totalHitRate = formatHitRate(usage?.totalCachedInputTokens, usage?.totalInputTokens)

    val report = {
        ChatStatisticsFormatter.formatSanitizedUsageReport(
            engineTitle = engineTitle,
            modelId = modelId,
            usage = usage,
            effectiveContextWindow = effectiveContextWindow,
            usingEstimatedWindow = usingEstimatedWindow,
            quotaView = availableQuotaView,
            nowMillis = nowMillis,
            locale = locale,
        )
    }

    var copied by remember(chatId, targetKey) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }
    var showRequestDetails by remember(chatId, targetKey) { mutableStateOf(false) }
    var showCumulativeDetails by remember(chatId, targetKey) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { paneTitle = "用量与上下文" },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "用量与上下文",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            headerAction = {
                IconButton(
                    onClick = {
                        context.copyPlainTextToClipboard("用量与上下文", report())
                        copied = true
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(if (copied) R.string.copied_to_clipboard else R.string.chat_stats_copy),
                        tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isCodex) {
                        OutlinedButton(
                            onClick = {
                                val url = "https://chatgpt.com/settings/usage"
                                if (openInAppBrowser != null && com.kiyori.platform.engines.HostCodexProxyRelay.isEmbeddedProxyPreferredForBrowser(context)) {
                                    openInAppBrowser(url)
                                } else {
                                    runCatching {
                                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("查看官方用量")
                        }
                    }
                    if (onCompressConversation != null) {
                        val isInFlight = compactionRecord?.isInFlight == true
                        FilledTonalButton(
                            onClick = onCompressConversation,
                            enabled = canCompress && !isInFlight,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Compress, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isInFlight) "压缩中…" else "精简上下文", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Layer 1 & 2a: 当前上下文（已用）
                    item(key = "ext_context") {
                        StatisticsSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    modifier = Modifier.weight(1f),
                                    text = "当前上下文",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (usage?.isPreCompaction == true) {
                                        Surface(
                                            shape = CircleShape,
                                            color = KiyoriSemanticTone.ORANGE.resolveColors().container,
                                        ) {
                                            Text(
                                                text = "压缩前的记录",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = KiyoriSemanticTone.ORANGE.resolveColors().content,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    modelId?.takeIf { it.isNotBlank() }?.let { model ->
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        ) {
                                            Text(
                                                text = model,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            if (activeTurn != null) {
                                val stage = when {
                                    activeTurn.stopping -> "正在停止"
                                    activeTurn.pendingApproval != null -> "等待审批"
                                    activeTurn.queued -> "排队中"
                                    else -> "进行中"
                                }
                                Text("$stage · 已输出 ${fmt(activeTurn.streamedCharacters)} 字符 · ${activeTurn.items.size} 个步骤",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                                if (activeTurn.usageObservedThisTurn) {
                                    Text("本轮已上报 ${fmt(usage?.lastTokens)} token · 缓存命中 ${lastHitRate ?: "待上报"}",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (hasContextValue && effectiveContextWindow != null && estimateRatio != null) {
                                val barColor = contextUsageColor(estimateRatio.coerceIn(0.0, 1.0))
                                val approxPrefix = if (usingEstimatedWindow) "约 " else ""
                                val truePercentText = ChatStatisticsFormatter.formatContextUsage(lastTotal!!, effectiveContextWindow) ?: "—"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    Text(
                                        text = "${approxPrefix}已用 $truePercentText",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = barColor,
                                    )
                                    Text(
                                        text = "${formatContextCountZh(lastTotal)} / ${formatContextCountZh(effectiveContextWindow)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { estimateRatio.toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                                    color = barColor,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                )
                            } else {
                                Text(
                                    text = if (lastTotal != null) "最近占用 ${formatContextCountZh(lastTotal)}（窗口上限未提供）" else "等待运行时上报上下文占用",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = when {
                                    activeTurn != null && !activeTurn.contextObservedThisTurn && lastTotal != null ->
                                        "上次上报的占用，等待本轮上下文数据。"
                                    isAntigravity -> "上下文按模型请求更新，和账号剩余额度分别统计。"
                                    !isCodex -> "由本机 $engineTitle 主机上报。"
                                    usage?.isPreCompaction == true -> "压缩前的记录，等待下一次引擎上报刷新实际占用。"
                                    usingEstimatedWindow -> "窗口上限来自同来源模型目录，精简上下文不会恢复账号额度。"
                                    else -> "精简本线程的历史上下文，不会恢复账号额度。"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Layer 2b: 账号额度（剩余 · 严格按当前对话的 VerifiedQuotaTarget 隔离）
                    if (isCodex) {
                        item(key = "codex_rate_limits_${targetKey?.toOpaqueSlotId() ?: "none"}") {
                            CodexPerSourceQuotaCard(
                                target = quotaTarget,
                                state = rawQuotaState,
                                nowMillis = nowMillis,
                                locale = locale,
                                onRefresh = {
                                    val capturedTarget = quotaTarget ?: return@CodexPerSourceQuotaCard
                                    sheetScope.launch {
                                        assembly.quotaRepository.refresh(
                                            source = capturedTarget.source,
                                            key = capturedTarget.key,
                                            reason = com.kiyori.data.engines.QuotaRefreshReason.MANUAL_FORCE,
                                        )
                                    }
                                },
                            )
                        }
                    }

                    if (isAntigravity) {
                        item(key = "antigravity_quota_$chatId") {
                            val choice by remember(chatId) { assembly.bindingRepository.observeChoice(chatId) }.collectAsState()
                            val binding by androidx.compose.runtime.produceState<com.kiyori.data.engines.ResolvedChatBinding?>(
                                null, chatId, choice?.revision, activities[chatId]?.phase,
                            ) {
                                value = withContext(Dispatchers.IO) { assembly.bindingRepository.getResolvedBinding(chatId) }
                            }
                            val link = binding?.takeIf { !it.corrupted && it.entity.chatId == chatId && it.entity.engineId == engineId }?.localLink
                            val target = choice?.takeIf { binding == null && it.engineId == engineId }
                            StatisticsSectionCard {
                                com.kiyori.ui.engines.AntigravityQuotaPanel(
                                    assembly.connectionDirectory.antigravityOwner, link?.registrationId ?: target?.registrationId,
                                    link?.grantEpoch ?: target?.grantEpoch ?: 0L,
                                    activities.values.any { it.engineId == engineId && !it.phase.isTerminal },
                                )
                            }
                        }
                    }

                    // Layer 3: 折叠详情（最近一次请求 / 线程累计 / 压缩记录）
                    item(key = "ext_last_request") {
                        StatisticsSectionCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showRequestDetails = !showRequestDetails }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val title = when {
                                    showingPrevious -> "上次上报"
                                    activeTurn != null -> "本轮用量"
                                    isAntigravity -> "最近一轮"
                                    else -> "最近一次请求"
                                }
                                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (showRequestDetails) "收起" else "展开",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (showRequestDetails) {
                                if (isAntigravity) {
                                    ExternalStatRow("总计", fmt(usage?.lastTokens))
                                    ExternalStatRow("缓存写入（输入子集）", fmt(usage?.lastCacheWriteTokens))
                                }
                                ExternalStatRow("输入", fmt(usage?.lastInputTokens))
                                ExternalStatRow(
                                    label = "缓存命中（输入子集）",
                                    value = if (lastHitRate != null) "${fmt(usage?.lastCachedInputTokens)} · $lastHitRate" else fmt(usage?.lastCachedInputTokens),
                                )
                                ExternalStatRow("输出", fmt(usage?.lastOutputTokens))
                                ExternalStatRow("推理（输出子集）", fmt(usage?.lastReasoningOutputTokens))
                            } else {
                                Text(
                                    text = "输入 ${fmt(usage?.lastInputTokens)} · 输出 ${fmt(usage?.lastOutputTokens)}" +
                                        if (isAntigravity && lastHitRate != null) " · 缓存命中 $lastHitRate" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item(key = "ext_thread_total") {
                        StatisticsSectionCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showCumulativeDetails = !showCumulativeDetails }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("线程累计", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (showCumulativeDetails) "收起" else "展开",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (showCumulativeDetails) {
                                ExternalStatRow("总计", fmt(usage?.totalTokens))
                                if (isAntigravity) ExternalStatRow("缓存写入（输入子集）", fmt(usage?.totalCacheWriteTokens))
                                ExternalStatRow("输入", fmt(usage?.totalInputTokens))
                                ExternalStatRow(
                                    label = "缓存命中（输入子集）",
                                    value = if (totalHitRate != null) "${fmt(usage?.totalCachedInputTokens)} · $totalHitRate" else fmt(usage?.totalCachedInputTokens),
                                )
                                ExternalStatRow("输出", fmt(usage?.totalOutputTokens))
                                ExternalStatRow("推理（输出子集）", fmt(usage?.totalReasoningOutputTokens))
                            } else {
                                Text(
                                    text = "总计 ${fmt(usage?.totalTokens)} · 输入 ${fmt(usage?.totalInputTokens)} · 输出 ${fmt(usage?.totalOutputTokens)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (isCodex && compactionRecord != null) {
                        item(key = "ext_compaction") {
                            StatisticsSectionCard {
                                Text("压缩记录", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                val originLabel = when (compactionRecord.origin) {
                                    com.kiyori.capability.engines.EngineCompactionOrigin.MANUAL -> "手动触发"
                                    com.kiyori.capability.engines.EngineCompactionOrigin.AUTO -> "引擎自动"
                                    com.kiyori.capability.engines.EngineCompactionOrigin.UNKNOWN -> "上下文压缩"
                                }
                                val phaseLabel = when (compactionRecord.phase) {
                                    com.kiyori.runtime.engines.codex.CompactionPhase.PREPARING -> "准备连接"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.REQUESTING -> "请求中"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.COMPACTING -> "压缩中"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.COMPLETED -> "已完成"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.REJECTED -> "已拒绝"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.FAILED -> "失败"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.UNVERIFIED -> "状态待核对"
                                    com.kiyori.runtime.engines.codex.CompactionPhase.IDLE -> "空闲"
                                }
                                ExternalStatRow("来源 · 状态", "$originLabel · $phaseLabel")
                                compactionRecord.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                KiyoriLazyListScrollHandle(
                    listState = listState,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

@Composable
private fun CodexPerSourceQuotaCard(
    target: com.kiyori.integration.ai.engines.EngineAssembly.VerifiedQuotaTarget?,
    state: com.kiyori.data.engines.QuotaUiState?,
    nowMillis: Long,
    locale: Locale,
    onRefresh: () -> Unit,
) {
    val available = state as? com.kiyori.data.engines.QuotaUiState.Available
    val unavailable = state as? com.kiyori.data.engines.QuotaUiState.Unavailable
    val view = available?.data
    val refreshing = available?.refreshing == true || unavailable?.refreshing == true || state is com.kiyori.data.engines.QuotaUiState.Loading
    val planBadge = ChatStatisticsFormatter.formatPlanTypeLabel(view?.planType)
    val allowedLabel = ChatStatisticsFormatter.formatOrdinaryUsageAllowedLabel(view?.ordinaryUsageAllowed)

    StatisticsSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = target?.sourceLabel ?: "账号额度",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    planBadge?.let { plan ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = plan,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                val ageText = view?.let {
                    ChatStatisticsFormatter.formatObservedAge(
                        observedAtMillis = it.observedAtWallMillis,
                        nowMillis = nowMillis,
                        locale = locale,
                        isDiskRestored = available.freshness == com.kiyori.data.engines.QuotaFreshness.DISK_RESTORED,
                    )
                }
                val subline = listOfNotNull(target?.workspaceLabel, ageText).joinToString(" · ")
                if (subline.isNotEmpty()) {
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (target != null) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !refreshing,
                    modifier = Modifier.size(48.dp),
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "刷新本来源额度",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        if (target == null) {
            Text(
                text = "当前对话未绑定已核验的 Codex 登录来源，暂不显示账号额度。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@StatisticsSectionCard
        }

        if (available != null && view != null) {
            if (allowedLabel != null) {
                val allowed = view.ordinaryUsageAllowed == true
                val statusColors = (if (allowed) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.RED).resolveColors()
                Surface(
                    shape = CircleShape,
                    color = statusColors.container,
                ) {
                    Text(
                        text = allowedLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = statusColors.content,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            view.primary?.let { primary ->
                CodexQuotaWindowBlockV2(
                    title = ChatStatisticsFormatter.formatQuotaWindowTitle(primary.windowDurationMins),
                    window = primary,
                    nowMillis = nowMillis,
                    locale = locale,
                )
            }
            view.secondary?.let { secondary ->
                if (view.primary != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                CodexQuotaWindowBlockV2(
                    title = ChatStatisticsFormatter.formatQuotaWindowTitle(secondary.windowDurationMins),
                    window = secondary,
                    nowMillis = nowMillis,
                    locale = locale,
                )
            }
            if (view.creditsUnlimited || !view.creditsBalance.isNullOrBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                ExternalStatRow(
                    label = "额外余额",
                    value = if (view.creditsUnlimited || view.creditsBalance.equals("unlimited", ignoreCase = true)) {
                        "无限"
                    } else {
                        view.creditsBalance.orEmpty()
                    },
                )
            }
            if (view.independentResetCount != null) {
                ExternalStatRow(label = "独立重置次数", value = view.independentResetCount.toString())
            }
            if (view.spendControlReached == true) {
                Text(
                    text = "已触及消费控制上限",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            val extraBuckets = view.bucketsByLimitId.values.filter { it.primary != null || it.secondary != null }
            if (extraBuckets.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Text(
                    text = "其他额度",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                extraBuckets.forEach { bucket ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = ChatStatisticsFormatter.formatLimitBucketTitle(bucket.limitId),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        bucket.primary?.let { w ->
                            CodexQuotaWindowBlockV2(
                                title = ChatStatisticsFormatter.formatQuotaWindowTitle(w.windowDurationMins),
                                window = w,
                                nowMillis = nowMillis,
                                locale = locale,
                                compact = true,
                            )
                        }
                        bucket.secondary?.let { w ->
                            CodexQuotaWindowBlockV2(
                                title = ChatStatisticsFormatter.formatQuotaWindowTitle(w.windowDurationMins),
                                window = w,
                                nowMillis = nowMillis,
                                locale = locale,
                                compact = true,
                            )
                        }
                    }
                }
            }
            val noticeText = when (available.notice) {
                com.kiyori.data.engines.QuotaNotice.BUSY_DEFERRED -> "任务结束后更新"
                com.kiyori.data.engines.QuotaNotice.NETWORK_RETRYABLE -> "网络暂不可用，当前显示上次同源记录"
                com.kiyori.data.engines.QuotaNotice.PROTOCOL_CONFLICT -> "额度快照存在冲突，请点击刷新核对"
                com.kiyori.data.engines.QuotaNotice.UNATTRIBUTED_PUSH_PENDING_REFRESH -> "收到局部额度通知，等待刷新对齐"
                null -> if (available.freshness == com.kiyori.data.engines.QuotaFreshness.RESET_PENDING) {
                    "已到重置时间，等待更新"
                } else null
            }
            if (noticeText != null) {
                Text(
                    text = noticeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (unavailable != null) {
            val message = when (unavailable.reason) {
                com.kiyori.data.engines.QuotaUnavailableReason.NOT_SUPPORTED ->
                    "此连接未提供账号额度，你仍可查看本次请求的上下文用量。"
                com.kiyori.data.engines.QuotaUnavailableReason.REVOKED,
                com.kiyori.data.engines.QuotaUnavailableReason.UNAUTHORIZED ->
                    "原登录已失效，请检查连接。"
                com.kiyori.data.engines.QuotaUnavailableReason.ACCOUNT_MISMATCH ->
                    "需要核对登录来源，已隐藏账号额度。"
                com.kiyori.data.engines.QuotaUnavailableReason.RUNTIME_BUSY_NO_CACHE ->
                    "任务结束后更新。"
                com.kiyori.data.engines.QuotaUnavailableReason.PROTOCOL_ERROR ->
                    "额度响应格式异常，请稍后刷新重试。"
                com.kiyori.data.engines.QuotaUnavailableReason.TRANSIENT_FAILURE ->
                    "暂时无法获取账号额度，请点击刷新重试。"
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(
                    text = "正在读取当前来源额度…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CodexQuotaWindowBlockV2(
    title: String,
    window: com.kiyori.runtime.engines.codex.CodexQuotaWindow,
    nowMillis: Long,
    locale: Locale,
    compact: Boolean = false,
) {
    val validUsed = window.usedPercent?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val remainingPct = ChatStatisticsFormatter.remainingPercent(validUsed)
    val remainingRatio = remainingPct?.div(100.0)
    val isLow = remainingPct != null && remainingPct < 20.0
    val barColor = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val remainingText = ChatStatisticsFormatter.formatQuotaPercent(remainingPct)
    val resetText = ChatStatisticsFormatter.formatQuotaResetTime(window.resetsAtEpochSeconds, nowMillis, locale)
    val a11ySummary = buildString {
        append(title)
        if (remainingText != null) append("，剩余 ").append(remainingText) else append("，暂无比例")
        if (resetText != null) append("，").append(resetText)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = a11ySummary
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (remainingText != null) "剩余 $remainingText" else "暂无比例",
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = if (remainingText != null) barColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Remaining-direction progress bar (matches prototype: low remaining turns warning/error tone).
        // Never draw a misleading bar for missing or abnormal percent values (§3.4 #5).
        if (remainingRatio != null) {
            LinearProgressIndicator(
                progress = { remainingRatio.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 5.dp else 7.dp)
                    .clip(CircleShape),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (resetText != null) {
            Text(
                text = resetText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExternalStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun contextUsageColor(ratio: Double?): Color = when {
    ratio == null -> MaterialTheme.colorScheme.onSurfaceVariant
    ratio > 0.90 -> KiyoriSemanticTone.RED.resolveColors().icon
    ratio > 0.75 -> KiyoriSemanticTone.ORANGE.resolveColors().icon
    else -> KiyoriSemanticTone.BLUE.resolveColors().icon
}

internal data class ChatStatsUsageView(
    val inputTokens: Long?,
    val outputTokens: Long?,
    val totalTokens: Long?,
    val reasoningTokens: Long?,
    val cacheReadTokens: Long?,
    val cacheWriteTokens: Long?,
    val uncachedInputTokens: Long?,
    val cacheDenominatorTokens: Long?,
    val cacheHitRate: Double?,
    val requestCount: Int,
)

internal fun resolveChatStatsUsageView(
    recent: Boolean,
    cumulativeUsage: ProviderUsageAggregate,
    speed: GenerationSpeed?,
): ChatStatsUsageView {
    if (!recent) {
        val hasUsage = cumulativeUsage.providerUsageRequestCount > 0
        val hasCache = cumulativeUsage.providerCacheMetricRequestCount > 0
        val hasReasoning =
            cumulativeUsage.providerReasoningMetricRequestCount > 0 || cumulativeUsage.providerReasoningTokens > 0L
        val hasCacheWrite =
            cumulativeUsage.providerCacheWriteMetricRequestCount > 0 || cumulativeUsage.providerCacheWriteTokens > 0L
        return ChatStatsUsageView(
            inputTokens = cumulativeUsage.providerTotalInputTokens.takeIf { hasUsage },
            outputTokens = cumulativeUsage.providerOutputTokens.takeIf { hasUsage },
            totalTokens = cumulativeUsage.providerTotalTokens.takeIf { hasUsage },
            reasoningTokens = cumulativeUsage.providerReasoningTokens.takeIf { hasReasoning },
            cacheReadTokens = cumulativeUsage.providerCacheReadTokens.takeIf { hasCache },
            cacheWriteTokens = cumulativeUsage.providerCacheWriteTokens.takeIf { hasCacheWrite },
            uncachedInputTokens = cumulativeUsage.providerUncachedInputTokens.takeIf { hasUsage },
            cacheDenominatorTokens = cumulativeUsage.providerCacheMetricPromptTokens.takeIf { hasCache },
            cacheHitRate = cumulativeUsage.cacheHitRate,
            requestCount = cumulativeUsage.requestCount,
        )
    }
    val recentAgg = speed?.providerUsage
    val hasUsage = (recentAgg?.providerUsageRequestCount ?: 0) > 0
    val hasCache = (recentAgg?.providerCacheMetricRequestCount ?: 0) > 0
    val input = speed?.inputTokens ?: recentAgg?.providerTotalInputTokens?.takeIf { hasUsage }
    val output = speed?.outputTokens ?: recentAgg?.providerOutputTokens?.takeIf { hasUsage }
    val total = when {
        input != null && output != null -> input + output
        hasUsage && recentAgg != null -> recentAgg.providerTotalTokens
        else -> null
    }
    val reasoning = speed?.reasoningTokens ?: recentAgg?.providerReasoningTokens?.takeIf {
        recentAgg.providerReasoningMetricRequestCount > 0 || recentAgg.providerReasoningTokens > 0L
    }
    val cacheWrite = speed?.cacheWriteTokens ?: recentAgg?.providerCacheWriteTokens?.takeIf {
        recentAgg.providerCacheWriteMetricRequestCount > 0 || recentAgg.providerCacheWriteTokens > 0L
    }
    val cacheRead = recentAgg?.providerCacheReadTokens?.takeIf { hasCache }
    val cacheDenom = recentAgg?.providerCacheMetricPromptTokens?.takeIf { hasCache }
    val uncached = recentAgg?.providerUncachedInputTokens?.takeIf { hasUsage }
        ?: if (input != null && cacheRead != null) {
            (input - cacheRead - (cacheWrite ?: 0L)).coerceAtLeast(0L)
        } else {
            null
        }
    val hitRate = recentAgg?.cacheHitRate
        ?: if (cacheRead != null && cacheDenom != null && cacheDenom > 0L && cacheRead <= cacheDenom) {
            cacheRead.toDouble() / cacheDenom.toDouble()
        } else {
            null
        }
    return ChatStatsUsageView(
        inputTokens = input,
        outputTokens = output,
        totalTokens = total,
        reasoningTokens = reasoning,
        cacheReadTokens = cacheRead,
        cacheWriteTokens = cacheWrite,
        uncachedInputTokens = uncached,
        cacheDenominatorTokens = cacheDenom,
        cacheHitRate = hitRate,
        requestCount = recentAgg?.requestCount ?: if (speed != null) 1 else 0,
    )
}

@Composable
private fun ChatStatisticsSheet(
    chatId: String?,
    currentTokens: Long,
    maxTokens: Long,
    cumulativeUsage: ProviderUsageAggregate,
    speed: GenerationSpeed?,
    enableSummary: Boolean,
    summaryTokenThreshold: Float,
    canCompress: Boolean,
    onToggleSummary: (() -> Unit)?,
    onUpdateSummaryThreshold: ((Float) -> Unit)?,
    onCompressConversation: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val numberFormat = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val unavailable = stringResource(R.string.chat_stats_unavailable)
    val title = stringResource(R.string.chat_stats_title)
    var recent by rememberSaveable { mutableStateOf(false) }
    var usageDetailsExpanded by rememberSaveable(chatId) { mutableStateOf(false) }
    var breakdown by remember(chatId) { mutableStateOf<ConversationTokenBreakdown?>(null) }
    var breakdownLoading by remember(chatId) { mutableStateOf(true) }
    var expandedGroupIds by remember(chatId) { mutableStateOf(emptySet<String>()) }
    var thresholdMenuOpen by remember { mutableStateOf(false) }

    // 轮次 / 步骤层级账本观察与底部维度控制状态（参考 DeepSeek Harness 统计页）
    val stepRepository = remember(context) {
        ConversationTurnStepRepository(AppDatabase.getDatabase(context.applicationContext))
    }
    val rawTurnSteps by remember(chatId, stepRepository) {
        if (chatId.isNullOrBlank()) kotlinx.coroutines.flow.flowOf(emptyList())
        else stepRepository.observeSteps(chatId)
    }.collectAsState(initial = emptyList())
    var showSummaryRow by rememberSaveable(chatId) { mutableStateOf(true) }
    var showEventSteps by rememberSaveable(chatId) { mutableStateOf(true) }
    var showContextDelta by rememberSaveable(chatId) { mutableStateOf(false) }
    var cumulativeContextMode by rememberSaveable(chatId) { mutableStateOf(false) }
    val turnGroups = remember(rawTurnSteps, showEventSteps) {
        groupConversationTurnSteps(rawTurnSteps, includeEventSteps = showEventSteps)
    }
    var expandedTurns by remember(chatId) { mutableStateOf<Set<Int>>(emptySet()) }
    var initializedLatestTurn by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(turnGroups.size) {
        if (turnGroups.isNotEmpty() && !initializedLatestTurn) {
            expandedTurns = setOf(turnGroups.last().turnNumber)
            initializedLatestTurn = true
        }
    }
    var expandedStepIds by remember(chatId) { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(chatId, cumulativeUsage.requestCount, currentTokens) {
        breakdownLoading = true
        breakdown = loadConversationBreakdown(context, chatId)
        breakdownLoading = false
    }

    val usageView = remember(recent, cumulativeUsage, speed) {
        resolveChatStatsUsageView(recent = recent, cumulativeUsage = cumulativeUsage, speed = speed)
    }
    val scopeLabel = stringResource(if (recent) R.string.chat_stats_recent else R.string.chat_stats_cumulative)

    // 统一上下文窗口基数：优先采用模型窗口上限，其次本地估算总和
    val estimatedTotal = breakdown?.totalEstimatedTokens ?: 0L
    val effectiveUsed = if (currentTokens > 0L) currentTokens else estimatedTotal
    val windowDenominator = when {
        maxTokens > 0L -> maxTokens
        effectiveUsed > 0L -> effectiveUsed
        else -> 0L
    }
    val usedRatio = if (windowDenominator > 0L) (effectiveUsed.toDouble() / windowDenominator.toDouble()) else null
    val clampedThreshold = summaryTokenThreshold.coerceIn(0.30f, 0.98f)
    val compressionLimitTokens = if (enableSummary && maxTokens > 0L) {
        (maxTokens * clampedThreshold.toDouble()).toLong().coerceIn(0L, maxTokens)
    } else {
        maxTokens
    }
    val compressionBufferTokens = if (enableSummary && maxTokens > 0L) {
        (maxTokens - compressionLimitTokens).coerceAtLeast(0L)
    } else 0L
    val availableSpaceTokens = if (maxTokens > 0L) {
        (compressionLimitTokens - effectiveUsed).coerceAtLeast(0L)
    } else 0L

    // 若服务端实报了 currentTokens 且与本地估算存在口径差，按比例校准各项用于百分比条与列表显示，保证各占比严丝合缝
    val scaleFactor = remember(currentTokens, estimatedTotal) {
        if (currentTokens > 0L && estimatedTotal > 0L) {
            (currentTokens.toDouble() / estimatedTotal.toDouble()).coerceIn(0.25, 4.0)
        } else 1.0
    }
    val displayGroups = remember(breakdown, scaleFactor) {
        val raw = breakdown?.groups.orEmpty()
        raw.map { g ->
            val scaledItems = g.items.map { item ->
                item.copy(tokens = (item.tokens * scaleFactor).toLong().coerceAtLeast(if (item.tokens > 0L) 1L else 0L))
            }
            val scaledGroupTokens = if (scaledItems.isNotEmpty()) {
                scaledItems.sumOf { it.tokens }
            } else {
                (g.tokens * scaleFactor).toLong()
            }
            g.copy(tokens = scaledGroupTokens, items = scaledItems)
        }.sortedByDescending { it.tokens }
    }

    val percentage = usedRatio?.let { formatPercent1Decimal(it * 100.0) } ?: unavailable
    val contextCountCompact = if (maxTokens > 0L) {
        "${formatContextCountZh(effectiveUsed)} / ${formatContextCountZh(maxTokens)}"
    } else {
        formatContextCountZh(effectiveUsed)
    }

    val speedLabel = stringResource(R.string.chat_stats_generation_speed)
    val speedValue = ChatStatisticsFormatter.formatGenerationSpeed(speed?.tokensPerSecond)?.let {
        stringResource(R.string.chat_stats_speed_value, it)
    } ?: unavailable
    val speedSource = stringResource(
        when {
            speed?.tokensPerSecond == null -> R.string.chat_stats_speed_no_sample
            speed.isEstimated -> R.string.chat_stats_speed_estimated
            else -> R.string.chat_stats_speed_reported
        },
    )
    fun reportedTokens(value: Long?) = value?.let(numberFormat::format) ?: unavailable

    val usageRows = listOf(
        stringResource(R.string.chat_stats_input_label) to reportedTokens(usageView.inputTokens),
        stringResource(R.string.chat_stats_output_label) to reportedTokens(usageView.outputTokens),
        stringResource(R.string.chat_stats_total_label) to reportedTokens(usageView.totalTokens),
        stringResource(R.string.chat_stats_reasoning_label) to reportedTokens(usageView.reasoningTokens),
    )
    val cacheRows = listOf(
        stringResource(R.string.chat_stats_cache_read_label) to reportedTokens(usageView.cacheReadTokens),
        stringResource(R.string.chat_stats_cache_write_label) to reportedTokens(usageView.cacheWriteTokens),
        stringResource(R.string.chat_stats_uncached_label) to reportedTokens(usageView.uncachedInputTokens),
        stringResource(R.string.chat_stats_cache_denominator) to reportedTokens(usageView.cacheDenominatorTokens),
    )
    val secondaryDetailMetrics = listOf(
        stringResource(R.string.chat_stats_reasoning_label) to reportedTokens(usageView.reasoningTokens),
        stringResource(R.string.chat_stats_cache_write_label) to reportedTokens(usageView.cacheWriteTokens),
        stringResource(R.string.chat_stats_uncached_label) to reportedTokens(usageView.uncachedInputTokens),
        stringResource(R.string.chat_stats_cache_denominator) to reportedTokens(usageView.cacheDenominatorTokens),
    )
    val latency = ChatStatisticsFormatter.formatDuration(speed?.firstOutputLatencyMs) ?: unavailable
    val duration = ChatStatisticsFormatter.formatDuration(speed?.requestDurationMs) ?: unavailable
    val cacheHitDisplay = ChatStatisticsFormatter.formatCacheHitRate(usageView.cacheHitRate) ?: unavailable

    val report = {
        buildString {
            appendLine(title)
            appendLine("上下文：已使用 $percentage ($contextCountCompact)")
            if (enableSummary && maxTokens > 0L) {
                appendLine("自动压缩阈值：${formatContextCountZh(compressionLimitTokens)} · ${(clampedThreshold * 100).toInt()}%")
            }
            if (displayGroups.isNotEmpty()) {
                appendLine("--- 上下文模块与工具占比 ---")
                val denom = windowDenominator.coerceAtLeast(1L)
                displayGroups.forEach { g ->
                    val pct = formatPercent1Decimal(g.tokens * 100.0 / denom)
                    appendLine("${g.category.label}: ${numberFormat.format(g.tokens)} ($pct)")
                    g.items.forEach { item ->
                        val sub = item.subtitle?.let { " ($it)" }.orEmpty()
                        appendLine("  - ${item.label}$sub: ${numberFormat.format(item.tokens)}")
                    }
                }
            }
            appendLine("--- $scopeLabel ---")
            appendLine("$speedLabel: $speedValue · 首字 $latency · 耗时 $duration")
            appendLine("缓存命中率: $cacheHitDisplay")
            (usageRows + cacheRows).forEach { (l, v) -> appendLine("$l: $v") }
        }
    }

    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    val listState = rememberLazyListState()

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { paneTitle = title },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "上下文与统计",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            headerAction = {
                IconButton(
                    onClick = {
                        context.copyPlainTextToClipboard(title, report())
                        copied = true
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(if (copied) R.string.copied_to_clipboard else R.string.chat_stats_copy),
                        tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
            },
            footer = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val footerLabel = when {
                        maxTokens <= 0L -> "上下文窗口未配置上限"
                        enableSummary && availableSpaceTokens <= 0L -> "已达到自动压缩阈值"
                        enableSummary -> "距离自动压缩还剩 ${formatContextCountZh(availableSpaceTokens)}"
                        else -> "剩余可用空间 ${formatContextCountZh(availableSpaceTokens)}"
                    }
                    Text(
                        text = footerLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enableSummary && maxTokens > 0L && availableSpaceTokens <= 0L) {
                            KiyoriSemanticTone.ORANGE.resolveColors().icon
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onCompressConversation != null) {
                        FilledTonalButton(
                            onClick = onCompressConversation,
                            enabled = canCompress,
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.Compress, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "压缩会话",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            },
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 1. 顶部「上下文」总览卡（对标 Antigravity 多色堆叠条 + 自动压缩阈值 + 精细模块占比表）
                    item(key = "context_inspector") {
                        StatisticsSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "已使用 $percentage",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = contextCountCompact,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // 多色分段堆叠上下文条
                            StackedContextProgressBar(
                                groups = displayGroups,
                                compressionBufferTokens = compressionBufferTokens,
                                availableSpaceTokens = availableSpaceTokens,
                                totalWindowTokens = windowDenominator,
                            )

                            // 自动压缩阈值配置行
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "自动压缩阈值",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Box {
                                        val thresholdLabel = if (enableSummary && maxTokens > 0L) {
                                            "${formatContextCountZh(compressionLimitTokens)} · ${(clampedThreshold * 100).toInt()}%"
                                        } else if (enableSummary) {
                                            "${(clampedThreshold * 100).toInt()}%"
                                        } else {
                                            "未开启"
                                        }
                                        Row(
                                            modifier = Modifier
                                                .clip(KiyoriUiShapes.small)
                                                .clickable(enabled = onUpdateSummaryThreshold != null || onToggleSummary != null) {
                                                    thresholdMenuOpen = true
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = thresholdLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (enableSummary) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (onUpdateSummaryThreshold != null || onToggleSummary != null) {
                                                Icon(
                                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                                    contentDescription = "调整自动压缩阈值",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                        DropdownMenu(
                                            expanded = thresholdMenuOpen,
                                            onDismissRequest = { thresholdMenuOpen = false },
                                            shape = RoundedCornerShape(14.dp),
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            if (onToggleSummary != null) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = if (enableSummary) "关闭自动压缩" else "开启自动压缩",
                                                            fontWeight = FontWeight.Medium,
                                                        )
                                                    },
                                                    onClick = {
                                                        thresholdMenuOpen = false
                                                        onToggleSummary()
                                                    },
                                                )
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                            }
                                            listOf(0.50f, 0.65f, 0.75f, 0.85f, 0.90f, 0.95f).forEach { preset ->
                                                val isSel = enableSummary && kotlin.math.abs(clampedThreshold - preset) < 0.01f
                                                val presetTok = if (maxTokens > 0L) " · ${formatContextCountZh((maxTokens * preset).toLong())}" else ""
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "${(preset * 100).toInt()}%$presetTok",
                                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                        )
                                                    },
                                                    trailingIcon = if (isSel) {
                                                        { Icon(Icons.Outlined.Check, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }
                                                    } else null,
                                                    onClick = {
                                                        thresholdMenuOpen = false
                                                        if (!enableSummary) onToggleSummary?.invoke()
                                                        onUpdateSummaryThreshold?.invoke(preset)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = "阈值越低，Kiyori 越早整理较早的消息。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                            if (breakdownLoading) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else {
                                // 细分类占比列表（色点 + 名称 | Token | 占窗口 %）
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    displayGroups.forEach { group ->
                                        val pctText = if (windowDenominator > 0L) {
                                            formatPercent1Decimal(group.tokens * 100.0 / windowDenominator.toDouble())
                                        } else "—"
                                        ContextLegendRow(
                                            dotColor = group.category.color,
                                            label = group.category.label,
                                            tokenText = formatContextCountZh(group.tokens),
                                            percentText = pctText,
                                            onClick = if (group.items.isNotEmpty()) {
                                                {
                                                    val id = group.category.id
                                                    expandedGroupIds = if (id in expandedGroupIds) expandedGroupIds - id else expandedGroupIds + id
                                                }
                                            } else null,
                                        )
                                    }
                                }

                                // 缓冲区 / 可用空间 / 延迟加载行（使用语义化 onSurfaceVariant 透明度，适配浅色与深色主题）
                                if (maxTokens > 0L || (breakdown?.deferredToolsTokens ?: 0L) > 0L) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        if (enableSummary && compressionBufferTokens > 0L && windowDenominator > 0L) {
                                            ContextLegendRow(
                                                dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                                                label = "自动压缩缓冲区",
                                                tokenText = formatContextCountZh(compressionBufferTokens),
                                                percentText = formatPercent1Decimal(compressionBufferTokens * 100.0 / windowDenominator.toDouble()),
                                                muted = true,
                                            )
                                        }
                                        if (maxTokens > 0L && windowDenominator > 0L) {
                                            ContextLegendRow(
                                                dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f),
                                                label = "可用空间",
                                                tokenText = formatContextCountZh(availableSpaceTokens),
                                                percentText = formatPercent1Decimal(availableSpaceTokens * 100.0 / windowDenominator.toDouble()),
                                                muted = true,
                                            )
                                        }
                                        val deferred = breakdown?.deferredToolsTokens ?: 0L
                                        if (deferred > 0L) {
                                            ContextLegendRow(
                                                dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.52f),
                                                label = "扩展包 / MCP 工具（延迟加载）",
                                                tokenText = formatContextCountZh(deferred),
                                                percentText = "—",
                                                muted = true,
                                            )
                                        }
                                    }
                                }

                                // 下半区：可折叠逐项展开树（▸ 消息 · N / ▸ 工具调用与返回 · N / ▸ 技能 · N ...）
                                if (displayGroups.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        displayGroups.forEach { group ->
                                            val isOpen = group.category.id in expandedGroupIds
                                            CollapsibleBreakdownSection(
                                                group = group,
                                                expanded = isOpen,
                                                windowDenominator = windowDenominator,
                                                numberFormat = numberFormat,
                                                onToggle = {
                                                    val id = group.category.id
                                                    expandedGroupIds = if (isOpen) expandedGroupIds - id else expandedGroupIds + id
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. 实时性能与用量 KPI 卡片（含 累计 / 最近一次 切换 + 可折叠细项明细，消除冗余第 4 卡）
                    item(key = "usage_kpi") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StatsSegmentedSwitch(
                                    options = listOf(
                                        false to stringResource(R.string.chat_stats_cumulative),
                                        true to stringResource(R.string.chat_stats_recent),
                                    ),
                                    selected = recent,
                                    onSelect = { recent = it },
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                val subtitleBadge = when {
                                    copied -> stringResource(R.string.copied_to_clipboard)
                                    recent && !speed?.providerModel.isNullOrBlank() -> speed.providerModel.orEmpty()
                                    recent && speed == null -> unavailable
                                    else -> "${numberFormat.format(usageView.requestCount)} req"
                                }
                                Text(
                                    text = subtitleBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StatsKpiTile(
                                    icon = Icons.Outlined.DataUsage,
                                    label = stringResource(R.string.chat_stats_total_label),
                                    value = reportedTokens(usageView.totalTokens),
                                    subtext = "入 ${reportedTokens(usageView.inputTokens)} · 出 ${reportedTokens(usageView.outputTokens)}",
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                StatsKpiTile(
                                    icon = Icons.Outlined.Cached,
                                    label = stringResource(R.string.chat_stats_cache_rate_label),
                                    value = cacheHitDisplay,
                                    subtext = "读取 ${reportedTokens(usageView.cacheReadTokens)}",
                                    accentColor = KiyoriSemanticTone.GREEN.resolveColors().icon,
                                    progress = usageView.cacheHitRate?.toFloat()?.coerceIn(0f, 1f),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StatsKpiTile(
                                    icon = Icons.Outlined.Bolt,
                                    label = speedLabel,
                                    value = speedValue,
                                    subtext = "首字 $latency · 耗时 $duration",
                                    accentColor = KiyoriSemanticTone.PURPLE.resolveColors().icon,
                                    modifier = Modifier.weight(1f),
                                )
                                val toolCalls = breakdown?.totalToolCalls ?: 0
                                val activeMsgs = breakdown?.activeMessageCount ?: 0
                                StatsKpiTile(
                                    icon = Icons.Outlined.Memory,
                                    label = "窗口消息与工具",
                                    value = "$activeMsgs 消息",
                                    subtext = "$toolCalls 次工具调用" + if (breakdown?.hasActiveSummaryBoundary == true) " · 含摘要" else "",
                                    accentColor = KiyoriSemanticTone.ORANGE.resolveColors().icon,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // 折叠式次级用量与缓存明细抽屉（默认收起，保持主视觉紧凑聚焦）
                            Surface(
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(KiyoriUiShapes.card)
                                            .clickable { usageDetailsExpanded = !usageDetailsExpanded }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (usageDetailsExpanded) "收起用量与缓存明细" else "展开用量与缓存明细",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = scopeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        )
                                        Icon(
                                            imageVector = if (usageDetailsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    AnimatedVisibility(visible = usageDetailsExpanded) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                            secondaryDetailMetrics.chunked(2).forEach { pair ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    pair.forEach { (label, value) ->
                                                        Column(
                                                            modifier = Modifier.weight(1f),
                                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                                        ) {
                                                            Text(
                                                                text = label,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            Text(
                                                                text = value,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                fontFamily = FontFamily.Monospace,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = MaterialTheme.colorScheme.onSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Text(
                                                text = speedSource,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. 轮次 / 步骤层级性能账本（置底承接长列表展开）
                    item(key = "turn_step_ledger") {
                        TurnStepLedgerSection(
                            turnGroups = turnGroups,
                            expandedTurns = expandedTurns,
                            expandedStepIds = expandedStepIds,
                            showSummaryRow = showSummaryRow,
                            showEventSteps = showEventSteps,
                            showContextDelta = showContextDelta,
                            cumulativeContextMode = cumulativeContextMode,
                            onToggleTurn = { turnNum ->
                                expandedTurns = if (turnNum in expandedTurns) expandedTurns - turnNum else expandedTurns + turnNum
                            },
                            onToggleStepDetail = { stepId ->
                                expandedStepIds = if (stepId in expandedStepIds) expandedStepIds - stepId else expandedStepIds + stepId
                            },
                            onToggleSummaryRow = { showSummaryRow = !showSummaryRow },
                            onToggleEventSteps = { showEventSteps = !showEventSteps },
                            onToggleContextDelta = { showContextDelta = !showContextDelta },
                            onSetCumulativeContext = { cumulativeContextMode = it },
                            onToggleExpandAll = {
                                val allExpanded = turnGroups.isNotEmpty() && expandedTurns.size >= turnGroups.size
                                expandedTurns = if (allExpanded) emptySet() else turnGroups.map { it.turnNumber }.toSet()
                            },
                        )
                    }
                }
                KiyoriLazyListScrollHandle(
                    listState = listState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun StackedContextProgressBar(
    groups: List<ContextBreakdownGroup>,
    compressionBufferTokens: Long,
    availableSpaceTokens: Long,
    totalWindowTokens: Long,
) {
    val denom = totalWindowTokens.coerceAtLeast(
        groups.sumOf { it.tokens } + compressionBufferTokens + availableSpaceTokens
    ).coerceAtLeast(1L)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        groups.forEach { group ->
            val w = (group.tokens.toFloat() / denom.toFloat()).coerceAtLeast(0f)
            if (w >= 0.004f) {
                Box(
                    modifier = Modifier
                        .weight(w)
                        .fillMaxHeight()
                        .background(group.category.color)
                )
            }
        }
        val bufWeight = (compressionBufferTokens.toFloat() / denom.toFloat()).coerceAtLeast(0f)
        if (bufWeight >= 0.004f) {
            Box(
                modifier = Modifier
                    .weight(bufWeight)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f))
            )
        }
        val availWeight = (availableSpaceTokens.toFloat() / denom.toFloat()).coerceAtLeast(0f)
        if (availWeight >= 0.004f) {
            Box(
                modifier = Modifier
                    .weight(availWeight)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            )
        }
    }
}

@Composable
private fun ContextLegendRow(
    dotColor: Color,
    label: String,
    tokenText: String,
    percentText: String,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.extraSmall)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(RoundedCornerShape(2.5.dp))
                .background(dotColor)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = tokenText,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (muted) FontWeight.Normal else FontWeight.Medium,
            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
        Text(
            text = percentText,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 46.dp),
        )
    }
}

@Composable
private fun CollapsibleBreakdownSection(
    group: ContextBreakdownGroup,
    expanded: Boolean,
    windowDenominator: Long,
    numberFormat: NumberFormat,
    onToggle: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KiyoriUiShapes.small)
                .clickable(enabled = group.items.isNotEmpty(), onClick = onToggle)
                .padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandMore else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "${group.category.label} · ${group.countLabel}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatContextCountZh(group.tokens),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded && group.items.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, top = 2.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                group.items.forEach { item ->
                    val pct = if (windowDenominator > 0L) {
                        formatPercent1Decimal(item.tokens * 100.0 / windowDenominator.toDouble())
                    } else ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = if (item.monospace) FontFamily.Monospace else FontFamily.Default,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!item.subtitle.isNullOrBlank()) {
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = numberFormat.format(item.tokens),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (pct.isNotEmpty()) {
                            Text(
                                text = pct,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = group.category.color,
                                textAlign = TextAlign.End,
                                modifier = Modifier.widthIn(min = 42.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> StatsSegmentedSwitch(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEach { (value, label) ->
                val isSel = value == selected
                Surface(
                    modifier = Modifier
                        .clip(KiyoriUiShapes.extraSmall)
                        .selectable(selected = isSel, role = Role.Tab, onClick = { onSelect(value) }),
                    shape = KiyoriUiShapes.extraSmall,
                    color = if (isSel) MaterialTheme.colorScheme.surface else Color.Transparent,
                    shadowElevation = if (isSel) 1.dp else 0.dp,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsKpiTile(
    icon: ImageVector,
    label: String,
    value: String,
    subtext: String,
    accentColor: Color,
    progress: Float? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(CircleShape),
                    color = accentColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
            Text(
                text = subtext,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatisticsSectionCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun StatisticsCompactRow(label: String, value: String, highlighted: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun TurnStepLedgerSection(
    turnGroups: List<ConversationTurnGroup>,
    expandedTurns: Set<Int>,
    expandedStepIds: Set<String>,
    showSummaryRow: Boolean,
    showEventSteps: Boolean,
    showContextDelta: Boolean,
    cumulativeContextMode: Boolean,
    onToggleTurn: (Int) -> Unit,
    onToggleStepDetail: (String) -> Unit,
    onToggleSummaryRow: () -> Unit,
    onToggleEventSteps: () -> Unit,
    onToggleContextDelta: () -> Unit,
    onSetCumulativeContext: (Boolean) -> Unit,
    onToggleExpandAll: () -> Unit,
) {
    val allExpanded = turnGroups.isNotEmpty() && expandedTurns.size >= turnGroups.size
    StatisticsSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "轮次与步骤账本",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (turnGroups.isEmpty()) {
                        "新对话回合将自动记录每轮每步的耗时、缓存命中与工具明细"
                    } else {
                        "${turnGroups.size} 轮 · 共 ${turnGroups.sumOf { it.steps.size }} 步"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (turnGroups.isNotEmpty()) {
                TextButton(
                    onClick = onToggleExpandAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp),
                ) {
                    Icon(
                        imageVector = if (allExpanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (allExpanded) "收起全部" else "展开全部",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        if (turnGroups.isEmpty()) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = "当前对话暂无单步采样记录（历史对话仅保留上方汇总统计；继续发送消息后将按「第几轮 → 第几步」实时呈现）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
            }
        } else {
            // 底部同款高密度维度开关栏（横滑紧凑胶囊）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LedgerFilterChip("合计行", showSummaryRow, onToggleSummaryRow)
                LedgerFilterChip("事件行", showEventSteps, onToggleEventSteps)
                LedgerFilterChip("上下文 +Δ", showContextDelta, onToggleContextDelta)
                LedgerFilterChip(
                    label = if (cumulativeContextMode) "口径：累计" else "口径：最新",
                    selected = cumulativeContextMode,
                    onClick = { onSetCumulativeContext(!cumulativeContextMode) },
                )
            }

            // 三色耗时占比图例，避免用户对浅蓝/蓝/琥珀橙分段语义产生歧义
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DurationLegendItem(Color(0xFF93C5FD), stringResource(R.string.subagent_first_token))
                DurationLegendItem(Color(0xFF3B82F6), stringResource(R.string.subagent_generation))
                DurationLegendItem(Color(0xFFF59E0B), stringResource(R.string.subagent_execution))
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                turnGroups.forEach { group ->
                    val isOpen = group.turnNumber in expandedTurns
                    TurnLedgerCard(
                        group = group,
                        expanded = isOpen,
                        expandedStepIds = expandedStepIds,
                        showContextDelta = showContextDelta,
                        cumulativeContextMode = cumulativeContextMode,
                        onToggleExpand = { onToggleTurn(group.turnNumber) },
                        onToggleStepDetail = onToggleStepDetail,
                    )
                }

                if (showSummaryRow) {
                    TurnLedgerSummaryRow(
                        turnGroups = turnGroups,
                        cumulativeContextMode = cumulativeContextMode,
                    )
                }
            }
        }
    }
}

@Composable
private fun TurnLedgerCard(
    group: ConversationTurnGroup,
    expanded: Boolean,
    expandedStepIds: Set<String>,
    showContextDelta: Boolean,
    cumulativeContextMode: Boolean,
    onToggleExpand: () -> Unit,
    onToggleStepDetail: (String) -> Unit,
) {
    val timeLabel = remember(group.startedAt) {
        java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(java.util.Date(group.startedAt))
    }
    val contextVal = if (cumulativeContextMode) group.cumulativeContextTokens else group.latestContextTokens
    val red = KiyoriSemanticTone.RED.resolveColors()
    val blue = KiyoriSemanticTone.BLUE.resolveColors()

    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (group.failedToolCount > 0) 0.9.dp else 0.75.dp,
            color = if (group.failedToolCount > 0) red.icon.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // 第 N 轮 标题 + 触发摘要 + 展开箭头
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.extraSmall)
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "第 ${group.turnNumber} 轮",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = group.triggerPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            // 失败徽标 + 聚合工具 Chips
            if (group.failedToolCount > 0 || group.toolCounts.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (group.failedToolCount > 0) {
                        Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.error) {
                            Text(
                                text = "失败 ${group.failedToolCount}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    group.toolCounts.take(6).forEach { (name, count) ->
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = blue.container.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = "$name ×$count",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = blue.icon,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (group.toolCounts.size > 6) {
                        Text(
                            text = "其他 ${group.toolCounts.size - 6} 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (group.totalToolChars > 0) {
                        Text(
                            text = "~${formatCompactCountK(group.totalToolChars.toLong())} 字符",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 紧凑核心 KPI 行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LedgerMiniMetric("上下文", formatCompactCountK(contextVal), Modifier.weight(1f))
                LedgerMiniMetric("输出", formatCompactCountK(group.totalOutputTokens), Modifier.weight(1f))
                LedgerMiniMetric(
                    "缓存命中",
                    group.cacheHitRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—",
                    Modifier.weight(1f),
                )
                LedgerMiniMetric(
                    "速度",
                    group.averageOutputSpeedTokPerSec?.let { String.format(Locale.US, "%.0f/s", it) } ?: "—",
                    Modifier.weight(1f),
                )
            }

            // 三色耗时占比条（浅蓝=首Token，蓝=模型生成，琥珀橙=工具耗时）
            DurationBreakdownBar(
                ttftMs = group.totalFirstTokenLatencyMs ?: 0L,
                modelMs = group.totalModelDurationMs,
                toolMs = group.totalToolDurationMs,
                totalMs = group.totalDurationMs,
            )

            // 展开后的「第 1 步 / 第 2 步 …」明细列表
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    group.steps.forEachIndexed { idx, stepView ->
                        TurnStepRowItem(
                            displayStepNumber = idx + 1,
                            stepView = stepView,
                            showContextDelta = showContextDelta,
                            detailExpanded = stepView.entity.stepId in expandedStepIds,
                            onToggleDetail = { onToggleStepDetail(stepView.entity.stepId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnStepRowItem(
    displayStepNumber: Int,
    stepView: ConversationTurnStepView,
    showContextDelta: Boolean,
    detailExpanded: Boolean,
    onToggleDetail: () -> Unit,
) {
    val entity = stepView.entity
    val hasFailure = entity.failedToolCount > 0 || entity.stepType == ConversationTurnStepEntity.STEP_TYPE_ERROR
    val red = KiyoriSemanticTone.RED.resolveColors()
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    val blue = KiyoriSemanticTone.BLUE.resolveColors()
    val stepTime = remember(entity.startedAt) {
        java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(java.util.Date(entity.startedAt))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .width(2.dp)
                .height(34.dp)
                .clip(CircleShape)
                .background(if (hasFailure) red.icon else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        )
        Surface(
            onClick = onToggleDetail,
            shape = KiyoriUiShapes.extraSmall,
            color = if (hasFailure) red.container.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
            modifier = Modifier.weight(1f),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "第 $displayStepNumber 步",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasFailure) red.icon else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stepTime,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasFailure) {
                        Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.error) {
                            Text(
                                text = "失败${if (entity.failedToolCount > 0) " ${entity.failedToolCount}" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (detailExpanded) "收起" else "详情",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                // 执行内容简述（工具调用 或 回答摘要）
                val leadTool = stepView.tools.firstOrNull()
                if (leadTool != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = leadTool.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = if (leadTool.success) blue.icon else red.icon,
                        )
                        val extraCount = if (stepView.tools.size > 1) " 等${stepView.tools.size}项" else ""
                        Text(
                            text = "${leadTool.brief.ifBlank { "${leadTool.chars} 字符" }}$extraCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = if (entity.stepType == ConversationTurnStepEntity.STEP_TYPE_COMPACTION) "压缩" else "回答",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = green.icon,
                        )
                        Text(
                            text = entity.answerPreview ?: entity.errorMessage ?: "模型输出完成",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // 单行等宽指标 + 微型耗时条
                val ctxText = buildString {
                    append(formatCompactCountK(entity.contextTokens))
                    if (showContextDelta && stepView.contextDeltaTokens != null) {
                        val sign = if (stepView.contextDeltaTokens >= 0L) "+" else ""
                        append(" ($sign${formatCompactCountK(stepView.contextDeltaTokens)})")
                    }
                }
                val metricsLine = buildList {
                    add("文 $ctxText")
                    add("出 ${formatCompactCountK(entity.outputTokens)}")
                    stepView.cacheHitRate?.let { add("缓 ${String.format(Locale.US, "%.0f%%", it * 100.0)}") }
                    entity.firstTokenLatencyMs?.let { add("首 ${formatDurationMsShort(it)}") }
                    entity.outputSpeedTokPerSec?.let { add("${String.format(Locale.US, "%.0f", it)}t/s") }
                    if (entity.toolDurationMs > 0L) add("具 ${formatDurationMsShort(entity.toolDurationMs)}")
                }.joinToString(" · ")
                Text(
                    text = metricsLine,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                DurationBreakdownBar(
                    ttftMs = entity.firstTokenLatencyMs ?: 0L,
                    modelMs = entity.modelDurationMs,
                    toolMs = entity.toolDurationMs,
                    totalMs = entity.totalDurationMs,
                    compact = true,
                )

                // 点击展开的详尽步骤清单
                AnimatedVisibility(visible = detailExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        if (!entity.providerModel.isNullOrBlank()) {
                            Text(
                                text = "模型：${entity.providerModel}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (stepView.tools.isNotEmpty()) {
                            stepView.tools.forEach { t ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (t.success) Icons.Outlined.Check else Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (t.success) green.icon else red.icon,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = t.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = t.brief.ifBlank { "${t.chars} 字符" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        if (!entity.errorMessage.isNullOrBlank()) {
                            Text(
                                text = "错误：${entity.errorMessage}",
                                style = MaterialTheme.typography.labelSmall,
                                color = red.icon,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnLedgerSummaryRow(
    turnGroups: List<ConversationTurnGroup>,
    cumulativeContextMode: Boolean,
) {
    val totalSteps = turnGroups.sumOf { it.steps.size }
    val ctx = if (cumulativeContextMode) {
        turnGroups.sumOf { it.cumulativeContextTokens }
    } else {
        turnGroups.lastOrNull()?.latestContextTokens ?: 0L
    }
    val out = turnGroups.sumOf { it.totalOutputTokens }
    val cached = turnGroups.sumOf { it.totalCachedInputTokens }
    val cumCtx = turnGroups.sumOf { it.cumulativeContextTokens }
    val cacheRate = if (cumCtx > 0L) (cached.toDouble() / cumCtx.toDouble()).coerceIn(0.0, 1.0) else null
    val modelMs = turnGroups.sumOf { it.totalModelDurationMs }
    val toolMs = turnGroups.sumOf { it.totalToolDurationMs }
    val totalMs = turnGroups.sumOf { it.totalDurationMs }

    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "合计（${turnGroups.size} 轮 / $totalSteps 步）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = formatDurationMsShort(totalMs),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "上下文 ${formatCompactCountK(ctx)} · 输出 ${formatCompactCountK(out)} · 缓存 ${
                    cacheRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—"
                } · 模型 ${formatDurationMsShort(modelMs)} · 工具 ${formatDurationMsShort(toolMs)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DurationLegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DurationBreakdownBar(
    ttftMs: Long,
    modelMs: Long,
    toolMs: Long,
    totalMs: Long,
    compact: Boolean = false,
) {
    val safeTtft = ttftMs.coerceIn(0L, modelMs.coerceAtLeast(0L))
    val safeGen = (modelMs - safeTtft).coerceAtLeast(0L)
    val safeTool = toolMs.coerceAtLeast(0L)
    val denom = (safeTtft + safeGen + safeTool).coerceAtLeast(1L).toFloat()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(if (compact) 4.dp else 6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (safeTtft > 0L) {
                Box(
                    modifier = Modifier
                        .weight((safeTtft / denom).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(Color(0xFF93C5FD)),
                )
            }
            if (safeGen > 0L) {
                Box(
                    modifier = Modifier
                        .weight((safeGen / denom).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(Color(0xFF3B82F6)),
                )
            }
            if (safeTool > 0L) {
                Box(
                    modifier = Modifier
                        .weight((safeTool / denom).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(Color(0xFFF59E0B)),
                )
            }
        }
        Text(
            text = formatDurationMsShort(totalMs),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (compact) FontWeight.Normal else FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 48.dp),
        )
    }
}

@Composable
private fun LedgerMiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LedgerFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            0.75.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

private fun formatCompactCountK(value: Long): String {
    val absVal = kotlin.math.abs(value)
    return when {
        absVal >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
        absVal >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> value.toString()
    }
}

private fun formatDurationMsShort(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    return when {
        safe >= 60_000L -> String.format(Locale.US, "%.1f min", safe / 60_000.0)
        safe >= 1_000L -> String.format(Locale.US, "%.2f s", safe / 1_000.0)
        else -> "$safe ms"
    }
}
