package com.kiyori.feature.toolbox.weather.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherVisualCategory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 原生多层次矢量天气图标：
 * - 零位图/SVG 解码开销，在 18dp 首页胶囊至 88dp 天气页 Hero 均保持极致锐利；
 * - 完整支持白天/夜间变体与 20 种精细气象状态。
 */
@Composable
fun WeatherConditionIcon(
    condition: WeatherCondition,
    isDay: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)

        when (condition.category) {
            WeatherVisualCategory.CLEAR -> {
                if (isDay) {
                    drawRadiantSun(center = Offset(w * 0.5f, h * 0.5f), radius = s * 0.27f)
                } else {
                    drawCrescentMoon(center = Offset(w * 0.52f, h * 0.52f), radius = s * 0.30f)
                }
            }

            WeatherVisualCategory.PARTLY_CLOUDY -> {
                if (isDay) {
                    drawRadiantSun(center = Offset(w * 0.65f, h * 0.35f), radius = s * 0.19f)
                } else {
                    drawCrescentMoon(center = Offset(w * 0.67f, h * 0.34f), radius = s * 0.19f)
                }
                drawSoftCloud(
                    origin = Offset(w * 0.12f, h * 0.42f),
                    width = w * 0.74f,
                    height = h * 0.44f,
                    topTint = Color(0xFFFFFFFF),
                    bottomTint = Color(0xFFDCE7F3),
                )
            }

            WeatherVisualCategory.OVERCAST -> {
                drawSoftCloud(
                    origin = Offset(w * 0.24f, h * 0.22f),
                    width = w * 0.64f,
                    height = h * 0.38f,
                    topTint = Color(0xFFCBD5E1),
                    bottomTint = Color(0xFF94A3B8),
                )
                drawSoftCloud(
                    origin = Offset(w * 0.10f, h * 0.40f),
                    width = w * 0.76f,
                    height = h * 0.44f,
                    topTint = Color(0xFFF1F5F9),
                    bottomTint = Color(0xFFCBD5E1),
                )
            }

            WeatherVisualCategory.FOG,
            WeatherVisualCategory.HAZE,
            -> {
                val mistColor = if (condition == WeatherCondition.SAND_DUST) {
                    Color(0xFFD9B382)
                } else {
                    Color(0xFFCBD5E1)
                }
                drawSoftCloud(
                    origin = Offset(w * 0.14f, h * 0.20f),
                    width = w * 0.72f,
                    height = h * 0.40f,
                    topTint = Color(0xFFE2E8F0),
                    bottomTint = Color(0xFF94A3B8),
                )
                val stroke = s * 0.075f
                listOf(0.68f, 0.80f, 0.91f).forEachIndexed { i, yFrac ->
                    val left = w * (0.16f + i * 0.06f)
                    val right = w * (0.84f - (i % 2) * 0.10f)
                    drawLine(
                        color = mistColor.copy(alpha = 0.92f - i * 0.15f),
                        start = Offset(left, h * yFrac),
                        end = Offset(right, h * yFrac),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }

            WeatherVisualCategory.RAIN,
            WeatherVisualCategory.HEAVY_RAIN,
            -> {
                drawSoftCloud(
                    origin = Offset(w * 0.12f, h * 0.16f),
                    width = w * 0.76f,
                    height = h * 0.44f,
                    topTint = Color(0xFFE2E8F0),
                    bottomTint = Color(0xFF94A3B8),
                )
                val dropColor = if (condition.category == WeatherVisualCategory.HEAVY_RAIN) {
                    Color(0xFF38BDF8)
                } else {
                    Color(0xFF60A5FA)
                }
                val count = if (condition.category == WeatherVisualCategory.HEAVY_RAIN) 4 else 3
                val stroke = s * 0.075f
                for (i in 0 until count) {
                    val x = w * (0.28f + i * (0.44f / (count - 1).coerceAtLeast(1)))
                    val topY = h * (0.67f + (i % 2) * 0.05f)
                    val botY = topY + h * 0.17f
                    drawLine(
                        color = dropColor,
                        start = Offset(x, topY),
                        end = Offset(x - w * 0.05f, botY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }

            WeatherVisualCategory.SLEET -> {
                drawSoftCloud(
                    origin = Offset(w * 0.12f, h * 0.16f),
                    width = w * 0.76f,
                    height = h * 0.44f,
                    topTint = Color(0xFFE2E8F0),
                    bottomTint = Color(0xFF94A3B8),
                )
                drawLine(
                    color = Color(0xFF60A5FA),
                    start = Offset(w * 0.34f, h * 0.67f),
                    end = Offset(w * 0.29f, h * 0.85f),
                    strokeWidth = s * 0.07f,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = Color(0xFFE0F2FE),
                    radius = s * 0.065f,
                    center = Offset(w * 0.54f, h * 0.76f),
                )
                drawLine(
                    color = Color(0xFF60A5FA),
                    start = Offset(w * 0.72f, h * 0.67f),
                    end = Offset(w * 0.67f, h * 0.85f),
                    strokeWidth = s * 0.07f,
                    cap = StrokeCap.Round,
                )
            }

            WeatherVisualCategory.SNOW -> {
                drawSoftCloud(
                    origin = Offset(w * 0.12f, h * 0.16f),
                    width = w * 0.76f,
                    height = h * 0.44f,
                    topTint = Color(0xFFF8FAFC),
                    bottomTint = Color(0xFFCBD5E1),
                )
                val flakes = listOf(
                    Offset(w * 0.30f, h * 0.73f),
                    Offset(w * 0.52f, h * 0.82f),
                    Offset(w * 0.72f, h * 0.72f),
                )
                flakes.forEach { center ->
                    drawSnowflakeDot(center, s * 0.068f)
                }
            }

            WeatherVisualCategory.THUNDERSTORM -> {
                drawSoftCloud(
                    origin = Offset(w * 0.12f, h * 0.14f),
                    width = w * 0.76f,
                    height = h * 0.44f,
                    topTint = Color(0xFFCBD5E1),
                    bottomTint = Color(0xFF64748B),
                )
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.52f)
                    lineTo(w * 0.39f, h * 0.74f)
                    lineTo(w * 0.51f, h * 0.74f)
                    lineTo(w * 0.44f, h * 0.93f)
                    lineTo(w * 0.66f, h * 0.67f)
                    lineTo(w * 0.54f, h * 0.67f)
                    close()
                }
                drawPath(path = bolt, color = Color(0xFFFACC15))
                drawLine(
                    color = Color(0xFF60A5FA),
                    start = Offset(w * 0.27f, h * 0.68f),
                    end = Offset(w * 0.22f, h * 0.82f),
                    strokeWidth = s * 0.065f,
                    cap = StrokeCap.Round,
                )
            }

            WeatherVisualCategory.WINDY -> {
                val stroke = s * 0.075f
                val windColor = Color(0xFF7DD3FC)
                val path1 = Path().apply {
                    moveTo(w * 0.16f, h * 0.40f)
                    lineTo(w * 0.68f, h * 0.40f)
                    cubicTo(w * 0.82f, h * 0.40f, w * 0.84f, h * 0.22f, w * 0.68f, h * 0.22f)
                }
                drawPath(path1, color = windColor, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val path2 = Path().apply {
                    moveTo(w * 0.12f, h * 0.58f)
                    lineTo(w * 0.78f, h * 0.58f)
                    cubicTo(w * 0.90f, h * 0.58f, w * 0.90f, h * 0.76f, w * 0.74f, h * 0.76f)
                }
                drawPath(path2, color = windColor.copy(alpha = 0.85f), style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

private fun DrawScope.drawRadiantSun(center: Offset, radius: Float) {
    // 外圈柔光
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x66FFD54F), Color(0x00FFD54F)),
            center = center,
            radius = radius * 1.95f,
        ),
        radius = radius * 1.95f,
        center = center,
    )
    // 光芒短线
    val rayCount = 8
    val rayInner = radius * 1.24f
    val rayOuter = radius * 1.56f
    for (i in 0 until rayCount) {
        val angle = i * (2.0 * PI / rayCount)
        val dx = cos(angle).toFloat()
        val dy = sin(angle).toFloat()
        drawLine(
            color = Color(0xFFFFCA28),
            start = Offset(center.x + dx * rayInner, center.y + dy * rayInner),
            end = Offset(center.x + dx * rayOuter, center.y + dy * rayOuter),
            strokeWidth = (radius * 0.22f).coerceAtLeast(1.5f),
            cap = StrokeCap.Round,
        )
    }
    // 太阳本体渐变
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFFFFEE58), Color(0xFFFF9800)),
            start = Offset(center.x - radius, center.y - radius),
            end = Offset(center.x + radius, center.y + radius),
        ),
        radius = radius,
        center = center,
    )
}

