package com.kiyori.feature.documents

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Segment
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kiyori.ui.components.LocalKiyoriCompactTopBar
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kiyori.feature.browser.chrome.WebSessionBrowserWindowCountIcon
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem

/**
 * 沉浸式查看页骨架。
 *
 * 栏包含系统安全区并在窗口边界裁剪。正文在显隐切换时只改变一次可用区域，
 * 不跟随动画逐帧测量；隐藏后不能继续保留展开时的占位。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentViewerScaffold(
    chromeVisible: Boolean,
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    readingPaper: DocumentPaperColors? = null,
    hideStatusBar: Boolean = false,
    hideNavigationBar: Boolean = false,
    floatingOffice: Boolean = false,
    imeAwareBottom: Boolean = false,
    content: @Composable (PaddingValues, PaddingValues) -> Unit,
) {
    var topHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val hiddenFraction by animateFloatAsState(
        targetValue = if (chromeVisible) 0f else 1f,
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "documentChromeTop",
    )
    val shouldCaptureDocGlass = rememberShouldRenderRealtimeLiquidGlass()
    val docBackdrop = if (shouldCaptureDocGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop(MaterialTheme.colorScheme.surface) else null
    DocumentViewerSystemBars(chromeVisible, readingPaper, hideStatusBar, hideNavigationBar)
    Box(modifier.fillMaxSize().clipToBounds()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        val expanded = PaddingValues(top = with(density) { topHeight.toDp() }, bottom = with(density) { bottomHeight.toDp() })
        // 连续文本从开始就占满窗口；将底景与正文整体置入兄弟采样层，供顶栏与悬浮底栏实时折射。
        Box(
            Modifier
                .fillMaxSize()
                .then(if (docBackdrop != null) Modifier.layerBackdrop(docBackdrop) else Modifier)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            content(if (chromeVisible) expanded else PaddingValues(0.dp), expanded)
        }
        val semantics = if (chromeVisible) Modifier else Modifier.clearAndSetSemantics { }
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides docBackdrop) {
            Box(Modifier.align(Alignment.TopCenter).onSizeChanged { topHeight = it.height }
                .graphicsLayer { translationY = -topHeight * hiddenFraction }.then(semantics)) {
                KiyoriBrowserTheme {
                    DocumentReaderTheme(readingPaper) {
                        val mist = kiyoriMistBackdropColors()
                        // 状态栏与工具栏共用同一连续主题材质层，消除顶部纯白割裂感。
                        val topChromeColor = if (readingPaper != null) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            mist.backdropTop.copy(alpha = 0.94f)
                        }
                        Box(Modifier.background(topChromeColor)
                            .windowInsetsPadding(if (hideStatusBar) WindowInsets(0, 0, 0, 0)
                                else WindowInsets.systemBarsIgnoringVisibility.only(WindowInsetsSides.Top))) { topBar() }
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomHeight = it.height }
                .graphicsLayer { translationY = bottomHeight * hiddenFraction }.then(semantics)) {
                KiyoriBrowserTheme {
                    DocumentReaderTheme(readingPaper) {
                        val imeVisible = WindowInsets.isImeVisible
                        val bottomSafePadding = if (hideNavigationBar || (imeAwareBottom && imeVisible)) {
                            WindowInsets(0, 0, 0, 0)
                        } else {
                            WindowInsets.systemBarsIgnoringVisibility.only(WindowInsetsSides.Bottom)
                        }
                        Box(Modifier.background(if (floatingOffice) Color.Transparent else MaterialTheme.colorScheme.surface)
                            .then(if (floatingOffice || imeAwareBottom) Modifier.imePadding() else Modifier)
                            .windowInsetsPadding(bottomSafePadding)) { bottomBar() }
                    }
                }
            }
        }
    }
}

/** 只操作工作台 Dialog 的窗口；离开查看页即还原，不改变后面的工具箱 Activity。 */
@Composable
private fun DocumentViewerSystemBars(visible: Boolean, paper: DocumentPaperColors?, hideStatusBar: Boolean,
    hideNavigationBar: Boolean) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller) {
        val previousBehavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = previousBehavior
        }
    }
    DocumentReaderWindowAppearance(paper)
    LaunchedEffect(controller, visible, hideStatusBar, hideNavigationBar) {
        if (visible && !hideStatusBar) controller.show(WindowInsetsCompat.Type.statusBars())
        else controller.hide(WindowInsetsCompat.Type.statusBars())
        if (visible && !hideNavigationBar) controller.show(WindowInsetsCompat.Type.navigationBars())
        else controller.hide(WindowInsetsCompat.Type.navigationBars())
    }
}

