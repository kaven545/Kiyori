package com.kiyori.app.shell

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.AiHomeQuickAction
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.feature.browser.chrome.WebSessionBrowserWindowCountIcon
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.domain.WeatherHomeSummary
import com.kiyori.feature.toolbox.weather.ui.WeatherConditionIcon
import com.kiyori.feature.toolbox.weather.ui.WeatherPalette
import com.kiyori.integration.camera.launchPhotoWorkbench
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal fun KiyoriSoftwareHomePage(
    browserWindowCount: Int,
    onSearchClick: () -> Unit,
    onAiClick: () -> Unit,
    onAiQuickAction: (AiHomeQuickAction) -> Unit,
    onOpenWeather: (openCityManager: Boolean) -> Unit,
    onWindowsClick: () -> Unit,
) {
    var selectedMode by rememberSaveable { mutableStateOf(KiyoriSoftwareHomeMode.SEARCH) }
    val mist = kiyoriMistBackdropColors()
    val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val ambientGlowColor = MaterialTheme.colorScheme.primary.copy(alpha = if (isDarkSurface) 0.11f else 0.07f)

    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
    KiyoriLiquidGlassBackdropBox(
        modifier = Modifier.fillMaxSize(),
        content = {
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .kiyoriMistBackdrop(mist)
                        .drawBehind {
                            // 居中柔光晕托起品牌与搜索卡片，消除空旷冷清感且不引入硬边界。
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(ambientGlowColor, Color.Transparent),
                                    center = Offset(size.width * 0.5f, size.height * 0.42f),
                                    radius = size.minDimension * 0.62f,
                                ),
                                radius = size.minDimension * 0.62f,
                                center = Offset(size.width * 0.5f, size.height * 0.42f),
                            )
                        }
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(bottom = 58.dp),
            ) {
                val layout = resolveKiyoriSoftwareHomeLayout(maxWidth.value)
                val heightLayout = resolveKiyoriSoftwareHomeHeightLayout(maxHeight.value)
                val horizontalPadding =
                    when (layout) {
                        KiyoriSoftwareHomeLayout.COMPACT ->
                            KIYORI_HOME_COMPACT_HORIZONTAL_PADDING_DP.dp
                        KiyoriSoftwareHomeLayout.MEDIUM ->
                            KIYORI_HOME_MEDIUM_HORIZONTAL_PADDING_DP.dp
                        KiyoriSoftwareHomeLayout.EXPANDED ->
                            KIYORI_HOME_EXPANDED_HORIZONTAL_PADDING_DP.dp
                    }
                val contentMaxWidth =
                    when (layout) {
                        KiyoriSoftwareHomeLayout.COMPACT -> KIYORI_HOME_COMPACT_MAX_WIDTH_DP.dp
                        KiyoriSoftwareHomeLayout.MEDIUM -> KIYORI_HOME_MEDIUM_MAX_WIDTH_DP.dp
                        KiyoriSoftwareHomeLayout.EXPANDED -> KIYORI_HOME_EXPANDED_MAX_WIDTH_DP.dp
                    }
                val useShortViewportLayout = heightLayout == KiyoriSoftwareHomeHeightLayout.SHORT
                val searchFrameHeight =
                    if (useShortViewportLayout) {
                        KIYORI_HOME_SHORT_SEARCH_FRAME_HEIGHT_DP.dp
                    } else {
                        KIYORI_HOME_REGULAR_SEARCH_FRAME_HEIGHT_DP.dp
                    }
                val brandSearchSpacing = if (useShortViewportLayout) 8.dp else 16.dp

                Layout(
                    modifier = Modifier.fillMaxSize().padding(horizontal = horizontalPadding),
                    content = {
                        KiyoriHomeBrandTitle()
                        KiyoriHomeSearchFrame(
                            mode = selectedMode,
                            onModeSelected = { mode -> selectedMode = mode },
                            onPrimaryClick = {
                                when (resolveKiyoriSoftwareHomePrimaryTarget(selectedMode)) {
                                    KiyoriSoftwareHomePrimaryTarget.WEB_SEARCH -> onSearchClick()
                                    KiyoriSoftwareHomePrimaryTarget.AI_HOME -> onAiClick()
                                }
                            },
                            onAiQuickAction = { action ->
                                selectedMode = KiyoriSoftwareHomeMode.AI
                                onAiQuickAction(action)
                            },
                            frameHeight = searchFrameHeight,
                            useShortViewportLayout = useShortViewportLayout,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                ) { measurables, constraints ->
                    val contentWidth = minOf(constraints.maxWidth, contentMaxWidth.roundToPx())
                    val titlePlaceable =
                        measurables[0].measure(
                            constraints.copy(minWidth = 0, maxWidth = contentWidth, minHeight = 0),
                        )
                    val searchPlaceable =
                        measurables[1].measure(
                            Constraints(
                                minWidth = contentWidth,
                                maxWidth = contentWidth,
                                minHeight = 0,
                                maxHeight = constraints.maxHeight,
                            ),
                        )
                    val spacing = brandSearchSpacing.roundToPx()
                    val searchTopY =
                        resolveKiyoriSoftwareHomeSearchTopY(
                            availableHeight = constraints.maxHeight.toFloat(),
                            titleHeight = titlePlaceable.height.toFloat(),
                            titleSpacing = spacing.toFloat(),
                        ).roundToInt()
                    val titleY = searchTopY - spacing - titlePlaceable.height

                    layout(constraints.maxWidth, constraints.maxHeight) {
                        titlePlaceable.placeRelative(
                            x = (constraints.maxWidth - titlePlaceable.width) / 2,
                            y = titleY,
                        )
                        searchPlaceable.placeRelative(
                            x = (constraints.maxWidth - searchPlaceable.width) / 2,
                            y = searchTopY,
                        )
                    }
                }
            }
        },
        overlay = {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                val layout = resolveKiyoriSoftwareHomeLayout(maxWidth.value)
                val heightLayout = resolveKiyoriSoftwareHomeHeightLayout(maxHeight.value)
                val horizontalPadding =
                    when (layout) {
                        KiyoriSoftwareHomeLayout.COMPACT ->
                            KIYORI_HOME_COMPACT_HORIZONTAL_PADDING_DP.dp
                        KiyoriSoftwareHomeLayout.MEDIUM ->
                            KIYORI_HOME_MEDIUM_HORIZONTAL_PADDING_DP.dp
                        KiyoriSoftwareHomeLayout.EXPANDED ->
                            KIYORI_HOME_EXPANDED_HORIZONTAL_PADDING_DP.dp
                    }
                val topActionsVerticalPadding =
                    if (heightLayout == KiyoriSoftwareHomeHeightLayout.SHORT) 0.dp else 6.dp
                KiyoriHomeTopActions(
                    browserWindowCount = browserWindowCount,
                    onOpenWeather = onOpenWeather,
                    onWindowsClick = onWindowsClick,
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(
                                horizontal = horizontalPadding,
                                vertical = topActionsVerticalPadding,
                            ),
                )
            }
        },
    )
    }
}

