package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame

/** 与负一屏、工具箱和设置首页共用主题；页面不再持有独立色板和形状。 */
@Composable
internal fun LocalImageTheme(content: @Composable () -> Unit) = KiyoriSettingsTheme {
    // 此工作台以 Box 承载页面，没有 Surface 替它提供前景色；不能继承外层的浅色内容色。
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
}

@Composable
internal fun LocalImageBackdrop(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(LocalKiyoriSettingsColors.current.pageBackground)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), content = content)
}

@Composable
internal fun LocalImageHeader(tab: LocalImageTab, onBack: () -> Unit, onHistory: () -> Unit, onSettings: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null) {
    val hasActions = tab == LocalImageTab.GENERATE || actions != null
    KiyoriCollapsingSettingsHeader(
        title = if (tab == LocalImageTab.GENERATE) "图片生成" else "图片生成 · ${tab.label}",
        onBack = onBack,
        navigationIcon = KiyoriSettingsNavigationIcon.BACK,
        headerAction = if (!hasActions) null else {
            {
                KiyoriTopBarActions {
                    if (tab == LocalImageTab.GENERATE) {
                        KiyoriTopBarIconButton(onClick = onHistory) { Icon(Icons.Outlined.FolderOpen, "作品历史") }
                        KiyoriTopBarIconButton(onClick = onSettings) { Icon(Icons.Outlined.Tune, "图片生成设置") }
                    } else actions?.invoke(this)
                }
            }
        },
        headerActionWidth = if (hasActions) (KiyoriTopBarGeometry.action * 2).dp else 0.dp,
        statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
        frame = calculateKiyoriSettingsHeaderFrame(1f),
    )
}

@Composable
internal fun LocalImageBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, KiyoriUiShapes.control),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun LocalImageParameterTile(title: String, summary: String, icon: ImageVector, expanded: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" }, colors = CardDefaults.cardColors(containerColor =
        if (expanded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
        shape = KiyoriUiShapes.card) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            LocalImageBadge(icon, Modifier.size(30.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