/** 顶部整块：标题行 + 可选第二行 + 可选查找栏。三者一起平移，不各自独立显隐。 */
@Composable
internal fun DocumentViewerTopChrome(title: String, subtitle: String?, onBack: () -> Unit, backEnabled: Boolean,
    actions: List<DocumentViewerBarItem>, onAction: (DocumentViewerAction) -> Unit, onBlocked: (String) -> Unit,
    openedCount: Int, iconOnly: Boolean = false, secondRow: (@Composable () -> Unit)? = null, findBar: (@Composable () -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth()) {
            if (iconOnly) Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    IconButton(onClick = onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回原文") }
                }
                actions.forEach { item -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    DocumentViewerChromeButton(item, openedCount, onAction, onBlocked, Modifier.fillMaxWidth())
                } }
            } else DocumentTopBar(title = title, onBack = onBack, backEnabled = backEnabled, subtitle = subtitle, inheritTheme = true, actions = {
                actions.forEach { item -> DocumentViewerChromeButton(item, openedCount, onAction, onBlocked, Modifier.width(KiyoriTopBarGeometry.action.dp)) }
            })
            secondRow?.invoke()
            findBar?.invoke()
        }
    }
}

/** 普通文本沿用五格；Office/PDF 将四项放入胶囊，AI 独立成圆形按钮。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentViewerBottomChrome(items: List<DocumentViewerBarItem>, onAction: (DocumentViewerAction) -> Unit,
    onBlocked: (String) -> Unit, contextRow: (@Composable () -> Unit)? = null, floating: Boolean = false,
    hideMainBarOnIme: Boolean = false) {
    require(items.size == 5) { "底部必须包含五个动作" }
    if (floating) {
        val palette = rememberDocumentOfficePalette()
        val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
        val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
        val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
        val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        val glassTint = if (isDark) palette.card else Color.White
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            contextRow?.invoke()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val capsuleRowContent: @Composable () -> Unit = {
                    Row(Modifier.height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        documentViewerFloatingCapsuleItems(items).forEach { item ->
                            val tint = when {
                                !item.enabled -> palette.disabled
                                item.selected -> palette.accent
                                else -> palette.ink
                            }
                            val interactionSource = remember { MutableInteractionSource() }
                            val description = item.blockedReason?.let { "${item.label}，$it" } ?: item.label
                            Column(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 2.dp, vertical = 4.dp)
                                    .kiyoriPressScale(interactionSource)
                                    .clip(KiyoriUiShapes.pill)
                                    .background(if (item.selected) palette.selectedPill else Color.Transparent, KiyoriUiShapes.pill)
                                    .clickable(
                                        interactionSource = interactionSource,
                                        indication = ripple(bounded = true),
                                        role = Role.Button,
                                    ) { item.blockedReason?.let(onBlocked) ?: onAction(item.action) }
                                    .semantics(mergeDescendants = true) {
                                        selected = item.selected
                                        contentDescription = description
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(documentViewerIcon(item.action), null, Modifier.size(21.dp), tint = tint)
                                Text(item.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                            }
                        }
                    }
                }
                if (useLiquidGlass) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .kiyoriFloatingLiquidGlass(
                                shape = CircleShape,
                                containerColor = glassTint,
                                glassConfig = glassConfig,
                                shadowElevation = 12.dp,
                                borderWidth = 0.85.dp,
                            ),
                    ) {
                        capsuleRowContent()
                    }
                } else {
                    Surface(
                        Modifier.weight(1f),
                        color = palette.card,
                        shape = KiyoriUiShapes.pill,
                        shadowElevation = 2.dp,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, palette.border),
                    ) {
                        capsuleRowContent()
                    }
                }
                val ai = items.first { it.action == DocumentViewerAction.AI }
                val aiInteractionSource = remember { MutableInteractionSource() }
                if (useLiquidGlass) {
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .kiyoriPressScale(aiInteractionSource)
                            .kiyoriFloatingLiquidGlass(
                                shape = CircleShape,
                                containerColor = glassTint,
                                glassConfig = glassConfig,
                                shadowElevation = 12.dp,
                                borderWidth = 0.85.dp,
                            )
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = aiInteractionSource,
                                indication = ripple(bounded = true),
                                role = Role.Button,
                                onClick = { ai.blockedReason?.let(onBlocked) ?: onAction(ai.action) },
                            )
                            .semantics {
                                selected = ai.selected
                                contentDescription = ai.blockedReason?.let { "AI 助手，$it" } ?: "AI 助手"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            null,
                            Modifier.size(24.dp),
                            tint = if (ai.enabled) palette.aiAccent else palette.disabled,
                        )
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .size(60.dp)
                            .kiyoriPressScale(aiInteractionSource)
                            .semantics {
                                selected = ai.selected
                                contentDescription = ai.blockedReason?.let { "AI 助手，$it" } ?: "AI 助手"
                            },
                        shape = CircleShape,
                        color = palette.card,
                        shadowElevation = 2.dp,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, palette.border),
                        interactionSource = aiInteractionSource,
                        onClick = { ai.blockedReason?.let(onBlocked) ?: onAction(ai.action) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                null,
                                Modifier.size(24.dp),
                                tint = if (ai.enabled) palette.aiAccent else palette.disabled,
                            )
                        }
                    }
                }
            }
        }
        return
    }
    val showMainBar = !(hideMainBarOnIme && WindowInsets.isImeVisible)
    val mist = kiyoriMistBackdropColors()
    val bottomHairline = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        Color.White.copy(alpha = 0.10f)
    } else {
        mist.chromeHairline
    }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth()) {
            if (contextRow == null && showMainBar) {
                HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = bottomHairline)
            }
            contextRow?.let {
                it()
                if (showMainBar) HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = bottomHairline)
            }
            if (showMainBar) {
                // Scaffold 已消费系统栏；安全悬浮圆角胶囊置入文档下方独立承载区，不遮挡文档正文。
                KiyoriFloatingCapsuleBottomBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    topPadding = 6.dp,
                    bottomMargin = 8.dp,
                ) {
                    items.forEach { item ->
                        KiyoriFloatingCapsuleBottomBarItem(
                            contentDescription = item.blockedReason?.let { "${item.label}，$it" } ?: item.label,
                            onClick = { item.blockedReason?.let(onBlocked) ?: onAction(item.action) },
                            label = item.label,
                            selected = item.selected,
                            // 格式受限仍可点击说明原因，不能把视觉置灰误作真正禁用。
                            visualEnabled = item.enabled,
                            contentColor = if (item.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        ) { modifier ->
                            Icon(documentViewerIcon(item.action), null, modifier)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 置灰项不是不可点：点击会直接说明原因。
 * 真正禁用会让用户只看到一个灰图标，无从判断是格式限制、文档过大还是正在写入。
 */
