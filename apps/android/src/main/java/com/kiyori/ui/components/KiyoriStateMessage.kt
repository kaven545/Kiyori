package com.kiyori.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.design.theme.KiyoriUiShapes

/** 空态/引导正文共用层次。内容、恢复动作和任务状态由调用方持有，不在这里推断。 */
@Composable
internal fun KiyoriStateMessage(
    title: String,
    description: String = "",
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
) {
    // 只有宿主限定了高度才在这里滚动。列表项与外层滚动页直接展开，让外层接管滚动。
    BoxWithConstraints(
        modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 480.dp).wrapContentHeight(Alignment.CenterVertically),
    ) {
        val compact = maxHeight < 248.dp
        val shortPadding = KiyoriLayoutTokens.sectionPadding
        val horizontal = if (maxWidth < 360.dp) KiyoriLayoutTokens.pagePadding else 24.dp
        val scroll = if (constraints.hasBoundedHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(
            scroll.fillMaxWidth().padding(horizontal = horizontal, vertical = if (compact) shortPadding else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                badge != null -> badge()
                icon != null -> {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = iconContainerColor,
                        modifier = Modifier.size(if (compact) 44.dp else 56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(if (compact) 24.dp else 28.dp),
                            )
                        }
                    }
                }
            }
            if (badge != null || icon != null) Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            action?.let {
                Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
                Box(
                    Modifier.sizeIn(
                        minWidth = KiyoriLayoutTokens.minimumTouchTarget,
                        minHeight = KiyoriLayoutTokens.minimumTouchTarget,
                    ),
                    contentAlignment = Alignment.Center,
                    propagateMinConstraints = true,
                ) { it() }
            }
        }
    }
}
