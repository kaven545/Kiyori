package com.kiyori.feature.floating.voice

/** partial 是当前分句的可修订快照，只有 final 才能追加为已确定分句。 */
internal class SpeechTranscriptAccumulator {
    private val committed = StringBuilder()
    private var partial = ""
    val text: String get() = join(committed.toString(), partial)
    val finalText: String get() = committed.toString()

    fun accept(text: String, final: Boolean) {
        if (final) {
            if (text.isNotBlank()) {
                val combined = join(committed.toString(), text.trim())
                committed.clear().append(combined)
            }
            partial = ""
        } else partial = text.trim()
    }

    fun clear() { committed.clear(); partial = "" }

    private fun join(first: String, second: String): String = when {
        first.isEmpty() -> second
        second.isEmpty() -> first
        first.last() in "。！？.!?\n" -> first + second
        else -> "$first。$second"
    }
}