@Composable
private fun DocumentViewerChromeButton(item: DocumentViewerBarItem, openedCount: Int,
    onAction: (DocumentViewerAction) -> Unit, onBlocked: (String) -> Unit, modifier: Modifier = Modifier) {
    val description = item.blockedReason?.let { "${item.label}，${it}" } ?: item.label
    val tint = when {
        !item.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        item.selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val compact = LocalKiyoriCompactTopBar.current
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(KiyoriUiShapes.control)
            .semantics {
                contentDescription = description
                selected = item.selected
            }
            .clickable(role = Role.Button) { item.blockedReason?.let(onBlocked) ?: onAction(item.action) },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (item.action == DocumentViewerAction.OPENED_DOCUMENTS) WebSessionBrowserWindowCountIcon(openedCount,
                if (compact) Modifier.size(KiyoriTopBarGeometry.icon.dp) else Modifier)
            else if (item.action == DocumentViewerAction.MODE_EDIT && item.selected) Box(
                Modifier.size(34.dp).background(rememberDocumentOfficePalette().accentSoft, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, null, Modifier.size(22.dp).alpha(if (item.enabled) 1f else .38f), tint = rememberDocumentOfficePalette().accent)
            } else Icon(documentViewerIcon(item.action), null,
                Modifier.size(if (compact) KiyoriTopBarGeometry.icon.dp else 24.dp).alpha(if (item.enabled) 1f else .38f), tint = tint)
        }
    }
}

internal fun documentViewerIcon(action: DocumentViewerAction): ImageVector = when (action) {
    DocumentViewerAction.SAVE_COPY -> Icons.Outlined.SaveAs
    DocumentViewerAction.OPENED_DOCUMENTS -> Icons.Outlined.Layers
    DocumentViewerAction.SHARE -> Icons.Outlined.Share
    DocumentViewerAction.FILE_DRAWER -> Icons.Outlined.Menu
    DocumentViewerAction.MODE_EDIT -> Icons.Outlined.Edit
    DocumentViewerAction.MODE_READ -> Icons.AutoMirrored.Outlined.MenuBook
    DocumentViewerAction.AI -> Icons.Outlined.AutoAwesome
    DocumentViewerAction.FIND -> Icons.Outlined.Search
    DocumentViewerAction.TOOLS -> Icons.Outlined.GridView
    DocumentViewerAction.OUTLINE -> Icons.AutoMirrored.Outlined.Segment
    DocumentViewerAction.NARRATE -> Icons.Outlined.RecordVoiceOver
    DocumentViewerAction.PAGE_LAYOUT -> Icons.Outlined.FormatSize
    DocumentViewerAction.SETTINGS -> Icons.Outlined.Settings
    DocumentViewerAction.UNDO -> Icons.AutoMirrored.Outlined.Undo
    DocumentViewerAction.REDO -> Icons.AutoMirrored.Outlined.Redo
    DocumentViewerAction.GO_TO_LINE -> Icons.Outlined.MyLocation
}
