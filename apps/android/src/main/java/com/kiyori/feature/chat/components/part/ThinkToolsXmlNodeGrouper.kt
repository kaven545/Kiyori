package com.kiyori.feature.chat.components.part

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.components.visual.LocalMessageOccurrence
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

/** Keep the reader and cached timelines above the two independent streaming/static Markdown compositions. */
@Composable
internal fun rememberChatTraceGrouper(
    messageId: Long,
    revision: Int,
    streaming: Boolean,
    showThinking: Boolean,
    forceExpand: Boolean,
    mode: ToolCollapseMode,
    dialogsEnabled: Boolean,
): ThinkToolsXmlNodeGrouper {
    val chatId = LocalXmlRenderHostContext.current?.chatId
    val occurrence = LocalMessageOccurrence.current
    val session = remember(chatId, messageId, occurrence, revision) {
        val identity = if (occurrence == 0) "$chatId:$messageId:$revision" else "$chatId:$messageId:$occurrence:$revision"
        TraceReaderSession(identity)
    }
    return remember(session, streaming, showThinking, mode, forceExpand, dialogsEnabled) {
        ThinkToolsXmlNodeGrouper(showThinking, forceExpand, mode, streaming, dialogsEnabled, session)
    }
}

internal class TraceReaderSession(val identity: String) {
    val reader by lazy { mutableStateOf<TraceReader?>(null) }
    // Only explicit gestures pin a provisional single-tool group through finalization.
    val interacted = mutableSetOf<String>()
    // Keep per-group pairing index and last published timeline across stream->static renderer handover
    // so neither the preview panel nor an open details drawer flashes back to a cold loading state.
    private val indices = HashMap<String, Pair<Int, ToolCallPairingResolver.TraceIndex>>()
    private val timelines = HashMap<String, ExecutionTimeline>()

    fun indexFor(storeKey: String, startOffset: Int): ToolCallPairingResolver.TraceIndex {
        val existing = indices[storeKey]
        if (existing != null && existing.first == startOffset) return existing.second
        return ToolCallPairingResolver.TraceIndex(startOffset).also {
            indices[storeKey] = startOffset to it
        }
    }

    fun cachedTimeline(storeKey: String): ExecutionTimeline? = timelines[storeKey]

    fun cacheTimeline(storeKey: String, timeline: ExecutionTimeline) {
        timelines[storeKey] = timeline
    }
}

