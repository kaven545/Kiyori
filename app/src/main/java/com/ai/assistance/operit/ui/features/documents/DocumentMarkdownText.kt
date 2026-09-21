package com.ai.assistance.operit.ui.features.documents

import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp

/** 安全投影，不复用会执行工具卡或自动加载远端图片的聊天渲染器。 */
@Composable
internal fun DocumentMarkdownText(projection: DocumentMarkdownProjection, size: Float, lineSpacing: Float,
    source: String, search: DocumentSearch?, narration: IntRange?, narrationTint: Color,
    modifier: Modifier = Modifier, onTextLayout: (TextLayoutResult) -> Unit,
    onLink: (String) -> Unit, displayStart: Int = 0, displayEnd: Int = projection.text.length) {
    val colors = MaterialTheme.colorScheme
    val latestOnLink by rememberUpdatedState(onLink)
    val styled = remember(projection, size, lineSpacing, colors, source, search, narration, narrationTint, displayStart, displayEnd) { buildAnnotatedString {
        append(projection.text.substring(displayStart, displayEnd))
        fun local(offset: Int) = offset.coerceIn(displayStart, displayEnd) - displayStart
        projection.spans.forEach { span ->
            val start = local(span.start)
            val end = local(span.end)
            if (start >= end) return@forEach
            val style = when (span.style) {
                DocumentMarkdownStyle.HEADING -> SpanStyle(fontSize = (size + (7 - span.level) * 1.5f).sp, fontWeight = FontWeight.Bold)
                DocumentMarkdownStyle.CODE, DocumentMarkdownStyle.INLINE_CODE -> SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceContainerHighest)
                DocumentMarkdownStyle.QUOTE -> SpanStyle(fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
                DocumentMarkdownStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                DocumentMarkdownStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                DocumentMarkdownStyle.LINK -> SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)
                DocumentMarkdownStyle.LIST, DocumentMarkdownStyle.FENCE -> SpanStyle()
            }
            addStyle(style, start, end)
            span.target?.let { target ->
                addLink(LinkAnnotation.Clickable(target, TextLinkStyles(style = style), { latestOnLink(target) }), start, end)
            }
            if (span.style == DocumentMarkdownStyle.HEADING) {
                addStyle(ParagraphStyle(lineHeight = ((size + (7 - span.level) * 1.5f) * lineSpacing).sp), start, end)
            }
        }
        if (search != null) findDocumentMatches(source, search).matches.forEach { match ->
            val start = local(projection.displayOffset(match.start))
            val end = local(projection.displayOffset(match.end))
            if (start < end) addStyle(SpanStyle(background = colors.tertiaryContainer), start, end)
        }
        // 朗读高亮按原文区间投影到显示坐标；源码标记被折叠时两端可能落在同一位置，此时不画。
        narration?.takeIf { !it.isEmpty() }?.let { range ->
            val start = local(projection.displayOffset(range.first))
            val end = local(projection.displayOffset(range.last + 1))
            if (start < end) addStyle(SpanStyle(background = narrationTint), start, end)
        }
    } }
    Text(styled, modifier = modifier, fontSize = size.sp, lineHeight = (size * lineSpacing).sp, onTextLayout = onTextLayout)
}
