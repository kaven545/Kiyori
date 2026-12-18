package com.kiyori.feature.chat.components.part

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.design.theme.KiyoriMotion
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

class ThinkToolsXmlNodeGrouper(
    private val showThinkingProcess: Boolean,
    private val forceExpandGroups: Boolean = false,
    private val toolCollapseMode: ToolCollapseMode = ToolCollapseMode.ALL
) : MarkdownNodeGrouper {

    override fun group(nodes: List<MarkdownNodeStable>, rendererId: String): List<MarkdownGroupedItem> {
        val out = ArrayList<MarkdownGroupedItem>(nodes.size)
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]

            if (node.type != MarkdownProcessorType.XML_BLOCK) {
                out.add(MarkdownGroupedItem.Single(i))
                i++
                continue
            }

            val tag = extractXmlTagName(node.content)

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

                    val nextTag = extractXmlTagName(next.content)
                    if (isIgnorableXmlTagForToolGrouping(nextTag)) {
                        j++
                        continue
                    }
                    val isThinkAgain = nextTag == "think" || nextTag == "thinking"
                    val isToolRelated = nextTag == "tool" || nextTag == "tool_result"
                    if (!isThinkAgain && !isToolRelated) break

                    if (isToolRelated) {
                        val toolName = extractToolNameFromToolOrResult(next.content)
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

                out.add(MarkdownGroupedItem.Single(i))
                i++
                continue
            }

            if (tag == "tool" || tag == "tool_result") {
                val firstToolName = extractToolNameFromToolOrResult(node.content)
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

                    val nextTag = extractXmlTagName(next.content)
                    if (isIgnorableXmlTagForToolGrouping(nextTag)) {
                        j++
                        continue
                    }
                    val isToolRelated = nextTag == "tool" || nextTag == "tool_result"
                    if (!isToolRelated) break

                    val toolName = extractToolNameFromToolOrResult(next.content)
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
                    out.add(MarkdownGroupedItem.Single(i))
                    i++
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
        val alpha = if (forceExpandGroups) {
            1f
        } else {
            animateFloatAsState(
                targetValue = if (isVisible) 1f else 0f,
                animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                label = "fadeIn-think-tools-$rendererId-$groupIdentity"
            ).value
        }
        val sliceEndExclusive = (group.endIndexInclusive + 1).coerceAtMost(nodes.size)
        val slice = if (group.startIndex in 0 until sliceEndExclusive) {
            nodes.subList(group.startIndex, sliceEndExclusive)
        } else {
            emptyList()
        }

        val traceEntries =
            remember(slice, group.startIndex) {
                ToolCallPairingResolver.pairExecutionTrace(
                    slice = slice,
                    startOffset = group.startIndex,
                    isStreamingNode = { absIdx -> xmlStreamResolver(absIdx) != null },
                )
            }
        val traceSummary = remember(traceEntries) { ToolCallPairingResolver.summarize(traceEntries) }

        val hasLiveXmlStream = slice.indices.any { idx ->
            val absoluteIndex = group.startIndex + idx
            xmlStreamResolver(absoluteIndex) != null
        }

        fun isConformingTailNode(node: MarkdownNodeStable): Boolean {
            return when (node.type) {
                MarkdownProcessorType.PLAIN_TEXT -> node.content.isBlank()
                MarkdownProcessorType.XML_BLOCK -> {
                    val tag = extractXmlTagName(node.content)
                    when (tag) {
                        "think", "thinking" -> true
                        "meta" -> true
                        "tool", "tool_result" -> {
                            val toolName = extractToolNameFromToolOrResult(node.content)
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
            if (tailStartIndex >= nodes.size) {
                false
            } else {
                nodes.subList(tailStartIndex, nodes.size).any { !isConformingTailNode(it) }
            }
        // 仅在该组仍处于流式阶段时自动展开；
        // 流结束（包括用户取消后落为静态消息）默认自动收起。
        val shouldAutoExpand = hasLiveXmlStream && !hasNonConformingAfterGroup

        // 将手动展开意图提升到消息+版本作用域的 TraceGroupExpansionStore，跨越动态转静态接管（修复 B04）。
        val hostContext = LocalXmlRenderHostContext.current
        val expansionStoreKey =
            "${hostContext?.chatId.orEmpty()}:${hostContext?.messageId ?: rendererId}:${hostContext?.messageRevision ?: 0}:${group.stableKey}"
        val savedOverride = remember(expansionStoreKey, forceExpandGroups) {
            if (forceExpandGroups) null else TraceGroupExpansionStore.get(expansionStoreKey)
        }
        var userOverride by remember(expansionStoreKey, forceExpandGroups) {
            mutableStateOf(savedOverride)
        }
        var expanded by remember(expansionStoreKey, forceExpandGroups) {
            mutableStateOf(forceExpandGroups || userOverride ?: shouldAutoExpand)
        }
        val appearedKeys = remember(rendererId, groupIdentity) { mutableStateMapOf<String, Boolean>() }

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
                    .graphicsLayer { this.alpha = alpha }
        ) {
            val rotation = if (forceExpandGroups) {
                if (expanded) 90f else 0f
            } else {
                animateFloatAsState(
                    targetValue = if (expanded) 90f else 0f,
                    animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                    label = "arrowRotation-think-tools-$rendererId"
                ).value
            }

            // L0 轨迹总览胶囊（准确统计调用数与独立结果数，消除 0 次调用误报，修复 B03）
            ExecutionTraceSummaryPill(
                summary = traceSummary,
                isLiveStreaming = hasLiveXmlStream,
                expanded = expanded,
                rotationDegrees = rotation,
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
                        traceEntries.forEach { entry ->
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

private fun extractXmlTagName(xml: String): String? {
    return ChatMarkupRegex.normalizeToolLikeTagName(extractRawXmlTagName(xml))
}

private fun extractRawXmlTagName(xml: String): String? {
    return ChatMarkupRegex.extractOpeningTagName(xml)
}

private fun extractToolName(xml: String): String? {
    val nameMatch = ChatMarkupRegex.nameAttr.find(xml)
    return nameMatch?.groupValues?.getOrNull(1)
}

private fun isXmlFullyClosed(xml: String): Boolean {
    val tagName = extractRawXmlTagName(xml) ?: return false
    val trimmed = xml.trim()
    if (trimmed.endsWith("/>") || trimmed.startsWith("<$tagName") && trimmed.endsWith("/>")) {
        return true
    }
    return trimmed.contains("</$tagName>")
}

private fun extractToolNameFromToolOrResult(xml: String): String? {
    val tag = extractXmlTagName(xml)
    return when (tag) {
        "tool", "tool_result" -> extractToolName(xml)
        else -> null
    }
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
