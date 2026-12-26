package io.legado.app.ui.widget.components.topbar

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import io.legado.app.ui.animation.InteractiveHighlight
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalTopBarBackdrop
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

@Composable
internal fun Modifier.topBarLiquidGlass(shape: Shape): Modifier {
    if (!topBarLiquidGlassEnabled()) return this
    val backdrop = LocalTopBarBackdrop.current ?: return this
    val hostAppearance = io.legado.app.embedded.ReaderDesignOwner.appearance
    if (hostAppearance != null && (!hostAppearance.liquidGlassEnabled || hostAppearance.reduceTransparency)) {
        return this
    }
    val opacityFraction = ((hostAppearance?.liquidGlassOpacityPercent ?: 42) / 100f).coerceIn(0.04f, 0.72f)
    val blurDp = (hostAppearance?.liquidGlassBlurDp ?: 18f).coerceIn(0f, 24f)
    val refractionHeightDp = (hostAppearance?.liquidGlassRefractionHeightDp ?: 16f).coerceIn(0f, 32f)
    val refractionAmountDp = (hostAppearance?.liquidGlassRefractionAmountDp ?: 20f).coerceIn(0f, 48f)
    val depthEffect = hostAppearance?.liquidGlassDepthEffect ?: true
    val chromaticAberration = hostAppearance?.liquidGlassChromaticAberration ?: true
    val isDark = LegadoTheme.isDark
    val containerColor = (if (isDark) LegadoTheme.colorScheme.surface else Color.White).copy(
        alpha = opacityFraction,
    )
    val shadowColor = Color.Black.copy(alpha = if (isDark) 0.20f else 0.08f)
    val fineHairlineColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0x140F172A)
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) { InteractiveHighlight(animationScope) }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            val blurPx = blurDp.dp.toPx()
            if (blurPx > 0.25f) {
                blur(blurPx)
            }
            val minDimension = size.minDimension
            if (minDimension > 2f && refractionHeightDp > 0f && refractionAmountDp > 0f) {
                val effHeight = refractionHeightDp.dp.toPx().coerceAtMost(minDimension * 0.42f)
                val effAmount = refractionAmountDp.dp.toPx().coerceAtMost(minDimension * 0.50f)
                if (effHeight > 0.5f && effAmount > 0.5f) {
                    lens(
                        refractionHeight = effHeight,
                        refractionAmount = effAmount,
                        depthEffect = depthEffect,
                        chromaticAberration = chromaticAberration,
                    )
                }
            }
        },
        highlight = {
            Highlight(
                width = 0.45.dp,
                blurRadius = 0.55.dp,
                alpha = if (isDark) 0.22f else 0.34f,
            )
        },
        shadow = {
            Shadow(
                radius = 8.dp,
                color = shadowColor
            )
        },
        layerBlock = {
            val width = size.width
            val height = size.height
            if (width > 0f && height > 0f) {
                val progress = interactiveHighlight.pressProgress
                val scale = 1f + 4.dp.toPx() / height * progress
                val maxOffset = size.minDimension
                val dragOffset = interactiveHighlight.dragOffset
                translationX = maxOffset * tanh(0.05f * dragOffset.x / maxOffset) * progress
                translationY = maxOffset * tanh(0.05f * dragOffset.y / maxOffset) * progress
                val maxDragScale = 4.dp.toPx() / height
                val offsetAngle = atan2(dragOffset.y, dragOffset.x)
                scaleX = scale + maxDragScale *
                        abs(cos(offsetAngle) * dragOffset.x / size.maxDimension) *
                        (width / height).coerceAtMost(1f) * progress
                scaleY = scale + maxDragScale *
                        abs(sin(offsetAngle) * dragOffset.y / size.maxDimension) *
                        (height / width).coerceAtMost(1f) * progress
            }
        },
        onDrawSurface = {
            drawRect(containerColor)
        },
    )
        .border(width = 0.5.dp, color = fineHairlineColor, shape = shape)
        .then(interactiveHighlight.modifier)
        .then(interactiveHighlight.gestureModifier)
}

@Composable
internal fun topBarLiquidGlassEnabled(): Boolean {
    val live = io.legado.app.embedded.LocalReaderFrame.current?.realtime
    return LocalTopBarBackdrop.current != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        live != false
}
