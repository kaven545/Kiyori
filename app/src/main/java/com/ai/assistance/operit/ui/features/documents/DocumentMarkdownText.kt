package com.ai.assistance.operit.ui.features.documents

import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp

/** 安全投影，不复用会执行工具卡或自动加载远端图片的聊天渲染器。 */
@Composable
internal fun DocumentMarkdownText(projection: DocumentMarkdownProjection, size: Float, lineSpacing: Float,
    source: String, search: DocumentSearch?, modifier: Modifier = Modifier, onTextLayout: (TextLayoutResult) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val styled = remember(projection, size, lineSpacing, colors, source, search) { buildAnnotatedString {
        append(projection.text)
        projection.spans.forEach { span ->
            val style = when (span.style) {
                DocumentMarkdownStyle.HEADING -> SpanStyle(fontSize = (size + (7 - span.level) * 1.5f).sp, fontWeight = FontWeight.Bold)
                DocumentMarkdownStyle.CODE -> SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceContainerHighest)
                DocumentMarkdownStyle.QUOTE -> SpanStyle(fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
                DocumentMarkdownStyle.LIST, DocumentMarkdownStyle.FENCE -> SpanStyle()
            }
            addStyle(style, span.start, span.end)
            if (span.style == DocumentMarkdownStyle.HEADING) {
                addStyle(ParagraphStyle(lineHeight = ((size + (7 - span.level) * 1.5f) * lineSpacing).sp), span.start, span.end)
            }
        }
        if (search != null) findDocumentMatches(source, search).matches.forEach { match ->
            val start = projection.displayOffset(match.start)
            val end = projection.displayOffset(match.end)
            if (start < end) addStyle(SpanStyle(background = colors.tertiaryContainer), start, end)
        }
    } }
    Text(styled, modifier = modifier, fontSize = size.sp, lineHeight = (size * lineSpacing).sp, onTextLayout = onTextLayout)
}
