package com.kiyori.feature.chat.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.ToolProgressEvent

/**
 * GROUP-11：Agent 与 Classic 输入样式共用的进度投影模型。
 * - `determinateProgress == null` 表示未知进度（不确定忙碌状态），绝不编码为固定 30% 或满格；
 * - 仅当有真实可计算比例（`0f..1f`）时才输出确定进度及辅助服务进度范围。
 */
data class ChatInputProgressPresentation(
    val color: Color,
    val message: String,
    val determinateProgress: Float?,
) {
    val isIndeterminate: Boolean get() = determinateProgress == null
}

fun resolveChatInputProgressPresentation(
    inputState: InputProcessingState,
    toolProgressEvent: ToolProgressEvent?,
    baseColor: Color,
    baseMessage: String,
): ChatInputProgressPresentation {
    var message = baseMessage
    var determinateProgress: Float? = when (inputState) {
        is InputProcessingState.ToolProgress ->
            inputState.progress.takeIf { it in 0f..1f && !it.isNaN() }
        else -> null
    }

    if (inputState is InputProcessingState.ExecutingTool && toolProgressEvent != null) {
        if (inputState.toolName.contains(toolProgressEvent.toolName)) {
            determinateProgress = toolProgressEvent.progress.takeIf { it in 0f..1f && !it.isNaN() }
            if (toolProgressEvent.message.isNotBlank()) {
                message = toolProgressEvent.message
            }
        }
    }

    if (inputState is InputProcessingState.Summarizing && toolProgressEvent != null) {
        if (toolProgressEvent.toolName == ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME) {
            determinateProgress = toolProgressEvent.progress.takeIf { it in 0f..1f && !it.isNaN() }
            if (toolProgressEvent.message.isNotBlank()) {
                message = toolProgressEvent.message
            }
        }
    }

    return ChatInputProgressPresentation(
        color = baseColor,
        message = message,
        determinateProgress = determinateProgress,
    )
}

/**
 * 统一线性进度指示器（GROUP-11）：
 * - 当 `progress` 为 `0f..1f` 时渲染确定进度条并向无障碍服务报告精确比例；
 * - 当 `progress` 为 `null` 或 `< 0f` 时渲染不确定忙碌指示（减少动画模式下柔和淡色条，不再伪造静止 30%）。
 */
@Composable
fun SimpleLinearProgressIndicator(
    progress: Float? = null,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
) {
    val determinate = progress?.takeIf { it in 0.0f..1.0f && !it.isNaN() }
    val reducedMotion = rememberKiyoriReducedMotion()

    BoxWithConstraints(
        modifier = modifier
            .height(4.dp)
            .fillMaxWidth()
            .background(
                color = trackColor,
                shape = KiyoriUiShapes.pill
            )
            .semantics {
                progressBarRangeInfo = if (determinate != null) {
                    ProgressBarRangeInfo(current = determinate, range = 0f..1f)
                } else {
                    ProgressBarRangeInfo.Indeterminate
                }
            }
    ) {
        if (determinate != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(determinate)
                    .fillMaxHeight()
                    .background(
                        color = color,
                        shape = KiyoriUiShapes.pill
                    )
            )
        } else if (reducedMotion) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .background(
                        color = color.copy(alpha = 0.45f),
                        shape = KiyoriUiShapes.pill
                    )
            )
        } else {
            val transition = rememberInfiniteTransition(label = "indeterminateLinearProgress")
            val fraction by transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1200, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "indeterminateSlide"
            )
            val segmentWidth = maxWidth * 0.35f
            val xOffset = maxWidth * fraction
            Box(
                modifier = Modifier
                    .offset(x = xOffset)
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .background(
                        color = color,
                        shape = KiyoriUiShapes.pill
                    )
            )
        }
    }
}
