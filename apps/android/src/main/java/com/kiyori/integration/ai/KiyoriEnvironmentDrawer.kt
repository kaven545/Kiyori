package com.kiyori.integration.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox
import com.kiyori.design.theme.KiyoriLiquidGlassConfig
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ai.assistance.operit.terminal.ui.EnvironmentDrawerHost
import com.ai.assistance.operit.terminal.ui.LocalEnvironmentDrawerHost
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer

@Composable
internal fun ProvideTerminalDrawers(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalEnvironmentDrawerHost provides KiyoriEnvironmentDrawer, content = content)
}

private object KiyoriEnvironmentDrawer : EnvironmentDrawerHost {
    @Composable
    override fun TerminalCanvas(content: @Composable () -> Unit) {
        com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride(darkIcons = false)
        Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        ) { content() }
    }

    @Composable
    override fun Page(content: @Composable () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        val mist = kiyoriMistBackdropColors()
        KiyoriLiquidGlassBackdropBox(
            modifier = Modifier.fillMaxSize(),
            content = {
                Box(
                    Modifier.fillMaxSize().background(scheme.background)
                        .kiyoriMistBackdrop(mist, appearance = LocalKiyoriResolvedAppearance.current),
                )
            },
            overlay = {
                MaterialTheme(
                    colorScheme = scheme.copy(
                        surfaceContainerLow = mist.cardFill,
                        surfaceContainer = mist.sunkenFill,
                        surfaceContainerHigh = mist.sheetFallbackFill,
                        outlineVariant = mist.cardHairline,
                    ),
                    content = content,
                )
            },
        )
    }

    @Composable
    override fun Header(title: String, subtitle: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
        com.kiyori.ui.components.KiyoriCompactTopBar(
            title = title, subtitle = subtitle, onBack = onBack, actions = actions,
        )
    }

    @Composable
    override fun ActionBar(content: @Composable () -> Unit) {
        val mist = kiyoriMistBackdropColors()
        val appearance = LocalKiyoriResolvedAppearance.current?.config
        val glass = appearance?.liquidGlass ?: KiyoriLiquidGlassConfig()
        val shape = RoundedCornerShape(28.dp)
        Box(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
                .then(
                    if (glass.enabled && appearance?.reduceTransparency != true) {
                        Modifier.kiyoriFloatingLiquidGlass(shape, mist.cardFallbackFill, glass)
                    } else Modifier.background(mist.sheetFallbackFill, shape),
                ),
        ) { content() }
    }

    @Composable
    override fun Show(
        title: String,
        onDismiss: () -> Unit,
        scrollable: Boolean,
        footer: (@Composable (finish: (() -> Unit) -> Unit) -> Unit)?,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        // Commit a single decision. A second tap during exit must not turn Back into Confirm.
        var closing by remember { mutableStateOf(false) }
        var action by remember { mutableStateOf<(() -> Unit)?>(null) }
        KiyoriModalBottomDrawer(
            onDismissRequest = { (action ?: onDismiss).invoke() },
            confirmDismiss = { closing = true; true },
            gesturesEnabled = !closing,
        ) { dismiss ->
            KiyoriDrawerScaffold(
                title = title,
                onClose = dismiss,
                scrollableContent = scrollable,
                footer = if (footer == null) null else {
                    {
                        footer { next ->
                            if (!closing) {
                                action = next
                                dismiss()
                            }
                        }
                    }
                },
                content = content,
            )
        }
    }
}
