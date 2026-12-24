package com.kiyori.feature.settings.screens.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors

internal enum class ThemeSettingsTab(
    val titleRes: Int,
    val icon: ImageVector,
    val iconTone: KiyoriSemanticTone,
) {
    BASIC(R.string.theme_tab_basic, Icons.Default.Brightness6, KiyoriSemanticTone.BLUE),
    SCHEMES(R.string.ki_theme_tab_schemes, Icons.Outlined.Style, KiyoriSemanticTone.PINK),
    FONT(R.string.ki_studio_font, Icons.Default.TextFields, KiyoriSemanticTone.PURPLE),
    CHAT(R.string.theme_tab_chat, Icons.Default.ChatBubble, KiyoriSemanticTone.PURPLE),
    BACKGROUND(R.string.theme_tab_background, Icons.Default.Wallpaper, KiyoriSemanticTone.PINK),
    INPUT(R.string.theme_tab_input, Icons.Default.Keyboard, KiyoriSemanticTone.CYAN),
    INTERFACE(R.string.theme_tab_interface, Icons.Outlined.Tune, KiyoriSemanticTone.ORANGE),
}

@Composable
internal fun ThemeSettingsTabbedContent(
    selectedTab: ThemeSettingsTab,
    onSelectedTabChange: (ThemeSettingsTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state = rememberLazyListState()
    BoxWithConstraints(modifier) {
        val rail = maxWidth >= 840.dp && LocalDensity.current.fontScale <= 1.45f
        LaunchedEffect(selectedTab, rail) {
            state.scrollToItem(selectedTab.ordinal)
        }
        val tabs: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
            items(ThemeSettingsTab.entries, key = { it.name }) { tab ->
                ThemeSettingsTabPill(tab, selectedTab == tab, { onSelectedTabChange(tab) }, rail)
            }
        }
        if (rail) {
            Row {
                LazyColumn(
                    state = state,
                    modifier = Modifier.width(212.dp).fillMaxHeight().selectableGroup(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = tabs,
                )
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 1080.dp)) { content() }
                }
            }
        } else {
            Column {
                LazyRow(
                    state = state,
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = tabs,
                )
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
    }
}

@Composable
internal fun ThemeStudioPage(
    selectedTab: ThemeSettingsTab,
    scrollState: ScrollState,
    basicContent: @Composable () -> Unit,
    schemesContent: @Composable () -> Unit,
    fontContent: @Composable () -> Unit,
    backgroundContent: @Composable () -> Unit,
    chatTabContent: @Composable () -> Unit,
    inputContent: @Composable () -> Unit,
    interfaceContent: @Composable () -> Unit,
    footerContent: @Composable () -> Unit,
) {
    if (selectedTab == ThemeSettingsTab.CHAT) {
        chatTabContent()
        return
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()
                .verticalScroll(scrollState).padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (selectedTab) {
                ThemeSettingsTab.BASIC -> {
                    basicContent()
                    footerContent()
                }
                ThemeSettingsTab.SCHEMES -> schemesContent()
                ThemeSettingsTab.FONT -> fontContent()
                ThemeSettingsTab.BACKGROUND -> backgroundContent()
                ThemeSettingsTab.INPUT -> inputContent()
                ThemeSettingsTab.INTERFACE -> interfaceContent()
                ThemeSettingsTab.CHAT -> Unit
            }
        }
    }
}

@Composable
private fun ThemeSettingsTabPill(
    tab: ThemeSettingsTab,
    selected: Boolean,
    onClick: () -> Unit,
    rail: Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    val iconColors = tab.iconTone.resolveColors()
    Surface(
        modifier =
            Modifier
                .then(if (rail) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.pill)
                .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        shape = KiyoriUiShapes.pill,
        color = if (selected) colors.accent else mistColors.sunkenFill,
        border = if (selected) null else BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = null,
                tint = if (selected) colors.accentContent else iconColors.icon,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = stringResource(id = tab.titleRes),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.accentContent else colors.primaryText,
            )
        }
    }
}

@Composable
internal fun ThemeSettingsFooter(
    onReset: () -> Unit,
) {
    Spacer(modifier = Modifier.height(4.dp))
    OutlinedButton(
        onClick = onReset,
        shape = KiyoriUiShapes.control,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Icon(
            imageVector = Icons.Default.RestartAlt,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(id = R.string.theme_reset),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
}
