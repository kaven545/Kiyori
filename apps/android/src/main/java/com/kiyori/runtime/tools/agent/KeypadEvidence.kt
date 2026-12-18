package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.KeypadSequence.fields
import com.kiyori.runtime.tools.agent.KeypadSequence.keyOf
import com.kiyori.runtime.tools.agent.KeypadSequence.read
import com.kiyori.runtime.tools.agent.PhoneAgentProgressTracker.ParsedSummaryNode
import com.kiyori.runtime.tools.agent.session.BoundWindow
import com.kiyori.runtime.tools.agent.session.ObservationBundle
import com.kiyori.runtime.tools.agent.session.TypedUiAction
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Only a received action followed by a matching observation advances the cursor. */
internal class KeypadEvidence(val request: KeypadRequest) {
    private val sequence = requireNotNull(request.sequence)
    private var window: BoundWindow? = null
    private var lastSnapshot = ""
    private var pending: Char? = null
    private var cleared = false
    private var initialZero = false
    private var confirmed = 0
    private var readout: BigDecimal? = null
    private var panel: Map<Char, String>? = null
    val started get() = window != null
    val waiting get() = pending != null
    val submitted get() = pending == '=' || readout != null
    val complete get() = readout != null
    val progress get() = "$confirmed/" + sequence.length
    val proof get() = if (complete) {
        "Confirmed $progress ordered keys ($sequence), including one accepted equals and " +
            "a subsequent committed display value $readout. Clear confirmed: $cleared."
    } else "Confirmed keys: $progress. No verified submission."

    val displayValue get() = readout?.toPlainString()
    val verificationContext get() = "Ordered keys $progress ($sequence) and one equals accepted. Read the final display independently."

    // Restrict the verifier to an independent transcription. Prose can contradict both the
    // accepted keys and the observed value, even when the model emits verified=true.
    fun corroborates(text: String): Boolean {
        val cleaned = text.trim().removePrefix("=").trim()
        val value = decimal(KeypadSequence.normalize(cleaned)) ?: return false
        return readout?.compareTo(value) == 0
    }

    enum class Check { READY, WAIT, MISMATCH, RESULT_CONFLICT, LOST }

    data class Plan(
        val key: Char? = null,
        val nodeId: String? = null,
        val guidance: String,
        val panelVisible: Boolean,
        val layout: Map<Char, String> = emptyMap(),
        val launchOnly: Boolean = false,
        val zeroBaseline: Boolean = false,
    ) {
        fun allows(action: TypedUiAction, nodes: List<ParsedSummaryNode>, locked: Boolean): Boolean {
            if (action is TypedUiAction.Wait || action is TypedUiAction.TakeOver) return true
            if (launchOnly) return !locked && action is TypedUiAction.Launch
            if (action is TypedUiAction.ClickNode && nodeId == action.nodeId) return true
            if (locked || action is TypedUiAction.Type || action is TypedUiAction.SetNodeText) return false
            if (action is TypedUiAction.ClickNode) {
                val target = nodes.singleOrNull { it.nodeId == action.nodeId } ?: return false
                if (keyOf(target) != null) return false
                return !panelVisible || (target.displayLabel != null &&
                    target.resourceId.substringAfterLast('/') !in setOf("formula", "expression", "result") &&
                    !target.editable)
            }
            if (action is TypedUiAction.Tap && panelVisible) {
                val hits = nodes.filter { it.bounds?.contains(action.x, action.y) == true }
                return hits.none { keyOf(it) != null } &&
                    hits.any { it.clickable && !it.editable && it.displayLabel != null }
            }
            return !panelVisible || action == TypedUiAction.Back
        }
    }

    private fun sameWindow(bundle: ObservationBundle): Boolean {
        val bound = bundle.boundWindow ?: return false
        return bound.packageName.isNotBlank() && window?.let {
            it.matchesIdentity(bound) && it.windowId == bound.windowId
        } != false
    }

    fun plan(bundle: ObservationBundle, nodes: List<ParsedSummaryNode>, modeConfirmed: Boolean): Plan {
        fun blocked(reason: String, panel: Boolean = true) = Plan(guidance = reason, panelVisible = panel)
        if (complete) return blocked("$proof Read only. Call finish now.")
        if (waiting) return blocked("Accepted key awaiting observation. No further input.")
        if (!started && bundle.undrawnDisplay) {
            return Plan(guidance = "Launch the requested app first. No input is available.", panelVisible = false, launchOnly = true)
        }
        if (!bundle.reliableTree || !sameWindow(bundle)) return blocked("A live, complete keypad tree is required.")
        val formulas = fields(nodes, "formula", "expression")
        val keys = nodes.mapNotNull { n -> keyOf(n)?.let { it to n } }.groupBy({ it.first }, { it.second })
        if (formulas.isEmpty() && keys.keys.count(Char::isDigit) < 3 && '=' !in keys) {
            return blocked("Navigate to the requested settings or keypad. Reobserve after each Back.", false)
        }
        if (request.mode != null && !modeConfirmed) {
            return blocked("Confirm the requested mode in settings before pressing any key.")
        }
        val field = formulas.singleOrNull() ?: return blocked("Cannot uniquely identify the formula field.")
        val value = read(field)
        // An unknown prior expression is neither our prefix nor permission to erase it.
        val clearFirst = !cleared && confirmed == 0 && request.requireClear
        if (!clearFirst && value != sequence.take(confirmed) && !(confirmed == 0 && value == "0")) {
            return blocked("The formula differs from the confirmed prefix. Do not clear or replay.")
        }
        val next = if (clearFirst) 'C' else sequence[confirmed]
        val required = ("0123456789" + sequence + if (clearFirst) "C" else "").toSet()
        val layout = mutableMapOf<Char, String>()
        for (key in required) {
            val node = keys[key]?.singleOrNull() ?: return blocked("Key '$key' is missing or ambiguous.")
            val b = node.bounds ?: return blocked("Key bounds unavailable.")
            if (b.isEmpty || b.left < 0 || b.top < 0 || b.right > bundle.coordinateSpace.displayWidth ||
                b.bottom > bundle.coordinateSpace.displayHeight ||
                nodes.any { it !== node && it.clickable && it.bounds?.contains(b.centerX(), b.centerY()) == true &&
                    (it.nodeId != node.parentId || !it.bounds.contains(b) || keyOf(it) != null) }
            ) return blocked("Key outside the screen or covered.")
            if (key != 'C') layout[key] = b.toShortString()
        }
        if (panel != null && layout != panel) return blocked("The keypad layout changed. Stop input.")
        val id = keys.getValue(next).single().nodeId
        return Plan(next, id, "Confirmed $progress. Use ClickNode '$id' for '$next'. No extra keys.", true, layout,
            zeroBaseline = value == "0")
    }

