package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors

/** 只在普通标题顶栏内提供紧凑槽位，不影响搜索、正文或底栏按钮。 */
internal val LocalKiyoriCompactTopBar = compositionLocalOf { false }

/** 顶部安全区的材质与普通顶栏一致；高度读取未被父级消费的 inset，隐藏栏时自然为零。 */
@Composable
internal fun KiyoriStatusBarSurface(
    insets: WindowInsets = WindowInsets.safeDrawing,
    color: Color = MaterialTheme.colorScheme.surface,
) {
    Spacer(Modifier.fillMaxWidth().background(color)
        .windowInsetsTopHeight(insets))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriTopBarActions(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    CompositionLocalProvider(
        LocalKiyoriCompactTopBar provides true,
        LocalMinimumInteractiveComponentSize provides KiyoriTopBarGeometry.action.dp,
    ) {
        Row(modifier.padding(end = KiyoriTopBarGeometry.materialEndPadding.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriTopBarIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides KiyoriTopBarGeometry.action.dp) {
        IconButton(onClick = onClick, modifier = modifier.size(KiyoriTopBarGeometry.action.dp), enabled = enabled) {
            // 约束绘制尺寸而非缩放整个按钮，保留水波纹、禁用态与原动作语义。
            Box(Modifier.size(KiyoriTopBarGeometry.icon.dp), contentAlignment = Alignment.Center) { content() }
        }
    }
}

/**
 * 顶栏右侧统一胶囊动作按钮：
 * 外层保证 48dp 纵向命中区，内层保持 34dp 轻量胶囊视觉，避免与顶栏图标按钮高度错位或被裁切。
 */
@Composable
internal fun KiyoriTopBarActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    emphasized: Boolean = false,
    tone: KiyoriSemanticTone? = null,
) {
    val resolvedTone = tone?.resolveColors()
    val containerColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh
        emphasized -> MaterialTheme.colorScheme.primary
        resolvedTone != null -> resolvedTone.container
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        emphasized -> MaterialTheme.colorScheme.onPrimary
        resolvedTone != null -> resolvedTone.icon
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val borderStroke = when {
        emphasized && enabled -> null
        resolvedTone != null && enabled ->
            BorderStroke(KiyoriSurfaceTokens.outlineWidth, resolvedTone.icon.copy(alpha = 0.28f))
        else ->
            BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant)
    }
    Box(
        modifier = modifier
            .heightIn(min = KiyoriTopBarGeometry.action.dp)
            .clip(KiyoriUiShapes.pill)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = KiyoriUiShapes.pill,
            color = containerColor,
            contentColor = contentColor,
            border = borderStroke,
            modifier = Modifier.alpha(if (enabled || busy) 1f else 0.72f),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = contentColor,
                    )
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
