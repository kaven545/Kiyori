package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 布局派生数据仅在翻页时读取，不是第二个阅读位置，也不随每帧测量触发重组。 */
internal class DocumentReadingPageGeometry {
    private class Block(var coordinates: LayoutCoordinates, val layout: TextLayoutResult) {
        val lines = (0 until layout.lineCount).mapNotNull { line ->
            if (layout.getLineEnd(line, visibleEnd = true) <= layout.getLineStart(line) ||
                layout.getLineBottom(line) <= layout.getLineTop(line)) null
            else DocumentNovelPageLine(layout.getLineTop(line), layout.getLineBottom(line))
        }
    }
    private val blocks = mutableMapOf<Any, Block>()
    private val images = mutableMapOf<Int, LayoutCoordinates>()
    private val readySections = mutableSetOf<Int>()
    fun ready(section: Int) { readySections.add(section) }
    fun forget(section: Int) { readySections.remove(section); if (images.remove(section) != null) revision++ }
    fun image(section: Int, coordinates: LayoutCoordinates) {
        if (images.put(section, coordinates) == null) revision++
        ready(section)
    }
    fun isReady(section: Int): Boolean = section in readySections
    var revision by mutableIntStateOf(0); private set
    fun update(key: Any, coordinates: LayoutCoordinates, layout: TextLayoutResult) {
        val previous = blocks[key]
        // 滚动只改变坐标，不改变行几何；逐像素发 Compose 状态会反复重启定位并拖慢滚动。
        if (previous == null || previous.layout != layout) {
            blocks[key] = Block(coordinates, layout)
            revision++
        } else previous.coordinates = coordinates
    }
    fun remove(key: Any) { if (blocks.remove(key) != null) revision++ }
    private fun lines(): List<DocumentNovelPageLine> = buildList {
        revision // 绘制读此代际，异步正文/字体完成测量后主动刷新完整行裁切。
        for (block in blocks.values) {
            val coordinates = block.coordinates
            if (!coordinates.isAttached) continue
            val origin = coordinates.positionInWindow().y
            block.lines.forEach { add(DocumentNovelPageLine(origin + it.top, origin + it.bottom)) }
        }
        for (coordinates in images.values) if (coordinates.isAttached) {
            val top = coordinates.positionInWindow().y
            add(DocumentNovelPageLine(top, top + coordinates.size.height, image = true))
        }
    }
    fun alignmentOffset(top: Float, direction: Int = 1): Float =
        (if (direction > 0) documentNovelPageAlignmentOffset(top, lines())
        else documentNovelPreviousPageAlignmentOffset(top, lines())) ?: 0f
    fun nextLineDistance(top: Float, bottom: Float): Float? =
        documentNovelPageForwardOffset(top, bottom, lines(), Float.NaN).takeIf { it.isFinite() }
    fun previousDistance(top: Float, bottom: Float, fallback: Float): Float =
        documentNovelPageBackwardOffset(top, bottom, lines(), fallback)
    fun visibleBounds(top: Float, bottom: Float): Pair<Float, Float> = documentNovelPageVisibleBounds(top, bottom, lines())
    fun hasLineAfter(bottom: Float): Boolean = lines().any { it.bottom > bottom + DOCUMENT_PAGE_PIXEL_TOLERANCE }
}

