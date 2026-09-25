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
    paragraphSpacing: Int = DocumentNovelStyle().paragraphSpacing,
    startsMidParagraph: Boolean = false, endsMidParagraph: Boolean = false, indent: Int = 0): List<DocumentNovelTextBlock> {
    val source = documentNovelParagraphs(text, heading, startsMidParagraph, endsMidParagraph, 2048 - indent.coerceIn(0, 4))
    val blocks = ArrayList<DocumentNovelTextBlock>()
    val body = StringBuilder()
    val offsets = ArrayList<Int>()
    val paragraphs = ArrayList<DocumentNovelBlockParagraph>()
    var end = 0
    fun flush() {
        if (paragraphs.isEmpty()) return
        blocks += DocumentNovelTextBlock(body.toString(), (offsets + end).toIntArray(), paragraphs.toList()).normalizeGlyphs()
        body.setLength(0); offsets.clear(); paragraphs.clear()
    }
    source.forEach { paragraph ->
        if (paragraph.first && paragraphs.firstOrNull()?.first == false) flush()
        // 段距不是第二个正常换行：额外空行会带来完整字体行高，即使段距为零也残留大空白。
        // 始终只保存自然段分隔换行，正段距由 AnnotatedString 的分隔换行样式承担。
        val separator = if (body.isNotEmpty() && paragraph.first) 1 else 0
        if (body.length + separator + paragraph.end - paragraph.start + (if (paragraph.first) indent else 0) > 2048 || paragraphs.size >= 128) flush()
        if (body.isNotEmpty() && paragraph.first) {
            repeat(separator) { body.append('\n'); offsets += end }
        }
        val start = body.length
        // 与 Legado 的 paragraphIndent 相同，显示缩进映射到段首源坐标；避免旧系统
        // LeadingMarginSpan 与局部 letterSpacing 组合重复计入缩进宽度。
        if (paragraph.first) repeat(indent.coerceIn(0, 4)) { body.append('\u3000'); offsets += paragraph.start }
        for (i in paragraph.start until paragraph.end) { body.append(text[i]); offsets += i }
        end = paragraph.end
        paragraphs += DocumentNovelBlockParagraph(start, body.length, paragraph.first, paragraph.last)
    }
    flush()
    return blocks
}

/** NFC 只合并规范等价的组合字形。源 UTF-16 坐标仍逐簇保留，不把显示长度当作原文长度。 */
private fun DocumentNovelTextBlock.normalizeGlyphs(): DocumentNovelTextBlock {
    if (java.text.Normalizer.isNormalized(text, java.text.Normalizer.Form.NFC)) return this
    val iterator = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT)
    iterator.setText(text)
    val output = StringBuilder()
    val offsets = ArrayList<Int>()
    val boundaries = IntArray(text.length + 1)
    var start = iterator.first()
    var end = iterator.next()
    while (end != java.text.BreakIterator.DONE) {
        val normalized = java.text.Normalizer.normalize(text.substring(start, end), java.text.Normalizer.Form.NFC)
        for (i in start until end) boundaries[i] = output.length + (i - start) * normalized.length / (end - start)
        normalized.indices.forEach { offsets += sourceOffset(start + it * (end - start) / normalized.length) }
        output.append(normalized)
        boundaries[end] = output.length
        start = end
        end = iterator.next()
    }
    offsets += this.end
    return DocumentNovelTextBlock(output.toString(), offsets.toIntArray(), paragraphs.map {
        it.copy(start = boundaries[it.start], end = boundaries[it.end])
    })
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