internal enum class KiyoriSoftwareHomeLayout {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

internal enum class KiyoriSoftwareHomeHeightLayout {
    SHORT,
    REGULAR,
}

internal enum class KiyoriSoftwareHomeMode {
    SEARCH,
    AI,
}

internal enum class KiyoriSoftwareHomePrimaryTarget {
    WEB_SEARCH,
    AI_HOME,
}

internal const val KIYORI_SOFTWARE_HOME_GOLDEN_TOP_FRACTION = 0.382f
internal const val KIYORI_HOME_MODE_SEGMENT_WIDTH_DP = 120
internal const val KIYORI_HOME_MODE_SEGMENT_HEIGHT_DP = 40
internal const val KIYORI_HOME_BRAND_ICON_SIZE_DP = 18
internal const val KIYORI_HOME_REGULAR_SEARCH_FRAME_HEIGHT_DP = 114
internal const val KIYORI_HOME_SHORT_SEARCH_FRAME_HEIGHT_DP = 96
internal const val KIYORI_HOME_COMPACT_HORIZONTAL_PADDING_DP = 24
internal const val KIYORI_HOME_MEDIUM_HORIZONTAL_PADDING_DP = 48
internal const val KIYORI_HOME_EXPANDED_HORIZONTAL_PADDING_DP = 72
internal const val KIYORI_HOME_COMPACT_MAX_WIDTH_DP = 544
internal const val KIYORI_HOME_MEDIUM_MAX_WIDTH_DP = 584
internal const val KIYORI_HOME_EXPANDED_MAX_WIDTH_DP = 624
internal const val KIYORI_HOME_SEARCH_FRAME_STROKE_WIDTH_DP = 1
internal const val KIYORI_HOME_TOOL_ICON_SIZE_DP = 20
internal const val KIYORI_HOME_ATTACHMENT_ICON_SIZE_DP = 24
internal const val KIYORI_HOME_ATTACHMENT_ICON_ALPHA = 0.9f
internal const val KIYORI_HOME_PANEL_CORNER_RADIUS_DP = 22
internal const val KIYORI_HOME_PANEL_THEME_BORDER_ALPHA = 0.24f
internal const val KIYORI_HOME_PANEL_FOCUSED_BORDER_ALPHA = 0.65f

internal fun resolveKiyoriSoftwareHomeLayout(widthDp: Float): KiyoriSoftwareHomeLayout =
    when {
        widthDp >= 840f -> KiyoriSoftwareHomeLayout.EXPANDED
        widthDp >= 600f -> KiyoriSoftwareHomeLayout.MEDIUM
        else -> KiyoriSoftwareHomeLayout.COMPACT
    }

internal fun resolveKiyoriSoftwareHomeHeightLayout(heightDp: Float): KiyoriSoftwareHomeHeightLayout =
    if (heightDp < 440f) {
        KiyoriSoftwareHomeHeightLayout.SHORT
    } else {
        KiyoriSoftwareHomeHeightLayout.REGULAR
    }

internal fun resolveKiyoriSoftwareHomeSearchTopY(
    availableHeight: Float,
    titleHeight: Float,
    titleSpacing: Float,
): Float =
    maxOf(
        availableHeight * KIYORI_SOFTWARE_HOME_GOLDEN_TOP_FRACTION,
        titleHeight + titleSpacing,
    )

internal fun resolveKiyoriSoftwareHomePrimaryTarget(
    mode: KiyoriSoftwareHomeMode,
): KiyoriSoftwareHomePrimaryTarget =
    when (mode) {
        KiyoriSoftwareHomeMode.SEARCH -> KiyoriSoftwareHomePrimaryTarget.WEB_SEARCH
        KiyoriSoftwareHomeMode.AI -> KiyoriSoftwareHomePrimaryTarget.AI_HOME
    }

@Composable
private fun KiyoriHomeTopActions(
    browserWindowCount: Int,
    onOpenWeather: (openCityManager: Boolean) -> Unit,
    onWindowsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val weatherRepository =
        remember(context) { WeatherRepository.getInstance(context.applicationContext) }
    val weatherSummary by weatherRepository.homeSummary.collectAsState()
    val workspaceState by weatherRepository.workspaceState.collectAsState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    LaunchedEffect(lifecycleOwner, weatherRepository) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                weatherRepository.refreshPrimary(force = false)
                delay(WeatherRepository.HOME_REFRESH_INTERVAL_MILLIS)
            }
        }
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KiyoriWeatherButton(
            state = weatherSummary,
            formatTemperature = { celsius -> weatherRepository.formatHomeTemperature(celsius) },
            onClick = { onOpenWeather(false) },
            onLongClick = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onOpenWeather(true)
            },
            modifier = Modifier.weight(1f, fill = false),
        )
        KiyoriBrowserWindowsButton(
            windowCount = browserWindowCount,
            onClick = onWindowsClick,
        )
    }
    // 订阅单位变更以确保切换 °C/°F 时左上角温度即时重组
    @Suppress("UNUSED_EXPRESSION")
    workspaceState.config.temperatureUnit
}

