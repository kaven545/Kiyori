package com.kiyori.platform.protocol

/** 绑定内单调请求身份；完成或失败的请求都不能重新执行副作用。仅在桥主线程使用。 */
class KiyoriRequestSequence {
    private var last = 0L
    fun accept(requestId: String): Boolean {
        if (!requestId.startsWith("request-")) return false
        val number = requestId.removePrefix("request-")
        if (number.isEmpty() || number.length > 19 || number[0] == '0' ||
            number.any { it !in '0'..'9' }) return false
        val next = number.toLongOrNull() ?: return false
        if (next <= last) return false
        last = next
        return true
    }
}
