package com.ai.assistance.operit.ui.features.documents

/** 字符采样只在同一列表项和像素位置有效；滚动后的旧采样不能冒充即时进度。 */
internal data class DocumentReadingViewportCharacter(val section: Int, val pixelOffset: Int, val character: Int)

/** 字符坐标只用于章内进度；渲染分片和 EPUB spine 均不是章节。 */
internal class DocumentChapterProgress(
    sections: List<DocumentSection>,
    val chapters: List<DocumentOutlineEntry>,
) {
    private val lengths = sections.map { it.textLength }
    private val positions = LongArray(lengths.size + 1).also { positions ->
        lengths.forEachIndexed { index, length -> positions[index + 1] = positions[index] + length }
    }

    val bookRange: LongRange get() = 0L until positions.last()

    fun fraction(range: LongRange, section: Int, character: Int): Float {
        val length = range.last + 1 - range.first
        if (length <= 0) return 0f
        return ((position(section, character) - range.first).toDouble() / length).coerceIn(0.0, 1.0).toFloat()
    }

    fun position(section: Int, character: Int): Long =
        positions[section.coerceIn(0, lengths.size)] + character.coerceIn(0, lengths.getOrElse(section) { 0 })

    fun chapterRange(chapter: Int): LongRange {
        val start = chapters.getOrNull(chapter)?.let { position(it.section ?: 0, it.offset) } ?: 0L
        val end = chapters.getOrNull(chapter + 1)?.let { position(it.section ?: 0, it.offset) } ?: positions.last()
        return start until end.coerceAtLeast(start)
    }

    fun fraction(chapter: Int, section: Int, character: Int): Float {
        val range = chapterRange(chapter)
        return fraction(range, section, character)
    }

    /** 二分使用 upper-bound；空插图片段共享偏移时必须定位到后面的正文。 */
    fun seek(range: LongRange, fraction: Float): Pair<Int, Int>? {
        if (lengths.isEmpty() || !fraction.isFinite() || range.isEmpty()) return null
        val length = range.last + 1 - range.first
        val target = (range.first + (length * fraction.coerceIn(0f, 1f).toDouble()).toLong())
            .coerceIn(range.first, range.last)
        var low = 0
        var high = positions.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (positions[middle] <= target) low = middle + 1 else high = middle
        }
        val section = (low - 1).coerceIn(0, lengths.lastIndex)
        return section to (target - positions[section]).toInt().coerceIn(0, lengths[section])
    }
}
