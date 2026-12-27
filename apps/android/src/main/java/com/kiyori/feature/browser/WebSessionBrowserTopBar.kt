package com.kiyori.feature.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import com.kiyori.ui.components.kiyoriPopupPanelSurface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import com.kiyori.ui.common.icons.KiyoriActionIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionSearchRecord
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_ACTION_SIZE_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_GAP_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_HORIZONTAL_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_SEARCH_HEIGHT_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_VERTICAL_PADDING_DP
import com.kiyori.runtime.browser.browser.WebSessionIncognitoAvailability
import com.kiyori.runtime.browser.browser.WebSessionProfile
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import com.kiyori.ui.components.KiyoriSearchHistorySection
import com.kiyori.ui.components.SearchHistoryClearConfirmationDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val WEB_SESSION_SEARCH_SCREEN_INPUT_MAX_LINES = 3
internal const val WEB_SESSION_SEARCH_SCREEN_INPUT_LINE_HEIGHT_SP = 22
internal const val WEB_SESSION_SEARCH_SCREEN_SUBMIT_ICON_SIZE_DP = 21
internal const val WEB_SESSION_SEARCH_SCREEN_ENGINE_ICON_SIZE_DP = 18
internal const val WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_HEIGHT_DP = 42
internal const val WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_ICON_SIZE_DP = 19
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_WIDTH_DP = 58
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_ICON_SIZE_DP = 14
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_LABEL_SIZE_SP = 10
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_OUTER_VERTICAL_PADDING_DP = 4
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_INFO_VERTICAL_PADDING_DP = 4
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_TITLE_SIZE_SP = 12
internal const val WEB_SESSION_SEARCH_SCREEN_CURRENT_URL_SIZE_SP = 10
internal const val WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_CHIP_HEIGHT_DP = 28
internal const val WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_ICON_SIZE_DP = 12
internal const val WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_CLOSE_SIZE_DP = 22

