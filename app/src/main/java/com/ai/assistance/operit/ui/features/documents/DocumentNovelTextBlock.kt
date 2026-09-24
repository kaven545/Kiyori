package com.ai.assistance.operit.ui.features.documents

/** 只投影一个存储片段；段落聚合后每个 Text 最多 2048 字符和 128 段，坐标仍指向原文。 */
internal data class DocumentNovelBlockParagraph(val start: Int, val end: Int, val first: Boolean, val last: Boolean)

internal data class DocumentNovelTextBlock(
    val text: String,
    val sourceOffsets: IntArray,
    val paragraphs: List<DocumentNovelBlockParagraph>,
) {
    val start: Int get() = sourceOffsets.first()
    val end: Int get() = sourceOffsets.last()

    fun sourceOffset(display: Int): Int = sourceOffsets[display.coerceIn(0, text.length)]

    fun displayOffset(source: Int): Int {
        var low = 0
        var high = sourceOffsets.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sourceOffsets[mid] < source) low = mid + 1 else high = mid
        }
        return low
    }
}

internal fun documentNovelTextBlocks(text: String, heading: String? = null,
    paragraphSpacing: Int = DocumentNovelStyle().paragraphSpacing): List<DocumentNovelTextBlock> {
    val source = documentNovelParagraphs(text, heading)
    val includeGapLine = paragraphSpacing.coerceIn(0, 20) > 0
    val blocks = ArrayList<DocumentNovelTextBlock>()
    val body = StringBuilder()
    val offsets = ArrayList<Int>()
    val paragraphs = ArrayList<DocumentNovelBlockParagraph>()
    var end = 0
    fun flush() {
        if (paragraphs.isEmpty()) return
        blocks += DocumentNovelTextBlock(body.toString(), (offsets + end).toIntArray(), paragraphs.toList())
        body.setLength(0); offsets.clear(); paragraphs.clear()
    }
    source.forEach { paragraph ->
        val separator = if (body.isNotEmpty() && paragraph.first) if (includeGapLine) 2 else 1 else 0
        if (body.length + separator + paragraph.end - paragraph.start > 2048 || paragraphs.size >= 128) flush()
        if (body.isNotEmpty() && paragraph.first) {
            // 第二个换行才是额外空段；段距为零时省略它，不能留下一个完整行高。
            repeat(separator) { body.append('\n'); offsets += end }
        }
        val start = body.length
        for (i in paragraph.start until paragraph.end) { body.append(text[i]); offsets += i }
        end = paragraph.end
        paragraphs += DocumentNovelBlockParagraph(start, body.length, paragraph.first, paragraph.last)
    }
    flush()
    return blocks
}

/** 有限设备按键只映射翻页意图，消费 down/up 成对；未启用时交回系统。 */
internal fun documentNovelKeyDirection(code: Int, style: DocumentNovelStyle): Int? = when (code) {
    android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> if (style.volumeKeys) if (style.reverseVolumeKeys) -1 else 1 else null
    android.view.KeyEvent.KEYCODE_VOLUME_UP -> if (style.volumeKeys) if (style.reverseVolumeKeys) 1 else -1 else null
    android.view.KeyEvent.KEYCODE_PAGE_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
    android.view.KeyEvent.KEYCODE_SPACE -> if (style.keyboardPaging) 1 else null
    android.view.KeyEvent.KEYCODE_PAGE_UP, android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (style.keyboardPaging) -1 else null
    else -> null
}
