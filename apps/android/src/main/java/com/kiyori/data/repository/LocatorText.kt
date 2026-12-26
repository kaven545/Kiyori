package com.kiyori.data.repository

import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor

private val spaces = Regex("""\s+""")
private val attachmentName = Regex("""<attachment\b[^>]*?\bfilename="([^"]+)"""", RegexOption.IGNORE_CASE)

// 先按完整消息剥离协议层，再截取命中窗口。直接从命中位置截断会丢掉外层 think/tool 标签。
internal fun locatorText(sender: String, content: String, query: String): String? {
    val visible = if (sender == "think") "" else
        VisualAnswerTextExtractor.cleanMessageForCopy(content, includeVisualMarkdownTables = false)
            .replace(spaces, " ").trim()
    val attachment = if (sender == "user") attachmentName.find(content)?.groupValues?.get(1)
        ?.substringAfterLast('/')?.substringAfterLast('\\')?.take(96) else null
    val text = listOfNotNull(attachment?.let { "附件 · $it" }, visible).joinToString(" ").trim()
    val match = text.indexOf(query, ignoreCase = true)
    if (match < 0) return null
    if (text.isEmpty()) return if (sender == "ai") "暂无回答正文" else "暂无可预览内容"
    val start = (match - 16).coerceAtLeast(0)
    val end = (start + 144).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end) + (if (end < text.length) "…" else "")
}
