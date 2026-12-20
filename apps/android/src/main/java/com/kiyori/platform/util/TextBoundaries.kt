package com.kiyori.platform.util

/** 预算按 UTF-16 单元计量，不能把一个补充平面字符拆成两段无效文本。 */
internal fun String.prefixWithin(limit: Int): String {
    require(limit >= 0)
    if (length <= limit) return this
    val end = if (limit > 0 && this[limit - 1].isHighSurrogate() && this[limit].isLowSurrogate()) limit - 1 else limit
    return substring(0, end)
}

internal fun String.suffixWithin(limit: Int): String {
    require(limit >= 0)
    if (length <= limit) return this
    val start = length - limit
    return substring(if (limit > 0 && this[start].isLowSurrogate() && this[start - 1].isHighSurrogate()) start + 1 else start)
}
