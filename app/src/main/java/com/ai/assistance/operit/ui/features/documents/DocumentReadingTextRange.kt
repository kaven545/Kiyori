package com.ai.assistance.operit.ui.features.documents

/** 物理章节不变；只限制每个 Text 的排版量，避免长段或大量空行超过 Android 文本布局尺寸。 */
internal data class DocumentReadingTextRange(val start: Int, val end: Int, val displayEnd: Int) {
    fun contains(offset: Int, total: Int): Boolean = offset >= start && (offset < end || end == total && offset == end)
}

internal fun documentReadingTextRanges(text: String): List<DocumentReadingTextRange> {
    if (text.isEmpty()) return listOf(DocumentReadingTextRange(0, 0, 0))
    return buildList {
        var start = 0
        while (start < text.length) {
            var end = start
            var lines = 0
            var lastBreak = -1
            while (end < text.length && end - start < 2048 && lines < 64) {
                if (text[end++] == '\n') { lines++; lastBreak = end }
            }
            if (end < text.length) {
                if (lastBreak > start) end = lastBreak
                else if (text[end - 1].isHighSurrogate()) end--
            }
            // 两个 Text 的边界已经换行；扣掉边界末尾的一个换行，避免额外制造空白行。
            val displayEnd = if (end < text.length && text[end - 1] == '\n') end - 1 else end
            add(DocumentReadingTextRange(start, end, displayEnd))
            start = end
        }
    }
}
