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

/** 对齐 KiyoriMotion.sharedHorizontalTransition 的页面导航过渡（220ms 入场 / 150ms 出场，减弱动效自动瞬时淡入）。 */
val pageEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (!WtaMotion.motionEnabled) {
        fadeIn(snap())
    } else {
        fadeIn(animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium)) +
            slideInHorizontally(
                initialOffsetX = { fullWidth -> (fullWidth * 0.08f).toInt() },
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
        fadeOut(animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick)) +
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> (fullWidth * 0.08f).toInt() },
                animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick),
            )
    }
}