@Composable
internal fun WebSessionBrowserTopBar(
    currentUrl: String,
    pageTitle: String,
    detectedVideoCount: Int,
    showDetectedVideoBadge: Boolean,
    searchEngine: WebSessionSearchEngine,
    lastSearchQuery: String,
    isSearchEngineQuickSwitchBarVisible: Boolean,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onShowDetectedVideos: () -> Unit,
    onRefresh: () -> Unit,
    onSelectQuickSearchEngine: (WebSessionSearchEngine) -> Unit,
    onDismissQuickSearchEngineBar: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    loadProgress: Int = 100,
    isIncognito: Boolean = false,
    onStopLoading: (() -> Unit)? = null,
) {
    val mistColors = kiyoriMistBackdropColors()
    val httpsColors = KiyoriSemanticTone.GREEN.resolveColors()
    val loadingBlueColors = KiyoriSemanticTone.BLUE.resolveColors()
    val incognitoColors = KiyoriSemanticTone.PURPLE.resolveColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val density = LocalDensity.current
    val addressBarInteraction = remember { MutableInteractionSource() }
    val animatedProgress by animateFloatAsState(
        targetValue = (loadProgress.coerceAtLeast(if (isLoading) 6 else 0).coerceIn(0, 100) / 100f),
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "browserLoadProgress",
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        BrowserChromeLayer(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = WEB_SESSION_BROWSER_TOP_HORIZONTAL_PADDING_DP.dp,
                                vertical = WEB_SESSION_BROWSER_TOP_VERTICAL_PADDING_DP.dp,
                            ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(WEB_SESSION_BROWSER_TOP_GAP_DP.dp),
                ) {
                    BrowserChromeIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.web_session_back),
                        onClick = onBack,
                    )
                    val hasDetectedMediaBadge = showDetectedVideoBadge && detectedVideoCount > 0
                    val addressBarFill =
                        if (isIncognito) {
                            incognitoColors.container.copy(alpha = 0.28f)
                        } else {
                            mistColors.chromeFill
                        }
                    val addressBarBorder =
                        if (isIncognito) {
                            incognitoColors.icon.copy(alpha = 0.52f)
                        } else {
                            mistColors.chromeHairline
                        }
                    Surface(
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(WEB_SESSION_BROWSER_TOP_SEARCH_HEIGHT_DP.dp)
                                .kiyoriPressScale(addressBarInteraction)
                                .clip(KiyoriUiShapes.pill)
                                .clickable(
                                    interactionSource = addressBarInteraction,
                                    indication = ripple(),
                                    role = Role.Button,
                                    onClick = onOpenSearch,
                                ),
                        shape = KiyoriUiShapes.pill,
                        color = addressBarFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, addressBarBorder),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = 11.dp,
                                        end = if (hasDetectedMediaBadge) 0.dp else 11.dp,
                                    ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when {
                                isIncognito -> {
                                    val incognitoDesc = stringResource(R.string.web_session_incognito_mode)
                                    Surface(
                                        shape = KiyoriUiShapes.pill,
                                        color = incognitoColors.container,
                                        border = BorderStroke(
                                            KiyoriSurfaceTokens.outlineWidth,
                                            incognitoColors.icon.copy(alpha = 0.34f),
                                        ),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = KiyoriActionIcons.incognito,
                                                contentDescription = incognitoDesc,
                                                tint = incognitoColors.icon,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                                currentUrl.startsWith("https://", ignoreCase = true) -> Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "HTTPS 安全连接",
                                    tint = httpsColors.icon,
                                    modifier = Modifier.size(16.dp),
                                )
                                currentUrl.startsWith("http://", ignoreCase = true) -> Icon(
                                    imageVector = Icons.Filled.Language,
                                    contentDescription = "HTTP 连接",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                else -> Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = pageTitle.ifBlank { currentUrl.ifBlank { "about:blank" } },
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            if (hasDetectedMediaBadge) {
                                val detectedVideoColors = WebSessionDetectedMediaBadgeTone.resolveColors()
                                val badgeText = if (detectedVideoCount > 99) "99+" else detectedVideoCount.toString()
                                val mediaDescription = stringResource(R.string.web_session_detected_media_count, detectedVideoCount)
                                val mediaInteraction = remember { MutableInteractionSource() }
                                val badgeDensity = remember(density) {
                                    Density(
                                        density = density.density,
                                        fontScale = density.fontScale.coerceIn(0.85f, 1.15f),
                                    )
                                }
                                // 外层保持 48dp 触控区贴齐地址栏尾边，内层 26dp 胶囊留白呼吸，避免垂直裁切。
                                Box(
                                    modifier =
                                        Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable(
                                                interactionSource = mediaInteraction,
                                                indication = ripple(bounded = true),
                                                role = Role.Button,
                                                onClick = onShowDetectedVideos,
                                            )
                                            .semantics {
                                                contentDescription = mediaDescription
                                                role = Role.Button
                                            },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        modifier =
                                            Modifier
                                                .kiyoriPressScale(mediaInteraction)
                                                .height(26.dp)
                                                .widthIn(min = 26.dp),
                                        shape = KiyoriUiShapes.pill,
                                        color = detectedVideoColors.container,
                                        border = BorderStroke(
                                            KiyoriSurfaceTokens.outlineWidth,
                                            detectedVideoColors.icon.copy(alpha = 0.30f),
                                        ),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            CompositionLocalProvider(LocalDensity provides badgeDensity) {
                                                Text(
                                                    text = badgeText,
                                                    color = detectedVideoColors.content,
                                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall).copy(
                                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                                    ),
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.web_session_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    // 加载中切为停止，空闲切为刷新；与返回同属浏览器 chrome 中性墨色。
                    val showStop = isLoading && onStopLoading != null
                    AnimatedContent(
                        targetState = showStop,
                        transitionSpec = {
                            fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) togetherWith
                                fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion))
                        },
                        label = "browserRefreshStopAction",
                    ) { stopping ->
                        BrowserChromeIconButton(
                            icon = if (stopping) Icons.Outlined.Close else Icons.Outlined.Refresh,
                            contentDescription = if (stopping) "停止加载" else stringResource(R.string.web_session_refresh),
                            onClick = if (stopping) onStopLoading!! else onRefresh,
                            actionSizeDp = KiyoriSearchGeometry.trailingAction,
                        )
                    }
                }

                if (isSearchEngineQuickSwitchBarVisible && lastSearchQuery.isNotBlank()) {
                    WebSessionSearchEngineQuickSwitchBar(
                        currentEngine = searchEngine,
                        onSelectEngine = onSelectQuickSearchEngine,
                        onClose = onDismissQuickSearchEngineBar,
                    )
                }
            }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(KiyoriSurfaceTokens.outlineWidth)
                        .background(mistColors.chromeHairline),
            )
            if (isLoading && loadProgress in 0..99) {
                val indicatorColor = if (isIncognito) incognitoColors.icon else loadingBlueColors.icon
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.dp),
                    color = indicatorColor,
                    trackColor = indicatorColor.copy(alpha = 0.14f),
                    strokeCap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun WebSessionSearchEngineQuickSwitchBar(
    currentEngine: WebSessionSearchEngine,
    onSelectEngine: (WebSessionSearchEngine) -> Unit,
    onClose: () -> Unit,
) {
    val closeDescription = stringResource(R.string.close)
    val mistColors = kiyoriMistBackdropColors()
    val closeInteraction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WebSessionSearchEngine.entries.forEach { engine ->
                WebSessionQuickSearchEngineChip(
                    engine = engine,
                    selected = engine == currentEngine,
                    onClick = {
                        if (engine != currentEngine) {
                            onSelectEngine(engine)
                        }
                    },
                )
            }
        }
        Spacer(modifier = Modifier.width(2.dp))
        // 外层保底 48dp 无障碍触控热区，内层保持紧凑圆形视觉关闭钮。
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = closeInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onClose,
                    )
                    .semantics {
                        contentDescription = closeDescription
                        role = Role.Button
                    },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier =
                    Modifier
                        .kiyoriPressScale(closeInteraction)
                        .size(WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_CLOSE_SIZE_DP.dp)
                        .clip(CircleShape)
                        .indication(closeInteraction, ripple(bounded = true)),
                shape = CircleShape,
                color = mistColors.pillFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.pillHairline),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WebSessionQuickSearchEngineChip(
    engine: WebSessionSearchEngine,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else mistColors.pillFill,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "quickEngineChipBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) scheme.primary.copy(alpha = 0.28f) else mistColors.pillHairline,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "quickEngineChipBorder",
    )

    // 外层保底 48dp 垂直触控区，内层保留紧凑晨雾胶囊视觉与按压缩放。
    Box(
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.pill)
                .selectable(
                    selected = selected,
                    role = Role.Tab,
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = engine.displayName
                },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .kiyoriPressScale(interaction)
                    .heightIn(min = WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_CHIP_HEIGHT_DP.dp)
                    .clip(KiyoriUiShapes.pill)
                    .indication(interaction, ripple()),
            shape = KiyoriUiShapes.pill,
            color = bg,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, border),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Image(
                    painter = painterResource(engine.iconResId),
                    contentDescription = null,
                    modifier =
                        Modifier
                            .size(WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_ICON_SIZE_DP.dp)
                            .clip(KiyoriUiShapes.extraSmall),
                )
                Text(
                    text = engine.displayName,
                    color =
                        if (selected) {
                            scheme.onPrimaryContainer
                        } else {
                            scheme.onSurface
                        },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** B 类纯净画布浏览器顶栏：状态栏与地址栏共用同一中性 surface，隔离任意网页配色并消除两截色。 */
@Composable
private fun BrowserChromeLayer(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val backdrop = if (com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass())
        com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop(MaterialTheme.colorScheme.surface) else null
    Box(modifier) {
        Box(
            Modifier
                .matchParentSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .background(MaterialTheme.colorScheme.surface),
        )
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdrop) {
            Box(
                Modifier.fillMaxWidth().windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ),
                content = content,
            )
        }
    }
}

