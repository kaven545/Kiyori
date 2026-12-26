package com.kiyori.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriThemeSurfacePreset
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriPopupContainerColor
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface

/**
 * 全软件 C/D 类居中模态弹窗的统一 L2 晨雾实润浮层材质：
 * - 不使用低透明无模糊假玻璃，确保长文、输入框与危险操作的高对比度与零透字；
 * - 跟随全局外观的晨雾渐变、发丝描边、顶缘高光与柔和投影，与底部三态抽屉属同一视觉家族；
 * - 降低透明度或主题包选择 SOLID 预设时自动退回 L3 纯净实体高对比表面。
 */
@Composable
internal fun Modifier.kiyoriModalDialogSurface(
    shape: CornerBasedShape = KiyoriUiShapes.dialog,
    containerColor: Color? = null,
    shadowElevation: Dp? = null,
): Modifier {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val resolved = LocalKiyoriResolvedAppearance.current
    val solidOnly = resolved?.config?.reduceTransparency == true ||
        (resolved != null && resolved.surfacePreset != KiyoriThemeSurfacePreset.GLASS) ||
        resolved?.config?.liquidGlass?.enabled == false
    val mist = kiyoriMistBackdropColors()
    val baseFill = containerColor ?: LocalKiyoriPopupContainerColor.current ?: if (solidOnly) {
        scheme.surfaceContainerHigh
    } else {
        mist.sheetFallbackFill
    }
    val elevation = shadowElevation ?: KiyoriSurfaceTokens.drawerShadowElevation(isDark)
    val shadowColor = if (isDark) Color.Black.copy(alpha = 0.34f) else mist.chromeShadow
    val hairline = if (solidOnly) scheme.outlineVariant.copy(alpha = 0.65f) else mist.sheetHairline
    val rim = if (solidOnly) Color.Transparent else mist.sheetRim
    val sheenTop = if (solidOnly) {
        Color.Transparent
    } else if (isDark) {
        Color.White.copy(alpha = 0.04f)
    } else {
        mist.backdropTop.copy(alpha = 0.24f)
    }
    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            clip = false,
            ambientColor = shadowColor,
            spotColor = shadowColor,
        )
        .clip(shape)
        .background(baseFill, shape)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val strokePx = maxOf(KiyoriSurfaceTokens.outlineWidth.toPx(), 0.5.dp.toPx())
            val rimPx = maxOf(strokePx, 0.9.dp.toPx())
            val sheenBrush = if (sheenTop.alpha > 0f) {
                Brush.verticalGradient(
                    0f to sheenTop,
                    0.35f to Color.Transparent,
                    startY = 0f,
                    endY = size.height.coerceAtLeast(1f),
                )
            } else null
            val rimBrush = if (rim.alpha > 0f) {
                Brush.verticalGradient(
                    0f to rim,
                    0.22f to Color.Transparent,
                    startY = 0f,
                    endY = minOf(size.height, 140.dp.toPx()).coerceAtLeast(1f),
                )
            } else null
            onDrawWithContent {
                if (sheenBrush != null) {
                    drawOutline(outline = outline, brush = sheenBrush)
                }
                drawContent()
                drawOutline(outline = outline, color = hairline, style = Stroke(width = strokePx))
                if (rimBrush != null) {
                    drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = rimPx))
                }
            }
        }
}

/**
 * 全软件 D 类表单与复合模态弹窗骨架：
 * - 统一 28dp 晨雾实润卡片、可选语义色图标徽章标题头、0.5dp 发丝分隔与统一操作栏；
 * - 语义色仅限左上角 34dp 徽章提示功能类型，绝不覆写全局 `MaterialTheme.colorScheme`，
 *   主操作按钮、单选与输入焦点始终跟随用户的全局主题色。
 */