@Composable
internal fun DocumentNovelReadingBody(workspace: DocumentWorkspace, text: String, section: DocumentSection?,
    sectionIndex: Int, search: DocumentSearch?, narrationRange: IntRange?, paper: DocumentPaperColors,
    target: DocumentReadingTarget?, onNavigationFinished: (DocumentReadingTarget) -> Unit,
    viewportTop: Float, onVisibleCharacter: (Int) -> Unit, geometry: DocumentReadingPageGeometry, scroll: LazyListState) {
    val sourceBlocks = remember(text, section, workspace.editorPreferences.novel.paragraphSpacing, workspace.editorPreferences.novel.indent) {
        documentNovelTextBlocks(text, section?.title?.takeIf { section.chapterStart }, workspace.editorPreferences.novel.paragraphSpacing,
            startsMidParagraph = section?.startsMidParagraph == true, endsMidParagraph = section?.endsMidParagraph == true,
            indent = workspace.editorPreferences.novel.indent)
    }
    val prefs = workspace.editorPreferences
    val chineseMode = prefs.novel.chineseMode
    var conversionError by remember(sourceBlocks, chineseMode) { mutableStateOf<String?>(null) }
    val converted by key(sourceBlocks, chineseMode) { produceState<List<DocumentNovelTextBlock>?>(null) {
        try {
            value = if (chineseMode == 0) sourceBlocks else withContext(Dispatchers.Default) { sourceBlocks.map { it.convertChinese(chineseMode) } }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { conversionError = "简繁转换失败（${failure.javaClass.simpleName}），可在界面设置切回原文。" }
    } }
    conversionError?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        return
    }
    val blocks = if (chineseMode == 0) sourceBlocks else converted ?: return
    // 默认两端对齐；保留已有偏好开关。TextIndent 单独控制段首，原文及坐标不变。
    val style = documentNovelTextStyle(prefs.novel).copy(
        textAlign = if (prefs.justify) TextAlign.Justify else TextAlign.Start)
    val gap = documentNovelParagraphGap(prefs.novel)
    val gapHeight = with(LocalDensity.current) { gap.toSp() }
    val matches = remember(text, search) { search?.let { findDocumentMatches(text, it).matches }.orEmpty() }
    val matchColor = MaterialTheme.colorScheme.tertiaryContainer
    val narrationColor = Color(paper.text).copy(alpha = .18f)
    // 每个正文分片已有 remember(typeset)；重复保留 256 份原生排版会随相邻分片成倍驻留。
    val measurer = rememberTextMeasurer(cacheSize = 8)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val width = constraints.maxWidth
    DisposableEffect(geometry, sectionIndex, blocks, style, width) {
        onDispose { geometry.forget(sectionIndex) }
    }
    Column(Modifier.onGloballyPositioned { geometry.ready(sectionIndex) }) {
        blocks.forEachIndexed { index, block -> key(block.start) {
            val requester = remember { BringIntoViewRequester() }
            val geometryKey = remember { Any() }
            var layout by remember(block) { mutableStateOf<TextLayoutResult?>(null) }
            var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
            DisposableEffect(geometry, geometryKey) { onDispose { geometry.remove(geometryKey) } }
            fun owns(offset: Int): Boolean = index == blocks.lastIndex || offset < blocks[index + 1].start
            val typeset = remember(block, style, prefs.novel.indent, gapHeight, width, measurer) {
                val annotated = documentNovelAnnotatedBlock(block, gapHeight)
                if (prefs.justify) documentNovelJustifiedText(block, annotated, style, width, measurer) else annotated
            }
            val styled = remember(block, typeset, matches, narrationRange, matchColor, narrationColor) {
                buildAnnotatedString {
                    append(typeset)
                    fun mark(start: Int, end: Int, color: Color) {
                        val a = block.displayOffset(start); val b = block.displayOffset(end)
                        if (a < b) addStyle(SpanStyle(background = color), a, b)
                    }
                    matches.forEach { mark(it.start, it.end, matchColor) }
                    narrationRange?.takeUnless { it.isEmpty() }?.let { mark(it.first, it.last + 1, narrationColor) }
                }
            }
            LaunchedEffect(target, typeset, style, width) {
                if (target?.coordinate != DocumentReadingCoordinate.CHARACTER || target.section != sectionIndex ||
                    (index > 0 && target.offset < block.start) || !owns(target.offset)) return@LaunchedEffect
                try {
                    val measured = snapshotFlow { layout }.first { it?.layoutInput?.text?.text == typeset.text &&
                        it.layoutInput.style.fontSize == style.fontSize && it.layoutInput.style.lineHeight == style.lineHeight }!!
                    val node = snapshotFlow { coordinates }.first { it?.isAttached == true }!!
                    val line = measured.getLineForOffset(block.displayOffset(target.offset))
                    // bringIntoView 只保证目标可见，可能把章内 80% 留在屏底；进度导航要对齐实际视口顶行。
                    val distance = node.positionInWindow().y + measured.getLineTop(line) - viewportTop
                    scroll.scrollToItem(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset + distance.roundToInt())
                    withFrameNanos { }
                    onNavigationFinished(target)
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            }
            LaunchedEffect(narrationRange, styled, style) {
                val offset = narrationRange?.first ?: return@LaunchedEffect
                if ((index > 0 && offset < block.start) || !owns(offset)) return@LaunchedEffect
                val measured = snapshotFlow { layout }.first { it?.layoutInput?.text == styled }!!
                requester.bringIntoView(measured.getCursorRect(block.displayOffset(offset)))
            }
            Text(styled, style = style,
                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                    .onGloballyPositioned { node ->
                        coordinates = node
                        layout?.let { measured ->
                            geometry.update(geometryKey, node, measured)
                            val top = node.positionInWindow().y
                            if (top <= viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE &&
                                top + measured.size.height > viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE) {
                                var line = measured.getLineForVerticalPosition((viewportTop - top).coerceAtLeast(0f))
                                // 与绘制共享取整规则；页首在换行空布局行时，进度/AI/书签指向
                                // 下一实际正文行，不能保留上一个块或上一个物理片段的字符。
                                while (line < measured.lineCount - 1 &&
                                    (measured.getLineBottom(line) <= viewportTop - top + DOCUMENT_PAGE_PIXEL_TOLERANCE ||
                                        measured.getLineEnd(line, true) <= measured.getLineStart(line))) line++
                                onVisibleCharacter(block.sourceOffset(measured.getLineStart(line)))
                            }
                        }
                    }.padding(bottom = if (block.paragraphs.last().last) gap else 0.dp),
                onTextLayout = { measured ->
                    layout = measured
                    coordinates?.takeIf { it.isAttached }?.let { geometry.update(geometryKey, it, measured) }
                })
        } }
    }
    }
}
