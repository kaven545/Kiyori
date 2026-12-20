package com.kiyori.feature.chat.components.part

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.platform.util.SmokeAssessment

@Composable
internal fun SmokeAssessment.label(): String =
    when (outcome) {
        SmokeAssessment.Outcome.CHECKED -> stringResource(R.string.trace_smoke_checked, framesRun)
        SmokeAssessment.Outcome.RAN_ONLY -> stringResource(R.string.trace_smoke_ran_only, framesRun)
        SmokeAssessment.Outcome.ASSERTION_FAILED -> stringResource(R.string.trace_smoke_assertion_failed, missingCount)
        SmokeAssessment.Outcome.INCOMPLETE -> stringResource(R.string.trace_smoke_incomplete)
        SmokeAssessment.Outcome.BUDGET_EXCEEDED -> stringResource(R.string.trace_smoke_budget_exceeded)
        SmokeAssessment.Outcome.TIMEOUT -> stringResource(R.string.trace_smoke_timeout)
        SmokeAssessment.Outcome.RUNTIME_ERROR -> stringResource(R.string.trace_smoke_runtime_error)
        SmokeAssessment.Outcome.LEGACY -> stringResource(R.string.trace_smoke_legacy)
        SmokeAssessment.Outcome.UNAVAILABLE -> stringResource(R.string.trace_smoke_unavailable)
    }
