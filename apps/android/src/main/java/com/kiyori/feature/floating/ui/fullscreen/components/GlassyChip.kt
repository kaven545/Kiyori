package com.kiyori.feature.floating.ui.fullscreen.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriUiShapes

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
    val backgroundColor by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.36f),
        animationSpec = tween(220),
        label = "chipBg"
    )
    
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.22f),
        animationSpec = tween(220),
        label = "chipBorder"
    )
    
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.onPrimaryContainer else Color.White.copy(alpha = 0.92f),
        animationSpec = tween(220),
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
