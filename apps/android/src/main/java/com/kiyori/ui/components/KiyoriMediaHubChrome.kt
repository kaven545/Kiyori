package com.kiyori.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors

/**
 * 媒体模块通用透明晨雾顶栏（供哔哩哔哩、独立番剧等媒体业务共享，避免跨 feature 依赖）：
 * 委托 [KiyoriCompactTopBar]，统一 40dp 悬浮圆钮返回 + 右侧等高悬浮动作胶囊（排法 1）+ 黑白中性图标（方案 3）。
 */
@Composable
internal fun KiyoriMediaTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backContentDescription: String = "返回",
    backEnabled: Boolean = true,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
    ),
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    KiyoriCompactTopBar(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        backContentDescription = backContentDescription,
        backEnabled = backEnabled,
        windowInsets = windowInsets,
        actions = actions,
        modifier = modifier,
    )
}

/**
 * 媒体模块通用行内搜索顶栏：
 * 两侧为 40dp 悬浮圆钮，搜索框内清空操作始终预留 48dp 热区，避免输入时跳动。
 */
@Composable
internal fun KiyoriMediaSearchTopBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    backContentDescription: String = "返回",
    clearContentDescription: String = "清空关键词",
    backEnabled: Boolean = true,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
    ),
) {
    val mist = kiyoriMistBackdropColors()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(windowInsets)
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KiyoriGlassIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = backContentDescription,
                onClick = onBack,
                enabled = backEnabled,
            )
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .shadow(
                        elevation = 2.dp,
                        shape = KiyoriUiShapes.pill,
                        ambientColor = mist.chromeShadow,
                        spotColor = mist.chromeShadow,
                    ),
                shape = KiyoriUiShapes.pill,
                color = mist.chromeFill,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .padding(start = 14.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp)
                            .focusRequester(focusRequester),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { if (value.isNotBlank()) onSubmit() },
                        ),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (value.isEmpty()) {
                                    Text(
                                        text = placeholder,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    // 扩展的触控边界会和相邻文本框重叠，必须在布局中留出完整的点击区域。
                    Box(
                        modifier = Modifier.size(KiyoriSearchGeometry.trailingAction.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (value.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    onValueChange("")
                                    focusRequester.requestFocus()
                                },
                                modifier = Modifier
                                    .matchParentSize()
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = clearContentDescription
                                    },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            KiyoriGlassIconButton(
                icon = Icons.Outlined.Search,
                contentDescription = placeholder,
                onClick = onSubmit,
                enabled = value.isNotBlank(),
                tint = if (value.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * 媒体模块通用筛选胶囊：
 * 委托 [KiyoriCapsuleChip]，提供 48dp 触控区、按压缩放与清晰选中语义。
 */
@Composable
internal fun KiyoriMediaChoiceChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    compact: Boolean = true,
) {
    KiyoriCapsuleChip(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        icon = icon,
        compact = compact,
    )
}

/**
 * 媒体模块通用海报卡片（基于 [KiyoriGlassCard]，自带晨雾发丝描边与按压反馈）：
 * 支持自定义海报比例、右上角标、左下角标、评分与标题/副标题省略截断。
 */
@Composable
internal fun KiyoriMediaPosterCard(
    title: String,
    coverUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    badge: String = "",
    corner: String = "",
    score: String = "",
    enabled: Boolean = true,
    aspectRatio: Float = 0.72f,
) {
    KiyoriGlassCard(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        cornerRadius = 16.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .clip(KiyoriUiShapes.control)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            AsyncImage(
                model = coverUrl,
                contentDescription = title,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
            if (badge.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .widthIn(max = 80.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = KiyoriUiShapes.extraSmall,
                ) {
                    Text(
                        text = badge,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (corner.isNotBlank() || score.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                            ),
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = corner,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Color.White,
                        )
                        if (score.isNotBlank()) {
                            Text(
                                text = score,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Immutable
internal data class KiyoriMediaBottomTab<T>(
    val id: T,
    val label: String,
    val icon: ImageVector? = null,
    val selectedIcon: ImageVector? = icon,
    @DrawableRes val iconResId: Int? = null,
    @DrawableRes val selectedIconResId: Int? = iconResId,
    val contentDescription: String = label,
)

/**
 * 媒体模块通用纯悬浮圆角胶囊底栏：
 * 无外层不透明安全底衬，直接悬浮于列表内容之上（列表通过 [LocalKiyoriFloatingBottomBarClearance] 预留底部留白），
 * 支持 4–5 键与 4 字标签、未选中空心↔选中实心主题色图标（同时支持 Vector 与自定义 Drawable）。
 */
@Composable
internal fun <T> KiyoriMediaBottomBar(
    tabs: List<KiyoriMediaBottomTab<T>>,
    selectedId: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.navigationBars.only(
        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
    ),
) {
    KiyoriFloatingCapsuleBottomBar(
        modifier = modifier,
        windowInsets = windowInsets,
    ) {
        tabs.forEach { tab ->
            val isSelected = selectedId == tab.id
            KiyoriFloatingCapsuleBottomBarItem(
                contentDescription = tab.contentDescription,
                onClick = { onSelect(tab.id) },
                label = tab.label,
                selected = isSelected,
                role = Role.Tab,
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            ) { iconModifier ->
                val resId = if (isSelected) tab.selectedIconResId ?: tab.iconResId else tab.iconResId
                val vector = if (isSelected) tab.selectedIcon ?: tab.icon else tab.icon
                if (resId != null) {
                    Icon(
                        painter = painterResource(resId),
                        contentDescription = null,
                        modifier = iconModifier,
                    )
                } else if (vector != null) {
                    Icon(
                        imageVector = vector,
                        contentDescription = null,
                        modifier = iconModifier,
                    )
                }
            }
        }
    }
}
