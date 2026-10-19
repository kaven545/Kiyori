package com.kiyori.ui.components

/** 保留完整输出，避免单个 Text 过高；不能把 emoji 代理对或 CRLF 分到不同布局节点。 */
internal fun toolboxOutputChunks(text: String, limit: Int = 3000): List<String> {
    require(limit >= 2)
    return buildList {
        var start = 0
        while (start < text.length) {
            var end = (start + limit).coerceAtMost(text.length)
            if (end < text.length && (
                text[end - 1].isHighSurrogate() && text[end].isLowSurrogate() ||
                    text[end - 1] == '\r' && text[end] == '\n'
            )) end--
            add(text.substring(start, end))
            start = end
        }
    }
}
