package com.webtoapp.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class WtaCardTone {
    Surface,
    Elevated,
    Highlighted,
    Critical
}

/** 与 Kiyori 卡片容器规范统一：16dp 圆角、低层级中性表面与极细描边，无多余阴影。 */
@Composable
fun WtaCard(
    modifier: Modifier = Modifier,
    tone: WtaCardTone = WtaCardTone.Surface,
    contentPadding: PaddingValues = PaddingValues(WtaSpacing.Large),
    shape: Shape = RoundedCornerShape(WtaRadius.Card),
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = resolveTone(tone)
    val colors = CardDefaults.cardColors(
        containerColor = spec.container,
        contentColor = spec.content,
    )
    val elevation = CardDefaults.cardElevation(defaultElevation = spec.elevation)
    val resolvedBorder = border ?: spec.border

    if (resolvedBorder != null) {
        OutlinedCard(
            modifier = modifier,
            shape = shape,
            colors = colors,
            border = resolvedBorder,
            elevation = elevation,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Card(
            modifier = modifier,
            shape = shape,
            colors = colors,
            elevation = elevation,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

@Composable
fun WtaCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: WtaCardTone = WtaCardTone.Surface,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(WtaSpacing.Large),
    shape: Shape = RoundedCornerShape(WtaRadius.Card),
    border: BorderStroke? = null,
    pressScale: Float? = 0.982f,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = resolveTone(tone)
    val hapticClick = rememberHapticClick(onClick)
    val colors = CardDefaults.cardColors(
        containerColor = spec.container,
        contentColor = spec.content,
    )
    val elevation = CardDefaults.cardElevation(
        defaultElevation = spec.elevation,
        pressedElevation = spec.elevation,
        focusedElevation = spec.elevation,
        hoveredElevation = spec.elevation,
    )
    val resolvedBorder = border ?: spec.border
    val interactionSource = remember { MutableInteractionSource() }
    val cardModifier = if (pressScale != null && WtaMotion.motionEnabled) {
        modifier.wtaPressScale(interactionSource, pressedScale = pressScale, enabled = enabled)
    } else {
        modifier
    }

    if (resolvedBorder != null) {
        OutlinedCard(
            onClick = hapticClick,
            modifier = cardModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            border = resolvedBorder,
            elevation = elevation,
            interactionSource = interactionSource,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Card(
            onClick = hapticClick,
            modifier = cardModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            elevation = elevation,
            interactionSource = interactionSource,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

private data class WtaCardSpec(
    val container: Color,
    val content: Color,
    val border: BorderStroke?,
    val elevation: Dp,
)

@Composable
private fun resolveTone(tone: WtaCardTone): WtaCardSpec {
    val colors = MaterialTheme.colorScheme
    val hairline = colors.outlineVariant.copy(alpha = 0.5f)
    return when (tone) {
        WtaCardTone.Surface -> WtaCardSpec(
            container = colors.surfaceContainerLow,
            content = colors.onSurface,
            border = BorderStroke(0.5.dp, hairline),
            elevation = 0.dp,
        )
        WtaCardTone.Elevated -> WtaCardSpec(
            container = colors.surfaceContainer,
            content = colors.onSurface,
            border = BorderStroke(0.5.dp, hairline.copy(alpha = 0.35f)),
            elevation = 0.dp,
        )
        WtaCardTone.Highlighted -> WtaCardSpec(
            container = colors.primaryContainer,
            content = colors.onPrimaryContainer,
            border = null,
            elevation = 0.dp,
        )
        WtaCardTone.Critical -> WtaCardSpec(
            container = colors.errorContainer,
            content = colors.onErrorContainer,
            border = null,
            elevation = 0.dp,
        )
    }
}
