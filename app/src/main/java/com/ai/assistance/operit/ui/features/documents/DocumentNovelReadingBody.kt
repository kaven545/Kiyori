package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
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

/** 布局派生数据仅在翻页时读取，不是第二个阅读位置，也不随每帧测量触发重组。 */
internal class DocumentReadingPageGeometry {
    private val blocks = mutableMapOf<Any, Pair<LayoutCoordinates, TextLayoutResult>>()
    private val readySections = mutableSetOf<Int>()
    fun ready(section: Int) { readySections.add(section) }
    fun forget(section: Int) { readySections.remove(section) }
    fun isReady(section: Int): Boolean = section in readySections
    var revision by mutableIntStateOf(0); private set
    fun update(key: Any, coordinates: LayoutCoordinates, layout: TextLayoutResult) {
        val previous = blocks.put(key, coordinates to layout)
        // 滚动只改变坐标，不改变行几何；逐像素发 Compose 状态会反复重启定位并拖慢滚动。
        if (previous == null || previous.second != layout) revision++
    }
    fun remove(key: Any) { if (blocks.remove(key) != null) revision++ }
    private fun lines(): List<DocumentNovelPageLine> = buildList {
        revision // 绘制读此代际，异步正文/字体完成测量后主动刷新完整行裁切。
        for ((coordinates, layout) in blocks.values) {
            if (!coordinates.isAttached) continue
            val origin = coordinates.positionInWindow().y
            for (line in 0 until layout.lineCount) {
                if (layout.getLineEnd(line, visibleEnd = true) <= layout.getLineStart(line) ||
                    layout.getLineBottom(line) <= layout.getLineTop(line)) continue
                add(DocumentNovelPageLine(origin + layout.getLineTop(line), origin + layout.getLineBottom(line)))
            }
        }
    }
    fun alignmentOffset(top: Float, direction: Int = 1): Float =
        (if (direction > 0) documentNovelPageAlignmentOffset(top, lines())
        else documentNovelPreviousPageAlignmentOffset(top, lines())) ?: 0f
    fun nextLineDistance(top: Float, bottom: Float): Float? =
        documentNovelPageForwardOffset(top, bottom, lines(), Float.NaN).takeIf { it.isFinite() }
    fun nextDistance(top: Float, bottom: Float, fallback: Float): Float {
        return nextLineDistance(top, bottom) ?: fallback
    }
    fun previousDistance(top: Float, bottom: Float, fallback: Float): Float =
        documentNovelPageBackwardOffset(top, bottom, lines(), fallback)
    fun visibleBounds(top: Float, bottom: Float): Pair<Float, Float> = documentNovelPageVisibleBounds(top, bottom, lines())
    fun hasLineAfter(bottom: Float): Boolean = lines().any { it.bottom > bottom + .5f }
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
    val measurer = rememberTextMeasurer(cacheSize = 256)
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
                    scroll.scrollBy(node.positionInWindow().y + measured.getLineTop(line) - viewportTop)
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
                            if (top <= viewportTop && top + measured.size.height > viewportTop) {
                                val line = measured.getLineForVerticalPosition(viewportTop - top)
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
