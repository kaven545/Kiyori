package com.kiyori.ui.common.markdown

import android.widget.ImageView
import androidx.collection.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnit.Companion.Unspecified
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.streamnative.nativeMarkdownSplitByBlock
import com.ai.assistance.operit.util.streamnative.nativeMarkdownSplitByInline
import com.ai.assistance.operit.util.streamnative.stripMarkdownInlineCodeDelimiters
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.components.visual.LocalCodeBlockVisualRenderer
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.markdown.MarkdownNode
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.platform.util.markdown.SmartString
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.StreamInterceptor
import com.kiyori.platform.util.stream.MutableSharedStreamImpl
import com.kiyori.platform.util.stream.StreamGroup
import com.kiyori.platform.util.stream.asFlow
import com.kiyori.platform.util.stream.splitBy as streamSplitBy
import com.kiyori.platform.util.stream.stream
import com.kiyori.ui.common.displays.LatexCache
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.noties.jlatexmath.JLatexMathDrawable

private const val TAG = "MarkdownRenderer"
private const val RENDER_INTERVAL_MS = 200L // 渲染间隔 0.2 秒
private const val MAX_CONSECUTIVE_RENDERED_NEWLINES = 2

internal enum class MarkdownRenderMode {
    STREAMING,
    STATIC,
}

internal val LocalMarkdownRenderMode = compositionLocalOf { MarkdownRenderMode.STATIC }

private data class PendingLineBreakState(
    val count: Int = 0,
    val lastWasCarriageReturn: Boolean = false,
)

private fun appendPendingLineBreaks(
    parentNode: MarkdownNode,
    childNode: MarkdownNode,
    count: Int,
) {
    if (parentNode.content.isEmpty()) {
        return
    }

    repeat(count.coerceIn(0, MAX_CONSECUTIVE_RENDERED_NEWLINES)) {
        parentNode.content + '\n'
        childNode.content + '\n'
    }
}

private fun accumulatePendingLineBreak(
    state: PendingLineBreakState,
    char: Char,
): PendingLineBreakState {
    val normalizedCount = state.count.coerceIn(0, MAX_CONSECUTIVE_RENDERED_NEWLINES)
    if (char == '\n' && state.lastWasCarriageReturn && normalizedCount > 0) {
        return PendingLineBreakState(
            count = normalizedCount,
            lastWasCarriageReturn = false,
        )
    }

    return PendingLineBreakState(
        count = (normalizedCount + 1).coerceAtMost(MAX_CONSECUTIVE_RENDERED_NEWLINES),
        lastWasCarriageReturn = char == '\r',
    )
}

private fun appendInlineChunk(
    parentNode: MarkdownNode,
    getOrCreateChildNode: () -> MarkdownNode,
    chunk: String,
    pendingLineBreakState: PendingLineBreakState,
): PendingLineBreakState {
    var state =
        PendingLineBreakState(
            count = pendingLineBreakState.count.coerceIn(0, MAX_CONSECUTIVE_RENDERED_NEWLINES),
            lastWasCarriageReturn =
                pendingLineBreakState.lastWasCarriageReturn && pendingLineBreakState.count > 0,
        )

    for (char in chunk) {
        val isCurrentCharNewline = char == '\n' || char == '\r'
        if (isCurrentCharNewline) {
            state = accumulatePendingLineBreak(state, char)
            continue
        }

        val childNode = getOrCreateChildNode()
        if (state.count > 0) {
            appendPendingLineBreaks(
                parentNode = parentNode,
                childNode = childNode,
                count = state.count,
            )
            state = PendingLineBreakState()
        }

        parentNode.content + char
        childNode.content + char
    }

    return state
}

private fun canMergeWithHtmlBreak(node: MarkdownNode?): Boolean {
    return node?.type == MarkdownProcessorType.PLAIN_TEXT
}

private fun appendHtmlBreakNode(
    nodes: SnapshotStateList<MarkdownNode>,
    count: Int = 1,
) {
    repeat(count.coerceIn(0, MAX_CONSECUTIVE_RENDERED_NEWLINES)) {
        nodes.add(MarkdownNode(type = MarkdownProcessorType.HTML_BREAK, initialContent = "\n"))
    }
}

private fun appendHtmlBreakNode(
    nodes: MutableList<MarkdownNode>,
    count: Int = 1,
) {
    repeat(count.coerceIn(0, MAX_CONSECUTIVE_RENDERED_NEWLINES)) {
        nodes.add(MarkdownNode(type = MarkdownProcessorType.HTML_BREAK, initialContent = "\n"))
    }
}

/**
 * Converts a mutable [MarkdownNode] to an immutable, stable [MarkdownNodeStable].
 * This function is recursive and converts the entire node tree.
 */
internal fun MarkdownNode.toStableNode(): MarkdownNodeStable {
    val previous = stableSnapshot
    var updatedChildren: MutableList<MarkdownNodeStable>? = null
    // 子节点可在父文本等长时变化，逐个校验身份；未变子树不重新分配列表或稳定节点。
    children.forEachIndexed { index, child ->
        val stableChild = child.toStableNode()
        if (updatedChildren == null && previous?.children?.getOrNull(index) !== stableChild) {
            updatedChildren = ArrayList<MarkdownNodeStable>(children.size).also { list ->
                if (previous != null) list.addAll(previous.children.take(index))
            }
        }
        updatedChildren?.add(stableChild)
    }
    if (previous != null && stableContentRevision == content.revision &&
        updatedChildren == null && previous.children.size == children.size) return previous
    val stableChildren = updatedChildren ?: previous?.children?.take(children.size).orEmpty()
    return MarkdownNodeStable(
        type = this.type,
        content = this.content.toString(),
        children = stableChildren,
        stableId = this.stableId,
    ).also { stableSnapshot = it; stableContentRevision = content.revision }
}

private fun areRenderNodesSynchronized(
    nodes: SnapshotStateList<MarkdownNode>,
    renderNodes: SnapshotStateList<MarkdownNodeStable>,
    conversionCache: MutableMap<Long, Pair<Int, MarkdownNodeStable>>,
): Boolean {
    if (nodes.isEmpty() || nodes.size != renderNodes.size) {
        return false
    }

    nodes.forEachIndexed { index, sourceNode ->
        val contentLength = sourceNode.content.length
        val cached = conversionCache[sourceNode.stableId]
        val freshStableNode = sourceNode.toStableNode()
        val stableNode =
            if (cached != null && cached.first == contentLength && cached.second == freshStableNode) {
                cached.second
            } else {
                freshStableNode.also {
                    conversionCache[sourceNode.stableId] = contentLength to it
                }
            }

        if (renderNodes[index] != stableNode) {
            return false
        }
    }

    return true
}

// XML内容渲染器接口，用于自定义XML渲染
interface XmlContentRenderer {
    @Composable
    fun RenderXmlContent(
        xmlContent: String,
        modifier: Modifier,
        textColor: Color,
        xmlStream: Stream<String>?,
        renderInstanceKey: Any?
    )
}

@Composable
fun XmlContentRenderer.RenderXmlContent(
    xmlContent: String,
    modifier: Modifier,
    textColor: Color,
    renderInstanceKey: Any? = null
) {
    RenderXmlContent(xmlContent, modifier, textColor, null, renderInstanceKey)
}

