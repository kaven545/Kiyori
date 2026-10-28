package com.kiyori.feature.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionTextSelectionActionsState
import com.kiyori.design.theme.KiyoriBrowserLightColorScheme

internal fun browserTextSelectionToolbarOffset(
    area: IntSize, menu: IntSize, anchor: IntOffset, margin: Int,
): IntOffset {
    val left = margin.coerceAtMost((area.width - menu.width).coerceAtLeast(0))
    val top = margin.coerceAtMost((area.height - menu.height).coerceAtLeast(0))
    val maxX = (area.width - menu.width - margin).coerceAtLeast(left)
    val maxY = (area.height - menu.height - margin).coerceAtLeast(top)
    val above = anchor.y - menu.height - margin
    return IntOffset((anchor.x - menu.width / 2).coerceIn(left, maxX),
        (if (above >= top) above else anchor.y + margin).coerceIn(top, maxY))
}

@Composable
internal fun BrowserTextSelectionToolbar(
    selection: WebSessionTextSelectionActionsState,
    onAskAi: () -> Unit, onCopy: () -> Unit, onSelectAll: () -> Unit,
    onSearch: () -> Unit, onTranslate: () -> Unit, onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 按实际测量尺寸一次定位；大字体和窄屏允许横向滚动，不截掉末尾动作。
    Layout(modifier = modifier.fillMaxSize(), content = {
        Surface(shape = RoundedCornerShape(24.dp), shadowElevation = 6.dp,
            color = KiyoriBrowserLightColorScheme.surface,
            contentColor = KiyoriBrowserLightColorScheme.onSurface) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 7.dp)) {
                listOf("问AI" to onAskAi, "复制" to onCopy, "全选" to onSelectAll,
                    "搜索" to onSearch, "翻译" to onTranslate, "分享" to onShare).forEach { (label, action) ->
                    Text(label, modifier = Modifier.clickable(role = Role.Button, onClick = action)
                        .defaultMinSize(minHeight = 40.dp).padding(horizontal = 9.dp, vertical = 11.dp),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        maxLines = 1, softWrap = false)
                }
            }
        }
    }) { measurables, constraints ->
        val margin = 8.dp.roundToPx()
        val placeable = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0,
            maxWidth = (constraints.maxWidth - margin * 2).coerceAtLeast(0),
            maxHeight = (constraints.maxHeight - margin * 2).coerceAtLeast(0)))
        val offset = browserTextSelectionToolbarOffset(IntSize(constraints.maxWidth, constraints.maxHeight),
            IntSize(placeable.width, placeable.height), IntOffset(selection.anchorXPx, selection.anchorYPx), margin)
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(offset.x, offset.y) }
    }
}