@Composable
private fun KiyoriHomeBrandTitle() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "Kiyori",
            style = MaterialTheme.typography.displaySmall.copy(
                letterSpacing = (-0.8).sp,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.SemiBold,
        )
        Image(
            painter = painterResource(R.drawable.ic_kiyori_app_icon),
            contentDescription = null,
            modifier =
                Modifier
                    .offset(y = (-2).dp)
                    .size(KIYORI_HOME_BRAND_ICON_SIZE_DP.dp),
        )
    }
}

@Composable
private fun KiyoriHomeSearchFrame(
    mode: KiyoriSoftwareHomeMode,
    onModeSelected: (KiyoriSoftwareHomeMode) -> Unit,
    onPrimaryClick: () -> Unit,
    onAiQuickAction: (AiHomeQuickAction) -> Unit,
    frameHeight: Dp,
    useShortViewportLayout: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mist = kiyoriMistBackdropColors()
    val colorScheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(colorScheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val primaryInteractionSource = remember { MutableInteractionSource() }
    val primaryFocused by primaryInteractionSource.collectIsFocusedAsState()
    val panelShape = androidx.compose.foundation.shape.RoundedCornerShape(KIYORI_HOME_PANEL_CORNER_RADIUS_DP.dp)
    val searchIconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
        resolveKiyoriIconColors(KiyoriIconRole.BROWSER, colorScheme),
    )
    val aiIconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
        resolveKiyoriIconColors(KiyoriIconRole.AI, colorScheme),
    )
    val activeModeColors = if (mode == KiyoriSoftwareHomeMode.AI) aiIconColors else searchIconColors
    val activeModeBadgeStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
        colors = if (mode == KiyoriSoftwareHomeMode.AI) {
            resolveKiyoriIconColors(KiyoriIconRole.AI, colorScheme)
        } else {
            resolveKiyoriIconColors(KiyoriIconRole.BROWSER, colorScheme)
        },
    )
    val borderColor by
        animateColorAsState(
            targetValue =
                when {
                    primaryFocused -> colorScheme.primary.copy(alpha = KIYORI_HOME_PANEL_FOCUSED_BORDER_ALPHA)
                    mode == KiyoriSoftwareHomeMode.AI -> aiIconColors.icon.copy(alpha = 0.34f)
                    else -> if (isDark) mist.cardHairline else colorScheme.primary.copy(alpha = 0.14f)
                },
            animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
            label = "homeInputPanelBorder",
        )
    // 使用纯度更高的单层不透明雾面卡片 + 零硬件阴影（shadowElevation = 0.dp），
    // 彻底杜绝半透明 Surface 叠加 Android 阴影时透出脏灰框与内部白矩形割裂的问题。
    val cardFillColor = if (isDark) mist.cardFallbackFill else Color(0xFFFCFDFF)
    val outerHaloColor = if (mode == KiyoriSoftwareHomeMode.AI) {
        aiIconColors.icon.copy(alpha = if (isDark) 0.14f else 0.08f)
    } else {
        colorScheme.primary.copy(alpha = if (isDark) 0.10f else 0.055f)
    }

    Surface(
        modifier =
            modifier
                .heightIn(min = frameHeight)
                .drawBehind {
                    val spread = 6.dp.toPx()
                    val radius = (KIYORI_HOME_PANEL_CORNER_RADIUS_DP + 5).dp.toPx()
                    drawRoundRect(
                        color = outerHaloColor,
                        topLeft = Offset(-spread / 2f, spread * 0.35f),
                        size = Size(size.width + spread, size.height + spread * 0.65f),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
                .kiyoriPressScale(primaryInteractionSource),
        shape = panelShape,
        color = cardFillColor,
        contentColor = colorScheme.onSurface,
        border =
            BorderStroke(
                width = if (primaryFocused) 1.5.dp else KIYORI_HOME_SEARCH_FRAME_STROKE_WIDTH_DP.dp,
                color = borderColor,
            ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = frameHeight)
                    .padding(
                        horizontal = 14.dp,
                        vertical = if (useShortViewportLayout) 8.dp else 12.dp,
                    ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(KiyoriUiShapes.control)
                        .clickable(
                            interactionSource = primaryInteractionSource,
                            indication = androidx.compose.material3.ripple(bounded = true),
                            role = Role.Button,
                            onClick = onPrimaryClick,
                        )
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(30.dp),
                    shape = CircleShape,
                    color = activeModeBadgeStyle.containerColor,
                    border = activeModeBadgeStyle.border,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector =
                                when (mode) {
                                    KiyoriSoftwareHomeMode.SEARCH -> Icons.Outlined.Search
                                    KiyoriSoftwareHomeMode.AI -> Icons.Outlined.AutoAwesome
                                },
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            tint = activeModeBadgeStyle.iconTint,
                        )
                    }
                }
                Crossfade(
                    targetState = mode,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    modifier = Modifier.weight(1f),
                    label = "homePromptCrossfade",
                ) { currentMode ->
                    Text(
                        text =
                            stringResource(
                                when (currentMode) {
                                    KiyoriSoftwareHomeMode.SEARCH -> R.string.kiyori_shell_search_hint
                                    KiyoriSoftwareHomeMode.AI -> R.string.kiyori_shell_ai_hint
                                },
                            ),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 使用 fill = false 约束最大宽度，避免左侧模式切换框撑满整行挤掉右下角三个图标。
                KiyoriSearchAiSegment(
                    selectedMode = mode,
                    onModeSelected = onModeSelected,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(8.dp))
                val addStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
                    colors = resolveKiyoriIconColors(KiyoriIconRole.BROWSER, colorScheme),
                )
                val voiceStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
                    colors = resolveKiyoriIconColors(KiyoriIconRole.LINK, colorScheme),
                )
                val cameraStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
                    colors = resolveKiyoriIconColors(KiyoriIconRole.IMAGE, colorScheme),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    KiyoriHomeToolButton(
                        icon = Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.add_attachment),
                        onClick = { onAiQuickAction(AiHomeQuickAction.OPEN_ATTACHMENTS) },
                        iconSizeDp = 20,
                        iconTint = addStyle.iconTint,
                        containerColor = addStyle.containerColor,
                        border = addStyle.border,
                    )
                    KiyoriHomeToolButton(
                        icon = Icons.Outlined.Mic,
                        contentDescription = stringResource(R.string.voice_input),
                        onClick = { onAiQuickAction(AiHomeQuickAction.START_VOICE_SESSION) },
                        iconSizeDp = 19,
                        iconTint = voiceStyle.iconTint,
                        containerColor = voiceStyle.containerColor,
                        border = voiceStyle.border,
                    )
                    KiyoriHomeToolButton(
                        icon = Icons.Outlined.PhotoCamera,
                        contentDescription = stringResource(R.string.attachment_camera),
                        onClick = { launchPhotoWorkbench(context) },
                        iconSizeDp = 19,
                        iconTint = cameraStyle.iconTint,
                        containerColor = cameraStyle.containerColor,
                        border = cameraStyle.border,
                    )
                }
            }
        }
    }
}