// 默认XML渲染器
class DefaultXmlRenderer : XmlContentRenderer {
    @Composable
    override fun RenderXmlContent(
        xmlContent: String,
        modifier: Modifier,
        textColor: Color,
        xmlStream: Stream<String>?,
        renderInstanceKey: Any?
    ) {
        val xmlBlockDesc = stringResource(R.string.xml_block)
        
        Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics { contentDescription = xmlBlockDesc },
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.1f),
                shape = KiyoriUiShapes.extraSmall
        ) {
            Column(
                    modifier =
                            Modifier.fillMaxWidth()
                                    .padding(2.dp)
                                    .border(
                                            width = 1.dp,
                                            color =
                                                    MaterialTheme.colorScheme.outline.copy(
                                                            alpha = 0.5f
                                                    ),
                                            shape = KiyoriUiShapes.extraSmall
                                    )
                                    .padding(8.dp)
            ) {
                Text(
                        text = stringResource(R.string.xml_content),
                        style = MaterialTheme.typography.titleSmall,
                        color = textColor,
                        fontWeight = FontWeight.Bold
                )

                Text(
                        text = xmlContent,
                        style =
                                MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace
                                ),
                        color = textColor,
                        modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/** 扩展函数：去除字符串首尾的所有空白字符（包括空格、制表符、换行符等） 与标准trim()相比，这个函数更明确地处理所有类型的空白字符 */
private fun String.trimAll(): String {
    return this.trim { it.isWhitespace() }
}

/**
 * Immutable snapshot wrapper for rendered markdown nodes, avoiding per-recomposition
 * `renderNodes.toList()` allocations while keeping [UnifiedMarkdownCanvas] parameters stable.
 */
@Immutable
internal class MarkdownNodeSnapshotList(
    private val items: List<MarkdownNodeStable>,
) : List<MarkdownNodeStable> by items

/**
 * StreamMarkdownRenderer的状态类
 * 用于在流式渲染和静态渲染之间共享状态，避免切换时重新计算
 */
@Stable
class StreamMarkdownRendererState {
    // 原始数据收集列表
    val nodes = mutableStateListOf<MarkdownNode>()
    // 用于UI渲染的列表（唯一状态所有者）
    val renderNodes = mutableStateListOf<MarkdownNodeStable>()
    // 派生不可变快照：renderNodes 未变化时复用同一对象引用（O(1) 身份相等），
    // 任意直接修改 renderNodes 或提交静态/流式节点都会自动同步，杜绝双状态源分裂。
    internal val renderNodesSnapshot: MarkdownNodeSnapshotList by derivedStateOf {
        MarkdownNodeSnapshotList(renderNodes.toList())
    }
    // 节点动画状态映射表（保留兼容外部读/测试）
    val nodeAnimationStates = mutableStateMapOf<String, Boolean>()
    // 按节点隔离的可见性 State：单节点 16ms 淡入完成时仅使该叶节点重组，绝不触发整张 Canvas 重组。
    private val perNodeVisibilityStates = HashMap<String, MutableState<Boolean>>()
    // 缓存转换后的稳定节点，避免不必要的对象创建
    val conversionCache = mutableStateMapOf<Long, Pair<Int, MarkdownNodeStable>>()
    // 保存流式渲染收集的完整内容，用于切换时判断是否需要重新解析
    var collectedContent = SmartString()
        internal set
    // XML 节点对应的子流（仅流式渲染有效）
    val xmlNodeStreams = mutableStateMapOf<Int, Stream<String>>()
    // 标记流式 Markdown 解析是否自然结束；若因切换静态而被取消，则不能信任现有节点
    var streamParsingCompletedSuccessfully: Boolean = false

    // 单调渲染修订号：供下游 remember 做 O(1) 变更判定，避免每 200ms 对数百个节点的字符串做 O(N*L) 深度 equals。
    var renderVersion by mutableLongStateOf(0L)
        internal set

    // 协程取消后的 finally 可能晚于下一次加载。只有当前流能刷新尾帧和关闭子流。
    private var streamOwner: Any? = null

    internal fun publishRenderNodesSnapshot() {
        // renderNodesSnapshot 已改为基于 renderNodes 的 derivedStateOf，保留入口仅用于触发调用点语义兼容。
    }

    internal fun setNodeVisibility(nodeKey: String, visible: Boolean) {
        nodeAnimationStates[nodeKey] = visible
        val state = perNodeVisibilityStates[nodeKey]
        if (state != null) {
            state.value = visible
        } else {
            perNodeVisibilityStates[nodeKey] = mutableStateOf(visible)
        }
    }

    internal fun removeNodeVisibility(nodeKey: String) {
        nodeAnimationStates.remove(nodeKey)
        perNodeVisibilityStates.remove(nodeKey)
    }

    internal fun clearNodeVisibilities() {
        nodeAnimationStates.clear()
        perNodeVisibilityStates.clear()
    }

    internal fun visibilityStateFor(nodeKey: String): State<Boolean> {
        return perNodeVisibilityStates[nodeKey]
            ?: mutableStateOf(nodeAnimationStates[nodeKey] ?: true).also {
                perNodeVisibilityStates[nodeKey] = it
            }
    }

    internal fun startStream(): Any {
        reset()
        return Any().also { streamOwner = it }
    }

    internal fun ownsStream(owner: Any): Boolean = streamOwner === owner

    internal fun isStaticSynchronized(content: String): Boolean {
        if (streamParsingCompletedSuccessfully && collectedContent.length == content.length &&
            collectedContent.toString() == content &&
            (renderNodes.isNotEmpty() || content.isEmpty()) &&
            (nodes.isEmpty() || areRenderNodesSynchronized(nodes, renderNodes, conversionCache))
        ) {
            streamOwner = null
            xmlNodeStreams.clear()
            return true
        }
        return false
    }

    /** 切换为静态解析前仅解除流所有权与子流，保留现有可见节点，彻底消除重解析期间的整屏空白闪烁。 */
    internal fun detachForStaticReload() {
        streamOwner = null
        xmlNodeStreams.clear()
    }

    /** 后台解析完成后在单个 Compose Snapshot 事务内原子切换渲染节点，保留未变前缀对象引用。 */
    internal fun commitStaticNodes(content: String, stable: List<MarkdownNodeStable>) {
        Snapshot.withMutableSnapshot {
            nodes.clear()
            conversionCache.clear()
            clearNodeVisibilities()
            xmlNodeStreams.clear()
            val common = minOf(renderNodes.size, stable.size)
            for (i in 0 until common) {
                if (renderNodes[i] != stable[i]) {
                    renderNodes[i] = stable[i]
                }
            }
            while (renderNodes.size > stable.size) {
                renderNodes.removeAt(renderNodes.lastIndex)
            }
            for (i in common until stable.size) {
                renderNodes.add(stable[i])
            }
            publishRenderNodesSnapshot()
            collectedContent = SmartString(content)
            streamParsingCompletedSuccessfully = true
            renderVersion += 1L
        }
    }

    internal fun prepareStatic(content: String): Boolean {
        streamOwner = null
        xmlNodeStreams.clear()
        if (streamParsingCompletedSuccessfully && collectedContent.length == content.length &&
            collectedContent.toString() == content && areRenderNodesSynchronized(nodes, renderNodes, conversionCache)) {
            return true
        }
        reset()
        return false
    }
    // 渲染器ID
    var rendererId: String = ""
        private set
    
    /**
     * 更新渲染器ID
     */
    fun updateRendererId(id: String) {
        rendererId = id
    }
    
    /**
     * 重置所有状态（用于切换内容源时）
     */
    fun reset() {
        streamOwner = null
        nodes.clear()
        renderNodes.clear()
        clearNodeVisibilities()
        conversionCache.clear()
        collectedContent = SmartString()
        xmlNodeStreams.clear()
        streamParsingCompletedSuccessfully = false
        publishRenderNodesSnapshot()
        renderVersion += 1L
    }
}

/** 高性能流式Markdown渲染组件 通过Jetpack Compose实现，支持流式渲染Markdown内容 使用Stream处理系统，实现高效的异步处理 */
@Composable
fun StreamMarkdownRenderer(
        markdownStream: Stream<Char>,
        modifier: Modifier = Modifier,
        textColor: Color = LocalContentColor.current,
        fontSize: TextUnit = Unspecified,
        backgroundColor: Color = MaterialTheme.colorScheme.surface,
        onLinkClick: ((String) -> Unit)? = null,
        xmlRenderer: XmlContentRenderer = remember { DefaultXmlRenderer() },
        nodeGrouper: MarkdownNodeGrouper = NoopMarkdownNodeGrouper,
        state: StreamMarkdownRendererState? = null,
        enableDialogs: Boolean = true,
        fillMaxWidth: Boolean = true,
) {
    RenderMarkdownStream(
        markdownStream, modifier, textColor, fontSize, onLinkClick, xmlRenderer, nodeGrouper,
        state, enableDialogs, fillMaxWidth,
    ) { collected ->
        StreamInterceptor<Char, Char>(markdownStream) { value ->
            collected.append(value)
            value
        }.interceptedStream.nativeMarkdownSplitByBlock(flushIntervalMs = RENDER_INTERVAL_MS)
    }
}

/** Keep model deltas intact. The legacy character entry point remains available to character producers. */
@Composable
fun StreamMarkdownChunks(
        markdownStream: Stream<String>,
        modifier: Modifier = Modifier,
        textColor: Color = LocalContentColor.current,
        fontSize: TextUnit = Unspecified,
        backgroundColor: Color = MaterialTheme.colorScheme.surface,
        onLinkClick: ((String) -> Unit)? = null,
        xmlRenderer: XmlContentRenderer = remember { DefaultXmlRenderer() },
        nodeGrouper: MarkdownNodeGrouper = NoopMarkdownNodeGrouper,
        state: StreamMarkdownRendererState? = null,
        enableDialogs: Boolean = true,
        fillMaxWidth: Boolean = true,
) {
    RenderMarkdownStream(
        markdownStream, modifier, textColor, fontSize, onLinkClick, xmlRenderer, nodeGrouper,
        state, enableDialogs, fillMaxWidth,
    ) { collected ->
        StreamInterceptor<String, String>(markdownStream) { value ->
            collected.append(value)
            value
        }.interceptedStream.nativeMarkdownSplitByBlock(flushIntervalMs = RENDER_INTERVAL_MS)
    }
}

@Composable
private fun RenderMarkdownStream(
    markdownStream: Stream<*>,
    modifier: Modifier,
    textColor: Color,
    fontSize: TextUnit,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    nodeGrouper: MarkdownNodeGrouper,
    state: StreamMarkdownRendererState?,
    enableDialogs: Boolean,
    fillMaxWidth: Boolean,
    splitBlocks: (SmartString) -> Stream<StreamGroup<MarkdownProcessorType?>>,
) {
    // 使用传入的state或创建新的state
    val rendererState = state ?: remember { StreamMarkdownRendererState() }
    
    // 原始数据收集列表
    val nodes = rendererState.nodes
    // 用于UI渲染的列表
    val renderNodes = rendererState.renderNodes
    // 节点动画状态映射表
    val nodeAnimationStates = rendererState.nodeAnimationStates
    // 用于在`finally`块中启动协程
    val scope = rememberCoroutineScope()
    // 缓存转换后的稳定节点，避免不必要的对象创建
    val conversionCache = rendererState.conversionCache
    // XML 节点子流映射
    val xmlNodeStreams = rendererState.xmlNodeStreams

    // 当流实例变化时，获得一个稳定的渲染器ID
    val rendererId = remember(markdownStream, rendererState) {
        val id = "renderer-${System.identityHashCode(markdownStream)}"
        rendererState.updateRendererId(id)
        id
    }

    LaunchedEffect(markdownStream, rendererState) {
        val owner = rendererState.startStream()
        // 流式解析、SmartString 追加与稳定快照构造全部移至 Default 线程，主线程仅应用 200ms 合并后的不可变增量。
        val workingNodes = ArrayList<MarkdownNode>()
        val workingLock = Any()
        val publishMutex = Mutex()
        var dirtyFrom = Int.MAX_VALUE
        val collected = SmartString()

        suspend fun publishDeltaToMain() {
            publishMutex.withLock {
                val (first, batch, targetSize) = synchronized(workingLock) {
                    val size = workingNodes.size
                    val start = minOf(dirtyFrom, size)
                    dirtyFrom = Int.MAX_VALUE
                    if (start >= size) {
                        Triple(start, emptyList<MarkdownNodeStable>(), size)
                    } else {
                        val converted = ArrayList<MarkdownNodeStable>((size - start).coerceAtLeast(0))
                        for (i in start until size) {
                            converted.add(workingNodes[i].toStableNode())
                        }
                        Triple(start, converted, size)
                    }
                }
                if (batch.isEmpty() && targetSize == renderNodes.size) return@withLock
                withContext(Dispatchers.Main.immediate) {
                    if (!rendererState.ownsStream(owner)) return@withContext
                    val keysToAnimate = mutableListOf<String>()
                    Snapshot.withMutableSnapshot {
                        var didMutateNodes = false
                        for (offset in batch.indices) {
                            val idx = first + offset
                            val stableNode = batch[offset]
                            val previous = renderNodes.getOrNull(idx)
                            if (previous === stableNode) continue
                            didMutateNodes = true
                            if (previous != null && previous.stableId != stableNode.stableId) {
                                conversionCache.remove(previous.stableId)
                                rendererState.removeNodeVisibility("node-$rendererId-${previous.stableId}")
                            }
                            conversionCache[stableNode.stableId] = stableNode.content.length to stableNode
                            if (previous != null) {
                                renderNodes[idx] = stableNode
                            } else {
                                renderNodes.add(stableNode)
                                val nodeKey = "node-$rendererId-${stableNode.stableId}"
                                rendererState.setNodeVisibility(nodeKey, false)
                                keysToAnimate.add(nodeKey)
                            }
                        }
                        if (renderNodes.size > targetSize) {
                            didMutateNodes = true
                            while (renderNodes.size > targetSize) {
                                val removed = renderNodes.removeAt(renderNodes.lastIndex)
                                conversionCache.remove(removed.stableId)
                                rendererState.removeNodeVisibility("node-$rendererId-${removed.stableId}")
                            }
                            xmlNodeStreams.keys.filter { it >= targetSize }.forEach(xmlNodeStreams::remove)
                        }
                        if (didMutateNodes) {
                            rendererState.publishRenderNodesSnapshot()
                            rendererState.renderVersion += 1L
                        }
                    }
                    if (keysToAnimate.isNotEmpty()) {
                        scope.launch {
                            delay(16.milliseconds)
                            keysToAnimate.forEach { key ->
                                if (nodeAnimationStates.containsKey(key)) {
                                    rendererState.setNodeVisibility(key, true)
                                }
                            }
                        }
                    }
                }
            }
        }

        val flushCoordinator = RenderBatchCoordinator(
            scope = scope,
            intervalMs = RENDER_INTERVAL_MS,
            onFlush = {
                scope.launch(Dispatchers.Default) {
                    if (rendererState.ownsStream(owner)) {
                        publishDeltaToMain()
                    }
                }
            },
        )

        fun requestFlush(index: Int = -1) {
            synchronized(workingLock) {
                val target = if (index >= 0) index else (workingNodes.lastIndex).coerceAtLeast(0)
                dirtyFrom = minOf(dirtyFrom, target)
            }
            flushCoordinator.requestUpdate()
        }

        try {
            withContext(Dispatchers.Default) {
                var pendingHtmlBreakCount = 0
                splitBlocks(collected).asFlow().collect { blockGroup ->
                    val blockType = blockGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT

                    if (blockType == MarkdownProcessorType.HTML_BREAK) {
                        if (canMergeWithHtmlBreak(workingNodes.lastOrNull())) {
                            pendingHtmlBreakCount =
                                (pendingHtmlBreakCount + 1).coerceAtMost(MAX_CONSECUTIVE_RENDERED_NEWLINES)
                        } else {
                            synchronized(workingLock) { appendHtmlBreakNode(workingNodes) }
                            requestFlush()
                        }
                        return@collect
                    }

                    if (blockType == MarkdownProcessorType.HORIZONTAL_RULE) {
                        synchronized(workingLock) {
                            if (pendingHtmlBreakCount > 0) {
                                appendHtmlBreakNode(workingNodes, pendingHtmlBreakCount)
                            }
                            workingNodes.add(MarkdownNode(type = blockType, initialContent = "---"))
                        }
                        requestFlush()
                        pendingHtmlBreakCount = 0
                        return@collect
                    }

                    if (blockType == MarkdownProcessorType.BLOCK_QUOTE) {
                        val quoteContent = StringBuilder()
                        blockGroup.stream.collect(quoteContent::append)
                        val quoteNode = createNestedBlockQuoteNode(quoteContent.toString())
                        synchronized(workingLock) {
                            if (pendingHtmlBreakCount > 0) {
                                appendHtmlBreakNode(workingNodes, pendingHtmlBreakCount)
                            }
                            workingNodes.add(quoteNode)
                        }
                        requestFlush()
                        pendingHtmlBreakCount = 0
                        return@collect
                    }

                    if (blockType == MarkdownProcessorType.BLOCK_LATEX) {
                        val latexContent = StringBuilder()
                        blockGroup.stream.collect(latexContent::append)
                        synchronized(workingLock) {
                            if (pendingHtmlBreakCount > 0) {
                                appendHtmlBreakNode(workingNodes, pendingHtmlBreakCount)
                            }
                            workingNodes.add(
                                MarkdownNode(
                                    type = MarkdownProcessorType.BLOCK_LATEX,
                                    initialContent = latexContent.toString(),
                                )
                            )
                        }
                        requestFlush()
                        pendingHtmlBreakCount = 0
                        return@collect
                    }

                    val isProtectedInlineCode = blockType == MarkdownProcessorType.INLINE_CODE
                    val tempBlockType =
                        if (isProtectedInlineCode) {
                            MarkdownProcessorType.PLAIN_TEXT
                        } else {
                            blockType
                        }

                    val isInlineContainer =
                        tempBlockType != MarkdownProcessorType.CODE_BLOCK &&
                            tempBlockType != MarkdownProcessorType.TABLE &&
                            tempBlockType != MarkdownProcessorType.XML_BLOCK

                    val mergeWithPrevious =
                        tempBlockType == MarkdownProcessorType.PLAIN_TEXT &&
                            canMergeWithHtmlBreak(workingNodes.lastOrNull())

                    val (newNode, nodeIndex) = synchronized(workingLock) {
                        if (pendingHtmlBreakCount > 0 && !mergeWithPrevious) {
                            appendHtmlBreakNode(workingNodes, pendingHtmlBreakCount)
                            pendingHtmlBreakCount = 0
                        }
                        val node =
                            if (mergeWithPrevious) {
                                workingNodes.last()
                            } else {
                                MarkdownNode(type = tempBlockType).also { workingNodes.add(it) }
                            }
                        node to workingNodes.lastIndex
                    }
                    requestFlush(nodeIndex)

                    val blockStream = blockGroup.stream
                    if (tempBlockType == MarkdownProcessorType.XML_BLOCK) {
                        // 仅当前活跃 XML 块保留子流；完成后立即清理重放缓存，避免百次工具调用堆积多份副本。
                        val live = MutableSharedStreamImpl<String>(replay = Int.MAX_VALUE)
                        withContext(Dispatchers.Main.immediate) {
                            if (rendererState.ownsStream(owner)) {
                                xmlNodeStreams.clear()
                                xmlNodeStreams[nodeIndex] = live
                            }
                        }
                        try {
                            blockStream.collect { chunk ->
                                synchronized(workingLock) { newNode.content + chunk }
                                requestFlush(nodeIndex)
                                live.emit(chunk)
                            }
                        } catch (failure: Throwable) {
                            live.close(failure)
                            throw failure
                        } finally {
                            live.close()
                            live.resetReplayCache()
                        }
                        pendingHtmlBreakCount = 0
                        return@collect
                    }

                    if (isProtectedInlineCode) {
                        val rawCode = StringBuilder()
                        blockStream.collect(rawCode::append)
                        val codeContent = stripMarkdownInlineCodeDelimiters(rawCode.toString())
                        var codeNode: MarkdownNode? = null
                        synchronized(workingLock) {
                            appendInlineChunk(
                                parentNode = newNode,
                                getOrCreateChildNode = {
                                    codeNode
                                        ?: MarkdownNode(
                                            type = MarkdownProcessorType.INLINE_CODE
                                        ).also {
                                            codeNode = it
                                            newNode.children.add(it)
                                        }
                                },
                                chunk = codeContent,
                                pendingLineBreakState =
                                    PendingLineBreakState(count = pendingHtmlBreakCount),
                            )
                        }
                        requestFlush(nodeIndex)
                    } else if (isInlineContainer) {
                        var pendingLineBreakState = PendingLineBreakState(count = pendingHtmlBreakCount)

                        blockStream.nativeMarkdownSplitByInline(flushIntervalMs = RENDER_INTERVAL_MS)
                            .asFlow().collect inlineGroupCollect@{ inlineGroup ->
                            val originalInlineType = inlineGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT
                            if (originalInlineType == MarkdownProcessorType.INLINE_CODE) {
                                val rawCode = StringBuilder()
                                inlineGroup.stream.collect(rawCode::append)
                                val codeContent =
                                    stripMarkdownInlineCodeDelimiters(rawCode.toString())
                                var codeNode: MarkdownNode? = null
                                synchronized(workingLock) {
                                    pendingLineBreakState =
                                        appendInlineChunk(
                                            parentNode = newNode,
                                            getOrCreateChildNode = {
                                                codeNode
                                                    ?: MarkdownNode(
                                                        type = MarkdownProcessorType.INLINE_CODE
                                                    ).also {
                                                        codeNode = it
                                                        newNode.children.add(it)
                                                    }
                                            },
                                            chunk = codeContent,
                                            pendingLineBreakState = pendingLineBreakState,
                                        )
                                }
                                requestFlush(nodeIndex)
                                return@inlineGroupCollect
                            }
                            val isInlineLatex = originalInlineType == MarkdownProcessorType.INLINE_LATEX
                            val tempInlineType =
                                if (isInlineLatex) MarkdownProcessorType.PLAIN_TEXT else originalInlineType

                            var childNode: MarkdownNode? = null

                            inlineGroup.stream.collect { chunk ->
                                synchronized(workingLock) {
                                    pendingLineBreakState =
                                        appendInlineChunk(
                                            parentNode = newNode,
                                            getOrCreateChildNode = {
                                                childNode
                                                    ?: if (
                                                        mergeWithPrevious &&
                                                            tempInlineType == MarkdownProcessorType.PLAIN_TEXT &&
                                                            newNode.children.lastOrNull()?.type == MarkdownProcessorType.PLAIN_TEXT
                                                    ) {
                                                        newNode.children.last().also { childNode = it }
                                                    } else {
                                                        MarkdownNode(type = tempInlineType).also {
                                                            childNode = it
                                                            newNode.children.add(it)
                                                        }
                                                    }
                                            },
                                            chunk = chunk,
                                            pendingLineBreakState = pendingLineBreakState,
                                        )
                                }
                                requestFlush(nodeIndex)
                            }

                            if (isInlineLatex && childNode != null) {
                                synchronized(workingLock) {
                                    val latexContent = childNode!!.content.toString()
                                    val latexChildNode =
                                        MarkdownNode(type = MarkdownProcessorType.INLINE_LATEX, initialContent = latexContent)
                                    val childIndex = newNode.children.lastIndexOf(childNode)
                                    if (childIndex != -1) {
                                        newNode.children[childIndex] = latexChildNode
                                        newNode.stableSnapshot = null
                                    }
                                }
                                requestFlush(nodeIndex)
                            }

                            if (childNode != null &&
                                childNode!!.content.toString().trimAll().isEmpty() &&
                                originalInlineType == MarkdownProcessorType.PLAIN_TEXT
                            ) {
                                synchronized(workingLock) {
                                    val lastIndex = newNode.children.lastIndex
                                    if (lastIndex >= 0 && newNode.children[lastIndex] == childNode) {
                                        newNode.children.removeAt(lastIndex)
                                        newNode.stableSnapshot = null
                                    }
                                }
                                requestFlush(nodeIndex)
                            }
                        }
                    } else {
                        blockStream.collect { contentChunk ->
                            synchronized(workingLock) { newNode.content + contentChunk }
                            requestFlush(nodeIndex)
                        }
                    }

                    pendingHtmlBreakCount = 0
                }
            }
            flushCoordinator.cancelPending()
            withContext(Dispatchers.Default) { publishDeltaToMain() }
            if (rendererState.ownsStream(owner)) {
                rendererState.collectedContent = collected
                rendererState.streamParsingCompletedSuccessfully = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "【流渲染】Markdown流处理异常: ${e.message}", e)
        } finally {
            flushCoordinator.cancelPending()
            if (rendererState.ownsStream(owner)) {
                runCatching {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Default) {
                        publishDeltaToMain()
                    }
                }
                xmlNodeStreams.clear()
            }
        }
    }

    // 渲染Markdown内容 - 使用统一的Canvas渲染器
    val visibilityStateResolver = remember(rendererState) { rendererState::visibilityStateFor }
    MarkdownDocument(modifier) {
        CompositionLocalProvider(LocalMarkdownRenderMode provides MarkdownRenderMode.STREAMING) {
            key(rendererId) {
                UnifiedMarkdownCanvas(
                    nodes = rendererState.renderNodesSnapshot,
                    renderVersion = rendererState.renderVersion,
                    rendererId = rendererId,
                    visibilityStateResolver = visibilityStateResolver,
                    textColor = textColor,
                    fontSize = fontSize,
                    onLinkClick = onLinkClick,
                    xmlRenderer = xmlRenderer,
                    xmlStreamsByIndex = xmlNodeStreams,
                    nodeGrouper = nodeGrouper,
                    enableDialogs = enableDialogs,
                    modifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier,
                    fillMaxWidth = fillMaxWidth,
                )
            }
        }
    }
}

/**
 * Interactive answers may span tens of thousands of physical pixels. A transparent Material
 * Surface would clip the entire growing answer to one rounded outline and add an input node
 * above every card. Keep that boundary at each individual card, in its local coordinates.
 */
@Composable
private fun MarkdownDocument(modifier: Modifier, content: @Composable () -> Unit) {
    if (LocalCodeBlockVisualRenderer.current != null) {
        Box(modifier = modifier, propagateMinConstraints = true) { content() }
    } else {
        Surface(modifier = modifier, color = Color.Transparent, shape = KiyoriUiShapes.extraSmall, content = content)
    }
}

/** A cache for parsed markdown nodes to improve performance. */
private object MarkdownNodeCache {
    // Limit static markdown cache by estimated bytes instead of entry count, so
    // incrementally growing content does not retain many large historical versions.
    private val maxCacheBytes =
        (Runtime.getRuntime().maxMemory() / 64L)
            .coerceIn(256 * 1024L, 4L * 1024L * 1024L)
            .toInt()

    private val cache =
        object : LruCache<String, List<MarkdownNodeStable>>(maxCacheBytes) {
            override fun sizeOf(key: String, value: List<MarkdownNodeStable>): Int {
                return (estimateStringBytes(key) + estimateNodeListBytes(value))
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt()
            }
        }

    fun get(key: String): List<MarkdownNodeStable>? {
        return cache.get(key)
    }

    fun put(key: String, value: List<MarkdownNodeStable>) {
        cache.put(key, value)
    }

    private fun estimateNodeListBytes(nodes: List<MarkdownNodeStable>): Long {
        var totalBytes = 64L
        nodes.forEach { node ->
            totalBytes += estimateNodeBytes(node)
        }
        return totalBytes
    }

    private fun estimateNodeBytes(node: MarkdownNodeStable): Long {
        var totalBytes = 80L
        totalBytes += estimateStringBytes(node.content)
        totalBytes += 16L * node.children.size
        node.children.forEach { child ->
            totalBytes += estimateNodeBytes(child)
        }
        return totalBytes
    }

    private fun estimateStringBytes(text: String): Long {
        return 40L + text.length.toLong() * 2L
    }
}

/**
 * 将完整的 Markdown 字符串解析为 [MarkdownNode] 树，不依赖 Compose 状态。
 * 静态渲染入口与其他需要完整 AST 的场景（如复制为纯文本）复用同一套解析语法。
 */
internal suspend fun parseMarkdownToNodes(content: String): List<MarkdownNode> {
    val parsedNodes = mutableListOf<MarkdownNode>()
    var pendingHtmlBreakCount = 0
    stream { emit(content) }.nativeMarkdownSplitByBlock().collect { blockGroup ->
        val blockType = blockGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT

        if (blockType == MarkdownProcessorType.HTML_BREAK) {
            if (canMergeWithHtmlBreak(parsedNodes.lastOrNull())) {
                pendingHtmlBreakCount =
                    (pendingHtmlBreakCount + 1).coerceAtMost(MAX_CONSECUTIVE_RENDERED_NEWLINES)
            } else {
                appendHtmlBreakNode(parsedNodes)
            }
            return@collect
        }

        if (blockType == MarkdownProcessorType.HORIZONTAL_RULE) {
            if (pendingHtmlBreakCount > 0) {
                appendHtmlBreakNode(parsedNodes, pendingHtmlBreakCount)
            }
            parsedNodes.add(MarkdownNode(type = blockType, initialContent = "---"))
            pendingHtmlBreakCount = 0
            return@collect
        }

        if (blockType == MarkdownProcessorType.BLOCK_QUOTE) {
            val quoteContent = StringBuilder()
            blockGroup.stream.collect(quoteContent::append)
            if (pendingHtmlBreakCount > 0) {
                appendHtmlBreakNode(parsedNodes, pendingHtmlBreakCount)
            }
            parsedNodes.add(createNestedBlockQuoteNode(quoteContent.toString()))
            pendingHtmlBreakCount = 0
            return@collect
        }

        if (blockType == MarkdownProcessorType.BLOCK_LATEX) {
            if (pendingHtmlBreakCount > 0) {
                appendHtmlBreakNode(parsedNodes, pendingHtmlBreakCount)
            }
            val latexContent = StringBuilder()
            blockGroup.stream.collect(latexContent::append)
            parsedNodes.add(
                MarkdownNode(
                    type = MarkdownProcessorType.BLOCK_LATEX,
                    initialContent = latexContent.toString(),
                )
            )
            pendingHtmlBreakCount = 0
            return@collect
        }

        val isProtectedInlineCode = blockType == MarkdownProcessorType.INLINE_CODE
        val tempBlockType =
            if (isProtectedInlineCode) {
                MarkdownProcessorType.PLAIN_TEXT
            } else {
                blockType
            }

        val isInlineContainer =
            tempBlockType != MarkdownProcessorType.CODE_BLOCK &&
                tempBlockType != MarkdownProcessorType.TABLE &&
                tempBlockType != MarkdownProcessorType.XML_BLOCK

        val mergeWithPrevious =
            tempBlockType == MarkdownProcessorType.PLAIN_TEXT &&
                canMergeWithHtmlBreak(parsedNodes.lastOrNull())

        if (pendingHtmlBreakCount > 0 && !mergeWithPrevious) {
            appendHtmlBreakNode(parsedNodes, pendingHtmlBreakCount)
            pendingHtmlBreakCount = 0
        }

        val newNode =
            if (mergeWithPrevious) {
                parsedNodes.last()
            } else {
                MarkdownNode(type = tempBlockType).also { parsedNodes.add(it) }
            }
        if (isProtectedInlineCode) {
            val rawCode = StringBuilder()
            blockGroup.stream.collect(rawCode::append)
            val codeContent = stripMarkdownInlineCodeDelimiters(rawCode.toString())
            var codeNode: MarkdownNode? = null
            appendInlineChunk(
                parentNode = newNode,
                getOrCreateChildNode = {
                    codeNode
                        ?: MarkdownNode(
                            type = MarkdownProcessorType.INLINE_CODE
                        ).also {
                            codeNode = it
                            newNode.children.add(it)
                        }
                },
                chunk = codeContent,
                pendingLineBreakState = PendingLineBreakState(count = pendingHtmlBreakCount),
            )
        } else if (isInlineContainer) {
            val blockTextBuilder = StringBuilder()
            blockGroup.stream.collect { s ->
                blockTextBuilder.append(s)
            }
            val blockText = blockTextBuilder.toString()

            var pendingLineBreakState = PendingLineBreakState(count = pendingHtmlBreakCount)

            stream { emit(blockText) }.nativeMarkdownSplitByInline().collect inlineGroupCollect@ { inlineGroup ->
                val originalInlineType = inlineGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT
                if (originalInlineType == MarkdownProcessorType.INLINE_CODE) {
                    val rawCode = StringBuilder()
                    inlineGroup.stream.collect(rawCode::append)
                    val codeContent =
                        stripMarkdownInlineCodeDelimiters(rawCode.toString())
                    var codeNode: MarkdownNode? = null
                    pendingLineBreakState =
                        appendInlineChunk(
                            parentNode = newNode,
                            getOrCreateChildNode = {
                                codeNode
                                    ?: MarkdownNode(
                                        type = MarkdownProcessorType.INLINE_CODE
                                    ).also {
                                        codeNode = it
                                        newNode.children.add(it)
                                    }
                            },
                            chunk = codeContent,
                            pendingLineBreakState = pendingLineBreakState,
                        )
                    return@inlineGroupCollect
                }
                val isInlineLatex = originalInlineType == MarkdownProcessorType.INLINE_LATEX
                val tempInlineType =
                    if (isInlineLatex) MarkdownProcessorType.PLAIN_TEXT else originalInlineType

                var childNode: MarkdownNode? = null

                inlineGroup.stream.collect { chunk ->
                    pendingLineBreakState =
                        appendInlineChunk(
                            parentNode = newNode,
                            getOrCreateChildNode = {
                                childNode
                                    ?: if (
                                        mergeWithPrevious &&
                                            tempInlineType == MarkdownProcessorType.PLAIN_TEXT &&
                                            newNode.children.lastOrNull()?.type == MarkdownProcessorType.PLAIN_TEXT
                                    ) {
                                        newNode.children.last().also { childNode = it }
                                    } else {
                                        MarkdownNode(type = tempInlineType).also {
                                            childNode = it
                                            newNode.children.add(it)
                                        }
                                    }
                            },
                            chunk = chunk,
                            pendingLineBreakState = pendingLineBreakState,
                        )
                }

                if (isInlineLatex && childNode != null) {
                    val latexContent = childNode.content.toString()
                    val latexChildNode =
                        MarkdownNode(type = MarkdownProcessorType.INLINE_LATEX, initialContent = latexContent)
                    val childIndex = newNode.children.lastIndexOf(childNode)
                    if (childIndex != -1) {
                        newNode.children[childIndex] = latexChildNode
                    }
                }

                if (childNode != null &&
                    childNode.content.toString().trimAll().isEmpty() &&
                    originalInlineType == MarkdownProcessorType.PLAIN_TEXT
                ) {
                    val lastIndex = newNode.children.lastIndex
                    if (lastIndex >= 0 && newNode.children[lastIndex] == childNode) {
                        newNode.children.removeAt(lastIndex)
                    }
                }
            }
        } else {
            blockGroup.stream.collect { contentChunk ->
                newNode.content + contentChunk
            }
        }

        pendingHtmlBreakCount = 0
    }
    return parsedNodes
}

/**
 * Block quotes are containers, not terminal text nodes. Their content must pass through the same
 * block parser again so a display formula inside a quote remains a BLOCK_LATEX child instead of
 * being reduced to plain text by the top-level inline-only path.
 */
private suspend fun createNestedBlockQuoteNode(content: String): MarkdownNode {
    val node = MarkdownNode(
        type = MarkdownProcessorType.BLOCK_QUOTE,
        initialContent = content,
    )
    node.children.addAll(parseMarkdownToNodes(content))
    return node
}

/** 高性能静态Markdown渲染组件 接受一个完整的字符串，一次性解析和渲染，适用于静态内容显示。 */
@Composable
fun StreamMarkdownRenderer(
        content: String,
        modifier: Modifier = Modifier,
        textColor: Color = LocalContentColor.current,
        fontSize: TextUnit = Unspecified,
        backgroundColor: Color = MaterialTheme.colorScheme.surface,
        onLinkClick: ((String) -> Unit)? = null,
        xmlRenderer: XmlContentRenderer = remember { DefaultXmlRenderer() },
        nodeGrouper: MarkdownNodeGrouper = NoopMarkdownNodeGrouper,
        state: StreamMarkdownRendererState? = null,
        enableDialogs: Boolean = true,
        fillMaxWidth: Boolean = true,
) {
    // 使用传入的state或创建新的state
    val rendererState = state ?: remember(content) { StreamMarkdownRendererState() }
    
    // 使用流式版本相同的渲染器ID生成逻辑
    val rendererId = remember(content, rendererState) {
        val id = "static-renderer-${content.hashCode()}"
        rendererState.updateRendererId(id)
        id
    }

    val renderNodes = rendererState.renderNodes
    val nodeAnimationStates = rendererState.nodeAnimationStates
    val xmlNodeStreams = rendererState.xmlNodeStreams

    LaunchedEffect(content, rendererState) {
        if (rendererState.isStaticSynchronized(content)) return@LaunchedEffect
        rendererState.detachForStaticReload()
        try {
            // 只缓存不可变节点。哈希、解析、递归转换和缓存计费都不占用主线程。
            // 解析期间保留先前已渲染节点，彻底消除静态重解析与流转静态时的空白闪烁。
            val stable = withContext(Dispatchers.Default) {
                if (content.isEmpty()) {
                    emptyList()
                } else {
                    MarkdownNodeCache.get(content) ?: run {
                        val context = currentCoroutineContext()
                        parseMarkdownToNodes(content).map { node ->
                            context.ensureActive()
                            node.toStableNode()
                        }.also { MarkdownNodeCache.put(content, it) }
                    }
                }
            }
            rendererState.commitStaticNodes(content, stable)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "【静态渲染】解析Markdown内容出错: ${e.message}", e)
        }
    }

    // 渲染Markdown内容 - 使用统一的Canvas渲染器
    val visibilityStateResolver = remember(rendererState) { rendererState::visibilityStateFor }
    MarkdownDocument(modifier) {
        CompositionLocalProvider(LocalMarkdownRenderMode provides MarkdownRenderMode.STATIC) {
            key(rendererId) {
                UnifiedMarkdownCanvas(
                    nodes = rendererState.renderNodesSnapshot,
                    renderVersion = rendererState.renderVersion,
                    rendererId = rendererId,
                    visibilityStateResolver = visibilityStateResolver,
                    textColor = textColor,
                    fontSize = fontSize,
                    onLinkClick = onLinkClick,
                    xmlRenderer = xmlRenderer,
                    xmlStreamsByIndex = xmlNodeStreams,
                    nodeGrouper = nodeGrouper,
                    enableDialogs = enableDialogs,
                    modifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier,
                    fillMaxWidth = fillMaxWidth,
                )
            }
        }
    }
}

