package com.ai.assistance.operit.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriBottomBarGeometry

/** 固定内容行与安全区分开测量；外层已消费安全区的页面传入零 inset。 */
@Composable
internal fun KiyoriBottomBarRow(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    horizontalPadding: Dp = KiyoriBottomBarGeometry.horizontalPadding.dp,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: @Composable RowScope.() -> Unit,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides KiyoriBottomBarGeometry.actionHeight.dp) {
        Row(
            modifier.fillMaxWidth().windowInsetsPadding(windowInsets)
                .height(KiyoriBottomBarGeometry.contentHeight.dp).padding(horizontal = horizontalPadding),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** 整个等分格可点；图案位置沿用44dp视觉行，底部6dp留白也响应操作。 */
@Composable
internal fun RowScope.KiyoriBottomBarItem(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    weight: Float = 1f,
    selected: Boolean? = null,
    role: Role = Role.Button,
    enabled: Boolean = true,
    visualEnabled: Boolean = enabled,
    contentColor: Color = LocalContentColor.current,
    iconSize: Dp = (if (label == null) KiyoriBottomBarGeometry.icon else KiyoriBottomBarGeometry.labeledIcon).dp,
    showIndication: Boolean = true,
    icon: @Composable (Modifier) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.weight(weight).height(KiyoriBottomBarGeometry.contentHeight.dp)
            .clipToBounds()
            .clickable(
                enabled = enabled,
                role = role,
                interactionSource = interaction,
                indication = if (showIndication) LocalIndication.current else null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                // 有标签时由Text提供完整名称；仅额外原因或纯图标需要contentDescription，避免重复播报。
                if (label == null || contentDescription != label) this.contentDescription = contentDescription
                if (selected != null) this.selected = selected
            }
            .alpha(if (visualEnabled) 1f else .38f),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (label == null) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(KiyoriBottomBarGeometry.actionHeight.dp),
                    contentAlignment = Alignment.Center) { icon(Modifier.size(iconSize)) }
            } else {
                KiyoriBottomBarLabeledContent(label, selected == true, iconSize, Modifier.fillMaxSize(), icon)
            }
        }
    }
}

/**
 * 先按真实字体测量文字，再分配图标空间。只固定栏高会在大字体下把图标与标签互相覆盖；
 * 标签保持用户字体缩放，图标与文字使用整个50dp槽位（上下至少2dp），五格与纯图标栏始终等高。
 */
@Composable
private fun KiyoriBottomBarLabeledContent(
    label: String,
    selected: Boolean,
    iconSize: Dp,
    modifier: Modifier,
    icon: @Composable (Modifier) -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val edge = KiyoriBottomBarGeometry.labeledVerticalPadding.dp.roundToPx()
        val gap = KiyoriBottomBarGeometry.iconLabelGap.dp.roundToPx()
        val text = subcompose("label") {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = KiyoriBottomBarGeometry.labelSize.sp,
                    lineHeight = KiyoriBottomBarGeometry.labelLineHeight.sp,
                    letterSpacing = 0.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }.single().measure(constraints.copy(minWidth = 0, minHeight = 0,
            maxWidth = (constraints.maxWidth - edge * 2).coerceAtLeast(0),
            maxHeight = (constraints.maxHeight - edge * 2).coerceAtLeast(0)))
        val size = minOf(iconSize.roundToPx(), constraints.maxWidth,
            (constraints.maxHeight - edge * 2 - text.height - gap).coerceAtLeast(0))
        val image = subcompose("icon") { icon(Modifier.size(size.toDp())) }
            .single().measure(androidx.compose.ui.unit.Constraints.fixed(size, size))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val top = (constraints.maxHeight - image.height - gap - text.height) / 2
            image.placeRelative((constraints.maxWidth - image.width) / 2, top)
            text.placeRelative((constraints.maxWidth - text.width) / 2, top + image.height + gap)
        }
    }
}
