package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.PhoneAgentProgressTracker.PageObservationState
import com.kiyori.runtime.tools.agent.PhoneAgentProgressTracker.ParsedSummaryNode
import com.kiyori.runtime.tools.agent.session.ObservationBundle
import com.kiyori.runtime.tools.agent.session.ActionReceipt
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import kotlinx.coroutines.delay

internal fun canResumeAfterUnknown(receipt: ActionReceipt): Boolean =
    receipt.status == ReceiptStatus.EFFECT_OBSERVED ||
        receipt.status == ReceiptStatus.REJECTED_BEFORE_SEND && receipt.eventsSent == 0

internal val ObservationBundle.undrawnDisplay: Boolean
    get() = !hasVisualFrame && !hasNodeTree && boundWindow?.packageName.isNullOrBlank() &&
        evidenceQuality == "LIVE" && !windowFromCache && boundsSettled && !isSensitiveOrSecure

/** Short read-only reconciliation. No policy here can dispatch, restart or acquire a screen. */
internal object ScreenEvidenceReader {
    data class Sample(
        val bundle: ObservationBundle,
        val failure: String? = null,
        val reads: Int = 1,
    )

    private val submit = setOf("提交", "确认提交", "发送", "保存", "确定", "等于", "=", "submit", "send", "save", "confirm")

    data class ExpectedChange(val label: String?, val checked: Boolean? = null)

    fun expectedChange(choice: ScreenChoice?, target: String?): ExpectedChange? = when {
        choice != null -> ExpectedChange(choice.label, !choice.checked)
        target != null && target.trim().lowercase() in submit -> ExpectedChange(target.trim())
        else -> null
    }

    suspend fun read(
        keypad: KeypadEvidence?,
        before: PageObservationState?,
        expected: ExpectedChange?,
        active: () -> Boolean,
        allowInitialLaunch: Boolean = false,
        sample: suspend () -> ObservationBundle,
    ): Sample? {
        for (index in 0..3) {
            if (index > 0) delay(80L shl (index - 1))
            if (!active()) return null
            val bundle = sample()
            if (!active()) return null
            if ("SESSION_LOST" in bundle.diagnostic) return Sample(bundle, "SESSION_LOST", index + 1)
            val failure = when {
                bundle.isSensitiveOrSecure -> "SENSITIVE_SCREEN"
                // VISUAL_ONLY intentionally lacks a semantic tree and carries the last verified package metadata;
                // WINDOW_CACHED is the error state when a requested tree read failed.
                (bundle.windowFromCache && bundle.evidenceQuality != "VISUAL_ONLY") || !bundle.boundsSettled ||
                    bundle.evidenceQuality !in setOf("LIVE", "VISUAL_ONLY", "COMPAT_VISUAL") -> "OBSERVATION_UNSTABLE"
                allowInitialLaunch && keypad?.started != true && bundle.undrawnDisplay -> null
                keypad != null && !bundle.reliableTree -> "KEYPAD_TREE_UNAVAILABLE"
                keypad?.started == true -> {
                    val nodes = PhoneAgentProgressTracker.parseNodes(bundle.nodeSummary ?: bundle.accessibilityObservation?.agentSummary)
                    when (keypad.observe(bundle, nodes)) {
                        KeypadEvidence.Check.READY -> null
                        KeypadEvidence.Check.WAIT -> "KEYPAD_EFFECT_PENDING"
                        KeypadEvidence.Check.RESULT_CONFLICT -> "KEYPAD_RESULT_CONFLICT"
                        KeypadEvidence.Check.LOST -> "KEYPAD_WINDOW_CHANGED"
                        KeypadEvidence.Check.MISMATCH -> "KEYPAD_SEQUENCE_MISMATCH"
                    }
                }
                expected != null && before != null && !confirmed(before, bundle, expected) -> "ACTION_EFFECT_PENDING"
                else -> null
            }
            if (failure == null || index == 3 || failure !in setOf(
                    "OBSERVATION_UNSTABLE", "KEYPAD_TREE_UNAVAILABLE", "KEYPAD_EFFECT_PENDING", "ACTION_EFFECT_PENDING",
                )
            ) return Sample(bundle, failure, index + 1)
        }
        return null
    }

    private fun confirmed(before: PageObservationState, bundle: ObservationBundle, expected: ExpectedChange): Boolean {
        if (!bundle.reliableTree || bundle.snapshotId == before.snapshotId) return false
        val nodes: List<ParsedSummaryNode> = PhoneAgentProgressTracker.parseNodes(
            bundle.nodeSummary ?: bundle.accessibilityObservation?.agentSummary,
        )
        val bound = bundle.boundWindow ?: return false
        if (bound.packageName != before.packageName) return false
        if (expected.checked != null) {
            val label = expected.label ?: return false
            val choice = ScreenChoice.resolve(nodes).singleOrNull { it.label == label } ?: return false
            return choice.checked == expected.checked
        }
        // Only a transition away from the actionable submit target qualifies. A clock,
        // a changed banner or another checkbox is not evidence that a submission completed.
        val page = PhoneAgentProgressTracker.computePageIdentityKey(bound.packageName, bound.windowId, nodes, bundle.pageKey)
        val submitGone = nodes.none { it.enabled && it.displayLabel == expected.label }
        val inputCleared = before.nodes.any { it.editable && it.text.isNotBlank() && !it.password } &&
            nodes.any { it.editable && it.text.isBlank() && !it.password }
        return inputCleared || submitGone && (bound.windowId != before.windowId || page != before.pageIdentityKey)
    }
}