/**
 * 统一的Markdown Canvas渲染器
 * 真正在一个大Canvas中批量绘制所有节点
 * 
 * 优势：
 * - 使用单个Canvas绘制所有内容，大幅减少Composable数量
 * - 批量绘制，避免为每个节点创建独立的组件
 * - 更高效的流式渲染体验
 * - 只有复杂组件（代码块、表格等）才单独渲染
 */
/**
 * 独立的动画节点组件 - 隔离 alpha 动画状态，避免触发父组件重组
 * 
 * 关键优化：
 * - alpha 动画状态被隔离在这个组件内部
 * - 动画状态变化不会触发外部 Column 重组
 * - 使用 graphicsLayer 避免触发内容重组
 */
@Composable
private fun AnimatedNode(
    nodeKey: String,
    node: MarkdownNodeStable,
    index: Int,
    visibilityState: State<Boolean>,
    textColor: Color,
    fontSize: TextUnit,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    xmlStream: Stream<String>?,
    enableDialogs: Boolean,
    fillMaxWidth: Boolean,
    isLastNode: Boolean = false
) {
    // 仅在叶节点内读取该节点专属的可见性 State，避免单个节点 16ms 淡入完成时使整张 Canvas 重组。
    val isVisible by visibilityState
    val reducedMotion = rememberKiyoriReducedMotion()
    val alpha by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "fadeIn-$nodeKey"
    )
    // 使用 graphicsLayer 代替 alpha modifier
    // graphicsLayer 只影响绘制层，不会触发内容的 recompose
    // CanvasMarkdownNodeRenderer 内部已经使用 key 来控制重组
    Box(modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
        // 所有节点都使用CanvasMarkdownNodeRenderer
        // 它内部已经实现了Canvas绘制优化和基于内容长度的 key 控制
        CanvasMarkdownNodeRenderer(
            nodeKey = nodeKey,
            node = node,
            textColor = textColor,
            fontSize = fontSize,
            modifier = Modifier,
            onLinkClick = onLinkClick,
            index = index,
            xmlRenderer = xmlRenderer,
            xmlStream = xmlStream,
            enableDialogs = enableDialogs,
            fillMaxWidth = fillMaxWidth,
            isLastNode = isLastNode
        )
    }
}

