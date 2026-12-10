package com.webtoapp.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * 与 KiyoriMotion 完全统一的物理曲线与时长阶梯（150/220/320ms）。
 * 系统减弱动效开启时由 WebToAppDesign 自动置 motionEnabled = false，全部退化为瞬时无位移反馈。
 */
object WtaMotion {
    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    val EnterEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val ExitEasing: Easing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val EmphasizedEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

    const val DurationQuick: Int = 150
    const val DurationMedium: Int = 220
    const val DurationSlow: Int = 320
    const val DurationDeliberate: Int = 320

    @Volatile
    var durationScale: Float = 1f

    @Volatile
    var motionEnabled: Boolean = true

    private fun scaledDuration(durationMillis: Int): Int =
        (durationMillis * durationScale).toInt().coerceAtLeast(1)

    private fun scaledStiffness(stiffness: Float): Float =
        stiffness / durationScale.coerceAtLeast(0.1f)

    private fun <T> instantSpring(): SpringSpec<T> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 20000f)

    /** 对齐 KiyoriMotion.tactileSpringSpec */
    fun <T> pressSpring(): SpringSpec<T> =
        if (!motionEnabled) instantSpring() else spring(
            dampingRatio = 0.78f,
            stiffness = scaledStiffness(Spring.StiffnessMedium)
        )

    /** 对齐 KiyoriMotion.spatialSpringSpec */
    fun <T> settleSpring(): SpringSpec<T> =
        if (!motionEnabled) instantSpring() else spring(
            dampingRatio = 0.84f,
            stiffness = scaledStiffness(Spring.StiffnessMediumLow)
        )

    fun <T> snapSpring(): SpringSpec<T> =
        if (!motionEnabled) instantSpring() else spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = scaledStiffness(Spring.StiffnessHigh)
        )

    fun <T> bouncySpring(): SpringSpec<T> =
        if (!motionEnabled) instantSpring() else spring(
            dampingRatio = 0.78f,
            stiffness = scaledStiffness(Spring.StiffnessMedium)
        )

    fun <T> gentleSpring(): SpringSpec<T> =
        if (!motionEnabled) instantSpring() else spring(
            dampingRatio = 0.84f,
            stiffness = scaledStiffness(Spring.StiffnessMediumLow)
        )

    fun <T> standardTween(
        durationMillis: Int = DurationMedium,
        delayMillis: Int = 0
    ): TweenSpec<T> = tween(
        durationMillis = if (motionEnabled) scaledDuration(durationMillis) else 1,
        delayMillis = delayMillis,
        easing = StandardEasing
    )

    fun <T> enterTween(
        durationMillis: Int = DurationMedium,
        delayMillis: Int = 0
    ): TweenSpec<T> = tween(
        durationMillis = if (motionEnabled) scaledDuration(durationMillis) else 1,
        delayMillis = delayMillis,
        easing = EnterEasing
    )

    fun <T> exitTween(
        durationMillis: Int = DurationQuick,
        delayMillis: Int = 0
    ): TweenSpec<T> = tween(
        durationMillis = if (motionEnabled) scaledDuration(durationMillis) else 1,
        delayMillis = delayMillis,
        easing = ExitEasing
    )
}
