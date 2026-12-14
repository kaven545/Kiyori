package com.kiyori.feature.floating.ui.fullscreen.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion

@Composable
fun GlassyChip(
    selected: Boolean,
    text: String,
    icon: ImageVector,
    showIcon: Boolean,
    showText: Boolean = true,
    iconContentDescription: String? = null,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val reducedMotion = rememberKiyoriReducedMotion()
    val backgroundColor by animateColorAsState(
        targetValue = if (selected) {
            colors.primaryContainer.copy(alpha = 0.94f)
        } else if (isLight) {
            Color.White.copy(alpha = 0.88f)
        } else {
            Color(0xFF1F2633).copy(alpha = 0.86f)
        },
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "chipBg"
    )
    
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            colors.primary.copy(alpha = 0.85f)
        } else if (isLight) {
            colors.outlineVariant.copy(alpha = 0.72f)
        } else {
            Color.White.copy(alpha = 0.22f)
        },
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "chipBorder"
    )
    
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            colors.onPrimaryContainer
        } else if (isLight) {
            Color(0xFF1A202C)
        } else {
            Color(0xFFF2F5FA)
        },
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "chipContent"
    )

    Box(
        modifier = Modifier
            .clip(KiyoriUiShapes.card)
            .background(backgroundColor)
            .border(width = 1.dp, color = borderColor, shape = KiyoriUiShapes.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = iconContentDescription,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
                if (showText) {
                    Spacer(modifier = Modifier.width(4.dp))
                }
            }
            if (showText) {
                Text(
                    text = text,
                    color = contentColor,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
