package com.kiyori.feature.startup.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion

/**
 * 平滑进度条：直接使用单个 Animatable 过渡到最新目标值，避免并发取消时从旧进度回跳，并遵守减弱动效设置。
 */
@Composable
fun SmoothLinearProgressIndicator(
        progress: Float,
        modifier: Modifier = Modifier,
        height: Dp = 8.dp,
        trackColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceVariant,
        progressColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
        @Suppress("UNUSED_PARAMETER") intermediateSteps: Int = 8,
        @Suppress("UNUSED_PARAMETER") stepDuration: Int = 80,
        @Suppress("UNUSED_PARAMETER") minProgressDelta: Float = 0.05f
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val clampedProgress = progress.coerceIn(0f, 1f)
    val animatedProgress = remember { Animatable(clampedProgress) }

    LaunchedEffect(clampedProgress, reducedMotion) {
        if (reducedMotion) {
            animatedProgress.snapTo(clampedProgress)
        } else {
            animatedProgress.animateTo(
                targetValue = clampedProgress,
                animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
            )
        }
    }

    LinearProgressIndicator(
            progress = { animatedProgress.value },
            modifier = modifier.fillMaxWidth().height(height),
            trackColor = trackColor,
            color = progressColor,
            strokeCap = StrokeCap.Round
    )
}