@Composable
private fun KiyoriSearchAiSegment(
    selectedMode: KiyoriSoftwareHomeMode,
    onModeSelected: (KiyoriSoftwareHomeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val colorScheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(colorScheme)
    Surface(
        modifier =
            modifier
                .widthIn(min = KIYORI_HOME_MODE_SEGMENT_WIDTH_DP.dp)
                .height(38.dp),
        shape = KiyoriUiShapes.pill,
        color = if (isDark) mist.sunkenFill else Color(0xFFF1F4FA),
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline.copy(alpha = 0.7f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        // 无生硬中间竖线，通过纯白/高对比选中胶囊形成清爽的现代分段滑块视觉。
        Row(
            modifier = Modifier.fillMaxHeight().padding(3.dp).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val searchSegmentAccent = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                resolveKiyoriIconColors(KiyoriIconRole.BROWSER, colorScheme),
            ).icon
            val aiSegmentAccent = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                resolveKiyoriIconColors(KiyoriIconRole.AI, colorScheme),
            ).icon
            KiyoriSearchAiSegmentOption(
                icon = Icons.Outlined.Search,
                label = stringResource(R.string.kiyori_shell_search_action),
                selected = selectedMode == KiyoriSoftwareHomeMode.SEARCH,
                accentColor = searchSegmentAccent,
                onClick = { onModeSelected(KiyoriSoftwareHomeMode.SEARCH) },
                modifier = Modifier.defaultMinSize(minWidth = 60.dp),
            )
            KiyoriSearchAiSegmentOption(
                icon = Icons.Outlined.AutoAwesome,
                label = stringResource(R.string.kiyori_shell_ai_action),
                selected = selectedMode == KiyoriSoftwareHomeMode.AI,
                accentColor = aiSegmentAccent,
                onClick = { onModeSelected(KiyoriSoftwareHomeMode.AI) },
                modifier = Modifier.defaultMinSize(minWidth = 60.dp),
            )
        }
    }
}

