package io.legado.app.ui.book.read

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowBack as OutlinedArrowBack
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import io.legado.app.R
import io.legado.app.constant.ReadMenuBlurMode
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.domain.model.settings.ReadAloudTimerMode
import io.legado.app.ui.book.read.sheet.AutoReadContent
import io.legado.app.ui.book.read.sheet.ReadAloudContent
import io.legado.app.ui.book.read.sheet.ReadStyleContent
import io.legado.app.ui.book.read.sheet.ThemeListContent
import io.legado.app.ui.book.read.sheet.TypographyPage
import io.legado.app.ui.book.read.sheet.TypographySection
import io.legado.app.ui.book.readaloud.ReadAloudTimerConfig
import io.legado.app.ui.book.readaloud.ReadAloudTimerSheet
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.button.series.SmallTonalButton
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.reader.ReaderMenuAnimatedBottom
import io.legado.app.ui.widget.components.reader.ReaderMenuAnimatedTop
import io.legado.app.ui.widget.components.reader.ReaderMenuDismissLayer
import io.legado.app.ui.widget.components.settingItem.LocalSliderDragState
import io.legado.app.ui.widget.components.settingItem.SliderDragState
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.coroutines.flow.StateFlow


/** 固定实色阅读工具栏；子路由复用与浏览器一致的抽屉，正文状态仍归阅读 owner。 */
@Composable
fun ReadBookMenuBar(
    state: ReadBookUiState,
    preferences: ReadPreferences,
    eyeProtectionActive: Boolean,
    onIntent: (ReadBookIntent) -> Unit,
    onBrightnessPreview: (Int) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    seekState: StateFlow<ReadSeekUiState>,
    onOpenTextSelectMenuConfig: () -> Unit = {
        onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.TextSelectMenuConfig))
    },
    onPickBookmarkBadgeImage: () -> Unit = {},
    onResetBookmarkBadge: () -> Unit = {
        onIntent(ReadBookIntent.ClearBookmarkBadgeImage)
    },
) {
    val chromeState = state.copy(menuConfig = state.menuConfig.fixedReaderChrome())
    val route = state.menuState.currentRoute
    var lastDrawerRoute by remember { mutableStateOf(route) }
    if (route != ReadBookMenuRoute.Main) androidx.compose.runtime.SideEffect { lastDrawerRoute = route }
    val context = LocalContext.current
    val colors = ReadMenuColors(LegadoTheme.colorScheme.surface, LegadoTheme.colorScheme.onSurface)
    val searchVisible = state.isShowingSearchResult && state.searchMenuVisible && !state.menuVisible
    val mainVisible = state.menuVisible && route == ReadBookMenuRoute.Main && state.activeSheet == null
    val sliderDragState = remember { SliderDragState() }
    var timerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(route, state.menuVisible) {
        timerOpen = false
        sliderDragState.stopDragging()
    }
    CompositionLocalProvider(LocalSliderDragState provides sliderDragState) {
        Box(Modifier.fillMaxSize()) {
            ReaderMenuDismissLayer(visible = mainVisible || searchVisible, onDismiss = {
                onIntent(if (searchVisible) ReadBookIntent.HideSearchMenu else ReadBookIntent.HideMenu)
            })
            ReaderMenuAnimatedTop(visible = mainVisible) {
                Column(Modifier.testTag("reader-fixed-top").background(colors.background)) {
                    MenuTitleBar(chromeState, colors, onIntent, null, null,
                        preferences.titleBarMode, eyeProtectionActive)
                    if (state.menuConfig.showTitleBarIcons && state.menuConfig.titleBarIconPosition <= 1) {
                        FloatingIconRow(chromeState, eyeProtectionActive, colors,
                            if (state.menuConfig.titleBarIconPosition == 0) Alignment.Start else Alignment.End,
                            onIntent, null)
                    }
                    androidx.compose.material3.HorizontalDivider(
                        thickness = 0.5.dp,
                        color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                }
            }
            ReaderMenuAnimatedBottom(visible = mainVisible || searchVisible) {
                Surface(modifier = Modifier.testTag("reader-fixed-bottom"),
                    color = colors.background, contentColor = colors.content, tonalElevation = 0.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                        androidx.compose.material3.HorizontalDivider(
                            thickness = 0.5.dp,
                            color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        )
                        if (searchVisible) {
                            SearchBottomMenuContent(chromeState, colors, onIntent, bottomPadding = 8.dp)
                        } else {
                            if (state.menuConfig.showTitleBarIcons && state.menuConfig.titleBarIconPosition >= 2) {
                                FloatingIconRow(chromeState, eyeProtectionActive, colors,
                                    if (state.menuConfig.titleBarIconPosition == 2) Alignment.Start else Alignment.End,
                                    onIntent, null)
                            }
                            MenuBottomBar(chromeState, eyeProtectionActive, colors, onIntent, context,
                                bottomPadding = 4.dp, progressBarBehavior = preferences.progressBarBehavior,
                                onBrightnessPreview = onBrightnessPreview, seekState = seekState)
                        }
                    }
                }
            }
            // 垂直亮度保留原配置和回调，独立于固定主栏。
            if (mainVisible && state.menuConfig.showBrightnessView == "2") {
                Surface(Modifier.align(if (state.menuConfig.brightnessVwPos == "0") Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(8.dp), shape = RoundedCornerShape(24.dp), color = colors.background) {
                    BrightnessBar(brightness = state.menuConfig.readBrightness,
                        onBrightnessChange = { onIntent(ReadBookIntent.SetBrightness(it)) },
                        brightnessAuto = state.menuConfig.brightnessAuto,
                        onToggleAuto = { onIntent(ReadBookIntent.ToggleBrightnessAuto(!state.menuConfig.brightnessAuto)) },
                        onTogglePosition = { onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.BrightnessVwPos(
                            if (state.menuConfig.brightnessVwPos == "0") "1" else "0"))) },
                        vertical = true, colors = colors, menuConfig = chromeState.menuConfig,
                        backdrop = null, buttonGlassEnabled = false, glassThumbEnabled = false,
                        onBrightnessPreview = onBrightnessPreview)
                }
            }
        }
        AppModalBottomSheet(
            show = state.menuVisible && route != ReadBookMenuRoute.Main && state.activeSheet == null && !timerOpen,
            onDismissRequest = { onIntent(ReadBookIntent.CloseReadMenuRoutes) },
            showHeader = false,
            contentPaddingEnabled = false,
            sheetGesturesEnabled = !sliderDragState.isDragging,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                ReadBookMenuSurface(
                    route = if (route == ReadBookMenuRoute.Main) lastDrawerRoute else route,
                    state = chromeState, preferences = preferences, eyeProtectionActive = eyeProtectionActive,
                    onIntent = onIntent, maxHeight = maxHeight, onShowTimerSettings = { timerOpen = true },
                    onOpenTextSelectMenuConfig = onOpenTextSelectMenuConfig,
                    onPickBookmarkBadgeImage = onPickBookmarkBadgeImage,
                    onResetBookmarkBadge = onResetBookmarkBadge,
                )
            }
        }
        ReadAloudTimerSheet(show = timerOpen,
            config = ReadAloudTimerConfig(ReadAloudTimerMode.fromStorage(state.readAloudTimerMode),
                state.readAloudTtsTimer, state.readAloudTimerChapters, state.readAloudFinishCurrentChapterAfterTimer),
            onDismissRequest = { timerOpen = false },
            onSetMode = { onIntent(ReadBookIntent.SetReadAloudTimerMode(it.storageValue)) },
            onSetMinutes = { onIntent(ReadBookIntent.SetReadAloudTtsTimer(it)) },
            onSetChapters = { onIntent(ReadBookIntent.SetReadAloudTimerChapters(it)) },
            onSetFinishCurrentChapterAfterTimer = { onIntent(ReadBookIntent.SetFinishCurrentChapterAfterTimer(it)) })
    }
}