@Composable
private fun BrowserChromeIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    actionSizeDp: Int = WEB_SESSION_BROWSER_TOP_ACTION_SIZE_DP,
    iconSizeDp: Int = KiyoriSearchGeometry.icon,
) {
    com.kiyori.ui.components.KiyoriGlassIconButton(
        icon = icon, contentDescription = contentDescription, onClick = onClick,
        modifier = modifier.size(actionSizeDp.coerceAtLeast(48).dp),
        enabled = enabled, iconSize = iconSizeDp.dp,
    )
}

@Composable
internal fun WebSessionBrowserSearchScreen(
    currentUrl: String,
    currentTitle: String,
    searchEngine: WebSessionSearchEngine,
    searchHistory: List<WebSessionSearchRecord>,
    draft: String,
    isEnginePanelVisible: Boolean,
    onDraftChange: (String) -> Unit,
    onEnginePanelVisibleChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    systemBackEnabled: Boolean,
    onSubmit: () -> Unit,
    onSelectEngine: (WebSessionSearchEngine) -> Unit,
    onOpenSearchRecord: (WebSessionSearchRecord) -> Unit,
    onDeleteSearchRecords: suspend (Set<WebSessionSearchRecord>) -> Unit,
    onClearSearchHistory: suspend () -> Unit,
    onCopyCurrentUrl: () -> Unit,
    onOpenCurrentUrl: () -> Unit,
    onEditCurrentUrl: () -> Unit,
    selectedProfile: WebSessionProfile,
    incognitoAvailability: WebSessionIncognitoAvailability,
    onToggleProfile: () -> Unit,
    profileFeedback: String?,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val panelDismissInteractionSource = remember { MutableInteractionSource() }
    var isHistoryEditing by remember { mutableStateOf(false) }
    var showClearHistoryConfirmation by remember { mutableStateOf(false) }
    val inputHint = stringResource(R.string.web_session_search_placeholder)
    val historyScope = rememberCoroutineScope()
    var pendingDeletion by remember { mutableStateOf(emptySet<WebSessionSearchRecord>()) }
    var savingHistory by remember { mutableStateOf(false) }
    var historySaveFailed by remember { mutableStateOf(false) }
    var inputLineCount by remember { mutableIntStateOf(1) }
    val inputLineHeightDp = with(density) {
        WEB_SESSION_SEARCH_SCREEN_INPUT_LINE_HEIGHT_SP.sp.toDp()
    }
    val inputMinHeight =
        WEB_SESSION_BROWSER_TOP_SEARCH_HEIGHT_DP.dp +
            inputLineHeightDp * (inputLineCount - 1)
    var searchHeaderHeight by
        remember {
            mutableStateOf(
                (
                    KiyoriSearchGeometry.barHeight
                ).dp,
            )
        }
    val visibleSearchHistory = searchHistory.filterNot { it in pendingDeletion }

    fun submitSearch() {
        if (savingHistory) return
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onSubmit()
    }

    fun closeSearch() {
        if (savingHistory) return
        if (showClearHistoryConfirmation) {
            showClearHistoryConfirmation = false
            return
        }
        if (isEnginePanelVisible) {
            onEnginePanelVisibleChange(false)
            return
        }
        if (isHistoryEditing) {
            pendingDeletion = emptySet()
            historySaveFailed = false
            isHistoryEditing = false
            return
        }
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onBack()
    }

    fun saveHistory(clearAll: Boolean) {
        if (savingHistory || !isHistoryEditing) return
        val selected = pendingDeletion.intersect(searchHistory.toSet())
        historySaveFailed = false
        if (!clearAll && selected.isEmpty()) {
            pendingDeletion = emptySet()
            isHistoryEditing = false
            return
        }
        savingHistory = true
        historyScope.launch {
            try {
                // “完成”只提交当时勾选的记录。“清空”有单独确认，不能将前者升级成后者。
                if (clearAll) onClearSearchHistory() else onDeleteSearchRecords(selected)
                isHistoryEditing = false
                pendingDeletion = emptySet()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 存储异常可能包含查询内容。保留草稿供用户重试，不回显异常或查询。
                historySaveFailed = true
            } finally {
                savingHistory = false
            }
        }
    }

    BackHandler(
        enabled = systemBackEnabled,
        onBack = ::closeSearch,
    )

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    LaunchedEffect(searchHistory) {
        pendingDeletion = pendingDeletion.intersect(searchHistory.toSet())
        if (searchHistory.isEmpty()) {
            isHistoryEditing = false
            showClearHistoryConfirmation = false
            historySaveFailed = false
        }
    }

    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        BrowserChromeLayer(Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size ->
                                searchHeaderHeight = with(density) { size.height.toDp() }
                            }
                            .padding(
                                horizontal = WEB_SESSION_BROWSER_TOP_HORIZONTAL_PADDING_DP.dp,
                                vertical = WEB_SESSION_BROWSER_TOP_VERTICAL_PADDING_DP.dp,
                            ),
                    // 两侧动作沿用浏览器顶栏槽位，否则多行输入会把它们随行高一起向下推。
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement =
                        Arrangement.spacedBy(WEB_SESSION_BROWSER_TOP_GAP_DP.dp),
                ) {
                    BrowserChromeIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.web_session_back),
                        onClick = ::closeSearch,
                        enabled = !savingHistory,
                        modifier = Modifier.offset(y = ((KiyoriSearchGeometry.trailingAction - KiyoriSearchGeometry.leadingAction) / 2).dp),
                    )
                    Surface(
                        modifier =
                            Modifier
                                .weight(1f)
                                // 与普通顶栏的 48dp 操作垂直居中；多行只向下展开。
                                .padding(vertical = ((KiyoriSearchGeometry.trailingAction - KiyoriSearchGeometry.fieldHeight) / 2).dp)
                                // 顶边保持不动，新增文本行只推动底边和下方内容。
                                .animateContentSize(
                                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                    alignment = Alignment.TopCenter,
                                )
                                .heightIn(
                                    min = inputMinHeight,
                                ),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                        color = mistColors.sunkenFill,
                        border = BorderStroke(
                            KiyoriSurfaceTokens.outlineWidth,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                        ),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = inputMinHeight)
                                    .padding(
                                        start = 0.dp,
                                        end = if (draft.isNotBlank()) 0.dp else 8.dp,
                                    ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .clip(KiyoriUiShapes.small)
                                        .clickable(
                                            role = Role.Button,
                                            onClick = {
                                                onEnginePanelVisibleChange(!isEnginePanelVisible)
                                            },
                                        )
                                        .size(KiyoriSearchGeometry.leadingAction.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterHorizontally),
                            ) {
                                Image(
                                    painter = painterResource(searchEngine.iconResId),
                                    contentDescription = searchEngine.displayName,
                                    modifier =
                                        Modifier
                                            .size(WEB_SESSION_SEARCH_SCREEN_ENGINE_ICON_SIZE_DP.dp)
                                            .clip(KiyoriUiShapes.extraSmall),
                                )
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.web_session_search_engine),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            BasicTextField(
                                value = draft,
                                onValueChange = onDraftChange,
                                enabled = !savingHistory,
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .focusRequester(focusRequester)
                                        .semantics { contentDescription = inputHint },
                                singleLine = false,
                                minLines = 1,
                                maxLines = WEB_SESSION_SEARCH_SCREEN_INPUT_MAX_LINES,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                textStyle =
                                    MaterialTheme.typography.bodyLarge.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        lineHeight =
                                            WEB_SESSION_SEARCH_SCREEN_INPUT_LINE_HEIGHT_SP.sp,
                                    ),
                                onTextLayout = { layoutResult ->
                                    val measuredLineCount =
                                        layoutResult.lineCount.coerceIn(
                                            1,
                                            WEB_SESSION_SEARCH_SCREEN_INPUT_MAX_LINES,
                                        )
                                    if (inputLineCount != measuredLineCount) {
                                        inputLineCount = measuredLineCount
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                                decorationBox = { innerTextField ->
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (draft.isBlank()) {
                                            Text(
                                                text = inputHint,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.clearAndSetSemantics {},
                                                style =
                                                    MaterialTheme.typography.bodyLarge.copy(
                                                        lineHeight =
                                                            WEB_SESSION_SEARCH_SCREEN_INPUT_LINE_HEIGHT_SP.sp,
                                                    ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        innerTextField()
                                    }
                                },
                            )
                            if (draft.isNotBlank()) {
                                androidx.compose.material3.IconButton(
                                    onClick = { onDraftChange("") }, enabled = !savingHistory,
                                    modifier = Modifier.size(KiyoriSearchGeometry.trailingAction.dp),
                                ) {
                                    Icon(Icons.Outlined.Close, stringResource(R.string.web_session_clear_search), Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    BrowserChromeIconButton(
                        icon = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.web_session_search_submit),
                        onClick = ::submitSearch,
                        enabled = !savingHistory,
                        iconSizeDp = WEB_SESSION_SEARCH_SCREEN_SUBMIT_ICON_SIZE_DP,
                        actionSizeDp = KiyoriSearchGeometry.trailingAction,
                    )
                }

                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (currentUrl.isNotBlank() && currentUrl != "about:blank") {
                        CurrentUrlActions(
                            title = currentTitle,
                            url = currentUrl,
                            onCopy = onCopyCurrentUrl,
                            onOpen = onOpenCurrentUrl,
                            onEdit = onEditCurrentUrl,
                        )
                    }
                    KiyoriSearchHistorySection(
                        queries = visibleSearchHistory.map { it.query },
                        hasHistory = searchHistory.isNotEmpty(),
                        isEditing = isHistoryEditing,
                        pendingCount = searchHistory.size - visibleSearchHistory.size,
                        saving = savingHistory,
                        saveFailed = historySaveFailed,
                        onEdit = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            pendingDeletion = emptySet()
                            isHistoryEditing = true
                        },
                        onClear = { showClearHistoryConfirmation = true },
                        onDone = { saveHistory(clearAll = false) },
                        onOpen = { query -> visibleSearchHistory.firstOrNull { it.query == query }?.let(onOpenSearchRecord) },
                        onDelete = { query ->
                            visibleSearchHistory.firstOrNull { it.query == query }?.let { record ->
                                pendingDeletion = pendingDeletion + record
                            }
                        },
                        leadingAction = {
                            com.kiyori.ui.components.KiyoriSearchHistoryPrivacyAction(
                                privateMode = selectedProfile == WebSessionProfile.INCOGNITO,
                                enabled = incognitoAvailability.isAvailable,
                                onToggle = onToggleProfile,
                            )
                        },
                    )
                }
            }

            if (isEnginePanelVisible) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(top = searchHeaderHeight)
                            .zIndex(1f)
                            .clickable(
                                interactionSource = panelDismissInteractionSource,
                                indication = null,
                                onClick = { onEnginePanelVisibleChange(false) },
                            ),
                )
            }

            AnimatedVisibility(
                visible = isEnginePanelVisible,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 10.dp,
                            top = searchHeaderHeight + 4.dp,
                            end = 10.dp,
                        )
                        .imePadding()
                        .zIndex(2f),
                enter =
                    if (reducedMotion) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(140)) +
                            scaleIn(
                                tween(140),
                                initialScale = 0.94f,
                                transformOrigin = TransformOrigin(0.5f, 0f),
                            )
                    },
                exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(90)),
            ) {
                SearchEnginePanel(
                    currentEngine = searchEngine,
                    onSelect = {
                        onEnginePanelVisibleChange(false)
                        onSelectEngine(it)
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    },
                )
            }

            profileFeedback?.let { message ->
                WebSessionBrowserProfileFeedback(message)
            }
        }
    }

    if (showClearHistoryConfirmation) {
        SearchHistoryClearConfirmationDialog(
            onDismiss = { showClearHistoryConfirmation = false },
            onConfirm = {
                showClearHistoryConfirmation = false
                saveHistory(clearAll = true)
            },
        )
    }
}

