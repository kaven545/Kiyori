package com.kiyori.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStepRecord
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import java.util.Locale

/** Shared by the running conversation, the window manager and persisted history. */
@Composable
internal fun screenObservationLabel(channel: String): String {
    val prefix = channel.substringBefore('_').takeIf { it == "V1" || it == "V2" }
    val label = stringResource(when (channel.substringAfterLast('_')) {
        "SEMANTIC" -> R.string.screen_control_tree
        "TREE" -> R.string.screen_control_tree_only
        "PARTIAL" -> R.string.screen_control_partial_tree
        "VISUAL" -> R.string.screen_control_visual
        else -> R.string.screen_control_no_frame
    })
    return listOfNotNull(prefix, label).joinToString(" ")
}

@Composable
internal fun PhoneAutomationTaskStepRecord.receiptLabel(): String = receiptStatusLabel(receipt)

@Composable
internal fun receiptStatusLabel(receipt: ReceiptStatus?): String = stringResource(when (receipt) {
    ReceiptStatus.ACCEPTED -> R.string.screen_control_accepted
    ReceiptStatus.EFFECT_OBSERVED -> R.string.screen_control_observed
    ReceiptStatus.NO_EFFECT -> R.string.screen_control_unchanged
    ReceiptStatus.OUTCOME_UNKNOWN -> R.string.screen_control_pending
    ReceiptStatus.REJECTED_BEFORE_SEND -> R.string.screen_control_not_sent
    ReceiptStatus.REJECTED_BY_SYSTEM, ReceiptStatus.REVOKED -> R.string.screen_control_stopped
    null -> R.string.screen_control_recorded
})

@Composable
internal fun PhoneAutomationTaskStepRecord.timingLabel(): String {
    fun seconds(ms: Long) = String.format(Locale.getDefault(), "%.2f", ms / 1000.0)
    val total = stringResource(R.string.screen_control_total, seconds(elapsedMs))
    return durationMs?.let { stringResource(R.string.screen_control_duration, seconds(it)) + " · " + total } ?: total
}
