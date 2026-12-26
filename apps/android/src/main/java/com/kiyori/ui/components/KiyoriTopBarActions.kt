package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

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

/** 全站顶栏与无文字动作按钮统一的长按名称悬浮提示（Tooltip）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriActionTooltip(
    label: String,
    content: @Composable () -> Unit,
) {
    if (label.isBlank()) {
        content()
        return
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content,
    )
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

/**
 * 顶栏右侧统一悬浮胶囊操作容器（规范排法 1）：
 * - 视觉呈现为 40dp 高圆角晨雾悬浮胶囊（1 个按钮呈 40dp 正圆，2+ 个按钮合为一整枚胶囊），与左侧 40dp 返回圆钮严格等高齐平；
 * - 交互层完整保留 48dp 无障碍最小触控热区，不因视觉 40dp 裁切点击区；
 * - 图标默认注入当前全局主题推导出的主题调和墨色 [com.kiyori.design.theme.kiyoriTopBarIconPrimary]；
 * - 通过 SubcomposeLayout 测量内部实际宽度，若 actions 为空或条件隐藏导致宽度为 0，则自动零宽隐身。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriTopBarActionCapsule(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val iconInk = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
    SubcomposeLayout(modifier = modifier) { constraints ->
        val actionsPlaceable = subcompose("actions_row") {
            CompositionLocalProvider(
                LocalKiyoriCompactTopBar provides true,
                LocalContentColor provides iconInk,
                LocalMinimumInteractiveComponentSize provides KiyoriTopBarGeometry.action.dp,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        if (actionsPlaceable.width <= 0) {
            return@SubcomposeLayout layout(0, 0) {}
        }
        val visualHeightPx = 40.dp.roundToPx()
        val capsuleWidthPx = actionsPlaceable.width.coerceAtLeast(visualHeightPx)
        val totalHeightPx = maxOf(actionsPlaceable.height, 48.dp.roundToPx())
        val backdrop = subcompose("capsule_backdrop") {
            val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
            val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
            val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
            val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
            if (useLiquidGlass) {
                Box(
                    modifier = Modifier
                        .size(width = capsuleWidthPx.toDp(), height = 40.dp)
                        .kiyoriFloatingLiquidGlass(
                            shape = CircleShape,
                            containerColor = if (isDark) mist.cardFallbackFill else Color.White,
                            glassConfig = glassConfig,
                            shadowElevation = 6.dp,
                            borderWidth = 0.75.dp,
                        ),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(width = capsuleWidthPx.toDp(), height = 40.dp)
                        .shadow(
                            elevation = 3.dp,
                            shape = CircleShape,
                            ambientColor = mist.chromeShadow,
                            spotColor = mist.chromeShadow,
                        )
                        .clip(CircleShape)
                        .background(mist.chromeFill)
                        .border(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline, CircleShape),
                )
            }
        }.single().measure(androidx.compose.ui.unit.Constraints.fixed(capsuleWidthPx, visualHeightPx))
        layout(capsuleWidthPx, totalHeightPx) {
            backdrop.placeRelative(0, (totalHeightPx - visualHeightPx) / 2)
            actionsPlaceable.placeRelative(
                (capsuleWidthPx - actionsPlaceable.width) / 2,
                (totalHeightPx - actionsPlaceable.height) / 2,
            )
        }
    }
}

/** 各全屏对话入口共用同一行。只测量一个标题，避免页面名被挤成看似可点的「…」。 */
@Composable
internal fun KiyoriChatTopBar(
    conversationTitle: String,
    fallbackTitle: String,
    onNavigate: () -> Unit,
    showNavigationMenu: Boolean = true,
    actions: (@Composable RowScope.() -> Unit)?,
) {
    val title = conversationTitle.ifBlank { fallbackTitle }
    var showTitle by remember(title) { mutableStateOf(false) }
    val style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    KiyoriCompactTopBar(
        title = title,
        onBack = onNavigate,
        backIcon = if (showNavigationMenu) Icons.Default.Menu else Icons.AutoMirrored.Outlined.ArrowBack,
        backContentDescription = stringResource(
            if (showNavigationMenu) R.string.menu else R.string.app_content_navigate_back,
        ),
        titleContent = {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { heading() }
                    .clickable(onClickLabel = "查看完整标题") { showTitle = true },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(title, style = style, color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        actions = actions,
    )
    if (showTitle) {
        KiyoriModalBottomDrawer(onDismissRequest = { showTitle = false }) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(title, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                    style = style)
            }
        }
    }
}

