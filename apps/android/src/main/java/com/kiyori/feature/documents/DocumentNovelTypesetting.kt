package com.kiyori.feature.documents

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * ParagraphStyle 的区间自身会创建段落。自然段分隔符不能再使用正文行高，也不能在正文
 * 区间结尾排出额外空行。保留换行用于复制和源坐标，仅分隔符的两条空布局行分摊段距。
 */
internal fun documentNovelAnnotatedBlock(block: DocumentNovelTextBlock, gap: TextUnit): AnnotatedString =
    buildAnnotatedString {
        append(block.text)
        if (gap.value == 0f) {
            // 一份样式覆盖全部自然段，换行由 Android 自然断段，零段距不创建任何空 Paragraph。
            addStyle(ParagraphStyle(textIndent = TextIndent.None), 0, length)
            return@buildAnnotatedString
        }
        block.paragraphs.forEach { paragraph ->
            // 正文样式不含换行，避免段落结尾再创建一行正文高度的空白。
            addStyle(ParagraphStyle(textIndent = TextIndent.None),
                paragraph.start, paragraph.end)
            if (block.text.getOrNull(paragraph.end) == '\n') {
                // 单个换行在 Android Paragraph 中产生两条空行；总高度必须恰为 gap，零时均为零。
                addStyle(ParagraphStyle(lineHeight = (gap.value / 2f).sp, textIndent = TextIndent.None,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)), paragraph.end, paragraph.end + 1)
                addStyle(SpanStyle(fontSize = if (gap.value == 0f) 0.sp else 0.01.sp), paragraph.end, paragraph.end + 1)
            }
        }
    }

/** Legado 的段末短行不拉伸；物理分块的末行仍属于段中，不能误当成段落结束。 */
internal fun documentNovelLineNeedsJustification(block: DocumentNovelTextBlock, start: Int, end: Int): Boolean {
    if (end <= start) return false
    val paragraph = block.paragraphs.firstOrNull { start >= it.start && start < it.end } ?: return false
    return end < paragraph.end || !paragraph.last
}

/**
 * Android 8 起的按词对齐不能伸展没有空格的中文。参照 Legado 的剩余行宽分配，
 * 在平台完成断行/字形塑形后，仅对无词间空格的段中行补字距。仍交给同一个 Text 绘制和选择，
 * 不叠加 Canvas、伪空格或第二套命中坐标；搜索、复制、朗读均使用原来的字符映射。
 */