@Composable
internal fun KiyoriFormDialogSurface(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone? = null,
    subtitle: String? = null,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
        Column(
            modifier = modifier
                .widthIn(min = 280.dp, max = 440.dp)
                .fillMaxWidth()
                .kiyoriModalDialogSurface(shape = KiyoriUiShapes.dialog),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (icon != null) {
                    val badgeColors = iconTone?.resolveColors()
                    val badgeBg = badgeColors?.container ?: scheme.primaryContainer.copy(alpha = 0.65f)
                    val badgeFg = badgeColors?.content ?: scheme.primary
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = KiyoriUiShapes.control,
                        color = badgeBg,
                        contentColor = badgeFg,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                headerActions?.invoke(this)
            }
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
            Column(modifier = Modifier.weight(1f, fill = false)) {
                content()
            }
            if (footer != null) {
                HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = footer,
                )
            }
        }
    }
}

/** 快捷表单弹窗容器：结合 `KiyoriModalDialog` 与 `KiyoriFormDialogSurface`。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriFormDialog(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone? = null,
    subtitle: String? = null,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    KiyoriModalDialog(onDismissRequest = onDismissRequest) {
        KiyoriFormDialogSurface(
            title = title,
            modifier = modifier,
            icon = icon,
            iconTone = iconTone,
            subtitle = subtitle,
            headerActions = headerActions,
            footer = footer,
            content = content,
        )
    }
}

/**
 * 全软件 B 类轻量悬浮面板（如角色选择器、快捷参数浮窗）：
 * - 优先复用 `LocalKiyoriOverlayHost` 同窗渲染，获得与主题菜单一致的 L1 真液态玻璃折射；
 * - 无同窗宿主时无缝回退为同位置渲染的 L2 零透字晨雾磨砂面板；
 * - 采用极轻遮罩（浅色 10% / 深色 22%），不压暗整页破坏视觉连续性。
 */
@Composable
internal fun KiyoriFloatingPanel(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.TopCenter,
    panelPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(top = 60.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
    shape: CornerBasedShape = RoundedCornerShape(24.dp),
    maxWidth: Dp = 440.dp,
    maxHeight: Dp = 480.dp,
    transformOrigin: TransformOrigin = TransformOrigin(0.5f, 0f),
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    val mounted = visible || state.currentState || !state.isIdle
    val host = LocalKiyoriOverlayHost.current
    val dismissLatest by rememberUpdatedState(onDismissRequest)
    val contentLatest by rememberUpdatedState(content)
    val entryId = remember { Any() }

    val panelBody: @Composable () -> Unit = {
        val reduced = rememberKiyoriReducedMotion()
        val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        val lightScrim = MaterialTheme.colorScheme.scrim.copy(alpha = if (isDark) 0.22f else 0.10f)
        AnimatedVisibility(
            visibleState = state,
            modifier = Modifier.fillMaxSize().zIndex(45f),
            enter = if (reduced) EnterTransition.None else fadeIn(tween(140)),
            exit = if (reduced) ExitTransition.None else fadeOut(tween(90)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(lightScrim)
                    .pointerInput(Unit) { detectTapGestures { dismissLatest() } },
            ) {
                val motion = if (reduced) {
                    Modifier
                } else {
                    Modifier.animateEnterExit(
                        enter = scaleIn(tween(140), initialScale = 0.94f, transformOrigin = transformOrigin),
                        exit = ExitTransition.None,
                    )
                }
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    Column(
                        modifier = modifier
                            .align(alignment)
                            .safeDrawingPadding()
                            .padding(panelPadding)
                            .widthIn(max = maxWidth)
                            .heightIn(max = maxHeight)
                            .fillMaxWidth()
                            .then(motion)
                            .kiyoriPopupPanelSurface(shape = shape)
                            .pointerInput(Unit) {},
                        content = { contentLatest() },
                    )
                }
            }
        }
    }

    if (host != null) {
        if (mounted) {
            host.upsert(
                KiyoriOverlayEntry(
                    id = entryId,
                    onDismiss = { dismissLatest() },
                    content = { panelBody() },
                ),
            )
        } else {
            host.remove(entryId)
        }
        DisposableEffect(host, entryId) {
            onDispose { host.remove(entryId) }
        }
    } else if (mounted) {
        BackHandler(enabled = visible) { dismissLatest() }
        panelBody()
    }
}
