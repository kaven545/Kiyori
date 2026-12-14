package com.kiyori.feature.chat.components

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Memory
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
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.GenerationSpeed
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.config.SystemToolPrompts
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
import kotlinx.coroutines.withContext

internal enum class BreakdownKind {
    MODULE,
    TOOL,
}

private enum class BreakdownFilterTab(val label: String) {
    ALL("全部"),
    MODULES("按模块"),
    TOOLS("按工具"),
}

internal data class TokenBreakdownEntry(
    val id: String,
    val label: String,
    val tokens: Long,
    val kind: BreakdownKind,
    val callCount: Int = 0,
    val tone: KiyoriSemanticTone,
)

internal data class ConversationTokenBreakdown(
    val entries: List<TokenBreakdownEntry>,
    val moduleEntries: List<TokenBreakdownEntry>,
    val toolEntries: List<TokenBreakdownEntry>,
    val totalEstimatedTokens: Long,
    val messageCount: Int,
    val totalToolCalls: Int,
)

private val THINK_TAG_REGEX = Regex("<think\\b[^>]*>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
private val TOOL_CALL_REGEX = Regex(
    "<tool\\b[^>]*\\bname\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>[\\s\\S]*?</tool>",
    RegexOption.IGNORE_CASE,
)
private val TOOL_RESULT_REGEX = Regex(
    "<tool_result\\b[^>]*\\bname\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>[\\s\\S]*?</tool_result>",
    RegexOption.IGNORE_CASE,
)
private val TOOL_TONE_PALETTE = listOf(
    KiyoriSemanticTone.BLUE,
    KiyoriSemanticTone.CYAN,
    KiyoriSemanticTone.PURPLE,
    KiyoriSemanticTone.ORANGE,
    KiyoriSemanticTone.GREEN,
    KiyoriSemanticTone.PINK,
)

internal fun computeConversationTokenBreakdown(
    messages: List<ChatMessage>,
    toolDefinitionsTokens: Long,
    userProfileTokens: Long,
    planAndProjectTokens: Long,
): ConversationTokenBreakdown {
    var userTokens = 0L
    var aiReplyTokens = 0L
    var thinkingTokens = 0L
    var totalToolPayloadTokens = 0L
    var totalToolCalls = 0
    val perToolTokens = linkedMapOf<String, Long>()
    val perToolCalls = linkedMapOf<String, Int>()

    messages.forEach { msg ->
        val raw = msg.content
        if (raw.isBlank()) return@forEach
        when (msg.sender) {
            "user" -> {
                userTokens += ChatUtils.estimateTokenCount(raw).toLong()
            }
            "think" -> {
                thinkingTokens += ChatUtils.estimateTokenCount(raw).toLong()
            }
            "ai" -> {
                var remaining = raw
                THINK_TAG_REGEX.findAll(remaining).forEach { m ->
                    thinkingTokens += ChatUtils.estimateTokenCount(m.value).toLong()
                }
                remaining = THINK_TAG_REGEX.replace(remaining, "")

                TOOL_CALL_REGEX.findAll(remaining).forEach { m ->
                    val toolName = m.groupValues[1].trim().ifBlank { "tool" }
                    val tok = ChatUtils.estimateTokenCount(m.value).toLong()
                    totalToolPayloadTokens += tok
                    totalToolCalls++
                    perToolTokens[toolName] = (perToolTokens[toolName] ?: 0L) + tok
                    perToolCalls[toolName] = (perToolCalls[toolName] ?: 0) + 1
                }
                remaining = TOOL_CALL_REGEX.replace(remaining, "")

                TOOL_RESULT_REGEX.findAll(remaining).forEach { m ->
                    val toolName = m.groupValues[1].trim().ifBlank { "tool" }
                    val tok = ChatUtils.estimateTokenCount(m.value).toLong()
                    totalToolPayloadTokens += tok
                    perToolTokens[toolName] = (perToolTokens[toolName] ?: 0L) + tok
                }
                remaining = TOOL_RESULT_REGEX.replace(remaining, "")

                val cleanReply = remaining.trim()
                if (cleanReply.isNotEmpty()) {
                    aiReplyTokens += ChatUtils.estimateTokenCount(cleanReply).toLong()
                }
            }
            else -> {
                // 系统或工具返回消息
                var matchedTool = false
                TOOL_RESULT_REGEX.findAll(raw).forEach { m ->
                    matchedTool = true
                    val toolName = m.groupValues[1].trim().ifBlank { "tool" }
                    val tok = ChatUtils.estimateTokenCount(m.value).toLong()
                    totalToolPayloadTokens += tok
                    perToolTokens[toolName] = (perToolTokens[toolName] ?: 0L) + tok
                }
                if (!matchedTool) {
                    aiReplyTokens += ChatUtils.estimateTokenCount(raw).toLong()
                }
            }
        }
    }

    val modules = buildList {
        if (aiReplyTokens > 0L) add(TokenBreakdownEntry("mod_ai", "AI 文本回复", aiReplyTokens, BreakdownKind.MODULE, tone = KiyoriSemanticTone.BLUE))
        if (userTokens > 0L) add(TokenBreakdownEntry("mod_user", "用户消息输入", userTokens, BreakdownKind.MODULE, tone = KiyoriSemanticTone.GREEN))
        if (thinkingTokens > 0L) add(TokenBreakdownEntry("mod_think", "深度思考推理", thinkingTokens, BreakdownKind.MODULE, tone = KiyoriSemanticTone.PURPLE))
        if (totalToolPayloadTokens > 0L) add(TokenBreakdownEntry("mod_tool_io", "工具调用与返回", totalToolPayloadTokens, BreakdownKind.MODULE, callCount = totalToolCalls, tone = KiyoriSemanticTone.ORANGE))
        if (toolDefinitionsTokens > 0L) add(TokenBreakdownEntry("mod_tool_def", "工具定义提示词", toolDefinitionsTokens, BreakdownKind.MODULE, tone = KiyoriSemanticTone.CYAN))
        if (userProfileTokens > 0L) add(TokenBreakdownEntry("mod_profile", "记忆与用户画像", userProfileTokens, BreakdownKind.MODULE, tone = KiyoriSemanticTone.PINK))
        if (planAndProjectTokens > 0L) add(TokenBreakdownEntry("mod_plan", "项目与目标计划", planAndProjectTokens, BreakdownKind.MODULE, tone = KiyoriSemanticTone.GREEN))
    }.sortedByDescending { it.tokens }

    val tools = perToolTokens.entries
        .filter { it.value > 0L }
        .sortedByDescending { it.value }
        .mapIndexed { idx, (name, tok) ->
            TokenBreakdownEntry(
                id = "tool_$name",
                label = name,
                tokens = tok,
                kind = BreakdownKind.TOOL,
                callCount = perToolCalls[name] ?: 1,
                tone = TOOL_TONE_PALETTE[idx % TOOL_TONE_PALETTE.size],
            )
        }

    // 合并排行：模块项（去掉重复汇总的 mod_tool_io，用各具体工具替代，避免重复加总超过 100%）
    val combined = buildList {
        modules.filter { it.id != "mod_tool_io" || tools.isEmpty() }.forEach(::add)
        tools.forEach(::add)
    }.sortedByDescending { it.tokens }

    val total = combined.sumOf { it.tokens }
    val convMsgCount = messages.count { it.sender == "user" || it.sender == "ai" }
    return ConversationTokenBreakdown(
        entries = combined,
        moduleEntries = modules,
        toolEntries = tools,
        totalEstimatedTokens = total,
        messageCount = convMsgCount,
        totalToolCalls = totalToolCalls,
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
        val toolDefinitionsTokens = if (enableTools) {
            runCatching {
                val manageable = SystemToolPrompts.getManageableToolPrompts(useEnglish, toolOrder)
                manageable
                    .filter { toolVisibility[it.name] ?: true }
                    .sumOf { ChatUtils.estimateTokenCount("${it.name}: ${it.description}").toLong() }
            }.getOrDefault(0L)
        } else 0L

        val disableProfile = runCatching { apiPrefs.disableUserPreferenceDescriptionFlow.first() }.getOrDefault(false)
        val userProfileTokens = if (!disableProfile) {
            runCatching {
                val md = UserProfileDocumentRepository.getInstance(appCtx).load()
                if (md.isBlank()) 0L else ChatUtils.estimateTokenCount(md).toLong()
            }.getOrDefault(0L)
        } else 0L

        val planAndProjectTokens = runCatching {
            val planCtx = ConversationWorkspaceRepository(AppDatabase.getDatabase(appCtx))
                .buildPromptContext(chatId, useEnglish)
            if (planCtx.isBlank()) 0L else ChatUtils.estimateTokenCount(planCtx).toLong()
        }.getOrDefault(0L)

        computeConversationTokenBreakdown(
            messages = messages,
            toolDefinitionsTokens = toolDefinitionsTokens,
            userProfileTokens = userProfileTokens,
            planAndProjectTokens = planAndProjectTokens,
        )
    }

@Composable
internal fun ChatStatisticsButton(
    chatId: String?,
    currentTokens: Long,
    maxTokens: Long,
    usage: ProviderUsageAggregate,
    speedFlow: StateFlow<GenerationSpeed?>,
) {
    // 会话变化时关闭旧面板，避免把前一个会话的可见状态带到新会话。
    var expanded by rememberSaveable(chatId) { mutableStateOf(false) }
    val ratio = ChatStatisticsFormatter.contextUsageRatio(currentTokens, maxTokens)
    val compactPercentage = ChatStatisticsFormatter.formatContextUsageCompact(currentTokens, maxTokens)
    val description = stringResource(
        R.string.chat_stats_open,
        ChatStatisticsFormatter.formatContextUsage(currentTokens, maxTokens)
            ?: stringResource(R.string.chat_stats_unavailable)
    )
    val reducedMotion = rememberKiyoriReducedMotion()
    val progress by animateFloatAsState(
        targetValue = (ratio ?: 0.0).toFloat().coerceIn(0f, 1f),
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "ChatContextUsage",
    )
    val tone = contextUsageColor(ratio)
    IconButton(
        onClick = { expanded = true },
        // 统计入口与顶栏其他控件保持紧凑高度，避免默认 48dp 槽位撑高整行。
        modifier = Modifier.requiredSize(KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp).semantics {
            contentDescription = description
        },
    ) {
        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxSize(),
                color = tone,
                strokeWidth = 2.5.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            if (compactPercentage != null) {
                Text(
                    text = compactPercentage,
                    color = tone,
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    textAlign = TextAlign.Center,
                )
            } else {
                Icon(
                    Icons.Outlined.BarChart,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = tone,
                )
            }
        }
    }
    if (expanded) {
        // 速度每个流分片都可能更新；仅打开面板时订阅，避免持续重组整个聊天栏。
        val speed by speedFlow.collectAsState()
        ChatStatisticsSheet(
            chatId = chatId,
            currentTokens = currentTokens,
            maxTokens = maxTokens,
            cumulativeUsage = usage,
            speed = speed,
            onDismiss = { expanded = false },
        )
    }
}

@Composable
private fun contextUsageColor(ratio: Double?): Color = when {
    ratio == null -> MaterialTheme.colorScheme.onSurfaceVariant
    ratio > 0.90 -> KiyoriSemanticTone.RED.resolveColors().icon
    ratio > 0.75 -> KiyoriSemanticTone.ORANGE.resolveColors().icon
    else -> KiyoriSemanticTone.BLUE.resolveColors().icon
}

@Composable
private fun ChatStatisticsSheet(
    chatId: String?,
    currentTokens: Long,
    maxTokens: Long,
    cumulativeUsage: ProviderUsageAggregate,
    speed: GenerationSpeed?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val numberFormat = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val unavailable = stringResource(R.string.chat_stats_unavailable)
    val title = stringResource(R.string.chat_stats_title)
    var recent by rememberSaveable { mutableStateOf(false) }
    var breakdownTab by rememberSaveable { mutableStateOf(BreakdownFilterTab.ALL) }
    var breakdown by remember(chatId) { mutableStateOf<ConversationTokenBreakdown?>(null) }
    var breakdownLoading by remember(chatId) { mutableStateOf(true) }

    LaunchedEffect(chatId, cumulativeUsage.requestCount, currentTokens) {
        breakdownLoading = true
        breakdown = loadConversationBreakdown(context, chatId)
        breakdownLoading = false
    }

    val usage = if (recent) speed?.providerUsage ?: ProviderUsageAggregate() else cumulativeUsage
    val scopeLabel = stringResource(if (recent) R.string.chat_stats_recent else R.string.chat_stats_cumulative)
    val ratio = ChatStatisticsFormatter.contextUsageRatio(currentTokens, maxTokens)
    val percentage = ChatStatisticsFormatter.formatContextUsage(currentTokens, maxTokens) ?: unavailable
    val contextLabel = stringResource(R.string.chat_stats_context_occupancy)
    val contextCount = stringResource(
        R.string.chat_stats_context_counts,
        numberFormat.format(currentTokens),
        if (maxTokens > 0) numberFormat.format(maxTokens) else unavailable,
    )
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
    fun tokens(value: Long, reported: Boolean) = if (reported) numberFormat.format(value) else unavailable
    fun reportedTokens(value: Long?) = value?.let(numberFormat::format) ?: unavailable
    val hasUsage = usage.providerUsageRequestCount > 0
    val hasCache = usage.providerCacheMetricRequestCount > 0

    val usageRows = listOf(
        stringResource(R.string.chat_stats_input_label) to if (recent) reportedTokens(speed?.inputTokens) else tokens(usage.providerTotalInputTokens, hasUsage),
        stringResource(R.string.chat_stats_output_label) to if (recent) reportedTokens(speed?.outputTokens) else tokens(usage.providerOutputTokens, hasUsage),
        stringResource(R.string.chat_stats_total_label) to tokens(usage.providerTotalTokens, hasUsage),
        stringResource(R.string.chat_stats_reasoning_label) to if (recent) reportedTokens(speed?.reasoningTokens)
        else tokens(usage.providerReasoningTokens, usage.providerReasoningMetricRequestCount > 0 || usage.providerReasoningTokens > 0),
    )
    val cacheRows = listOf(
        stringResource(R.string.chat_stats_cache_read_label) to tokens(usage.providerCacheReadTokens, hasCache),
        stringResource(R.string.chat_stats_cache_write_label) to if (recent) reportedTokens(speed?.cacheWriteTokens)
        else tokens(usage.providerCacheWriteTokens, usage.providerCacheWriteMetricRequestCount > 0 || usage.providerCacheWriteTokens > 0),
        stringResource(R.string.chat_stats_uncached_label) to tokens(usage.providerUncachedInputTokens, hasUsage),
        stringResource(R.string.chat_stats_cache_denominator) to tokens(usage.providerCacheMetricPromptTokens, hasCache),
    )
    val coverageRows = listOf(
        stringResource(R.string.chat_stats_requests_label) to numberFormat.format(usage.requestCount),
        stringResource(R.string.chat_stats_usage_coverage_label) to ChatStatisticsFormatter.formatCoverage(
            usage.providerUsageRequestCount, usage.requestCount,
        ),
        stringResource(R.string.chat_stats_cache_coverage_label) to ChatStatisticsFormatter.formatCoverage(
            usage.providerCacheMetricRequestCount, usage.providerUsageRequestCount,
        ),
    )

    val latencyLabel = stringResource(R.string.chat_stats_first_output)
    val durationLabel = stringResource(R.string.chat_stats_request_duration)
    val latency = ChatStatisticsFormatter.formatDuration(speed?.firstOutputLatencyMs) ?: unavailable
    val duration = ChatStatisticsFormatter.formatDuration(speed?.requestDurationMs) ?: unavailable
    val cacheHitDisplay = ChatStatisticsFormatter.formatCacheHitRate(usage.cacheHitRate) ?: unavailable

    val activeBreakdownItems = remember(breakdown, breakdownTab) {
        val data = breakdown ?: return@remember emptyList()
        when (breakdownTab) {
            BreakdownFilterTab.ALL -> data.entries
            BreakdownFilterTab.MODULES -> data.moduleEntries
            BreakdownFilterTab.TOOLS -> data.toolEntries
        }
    }
    val activeBreakdownTotal = remember(activeBreakdownItems) {
        activeBreakdownItems.sumOf { it.tokens }.coerceAtLeast(1L)
    }

    val report = {
        buildString {
            appendLine(title)
            appendLine(scopeLabel)
            if (recent) speed?.providerModel?.let { appendLine(it) }
            appendLine("$contextLabel: $percentage ($contextCount)")
            appendLine("$speedLabel: $speedValue · $speedSource")
            appendLine("$latencyLabel: $latency · $durationLabel: $duration")
            appendLine("${context.getString(R.string.chat_stats_cache_rate_label)}: $cacheHitDisplay")
            (usageRows + cacheRows + coverageRows).forEach { (label, value) -> appendLine("$label: $value") }
            val bd = breakdown
            if (bd != null && bd.entries.isNotEmpty()) {
                appendLine("--- 模块与工具 Token 占比估算 ---")
                val sum = bd.totalEstimatedTokens.coerceAtLeast(1L)
                bd.entries.forEach { item ->
                    val pct = String.format(Locale.US, "%.1f%%", item.tokens * 100.0 / sum)
                    val calls = if (item.callCount > 0) " (×${item.callCount})" else ""
                    appendLine("${item.label}$calls: ${numberFormat.format(item.tokens)} ($pct)")
                }
            }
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

    // 统一使用全局浏览器同款初始高度（0.64f）+ 右侧快速滚动拉链
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { paneTitle = title },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = title,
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
        ) {
            // 顶部紧凑切换栏：累计 / 最近一次 + 模型标识
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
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
                    recent && !speed?.providerModel.isNullOrBlank() -> speed?.providerModel.orEmpty()
                    else -> "${numberFormat.format(usage.requestCount)} req"
                }
                Text(
                    text = subtitleBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 1. 2x2 核心 KPI 仪表网格
                    item(key = "kpi_grid") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StatsKpiTile(
                                    icon = Icons.Outlined.Memory,
                                    label = contextLabel,
                                    value = percentage,
                                    subtext = contextCount,
                                    accentColor = contextUsageColor(ratio),
                                    progress = (ratio ?: 0.0).toFloat().coerceIn(0f, 1f),
                                    modifier = Modifier.weight(1f),
                                )
                                StatsKpiTile(
                                    icon = Icons.Outlined.DataUsage,
                                    label = stringResource(R.string.chat_stats_total_label),
                                    value = tokens(usage.providerTotalTokens, hasUsage),
                                    subtext = "入 ${tokens(usage.providerTotalInputTokens, hasUsage)} · 出 ${tokens(usage.providerOutputTokens, hasUsage)}",
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StatsKpiTile(
                                    icon = Icons.Outlined.Cached,
                                    label = stringResource(R.string.chat_stats_cache_rate_label),
                                    value = cacheHitDisplay,
                                    subtext = "读取 ${tokens(usage.providerCacheReadTokens, hasCache)}",
                                    accentColor = KiyoriSemanticTone.GREEN.resolveColors().icon,
                                    progress = (usage.cacheHitRate ?: 0.0).toFloat().coerceIn(0f, 1f),
                                    modifier = Modifier.weight(1f),
                                )
                                StatsKpiTile(
                                    icon = Icons.Outlined.Bolt,
                                    label = speedLabel,
                                    value = speedValue,
                                    subtext = "首字 $latency · 耗时 $duration",
                                    accentColor = KiyoriSemanticTone.PURPLE.resolveColors().icon,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (ratio != null && ratio >= 0.9) {
                                Surface(
                                    shape = KiyoriUiShapes.control,
                                    color = contextUsageColor(ratio).copy(alpha = 0.12f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (ratio >= 1) R.string.chat_stats_context_over_limit
                                            else R.string.chat_stats_context_near_limit
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = contextUsageColor(ratio),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 2. 各模块与工具 Token 消耗占比（由高到低横向彩色占比条）
                    item(key = "token_breakdown") {
                        StatisticsSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "模块与工具 Token 占比",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    val bd = breakdown
                                    val metaSummary = if (bd != null) {
                                        "估算总计 ${numberFormat.format(bd.totalEstimatedTokens)} tok · ${bd.messageCount} 消息 · ${bd.totalToolCalls} 次工具调用"
                                    } else {
                                        "正在分析当前对话构成…"
                                    }
                                    Text(
                                        text = metaSummary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // 全部 / 按模块 / 按工具 紧凑切换条
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BreakdownFilterTab.entries.forEach { tab ->
                                    val selectedTab = breakdownTab == tab
                                    val count = when (tab) {
                                        BreakdownFilterTab.ALL -> breakdown?.entries?.size ?: 0
                                        BreakdownFilterTab.MODULES -> breakdown?.moduleEntries?.size ?: 0
                                        BreakdownFilterTab.TOOLS -> breakdown?.toolEntries?.size ?: 0
                                    }
                                    Surface(
                                        onClick = { breakdownTab = tab },
                                        shape = CircleShape,
                                        color = if (selectedTab) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = if (selectedTab) BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
                                    ) {
                                        Text(
                                            text = if (count > 0) "${tab.label} ($count)" else tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selectedTab) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selectedTab) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }

                            if (breakdownLoading) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else if (activeBreakdownItems.isEmpty()) {
                                Text(
                                    text = if (breakdownTab == BreakdownFilterTab.TOOLS) {
                                        "当前对话暂无工具调用 Token 记录"
                                    } else {
                                        "暂无可拆解的对话 Token 记录"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    activeBreakdownItems.forEach { entry ->
                                        TokenBreakdownBarRow(
                                            entry = entry,
                                            fraction = (entry.tokens.toFloat() / activeBreakdownTotal.toFloat()).coerceIn(0f, 1f),
                                            formattedTokens = numberFormat.format(entry.tokens),
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "口径说明：模块与单工具拆解基于本对话真实消息、工具载荷与提示词快照本地估算；账单总计以模型服务商实报为准。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    }

                    // 3. Provider 实报 Token 明细 + 缓存明细
                    item(key = "provider_usage") {
                        StatisticsSectionCard {
                            Text(
                                text = stringResource(R.string.chat_stats_usage_section),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            usageRows.forEachIndexed { index, (label, value) ->
                                StatisticsCompactRow(label, value, highlighted = index == 2)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            Text(
                                text = stringResource(R.string.chat_stats_cache_section),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            cacheRows.forEach { (label, value) ->
                                StatisticsCompactRow(label, value)
                            }
                        }
                    }

                    // 4. 请求覆盖率与采样质量
                    item(key = "coverage") {
                        StatisticsSectionCard {
                            Text(
                                text = stringResource(R.string.chat_stats_coverage_section),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            coverageRows.forEach { (label, value) ->
                                StatisticsCompactRow(label, value)
                            }
                            if (usage.providerUsageRequestCount < usage.requestCount) {
                                Text(
                                    text = stringResource(R.string.chat_stats_partial_usage),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = KiyoriSemanticTone.ORANGE.resolveColors().icon,
                                )
                            }
                            Text(
                                text = speedSource,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
private fun TokenBreakdownBarRow(
    entry: TokenBreakdownEntry,
    fraction: Float,
    formattedTokens: String,
) {
    val toneColors = entry.tone.resolveColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0.015f, 1f),
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "TokenBreakdownBar_${entry.id}",
    )
    val percentText = remember(fraction) {
        val pct = fraction * 100f
        if (pct < 0.1f && pct > 0f) "<0.1%" else String.format(Locale.US, "%.1f%%", pct)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(toneColors.icon)
            )
            Text(
                text = entry.label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = if (entry.kind == BreakdownKind.TOOL) FontFamily.Monospace else FontFamily.Default,
                ),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (entry.kind == BreakdownKind.TOOL && entry.callCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = toneColors.container,
                ) {
                    Text(
                        text = "×${entry.callCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = toneColors.icon,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 0.5.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = formattedTokens,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = percentText,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = toneColors.icon,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 42.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(toneColors.icon)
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