@Composable
private fun AnimatedGroupNode(
    group: MarkdownGroupedItem.Group,
    nodes: MarkdownNodeSnapshotList,
    rendererId: String,
    visibilityState: State<Boolean>,
    isLastNode: Boolean,
    modifier: Modifier,
    textColor: Color,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    xmlStreamResolver: (Int) -> Stream<String>?,
    nodeGrouper: MarkdownNodeGrouper,
    fillMaxWidth: Boolean,
    fontSize: TextUnit,
) {
    val isVisible by visibilityState
    nodeGrouper.RenderGroup(
        group = group,
        nodes = nodes,
        rendererId = rendererId,
        isVisible = isVisible,
        isLastNode = isLastNode,
        modifier = modifier,
        textColor = textColor,
        onLinkClick = onLinkClick,
        xmlRenderer = xmlRenderer,
        xmlStreamResolver = xmlStreamResolver,
        fillMaxWidth = fillMaxWidth,
        fontSize = fontSize,
    )
}

@Composable
private fun UnifiedMarkdownCanvas(
    nodes: MarkdownNodeSnapshotList,
    renderVersion: Long,
    rendererId: String,
    visibilityStateResolver: (String) -> State<Boolean>,
    textColor: Color,
    fontSize: TextUnit,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    xmlStreamsByIndex: Map<Int, Stream<String>>,
    nodeGrouper: MarkdownNodeGrouper,
    enableDialogs: Boolean,
    modifier: Modifier = Modifier,
    fillMaxWidth: Boolean = true,
) {
    val lastRenderableIndex = remember(renderVersion, nodes) {
        val idx = nodes.indexOfLast { it.content.isNotEmpty() || it.children.isNotEmpty() }
        if (idx >= 0) idx else nodes.lastIndex
    }

    fun nodeKeyForIndex(index: Int): String {
        val stableId = nodes.getOrNull(index)?.stableId ?: index.toLong()
        return if (rendererId.startsWith("static-")) {
            "static-node-$rendererId-$stableId"
        } else {
            "node-$rendererId-$stableId"
        }
    }

    // MarkdownNodeSnapshotList 使用 O(1) 引用相等，结合 renderVersion 与 derivedStateOf
    // 既消除每 200ms O(N*L) 深度字符串 equals，又能即时响应外部对 renderNodes 的直接变更。
    val groupedItems = remember(renderVersion, nodes, rendererId, nodeGrouper) {
        nodeGrouper.group(nodes, rendererId)
    }
    Column(modifier = modifier) {
        groupedItems.forEach { item ->
            when (item) {
                is MarkdownGroupedItem.Single -> {
                    val index = item.index
                    val node = nodes.getOrNull(index) ?: return@forEach
                    val nodeKey = nodeKeyForIndex(index)
                    key(nodeKey) {
                        AnimatedNode(
                            nodeKey = nodeKey,
                            node = node,
                            index = index,
                            visibilityState = visibilityStateResolver(nodeKey),
                            textColor = textColor,
                            fontSize = fontSize,
                            onLinkClick = onLinkClick,
                            xmlRenderer = xmlRenderer,
                            xmlStream = xmlStreamsByIndex[index],
                            enableDialogs = enableDialogs,
                            fillMaxWidth = fillMaxWidth,
                            isLastNode = index == lastRenderableIndex,
                        )
                    }
                }

                is MarkdownGroupedItem.Group -> {
                    val groupStableId = nodes.getOrNull(item.startIndex)?.stableId ?: item.startIndex.toLong()
                    val groupKey = "group-$rendererId-${item.stableKey}-$groupStableId"
                    val firstNodeKey = nodeKeyForIndex(item.startIndex)
                    key(groupKey) {
                        AnimatedGroupNode(
                            group = item,
                            nodes = nodes,
                            rendererId = rendererId,
                            visibilityState = visibilityStateResolver(firstNodeKey),
                            isLastNode = item.endIndexInclusive == lastRenderableIndex,
                            modifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier,
                            textColor = textColor,
                            onLinkClick = onLinkClick,
                            xmlRenderer = xmlRenderer,
                            xmlStreamResolver = { idx -> xmlStreamsByIndex[idx] },
                            nodeGrouper = nodeGrouper,
                            fillMaxWidth = fillMaxWidth,
                            fontSize = fontSize,
                        )
                    }
                }
            }
        }
    }
}

