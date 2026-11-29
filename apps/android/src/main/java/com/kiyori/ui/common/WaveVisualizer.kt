package com.kiyori.ui.common

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow

/**
 * 现代化多层次声波可视化组件
 * 支持实时麦克风音量响应、AI 朗读律动、暂停态以及静默待机态。
 */
@Composable
fun WaveVisualizer(
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    volumeFlow: Flow<Float>? = null,
    waveColor: Color = Color.White,
    activeWaveColor: Color = Color(0xFF00B0FF),
    accentColor: Color = activeWaveColor.copy(alpha = 0.72f),
    isPaused: Boolean = false,
    isSpeaking: Boolean = false,
    onToggleActive: () -> Unit = {}
) {
    var currentVolume by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(volumeFlow) {
        if (volumeFlow == null) {
            currentVolume = 0f
        } else {
            volumeFlow.collect { volume ->
                currentVolume = volume.coerceIn(0f, 1f)
            }
        }
    }

    val animatedVolume by animateFloatAsState(
        targetValue = if (isPaused) 0f else currentVolume,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "animated_volume"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "wave_animation")
    val pulseAnimation by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_animation"
    )

    val speakingWave by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "speaking_wave"
    )

    val glowAnimation by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_animation"
    )

    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "rotation"
    )

    val counterRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(5600, easing = LinearEasing), RepeatMode.Restart),
        label = "counter_rotation"
    )

    val waves = listOf(0.0f, 0.33f, 0.66f)
    val animatedScales = waves.map { offset ->
        infiniteTransition.animateFloat(
            initialValue = 0.28f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
                initialStartOffset = StartOffset((offset * 2400).toInt())
            ),
            label = "wave_scale_$offset"
        )
    }

    Box(
        modifier = modifier
            .size(if (isActive) 220.dp else 120.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onToggleActive() }
            )
    ) {
        if (isActive) {
            val speakingEnergy = if (isSpeaking && !isPaused) {
                0.28f + 0.22f * ((sin(speakingWave * 2f * PI).toFloat() + 1f) * 0.5f)
            } else {
                0f
            }
            val energy = maxOf(animatedVolume, speakingEnergy).coerceIn(0f, 1f)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxRadius = size.minDimension / 2f
                val baseRadius = maxRadius * (0.48f + energy * 0.24f) * pulseAnimation

                // 底层柔和光晕
                val auraRadius = (maxRadius * (0.76f + energy * 0.24f)).coerceAtMost(maxRadius)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeWaveColor.copy(alpha = if (isPaused) 0.14f else 0.30f + energy * 0.22f),
                            accentColor.copy(alpha = if (isPaused) 0.06f else 0.14f + energy * 0.12f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = auraRadius
                    ),
                    radius = auraRadius,
                    center = center
                )

                // 能量扩散涟漪（说话或朗读时呈现律动感）
                if (!isPaused && energy > 0.06f) {
                    animatedScales.forEach { ripple ->
                        val t = ripple.value
                        val rippleRadius = maxRadius * (0.42f + t * 0.54f)
                        val rippleAlpha = ((1f - t) * (0.18f + energy * 0.36f)).coerceIn(0f, 0.55f)
                        drawCircle(
                            color = activeWaveColor.copy(alpha = rippleAlpha),
                            radius = rippleRadius,
                            center = center,
                            style = Stroke(width = (1.5f + (1f - t) * 2.5f).dp.toPx())
                        )
                    }
                }

                // 主旋转梯度圆环
                val primaryStroke = (2.5f + energy * 6.5f).dp.toPx()
                rotate(rotation, center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                activeWaveColor.copy(alpha = if (isPaused) 0.30f else 0.78f),
                                accentColor.copy(alpha = if (isPaused) 0.22f else 0.90f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = 210f,
                        useCenter = false,
                        style = Stroke(width = primaryStroke, cap = StrokeCap.Round),
                        size = Size(baseRadius * 2f, baseRadius * 2f),
                        topLeft = Offset(center.x - baseRadius, center.y - baseRadius)
                    )
                }

                // 反向副圆环
                val secondaryRadius = baseRadius * (0.86f + energy * 0.08f)
                val secondaryStroke = (1.8f + energy * 3.8f).dp.toPx()
                rotate(counterRotation, center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                waveColor.copy(alpha = if (isPaused) 0.18f else 0.52f),
                                activeWaveColor.copy(alpha = if (isPaused) 0.20f else 0.68f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        startAngle = 120f,
                        sweepAngle = 150f,
                        useCenter = false,
                        style = Stroke(width = secondaryStroke, cap = StrokeCap.Round),
                        size = Size(secondaryRadius * 2f, secondaryRadius * 2f),
                        topLeft = Offset(center.x - secondaryRadius, center.y - secondaryRadius)
                    )
                }
            }
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerRadius = size.minDimension * 0.5f * pulseAnimation
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeWaveColor.copy(alpha = glowAnimation * 0.32f),
                            activeWaveColor.copy(alpha = 0f)
                        ),
                        center = center,
                        radius = outerRadius * 1.15f
                    ),
                    center = center,
                    radius = outerRadius
                )
            }

            animatedScales.forEach { animatedScale ->
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha((1f - animatedScale.value) * 0.42f)
                ) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension / 2f * animatedScale.value
                    drawCircle(
                        color = activeWaveColor.copy(alpha = 0.72f),
                        center = center,
                        radius = radius,
                        style = Stroke(width = (1.5f + animatedScale.value * 1.5f).dp.toPx())
                    )
                }
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val innerRadius = size.minDimension * 0.19f * pulseAnimation
                drawCircle(
                    color = activeWaveColor.copy(alpha = 0.9f),
                    style = Stroke(width = 2.dp.toPx()),
                    center = center,
                    radius = innerRadius
                )
            }
        }
    }
}
