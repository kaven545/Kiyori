package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow

/** 五个工作区保留紧凑导航与大字体自适应；颜色和形状沿用首页共享主题。 */
@Composable
internal fun LocalImageBottomBar(selected: LocalImageTab,
    insets: WindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    onSelect: (LocalImageTab) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        shape = KiyoriUiShapes.sheet) {
        KiyoriBottomBarRow(Modifier.selectableGroup(), windowInsets = insets, horizontalPadding = 6.dp) {
            LocalImageTab.entries.forEach { page ->
                val active = selected == page
                val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                val image = when (page) {
                    LocalImageTab.GENERATE -> Icons.Outlined.AutoAwesome
                    LocalImageTab.HISTORY -> Icons.Outlined.History
                    LocalImageTab.MODELS -> Icons.Outlined.Widgets
                    LocalImageTab.LOGS -> Icons.AutoMirrored.Outlined.ReceiptLong
                    LocalImageTab.SETTINGS -> Icons.Outlined.Settings
                }
                KiyoriBottomBarItem(
                    contentDescription = page.label,
                    label = page.label,
                    selected = active,
                    role = Role.Tab,
                    contentColor = color,
                    onClick = { onSelect(page) },
                ) { iconModifier ->
                    Icon(image, null, iconModifier, tint = color)
                }
            }
        }
    }
}