/** 批量节点更新器 - 负责将原始节点列表的更新批量应用到渲染节点列表 */
internal class BatchNodeUpdater(
        private val nodes: SnapshotStateList<MarkdownNode>,
        private val renderNodes: SnapshotStateList<MarkdownNodeStable>,
        private val conversionCache: MutableMap<Long, Pair<Int, MarkdownNodeStable>>,
        private val nodeAnimationStates: MutableMap<String, Boolean>,
        private val xmlNodeStreams: MutableMap<Int, Stream<String>>,
        private val rendererId: String,
        private val scope: CoroutineScope,
        private val canPublish: () -> Boolean = { true },
) {
    private val coordinator =
        RenderBatchCoordinator(
            scope = scope,
            intervalMs = RENDER_INTERVAL_MS,
            onFlush = ::performBatchUpdate,
        )

    private var dirtyFrom = Int.MAX_VALUE

    fun requestUpdate() {
        // Streaming only appends or extends the current block. An explicit structural edit below
        // can widen this range, including a same-length replacement of an earlier node.
        dirtyFrom = minOf(dirtyFrom, nodes.lastIndex.coerceAtLeast(0))
        coordinator.requestUpdate()
    }

    fun finish() {
        coordinator.cancelPending()
        if (dirtyFrom != Int.MAX_VALUE || nodes.size != renderNodes.size) performBatchUpdate()
    }

    fun requestStructuralUpdate(nodeIndex: Int) {
        // 类型或子节点变化可能保持相同内容长度，必须主动清理这一节点的稳定对象缓存。
        dirtyFrom = minOf(dirtyFrom, nodeIndex.coerceAtLeast(0))
        nodes.getOrNull(nodeIndex)?.stableId?.let(conversionCache::remove)
        requestUpdate()
    }

    fun appendBlockChunk(node: MarkdownNode, contentChunk: String) {
        node.content + contentChunk
        requestUpdate()
    }

    private fun performBatchUpdate() {
        if (!canPublish()) return
        val first = minOf(dirtyFrom, renderNodes.size, nodes.size)
        dirtyFrom = Int.MAX_VALUE
        synchronizeRenderNodes(
            first,
            nodes,
            renderNodes,
            conversionCache,
            nodeAnimationStates,
            xmlNodeStreams,
            rendererId,
            scope
        )
    }
}