@Composable
internal fun BoxScope.WebSessionBrowserProfileFeedback(message: String) {
    Surface(
        modifier =
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 32.dp),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 4.dp,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun SearchEnginePanel(
    currentEngine: WebSessionSearchEngine,
    onSelect: (WebSessionSearchEngine) -> Unit,
) {
    val blueColors = KiyoriSemanticTone.BLUE.resolveColors()
    Box(
        modifier = Modifier.fillMaxWidth().kiyoriPopupPanelSurface(),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth.value / LocalDensity.current.fontScale < 185f -> 1
            maxWidth.value / LocalDensity.current.fontScale < 355f -> 2
            else -> 3
        }
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = stringResource(R.string.web_session_choose_search_engine),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            WebSessionSearchEngine.entries.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    row.forEach { engine ->
                        val selected = engine == currentEngine
                        val cardInteraction = remember { MutableInteractionSource() }
                        Surface(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = maxOf(48, WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_HEIGHT_DP).dp)
                                    .kiyoriPressScale(cardInteraction)
                                    .semantics { this.selected = selected }
                                    .clip(KiyoriUiShapes.field)
                                    .clickable(
                                        interactionSource = cardInteraction,
                                        indication = ripple(),
                                        role = Role.Button,
                                        onClick = { onSelect(engine) },
                                    ),
                            shape = KiyoriUiShapes.field,
                            color =
                                if (selected) {
                                    blueColors.container
                                } else {
                                    androidx.compose.ui.graphics.Color.Transparent
                                },
                            border = if (selected) BorderStroke(KiyoriSurfaceTokens.outlineWidth,
                                blueColors.icon.copy(alpha = 0.32f)) else null,
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Image(
                                    painter = painterResource(engine.iconResId),
                                    contentDescription = null,
                                    modifier =
                                        Modifier
                                            .size(
                                                WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_ICON_SIZE_DP.dp,
                                            )
                                            .clip(KiyoriUiShapes.extraSmall),
                                )
                                Text(
                                    text = engine.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight =
                                        if (selected) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Medium
                                        },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = blueColors.icon)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
                }
            }
        }
    }
}

