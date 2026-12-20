package com.kiyori.feature.chat.components.part

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.rounded.FirstPage
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.platform.util.stream.Stream
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchContract
import com.kiyori.ui.common.markdown.LocalXmlRenderHostContext
import com.kiyori.ui.common.markdown.MarkdownGroupedItem
import com.kiyori.ui.common.markdown.MarkdownNodeGrouper
import com.kiyori.ui.common.markdown.XmlContentRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

class ThinkToolsXmlNodeGrouper(
    private val showThinkingProcess: Boolean,
    private val forceExpandGroups: Boolean = false,
    private val toolCollapseMode: ToolCollapseMode = ToolCollapseMode.ALL
) : MarkdownNodeGrouper {

    // 按不可变节点身份复用协议头。等长修订可复用 stableId，不能只比较 ID 或长度。
    private data class Header(val node: MarkdownNodeStable, val tag: String?, val name: String?)
    private val headers = ArrayList<Header?>()

    private fun header(index: Int, node: MarkdownNodeStable): Header {
        headers[index]?.let { if (it.node === node) return it }
        val tag = extractXmlTagName(node.content)
        val name = if (tag == "tool" || tag == "tool_result") extractToolName(node.content) else null
        return Header(node, tag, name).also { headers[index] = it }
    }

    override fun group(nodes: List<MarkdownNodeStable>, rendererId: String): List<MarkdownGroupedItem> {
        if (headers.size > nodes.size) headers.subList(nodes.size, headers.size).clear()
        while (headers.size < nodes.size) headers.add(null)
        for (index in nodes.indices) {
            if (headers[index]?.node !== nodes[index]) headers[index] = null
        }
        val out = ArrayList<MarkdownGroupedItem>(nodes.size)
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]

            if (node.type != MarkdownProcessorType.XML_BLOCK) {
                out.add(MarkdownGroupedItem.Single(i))
                i++
                continue
            }

            val tag = header(i, node).tag

            if (showThinkingProcess && (tag == "think" || tag == "thinking")) {
                var j = i + 1
                var toolCount = 0
                var xmlToolRelatedCount = 0
                val toolNames = mutableListOf<String?>()
                while (j < nodes.size) {
                    val next = nodes[j]
                    // 允许 think 与 tool/tool_result 之间出现纯空白文本（通常是换行）
                    if (next.type == MarkdownProcessorType.PLAIN_TEXT && next.content.isBlank()) {
                        j++
                        continue
                    }
                    if (next.type != MarkdownProcessorType.XML_BLOCK) break

                    val nextTag = header(j, next).tag
                    if (isIgnorableXmlTagForToolGrouping(nextTag)) {
                        j++
                        continue
                    }
                    val isThinkAgain = nextTag == "think" || nextTag == "thinking"
                    val isToolRelated = nextTag == "tool" || nextTag == "tool_result"
                    if (!isThinkAgain && !isToolRelated) break

                    if (isToolRelated) {
                        val toolName = header(j, next).name
                        if (!shouldGroupToolByName(toolName, toolCollapseMode)) break
                        toolNames += toolName
                        if (nextTag == "tool") toolCount++
                        xmlToolRelatedCount++
                    }

                    j++
                }

                if (
                    shouldCollapseToolSequence(
                        toolCollapseMode = toolCollapseMode,
                        toolCount = toolCount,
                        xmlToolRelatedCount = xmlToolRelatedCount,
                        toolNames = toolNames,
                    )
                ) {
                    out.add(
                        MarkdownGroupedItem.Group(
                            startIndex = i,
                            endIndexInclusive = j - 1,
                            stableKey = "think-tools-$i"
                        )
                    )
                    i = j
                    continue
                }

                // 后缀的工具数只会减少。整段不满足折叠条件时，无需从每个 think 重扫。
                while (i < j) out.add(MarkdownGroupedItem.Single(i++))
                continue
            }

            if (tag == "tool" || tag == "tool_result") {
                val firstToolName = header(i, node).name
                if (!shouldGroupToolByName(firstToolName, toolCollapseMode)) {
                    out.add(MarkdownGroupedItem.Single(i))
                    i++
                    continue
                }

                var j = i + 1
                var toolCount = if (tag == "tool") 1 else 0
                var xmlToolRelatedCount = 1
                val toolNames = mutableListOf(firstToolName)

                while (j < nodes.size) {
                    val next = nodes[j]
                    if (next.type == MarkdownProcessorType.PLAIN_TEXT && next.content.isBlank()) {
                        j++
                        continue
                    }
                    if (next.type != MarkdownProcessorType.XML_BLOCK) break

                    val nextTag = header(j, next).tag
                    if (isIgnorableXmlTagForToolGrouping(nextTag)) {
                        j++
                        continue
                    }
                    val isToolRelated = nextTag == "tool" || nextTag == "tool_result"
                    if (!isToolRelated) break

                    val toolName = header(j, next).name
                    if (!shouldGroupToolByName(toolName, toolCollapseMode)) break

                    toolNames += toolName
                    xmlToolRelatedCount++
                    if (nextTag == "tool") toolCount++
                    j++
                }

                if (
                    shouldCollapseToolSequence(
                        toolCollapseMode = toolCollapseMode,
                        toolCount = toolCount,
                        xmlToolRelatedCount = xmlToolRelatedCount,
                        toolNames = toolNames,
                    )
                ) {
                    out.add(
                        MarkdownGroupedItem.Group(
                            startIndex = i,
                            endIndexInclusive = j - 1,
                            stableKey = "tools-only-$i"
                        )
                    )
                    i = j
                } else {
                    while (i < j) out.add(MarkdownGroupedItem.Single(i++))
                }
                continue
            }

            out.add(MarkdownGroupedItem.Single(i))
            i++
        }

        return out
    }

    @Composable
    override fun RenderGroup(
        group: MarkdownGroupedItem.Group,
        nodes: List<MarkdownNodeStable>,
        rendererId: String,
        isVisible: Boolean,
        isLastNode: Boolean,
        modifier: Modifier,
        textColor: Color,
        onLinkClick: ((String) -> Unit)?,
        xmlRenderer: XmlContentRenderer,
        xmlStreamResolver: (Int) -> Stream<String>?,
        fillMaxWidth: Boolean,
        fontSize: TextUnit
    ) {
        val reducedMotion = rememberKiyoriReducedMotion()
        val groupIdentity = "${group.stableKey}-${nodes.getOrNull(group.startIndex)?.stableId ?: group.startIndex}"
        val fade = if (forceExpandGroups) {
            null
        } else {
            animateFloatAsState(
                targetValue = if (isVisible) 1f else 0f,
                animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                label = "fadeIn-think-tools-$rendererId-$groupIdentity"
            )
        }
        val sliceEndExclusive = (group.endIndexInclusive + 1).coerceAtMost(nodes.size)
        val slice = if (group.startIndex in 0 until sliceEndExclusive) {
            nodes.subList(group.startIndex, sliceEndExclusive)
        } else {
            emptyList()
        }

        val liveIndex = (sliceEndExclusive - 1 downTo group.startIndex).firstOrNull { xmlStreamResolver(it) != null }
        val hasLiveXmlStream = liveIndex != null
        val hostContext = LocalXmlRenderHostContext.current
        val expansionStoreKey =
            "${hostContext?.chatId.orEmpty()}:${hostContext?.messageId ?: rendererId}:${hostContext?.messageRevision ?: 0}:${group.stableKey}"
        val tracePersistenceKey = if (forceExpandGroups) "$rendererId:$groupIdentity" else expansionStoreKey
        val index = remember(tracePersistenceKey, group.startIndex) {
            ToolCallPairingResolver.TraceIndex(group.startIndex)
        }
        val sliceFingerprint = remember(
            slice.size,
            liveIndex,
            slice.firstOrNull()?.stableId,
            slice.lastOrNull()?.stableId,
            slice.lastOrNull()?.content?.length,
            group.startIndex,
        ) {
            Triple(
                slice.size,
                liveIndex,
                ((slice.firstOrNull()?.stableId ?: 0L) * 31L) xor
                    ((slice.lastOrNull()?.stableId ?: 0L) * 17L) xor
                    (slice.lastOrNull()?.content?.length?.toLong() ?: 0L),
            )
        }
        val traceEntries: List<ExecutionTraceEntry>? = if (forceExpandGroups) {
            // The share-image renderer asks for all steps in a single composition.
            remember(sliceFingerprint, index) { index.resolve(slice, liveIndex) }
        } else {
            // 小规模轨迹首帧同步求解消除闪烁；大规模轨迹通过 snapshotFlow + conflate 在 Default 线程
            // 增量推进并跨流转静态保留已解结果，避免每 200ms 重启 produceState 卡死在“加载中...”。
            val initialEntries = remember(tracePersistenceKey) {
                if (slice.size <= 16) index.resolve(slice, liveIndex) else null
            }
            var resolvedEntries by remember(tracePersistenceKey) {
                mutableStateOf(initialEntries)
            }
            val latestSlice = rememberUpdatedState(slice)
            val latestLiveIndex = rememberUpdatedState(liveIndex)
            val latestFingerprint = rememberUpdatedState(sliceFingerprint)
            LaunchedEffect(tracePersistenceKey, index) {
                snapshotFlow { latestFingerprint.value }
                    .conflate()
                    .collect {
                        val currentSlice = latestSlice.value
                        val currentLiveIndex = latestLiveIndex.value
                        val nextEntries = withContext(Dispatchers.Default) {
                            index.resolve(currentSlice, currentLiveIndex) {
                                coroutineContext.ensureActive()
                            }
                        }
                        resolvedEntries = nextEntries
                    }
            }
            resolvedEntries
        }
        if (traceEntries == null) {
            Text(
                text = stringResource(R.string.loading),
                modifier = modifier.padding(vertical = 12.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }
        val traceSummary = remember(traceEntries) { ToolCallPairingResolver.summarize(traceEntries) }

        fun isConformingTailNode(node: MarkdownNodeStable): Boolean {
            return when (node.type) {
                MarkdownProcessorType.PLAIN_TEXT -> node.content.isBlank()
                MarkdownProcessorType.XML_BLOCK -> {
                    val tag = extractXmlTagName(node.content)
                    when (tag) {
                        "think", "thinking" -> true
                        "meta" -> true
                        "tool", "tool_result" -> {
                            val toolName = extractToolName(node.content)
                            if (toolName == null && !isXmlFullyClosed(node.content)) {
                                true
                            } else {
                                shouldGroupToolByName(toolName, toolCollapseMode)
                            }
                        }
                        null -> !isXmlFullyClosed(node.content)
                        else -> false
                    }
                }
                else -> false
            }
        }

        val tailStartIndex = (group.endIndexInclusive + 1).coerceAtMost(nodes.size)
        val hasNonConformingAfterGroup =
            if (!hasLiveXmlStream || tailStartIndex >= nodes.size) {
                false
            } else {
                nodes.subList(tailStartIndex, nodes.size).any { !isConformingTailNode(it) }
            }
        // 仅在该组仍处于流式阶段时自动展开；
        // 流结束（包括用户取消后落为静态消息）默认自动收起。
        val shouldAutoExpand = hasLiveXmlStream && !hasNonConformingAfterGroup

        val savedOverride = remember(expansionStoreKey, forceExpandGroups) {
            if (forceExpandGroups) null else TraceGroupExpansionStore.get(expansionStoreKey)
        }
        var userOverride by remember(expansionStoreKey, forceExpandGroups) {
            mutableStateOf(savedOverride)
        }
        var expanded by remember(expansionStoreKey, forceExpandGroups) {
            mutableStateOf(forceExpandGroups || userOverride ?: shouldAutoExpand)
        }
        var endAnchor by remember(expansionStoreKey, forceExpandGroups) { mutableStateOf<Int?>(null) }
        var showFailedOnly by remember(expansionStoreKey, forceExpandGroups) { mutableStateOf(false) }
        val totalFailures = traceSummary.failedCount + traceSummary.checkFailures
        val effectiveFailedOnly = showFailedOnly && totalFailures > 0 && !forceExpandGroups
        val displayedEntries = remember(traceEntries, effectiveFailedOnly) {
            if (!effectiveFailedOnly) {
                traceEntries
            } else {
                traceEntries.filter { entry ->
                    entry is ExecutionTraceEntry.PairedToolStep &&
                        (entry.status == ToolStepStatus.FAILED || entry.assessment?.failed == true)
                }
            }
        }
        val window = traceWindow(displayedEntries.size, endAnchor, forceExpandGroups)

        LaunchedEffect(forceExpandGroups, shouldAutoExpand, userOverride) {
            when {
                forceExpandGroups -> expanded = true
                userOverride != null -> expanded = userOverride == true
                else -> expanded = shouldAutoExpand
            }
        }

        Column(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(start = 0.dp, top = 2.dp, end = 0.dp, bottom = 6.dp)
                    .graphicsLayer { alpha = fade?.value ?: 1f }
        ) {
            val rotation = if (forceExpandGroups) {
                null
            } else {
                animateFloatAsState(
                    targetValue = if (expanded) 90f else 0f,
                    animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                    label = "arrowRotation-think-tools-$rendererId"
                )
            }

            // L0 轨迹总览胶囊（准确统计调用数与独立结果数，消除 0 次调用误报，修复 B03）
            ExecutionTraceSummaryPill(
                summary = traceSummary,
                isLiveStreaming = hasLiveXmlStream,
                expanded = expanded,
                rotationDegrees = { rotation?.value ?: if (expanded) 90f else 0f },
                onClick = {
                    val newExpanded = !expanded
                    expanded = newExpanded
                    userOverride = newExpanded
                    if (!forceExpandGroups) {
                        TraceGroupExpansionStore.put(expansionStoreKey, newExpanded)
                    }
                },
            )

            AnimatedVisibility(
                visible = expanded,
                enter =
                    expandVertically(
                        animationSpec = KiyoriMotion.spatialSpringSpec(forceExpandGroups || reducedMotion)
                    ) + fadeIn(animationSpec = KiyoriMotion.standardEffectsSpec(forceExpandGroups || reducedMotion)),
                exit =
                    shrinkVertically(
                        animationSpec = KiyoriMotion.spatialSpringSpec(forceExpandGroups || reducedMotion)
                    ) + fadeOut(animationSpec = KiyoriMotion.standardEffectsSpec(forceExpandGroups || reducedMotion)),
            ) {
                // 使用 Box + matchParentSize() 绘制左侧引导线，严禁改用 Row(Modifier.height(IntrinsicSize.Min))：
                // 子节点中的 CanvasToolSummaryRow / StreamMarkdownRenderer 含 BoxWithConstraints 等 SubcomposeLayout，
                // 触发固有尺寸查询会在布局阶段直接抛出 IllegalStateException 导致崩溃。
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 6.dp)
                ) {
                    CanvasIndentedGuide(
                        modifier = Modifier.matchParentSize(),
                        lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        indentStart = 12,
                    )
                    Column(modifier = Modifier.fillMaxWidth().padding(start = 22.dp)) {
                        if (window.paginated || (totalFailures > 0 && traceEntries.size > 4 && !forceExpandGroups)) {
                            TracePageControls(
                                window = window,
                                failureCount = totalFailures,
                                showFailedOnly = effectiveFailedOnly,
                                onToggleFailedOnly = {
                                    showFailedOnly = !showFailedOnly
                                    endAnchor = null
                                },
                                move = { endAnchor = it },
                            )
                        }
                        displayedEntries.subList(window.start, window.end).forEach { entry ->
                            val innerKey = "trace-$rendererId-${group.stableKey}-${entry.stableKey}"
                            androidx.compose.runtime.key(innerKey) {
                                when (entry) {
                                    is ExecutionTraceEntry.ThinkingStep -> {
                                        xmlRenderer.RenderXmlContent(
                                            xmlContent = entry.rawXml,
                                            modifier = Modifier.fillMaxWidth(),
                                            textColor = textColor,
                                            xmlStream = xmlStreamResolver(entry.nodeIndex),
                                            renderInstanceKey = innerKey,
                                        )
                                    }

                                    is ExecutionTraceEntry.PairedToolStep -> {
                                        val specializedRenderer: (@Composable () -> Unit)? =
                                            if (entry.isSpecializedResult && !entry.rawResultXml.isNullOrBlank()) {
                                                {
                                                    xmlRenderer.RenderXmlContent(
                                                        xmlContent = entry.rawResultXml,
                                                        modifier = Modifier.fillMaxWidth(),
                                                        textColor = textColor,
                                                        xmlStream = entry.resultNodeIndex?.let(xmlStreamResolver),
                                                        renderInstanceKey = "$innerKey-special",
                                                    )
                                                }
                                            } else {
                                                null
                                            }
                                        PairedToolStepCard(
                                            step = entry,
                                            enableDialogs = !forceExpandGroups,
                                            textColor = textColor,
                                            renderSpecializedResult = specializedRenderer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal const val TRACE_PAGE_SIZE = 12

internal data class TraceWindow(val start: Int, val end: Int, val total: Int) {
    val paginated: Boolean get() = total > end - start
    val newerEnd: Int? get() = (end + TRACE_PAGE_SIZE).takeIf { it < total }
}

// Null follows the live tail. An explicit end keeps earlier steps still while new results arrive.
internal fun traceWindow(total: Int, endAnchor: Int?, showAll: Boolean = false): TraceWindow {
    require(total >= 0)
    if (showAll || total <= TRACE_PAGE_SIZE) return TraceWindow(0, total, total)
    val end = endAnchor?.takeIf { it in 1 until total } ?: total
    return TraceWindow((end - TRACE_PAGE_SIZE).coerceAtLeast(0), end, total)
}

@Composable
private fun TracePageControls(
    window: TraceWindow,
    failureCount: Int,
    showFailedOnly: Boolean,
    onToggleFailedOnly: () -> Unit,
    move: (Int?) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        shape = KiyoriUiShapes.control,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (window.total > 0) {
                    stringResource(R.string.trace_page_range, window.start + 1, window.end, window.total)
                } else {
                    "0 / 0"
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurfaceVariant,
            )
            if (failureCount > 0) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = if (showFailedOnly) colorScheme.errorContainer else colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        0.75.dp,
                        if (showFailedOnly) colorScheme.error.copy(alpha = 0.45f) else colorScheme.outlineVariant.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier
                        .clip(KiyoriUiShapes.pill)
                        .clickable(role = Role.Button, onClick = onToggleFailedOnly),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = if (showFailedOnly) colorScheme.onErrorContainer else colorScheme.error,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.trace_page_failed_only, failureCount),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (showFailedOnly) colorScheme.onErrorContainer else colorScheme.error,
                        )
                    }
                }
            }
            if (window.paginated) {
                IconButton(
                    enabled = window.start > 0,
                    onClick = { move(TRACE_PAGE_SIZE.coerceAtMost(window.total)) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.FirstPage,
                        stringResource(R.string.trace_page_first),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    enabled = window.start > 0,
                    onClick = { move(window.start) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        stringResource(R.string.trace_page_earlier),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    enabled = window.end < window.total,
                    onClick = { move(window.newerEnd) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        stringResource(R.string.trace_page_later),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    enabled = window.end < window.total,
                    onClick = { move(null) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.VerticalAlignBottom,
                        stringResource(R.string.trace_page_latest),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private fun extractXmlTagName(xml: String): String? {
    return ChatMarkupRegex.normalizeToolLikeTagName(extractRawXmlTagName(xml))
}

private fun extractRawXmlTagName(xml: String): String? {
    return ChatMarkupRegex.extractOpeningTagName(xml)
}

private fun extractToolName(xml: String): String? {
    return ToolCallPairingResolver.extractAttr(ToolCallPairingResolver.extractOpeningTagHeader(xml), "name")
}

private fun isXmlFullyClosed(xml: String): Boolean {
    val tagName = extractRawXmlTagName(xml) ?: return false
    val trimmed = xml.trim()
    if (trimmed.endsWith("/>") || trimmed.startsWith("<$tagName") && trimmed.endsWith("/>")) {
        return true
    }
    return trimmed.contains("</$tagName>")
}

private fun isIgnorableXmlTagForToolGrouping(tag: String?): Boolean {
    return tag == "meta"
}

private fun shouldGroupToolByName(
    toolName: String?,
    toolCollapseMode: ToolCollapseMode
): Boolean {
    if (toolCollapseMode == ToolCollapseMode.ALL || toolCollapseMode == ToolCollapseMode.FULL) {
        return true
    }

    val n = toolName?.trim()?.lowercase() ?: return false
    if (n.contains("search")) return true
    return n in setOf(
        "list_files",
        "grep_code",
        "grep_context",
        "read_file",
        "read_file_part",
        "read_file_full",
        "read_file_binary",
        "use_package",
        "find_files",
        "visit_web"
    )
}

private fun shouldCollapseToolSequence(
    toolCollapseMode: ToolCollapseMode,
    toolCount: Int,
    xmlToolRelatedCount: Int,
    toolNames: List<String?>,
): Boolean {
    if (xmlToolRelatedCount <= 0) return false
    return when (toolCollapseMode) {
        ToolCollapseMode.FULL -> true
        ToolCollapseMode.READ_ONLY,
        ToolCollapseMode.ALL ->
            toolNames.any(::isOpenAIWebSearchToolName) ||
                toolNames.any(::isDeepSeekWebSearchToolName) ||
                (toolCount >= 2 && xmlToolRelatedCount >= 2)
    }
}

internal fun isOpenAIWebSearchToolName(toolName: String?): Boolean =
    toolName?.trim() == OpenAIHostedWebSearchContract.TOOL_NAME

internal fun isDeepSeekWebSearchToolName(toolName: String?): Boolean =
    toolName?.trim() == DeepSeekWebSearchContract.TOOL_NAME
