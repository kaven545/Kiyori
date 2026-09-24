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
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.flow.first

/** 布局派生数据仅在翻页时读取，不是第二个阅读位置，也不随每帧测量触发重组。 */
internal class DocumentReadingPageGeometry {
    private val blocks = mutableMapOf<Any, Pair<LayoutCoordinates, TextLayoutResult>>()
    fun update(key: Any, coordinates: LayoutCoordinates, layout: TextLayoutResult) { blocks[key] = coordinates to layout }
    fun remove(key: Any) { blocks.remove(key) }
    private fun lines(): List<DocumentNovelPageLine> = buildList {
        for ((coordinates, layout) in blocks.values) {
            if (!coordinates.isAttached) continue
            val origin = coordinates.positionInWindow().y
            for (line in 0 until layout.lineCount) {
                add(DocumentNovelPageLine(origin + layout.getLineTop(line), origin + layout.getLineBottom(line)))
            }
        }
    }
    fun alignmentOffset(top: Float): Float = documentNovelPageAlignmentOffset(top, lines()) ?: 0f
    fun nextLineDistance(top: Float, bottom: Float): Float? =
        documentNovelPageForwardOffset(top, bottom, lines(), Float.NaN).takeIf { it.isFinite() }
    fun nextDistance(top: Float, bottom: Float, fallback: Float): Float {
        return nextLineDistance(top, bottom) ?: fallback
    }
    fun previousDistance(top: Float, bottom: Float, lineHeight: Float, fallback: Float): Float =
        documentNovelPageBackwardOffset(top, bottom, lineHeight, lines(), fallback)
}

@Composable
internal fun DocumentNovelReadingBody(workspace: DocumentWorkspace, text: String, section: DocumentSection?,
    sectionIndex: Int, search: DocumentSearch?, narrationRange: IntRange?, paper: DocumentPaperColors,
    target: DocumentReadingTarget?, onNavigationFinished: (DocumentReadingTarget) -> Unit,
    viewportTop: Float, onVisibleCharacter: (Int) -> Unit, geometry: DocumentReadingPageGeometry, scroll: LazyListState) {
    val blocks = remember(text, section?.title, section?.chapterStart, workspace.editorPreferences.novel.paragraphSpacing) {
        documentNovelTextBlocks(text, section?.title?.takeIf { section.chapterStart }, workspace.editorPreferences.novel.paragraphSpacing)
    }
    val prefs = workspace.editorPreferences
    // 默认两端对齐；保留已有偏好开关。TextIndent 单独控制段首，原文及坐标不变。
    val style = documentNovelTextStyle(prefs.novel).copy(
        textAlign = if (prefs.justify) TextAlign.Justify else TextAlign.Start)
    val gap = documentNovelParagraphGap(prefs.novel)
    val gapHeight = with(LocalDensity.current) { gap.toSp() }
    val matches = remember(text, search) { search?.let { findDocumentMatches(text, it).matches }.orEmpty() }
    val matchColor = MaterialTheme.colorScheme.tertiaryContainer
    val narrationColor = Color(paper.text).copy(alpha = .18f)
    Column {
        blocks.forEachIndexed { index, block -> key(block.start) {
            val requester = remember { BringIntoViewRequester() }
            val geometryKey = remember { Any() }
            var layout by remember(block) { mutableStateOf<TextLayoutResult?>(null) }
            var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
            DisposableEffect(geometry, geometryKey) { onDispose { geometry.remove(geometryKey) } }
            fun owns(offset: Int): Boolean = index == blocks.lastIndex || offset < blocks[index + 1].start
            val styled = remember(block, style, prefs.novel.indent, gapHeight, matches, narrationRange, matchColor, narrationColor) {
                buildAnnotatedString {
                    append(block.text)
                    block.paragraphs.forEach { paragraph ->
                        addStyle(ParagraphStyle(textIndent = TextIndent(firstLine = if (paragraph.first) prefs.novel.indent.em else 0.em)),
                            paragraph.start, paragraph.end)
                        if (prefs.novel.paragraphSpacing > 0 && paragraph.last && paragraph.end + 1 < block.text.length) {
                            // 空段只负责段距。正文行高和源字符映射不受空段高度影响。
                            addStyle(ParagraphStyle(lineHeight = gapHeight), paragraph.end + 1, paragraph.end + 2)
                            addStyle(SpanStyle(fontSize = gapHeight), paragraph.end + 1, paragraph.end + 2)
                        }
                    }
                    fun mark(start: Int, end: Int, color: Color) {
                        val a = block.displayOffset(start); val b = block.displayOffset(end)
                        if (a < b) addStyle(SpanStyle(background = color), a, b)
                    }
                    matches.forEach { mark(it.start, it.end, matchColor) }
                    narrationRange?.takeUnless { it.isEmpty() }?.let { mark(it.first, it.last + 1, narrationColor) }
                }
            }
            LaunchedEffect(target, styled, style) {
                if (target?.coordinate != DocumentReadingCoordinate.CHARACTER || target.section != sectionIndex ||
                    (index > 0 && target.offset < block.start) || !owns(target.offset)) return@LaunchedEffect
                try {
                    val measured = snapshotFlow { layout }.first { it?.layoutInput?.text == styled &&
                        it.layoutInput.style.fontSize == style.fontSize && it.layoutInput.style.lineHeight == style.lineHeight }!!
                    val node = snapshotFlow { coordinates }.first { it?.isAttached == true }!!
                    val line = measured.getLineForOffset(block.displayOffset(target.offset))
                    // bringIntoView 只保证目标可见，可能把章内 80% 留在屏底；进度导航要对齐实际视口顶行。
                    scroll.scrollBy(node.positionInWindow().y + measured.getLineTop(line) - viewportTop)
                    withFrameNanos { }
                } finally { onNavigationFinished(target) }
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
                onTextLayout = { layout = it })
        } }
    }
}
