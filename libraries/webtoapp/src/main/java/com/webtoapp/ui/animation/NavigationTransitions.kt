package com.webtoapp.ui.animation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import com.webtoapp.ui.design.WtaMotion

/**
 * 统一全工作台的页面前进与逐级回退过渡（纯水平共享轴滑动 + 柔和淡入淡出，彻底取消任何向内缩放/收起）：
 * - 前进：新页从右侧轻滑淡入（220ms），当前页向左侧轻移淡出（150ms）；
 * - 回退：当前页向右侧滑出淡出（170ms），上一页从左侧轻滑归位（220ms）；
 * - 系统开启“减弱动效”时自动退化为瞬时无位移切换。
 */
val pageEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (!WtaMotion.motionEnabled) {
        fadeIn(snap())
    } else {
        fadeIn(animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium)) +
            slideInHorizontally(
                initialOffsetX = { fullWidth -> (fullWidth * 0.12f).toInt() },
                animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium),
            )
    }
}

val pageExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (!WtaMotion.motionEnabled) {
        fadeOut(snap())
    } else {
        fadeOut(animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick)) +
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> -(fullWidth * 0.06f).toInt() },
                animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick),
            )
    }
}

val pagePopEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (!WtaMotion.motionEnabled) {
        fadeIn(snap())
    } else {
        fadeIn(animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium)) +
            slideInHorizontally(
                initialOffsetX = { fullWidth -> -(fullWidth * 0.06f).toInt() },
                animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium),
            )
    }
}

val pagePopExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (!WtaMotion.motionEnabled) {
        fadeOut(snap())
    } else {
        fadeOut(animationSpec = WtaMotion.exitTween(170)) +
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> (fullWidth * 0.14f).toInt() },
                animationSpec = WtaMotion.exitTween(170),
            )
    }
}
