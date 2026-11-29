package io.legado.app.ui.widget.components.divider

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LocalAppUiConfiguration

@Composable
fun SettingItemDivider(
    modifier: Modifier = Modifier
) {
    if (io.legado.app.embedded.LocalReaderDesign.current != null) {
        androidx.compose.material3.HorizontalDivider(
            modifier = modifier.padding(horizontal = 16.dp),
            thickness = 0.5.dp,
            color = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        return
    }
    val themeSettings = LocalAppUiConfiguration.current.theme
    if (!themeSettings.enableItemDivider) return

    val thickness = themeSettings.itemDividerWidth.dp
    val lengthPercent = themeSettings.itemDividerLength / 100f
    val dividerColor = if (themeSettings.itemDividerColor != 0) {
        Color(themeSettings.itemDividerColor)
    } else {
        Color.Gray.copy(alpha = 0.3f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(lengthPercent)
                .height(thickness)
                .clip(CircleShape)
                .background(dividerColor)
        )
    }
}
