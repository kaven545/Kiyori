package com.kiyori.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface

/**
 * 文件和音乐共用的模态侧栏：
 * - 复用 [KiyoriDrawerSurface] 与 AI 侧栏保持完全一致的全高 edge-to-edge 材质、投影、圆角与内部状态栏安全区；
 * - 自动叠加折叠屏竖向铰链避让；
 * - 显式采用点击遮罩与 Back 关闭，避免干扰文件行横滑多选；退出动画期间继续屏蔽背景点击与无障碍焦点。
 */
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
    val reducedMotion = rememberKiyoriReducedMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val foldLeftPx = rememberSeparatingVerticalFoldLeftPx()
    val effectiveWidth = foldLeftPx?.let { minOf(width, with(density) { it.toDp() }) } ?: width
    val fraction by animateFloatAsState(
        targetValue = if (isOpen) 1f else 0f,
        animationSpec = KiyoriMotion.emphasizedEffectsSpec(reducedMotion),
        label = "kiyoriNavigationDrawer",
    )
    val visible = isOpen || fraction > 0f
    Box(modifier.fillMaxSize()) {
        Box(if (visible) Modifier.clearAndSetSemantics {} else Modifier) { content() }
        if (visible) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(
                            alpha = KiyoriSurfaceTokens.modalScrimAlphaFor(isDarkSurface) * fraction,
                        ),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = dismissLabel,
                        onClick = { if (isOpen) onDismiss() },
                    ),
            )
            Box(
                Modifier
                    .width(effectiveWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = (if (rtl) 1f else -1f) * effectiveWidth.toPx() * (1f - fraction)
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* 抽屉留白不能穿透到遮罩。 */ },
                    ),
            ) {
                KiyoriDrawerSurface(applyInternalStatusBarPadding = true) {
                    drawerContent()
                }
            }
        }
    }
    BackHandler(enabled = visible) { if (isOpen) onDismiss() }
}