internal class ThinkToolsXmlNodeGrouper(
    private val showThinkingProcess: Boolean,
    private val forceExpandGroups: Boolean = false,
    private val toolCollapseMode: ToolCollapseMode = ToolCollapseMode.ALL,
    private val streaming: Boolean = false,
    private val dialogsEnabled: Boolean = true,
    private val session: TraceReaderSession = TraceReaderSession("standalone"),
) : MarkdownNodeGrouper {

    private data class Header(val node: MarkdownNodeStable, val tag: String?, val name: String?)
    private val headers = ArrayList<Header?>()

    private fun header(index: Int, node: MarkdownNodeStable): Header {
        headers[index]?.let { if (it.node === node) return it }
        val tag = ChatMarkupRegex.normalizeToolLikeTagName(ChatMarkupRegex.extractOpeningTagName(node.content))
        val name = if (tag == "tool" || tag == "tool_result") extractToolName(node.content) else null
        return Header(node, tag, name).also { headers[index] = it }
    }

    override fun group(nodes: List<MarkdownNodeStable>, rendererId: String): List<MarkdownGroupedItem> {
        if (headers.size > nodes.size) headers.subList(nodes.size, headers.size).clear()
        while (headers.size < nodes.size) headers.add(null)
        for (index in nodes.indices) {
            if (headers[index]?.node !== nodes[index]) headers[index] = null
        }
        val out = ArrayList<MarkdownGroupedItem>()
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]
            val first = if (node.type == MarkdownProcessorType.XML_BLOCK) header(i, node) else null
            val startsWithThink = first?.tag == "think" || first?.tag == "thinking"
            val canStart = if (startsWithThink) showThinkingProcess else
                (first?.tag == "tool" || first?.tag == "tool_result") &&
                    shouldGroupToolByName(first.name, toolCollapseMode)
            if (!canStart) {
                out.add(MarkdownGroupedItem.Single(i++))
                continue
            }

            // A tool-first run may also contain thoughts. Do not split one live sequence into
            // multiple moving panels. Real prose, status/permission UI and excluded tools stop it.
            var end = i
            var calls = 0
            var toolNodes = 0
            var hostedSearch = false
            while (end < nodes.size) {
                val next = nodes[end]
                if (next.type == MarkdownProcessorType.PLAIN_TEXT && next.content.isBlank()) {
                    end++
                    continue
                }
                if (next.type != MarkdownProcessorType.XML_BLOCK) break
                val h = header(end, next)
                when (h.tag) {
                    "meta", "think", "thinking" -> Unit
                    "tool", "tool_result" -> {
                        if (!shouldGroupToolByName(h.name, toolCollapseMode)) break
                        if (h.tag == "tool") calls++
                        toolNodes++
                        if (isOpenAIWebSearchToolName(h.name) || isDeepSeekWebSearchToolName(h.name)) {
                            hostedSearch = true
                        }
                    }
                    else -> break
                }
                end++
            }
            val stableKey = if (startsWithThink) "think-tools-$i" else "tools-only-$i"
            val provisional = !forceExpandGroups && (streaming || stableKey in session.interacted)
            val searchPair = calls == 1 && toolNodes == 2 && GenericWebSearchEvidenceParser.isSupportedTool(first?.name)
            if (toolNodes > 0 && (provisional || toolCollapseMode == ToolCollapseMode.FULL ||
                    hostedSearch || searchPair || calls >= 2)) {
                out.add(MarkdownGroupedItem.Group(i, end - 1, stableKey))
                i = end
            } else {
                while (i < end) out.add(MarkdownGroupedItem.Single(i++))
            }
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
        fontSize: TextUnit,
    ) {
        val start = group.startIndex
        val end = (group.endIndexInclusive + 1).coerceAtMost(nodes.size)
        if (start !in 0 until end) return
        val storeKey = "${session.identity}:${group.stableKey}"
        val liveIndex = if (streaming) (end - 1 downTo start).firstOrNull {
            xmlStreamResolver(it) != null
        } else null
        val slice = if (start == 0 && end == nodes.size) nodes else ArrayList(nodes.subList(start, end))
        val input = TraceInput(slice, liveIndex, streaming, showThinkingProcess)
        val index = remember(session, storeKey, start) { session.indexFor(storeKey, start) }
        val timeline = if (forceExpandGroups) {
            // Share capture requires the entire result in the first composition.
            remember(input, index) { index.timeline(input) }
        } else {
            rememberExecutionTimeline(session, storeKey, index, input)
        }
        val reducedMotion = rememberKiyoriReducedMotion()
        val renderStep: @Composable (ExecutionTraceEntry, Int?) -> Unit = { entry, ordinal ->
            val innerKey = "trace-$rendererId-${group.stableKey}-${entry.stableKey}"
            when (entry) {
                is ExecutionTraceEntry.ThinkingStep -> xmlRenderer.RenderXmlContent(
                    xmlContent = entry.rawXml,
                    modifier = Modifier.fillMaxWidth(),
                    textColor = textColor,
                    xmlStream = xmlStreamResolver(entry.nodeIndex),
                    renderInstanceKey = innerKey,
                )
                is ExecutionTraceEntry.PairedToolStep -> {
                    val rich = entry.rawResultXml
                    val specialized: (@Composable () -> Unit)? =
                        if (entry.isSpecializedResult && !rich.isNullOrBlank()) {
                            {
                                xmlRenderer.RenderXmlContent(
                                    xmlContent = rich,
                                    modifier = Modifier.fillMaxWidth(),
                                    textColor = textColor,
                                    xmlStream = entry.resultNodeIndex?.let(xmlStreamResolver),
                                    renderInstanceKey = "$innerKey-special",
                                )
                            }
                        } else null
                    PairedToolStepCard(
                        step = entry,
                        enableDialogs = dialogsEnabled && !forceExpandGroups,
                        textColor = textColor,
                        ordinal = ordinal,
                        reducedMotion = reducedMotion,
                        renderSpecializedResult = specialized,
                    )
                }
            }
        }
        if (forceExpandGroups) {
            val all = requireNotNull(timeline)
            Column(modifier.fillMaxWidth()) {
                TraceSummaryBar(all, expanded = true, onToggle = null, onDetails = null)
                // Rich results may use SubcomposeLayout. Never query their intrinsic height.
                Box(Modifier.fillMaxWidth()) {
                    CanvasIndentedGuide(
                        modifier = Modifier.matchParentSize(),
                        lineColor = textColor.copy(alpha = 0.18f),
                        indentStart = 12,
                    )
                    Column(Modifier.fillMaxWidth().padding(start = 22.dp)) {
                        all.entries.forEachIndexed { idx, entry ->
                            key(entry.stableKey) { renderStep(entry, idx + 1) }
                        }
                    }
                }
            }
            return
        }

        val fade = animateFloatAsState(
            targetValue = if (isVisible) 1f else 0f,
            animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
            label = "executionTraceVisibility",
        )
        var manual by remember(session, storeKey) { mutableStateOf(TraceGroupExpansionStore.get(storeKey)) }
        val needsReview = timeline != null && (timeline.failures.isNotEmpty() || timeline.pendingCount > 0)
        val expanded = traceExpanded(streaming || needsReview, manual)
        val stableHost = LocalChatTraceDrawerHost.current
        val hostChatId = LocalXmlRenderHostContext.current?.chatId
        if (stableHost != null) {
            stableHost.updateActiveGroup(storeKey, timeline, renderStep)
        }
        val reader = if (stableHost == null) session.reader.value?.takeIf { it.groupKey == storeKey } else null
        fun setExpanded(value: Boolean) {
            session.interacted.add(group.stableKey)
            manual = value
            TraceGroupExpansionStore.put(storeKey, value)
        }
        val openDetails: (() -> Unit)? = if (dialogsEnabled) {
            {
                // Pin a provisional single-tool group while inspecting it, without writing an
                // explicit expand/collapse override that would block automatic end-of-turn collapse.
                session.interacted.add(group.stableKey)
                if (stableHost != null) {
                    stableHost.openTrace(
                        TraceDrawerOpenRequest(
                            chatId = hostChatId,
                            groupKey = storeKey,
                            timeline = timeline,
                            renderStep = renderStep,
                        ),
                    )
                } else {
                    session.reader.value = TraceReader(
                        groupKey = storeKey,
                        initialIndex = timeline?.entries?.lastIndex ?: 0,
                        pendingInitialJump = timeline == null,
                    )
                }
            }
        } else null
        // 只合并已配对、可解析的单次搜索。异常、未完成及手动展开仍走时间线。
        val step = timeline?.entries?.singleOrNull() as? ExecutionTraceEntry.PairedToolStep
        val evidence = if (!streaming && manual == null && toolCollapseMode != ToolCollapseMode.FULL &&
            step != null && !step.isOrphanResult && step.indicator() == ToolStepStatus.SUCCESS &&
            GenericWebSearchEvidenceParser.isSupportedTool(step.rawToolName)
        ) {
            remember(step.rawToolName, step.resultContent) {
                GenericWebSearchEvidenceParser.parse(step.rawToolName, step.resultContent.orEmpty())
            }
        } else null
        val panelModifier = modifier.padding(top = 2.dp, bottom = 6.dp).graphicsLayer { alpha = fade.value }
        if (evidence != null) {
            Column(panelModifier) {
                GenericWebSearchToolResultDisplay(evidence, storeKey, onDetails = openDetails)
                if (start == 0 && end == nodes.size) {
                    androidx.compose.material3.Text("暂无回答正文",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            ExecutionTracePanel(
                timeline = timeline,
                expanded = expanded,
                traceOnly = !streaming && start == 0 && end == nodes.size,
                modifier = panelModifier,
                onToggle = { setExpanded(!expanded) },
                onDetails = openDetails,
            )
        }
        if (reader != null && dialogsEnabled) {
            TraceTimelineDrawer(
                reader = reader,
                timeline = timeline,
                reducedMotion = reducedMotion,
                onDismiss = { if (session.reader.value === reader) session.reader.value = null },
                renderStep = renderStep,
            )
        }
    }
}

@Composable
private fun rememberExecutionTimeline(
    session: TraceReaderSession,
    storeKey: String,
    index: ToolCallPairingResolver.TraceIndex,
    input: TraceInput,
): ExecutionTimeline? {
    val latest = rememberUpdatedState(input)
    var timeline by remember(session, storeKey, index) {
        mutableStateOf(session.cachedTimeline(storeKey))
    }
    // Conflate pending work, not the running calculation. Restarting a large prefix on every
    // token can starve the first frame. A reserved preview also covers asynchronous cold loads.
    LaunchedEffect(session, storeKey, index) {
        snapshotFlow { latest.value }.conflate().collect { snapshot ->
            val next = withContext(Dispatchers.Default) {
                index.timeline(snapshot) { coroutineContext.ensureActive() }
            }
            session.cacheTimeline(storeKey, next)
            timeline = next
        }
    }
    return timeline
}

private fun extractToolName(xml: String): String? {
    return ToolCallPairingResolver.extractAttr(ToolCallPairingResolver.extractOpeningTagHeader(xml), "name")
}

private fun shouldGroupToolByName(
    toolName: String?,
    toolCollapseMode: ToolCollapseMode
): Boolean {
    if (toolCollapseMode == ToolCollapseMode.ALL || toolCollapseMode == ToolCollapseMode.FULL) {
        return true
    }

    val n = toolName?.trim()?.lowercase() ?: return false
    return n.contains("search") || n in readOnlyToolNames
}

private val readOnlyToolNames = setOf(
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

internal fun isOpenAIWebSearchToolName(toolName: String?): Boolean =
    toolName?.trim() == OpenAIHostedWebSearchContract.TOOL_NAME

internal fun isDeepSeekWebSearchToolName(toolName: String?): Boolean =
    toolName?.trim() == DeepSeekWebSearchContract.TOOL_NAME
