package com.kiyori.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

/**
 * 底部抽屉的统一骨架：标题行与操作区固定，只有正文滚动。
 * 共享抽屉宿主已经消费过系统栏和键盘 inset 并限定了可见视口，这里不再重复避让，
 * 所以操作按钮在初始高度、半展开、完全展开和任意滚动位置都留在屏内可点。
 *
 * @param scrollableContent 正文自带滚动容器（如 LazyColumn）时传 false，并在其上加 Modifier.weight(1f)。
 * @param compact 紧凑密度模式：收紧标题行、区块间距与四周留白，适合工具型控制抽屉。
 * @param showScrollHandle 当 scrollableContent=true 时可选挂载同款右侧快速滚动拉链。
 */
@Composable
internal fun ColumnScope.KiyoriDrawerScaffold(
    title: String,
    onClose: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    scrollableContent: Boolean = true,
    closeIconTint: androidx.compose.ui.graphics.Color = LocalContentColor.current,
    compact: Boolean = false,
    showScrollHandle: Boolean = false,
    headerAction: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val horizontalPad = if (compact) 16.dp else 20.dp
    val verticalPad = if (compact) 6.dp else 12.dp
    val itemSpacing = if (compact) 8.dp else 12.dp
    val footerVerticalPad = if (compact) 8.dp else 12.dp

    Row(
        Modifier.fillMaxWidth().padding(
            start = horizontalPad,
            end = if (compact) 6.dp else 8.dp,
            top = 0.dp,
            bottom = if (compact) 2.dp else 0.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (headerAction != null) {
            headerAction()
        }
        IconButton(
            onClick = onClose,
            modifier = if (compact) Modifier.size(38.dp) else Modifier,
        ) {
            Icon(
                Icons.Outlined.Close,
                stringResource(R.string.close),
                tint = closeIconTint,
                modifier = if (compact) Modifier.size(20.dp) else Modifier,
            )
        }
    }
    if (scrollableContent) {
        val scrollState = rememberScrollState()
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = horizontalPad, vertical = verticalPad),
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
                content = content,
            )
            if (showScrollHandle) {
                KiyoriScrollStateHandle(
                    scrollState = scrollState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                )
            }
        }
    } else {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Top,
            content = content,
        )
    }
    if (footer != null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPad, vertical = footerVerticalPad)) {
            footer()
        }
    } else if (compact) {
        Spacer(Modifier.height(6.dp))
    }
}
