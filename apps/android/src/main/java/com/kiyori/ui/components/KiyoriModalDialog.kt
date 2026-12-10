package com.kiyori.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion

@Composable
internal fun KiyoriModalDialog(
    onDismissRequest: () -> Unit,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) = com.kiyori.design.theme.KiyoriAccentTheme {
    val reducedMotion = rememberKiyoriReducedMotion()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        com.kiyori.ui.components.KiyoriDialogOwnsScrim()
        val enterProgress = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
        LaunchedEffect(reducedMotion) {
            if (!reducedMotion) {
                enterProgress.animateTo(1f, KiyoriMotion.standardEffectsSpec(reducedMotion = false))
            }
        }
        val progress = enterProgress.value
        val scrimColor = kiyoriSurfaceColors().modalScrim
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(scrimColor.copy(alpha = scrimColor.alpha * progress))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest,
                    )
                    .safeDrawingPadding()
                    .padding(20.dp),
            contentAlignment = contentAlignment,
        ) {
            Box(
                modifier =
                    Modifier
                        .graphicsLayer {
                            alpha = progress
                            val scale = 0.96f + 0.04f * progress
                            scaleX = scale
                            scaleY = scale
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                content = content,
            )
        }
    }
}
