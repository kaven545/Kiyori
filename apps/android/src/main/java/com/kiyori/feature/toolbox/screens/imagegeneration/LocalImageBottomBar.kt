package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 对照BiliHubBottomBar：50dp内容、22dp图标、11sp文字。安全区仅由外层消费一次。 */
@Composable
internal fun LocalImageBottomBar(selected: LocalImageTab,
    insets: WindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    onSelect: (LocalImageTab) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.97f), tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(insets).height(50.dp).padding(horizontal = 6.dp).selectableGroup()) {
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
                Layout(content = {
                    Box(Modifier.background(if (active) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                        RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) { Icon(image, null, Modifier.size(22.dp), tint = color) }
                    Text(page.label, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp,
                            letterSpacing = 0.sp, platformStyle = PlatformTextStyle(includeFontPadding = false),
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal))
                }, modifier = Modifier.weight(1f).fillMaxHeight().selectable(active, role = Role.Tab,
                    onClick = { onSelect(page) })) { items, constraints ->
                    val edge = 2.dp.roundToPx(); val gap = 1.dp.roundToPx()
                    val text = items[1].measure(constraints.copy(minWidth = 0, minHeight = 0,
                        maxWidth = (constraints.maxWidth - edge * 2).coerceAtLeast(0),
                        maxHeight = (constraints.maxHeight - edge * 2).coerceAtLeast(0)))
                    // 大字体按真实文字高度分配图标，不能压缩标签或让默认80dp导航覆盖50dp合同。
                    val size = minOf(30.dp.roundToPx(), constraints.maxWidth,
                        (constraints.maxHeight - edge * 2 - gap - text.height).coerceAtLeast(0))
                    val icon = items[0].measure(Constraints.fixed(minOf(62.dp.roundToPx(), constraints.maxWidth), size))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val top = (constraints.maxHeight - icon.height - gap - text.height) / 2
                        icon.placeRelative((constraints.maxWidth - icon.width) / 2, top)
                        text.placeRelative((constraints.maxWidth - text.width) / 2, top + icon.height + gap)
                    }
                }
            }
        }
    }
}
