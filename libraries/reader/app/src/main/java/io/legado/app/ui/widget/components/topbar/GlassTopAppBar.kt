package io.legado.app.ui.widget.components.topbar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalHazeState
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.theme.responsiveHazeEffect
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlassTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val hazeState = LocalHazeState.current
    val composeEngine = LegadoTheme.composeEngine
    val isMiuix = ThemeResolver.isMiuixEngine(composeEngine)
    val mistTokens = rememberReaderMistTokens()

    val containerColor = when {
        mistTokens != null -> mistTokens.chromeFill
        !isMiuix -> GlassTopAppBarDefaults.containerColor()
        else -> GlassTopAppBarDefaults.getMiuixAppBarColor()
    }

    val finalModifier = if (hazeState != null) {
        modifier
            .background(color = containerColor)
            .responsiveHazeEffect(state = hazeState)
    } else {
        modifier.background(color = containerColor)
    }

    Column(modifier = finalModifier) {
        if (isMiuix) {
            // Match M3's visible system bars and cutout insets, including parent consumption.
            MiuixTopAppBar(
                modifier = Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets),
                title = title,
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
            )
        } else {
            val contentColor = LegadoTheme.colorScheme.onSurface
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = LegadoTheme.typography.titleLarge,
                        color = contentColor,
                    )
                },
                navigationIcon = navigationIcon,
                actions = {
                    Box(modifier = Modifier.padding(end = 12.dp)) {
                        TopBarActionsRow { actions() }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    titleContentColor = contentColor,
                    navigationIconContentColor = contentColor,
                    actionIconContentColor = contentColor,
                )
            )
        }
        if (mistTokens != null) {
            HorizontalDivider(
                thickness = ReaderMistDimensions.outlineWidth,
                color = mistTokens.chromeHairline,
            )
        }
    }
}
