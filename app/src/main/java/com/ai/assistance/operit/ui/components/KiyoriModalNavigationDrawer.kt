package com.ai.assistance.operit.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp

/** 文件和音乐共用的模态侧栏；退出动画期间仍屏蔽背景点击与无障碍焦点。 */
@Composable
internal fun KiyoriModalNavigationDrawer(
    isOpen: Boolean,
    width: Dp,
    onDismiss: () -> Unit,
    dismissLabel: String,
    drawerContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val fraction by animateFloatAsState(if (isOpen) 1f else 0f, tween(240), label = "kiyoriNavigationDrawer")
    val visible = isOpen || fraction > 0f
    Box(modifier.fillMaxSize()) {
        Box(if (visible) Modifier.clearAndSetSemantics {} else Modifier) { content() }
        if (visible) {
            Box(Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f * fraction))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = dismissLabel, onClick = { if (isOpen) onDismiss() }))
            Box(Modifier.width(width).statusBarsPadding().fillMaxHeight()
                .graphicsLayer { translationX = -width.toPx() * (1f - fraction) }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClick = { /* 抽屉留白不能穿透到遮罩。 */ })) { drawerContent() }
        }
    }
    BackHandler(enabled = visible) { if (isOpen) onDismiss() }
}