private fun DrawScope.drawCrescentMoon(center: Offset, radius: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x44FDE68A), Color(0x00FDE68A)),
            center = center,
            radius = radius * 1.8f,
        ),
        radius = radius * 1.8f,
        center = center,
    )
    val moonPath = Path().apply {
        moveTo(center.x + radius * 0.25f, center.y - radius * 0.92f)
        cubicTo(
            center.x - radius * 0.95f, center.y - radius * 0.78f,
            center.x - radius * 0.95f, center.y + radius * 0.82f,
            center.x + radius * 0.45f, center.y + radius * 0.88f,
        )
        cubicTo(
            center.x - radius * 0.22f, center.y + radius * 0.48f,
            center.x - radius * 0.22f, center.y - radius * 0.42f,
            center.x + radius * 0.25f, center.y - radius * 0.92f,
        )
        close()
    }
    drawPath(
        path = moonPath,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFFFEF08A), Color(0xFFF59E0B)),
            start = Offset(center.x - radius, center.y - radius),
            end = Offset(center.x + radius, center.y + radius),
        ),
    )
    // 点缀星辰
    drawCircle(
        color = Color(0xFFFEF9C3),
        radius = (radius * 0.14f).coerceAtLeast(1.2f),
        center = Offset(center.x + radius * 0.65f, center.y - radius * 0.42f),
    )
    drawCircle(
        color = Color(0xCCFEF9C3),
        radius = (radius * 0.09f).coerceAtLeast(1.0f),
        center = Offset(center.x + radius * 0.88f, center.y + radius * 0.06f),
    )
}

