package com.kiyori.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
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
        KiyoriDialogOwnsScrim(enableBlurBehind = true)
        val enterProgress = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
        LaunchedEffect(reducedMotion) {
            if (!reducedMotion) {
                enterProgress.animateTo(1f, KiyoriMotion.standardEffectsSpec(reducedMotion = false))
            }
        }
        val dismissRequest by rememberUpdatedState(onDismissRequest)
        val scrimColor = kiyoriSurfaceColors().modalScrim
        Box(
            modifier = Modifier.fillMaxSize().drawBehind {
                // 在绘制和图层阶段读取进度，避免动画每一帧重组整块表单。
                drawRect(scrimColor.copy(alpha = scrimColor.alpha * enterProgress.value))
            },
            contentAlignment = contentAlignment,
        ) {
            // 遮罩独立接收外部点击。内容区阻止点穿，不能把空白区伪装成两个无名称按钮。
            Box(Modifier.matchParentSize().pointerInput(Unit) {
                detectTapGestures { dismissRequest() }
            })
            Box(
                modifier = Modifier.safeDrawingPadding().imePadding().padding(20.dp)
                    .graphicsLayer {
                        val progress = enterProgress.value
                        alpha = progress
                        val scale = 0.96f + 0.04f * progress
                        scaleX = scale
                        scaleY = scale
                    }
                    .pointerInput(Unit) {}
                    .semantics {
                        dismiss {
                            dismissRequest()
                            true
                        }
                    },
                content = content,
            )
        }
    }
}