@Composable
private fun CurrentUrlActions(
    title: String,
    url: String,
    onCopy: () -> Unit,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                // 网址信息与动作直接使用页面背景，避免独立灰色卡片割裂全屏搜索页。
                .padding(
                    horizontal = 8.dp,
                    vertical =
                        WEB_SESSION_SEARCH_SCREEN_CURRENT_OUTER_VERTICAL_PADDING_DP.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .clip(KiyoriUiShapes.control)
                    .clickable(role = Role.Button, onClick = onOpen)
                    .padding(
                        horizontal = 10.dp,
                        vertical =
                            WEB_SESSION_SEARCH_SCREEN_CURRENT_INFO_VERTICAL_PADDING_DP.dp,
                    ),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        UrlActionButton(
            icon = Icons.Outlined.ContentCopy,
            title = stringResource(R.string.web_session_copy_current_url),
            onClick = onCopy,
        )
        UrlActionButton(
            icon = Icons.Outlined.Edit,
            title = stringResource(R.string.web_session_edit_current_url),
            onClick = onEdit,
        )
    }
}

@Composable
private fun UrlActionButton(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    val colors = KiyoriSemanticTone.BLUE.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier =
            Modifier
                .widthIn(min = WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_WIDTH_DP.dp)
                .heightIn(min = 48.dp)
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.control)
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier =
                Modifier.size(
                    WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_ICON_SIZE_DP.dp,
                ),
            tint = colors.icon,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
