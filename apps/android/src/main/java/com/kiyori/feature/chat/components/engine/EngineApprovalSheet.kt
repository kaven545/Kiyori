package com.kiyori.feature.chat.components.engine

import androidx.compose.runtime.Composable
import com.kiyori.capability.engines.InteractionAnswer
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.UserDecision

/** 兼容入口，转发至共享 `com.kiyori.ui.engines.EngineApprovalSheet` 唯一实现。 */
@Composable
fun EngineApprovalSheet(
    request: PendingRequestRef?,
    queueIndex: Int = 1,
    queueTotal: Int = 1,
    onDismiss: () -> Unit,
    onDecide: (PendingRequestRef, UserDecision) -> Unit,
    onSubmitAnswer: ((PendingRequestRef, InteractionAnswer) -> Unit)? = null,
) = com.kiyori.ui.engines.EngineApprovalSheet(
    request = request,
    queueIndex = queueIndex,
    queueTotal = queueTotal,
    onDismiss = onDismiss,
    onDecide = onDecide,
    onSubmitAnswer = onSubmitAnswer,
)
