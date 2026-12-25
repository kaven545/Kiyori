package com.kiyori.design.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 全应用统一按压触感与轮廓反馈规范（移植自 dsh-Go `pressable.dart` + `motion.dart`）：
 *
 * 1. **按压缩放与滚动仲裁**：默认按压收敛至 [PRESS_SCALE]（0.97），在可滚动容器内等待
 *    [SCROLL_HOLD_DELAY_MS]（90ms）再显现按压态，避免手指划过列表时闪烁；一旦显现则至少保持
 *    [MIN_VISIBLE_HOLD_MS]（90ms）让短按清晰可感，松手平滑复位且无过冲，滚动接管或取消时立即复位。
 * 2. **触控面积与视觉轮廓分离**：始终保底 >= 48dp 触控区，而水波纹/状态层严格裁切在圆形、胶囊、
 *    卡片或分组行（首/中/尾）的实际视觉边界内，杜绝矩形槽位阴影。
 * 3. **无障碍与减弱动效**：遵守 [rememberKiyoriReducedMotion]，减弱动效时取消位移动缩放，
 *    同时保留局部色彩反馈与键盘焦点描边，绝不全局关闭 indication。
 */
@Immutable
object KiyoriPressableMotion {
    const val PRESS_SCALE: Float = 0.97f
    const val CARD_PRESS_SCALE: Float = 0.985f
    const val SCROLL_HOLD_DELAY_MS: Long = 90L
    const val MIN_VISIBLE_HOLD_MS: Long = 90L
    const val FOCUS_RING_WIDTH_DP: Float = 2f
}

/**
 * 标准分组与控件反馈轮廓：确保分组列表首行、中间行、末行与独立卡片的水波纹及焦点框
 * 严格贴合视觉圆角，不出现矩形溢边。
 */
enum class KiyoriFeedbackContour {
    CIRCLE,
    PILL,
    CARD,
    GROUP_SINGLE,
    GROUP_TOP,
    GROUP_MIDDLE,
    GROUP_BOTTOM,
    ;

    fun toShape(groupRadius: Dp = 20.dp, cardRadius: Dp = 14.dp): Shape =
        when (this) {
            CIRCLE -> CircleShape
            PILL -> KiyoriUiShapes.pill
            CARD -> RoundedCornerShape(cardRadius)
            GROUP_SINGLE -> RoundedCornerShape(groupRadius)
            GROUP_TOP -> RoundedCornerShape(topStart = groupRadius, topEnd = groupRadius)
            GROUP_MIDDLE -> RoundedCornerShape(0.dp)
            GROUP_BOTTOM -> RoundedCornerShape(bottomStart = groupRadius, bottomEnd = groupRadius)
        }
}

/** 根据条目在分组中的索引与总数推导严格贴合分组卡片圆角的轮廓类型。 */
fun resolveKiyoriGroupedRowContour(index: Int, count: Int): KiyoriFeedbackContour {
    require(count > 0) { "count must be positive" }
    require(index in 0 until count) { "index $index out of 0..${count - 1}" }
    return when {
        count == 1 -> KiyoriFeedbackContour.GROUP_SINGLE
        index == 0 -> KiyoriFeedbackContour.GROUP_TOP
        index == count - 1 -> KiyoriFeedbackContour.GROUP_BOTTOM
        else -> KiyoriFeedbackContour.GROUP_MIDDLE
    }
}

/**
 * 计算按压缩放目标值（纯函数，供单元回归验证减弱动效、禁用态与按压态边界）。
 */
internal fun resolveKiyoriPressableTargetScale(
    pressed: Boolean,
    enabled: Boolean,
    reducedMotion: Boolean,
    pressedScale: Float = KiyoriPressableMotion.PRESS_SCALE,
): Float = if (pressed && enabled && !reducedMotion) pressedScale.coerceIn(0.85f, 1f) else 1f

/**
 * 对齐 dsh-Go `Pressable` 的按压缩放修饰符：
 * - [inScrollable] 为 true 时在 `PressInteraction.Press` 后延迟 90ms 才触发缩放，防止滑动列表误闪；
 * - 一旦按下显现至少停留 90ms，使快点击有完整触感反馈；
 * - 遇到 `PressInteraction.Cancel`（滚动接管或手指滑出）立即无延迟复位至 1.0；
 * - 释放使用临界阻尼弹簧（dampingRatio = 1.0f，无过冲），遵守减弱动效设置。
 */