    fun accepted(plan: Plan, bundle: ObservationBundle) {
        check(!waiting && !complete && plan.key != null && sameWindow(bundle))
        window = bundle.boundWindow
        lastSnapshot = bundle.snapshotId
        initialZero = plan.key == '0' && confirmed == 0 && plan.zeroBaseline
        panel = plan.layout
        pending = plan.key
    }

    /** Matching previews do not prove submission. Require replacement or removal of the formula. */
    fun observe(bundle: ObservationBundle, nodes: List<ParsedSummaryNode>): Check {
        if (!started) return Check.READY
        if (!bundle.reliableTree || bundle.snapshotId == lastSnapshot) return Check.WAIT
        if (!sameWindow(bundle)) return Check.LOST
        val formulas = fields(nodes, "formula", "expression")
        if (formulas.size > 1) return Check.WAIT
        val value = formulas.singleOrNull()?.let(::read)
        val key = pending
        if (submitted) {
            if (value == sequence.dropLast(1)) return Check.WAIT
            val result = if (value.isNullOrBlank()) {
                fields(nodes, "result", "result_final").singleOrNull()?.let(::read)?.removePrefix("=")
            } else value
            val number = result?.let(::decimal) ?: return Check.WAIT
            if (readout?.compareTo(number)?.let { it != 0 } == true ||
                !KeypadArithmetic.consistent(sequence, request.mode, number)
            ) return Check.RESULT_CONFLICT
            readout = number
            confirmed = sequence.length
        } else if (key == 'C') {
            if (value !in setOf("", "0")) return Check.WAIT
            cleared = true
        } else {
            val previous = sequence.take(confirmed)
            if (value == null) return Check.WAIT
            if (key != null && (value == previous || confirmed == 0 && value == "0" && (key != '0' || initialZero))) return Check.WAIT
            if (value != (if (key == null) previous else previous + key) &&
                !(key == null && confirmed == 0 && value == "0")
            ) return Check.MISMATCH
            if (key != null) confirmed++
        }
        pending = null
        return Check.READY
    }

    companion object {
        private val DECIMAL = Regex("""-?(?:\d{1,128}|\d{1,3}(?:,\d{3}){1,41})(?:\.\d{1,128})?""")
        private fun decimal(value: String) = value.takeIf { DECIMAL.matches(it) }?.replace(",", "")?.toBigDecimalOrNull()
    }
}

/** A contradiction veto only. A computed result is never evidence of a displayed value. */
internal object KeypadArithmetic {
    private val term = Regex("""([+*/-]?)(\d+(?:\.\d+)?)(%?)""")

    fun consistent(sequence: String, mode: String?, shown: BigDecimal): Boolean {
        fun matches(proportional: Boolean): Boolean {
            var sum = BigDecimal.ZERO
            var product = BigDecimal.ZERO
            var divided = false
            for (match in term.findAll(sequence)) {
                val (operator, digits, percent) = match.destructured
                if (operator == "+" || operator == "-") {
                    sum += product
                }
                var n = digits.toBigDecimal()
                if (percent.isNotEmpty()) {
                    n = n.movePointLeft(2)
                    if (proportional && (operator == "+" || operator == "-")) n *= sum
                }
                product = when (operator) {
                    "*" -> product * n
                    "/" -> {
                        if (n.signum() == 0) return false
                        divided = true
                        product.divide(n, MathContext.DECIMAL128)
                    }
                    "-" -> -n
                    else -> n
                }
            }
            val expected = sum + product
            if (shown.compareTo(expected) == 0) return true
            // A recurring division may be rounded to the visible precision. Never accept
            // an integer approximation or infer a display from the expected result.
            return divided && shown.scale() >= 4 && shown.precision() >= 8 &&
                shown.compareTo(expected.setScale(shown.scale(), RoundingMode.HALF_UP)) == 0
        }
        return (mode != "按数值计算" && matches(true)) || (mode != "按比例计算" && matches(false))
    }
}
