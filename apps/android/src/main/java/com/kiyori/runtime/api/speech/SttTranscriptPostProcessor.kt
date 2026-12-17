package com.kiyori.runtime.api.speech

/**
 * 统一语音识别文本后处理管线：
 * 1. 自定义热词模糊替换（忽略字间空格与标点，支持 `误识别=正确词` 与单独热词行）；
 * 2. 短句末尾冗余句号清理（单句语音指令更利落）；
 * 3. 中英文与数字间轻量空格规范化（保留 URL / 路径 / 邮箱完整）。
 */
object SttTranscriptPostProcessor {
    data class Options(
        val enabled: Boolean = true,
        val trimShortTrailingPeriod: Boolean = true,
        val normalizeCjkLatinSpacing: Boolean = false,
        val hotwordsRaw: String = "",
    )

    data class HotwordRule(
        val source: String,
        val replacement: String,
    )

    private val INTERNAL_SENTENCE_PUNCT = setOf('，', '。', '！', '？', '；', ',', '!', '?', ';', '\n')
    private val CJK_TO_LATIN = Regex("([\\u4e00-\\u9fff])([A-Za-z0-9])")
    private val LATIN_TO_CJK = Regex("([A-Za-z0-9])([\\u4e00-\\u9fff])")

    fun parseHotwords(raw: String): List<HotwordRule> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val sepIndex = line.indexOf('=').takeIf { it >= 0 } ?: line.indexOf("->").takeIf { it >= 0 }
                if (sepIndex != null) {
                    val sepLen = if (line.startsWith("->", sepIndex)) 2 else 1
                    val src = line.substring(0, sepIndex).trim()
                    val dst = line.substring(sepIndex + sepLen).trim()
                    if (src.isNotEmpty() && dst.isNotEmpty()) HotwordRule(src, dst) else null
                } else {
                    HotwordRule(line, line)
                }
            }
            .sortedByDescending { it.source.length }
            .toList()
    }

    fun process(rawText: String, options: Options): String {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || !options.enabled) return trimmed

        var text = trimmed
        val rules = parseHotwords(options.hotwordsRaw)
        for (rule in rules) {
            text = applyHotwordRule(text, rule)
        }

        if (options.normalizeCjkLatinSpacing) {
            text = normalizeSpacing(text)
        }

        if (options.trimShortTrailingPeriod) {
            text = trimShortSentenceTrailingPeriod(text)
        }

        return text.trim()
    }

    private fun applyHotwordRule(text: String, rule: HotwordRule): String {
        val chars = rule.source.filter { !it.isWhitespace() }
        if (chars.isEmpty()) return text
        // 允许误识别字间存在空格或轻微标点（如 "K i y o r i" -> "Kiyori"）。
        val pattern = chars.map { Regex.escape(it.toString()) }.joinToString("[\\s·\\-]*")
        return runCatching {
            Regex(pattern, RegexOption.IGNORE_CASE).replace(text, Regex.escapeReplacement(rule.replacement))
        }.getOrDefault(text)
    }

    private fun normalizeSpacing(text: String): String {
        if (text.contains("://") || text.contains('/')) return text
        var out = CJK_TO_LATIN.replace(text, "$1 $2")
        out = LATIN_TO_CJK.replace(out, "$1 $2")
        return out
    }

    private fun trimShortSentenceTrailingPeriod(text: String): String {
        if (text.length !in 2..14) return text
        val last = text.last()
        if (last != '。' && last != '.') return text
        // 避免破坏缩写、小数或省略号（如 "v1.2." / "好的..."）。
        val body = text.dropLast(1)
        if (body.endsWith('.') || body.endsWith('。')) return text
        if (last == '.' && body.lastOrNull()?.isDigit() == true) return text
        if (body.any { it in INTERNAL_SENTENCE_PUNCT }) return text
        return body
    }
}