/** 同步渲染节点 - 确保所有节点都被渲染 在流处理完成或出现异常时调用，确保最终状态一致 */
private fun synchronizeRenderNodes(
    first: Int,
    nodes: SnapshotStateList<MarkdownNode>,
    renderNodes: SnapshotStateList<MarkdownNodeStable>,
    conversionCache: MutableMap<Long, Pair<Int, MarkdownNodeStable>>,
    nodeAnimationStates: MutableMap<String, Boolean>,
    xmlNodeStreams: MutableMap<Int, Stream<String>>,
    rendererId: String,
    scope: CoroutineScope
) {
    val keysToAnimate = mutableListOf<String>()

    // 1. 更新现有节点并添加新节点
    val shrunk = renderNodes.size > nodes.size
    for (i in first until nodes.size) {
        val sourceNode = nodes[i]
        val stableNode = sourceNode.toStableNode()
        val previous = renderNodes.getOrNull(i)
        if (previous === stableNode) continue
        if (previous != null && previous.stableId != stableNode.stableId) {
            conversionCache.remove(previous.stableId)
            nodeAnimationStates.remove("node-$rendererId-${previous.stableId}")
        }
        conversionCache[sourceNode.stableId] = sourceNode.content.length to stableNode
        if (previous != null) {
            renderNodes[i] = stableNode
        } else {
            renderNodes.add(stableNode)
            val nodeKey = "node-$rendererId-${sourceNode.stableId}"
            nodeAnimationStates[nodeKey] = false
            keysToAnimate.add(nodeKey)
        }
    }

    if (shrunk) {
        while (renderNodes.size > nodes.size) {
            val removed = renderNodes.removeAt(renderNodes.lastIndex)
            conversionCache.remove(removed.stableId)
            nodeAnimationStates.remove("node-$rendererId-${removed.stableId}")
        }
        xmlNodeStreams.keys.filter { it !in nodes.indices }.forEach(xmlNodeStreams::remove)
    }

    if (keysToAnimate.isNotEmpty()) {
        scope.launch {
            // 等待下一帧，让 isVisible = false 的状态先生效
            delay(16.milliseconds)
            keysToAnimate.forEach { key ->
                // 检查以防万一节点在此期间被移除
                if (nodeAnimationStates.containsKey(key)) {
                    nodeAnimationStates[key] = true
                }
            }
        }
    }
}

/** 从链接Markdown中提取链接文本 例如：从 [链接文本](https://example.com) 中提取 "链接文本" */
internal fun extractLinkText(linkContent: String): String {
    val startBracket = linkContent.indexOf('[')
    val endBracket = linkContent.indexOf(']')
    val result =
            if (startBracket != -1 && endBracket != -1 && startBracket < endBracket) {
                linkContent.substring(startBracket + 1, endBracket)
            } else {
                linkContent
            }
    return result
}

/** 从链接Markdown中提取链接URL 例如：从 [链接文本](https://example.com) 中提取 "https://example.com" */
internal fun extractLinkUrl(linkContent: String): String {
    val startParenthesis = linkContent.indexOf('(')
    val endParenthesis = linkContent.indexOf(')')
    val result =
            if (startParenthesis != -1 && endParenthesis != -1 && startParenthesis < endParenthesis
            ) {
                linkContent.substring(startParenthesis + 1, endParenthesis)
            } else {
                ""
            }
    return result
}
