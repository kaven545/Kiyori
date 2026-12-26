package io.legado.app.ui.widget.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.legado.app.domain.model.settings.hasBackgroundImage
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.theme.LocalHazeState
import io.legado.app.ui.theme.LocalTopBarBackdrop
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.readerMistBackdrop
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.theme.responsiveHazeSource
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.FabPosition as MiuixFabPosition
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable (HazeState) -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    contentColor: Color = LegadoTheme.colorScheme.onBackground,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    alwaysDrawBehindBars: Boolean = false,
    /**
     * 内容不作为模糊 / 液态玻璃的采样源。
     *
     * haze 的 `hazeSource` 与液态玻璃的 `layerBackdrop` 都会把整棵内容录进 GraphicsLayer；
     * 内容里若有 AndroidView（WebView 等 interop view），Compose 会把它一并画进那张离屏
     * RenderNode（`AndroidViewHolder.draw` → `AndroidComposeView.drawAndroidView`）。
     * Chromium 在「把网页画进别人的图层」这条路径上不稳定，部分设备会表现为网页闪烁，
     * 因此 WebView 类页面必须把两个采样源一起关掉。
     */
    disableContentSampling: Boolean = false,
    grouped: Boolean = false,
    content: @Composable (PaddingValues) -> Unit
) {
    val isDark = LegadoTheme.isDark
    val configuration = LocalAppUiConfiguration.current
    val themeSettings = configuration.theme
    val hasImageBg = themeSettings.hasBackgroundImage(isDark)
    val mistTokens = rememberReaderMistTokens(isDark)
    val useMistBackdrop = mistTokens != null && !hasImageBg
    val hazeState = remember { HazeState() }
    val hostAppearance = io.legado.app.embedded.ReaderDesignOwner.appearance
    val hostLiquidGlass = io.legado.app.embedded.LocalReaderDesign.current != null &&
        (hostAppearance?.let { it.liquidGlassEnabled && !it.reduceTransparency } ?: true) &&
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
    val liquidGlassEnabled = configuration.theme.topBarButtonStyle == "liquid" || hostLiquidGlass
    val composeEngine = LegadoTheme.composeEngine
    val contentDrawsBehindBars =
        alwaysDrawBehindBars || themeSettings.enableBlur || themeSettings.enableProgressiveBlur

    val containerColor = if (hasImageBg || useMistBackdrop) {
        Color.Transparent
    } else {
        if (grouped && !isDark) LegadoTheme.colorScheme.surfaceContainer else LegadoTheme.colorScheme.background
    }

    val miuixContainerColor = if (hasImageBg || useMistBackdrop) {
        Color.Transparent
    } else {
        MiuixTheme.colorScheme.surface
    }
    // 仅在启用液态玻璃顶栏按钮时分配离屏 Backdrop 图层状态，避免常规页面每次进入白分配 3 个 GraphicsLayer 持有者。
    val topBarBackgroundBackdrop = if (liquidGlassEnabled) {
        val topBarBackdropBaseColor = LegadoTheme.colorScheme.background
        rememberLayerBackdrop {
            drawRect(topBarBackdropBaseColor)
            drawContent()
        }
    } else {
        null
    }
    val topBarContentBackdrop = if (liquidGlassEnabled) {
        rememberLayerBackdrop { drawContent() }
    } else {
        null
    }
    val topBarBackdrop = if (topBarBackgroundBackdrop != null && topBarContentBackdrop != null) {
        rememberCombinedBackdrop(
            topBarBackgroundBackdrop,
            topBarContentBackdrop
        )
    } else {
        null
    }

    CompositionLocalProvider(
        LocalHazeState provides if (themeSettings.enableBlur) hazeState else null,
        LocalTopBarBackdrop provides topBarBackdrop,
    ) {
        val backgroundLayerModifier = Modifier
            .fillMaxSize()
            .then(
                if (mistTokens != null && !hasImageBg) {
                    Modifier.readerMistBackdrop(mistTokens)
                } else {
                    Modifier
                }
            )
            .then(
                if (topBarBackgroundBackdrop != null) {
                    Modifier.layerBackdrop(topBarBackgroundBackdrop)
                } else {
                    Modifier
                }
            )
        when {
            ThemeResolver.isMiuixEngine(composeEngine) -> {
                val miuixFabPosition = when (floatingActionButtonPosition) {
                    FabPosition.End -> MiuixFabPosition.End
                    FabPosition.Center -> MiuixFabPosition.Center
                    else -> MiuixFabPosition.End
                }
                Box(modifier = modifier.fillMaxSize()) {
                    Box(modifier = backgroundLayerModifier) {
                        BackgroundImageContent(isDark = isDark, hazeState = hazeState)
                    }
                    MiuixScaffold(
                        modifier = Modifier.fillMaxSize(),
                        topBar = {
                            topBar(hazeState)
                        },
                        bottomBar = bottomBar,
                        snackbarHost = snackbarHost,
                        floatingActionButton = floatingActionButton,
                        floatingActionButtonPosition = miuixFabPosition,
                        containerColor = miuixContainerColor,
                        contentWindowInsets = contentWindowInsets
                    ) { paddingValues ->
                        // Insets belong to this scaffold's actual bars, not a global navigation preference.
                        val scaffoldPadding = paddingValues
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (topBarContentBackdrop != null && !disableContentSampling) {
                                        Modifier.layerBackdrop(topBarContentBackdrop)
                                    } else {
                                        Modifier
                                    }
                                )
                                .then(
                                    if (!disableContentSampling) Modifier.responsiveHazeSource(
                                        hazeState
                                    )
                                    else Modifier
                                )
                                .then(
                                    if (contentDrawsBehindBars) Modifier
                                    else Modifier
                                        .padding(scaffoldPadding)
                                        .consumeWindowInsets(scaffoldPadding)
                                )
                        ) {
                            content(
                                if (contentDrawsBehindBars) scaffoldPadding
                                else PaddingValues(0.dp)
                            )
                        }
                    }
                }
            }

            else -> {
                Box(modifier = modifier.fillMaxSize()) {
                    Box(modifier = backgroundLayerModifier) {
                        BackgroundImageContent(isDark = isDark, hazeState = hazeState)
                    }
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        topBar = {
                            topBar(hazeState)
                        },
                        bottomBar = bottomBar,
                        snackbarHost = snackbarHost,
                        floatingActionButton = floatingActionButton,
                        floatingActionButtonPosition = floatingActionButtonPosition,
                        containerColor = containerColor,
                        contentColor = contentColor,
                        contentWindowInsets = contentWindowInsets
                    ) { paddingValues ->
                        val scaffoldPadding = paddingValues
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (topBarContentBackdrop != null && !disableContentSampling) {
                                        Modifier.layerBackdrop(topBarContentBackdrop)
                                    } else {
                                        Modifier
                                    }
                                )
                                .then(
                                    if (!disableContentSampling) Modifier.responsiveHazeSource(
                                        hazeState
                                    )
                                    else Modifier
                                )
                                .then(
                                    if (contentDrawsBehindBars) Modifier
                                    else Modifier
                                        .padding(scaffoldPadding)
                                        .consumeWindowInsets(scaffoldPadding)
                                )
                        ) {
                            content(
                                if (contentDrawsBehindBars) scaffoldPadding
                                else PaddingValues(0.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun BackgroundImageContent(
    isDark: Boolean,
    hazeState: HazeState
) {
    val themeSettings = LocalAppUiConfiguration.current.theme
    val hasImageBg = themeSettings.hasBackgroundImage(isDark)
    val bgImagePath = if (isDark) {
        themeSettings.backgroundImageDark
    } else {
        themeSettings.backgroundImageLight
    }
    val blur = if (isDark) {
        themeSettings.backgroundImageDarkBlurring
    } else {
        themeSettings.backgroundImageBlurring
    }

    if (hasImageBg && !bgImagePath.isNullOrBlank()) {
        if (themeSettings.enableBlur) {
            AsyncImage(
                model = bgImagePath,
                contentDescription = null,
                imageLoader = org.koin.compose.koinInject(),
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(hazeState),
                contentScale = ContentScale.Crop
            )
        } else {
            AsyncImage(
                model = bgImagePath,
                contentDescription = null,
                imageLoader = org.koin.compose.koinInject(),
                modifier = Modifier
                    .fillMaxSize()
                    .blur(blur.dp),
                contentScale = ContentScale.Crop
            )
        }
    }
}
