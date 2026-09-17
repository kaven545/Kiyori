package com.ai.assistance.operit.ui.features.documents

import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

/** 安全投影，不复用会执行工具卡或自动加载远端图片的聊天渲染器。 */
@Composable
internal fun DocumentMarkdownText(text: String, size: Float) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val styled = remember(text, size, onSurface, onSurfaceVariant) { buildAnnotatedString {
        var fenced = false
        text.lines().forEach { line ->
            val trimmed = line.trimStart()
            val fence = trimmed.startsWith("```") || trimmed.startsWith("~~~")
            if (fence) {
                // 围栏本身不是正文；保留换行以避免把相邻段落拼接起来。
                fenced = !fenced
                append('\n')
                return@forEach
            }
            val heading = if (!fenced) Regex("^(#{1,6}) +(.+)$").find(line) else null
            val quote = !fenced && trimmed.startsWith(">")
            val list = if (!fenced) Regex("^(?:[-*+]\\s+|\\d+[.)]\\s+)(.*)$").find(trimmed) else null
            val display = when {
                heading != null -> heading.groupValues[2]
                quote -> trimmed.removePrefix(">").trimStart()
                list != null -> "• ${list.groupValues[1]}"
                else -> line
            }
            withStyle(SpanStyle(
                fontSize = (when {
                    heading != null -> size + 5
                    else -> size
                }).sp,
                fontWeight = if (heading != null) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (quote) FontStyle.Italic else FontStyle.Normal,
                color = if (quote) onSurfaceVariant else onSurface,
                fontFamily = if (fenced) FontFamily.Monospace else FontFamily.Default
            )) {
                append(if (quote) "│ $display" else display); append('\n')
            }
        }
    } }
    Text(styled, lineHeight = (size * 1.6f).sp)
}