internal fun documentNovelJustifiedText(
    block: DocumentNovelTextBlock,
    text: AnnotatedString,
    style: TextStyle,
    width: Int,
    measurer: TextMeasurer,
): AnnotatedString {
    if (width <= 0 || text.isEmpty()) return text
    val natural = measurer.measure(text, style.copy(textAlign = TextAlign.Start), constraints = Constraints(maxWidth = width))
    val adjusted = AnnotatedString.Builder()
    // 已逐行补字距的中文段落不能再交给旧 Android 的 Justify，后者会重复加上首行缩进。
    adjusted.append(text.text)
    text.spanStyles.forEach { adjusted.addStyle(it.item, it.start, it.end) }
    text.paragraphStyles.forEach { range ->
        // 一份样式可以覆盖多个自然段；换行和显示缩进不是西文词间空格。
        val chinese = text.text.substring(range.start, range.end).none { it.isWhitespace() && it != '\n' && it != '\u3000' }
        adjusted.addStyle(if (chinese) range.item.copy(textAlign = TextAlign.Start) else range.item, range.start, range.end)
    }
    val graphemes = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT).apply { setText(text.text) }
    data class Spacing(val start: Int, val end: Int, val lastCluster: Int, var value: Float)
    val spaces = ArrayList<Spacing>()
    for (line in 0 until natural.lineCount) {
        var start = natural.getLineStart(line)
        val end = natural.getLineEnd(line, visibleEnd = true)
        while (start < end && text[start] == '\u3000') start++
        if (!documentNovelLineNeedsJustification(block, start, end)) continue
        val value = text.text.substring(start, end)
        val lastCluster = graphemes.preceding(end)
        // 西文词间空格由平台 Justify 处理，避免把单词内部拉散；单字无可分配的间隙。
        if (value.codePointCount(0, value.length) < 2 || value.any { it.isWhitespace() }) continue
        val available = width - natural.getHorizontalPosition(start, usePrimaryDirection = true)
        val base = style.letterSpacing.value
        val lineStyle = style.copy(textAlign = TextAlign.Start, textIndent = TextIndent.None)
        fun advance(spacing: Float): Float {
            // 必须在原行的缩进和 span 边界下测量。单独量正文再加缩进，在 API35 会因
            // span 首尾半字距裁剪不同而把最后一个字挤到下一行。
            val lineStart = natural.getLineStart(line)
            val sample = buildAnnotatedString {
                append(text.text.substring(lineStart, end))
                addStyle(SpanStyle(letterSpacing = spacing.em), start - lineStart, length)
                // 末字之后没有字间隙。显式恢复末字字距，避免组合字形行把尾部半字距计入断行宽度。
                addStyle(SpanStyle(letterSpacing = base.em), lastCluster - lineStart, length)
            }
            return measurer.measure(sample, lineStyle, softWrap = false).getLineRight(0) -
                natural.getHorizontalPosition(start, usePrimaryDirection = true)
        }
        val original = advance(base)
        if (available - original < 0.1f) continue
        // 用同一字体实测字距的增量，兼容字体回退、代理项与组合字形；不按 UTF-16 长度猜字数。
        val step = .01f
        val slope = (advance(base + step) - original) / step
        if (!slope.isFinite() || slope <= 0f) continue
        var spacing = base + (available - original - .05f) / slope
        // 预留亚像素余量，避免浮点舍入把末字挤到下一行；再以实际塑形宽度校正一次。
        spacing += (available - advance(spacing) - .05f) / slope
        if (spacing.isFinite() && spacing > base) spaces += Spacing(start, end, lastCluster, spacing)
    }
    val baseText = adjusted.toAnnotatedString()
    fun buildFull() = AnnotatedString.Builder(baseText).apply {
        spaces.forEach {
            addStyle(SpanStyle(letterSpacing = it.value.em), it.start, it.end)
            addStyle(SpanStyle(letterSpacing = style.letterSpacing), it.lastCluster, it.end)
        }
    }.toAnnotatedString()
    var result = buildFull()
    val measured = measurer.measure(result, style, constraints = Constraints(maxWidth = width))
    // 按自然段局部校正溢出行：Android StaticLayout 逐段独立塑形与断行，仅重测当前段落
    // 即可得到与整块等价的断行结果，避免多段长文在 API 35 上触发 O(N^2) 整块重复排版卡顿。
    val spacesByParagraph = spaces.groupBy { sp ->
        block.paragraphs.indexOfFirst { sp.start >= it.start && sp.start < it.end }
    }
    var adjustedAny = false
    for ((paraIndex, paraSpaces) in spacesByParagraph) {
        val mismatched = paraSpaces.filter { sp ->
            val line = measured.getLineForOffset(sp.start)
            measured.getLineForOffset(sp.end - 1) != line || kotlin.math.abs(measured.getLineRight(line) - width) >= 1f
        }
        if (mismatched.isEmpty()) continue
        val paragraph = block.paragraphs.getOrNull(paraIndex)
        if (paragraph == null) continue
        val pStart = paragraph.start
        val pEnd = paragraph.end
        val paraBase = baseText.subSequence(pStart, pEnd)
        fun buildParagraph() = AnnotatedString.Builder(paraBase).apply {
            paraSpaces.forEach { sp ->
                addStyle(SpanStyle(letterSpacing = sp.value.em), sp.start - pStart, sp.end - pStart)
                addStyle(SpanStyle(letterSpacing = style.letterSpacing), sp.lastCluster - pStart, sp.end - pStart)
            }
        }.toAnnotatedString()
        for (spacing in mismatched) {
            val localStart = spacing.start - pStart
            val localEnd = spacing.end - pStart
            var low = style.letterSpacing.value
            var high = spacing.value + .1f
            repeat(12) {
                spacing.value = (low + high) / 2f
                val candidate = measurer.measure(buildParagraph(), style, constraints = Constraints(maxWidth = width))
                val row = candidate.getLineForOffset(localStart)
                if (candidate.getLineForOffset(localEnd - 1) == row && candidate.getLineRight(row) <= width - .02f)
                    low = spacing.value else high = spacing.value
            }
            spacing.value = low
            adjustedAny = true
        }
    }
    if (adjustedAny) result = buildFull()
    return result
}
