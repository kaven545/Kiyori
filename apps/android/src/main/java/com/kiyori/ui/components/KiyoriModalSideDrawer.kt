package com.kiyori.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import kotlinx.coroutines.flow.collect

/** AI 与图片生成共用同一个侧抽屉容器，宽度、折叠屏、遮罩和 Back 行为一致。 */
@Composable
internal fun KiyoriModalSideDrawer(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val drawerTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val separatingFoldLeftPx = rememberSeparatingVerticalFoldLeftPx()
    val visibilityFraction by
        animateFloatAsState(
            targetValue = if (isOpen) 1f else 0f,
            animationSpec = KiyoriMotion.emphasizedEffectsSpec(reducedMotion),
            label = "kiyoriAiDrawerVisibility",
        )
    val isVisible = isOpen || visibilityFraction > 0.001f

    BackHandler(enabled = isVisible) {
        if (isOpen) {
            onDismiss()
        }
    }

    if (!isVisible) {
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val foldLeftDp =
            separatingFoldLeftPx?.let { foldLeftPx ->
                foldLeftPx / density.density
            }
        val drawerWidth =
            com.kiyori.design.theme.calculateKiyoriDrawerWidthDp(
                windowWidthDp = maxWidth.value,
                separatingFoldLeftDp = foldLeftDp,
            ).dp
        val backgroundInteractionSource = remember { MutableInteractionSource() }
        val drawerInteractionSource = remember { MutableInteractionSource() }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(
                            alpha = KiyoriSurfaceTokens.modalScrimAlpha * visibilityFraction,
                        ),
                    )
                    .clickable(
                        interactionSource = backgroundInteractionSource,
                        indication = null,
                        onClick = { if (isOpen) onDismiss() },
                    ),
        )

        Box(
            modifier =
                Modifier
                    .width(drawerWidth)
                    .padding(top = drawerTopInset)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = -drawerWidth.toPx() * (1f - visibilityFraction)
                    }
                    .clickable(
                        interactionSource = drawerInteractionSource,
                        indication = null,
                        onClick = {},
                    )
                    .zIndex(1f),
        ) {
            val mistColors = kiyoriMistBackdropColors()
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(0.5.dp.toPx())
                        drawLine(
                            color = mistColors.chromeHairline,
                            start = Offset(size.width - strokePx / 2f, 24.dp.toPx()),
                            end = Offset(size.width - strokePx / 2f, size.height - 24.dp.toPx()),
                            strokeWidth = strokePx,
                        )
                    },
                shape =
                    RoundedCornerShape(
                        topStart = 0.dp,
                        topEnd = 24.dp,
                        bottomEnd = 24.dp,
                        bottomStart = 0.dp,
                    ),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = KiyoriSurfaceTokens.sheetElevation,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun rememberSeparatingVerticalFoldLeftPx(): Int? {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val foldLeftPx by
        produceState<Int?>(initialValue = null, activity) {
            WindowInfoTracker.getOrCreate(context)
                .windowLayoutInfo(activity)
                .collect { layoutInfo ->
                    value =
                        layoutInfo.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            .filter { feature ->
                                feature.isSeparating &&
                                    feature.orientation == FoldingFeature.Orientation.VERTICAL &&
                                    feature.bounds.left > 0
                            }
                            .minOfOrNull { feature -> feature.bounds.left }
                }
        }
    return foldLeftPx
}

private tailrec fun Context.findActivity(): Activity =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> error("KiyoriModalSideDrawer must be hosted by an Activity")
    }