/** 仅投影呈现，不覆盖已存正文或菜单偏好；过时悬浮/玻璃配置不再控制嵌入工具栏。 */
internal fun ReadMenuConfig.fixedReaderChrome() = copy(
    readMenuFloatingBottomBar = false,
    readMenuBottomCornerRadius = 0,
    readMenuBlurAlpha = 100,
    readMenuTopBarBlurMode = ReadMenuBlurMode.None,
    readMenuBottomBarBlurMode = ReadMenuBlurMode.None,
    readMenuTopBarBlurStyle = io.legado.app.constant.ReadMenuBlurStyle.Solid,
    readMenuBottomBarBlurStyle = io.legado.app.constant.ReadMenuBlurStyle.Solid,
    readMenuTopBarTitleCapsule = false,
    readMenuTopBarLiquidGlassButtons = false,
    readMenuBottomBarLiquidGlassButtons = false,
)

@Composable
private fun ReadBookMenuSurface(
    route: ReadBookMenuRoute,
    state: ReadBookUiState,
    preferences: ReadPreferences,
    eyeProtectionActive: Boolean,
    onIntent: (ReadBookIntent) -> Unit,
    maxHeight: Dp,
    onShowTimerSettings: () -> Unit,
    onOpenTextSelectMenuConfig: () -> Unit,
    onPickBookmarkBadgeImage: () -> Unit,
    onResetBookmarkBadge: () -> Unit,
) {
    AnimatedContent(
        targetState = route,
        transitionSpec = {
            (slideInVertically { it / 4 } + fadeIn())
                .togetherWith(slideOutVertically { -it / 4 } + fadeOut())
                .using(SizeTransform(clip = true))
        },
        label = "ReadBookMenuRoute",
    ) { targetRoute ->
        when (targetRoute) {
            ReadBookMenuRoute.Main -> Unit
            ReadBookMenuRoute.ReadStyle -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.read_config),
                    maxHeight = maxHeight,
                    animateSize = false,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    ReadStyleContent(
                        onOpenInformationConfig = {
                            onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.InformationConfig))
                        },
                        onOpenPaddingConfig = {
                            onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.PaddingConfig))
                        },
                        onOpenMoreConfig = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.MoreConfig))
                        },
                        onOpenBgTextConfig = { index ->
                            onIntent(ReadBookIntent.OpenBgTextConfig(index))
                        },
                        onOpenTypographyConfig = {
                            onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.TypographyConfig))
                        },
                        onOpenFontSelect = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.FontSelect))
                        },
                        onToggleDayNight = {
                            onIntent(ReadBookIntent.ToggleDayNight)
                        },
                        readMenuCustomIcons = state.menuConfig.readMenuCustomIcons,
                        bottomBarButtons = state.menuConfig.bottomBarButtons,
                        preferences = preferences,
                        eyeProtectionEnabled = eyeProtectionActive,
                        onIntent = onIntent,
                        styleConfig = state.styleConfig,
                        sheetConfig = state.sheetConfig,
                        onOpenTextSelectMenuConfig = onOpenTextSelectMenuConfig,
                        onPickBookmarkBadgeImage = onPickBookmarkBadgeImage,
                        onResetBookmarkBadge = onResetBookmarkBadge,
                    )
                }
            }

            ReadBookMenuRoute.TypographyConfig -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.compose_type),
                    maxHeight = maxHeight,
                    scrollContent = false,
                    animateSize = false,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    TypographyPage(
                        config = state.sheetConfig,
                        onIntent = onIntent,
                        onOpenFontSelect = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.FontSelect))
                        },
                        onOpenTitleFontSelect = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.TitleFontSelect))
                        },
                        onOpenShadowSet = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.ShadowSet))
                        },
                        onOpenUnderlineConfig = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.UnderlineConfig))
                        },
                        onOpenHighlightRule = {
                            onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.HighlightRuleConfig))
                        },
                        sameTitleRemoved = state.sameTitleRemoved,
                        onOpenPaddingConfig = {
                            onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.PaddingConfig))
                        },
                    )
                }
            }

            ReadBookMenuRoute.InformationConfig -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.information),
                    maxHeight = maxHeight,
                    scrollContent = false,
                    animateSize = false,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    TypographyPage(
                        config = state.sheetConfig,
                        onIntent = onIntent,
                        onOpenFontSelect = {},
                        onOpenTitleFontSelect = {},
                        onOpenShadowSet = {},
                        onOpenUnderlineConfig = {},
                        onOpenHighlightRule = {},
                        section = TypographySection.Information,
                        onOpenPaddingConfig = {
                            onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.PaddingConfig))
                        },
                    )
                }
            }

            ReadBookMenuRoute.PaddingConfig -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.padding),
                    maxHeight = maxHeight,
                    scrollContent = false,
                    animateSize = false,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    TypographyPage(
                        config = state.sheetConfig,
                        onIntent = onIntent,
                        onOpenFontSelect = {},
                        onOpenTitleFontSelect = {},
                        onOpenShadowSet = {},
                        onOpenUnderlineConfig = {},
                        onOpenHighlightRule = {},
                        section = TypographySection.Padding,
                    )
                }
            }

            ReadBookMenuRoute.ThemeList -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.theme_list_title),
                    maxHeight = maxHeight,
                    scrollContent = false,
                    animateSize = false,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    ThemeListContent(
                        onIntent = onIntent,
                        onToggleDayNight = { onIntent(ReadBookIntent.ToggleDayNight) },
                        onOpenBgTextConfig = { index ->
                            onIntent(
                                ReadBookIntent.UpdateConfig(ConfigUpdate.StyleSelect(index))
                            )
                            onIntent(ReadBookIntent.OpenBgTextConfig(index))
                        },
                        modifier = Modifier.padding(horizontal = 16.dp),
                        styleConfig = state.styleConfig,
                    )
                }
            }

            ReadBookMenuRoute.ReadAloud -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.aloud_config),
                    maxHeight = maxHeight,
                    scrollContent = true,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    ReadAloudContent(
                        state = state,
                        onIntent = onIntent,
                        onDismissRequest = { onIntent(ReadBookIntent.HideMenu) },
                        onOpenChapterList = {
                            onIntent(ReadBookIntent.HideMenu)
                            onIntent(ReadBookIntent.OpenChapterList)
                        },
                        onGoToBackground = {
                            onIntent(ReadBookIntent.CloseReadBook(keepReadAloud = true))
                        },
                        onOpenMainMenu = {
                            onIntent(ReadBookIntent.ReadMenuBack)
                        },
                        onShowReadAloudConfig = {
                            onIntent(ReadBookIntent.ShowReadAloudConfig)
                        },
                        onShowTimerSettings = onShowTimerSettings,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            ReadBookMenuRoute.AutoRead -> {
                ReadBookMenuRoutePage(
                    title = stringResource(R.string.auto_page_speed),
                    maxHeight = maxHeight,
                    scrollContent = true,
                    onBack = { onIntent(ReadBookIntent.ReadMenuBack) },
                ) {
                    AutoReadContent(
                        onDismissRequest = { onIntent(ReadBookIntent.HideMenu) },
                        onIntent = onIntent,
                        onOpenChapterList = {
                            onIntent(ReadBookIntent.HideMenu)
                            onIntent(ReadBookIntent.OpenChapterList)
                        },
                        onStopAutoPage = { onIntent(ReadBookIntent.StopAutoPage) },
                        onShowPageAnimConfig = {
                            onIntent(ReadBookIntent.ShowPageAnimConfig)
                        },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

        }
    }
}

@Composable
private fun ReadBookMenuRoutePage(
    title: String,
    maxHeight: Dp,
    scrollContent: Boolean = false,
    bottomPadding: Dp = 0.dp,
    animateSize: Boolean = true,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .let { if (animateSize) it.animateContentSize() else it }
            .padding(top = 0.dp, bottom = 8.dp + bottomPadding),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .padding(start = 6.dp, end = 16.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                androidx.compose.material3.Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OutlinedArrowBack,
                    contentDescription = stringResource(R.string.legado_md3_back),
                    tint = LegadoTheme.colorScheme.onSurface,
                )
            }
            AppText(
                text = title,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 2.dp),
                style = LegadoTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(40.dp))
        }
        androidx.compose.material3.HorizontalDivider(
            color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            modifier = Modifier.padding(bottom = 4.dp),
        )

        if (scrollContent) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                content()
            }
        } else {
            Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                content()
            }
        }
    }
}
