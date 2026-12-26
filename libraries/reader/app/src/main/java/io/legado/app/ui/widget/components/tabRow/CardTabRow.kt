package io.legado.app.ui.widget.components.tabRow

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.text.AppText

/** 默认保持紧凑 32dp 最小高度，允许特定调用方（如阅读样式四标签）按需放宽至 48dp 交互槽而不改变共享签名。 */
internal val LocalCardTabHeight = compositionLocalOf { 32.dp }

/**
 * 紧凑型分段选项卡：统一缩窄垂直高度（最小 34dp，大字体时随文字自然增高不裁切），
 * 用柔和轨道包裹选项以提升层次感，替代原先受 48dp 最小卡片高度撑高的笨重方块。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardTabRow(
    tabTitles: List<String>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    onTabLongClick: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    tabEndContent: (@Composable (Int) -> Unit)? = null,
    scrollable: Boolean = false,
) {
    val scrollState = rememberScrollState()
    val tabWidths = remember(tabTitles) { mutableStateMapOf<Int, Int>() }
    val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
    // 只有全部 tab 完成测量后的偏移才是准确的，否则会先按缺失宽度为 0 居中再回弹。
    val selectedPosition = tabWidths[selectedTabIndex]
        ?.takeIf { tabWidths.size == tabTitles.size }
        ?.let { width ->
            val left =
                (0 until selectedTabIndex).sumOf { tabWidths[it] ?: 0 } + selectedTabIndex * gap
            left to width
        }
    LaunchedEffect(scrollable, selectedPosition, scrollState.maxValue, scrollState.viewportSize) {
        if (scrollable && selectedPosition != null) {
            val (left, width) = selectedPosition
            val offset = left - (scrollState.viewportSize - width) / 2
            scrollState.animateScrollTo(offset.coerceIn(0, scrollState.maxValue))
        }
    }
    var lastSelectedTabIndex by remember { mutableIntStateOf(selectedTabIndex) }
    val isSelectionChanged = selectedTabIndex != lastSelectedTabIndex

    SideEffect {
        lastSelectedTabIndex = selectedTabIndex
    }

    val animSpec = if (isSelectionChanged) tween<Color>(durationMillis = 180) else snap()
    val embeddedKiyori = io.legado.app.embedded.LocalReaderDesign.current != null
    val trackShape = RoundedCornerShape(12.dp)
    val itemShape = RoundedCornerShape(9.dp)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = trackShape,
        color = if (embeddedKiyori) {
            LegadoTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        } else {
            LegadoTheme.colorScheme.surfaceContainerLow
        },
        border = if (embeddedKiyori) {
            BorderStroke(0.5.dp, LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        } else {
            null
        },
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (scrollable) Modifier.horizontalScroll(scrollState) else Modifier)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabTitles.forEachIndexed { index, title ->
                val isSelected = selectedTabIndex == index
                val containerColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (embeddedKiyori) LegadoTheme.colorScheme.primaryContainer else LegadoTheme.colorScheme.secondaryContainer
                    } else {
                        Color.Transparent
                    },
                    animationSpec = animSpec,
                    label = "tabColor",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (embeddedKiyori) LegadoTheme.colorScheme.onPrimaryContainer else LegadoTheme.colorScheme.onSecondaryContainer
                    } else {
                        LegadoTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = animSpec,
                    label = "tabContentColor",
                )
                val borderModifier = if (embeddedKiyori && isSelected) {
                    Modifier.border(
                        width = 0.5.dp,
                        color = LegadoTheme.colorScheme.primary.copy(alpha = 0.28f),
                        shape = itemShape,
                    )
                } else {
                    Modifier
                }

                Box(
                    modifier = (if (scrollable) {
                        Modifier
                            .widthIn(min = 48.dp, max = 180.dp)
                            .onSizeChanged { tabWidths[index] = it.width }
                    } else {
                        Modifier.weight(1f)
                    })
                        .heightIn(min = LocalCardTabHeight.current)
                        .clip(itemShape)
                        .background(containerColor, itemShape)
                        .then(borderModifier)
                        .semantics { selected = isSelected }
                        .combinedClickable(
                            role = Role.Tab,
                            onClick = { onTabSelected(index) },
                            onLongClick = onTabLongClick?.let { { it(index) } },
                        )
                        .padding(
                            horizontal = if (scrollable) 12.dp else 6.dp,
                            vertical = 6.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    AppText(
                        text = title,
                        style = LegadoTheme.typography.labelMediumEmphasized,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .then(if (scrollable) Modifier else Modifier.fillMaxWidth())
                            .padding(horizontal = if (tabEndContent == null) 0.dp else 18.dp),
                        textAlign = TextAlign.Center,
                    )
                    if (tabEndContent != null) {
                        Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                            tabEndContent(index)
                        }
                    }
                }
            }
        }
    }
}
