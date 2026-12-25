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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceTier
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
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

        val isDarkSurface = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(
                            alpha = KiyoriSurfaceTokens.modalScrimAlphaFor(isDarkSurface) * visibilityFraction,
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
                        translationX = (if (rtl) 1f else -1f) * drawerWidth.toPx() * (1f - visibilityFraction)
                    }
                    .clickable(
                        interactionSource = drawerInteractionSource,
                        indication = null,
                        onClick = {},
                    )
                    .zIndex(1f),
        ) {
            val sheet = kiyoriSurfaceTier(KiyoriSurfaceTier.SHEET)
            val mist = kiyoriMistBackdropColors()
            val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
            // 无系统 BackdropFilter 时严格使用不透明的 sheet.fallbackFill（对齐 dsh-Go 降级纪律），
            // 再叠柔和晨雾渐变光晕与主题包底纹，避免底层对话文字透出干扰侧栏阅读。
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(0.5.dp.toPx())
                        val edge = if (rtl) strokePx / 2f else size.width - strokePx / 2f
                        drawLine(
                            color = sheet.hairline,
                            start = Offset(edge, 28.dp.toPx()),
                            end = Offset(edge, size.height - 28.dp.toPx()),
                            strokeWidth = strokePx,
                        )
                        if (sheet.rim.alpha > 0f) {
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    0f to sheet.rim,
                                    0.85f to sheet.rim.copy(alpha = sheet.rim.alpha * 0.4f),
                                    1f to Color.Transparent,
                                ),
                                start = Offset(0f, strokePx / 2f),
                                end = Offset(size.width - 28.dp.toPx(), strokePx / 2f),
                                strokeWidth = maxOf(strokePx, 0.8.dp.toPx()),
                            )
                        }
                    },
                shape =
                    RoundedCornerShape(
                        topStart = 0.dp,
                        topEnd = 28.dp,
                        bottomEnd = 28.dp,
                        bottomStart = 0.dp,
                    ),
                color = sheet.fallbackFill,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = if (isDarkSurface) 20.dp else 14.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .kiyoriMistBackdrop(mist, glow = true, appearance = resolvedAppearance),
                ) {
                    content()
                }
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
