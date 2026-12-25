package com.kiyori.feature.browser.chrome

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.feature.browser.WebSessionBrowserMenuIconBadge
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class KiyoriToolboxAction(
    val label: String,
    val icon: ImageVector,
    val role: KiyoriIconRole,
    val enabled: Boolean = true,
    val unavailableReason: String? = null,
    val sectionTitle: String? = null,
    val onClick: () -> Unit,
)

internal data class KiyoriToolboxSectionGroup(
    val title: String,
    val actions: List<KiyoriToolboxAction>,
)

/**
 * 分组晨雾工具箱抽屉：与浏览器二级工具箱保持同一视觉规范，每个分组每行最多放 5 个图标，超过 5 个自动换行。
 */
@Composable
internal fun KiyoriGroupedToolboxDrawer(
    title: String = "工具箱",
    sections: List<KiyoriToolboxSectionGroup>,
    onDismiss: () -> Unit,
) {
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    KiyoriBrowserTheme {
        KiyoriModalBottomDrawer(
            onDismissRequest = {
                val action = pendingAction
                pendingAction = null
                onDismiss()
                action?.invoke()
            },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = title,
                onClose = dismissDrawer,
                compact = true,
                scrollableContent = true,
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val fontScale = LocalDensity.current.fontScale
                    val columns = if (maxWidth < 330.dp || fontScale > 1.35f) 3 else KIYORI_TOOLBOX_COLUMNS
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        sections.forEach { section ->
                            if (section.actions.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = section.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                    KiyoriGlassCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        cornerRadius = 18.dp,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            section.actions.chunked(columns).forEach { rowItems ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    rowItems.forEach { item ->
                                                        val tileInteraction = remember { MutableInteractionSource() }
                                                        Surface(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .heightIn(min = 74.dp)
                                                                .alpha(if (item.enabled) 1f else 0.38f)
                                                                .kiyoriPressScale(tileInteraction, enabled = item.enabled)
                                                                .clip(KiyoriUiShapes.control)
                                                                .clickable(
                                                                    interactionSource = tileInteraction,
                                                                    indication = ripple(),
                                                                    enabled = item.enabled,
                                                                    role = Role.Button,
                                                                    onClick = {
                                                                        pendingAction = item.onClick
                                                                        dismissDrawer()
                                                                    },
                                                                )
                                                                .semantics {
                                                                    contentDescription = item.label +
                                                                        (item.unavailableReason?.let { "，$it" } ?: "")
                                                                },
                                                            shape = KiyoriUiShapes.control,
                                                            color = Color.Transparent,
                                                            tonalElevation = 0.dp,
                                                            shadowElevation = 0.dp,
                                                        ) {
                                                            Column(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                            ) {
                                                                WebSessionBrowserMenuIconBadge(
                                                                    imageVector = item.icon,
                                                                    role = item.role,
                                                                    contentDescription = null,
                                                                    containerSize = 40.dp,
                                                                    iconSize = 20.dp,
                                                                    shape = KiyoriUiShapes.control,
                                                                    enabled = item.enabled,
                                                                )
                                                                Text(
                                                                    text = item.label,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    fontWeight = FontWeight.Medium,
                                                                    color = MaterialTheme.colorScheme.onSurface,
                                                                    maxLines = 2,
                                                                    textAlign = TextAlign.Center,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                        }
                                                    }
                                                    repeat(columns - rowItems.size) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal const val KIYORI_TOOLBOX_ROWS = 3
internal const val KIYORI_TOOLBOX_COLUMNS = 5
internal fun toolboxSlotRows(actionCount: Int): List<List<Int?>> {
    require(actionCount in 0..KIYORI_TOOLBOX_ROWS * KIYORI_TOOLBOX_COLUMNS)
    return List(KIYORI_TOOLBOX_ROWS) { row -> List(KIYORI_TOOLBOX_COLUMNS) { column ->
        (row * KIYORI_TOOLBOX_COLUMNS + column).takeIf { it < actionCount }
    } }
}

/** 二级菜单没有返回栈和第四行。空槽位保留三行高度，不提供可展开至全屏的手势。 */
@Composable
internal fun KiyoriToolboxDrawer(actions: List<KiyoriToolboxAction>, onDismiss: () -> Unit) {
    val rows = toolboxSlotRows(actions.size)
    val reducedMotion = rememberKiyoriReducedMotion()
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismiss)
    fun close(action: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        visible = false
        scope.launch {
            if (!reducedMotion) delay(KiyoriMotion.DURATION_SHORT_MS.toLong())
            latestDismiss()
            action?.invoke()
        }
    }
    LaunchedEffect(Unit) { visible = true }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false,
        // 全屏遮罩覆盖状态栏；菜单内容仍由 navigationBarsPadding 处理底部安全区。
        decorFitsSystemWindows = false,
    )) {
        KiyoriDialogOwnsScrim()
        KiyoriBrowserTheme {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(kiyoriSurfaceColors().modalScrim)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { close() },
                    )
                }
                AnimatedVisibility(
                    visible,
                    Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                        slideInVertically(KiyoriMotion.standardEffectsSpec(reducedMotion)) { it / 4 },
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                        slideOutVertically(KiyoriMotion.fastEffectsSpec(reducedMotion)) { it / 4 },
                ) {
                    val mist = kiyoriMistBackdropColors()
                    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
                    val chromeLayout =
                        resolveWebSessionBrowserChromeLayout(
                            widthDp = maxWidth.value.coerceAtLeast(1f),
                            heightDp = maxHeight.value.coerceAtLeast(1f),
                        )
                    val widthModifier =
                        if (chromeLayout.shouldConstrainDrawerWidth()) {
                            Modifier.widthIn(max = chromeLayout.drawerMaxWidthDp.dp)
                        } else {
                            Modifier
                        }
                    Surface(
                        Modifier
                            .then(widthModifier)
                            .fillMaxWidth()
                            .heightIn(max = maxHeight * 0.85f)
                            .drawWithContent {
                                drawContent()
                                val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(0.5.dp.toPx())
                                val half = strokePx / 2f
                                val radiusPx = 28.dp.toPx()
                                drawRoundRect(
                                    color = mist.sheetHairline,
                                    topLeft = Offset(half, half),
                                    size = Size(size.width - strokePx, size.height + radiusPx),
                                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                                    style = Stroke(width = strokePx),
                                )
                                if (mist.sheetRim.alpha > 0f) {
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            0f to mist.sheetRim,
                                            0.22f to Color.Transparent,
                                            startY = 0f,
                                            endY = minOf(size.height, 120.dp.toPx()),
                                        ),
                                        topLeft = Offset(half, half),
                                        size = Size(size.width - strokePx, size.height + radiusPx),
                                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                                        style = Stroke(width = maxOf(strokePx, 0.9.dp.toPx())),
                                    )
                                }
                            },
                        shape = KiyoriUiShapes.sheet,
                        color = mist.sheetFallbackFill,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shadowElevation = if (isDark) 24.dp else 16.dp,
                    ) {
                        Column(
                            Modifier
                                .kiyoriMistBackdrop(mist, glow = false)
                                .navigationBarsPadding()
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                                )
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    start = WEB_SESSION_BROWSER_MENU_START_PADDING_DP.dp,
                                    end = WEB_SESSION_BROWSER_MENU_END_PADDING_DP.dp,
                                    top = 12.dp,
                                    bottom = WEB_SESSION_BROWSER_MENU_BOTTOM_PADDING_DP.dp,
                                ),
                            verticalArrangement = Arrangement.spacedBy(WEB_SESSION_BROWSER_MENU_ROW_SPACING_DP.dp),
                        ) {
                            Box(Modifier.fillMaxWidth().padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
                                Spacer(
                                    Modifier
                                        .width(36.dp)
                                        .height(4.dp)
                                        .background(
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                                            KiyoriUiShapes.pill,
                                        ),
                                )
                            }
                            val labelStyle = MaterialTheme.typography.labelSmall
                            val labelHeight = maxOf(
                                WEB_SESSION_BROWSER_MENU_LABEL_HEIGHT_DP.dp,
                                with(LocalDensity.current) { (labelStyle.lineHeight * 2).toDp() },
                            )
                            val cellHeight = (WEB_SESSION_BROWSER_MENU_CELL_VERTICAL_PADDING_DP * 2 +
                                WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP + WEB_SESSION_BROWSER_MENU_ICON_LABEL_SPACING_DP).dp + labelHeight
                            rows.forEach { row ->
                                Row(Modifier.fillMaxWidth()) {
                                    row.forEach { index ->
                                        val action = index?.let(actions::get)
                                        // 空位和实按钮使用同样的几何，不创建隐藏点击目标或无障碍节点。
                                        if (action == null) Spacer(Modifier.weight(1f).height(cellHeight))
                                        else {
                                            val cellInteraction = remember { MutableInteractionSource() }
                                            Surface(
                                                onClick = { close(action.onClick) },
                                                enabled = action.enabled && !closing,
                                                interactionSource = cellInteraction,
                                                color = Color.Transparent,
                                                shape = KiyoriUiShapes.control,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(cellHeight)
                                                    .alpha(if (action.enabled) 1f else 0.38f)
                                                    .kiyoriPressScale(cellInteraction, enabled = action.enabled && !closing)
                                                    .semantics { contentDescription = action.label + (action.unavailableReason?.let { "，$it" } ?: "") },
                                            ) {
                                                Column(
                                                    Modifier.padding(
                                                        horizontal = WEB_SESSION_BROWSER_MENU_CELL_HORIZONTAL_PADDING_DP.dp,
                                                        vertical = WEB_SESSION_BROWSER_MENU_CELL_VERTICAL_PADDING_DP.dp,
                                                    ),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                ) {
                                                    WebSessionBrowserMenuIconBadge(
                                                        action.icon,
                                                        action.role,
                                                        null,
                                                        containerSize = WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP.dp,
                                                        iconSize = WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP.dp,
                                                    )
                                                    Spacer(Modifier.height(WEB_SESSION_BROWSER_MENU_ICON_LABEL_SPACING_DP.dp))
                                                    Text(
                                                        action.label,
                                                        Modifier.fillMaxWidth().heightIn(min = labelHeight),
                                                        style = labelStyle,
                                                        maxLines = 2,
                                                        textAlign = TextAlign.Center,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
