package com.kiyori.data.repository

/**
 * Compile once per search term, never per row. The ObjectBox anchor is a necessary
 * substring, not sufficient evidence of a hit. Verify the same rule after loading.
 */
internal class MemoryLexicalTerm(val source: String) {
    companion object {
        private val code = Regex("""([a-zA-Z]+)[ -]?([0-9]+)""")
        private val identifier = Regex("""(?=[A-Za-z0-9_.:/-]*[A-Za-z])(?=[A-Za-z0-9_.:/-]*\d)[A-Za-z0-9][A-Za-z0-9_.:/-]{2,127}""")
        fun isIdentifier(text: String) = text.length in 3..128 && (identifier.matches(text) || code.matches(text))

        private fun isPart(c: Char?) = c != null &&
            (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-')

        private fun segments(text: String): List<String> {
            if ('*' !in text) return listOf(text)
            val result = mutableListOf<String>()
            val part = StringBuilder()
            var index = 0
            while (index < text.length) {
                val c = text[index++]
                when {
                    c == '\\' && text.getOrNull(index) == '*' -> part.append(text[index++])
                    c == '*' -> {
                        if (part.isNotBlank()) result.add(part.toString().trim())
                        part.clear()
                    }
                    else -> part.append(c)
                }
            }
            if (part.isNotBlank()) result.add(part.toString().trim())
            return result
        }
    }

    val isIdentifier = isIdentifier(source)
    private val codeMatch = if (isIdentifier) code.matchEntire(source) else null
    private val prefix = codeMatch?.groupValues?.get(1)
    private val digits = codeMatch?.groupValues?.get(2)
    private val parts = segments(source)
    val anchor = if (digits != null && prefix != null) {
        if (digits.length >= prefix.length) digits else prefix
    } else parts.maxByOrNull { it.length }.orEmpty()

    fun find(text: String): IntRange? {
        if (anchor.isBlank() || text.isEmpty()) return null
        if (isIdentifier) return findIdentifier(text)
        var first = -1
        var end = 0
        for (part in parts) {
            val at = text.indexOf(part, end, ignoreCase = true)
            if (at < 0) return null
            if (first < 0) first = at
            end = at + part.length
        }
        return first until end
    }

    private fun findIdentifier(text: String): IntRange? {
        val head = prefix ?: source
        var from = 0
        while (from < text.length) {
            val at = text.indexOf(head, from, ignoreCase = true)
            if (at < 0) return null
            from = at + 1
            if (isPart(text.getOrNull(at - 1))) continue
            var end = at + head.length
            if (digits != null) {
                if (text.getOrNull(end) == '-' || text.getOrNull(end) == ' ') end++
                if (!text.startsWith(digits, end)) continue
                end += digits.length
            }
            if (!isPart(text.getOrNull(end))) return at until end
        }
        return null
    }

    fun occurrences(text: String): Int {
        if (isIdentifier || '*' in source) return if (find(text) != null) 1 else 0
        if (source.isBlank()) return 0
        var count = 0
        var index = 0
        while (count < 12) {
            val found = text.indexOf(source, index, ignoreCase = true)
            if (found < 0) break
            count++
            index = found + source.length
        }
        return count
    }
}
