package com.ai.assistance.operit.ui.features.documents

/**
 * 朗读的句子切分。纯函数，不接触引擎与 Compose，可在 JVM 单测直接求值。
 *
 * [start]/[end] 是**章节原文**的字符区间：正文高亮与滚动跟随要按原文坐标定位，
 * Markdown 再由投影换算成显示坐标。切分结果**完整覆盖**原文且互不重叠，
 * 否则被跳过的那几个字符在高亮上会表现成朗读位置突然前跳。
 */
internal data class DocumentNarrationSentence(val start: Int, val end: Int, val text: String) {
    init { require(start in 0..end) { "句子区间无效" } }
    val range: IntRange get() = start until end
    /** 空白仍归原文区间，但不发给 TTS 合成边界处的额外静音。 */
    val speechText: String get() = text.trim()
}

/** 单句上限。超过这个长度的一句在多数引擎上首字延迟明显，且暂停粒度过粗。 */
internal const val DOCUMENT_NARRATION_SENTENCE_LIMIT = 200

/** 句末标点。中英文并列；换行同样断句，否则诗行与列表会被连成一句。 */
private const val NARRATION_TERMINATORS = "。！？；…!?;\n"

/** 超长句的二次切分点，只在一句超过上限时使用。 */
private const val NARRATION_SOFT_BREAKS = "，、：,:"

/** 句末尾随符号：右引号、右括号与重复标点归属前一句，不单独成句。 */
private const val NARRATION_TRAILING = "”』」）】》〉"

/**
 * @param limit 单句非空白字符上限。空白不产生音频，因此合并空白后的原始长度可能略超上限。
 * @return 按原文顺序排列的句子；全文空白时返回空列表。
 */
internal fun documentNarrationSentences(text: String, limit: Int = DOCUMENT_NARRATION_SENTENCE_LIMIT): List<DocumentNarrationSentence> {
    require(limit >= 16) { "单句上限过小，无法容纳标点与断句" }
    if (text.isBlank()) return emptyList()
    val merged = mergeBlankPieces(text, splitAtTerminators(text))
    val result = mutableListOf<DocumentNarrationSentence>()
    merged.forEach { piece -> splitOversized(text, piece, limit).forEach { bounded ->
        appendSentence(text, result, bounded)
    } }
    return result
}

private fun splitAtTerminators(text: String): List<IntArray> {
    val pieces = mutableListOf<IntArray>()
    var start = 0
    var index = 0
    while (index < text.length) {
        if (!isNarrationTerminator(text, index)) { index++; continue }
        var end = index + 1
        // 连续标点（「？！」「……」）与尾随右引号属于同一句，分开会念出两段残句。
        while (end < text.length && (isNarrationTerminator(text, end) || text[end] in NARRATION_TRAILING)) end++
        pieces += intArrayOf(start, end)
        start = end
        index = end
    }
    if (start < text.length) pieces += intArrayOf(start, text.length)
    return pieces
}

/** 英文句点只在两侧不是数字时才断句；否则 `3.14` 与版本号会被切成两句。 */
private fun isNarrationTerminator(text: String, index: Int): Boolean {
    val value = text[index]
    if (value in NARRATION_TERMINATORS) return true
    if (value != '.') return false
    val previous = text.getOrNull(index - 1)
    val next = text.getOrNull(index + 1)
    return !(previous != null && previous.isDigit() && next != null && next.isDigit())
}

/** 空白片段并入相邻句，保持完整覆盖；开头的空白并入后一句，其余并入前一句。 */
private fun mergeBlankPieces(text: String, pieces: List<IntArray>): List<IntArray> {
    val merged = mutableListOf<IntArray>()
    var leadingStart = -1
    pieces.forEach { piece ->
        when {
            !text.substring(piece[0], piece[1]).isBlank() -> {
                merged += intArrayOf(if (leadingStart >= 0) leadingStart else piece[0], piece[1])
                leadingStart = -1
            }
            merged.isNotEmpty() -> merged.last()[1] = piece[1]
            leadingStart < 0 -> leadingStart = piece[0]
        }
    }
    return merged
}

private fun splitOversized(text: String, piece: IntArray, limit: Int): List<IntArray> {
    if (piece[1] - piece[0] <= limit) return listOf(piece)
    val parts = mutableListOf<IntArray>()
    var start = piece[0]
    while (piece[1] - start > limit) {
        var cut = -1
        for (index in (start + limit - 1) downTo start + 1) {
            if (text[index] in NARRATION_SOFT_BREAKS) { cut = index + 1; break }
        }
        if (cut < 0) {
            cut = start + limit
            // 代理对不能被拆开，否则高亮区间会落在半个字符上。
            if (text[cut - 1].isHighSurrogate()) cut--
        }
        parts += intArrayOf(start, cut)
        start = cut
    }
    if (start < piece[1]) parts += intArrayOf(start, piece[1])
    return parts
}

/** 二次切分可能产生纯空白的尾段；它没有音频，并回前一句而不是单独排进队列。 */
private fun appendSentence(text: String, result: MutableList<DocumentNarrationSentence>, piece: IntArray) {
    val body = text.substring(piece[0], piece[1])
    if (body.isBlank() && result.isNotEmpty()) {
        val previous = result.removeAt(result.lastIndex)
        result += DocumentNarrationSentence(previous.start, piece[1], text.substring(previous.start, piece[1]))
        return
    }
    if (body.isBlank()) return
    result += DocumentNarrationSentence(piece[0], piece[1], body)
}
