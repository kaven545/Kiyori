package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.PhoneAgentProgressTracker.ParsedSummaryNode
import com.kiyori.runtime.tools.agent.session.TypedUiAction
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A label belongs to a control, not to whichever text was serialized closest to it. */
internal data class ScreenChoice(
    val control: ParsedSummaryNode,
    val title: ParsedSummaryNode?,
    val label: String?,
) {
    val checked get() = control.checked || control.selected

    private fun covers(node: ParsedSummaryNode): Boolean =
        node == control || node == title || node.nodeId == control.parentId ||
            node.clickable && control.bounds?.let { node.bounds?.contains(it) } == true

    companion object {
        private fun isChoice(n: ParsedSummaryNode): Boolean = n.checkable ||
            n.role.substringAfterLast('.') in setOf("RadioButton", "CheckBox", "Switch", "CompoundButton")

        private fun isLabel(n: ParsedSummaryNode): Boolean {
            val label = n.displayLabel ?: return false
            if (n.password || n.editable || PhoneAgentProgressTracker.isNavigationBackLabel(label) ||
                PhoneAgentProgressTracker.isVolatileNumericOrClock(label)
            ) return false
            val id = n.resourceId.substringAfterLast('/').lowercase()
            return "summary" !in id && "desc" !in id && "subtitle" !in id && "example" !in id &&
                label !in setOf("已选中", "选中", "未选中", "开启", "关闭", "checked", "unchecked")
        }

        fun resolve(nodes: List<ParsedSummaryNode>): List<ScreenChoice> {
            val controls = nodes.filter(::isChoice)
            if (controls.isEmpty()) return emptyList()
            val labels = nodes.filter { !isChoice(it) && isLabel(it) && it.bounds != null }
            val choices = controls.map { control ->
                val title = if (isLabel(control)) control else titleFor(control, labels, nodes, controls)
                ScreenChoice(control, title, title?.displayLabel)
            }
            val counts = choices.groupingBy { it.label }.eachCount()
            return choices.map { if (counts[it.label] == 1) it else it.copy(label = null) }
        }

        private fun enclosingRow(
            control: ParsedSummaryNode,
            nodes: List<ParsedSummaryNode>,
            controls: List<ParsedSummaryNode>,
        ): ParsedSummaryNode? {
            val cb = control.bounds ?: return null
            return nodes.filter { node ->
                node !== control &&
                    !isChoice(node) &&
                    node.bounds != null &&
                    node.bounds.contains(cb) &&
                    controls.none { other -> other !== control && other.bounds != null && node.bounds.contains(other.bounds) }
            }.minByOrNull { it.area }
        }

        private fun titleFor(
            control: ParsedSummaryNode,
            labels: List<ParsedSummaryNode>,
            nodes: List<ParsedSummaryNode>,
            controls: List<ParsedSummaryNode>,
        ): ParsedSummaryNode? {
            val cb = control.bounds ?: return null
            val row = enclosingRow(control, nodes, controls)
            val candidates = labels.filter { n ->
                val b = requireNotNull(n.bounds)
                val overlap = min(cb.bottom, b.bottom) - max(cb.top, b.top)
                val dy = abs(cb.centerY() - b.centerY())
                val sameRow = when {
                    row != null -> row.bounds!!.contains(b)
                    control.parentId == null -> true
                    else -> control.parentId == n.parentId || control.parentId == n.nodeId
                }
                val nearestChoice = controls.none { other ->
                    other !== control && other.bounds != null &&
                        abs(other.bounds.centerY() - b.centerY()) < dy
                }
                sameRow && nearestChoice && (overlap > 0 || dy <= max(cb.height(), 96)) && n.displayLabel!!.length <= 40
            }
            val ranked = candidates.groupBy { n ->
                val id = n.resourceId.substringAfterLast('/').lowercase()
                val y = requireNotNull(n.bounds).centerY()
                val priority = when {
                    "title" in id || "label" in id -> 0
                    y <= cb.centerY() -> 1
                    else -> 2
                }
                priority * 10_000 + abs(y - cb.centerY())
            }
            // A tie is not a reason to choose the first node in traversal order.
            return ranked.minByOrNull { it.key }?.value?.singleOrNull()
        }

        fun hit(nodes: List<ParsedSummaryNode>, action: TypedUiAction): ScreenChoice? {
            val target = when (action) {
                is TypedUiAction.ClickNode -> nodes.singleOrNull { it.nodeId == action.nodeId }
                is TypedUiAction.Tap -> nodes.filter { it.bounds?.contains(action.x, action.y) == true }.minByOrNull { it.area }
                else -> null
            } ?: return null
            return resolve(nodes).singleOrNull { it.covers(target) }
        }
    }
}
