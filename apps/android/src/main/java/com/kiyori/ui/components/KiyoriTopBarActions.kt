package com.kiyori.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriTopBarGeometry

/** 只在普通标题顶栏内提供紧凑槽位，不影响搜索、正文或底栏按钮。 */
internal val LocalKiyoriCompactTopBar = compositionLocalOf { false }

/** 顶部安全区的材质与普通顶栏一致；高度读取未被父级消费的 inset，隐藏栏时自然为零。 */
@Composable
internal fun KiyoriStatusBarSurface(
    insets: WindowInsets = WindowInsets.safeDrawing,
) {
    Spacer(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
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
