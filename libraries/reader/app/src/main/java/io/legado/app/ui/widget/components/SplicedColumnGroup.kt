package io.legado.app.ui.widget.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.readerGlassCardEdge
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.theme.rememberScaledMistCornerRadius
import io.legado.app.ui.widget.components.divider.SettingItemDivider
import io.legado.app.ui.widget.components.title.AdaptiveTitle
import top.yukonga.miuix.kmp.basic.Card as MiuixCard

val LocalSplicedColumnGroupState = compositionLocalOf { SplicedColumnGroupState(
    enableItemDivider = false,
    currentIndex = { 0 },
    incrementIndex = { }
) }

data class SplicedColumnGroupState(
    val enableItemDivider: Boolean,
    val currentIndex: () -> Int,
    val incrementIndex: () -> Unit,
    val insideGroup: Boolean = false,
)

@Composable
fun SplicedColumnGroup(
    modifier: Modifier = Modifier,
    title: String = "",
    items: @Composable ColumnScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val embeddedKiyori = mistTokens != null
    val composeEngine = LegadoTheme.composeEngine
    val themeSettings = LocalAppUiConfiguration.current.theme
    val enableItemDivider = embeddedKiyori || themeSettings.enableItemDivider
    val cornerRadius = when {
        embeddedKiyori -> rememberScaledMistCornerRadius(ReaderMistDimensions.groupCardRadius)
        themeSettings.disableSplicedColumnGroupCornerRadius -> 0.dp
        themeSettings.overrideBaseCardCornerRadius -> themeSettings.baseCardCornerRadius.dp
        else -> 16.dp
    }
    val border = if (!embeddedKiyori && themeSettings.overrideBaseCardBorder) {
        val configuredColor = if (LegadoTheme.isDark) {
            themeSettings.baseCardBorderColorNight
        } else {
            themeSettings.baseCardBorderColor
        }
        BorderStroke(
            themeSettings.baseCardBorderWidth.dp,
            configuredColor.takeIf { it != 0 }?.let(::Color)
                ?: LegadoTheme.colorScheme.outlineVariant
        )
    } else {
        null
    }
    // 组内序号只在同一轮组合里被读写，所以用普通持有者：换成 mutableStateOf 会让每轮组合都
    // 重新失效别的作用域，画面不变却持续重组。
    val currentIndex = remember { IntArray(1) }

    val groupState = remember(enableItemDivider) {
        SplicedColumnGroupState(
            enableItemDivider = enableItemDivider,
            currentIndex = { currentIndex[0] },
            incrementIndex = { currentIndex[0]++ },
            insideGroup = true,
        )
    }

    Column(modifier = modifier.padding(top = 8.dp, bottom = 8.dp)) {
        if (title.isNotEmpty()) {
            Text(
                text = title,
                color = if (embeddedKiyori) LegadoTheme.colorScheme.onSurfaceVariant else LegadoTheme.colorScheme.primary,
                style = if (embeddedKiyori) LegadoTheme.typography.labelLarge else LegadoTheme.typography.titleSmall,
                fontWeight = if (embeddedKiyori) FontWeight.Medium else FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() },
            )
        }

        CompositionLocalProvider(LocalSplicedColumnGroupState provides groupState) {
            if (ThemeResolver.isMiuixEngine(composeEngine)) {
                MiuixCard(
                    modifier = Modifier.then(
                        border?.let { Modifier.border(it, RoundedCornerShape(cornerRadius)) }
                            ?: Modifier
                    ),
                    cornerRadius = cornerRadius,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .clip(RoundedCornerShape(cornerRadius))
                    ) {
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .appContainerBackground(AppContainerBackgroundType.Large)
                        )
                        Column(modifier = Modifier.fillMaxWidth()) {
                            currentIndex[0] = 0
                            items()
                        }
                    }
                }
            } else {
                val shape = RoundedCornerShape(cornerRadius)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .clip(shape)
                        .background(mistTokens?.cardFill ?: LegadoTheme.colorScheme.surfaceContainerLow)
                        .then(
                            when {
                                mistTokens != null -> Modifier.readerGlassCardEdge(cornerRadius, mistTokens)
                                border != null -> Modifier.border(border, shape)
                                else -> Modifier
                            }
                        )
                ) {
                    if (!embeddedKiyori) {
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .appContainerBackground(AppContainerBackgroundType.Large)
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        currentIndex[0] = 0
                        items()
                    }
                }
            }
        }
    }
}

@Composable
fun SplicedColumnDivider() {
    val groupState = LocalSplicedColumnGroupState.current
    if (groupState.enableItemDivider && groupState.currentIndex() > 0) {
        SettingItemDivider()
    }
    groupState.incrementIndex()
}

@Composable
fun SettingItemWithDivider(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val groupState = LocalSplicedColumnGroupState.current
    if (groupState.enableItemDivider && groupState.currentIndex() > 0) {
        SettingItemDivider()
    }
    Column(modifier = modifier.fillMaxWidth()) {
        groupState.incrementIndex()
        content()
    }
}
