package com.kiyori.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface

/**
 * 底部抽屉的统一骨架（对标 dsh-Go SheetTitleBar + AppSheet）：
 * - 标题行采用 20dp 左右留白 + dsh-Go 同款 32dp 淡色圆钮关闭键（48dp 触控区 + 按压缩放）；
 * - 正文滚动时自动渐显顶部 0.5dp 晨雾发丝分隔线，静止态纯净无割裂线；
 * - 底部操作区固定在底并配 0.5dp 顶边发丝线，避免在半展开/键盘弹出时被推出视口。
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
    closeIconTint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    compact: Boolean = false,
    showScrollHandle: Boolean = false,
    headerAction: (@Composable RowScope.() -> Unit)? = null,
    isScrolled: Boolean? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val dismissal = LocalKiyoriSheetDismissal.current
    val sheetDragModifier = LocalKiyoriSheetDragModifier.current
    val canNavigateBack = LocalKiyoriSheetCanNavigateBack.current
    val onSheetBack = LocalKiyoriSheetNavigateBack.current
    val horizontalPad = if (compact) 16.dp else 20.dp
    val verticalPad = if (compact) 8.dp else 12.dp
    val itemSpacing = if (compact) 8.dp else 12.dp
    val footerVerticalPad = if (compact) 10.dp else 12.dp
    val scrollState = if (scrollableContent) rememberScrollState() else null
    val effectiveScrolled = isScrolled ?: ((scrollState?.value ?: 0) > 4)
    val scrolledDividerAlpha by animateFloatAsState(
        targetValue = if (effectiveScrolled) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "drawerHeaderScrolledDivider",
    )
    val circleButtonFill = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f)

    Row(
        Modifier
            .fillMaxWidth()
            .then(sheetDragModifier)
            .padding(
                start = if (canNavigateBack) (horizontalPad - 8.dp).coerceAtLeast(8.dp) else horizontalPad,
                end = (horizontalPad - 8.dp).coerceAtLeast(8.dp),
                top = 0.dp,
                bottom = if (compact) 4.dp else 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canNavigateBack && onSheetBack != null) {
            val backInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onSheetBack,
                interactionSource = backInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .kiyoriPressScale(backInteraction),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(circleButtonFill),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        stringResource(R.string.back),
                        tint = closeIconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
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
        if (dismissal != KiyoriSheetDismissal.DRAG) {
            val closeInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onClose,
                interactionSource = closeInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .kiyoriPressScale(closeInteraction),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(circleButtonFill),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        stringResource(R.string.close),
                        tint = closeIconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
    if (scrollableContent && scrollState != null) {
        HorizontalDivider(
            modifier = Modifier.alpha(scrolledDividerAlpha),
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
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
        if (isScrolled != null) {
            HorizontalDivider(
                modifier = Modifier.alpha(scrolledDividerAlpha),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.chromeHairline,
            )
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Top,
            content = content,
        )
    }
    if (footer != null) {
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(mist.chromeFill.copy(alpha = if (isDark) 0.35f else 0.48f))
                .padding(horizontal = horizontalPad, vertical = footerVerticalPad),
        ) {
            footer()
        }
    } else if (compact) {
        Spacer(Modifier.height(6.dp))
    }
}