@Composable
private fun KiyoriSearchAiSegmentOption(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(colorScheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val contentColor by
        animateColorAsState(
            targetValue = if (selected) accentColor else colorScheme.onSurfaceVariant,
            animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
            label = "homeModeContent",
        )
    val backgroundColor by
        animateColorAsState(
            targetValue = when {
                selected && isDark -> colorScheme.primaryContainer.copy(alpha = 0.90f)
                selected -> Color.White
                else -> Color.Transparent
            },
            animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
            label = "homeModeBackground",
        )

    Box(
        modifier =
            modifier
                .fillMaxHeight()
                .clip(KiyoriUiShapes.pill)
                .background(backgroundColor)
                .selectable(
                    selected = selected,
                    onClick = onClick,
                    role = Role.Tab,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = contentColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun KiyoriHomeToolButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    iconSizeDp: Int = KIYORI_HOME_TOOL_ICON_SIZE_DP,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    containerColor: Color = kiyoriMistBackdropColors().sunkenFill,
    border: BorderStroke? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    // 36dp 柔和语义圆键 + 44dp 触控热区，通透轻盈、无沉闷厚重灰框。
    Box(
        modifier =
            Modifier
                .size(44.dp)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .size(36.dp)
                    .kiyoriPressScale(interactionSource)
                    .clip(CircleShape)
                    .indication(
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(bounded = true),
                    ),
            shape = CircleShape,
            color = containerColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(iconSizeDp.dp),
                    tint = iconTint,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KiyoriWeatherButton(
    state: WeatherHomeSummary,
    formatTemperature: (Double) -> String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val blue = KiyoriSemanticTone.BLUE.resolveColors().icon
    val orange = KiyoriSemanticTone.ORANGE.resolveColors().icon
    val red = KiyoriSemanticTone.RED.resolveColors().icon
    val statusIconColor =
        when (state) {
            is WeatherHomeSummary.Available -> blue
            WeatherHomeSummary.Loading -> blue
            WeatherHomeSummary.PermissionRequired,
            WeatherHomeSummary.PermissionDenied -> red
            is WeatherHomeSummary.Unavailable -> orange
        }
    val contentDescription =
        when (state) {
            is WeatherHomeSummary.Available ->
                pluralStringResource(
                    R.plurals.kiyori_home_weather_current,
                    state.temperatureC.roundToInt(),
                    state.cityName,
                    state.temperatureC.roundToInt(),
                )
            WeatherHomeSummary.Loading -> stringResource(R.string.kiyori_home_weather_loading)
            WeatherHomeSummary.PermissionRequired,
            WeatherHomeSummary.PermissionDenied ->
                stringResource(R.string.kiyori_home_weather_permission)
            is WeatherHomeSummary.Unavailable -> stringResource(R.string.kiyori_home_weather_retry)
        }
    val mist = kiyoriMistBackdropColors()
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val weatherSource = remember { MutableInteractionSource() }
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
    val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
    val weatherRowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                is WeatherHomeSummary.Available -> {
                    Box {
                        WeatherConditionIcon(
                            condition = state.condition,
                            isDay = state.isDay,
                            modifier = Modifier.size(23.dp),
                        )
                        state.highestAlertSeverity?.let { severity ->
                            val isDarkCanvas = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(WeatherPalette.alertAccentColor(severity, isDark = isDarkCanvas)),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = formatTemperature(state.temperatureC),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                        Text(
                            text = state.cityName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                WeatherHomeSummary.Loading ->
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = statusIconColor,
                    )
                WeatherHomeSummary.PermissionRequired,
                WeatherHomeSummary.PermissionDenied ->
                    Icon(
                        imageVector = Icons.Default.LocationOff,
                        contentDescription = contentDescription,
                        modifier = Modifier.size(21.dp),
                        tint = statusIconColor,
                    )
                is WeatherHomeSummary.Unavailable ->
                    Icon(
                        imageVector = Icons.Default.CloudOff,
                        contentDescription = contentDescription,
                        modifier = Modifier.size(21.dp),
                        tint = statusIconColor,
                    )
            }
        }
    }
    if (useLiquidGlass) {
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp)
                .height(42.dp)
                .kiyoriPressScale(weatherSource)
                .kiyoriFloatingLiquidGlass(
                    shape = CircleShape,
                    containerColor = if (isDark) mist.cardFallbackFill else Color.White,
                    glassConfig = glassConfig,
                    shadowElevation = 6.dp,
                    borderWidth = 0.75.dp,
                )
                .clip(CircleShape)
                .combinedClickable(
                    interactionSource = weatherSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = "管理天气城市",
                ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) {
                weatherRowContent()
            }
        }
    } else {
        Surface(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp)
                .height(42.dp)
                .kiyoriPressScale(weatherSource)
                .clip(KiyoriUiShapes.pill)
                .combinedClickable(
                    interactionSource = weatherSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = "管理天气城市",
                ),
            shape = KiyoriUiShapes.pill,
            color = if (isDark) mist.cardFallbackFill.copy(alpha = 0.92f) else Color(0xF5FFFFFF),
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            weatherRowContent()
        }
    }
}

@Composable
private fun KiyoriBrowserWindowsButton(
    windowCount: Int,
    onClick: () -> Unit,
) {
    val windowDescription =
        pluralStringResource(
            R.plurals.kiyori_home_browser_windows,
            windowCount,
            windowCount,
        )
    val mist = kiyoriMistBackdropColors()
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val windowsSource = remember { MutableInteractionSource() }
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
    val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
    if (useLiquidGlass) {
        Box(
            modifier =
                Modifier
                    .size(42.dp)
                    .kiyoriPressScale(windowsSource)
                    .kiyoriFloatingLiquidGlass(
                        shape = CircleShape,
                        containerColor = if (isDark) mist.cardFallbackFill else Color.White,
                        glassConfig = glassConfig,
                        shadowElevation = 6.dp,
                        borderWidth = 0.75.dp,
                    )
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = windowsSource,
                        indication = androidx.compose.material3.ripple(bounded = true),
                        role = Role.Button,
                        onClick = onClick,
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = windowDescription
                    },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) {
                WebSessionBrowserWindowCountIcon(
                    count = windowCount,
                )
            }
        }
    } else {
        Surface(
            onClick = onClick,
            interactionSource = windowsSource,
            modifier =
                Modifier
                    .size(42.dp)
                    .kiyoriPressScale(windowsSource)
                    .semantics(mergeDescendants = true) {
                        contentDescription = windowDescription
                    },
            shape = CircleShape,
            color = if (isDark) mist.cardFallbackFill.copy(alpha = 0.92f) else Color(0xF5FFFFFF),
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                WebSessionBrowserWindowCountIcon(
                    count = windowCount,
                )
            }
        }
    }
}