private fun DrawScope.drawSoftCloud(
    origin: Offset,
    width: Float,
    height: Float,
    topTint: Color,
    bottomTint: Color,
) {
    val brush = Brush.verticalGradient(
        colors = listOf(topTint, bottomTint),
        startY = origin.y,
        endY = origin.y + height,
    )
    // 底部圆角主体
    drawRoundRect(
        brush = brush,
        topLeft = Offset(origin.x, origin.y + height * 0.40f),
        size = Size(width, height * 0.60f),
        cornerRadius = CornerRadius(height * 0.30f, height * 0.30f),
    )
    // 左侧小云峰
    drawCircle(
        brush = brush,
        radius = height * 0.34f,
        center = Offset(origin.x + width * 0.30f, origin.y + height * 0.48f),
    )
    // 主云峰
    drawCircle(
        brush = brush,
        radius = height * 0.44f,
        center = Offset(origin.x + width * 0.56f, origin.y + height * 0.44f),
    )
}

private fun DrawScope.drawSnowflakeDot(center: Offset, radius: Float) {
    drawCircle(color = Color(0xFFE0F2FE), radius = radius, center = center)
    drawCircle(color = Color.White, radius = radius * 0.55f, center = center)
}

/**
 * 顶部 Hero 区域氛围背景画布：轻盈克制的天气氛围粒子与星云光晕，严格遵守 `rememberKiyoriReducedMotion()`。
 */