fun Modifier.kiyoriPressableScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    inScrollable: Boolean = false,
    pressedScale: Float = KiyoriPressableMotion.PRESS_SCALE,
): Modifier =
    composed {
        val reducedMotion = rememberKiyoriReducedMotion()
        val scale = remember { Animatable(1f) }
        var visualPressed by remember { mutableStateOf(false) }

        LaunchedEffect(interactionSource, enabled, inScrollable, reducedMotion) {
            if (!enabled || reducedMotion) {
                visualPressed = false
                scale.snapTo(1f)
                return@LaunchedEffect
            }
            var shownAtMs = 0L
            interactionSource.interactions.collectLatest { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        if (inScrollable) {
                            delay(KiyoriPressableMotion.SCROLL_HOLD_DELAY_MS)
                        }
                        visualPressed = true
                        shownAtMs = System.currentTimeMillis()
                        scale.animateTo(
                            targetValue = pressedScale.coerceIn(0.85f, 1f),
                            animationSpec = tween(
                                durationMillis = KiyoriMotion.DURATION_PRESS_MS,
                                easing = KiyoriMotion.StandardEasing,
                            ),
                        )
                    }
                    is PressInteraction.Release -> {
                        if (!visualPressed && inScrollable) {
                            // 快速轻点在延迟期结束前抬起：仍补一次短暂可见反馈再复位。
                            visualPressed = true
                            shownAtMs = System.currentTimeMillis()
                            scale.animateTo(
                                targetValue = pressedScale.coerceIn(0.85f, 1f),
                                animationSpec = tween(
                                    durationMillis = KiyoriMotion.DURATION_PRESS_MS,
                                    easing = KiyoriMotion.StandardEasing,
                                ),
                            )
                        }
                        val elapsed = System.currentTimeMillis() - shownAtMs
                        val remaining = (KiyoriPressableMotion.MIN_VISIBLE_HOLD_MS - elapsed).coerceAtLeast(0L)
                        if (remaining > 0L) {
                            delay(remaining)
                        }
                        visualPressed = false
                        scale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        )
                    }
                    is PressInteraction.Cancel -> {
                        visualPressed = false
                        scale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessHigh,
                            ),
                        )
                    }
                }
            }
        }

        val currentScale = scale.value
        if (currentScale == 1f) {
            this
        } else {
            this.graphicsLayer {
                scaleX = currentScale
                scaleY = currentScale
            }
        }
    }

/**
 * 统一的轮廓裁切按压 + 键盘焦点描边修饰符：
 * - 将水波纹严格限定在 [shape] 内，消除矩形边界溢出；
 * - 键盘或 D-Pad 聚焦时绘制清晰的 2dp 主题焦点描边；
 * - 按压提供 dsh-Go 0.97 缩放与滚动竞争延迟。
 */
fun Modifier.kiyoriTactileClickable(
    shape: Shape,
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role = Role.Button,
    inScrollable: Boolean = false,
    pressedScale: Float = KiyoriPressableMotion.PRESS_SCALE,
    rippleColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource? = null,
    focusRingCornerRadius: Dp = 14.dp,
): Modifier =
    composed {
        val resolvedInteraction = interactionSource ?: remember { MutableInteractionSource() }
        val focused by resolvedInteraction.collectIsFocusedAsState()
        val focusColor = MaterialTheme.colorScheme.primary
        this
            .kiyoriPressableScale(
                interactionSource = resolvedInteraction,
                enabled = enabled,
                inScrollable = inScrollable,
                pressedScale = pressedScale,
            )
            .clip(shape)
            .drawWithContent {
                drawContent()
                if (focused && enabled) {
                    val strokePx = KiyoriPressableMotion.FOCUS_RING_WIDTH_DP.dp.toPx()
                    val half = strokePx / 2f
                    val radiusPx = (focusRingCornerRadius.toPx() - half).coerceAtLeast(0f)
                    drawRoundRect(
                        color = focusColor,
                        topLeft = Offset(half, half),
                        size = Size(
                            (size.width - strokePx).coerceAtLeast(0f),
                            (size.height - strokePx).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx),
                    )
                }
            }
            .clickable(
                interactionSource = resolvedInteraction,
                indication = ripple(bounded = true, color = rippleColor),
                enabled = enabled,
                role = role,
                onClick = onClick,
            )
    }

/**
 * 触控区（>= 48dp）与视觉反馈区（圆形或胶囊）分离的通用交互容器：
 * 适合底栏按钮、顶栏图标键、列表尾操作键，杜绝“矩形槽位水波纹阴影”。
 */
@Composable
fun KiyoriSeparatedFeedbackTarget(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role = Role.Button,
    visualShape: Shape = CircleShape,
    visualWidth: Dp = 40.dp,
    visualHeight: Dp = 40.dp,
    minTouchWidth: Dp = 48.dp,
    minTouchHeight: Dp = 48.dp,
    rippleColor: Color = Color.Unspecified,
    inScrollable: Boolean = false,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable () -> Unit,
) {
    val focused by interactionSource.collectIsFocusedAsState()
    val focusColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minTouchWidth, minHeight = minTouchHeight)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = role,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = visualWidth, minHeight = visualHeight)
                .kiyoriPressableScale(
                    interactionSource = interactionSource,
                    enabled = enabled,
                    inScrollable = inScrollable,
                )
                .clip(visualShape)
                .indication(interactionSource, ripple(bounded = true, color = rippleColor))
                .drawWithContent {
                    drawContent()
                    if (focused && enabled) {
                        val strokePx = KiyoriPressableMotion.FOCUS_RING_WIDTH_DP.dp.toPx()
                        val half = strokePx / 2f
                        val r = minOf(size.width, size.height) / 2f
                        drawRoundRect(
                            color = focusColor,
                            topLeft = Offset(half, half),
                            size = Size(
                                (size.width - strokePx).coerceAtLeast(0f),
                                (size.height - strokePx).coerceAtLeast(0f),
                            ),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(width = strokePx),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
