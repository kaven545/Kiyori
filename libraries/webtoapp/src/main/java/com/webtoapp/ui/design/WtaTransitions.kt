package com.webtoapp.ui.design

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.Alignment

val WtaFadeIn: EnterTransition = fadeIn(
    animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium),
)

val WtaFadeOut: ExitTransition = fadeOut(
    animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick),
)

val WtaExpandIn: EnterTransition = expandVertically(
    animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium),
    expandFrom = Alignment.Top,
    clip = true,
) + WtaFadeIn

val WtaShrinkOut: ExitTransition = shrinkVertically(
    animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick),
    shrinkTowards = Alignment.Top,
    clip = true,
) + WtaFadeOut

/** 取消向内缩放（scaleIn/scaleOut），统一采用克制平滑的透明度过渡。 */
val WtaPopIn: EnterTransition = WtaFadeIn

val WtaPopOut: ExitTransition = WtaFadeOut

fun wtaTabEnterTransition(direction: Int): EnterTransition =
    slideInHorizontally(
        initialOffsetX = { fullWidth -> direction * (fullWidth / 10) },
        animationSpec = WtaMotion.enterTween(WtaMotion.DurationMedium),
    ) + WtaFadeIn

fun wtaTabExitTransition(direction: Int): ExitTransition =
    slideOutHorizontally(
        targetOffsetX = { fullWidth -> -direction * (fullWidth / 12) },
        animationSpec = WtaMotion.exitTween(WtaMotion.DurationQuick),
    ) + WtaFadeOut
