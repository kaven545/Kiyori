// Adapted from Solium Local Dream Frontend f26557ca, GPL-3.0; see local_image/licenses.
package com.kiyori.data.imagegeneration

import java.util.UUID

/**
 * One entry of a prompt field. [en] is the text that is actually sent to the
 * backend; [zh] is an optional translation shown under it in the UI, filled in
 * when the entry came from (or matches) the tag library.
 *
 * [weight] is the number of parentheses wrapped around the tag — the Stable
 * Diffusion convention for emphasis, where `(tag)` is a little stronger and
 * `((tag))` stronger still.
 */
data class PromptToken(
    val en: String,
    val zh: String = "",
    val weight: Int = 0,
    val id: String = UUID.randomUUID().toString(),
)

/**
 * Converts between the structured token list shown as chips in the studio and
 * the plain comma-separated prompt string the backend expects.
 */
object PromptTokens {
    /** Emphasis nesting is capped so a tag cannot be inflated by accident. */
    const val MAX_WEIGHT = 6

    /** Splits free-form text into tokens, reusing translations when known. */
    fun parse(text: String, lookup: (String) -> String? = { null }): List<PromptToken> {
        // 括号内的逗号属于同一个权重组；按普通 split 会改变用户原始语义。
        val parts = mutableListOf<String>()
        var depth = 0
        var escaped = false
        var start = 0
        text.forEachIndexed { index, char ->
            if (escaped) escaped = false
            else when (char) {
                '\\' -> escaped = true
                '(', '[' -> depth++
                ')', ']' -> depth = (depth - 1).coerceAtLeast(0)
                ',', '，' -> if (depth == 0) { parts += text.substring(start, index).trim(); start = index + 1 }
            }
        }
        parts += text.substring(start).trim()
        // Collapse duplicates the way the editor does, so pasting a prompt that
        // already contains a tag does not create a second chip for it.
        val seen = mutableSetOf<String>()
        return parts.mapNotNull { part ->
            val (tag, weight) = stripParens(part)
            if (tag.isEmpty() || !seen.add(tag)) return@mapNotNull null
            PromptToken(en = tag, zh = lookup(tag) ?: "", weight = weight)
        }
    }

    /** Serialises tokens into the comma-separated prompt string. */
    fun join(tokens: List<PromptToken>): String = tokens.joinToString(", ") { render(it) }

    /** Merges a tag into an existing list, ignoring an exact duplicate. */
    fun add(tokens: List<PromptToken>, en: String, zh: String): List<PromptToken> {
        if (tokens.any { it.en == en }) return tokens
        return tokens + PromptToken(en = en, zh = zh)
    }

    fun remove(tokens: List<PromptToken>, id: String): List<PromptToken> =
        tokens.filterNot { it.id == id }

    /** Adds one parenthesis level to a token, clamped at [MAX_WEIGHT]. */
    fun increaseWeight(tokens: List<PromptToken>, id: String): List<PromptToken> =
        tokens.map { if (it.id == id) it.copy(weight = (it.weight + 1).coerceAtMost(MAX_WEIGHT)) else it }

    /** Removes one parenthesis level; callers delete the token at zero. */
    fun decreaseWeight(tokens: List<PromptToken>, id: String): List<PromptToken> =
        tokens.map { if (it.id == id) it.copy(weight = (it.weight - 1).coerceAtLeast(0)) else it }

    /** How the token looks in the prompt string. */
    fun render(token: PromptToken): String =
        if (token.weight <= 0) token.en else "(".repeat(token.weight) + token.en + ")".repeat(token.weight)

    /**
     * Peels matching parentheses off a tag.
     *
     * Something like `(tag:1.2)` uses the explicit weight syntax instead of
     * nesting, so it is left untouched.
     */
    private fun stripParens(value: String): Pair<String, Int> {
        var text = value.trim()
        var weight = 0
        while (weight < MAX_WEIGHT && text.length > 2 && text.startsWith("(") && text.endsWith(")")) {
            val inner = text.substring(1, text.length - 1).trim()
            if (inner.isEmpty() || inner.contains(':') || !balancedOuter(text)) break
            text = inner
            weight++
        }
        return text to weight.coerceAtMost(MAX_WEIGHT)
    }

    private fun balancedOuter(value: String): Boolean {
        var depth = 0
        var escaped = false
        value.forEachIndexed { index, char ->
            if (escaped) escaped = false
            else when (char) {
                '\\' -> escaped = true
                '(' -> depth++
                ')' -> { depth--; if (depth == 0 && index != value.lastIndex) return false; if (depth < 0) return false }
            }
        }
        return depth == 0
    }
}
