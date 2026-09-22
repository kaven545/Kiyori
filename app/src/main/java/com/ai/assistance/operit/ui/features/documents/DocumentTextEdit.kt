package com.ai.assistance.operit.ui.features.documents

/** 只保存变更区间；大书敲一个字不能占用一整本书的撤销预算。 */
internal data class DocumentTextEdit(val start: Int, val before: String, val after: String) {
    val length: Int get() = before.length + after.length

    fun apply(text: String, reverse: Boolean): String {
        val expected = if (reverse) after else before
        val replacement = if (reverse) before else after
        require(start >= 0 && start <= text.length - expected.length && text.regionMatches(start, expected, 0, expected.length)) {
            "撤销记录与当前修订不匹配"
        }
        return text.replaceRange(start, start + expected.length, replacement)
    }

    companion object {
        fun between(before: String, after: String): DocumentTextEdit {
            var start = 0
            val common = minOf(before.length, after.length)
            while (start < common && before[start] == after[start]) start++
            // 不拆开共享的高代理项；否则历史中会独立保存半个字符。
            if (start > 0 && start < common && before[start - 1].isHighSurrogate()) start--
            var oldEnd = before.length
            var newEnd = after.length
            while (oldEnd > start && newEnd > start && before[oldEnd - 1] == after[newEnd - 1]) { oldEnd--; newEnd-- }
            if (oldEnd < before.length && oldEnd > start && before[oldEnd - 1].isHighSurrogate()) { oldEnd++; newEnd++ }
            return DocumentTextEdit(start, before.substring(start, oldEnd), after.substring(start, newEnd))
        }
    }
}