@Composable
internal fun WeatherHeroAtmosphereCanvas(
    condition: WeatherCondition,
    isDay: Boolean,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val phase = if (reducedMotion) {
        0.35f
    } else {
        val transition = rememberInfiniteTransition(label = "weather_hero_atmosphere")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "atmosphere_phase",
        )
        animated
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (condition.category) {
            WeatherVisualCategory.CLEAR -> {
                if (isDay) {
                    val pulse = 1f + sin(phase * 2.0 * PI).toFloat() * 0.06f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x45FFF59D), Color(0x18FFE082), Color.Transparent),
                            center = Offset(w * 0.82f, h * 0.16f),
                            radius = w * 0.48f * pulse,
                        ),
                        radius = w * 0.48f * pulse,
                        center = Offset(w * 0.82f, h * 0.16f),
                    )
                } else {
                    val stars = listOf(
                        Triple(0.14f, 0.14f, 1.8f),
                        Triple(0.28f, 0.24f, 1.3f),
                        Triple(0.45f, 0.11f, 2.0f),
                        Triple(0.67f, 0.19f, 1.5f),
                        Triple(0.84f, 0.13f, 2.2f),
                        Triple(0.76f, 0.31f, 1.4f),
                        Triple(0.19f, 0.36f, 1.2f),
                        Triple(0.56f, 0.28f, 1.6f),
                        Triple(0.91f, 0.25f, 1.3f),
                    )
                    stars.forEachIndexed { idx, (xf, yf, r) ->
                        val twinkle = 0.45f + 0.55f * ((sin((phase * 2.0 * PI) + idx * 1.1) + 1.0) / 2.0).toFloat()
                        drawCircle(
                            color = Color.White.copy(alpha = 0.7f * twinkle),
                            radius = r * density,
                            center = Offset(w * xf, h * yf),
                        )
                    }
                }
            }

            WeatherVisualCategory.PARTLY_CLOUDY,
            WeatherVisualCategory.OVERCAST,
            WeatherVisualCategory.FOG,
            WeatherVisualCategory.HAZE,
            -> {
                val drift = sin(phase * 2.0 * PI).toFloat() * w * 0.04f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x28FFFFFF), Color.Transparent),
                        center = Offset(w * 0.22f + drift, h * 0.22f),
                        radius = w * 0.42f,
                    ),
                    radius = w * 0.42f,
                    center = Offset(w * 0.22f + drift, h * 0.22f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x22FFFFFF), Color.Transparent),
                        center = Offset(w * 0.80f - drift, h * 0.34f),
                        radius = w * 0.46f,
                    ),
                    radius = w * 0.46f,
                    center = Offset(w * 0.80f - drift, h * 0.34f),
                )
            }

            WeatherVisualCategory.RAIN,
            WeatherVisualCategory.HEAVY_RAIN,
            WeatherVisualCategory.THUNDERSTORM,
            -> {
                val count = if (condition.category == WeatherVisualCategory.RAIN) 18 else 28
                for (i in 0 until count) {
                    val xBase = ((i * 0.173f) % 1f) * w
                    val yOffset = (((i * 0.29f) + phase * 3f) % 1f) * h
                    val length = (12f + (i % 4) * 5f) * density
                    drawLine(
                        color = Color(0x45BAE6FD),
                        start = Offset(xBase, yOffset),
                        end = Offset(xBase - length * 0.24f, yOffset + length),
                        strokeWidth = 1.4f * density,
                        cap = StrokeCap.Round,
                    )
                }
            }

            WeatherVisualCategory.SNOW,
            WeatherVisualCategory.SLEET,
            -> {
                for (i in 0 until 22) {
                    val x = (((i * 0.191f) + sin(phase * 2.0 * PI + i).toFloat() * 0.03f) % 1f + 1f) % 1f * w
                    val y = (((i * 0.237f) + phase * 1.5f) % 1f) * h
                    val r = (1.6f + (i % 3) * 0.9f) * density
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f),
                        radius = r,
                        center = Offset(x, y),
                    )
                }
            }

            WeatherVisualCategory.WINDY -> {
                for (i in 0 until 4) {
                    val y = h * (0.18f + i * 0.14f)
                    val xShift = ((phase + i * 0.25f) % 1f) * w * 0.35f
                    drawLine(
                        color = Color(0x28FFFFFF),
                        start = Offset(xShift, y),
                        end = Offset(xShift + w * 0.32f, y - 4f * density),
                        strokeWidth = 2f * density,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
