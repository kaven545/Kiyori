package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.PhoneAgentProgressTracker.ParsedSummaryNode

/** A constraint on a proposed key, never a source of input events or a calculated answer. */
internal class KeypadSequence private constructor(
    val prefix: String,
    val next: Char,
    val nodeId: String,
    private val keys: Map<String, Char>,
) {
    val guidance: String
        get() = "Visible formula prefix '$prefix'. Next key '$next' is ClickNode '$nodeId'. " +
            "Use this observation only. Do not skip digits, clear the prefix, or finish before '='."

    fun conflictsWith(targetId: String?): Boolean {
        val proposed = keys[targetId] ?: return false
        return proposed != next
    }

    companion object {
        // Require an explicit, unique expression ending with equals. Never infer a key sequence
        // from prices, dates, a page instruction or a previous screen.
        private val expression = Regex("""(?<![0-9.,+\-*/%])\d+(?:\.\d+)?%?(?:\s*[-+*/]\s*\d+(?:\.\d+)?%?)+\s*=(?!\s*\d)""")
        private val symbols = mapOf(
            "减" to "-", "加" to "+", "乘" to "*", "除" to "/", "百分比符号" to "%",
            "等于" to "=", "点" to ".", "清除" to "C", "AC" to "C", "删除" to "D",
        )

        private fun normalize(value: String) = value.replace('−', '-').replace('×', '*')
            .replace('÷', '/').replace('％', '%').replace('＝', '=')

        fun requested(goal: String): String? =
            expression.findAll(normalize(goal)).singleOrNull()?.value?.filterNot(Char::isWhitespace)

        fun match(goal: String, nodes: List<ParsedSummaryNode>): KeypadSequence? {
            val sequence = requested(goal) ?: return null
            val field = nodes.singleOrNull {
                !it.password && it.enabled && it.resourceId.substringAfterLast('/') in setOf("formula", "expression")
            } ?: return null
            val prefix = normalize(field.text).filterNot(Char::isWhitespace)
                .replace('减', '-').replace('加', '+').replace('乘', '*').replace('除', '/')
            if (!sequence.startsWith(prefix) || prefix.length >= sequence.length) return null
            val keys = buildMap {
                for (node in nodes) {
                    if (!node.enabled || !node.clickable || node.password || node.editable) continue
                    val label = node.displayLabel ?: continue
                    val key = (symbols[label] ?: normalize(label)).singleOrNull() ?: continue
                    if (key in "0123456789+-*/%.=CD") put(node.nodeId, key)
                }
            }
            val next = sequence[prefix.length]
            if (!keys.values.containsAll("0123456789=".toList())) return null
            val node = keys.entries.singleOrNull { it.value == next } ?: return null
            return KeypadSequence(prefix, next, node.key, keys)
        }
    }
}
