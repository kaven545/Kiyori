package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.PhoneAgentProgressTracker.ParsedSummaryNode

/** This contract survives tool rewording, missing nodes and changes of screen. */
internal data class KeypadRequest(
    val sequence: String? = null,
    val conflict: Boolean = false,
    val mode: String? = null,
    val requireClear: Boolean = false,
) {
    fun conflictsWith(intent: KeypadRequest): Boolean =
        conflict || intent.conflict ||
            sequence != null && (sequence != intent.sequence || requireClear != intent.requireClear || mode != intent.mode) ||
            mode != null && mode != intent.mode

    /** An unrelated supplement cannot silently remove the input requirements. */
    fun revisedBy(text: String): KeypadRequest {
        val update = KeypadSequence.parse(text, calculatorContext = sequence != null || mode != null)
        return copy(
            sequence = update.sequence ?: sequence,
            mode = update.mode ?: mode,
            conflict = update.conflict,
            requireClear = if (KeypadSequence.mentionsClear(text)) update.requireClear else requireClear,
        )
    }
}

internal object KeypadSequence {
    private val expression = Regex("""\d+(?:\.\d+)?%?(?:[-+*/]\d+(?:\.\d+)?%?)+=""")
    private val symbols = mapOf(
        "百分比符号" to "%", "百分号" to "%", "百分比" to "%",
        "等于" to "=", "减号" to "-", "减去" to "-", "加号" to "+", "加上" to "+",
        "乘号" to "*", "乘以" to "*", "除号" to "/", "除以" to "/",
        "减" to "-", "加" to "+", "乘" to "*", "除" to "/", "小数点" to ".",
    )
    private val clear = Regex("""清零|归零|清空(?:算式|输入)?|清除(?:原有|已有|当前)?(?:输入|算式)|清到\s*0|(?i)\bclear\b""")
    private val modeLabel = Regex("""按(?:比例|数值)计算""")
    private val targetMode = Regex("""(?:切换(?:为|到|成)?|换成|选中?|设置?为|改为|改成|使用)\s*[「“"『]?(按(?:比例|数值)计算)""")
    private val negative = Regex("""(?:不要|别|勿|禁止|取消|不选|不必|无需|不用|不需要|不再|(?i:do not|don't|never))(?:再|先|选择|切换到|设为)?\s*[「“"『]?$""")

    fun mentionsClear(text: String) = clear.containsMatchIn(text)

    fun normalize(value: String): String {
        var result = buildString(value.length) {
            for (c in value) append(when (c) {
                in '！'..'～' -> c - 0xfee0
                '−' -> '-'
                '×' -> '*'
                '÷' -> '/'
                '　' -> ' '
                else -> c
            })
        }
        if (result.any { it.code > 127 }) {
            for ((word, key) in symbols) result = result.replace(word, key)
        }
        return result
    }

    fun parse(goal: String, calculatorContext: Boolean = false): KeypadRequest {
        val hasEquals = '=' in goal || '＝' in goal || "等于" in goal
        if (!calculatorContext && !hasEquals && "按比例计算" !in goal && "按数值计算" !in goal) return KeypadRequest()
        val sequences = linkedSetOf<String>()
        var malformed = false
        if (hasEquals) {
            val normalized = normalize(goal)
            // Inspect each run once, including malformed/pasted input. A repeated capturing
            // regex over an arbitrary chat message can overflow the Android stack.
            for (end in normalized.indices) {
                if (normalized[end] != '=') continue
                var begin = end
                while (begin > 0 && normalized[begin - 1] in "0123456789.+-*/% \t、,") begin--
                val raw = normalized.substring(begin, end).trim(' ', '\t', '、', ',')
                if (raw.none { it in "+-*/" } || raw.none(Char::isDigit)) continue
                if (raw.length > 1024) {
                    malformed = true
                    continue
                }
                val keys = raw.filterNot { it.isWhitespace() || it == '、' || it == ',' } + "="
                // A grouped number such as 1,000 is not a single-key list.
                val list = raw.split('、', ',')
                if ((list.size > 1 && list.any { it.trim().length != 1 }) ||
                    keys.length > 128 || !expression.matches(keys)
                ) malformed = true else sequences += keys
            }
        }
        val modes = modeLabel.findAll(goal).filterNot {
            negative.containsMatchIn(goal.substring((it.range.first - 16).coerceAtLeast(0), it.range.first))
        }.map { it.value }.toSet()
        val explicit = targetMode.findAll(goal).map { it.groupValues[1] }.filter { it in modes }.toSet()
        val mode = explicit.singleOrNull() ?: modes.singleOrNull()
        val calculator = calculatorContext || sequences.isNotEmpty() || "计算器" in goal || "百分数" in goal
        val clearRequested = clear.findAll(goal).any {
            !negative.containsMatchIn(goal.substring((it.range.first - 16).coerceAtLeast(0), it.range.first))
        }
        return KeypadRequest(
            sequence = sequences.singleOrNull(),
            conflict = malformed || sequences.size > 1 || sequences.isNotEmpty() && modes.size > 1 && mode == null,
            mode = mode.takeIf { calculator && (calculatorContext || sequences.isNotEmpty() || explicit.isNotEmpty()) },
            requireClear = (calculatorContext || sequences.isNotEmpty()) && clearRequested,
        )
    }

    fun requested(goal: String): String? = parse(goal).takeUnless { it.conflict }?.sequence

    fun keyOf(node: ParsedSummaryNode): Char? {
        if (!node.enabled || !node.clickable || node.password || node.editable) return null
        return when (val label = node.displayLabel?.trim() ?: return null) {
            "C", "AC", "CE", "清除", "全部清除", "清空" -> 'C'
            "删除", "退格" -> 'D'
            "点" -> '.'
            else -> normalize(label).singleOrNull()?.takeIf { it in "0123456789+-*/%.=" }
        }
    }

    fun fields(nodes: List<ParsedSummaryNode>, vararg names: String) = nodes.filter {
        !it.password && it.enabled && it.resourceId.substringAfterLast('/') in names
    }

    fun read(field: ParsedSummaryNode): String {
        val raw = field.text.ifBlank { field.description }
        return normalize(raw).filterNot(Char::isWhitespace)
    }
}
