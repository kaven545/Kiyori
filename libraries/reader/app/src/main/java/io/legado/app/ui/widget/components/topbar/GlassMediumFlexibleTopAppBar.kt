package io.legado.app.ui.widget.components.topbar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.theme.LocalHazeState
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.theme.responsiveHazeEffect
import io.legado.app.ui.widget.components.GlassDefaults
import io.legado.app.ui.widget.components.text.AdaptiveAnimatedText
import io.legado.app.ui.widget.components.text.AnimatedTextLine
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun GlassMediumFlexibleTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    useCharMode: Boolean = false,
    subtitle: String? = null,
    scrollBehavior: GlassTopAppBarScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable (ColumnScope.() -> Unit)? = null
) {

    val hazeState = LocalHazeState.current
    val themeSettings = LocalAppUiConfiguration.current.theme
    val composeEngine = LegadoTheme.composeEngine
    val isMiuix = ThemeResolver.isMiuixEngine(composeEngine)
    val mistTokens = rememberReaderMistTokens()

    val scrollFraction = if (scrollBehavior != null) {
        maxOf(scrollBehavior.collapsedFraction, scrollBehavior.overlappedFraction).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedColor = when {
        mistTokens != null -> {
            // 嵌入晨雾模式：静止时透出连续晨雾画布，内容滚动重叠后平滑过渡到半透磨砂顶栏。
            lerp(Color.Transparent, mistTokens.chromeFill, scrollFraction)
        }
        !isMiuix -> {
            val containerColor = GlassDefaults.secondaryColorOr { GlassTopAppBarDefaults.containerColor() }
            val scrolledColor = GlassDefaults.secondaryColorOr { GlassTopAppBarDefaults.scrolledContainerColor() }
            lerp(containerColor, scrolledColor, scrollBehavior?.collapsedFraction ?: 0f)
        }
        else -> GlassDefaults.secondaryColorOr { GlassTopAppBarDefaults.getMiuixAppBarColor() }
    }

    val finalModifier = when {
        mistTokens != null -> {
            val clampedVeil = scrollFraction.coerceIn(0f, 1f)
            if (clampedVeil > 0.001f) {
                modifier.background(
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to mistTokens.backdropTop.copy(alpha = clampedVeil * 0.96f),
                        0.78f to mistTokens.backdropTop.copy(alpha = clampedVeil * 0.86f),
                        1f to Color.Transparent,
                    ),
                )
            } else {
                modifier
            }
        }
        hazeState != null -> {
            modifier
                .background(color = animatedColor)
                .responsiveHazeEffect(state = hazeState)
        }
        else -> modifier.background(color = animatedColor)
    }

    val contentColor = LegadoTheme.colorScheme.onSurface
    val transparentColors = TopAppBarDefaults.topAppBarColors(
        containerColor = Color.Transparent,
        scrolledContainerColor = Color.Transparent,
        titleContentColor = contentColor,
        navigationIconContentColor = contentColor,
        actionIconContentColor = contentColor,
    )
    val subtitleText = subtitle?.takeIf { it.isNotBlank() }
    // 固定表示不随内容滚动折叠，不能把系统大字体也锁进60dp；副标题同样计入所需行高。
    val titleStyle = if (mistTokens != null) {
        LegadoTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
    } else {
        LegadoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
    }
    val subtitleStyle = LegadoTheme.typography.labelSmall
    val pinnedBarHeight = with(LocalDensity.current) {
        val titleHeight = (if (titleStyle.lineHeight.isSpecified) titleStyle.lineHeight else titleStyle.fontSize).toDp()
        val subtitleHeight = if (subtitleText == null) 0.dp else
            (if (subtitleStyle.lineHeight.isSpecified) subtitleStyle.lineHeight else subtitleStyle.fontSize).toDp()
        val minHeight = if (mistTokens != null) ReaderMistDimensions.topBarMinHeight else 60.dp
        val verticalPadding = if (mistTokens != null) 20.dp else 24.dp
        (titleHeight + subtitleHeight + verticalPadding).coerceAtLeast(minHeight)
    }

    Column(
        modifier = finalModifier
    ) {
        when {
            isMiuix && mistTokens == null -> {
                // Match M3's visible system bars and cutout insets, including parent consumption.
                MiuixTopAppBar(
                    modifier = Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets),
                    title = title,
                    subtitle = subtitleText.orEmpty(),
                    navigationIcon = navigationIcon,
                    actions = {
                        TopBarActionsRow(
                            modifier = Modifier.padding(end = miuixTopBarActionsEndPadding())
                        ) { actions() }
                    },
                    color = Color.Transparent,
                    defaultWindowInsetsPadding = false,
                    navigationIconPadding = miuixTopBarSlotPadding(),
                    actionIconPadding = miuixTopBarSlotPadding(),
                    scrollBehavior = (scrollBehavior as? MiuixGlassScrollBehavior)?.miuixBehavior
                )
            }

            else -> {
                if (mistTokens == null && themeSettings.useFlexibleTopAppBar) {
                    MediumFlexibleTopAppBar(
                        modifier = Modifier,
                        title = {
                            AdaptiveAnimatedText(
                                text = title,
                                modifier = Modifier.semantics { heading() },
                                useCharMode = useCharMode,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        subtitle = subtitleText?.let { text ->
                            {
                                AnimatedTextLine(text = text)
                            }
                        },
                        navigationIcon = navigationIcon,
                        actions = {
                            Box(modifier = Modifier.padding(end = 12.dp)) {
                                TopBarActionsRow { actions() }
                            }
                        },
                        scrollBehavior = (scrollBehavior as? M3GlassScrollBehavior)?.m3Behavior,
                        colors = transparentColors
                    )
                } else {
                    TopAppBar(
                        modifier = Modifier,
                        expandedHeight = pinnedBarHeight,
                        title = {
                            Column {
                                AdaptiveAnimatedText(
                                    text = title,
                                    modifier = Modifier.semantics { heading() },
                                    useCharMode = useCharMode,
                                    style = titleStyle,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                subtitleText?.let { text ->
                                    AnimatedTextLine(
                                        text = text,
                                        style = LegadoTheme.typography.labelSmall,
                                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        navigationIcon = navigationIcon,
                        actions = {
                            Box(modifier = Modifier.padding(end = if (mistTokens != null) 4.dp else 12.dp)) {
                                TopBarActionsRow { actions() }
                            }
                        },
                        scrollBehavior = (scrollBehavior as? M3GlassScrollBehavior)?.m3Behavior,
                        colors = transparentColors
                    )
                }
            }
        }

        bottomContent?.invoke(this)
        if (mistTokens != null) {
            val hairlineColor = lerp(
                Color.Transparent,
                mistTokens.chromeHairline,
                scrollFraction,
            )
            HorizontalDivider(
                thickness = ReaderMistDimensions.outlineWidth,
                color = hairlineColor,
            )
        }
    }
}

object GlassTopAppBarDefaults {

    @Composable
    fun getMiuixAppBarColor(): Color {
        val baseColor = GlassDefaults.secondaryColorOr { MiuixTheme.colorScheme.surface }
        return GlassDefaults.glassColor(
            noBlurColor = baseColor,
            blurAlpha = GlassDefaults.TransparentAlpha
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun defaultScrollBehavior(): GlassTopAppBarScrollBehavior {
        if (rememberReaderMistTokens() != null) {
            val m3Behavior = TopAppBarDefaults.pinnedScrollBehavior()
            return remember(m3Behavior) { M3GlassScrollBehavior(m3Behavior) }
        }
        val configuration = LocalAppUiConfiguration.current
        val composeEngine = configuration.appShell.composeEngine

        return if (ThemeResolver.isMiuixEngine(composeEngine)) {
            val miuixBehavior = MiuixScrollBehavior()
            remember(miuixBehavior) { MiuixGlassScrollBehavior(miuixBehavior) }
        } else if (configuration.theme.useFlexibleTopAppBar) {
            val m3Behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            remember(m3Behavior) { M3GlassScrollBehavior(m3Behavior) }
        } else {
            val m3Behavior = TopAppBarDefaults.pinnedScrollBehavior()
            remember(m3Behavior) { M3GlassScrollBehavior(m3Behavior) }
        }
    }

    @Composable
    fun glassColors(): TopAppBarColors {
        val mistTokens = rememberReaderMistTokens()
        if (mistTokens != null) {
            return TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = mistTokens.chromeFill,
                titleContentColor = LegadoTheme.colorScheme.onSurface,
                navigationIconContentColor = LegadoTheme.colorScheme.onSurface,
                actionIconContentColor = LegadoTheme.colorScheme.onSurface,
            )
        }

        val containerBaseColor = GlassDefaults.secondaryColorOr {
            LegadoTheme.colorScheme.surface
        }
        val containerColor = GlassDefaults.glassColor(
            noBlurColor = containerBaseColor,
            blurAlpha = GlassDefaults.TransparentAlpha
        )

        val scrolledBaseColor = GlassDefaults.secondaryColorOr {
            LegadoTheme.colorScheme.surface
        }
        val scrolledContainerColor = if (LocalAppUiConfiguration.current.theme.enableBlur) {
            scrolledBaseColor.copy(alpha = GlassDefaults.TransparentAlpha)
        } else {
            scrolledBaseColor
        }

        return TopAppBarDefaults.topAppBarColors(
            containerColor = applyTopBarOpacity(containerColor),
            scrolledContainerColor = applyTopBarOpacity(scrolledContainerColor)
        )
    }

    @Composable
    fun containerColor(): Color {
        val mistTokens = rememberReaderMistTokens()
        if (mistTokens != null) return mistTokens.chromeFill
        val baseColor = GlassDefaults.secondaryColorOr { LegadoTheme.colorScheme.surface }
        val glassColor = GlassDefaults.glassColor(
            noBlurColor = baseColor,
            blurAlpha = GlassDefaults.TransparentAlpha
        )
        return applyTopBarOpacity(glassColor)
    }

    @Composable
    fun scrolledContainerColor(): Color {
        val mistTokens = rememberReaderMistTokens()
        if (mistTokens != null) return mistTokens.chromeFill
        val baseColor = GlassDefaults.secondaryColorOr {
            LegadoTheme.colorScheme.surface
        }
        val glassColor = GlassDefaults.glassColor(
            noBlurColor = baseColor,
            blurAlpha = GlassDefaults.TransparentAlpha
        )
        return applyTopBarOpacity(glassColor)
    }

    @Composable
    fun controlContainerColor(): Color {
        val mistTokens = rememberReaderMistTokens()
        if (mistTokens != null) return mistTokens.sunkenFill
        val baseColor = GlassDefaults.glassColor(
            noBlurColor = LegadoTheme.colorScheme.surfaceContainerHighest,
            blurAlpha = GlassDefaults.DefaultBlurAlpha
        )
        return applyTopBarOpacity(baseColor)
    }

    @Composable
    private fun applyTopBarOpacity(color: Color): Color {
        val opacity = (LocalAppUiConfiguration.current.theme.topBarOpacity.coerceIn(0, 100)) / 100f
        return color.copy(alpha = (color.alpha * opacity).coerceIn(0f, 1f))
    }
}