/**
 * 全站标准紧凑工作区顶栏（同时承载两套并存规范）：
 * - **样式 B1（默认 `encapsulateActions = true`）**：左侧 40dp 悬浮圆钮 + 右侧等高 40dp 悬浮合并胶囊（供 AI 对话/B 站/番剧/题库/文档/音乐/分类页等使用）；
 * - **样式 B2（`encapsulateActions = false, usePlainNavigationIcon = true`）**：无底框主题调和线框风格（供双栏文件管理器等 4 按钮高频工作台使用）；
 * - 透明/晨雾背景无缝延伸至状态栏，单次消费 `Top + Horizontal` 安全区，全按钮默认采用主题自适应墨色并支持长按名称提示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriCompactTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backIcon: ImageVector = Icons.AutoMirrored.Outlined.ArrowBack,
    backContentDescription: String = "返回",
    backEnabled: Boolean = true,
    navigationSlot: (@Composable () -> Unit)? = null,
    titleContent: (@Composable () -> Unit)? = null,
    showBottomHairline: Boolean = false,
    encapsulateActions: Boolean = true,
    usePlainNavigationIcon: Boolean = false,
    containerColor: Color = Color.Transparent,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
    ),
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val iconInk = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
    val existingBackdrop = LocalLiquidGlassBackdrop.current
    val shouldSelfCapture = existingBackdrop == null && rememberShouldRenderRealtimeLiquidGlass()
    val selfBackdrop = if (shouldSelfCapture) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    val effectiveBackdrop = existingBackdrop ?: selfBackdrop
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor),
    ) {
        if (selfBackdrop != null) {
            // 若调用页尚未提供全局兄弟采样层，由顶栏自身挂载轻量晨雾兄弟采样层，确保左右悬浮按钮始终激活真实液态玻璃。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .layerBackdrop(selfBackdrop)
                    .background(if (containerColor != Color.Transparent) containerColor else MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mist, glow = false),
            )
        }
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides effectiveBackdrop) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(windowInsets)
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    when {
                        navigationSlot != null -> navigationSlot()
                        onBack != null && usePlainNavigationIcon -> {
                            val backSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            KiyoriActionTooltip(backContentDescription) {
                                IconButton(
                                    onClick = onBack,
                                    enabled = backEnabled,
                                    interactionSource = backSource,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .kiyoriPressScale(backSource),
                                ) {
                                    Icon(
                                        imageVector = backIcon,
                                        contentDescription = backContentDescription,
                                        tint = if (backEnabled) iconInk else iconInk.copy(alpha = 0.38f),
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                        onBack != null -> KiyoriGlassIconButton(
                            icon = backIcon,
                            contentDescription = backContentDescription,
                            onClick = onBack,
                            enabled = backEnabled,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                start = if (navigationSlot == null && onBack == null) 8.dp else 4.dp,
                                end = 4.dp,
                            ),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (titleContent != null) {
                            titleContent()
                        } else {
                            Column {
                                Text(
                                    text = title,
                                    modifier = Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!subtitle.isNullOrBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (actions != null) {
                        if (encapsulateActions) {
                            KiyoriTopBarActionCapsule(content = actions)
                        } else {
                            CompositionLocalProvider(
                                LocalKiyoriCompactTopBar provides true,
                                LocalContentColor provides iconInk,
                                LocalMinimumInteractiveComponentSize provides KiyoriTopBarGeometry.action.dp,
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    content = actions,
                                )
                            }
                        }
                    }
                }
                if (showBottomHairline) {
                    HorizontalDivider(
                        thickness = KiyoriSurfaceTokens.outlineWidth,
                        color = mist.chromeHairline,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriTopBarIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tooltip: String? = null,
    content: @Composable () -> Unit,
) {
    val button: @Composable () -> Unit = {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides KiyoriTopBarGeometry.action.dp) {
            IconButton(onClick = onClick, modifier = modifier.size(KiyoriTopBarGeometry.action.dp), enabled = enabled) {
                // 约束绘制尺寸而非缩放整个按钮，保留水波纹、禁用态与原动作语义。
                Box(Modifier.size(KiyoriTopBarGeometry.icon.dp), contentAlignment = Alignment.Center) { content() }
            }
        }
    }
    if (!tooltip.isNullOrBlank()) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
            tooltip = { PlainTooltip { Text(tooltip) } },
            state = rememberTooltipState(),
            content = button,
        )
    } else {
        button()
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
