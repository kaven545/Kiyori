package com.ai.assistance.operit.ui.features.documents

import com.github.liuyueyi.quick.transfer.constants.TransType
import com.github.liuyueyi.quick.transfer.dictionary.DictionaryContainer

/** 词典最长匹配与 Legado 同源；逐替换保留源区间，词长变化也不能挪动书签或朗读高亮。 */
internal fun DocumentNovelTextBlock.convertChinese(mode: Int): DocumentNovelTextBlock {
    if (mode == 0 || text.isEmpty()) return this
    val type = if (mode == 1) TransType.TRADITIONAL_TO_SIMPLE else TransType.SIMPLE_TO_TRADITIONAL
    val dictionary = DictionaryContainer.getInstance().getDictionary(type)
    val chars = text.toCharArray()
    val output = StringBuilder()
    val offsets = ArrayList<Int>()
    val displayBoundaries = IntArray(text.length + 1)
    var position = 0
    while (position < chars.size) {
        // 此版本 bestMatch 的第三参数实际为排他结束位置，并非其文档所称长度。
        val node = dictionary.dict.bestMatch(chars, position, minOf(position + dictionary.maxLen, chars.size))
        val consumed = node?.level ?: 1
        val replacement = node?.value ?: dictionary.convert(chars[position]).toString()
        for (i in 0 until consumed) displayBoundaries[position + i] = output.length + i * replacement.length / consumed
        for (i in replacement.indices) offsets += sourceOffset(position + i * consumed / replacement.length)
        output.append(replacement)
        position += consumed
        displayBoundaries[position] = output.length
    }
    offsets += end
    return DocumentNovelTextBlock(output.toString(), offsets.toIntArray(), paragraphs.map {
        it.copy(start = displayBoundaries[it.start], end = displayBoundaries[it.end])
    })
}
